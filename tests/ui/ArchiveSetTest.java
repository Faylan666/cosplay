package com.cos.common;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
public class ArchiveSetTest {
    private final char[] password="雨夜的白杨书店🌂-123".toCharArray();
    private static ByteArrayInputStream input(byte[] data) { return new ByteArrayInputStream(data); }

    @Test public void encryptedCopiesAndFailureRollback() throws Exception {
        Context ctx=RuntimeEnvironment.getApplication();
        boolean group=android.os.Build.VERSION.SDK_INT==34;
        String app=group?"coss":"cos", key=group?"archives":"slots", prefix=group?"log_":"history_";
        SharedPreferences prefs=ctx.getSharedPreferences(app,0);
        ChatStore store=new ChatStore(ctx,prefs,prefix,(id,raw,task)->fail());
        ArchiveSet set=new ArchiveSet(app,prefs,store);
        JSONArray list=new JSONArray("[{\"id\":\"one\",\"name\":\"old\"},{\"id\":\"two\",\"name\":\"next\"}]");
        String cast="[{\"uid\":\"a\",\"name\":\"小雨\"},{\"uid\":\"b\",\"name\":\"小梅\"}]";
        String memories="[{\"visibility\":\"personal\",\"ownerId\":\"a\",\"text\":\"private-sample\"}]";
        JSONObject diary=new JSONObject().put("role","小雨").put("ownerId","a").put("content","日记正文");
        JSONArray messages=new JSONArray();
        int size=Boolean.getBoolean("cos.stress")?100000:250;
        Random random=new Random(100);
        for(int i=0;i<size;i++) {
            JSONObject line=ReplyChoices.line("user","","虚构的行程 "+i+" "+random.nextLong());
            if (group) SceneAccess.stamp(line,new JSONArray().put("a"),"a");
            messages.put(line);
        }
        String original=store.stage(messages,n->{});
        PlotJournal.Draft d=new PlotJournal.Draft();
        d.kind=PlotJournal.CLUE;
        d.text="plot-private-fixture";
        if (group) d.addressed(PlotJournal.PERSON,Collections.singleton("a"));
        List<JSONObject> first=Collections.singletonList(messages.getJSONObject(0));
        String plots=new PlotJournal("",group).append(d.source(first,0),"",first);
        prefs.edit().clear().putString(key,list.toString()).putString("key","sample-not-for-backup")
                .putString(PlotStore.key("one"),plots).putBoolean(PlotTrail.key("one"),true)
                .putString("cast_one",cast).putString("memories_one",memories)
                .putString("diary_one",new JSONArray().put(diary).toString())
                .putString(prefix+"one",original).putString(prefix+"two","[]").commit();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        EncryptedArchive written = set.export(out,password,list,n->{});
        byte[] data=out.toByteArray();
        assertFalse(new String(data,StandardCharsets.ISO_8859_1).contains("private-sample"));
        assertFalse(new String(data,StandardCharsets.ISO_8859_1).contains("plot-private-fixture"));
        set.verify(input(data),written,list.length(),n->{});
        ArchiveSet.Preview checked=set.inspect(input(data),password,n->{});
        assertEquals(2,checked.count);
        assertEquals(2,checked.roles);
        assertEquals(size,checked.messages);
        assertEquals(1,checked.diaries);
        assertEquals(list.toString(),prefs.getString(key,""));
        if (!Boolean.getBoolean("cos.stress")) {
            assertThrows(IOException.class,()->set.inspect(input(data),"wrong password".toCharArray(),n->{}));
            assertThrows(IOException.class,()->new ArchiveSet(group?"cos":"coss",prefs,store).inspect(input(data),password,n->{}));
            byte[] bad=data.clone();
            bad[bad.length-1]^=1;
            assertThrows(IOException.class,()->set.stage(input(bad),checked,n->{}));
            assertThrows(IOException.class,()->set.stage(input(Arrays.copyOf(data,data.length-3)),checked,n->{}));
            assertThrows(IOException.class,()->set.inspect(input(Arrays.copyOf(data,data.length+1)),password,n->{}));
            assertThrows(InterruptedIOException.class,()->set.stage(input(data),checked,n->{
                if(n==1) throw new InterruptedIOException();
            }));
            assertEquals(list.toString(),prefs.getString(key,""));
            assertEquals(original,prefs.getString(prefix+"one",""));
        }
        ArchiveSet.Pending staged=set.stage(input(data),checked,n->{});
        assertEquals(list.toString(),prefs.getString(key,""));
        staged.publish();
        staged.discard();
        assertThrows(IOException.class,staged::publish);
        JSONArray updated=new JSONArray(prefs.getString(key,""));
        assertEquals(4,updated.length());
        String copy=updated.getJSONObject(2).getString("id");
        assertNotEquals("one",copy);
        assertNotEquals(original,prefs.getString(prefix+copy,""));
        assertEquals(size,store.count(copy));
        assertEquals(0,store.count(updated.getJSONObject(3).getString("id")));
        assertEquals(memories,prefs.getString("memories_"+copy,""));
        assertEquals(plots,PlotStore.raw(prefs,copy));
        assertFalse(PlotStore.enabled(prefs,copy));
        assertFalse(prefs.getBoolean(PlotTrail.key(copy),false));
        assertTrue(PlotStore.enabled(prefs,"one"));
        assertTrue(prefs.getBoolean(PlotTrail.key("one"),false));
        assertEquals(diary.toString(),new JSONArray(prefs.getString("diary_"+copy,"")).get(0).toString());
        if(group) assertEquals(cast,prefs.getString("cast_"+copy,""));
        assertEquals("sample-not-for-backup",prefs.getString("key",""));
        java.lang.reflect.Field helper=ChatStore.class.getDeclaredField("database");
        helper.setAccessible(true);
        ((android.database.sqlite.SQLiteOpenHelper)helper.get(store)).close();
        System.out.println(app+" encrypted archives="+checked.count+" lines="+size+" bytes="+data.length);
    }

    @Test public void multiChunkIntegrity() throws Exception {
        byte[] plain=new byte[145000];
        new Random(2).nextBytes(plain);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        EncryptedArchive.write(bytes,"cos",password,1,(i,o)->o.write(plain));
        byte[] file=bytes.toByteArray();
        EncryptedArchive.read(input(file),"cos",password,(i,in)->{
            byte[] decoded=new byte[plain.length];
            new DataInputStream(in).readFully(decoded);
            assertArrayEquals(plain,decoded);
        });
        file[68000]^=1;
        assertThrows(IOException.class,()->EncryptedArchive.read(input(file),"cos",password,
                (i,in)->{byte[] buf=new byte[8192];while(in.read(buf)!=-1){};}));
    }
}
