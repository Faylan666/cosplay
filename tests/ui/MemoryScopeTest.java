package com.cos.common;

import android.app.*;
import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import java.lang.reflect.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
public class MemoryScopeTest {
    private static final String CAST="[{\"uid\":\"a\",\"name\":\"夏\"},{\"uid\":\"b\",\"name\":\"冬\"}]";
    private static JSONObject memory(String text,String scope,String owner) throws Exception {
        return StoryBook.memory(1,text,true).put("visibility",scope).put("ownerId",owner);
    }

    @Test public void legacyUpgradeAndFailedIndexRebuildLeaveOriginals() throws Exception {
        Context ctx=RuntimeEnvironment.getApplication();
        SharedPreferences p=ctx.getSharedPreferences("coss",0);
        JSONArray data=new JSONArray().put(memory("旧记录",null,null))
                .put(memory("可公开","shared",null)).put(memory("只给夏","personal","a"))
                .put(memory("只给冬","personal","b")).put(memory("未知","personal",null))
                .put(memory("错误标记","shared","a"));
        p.edit().clear().putString("memories_demo",data.toString()).putString("cast_demo",CAST).commit();
        try (MemoryIndex db=new MemoryIndex(ctx,true)) {
            StoryBook book=new StoryBook(p,"demo",db);
            List<JSONObject> empty=Collections.emptyList();
            String publicText=book.chatContext(empty,false,"");
            assertTrue(publicText.contains("可公开"));
            for (String forbidden:new String[]{"旧记录","只给夏","只给冬","未知","错误标记"})
                assertFalse(publicText.contains(forbidden));
            assertTrue(book.chatContext(empty,false,"a").contains("只给夏"));
            assertFalse(book.chatContext(empty,false,"a").contains("只给冬"));
            String before=db.getReadableDatabase().compileStatement("SELECT digest FROM revision").simpleQueryForString();
            SQLiteDatabase writable=db.getWritableDatabase();
            writable.execSQL("CREATE TRIGGER reject_insert BEFORE INSERT ON knowledge BEGIN SELECT RAISE(ABORT,'disk'); END");
            data.put(memory("更改之后","personal","b"));
            assertTrue(db.select("demo",data,"b").toString().contains("更改之后"));
            assertFalse(db.select("demo",data,"a").toString().contains("更改之后"));
            assertEquals(before,writable.compileStatement("SELECT digest FROM revision").simpleQueryForString());
            assertEquals(6,new JSONArray(p.getString("memories_demo","")).length());
            writable.execSQL("DROP TRIGGER reject_insert");
            assertEquals(3,db.select("demo",data,"b").length());
            assertNotEquals(before,writable.compileStatement("SELECT digest FROM revision").simpleQueryForString());
            db.forget("demo");
            assertEquals(0,writable.compileStatement("SELECT count(*) FROM knowledge").simpleQueryForLong());
        }
    }

    private static void choose(int i) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ShadowAlertDialog.getLatestAlertDialog().getListView().performItemClick(null,i,i);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void privateExtractionRenameAndBackup() throws Exception {
        Activity host=Robolectric.buildActivity(Activity.class).setup().get();
        SharedPreferences p=host.getSharedPreferences("coss",0);
        JSONObject source=ReplyChoices.line("user","","【2028年3月8日】我们约定只用白茶当暗号");
        SceneAccess.stamp(source,new JSONArray().put("a"),"a");
        JSONArray rows=new JSONArray().put(source);
        p.edit().clear().putString("cast_demo",CAST).putString("log_demo",rows.toString()).commit();
        try (MemoryIndex db=new MemoryIndex(host,true)) {
            StoryBook book=new StoryBook(p,"demo",db);
            StoryDialogs dialogs=new StoryDialogs(book,()->new AlertDialog.Builder(host),
                    Collections.singletonList(source),Arrays.asList("a","b"));
            dialogs.open(false);
            choose(4);
            choose(0);
            ShadowAlertDialog.getLatestAlertDialog().getButton(-1).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            JSONObject record=book.memories.getJSONObject(0);
            assertEquals("a",record.getString("ownerId"));
            assertEquals("personal",record.getString("visibility"));
            assertEquals(1,record.getInt("sourceLine"));
            assertEquals("2028-03-08",record.getString("storyDay"));
            assertEquals(DiarySource.digest(Collections.singletonList(source),0,1),record.getString("sourceDigest"));
            p.edit().putString("cast_demo",CAST.replace("夏","秋").replace("冬","夏")).commit();
            JSONObject file=ArchiveBackup.capture("coss",new JSONObject().put("name","测试"),p,"demo");
            SharedPreferences.Editor edit=p.edit();
            ArchiveBackup.restore(ArchiveBackup.parse(file.toString(),"coss"),"restored",edit);
            edit.commit();
            StoryBook restored=new StoryBook(p,"restored",db);
            assertEquals("秋",restored.names().get("a"));
            assertTrue(restored.chatContext(Collections.emptyList(),false,"a").contains("白茶"));
            for (String target:new String[]{"","b","removed"})
                assertFalse(restored.chatContext(Collections.emptyList(),false,target).contains("白茶"));
            assertEquals(rows.toString(),p.getString("log_restored",""));
        }
    }

    @Test public void fullRequestFiltersBeforeRankingAndAfterReload() throws Exception {
        SharedPreferences p=RuntimeEnvironment.getApplication().getSharedPreferences("coss",0);
        JSONArray memories=new JSONArray().put(memory("原文待核对",null,null)).put(memory("蓝鲸密语","personal","a"));
        JSONArray diaries=new JSONArray().put(new JSONObject().put("role","夏").put("content","旧名未核实"))
                .put(new JSONObject().put("role","旧夏").put("ownerId","a").put("content","秘密日记"));
        p.edit().clear().putString("archives","[{\"id\":\"demo\",\"name\":\"旅行\"}]")
                .putString("key","offline").putString("memories_demo",memories.toString())
                .putString("diary_demo",diaries.toString()).putString("cast_demo",CAST).commit();
        Activity app=Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        Field cast=app.getClass().getDeclaredField("cast");
        cast.setAccessible(true);
        List<?> roles=(List<?>)cast.get(app);
        Method load=app.getClass().getDeclaredMethod("loadLog");
        Method build=app.getClass().getDeclaredMethod("buildSpeakerBody",roles.get(0).getClass(),List.class);
        load.setAccessible(true);
        build.setAccessible(true);
        for(String direct:new String[]{"a","","b","a",""}) {
            JSONObject q=ReplyChoices.line("user","","还记得吗？");
            SceneAccess.stamp(q,direct.isEmpty()?new JSONArray().put("a").put("b"):new JSONArray().put(direct),direct);
            p.edit().putString("log_demo",new JSONArray().put(q).toString()).commit();
            load.invoke(app);
            String payload=build.invoke(app,roles.get(direct.equals("b")?1:0),roles).toString();
            assertEquals(direct.equals("a"),payload.contains("蓝鲸密语"));
            assertEquals(direct.equals("a"),payload.contains("秘密日记"));
            assertFalse(payload.contains("原文待核对"));
            assertFalse(payload.contains("旧名未核实"));
        }
    }
}
