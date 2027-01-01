package com.cos.common;

import android.app.*;
import android.content.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/**
 * End-to-end local timings, including SQLite reads, worker handoffs and Android
 * JSON parsing. Intentionally uses only APIs available in the previous release.
 * No network and no real user data. Durations are observations, not CI thresholds.
 */
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=34)
@LooperMode(LooperMode.Mode.PAUSED)
public final class Performance {
    final int n=Integer.getInteger("cos.bench.rows",100000);
    final int samples=Integer.getInteger("cos.bench.runs",5);
    final List<String> cast=Arrays.asList("a","b","c","d","e","f");
    final Map<String,String> names=new LinkedHashMap<>();
    final JSONArray timeline=new JSONArray();
    SharedPreferences prefs;
    ChatStore store;
    Activity host;
    long sum;

    private boolean part(String part) {
        String value=System.getProperty("cos.bench.parts","all");
        return value.equals("all") || Arrays.asList(value.split(",")).contains(part);
    }

    interface Job { long run(int iteration) throws Exception; }

    private void time(String label,Job job) throws Exception { time(label,samples,job); }
    private void time(String label,int count,Job job) throws Exception {
        long[] values=new long[count];
        for (int i=0;i<count;i++) {
            long t=System.nanoTime();
            sum+=job.run(i);
            values[i]=System.nanoTime()-t;
        }
        System.out.print("BENCH "+label+" n="+n+" us=");
        for (long value:values) System.out.print((value/1000)+",");
        Arrays.sort(values);
        System.out.println(" median_us="+values[count/2]/1000+" p95_us="+values[(int)Math.ceil(count*.95)-1]/1000);
    }

    private static void waitFor(BooleanSupplier ready) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(180);
        do {
            shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(1);
        } while (System.nanoTime()<deadline);
        fail("worker did not finish");
    }

    private JSONObject line(int i,boolean dm) throws Exception {
        boolean user=(i&1)==0;
        String id=dm?"a":cast.get((i/2)%cast.size());
        String text=i==4?"今天收到蓝鲸航线的船票 FLIGHT-NEEDLE":
                i%1000==0?"次日早晨，我们约定在车站等。":
                i%407==1?"我会替你保管那把铜钥匙。":
                i%103==0?"我支持你，我们一起去吧。":
                user?"车站的那一边，现在还有人在排队吗？":"站台上的旅客陆续登上列车，雨快停了。";
        JSONObject row=ReplyChoices.line(user?"user":"char",user?"":names.get(id),text+"🌧 "+i);
        if (!user) row.put("speakerId",id);
        if (i%499==0) row.put("favorite",true);
        if (dm) SceneAccess.stamp(row,new JSONArray().put("a"),"a");
        else SceneAccess.stamp(row,new JSONArray(cast),"");
        return row;
    }

    private void install(String key,int size,boolean sparse) throws Exception {
        JSONArray lines=new JSONArray();
        for (int i=0;i<size;i++) lines.put(line(i,sparse && i>=size/5));
        String token=store.stage(lines,i->{});
        prefs.edit().putString("log_"+key,token).commit();
    }

    private PagedChat open(String key) throws Exception {
        PagedChat log=new PagedChat();
        store.load(key,log);
        return log;
    }

    // Version 7.2/7.3 prepared each speaker separately. Both builds still
    // render the same per-role result after the background load.
    private static java.lang.reflect.Method batch() {
        try {
            return GroupRelations.class.getDeclaredMethod("prepare",List.class,List.class,List.class,
                    List.class,Collection.class,String.class);
        } catch (NoSuchMethodException previousRelease) { return null; }
    }
    private final java.lang.reflect.Method prepare=batch();

    private long turn(PagedChat log,List<String> audience,String direct,boolean full) throws Exception {
        boolean[] done={false};
        int end=log.size(), limit=24;
        JSONObject base=new JSONObject();
        log.prepareTurn(audience,direct,timeline,false,limit,full,full,copy -> {
            if (full) PlotTrail.scan(copy,end,audience,direct,timeline);
            List<JSONObject> visible=SceneAccess.relationshipView(copy,audience,direct);
            if (prepare==null) {
                for (String id:audience)
                    GroupRelations.promptState(base,visible,names.get(id),id,audience,direct,false);
            } else {
                List<String> labels=new ArrayList<>();
                for (String id:audience) labels.add(names.get(id));
                try { prepare.invoke(null,Collections.nCopies(audience.size(),base),visible,labels,audience,audience,direct); }
                catch (ReflectiveOperationException problem) { throw new IllegalStateException(problem); }
            }
        },()->done[0]=true,()->fail("prepare failed"));
        waitFor(()->done[0]);
        List<JSONObject> visible=SceneAccess.recent(log,audience,direct,end,limit+(full?StoryRecall.LOOKBACK:0));
        if (direct.isEmpty()) for (JSONObject row:visible) assertFalse(row.has("privateTo"));
        String day=new StoryDay.Clock(log,audience,direct,timeline).at(end);
        if (full) {
            assertNotNull(log.events);
            assertNotNull(log.window.recap);
        }
        List<JSONObject> interaction=SceneAccess.relationshipView(log,audience,direct);
        int hash=0;
        for (String id:audience) hash=31*hash+GroupRelations.promptState(base,interaction,names.get(id),id,
                audience,direct,false).snapshot().toString().hashCode();
        return visible.size()+day.length()+hash;
    }

    private void turns() throws Exception {
        List<String> dm=Collections.singletonList("a");
        time("coldClock",i->new StoryDay.Clock(open("dense"),cast,"",timeline).at(n).length());
        time("roomCold",i->turn(open("dense"),cast,"",true));
        PagedChat log=open("sparse");
        turn(log,cast,"",true);
        time("roomPlain",i->{
            log.add(line(log.size(),false)); log.add(line(log.size(),false));
            return turn(log,cast,"",false);
        });
        turn(log,cast,"",true);
        time("roomAppend",i->{
            log.add(line(log.size(),false)); log.add(line(log.size(),false));
            return turn(log,cast,"",true);
        });
        turn(log,dm,"a",true);
        time("roomPrivateSwitch",i->turn(log,cast,"",true)+turn(log,dm,"a",true));
        JSONObject starred=log.get(n-50);
        boolean original=starred.optBoolean("favorite");
        time("favoriteThenTurn",i->{
            JSONObject row=log.get(n-50);
            row.put("favorite",!row.optBoolean("favorite"));
            store.update("sparse",log,row);
            return turn(log,dm,"a",true);
        });
        if (original) starred.put("favorite",true); else starred.remove("favorite");
        store.update("sparse",log,starred);
        time("choiceThenTurn",i->{
            int at=ReplyChoices.player(log);
            assertTrue(at>=0 && log.size()>at+1);
            log.subList(at+1,log.size()).clear();
            log.add(line(at+1,false));
            return turn(log,dm,"a",true);
        });
        PagedChat diary=open("sparse");
        time("diarySparse",i->DiaryBatch.plan(diary,n/4,n,20,"林舟","c",3,timeline).size());
        time("turnCount",i->RoleState.turnCount(diary));
    }

    private static <T extends View> T get(View root,Class<T> type) {
        if (type.isInstance(root)) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup parent=(ViewGroup)root;
            for (int i=0;i<parent.getChildCount();i++) {
                T item=get(parent.getChildAt(i),type);
                if (item!=null) return item;
            }
        }
        return null;
    }

    private final class Search {
        AlertDialog dialog;
        ListView list;
        EditText input;
        CheckBox favorite;
        Search(PagedChat log) {
            dialog=ChatSearch.show(()->new AlertDialog.Builder(host),log,"我","",names,false,(m,at,len)->{});
            View view=dialog.getWindow().getDecorView();
            list=get(view,ListView.class);
            input=get(view,EditText.class);
            favorite=get(view,CheckBox.class);
        }
        long results(int count) throws Exception {
            waitFor(()->list.getCount()==count);
            // Include the cost of obtaining and binding the first screen.
            View cell=null;
            for (int i=0;i<Math.min(count,8);i++) cell=list.getAdapter().getView(i,cell,list);
            return list.getCount();
        }
        long query(String s,int count) throws Exception {
            input.setText(s);
            return results(count);
        }
        void close() {
            dialog.dismiss();
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private void searches() throws Exception {
        PagedChat log=open("sparse");
        time("openSearch",i->{
            Search s=new Search(log);
            long size=s.results(n);
            s.close();
            return size;
        });
        Search s=new Search(log);
        s.results(n);
        time("latinQuery",i->s.query(i%2==0?"flight-needle":"NEEDLE",1));
        time("chineseQuery",i->s.query(i%2==0?"蓝鲸":"鲸航线",1));
        time("favorites",i->{
            s.input.setText("");
            s.favorite.setChecked(true);
            long count=s.results((n+498)/499);
            s.favorite.setChecked(false);
            s.results(n);
            return count;
        });
        s.close();
    }

    private void io() throws Exception {
        time("count",i->store.count("dense"));
        time("load",i->open("dense").size());
        final byte[][] bytes={null};
        time("export",i->{
            JSONObject metadata=new JSONObject().put("messages",new JSONArray()).put("version",1);
            ByteArrayOutputStream sink=new ByteArrayOutputStream();
            store.export("dense",metadata,sink,true,k->{});
            bytes[0]=sink.toByteArray();
            return sink.size();
        });
        JSONArray exported=new JSONObject(ArchiveFiles.read(new ByteArrayInputStream(bytes[0]))).getJSONArray("messages");
        assertEquals(n,exported.length());
        assertEquals(line(4,false).toString(),exported.getJSONObject(4).toString());
        time("stage",i->{
            String token=store.stage(exported,k->{});
            store.discard(token);
            return exported.length();
        });
    }

    private void journal() throws Exception {
        JSONArray array=new JSONArray();
        for(int i=0;i<1000;i++) {
            PlotJournal.Draft d=new PlotJournal.Draft().addressed(PlotJournal.ROOM,cast);
            d.kind=PlotJournal.PLAN; d.actor=cast.get(i%cast.size()); d.horizon="日程";
            d.subject="渡船计划"+i; d.due=PlotTime.parse("第"+(1+i%30)+"天","10:00");
            d.text="记得下次到车站等我，一起去面试。";
            array.put(d.freeze("",0));
        }
        String raw=new JSONObject().put("version",1).put("entries",array).put("paused",new JSONArray()).toString();
        PlotSnapshot snap=new PlotSnapshot(raw,true,Collections.emptyList());
        assertEquals(1000,snap.journal.size());
        StoryDay.Moment day=new StoryDay.Moment("第32天","12:00","",false);
        time("journalPrompt",Math.max(11,samples),i->{
            PlotView view=new PlotView(snap,names,cast,"",0,day);
            String text=view.prompt("你还记得那次面试的结果吗"+i,1300);
            assertTrue(text.contains("结果未知"));
            return text.length();
        });
        time("journalDue",Math.max(11,samples),i->new PlotView(snap,names,cast,"",0,day).dueCount());
    }

    @Test public void compare() throws Exception {
        assertTrue("Use even rows >= 10000",n>=10000 && n%2==0);
        for (String id:cast) names.put(id,"成员"+id);
        host=Robolectric.buildActivity(Activity.class).setup().get();
        prefs=host.getSharedPreferences("benchmark",0);
        store=new ChatStore(host,prefs,"log_",(id,raw,job)->fail("unexpected migration"));
        timeline.put(new JSONObject().put("dateFrom",0).put("剧情日期","第1天"));
        if (part("turn") || part("io") || part("search")) {
            install("warm",2000,false);
            turn(open("warm"),cast,"",true);
            if (part("turn") || part("io")) install("dense",n,false);
            if (part("turn") || part("search")) install("sparse",n,true);
        }
        if (part("io")) io();
        if (part("turn")) turns();
        if (part("search")) searches();
        if (part("journal")) journal();
        System.out.println("checksum="+sum);
    }
}
