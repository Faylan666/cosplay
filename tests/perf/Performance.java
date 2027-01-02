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
        time(label,count,null,job);
    }
    private void time(String label,int count,Job setup,Job job) throws Exception {
        long[] values=new long[count];
        for (int i=0;i<count;i++) {
            if (setup!=null) setup.run(i);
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
        // Different terms for every iteration in the default and published
        // runs. Include the first character typed into a Chinese IME.
        String[] phrases={"收到","蓝鲸航","航线","船票","天收","的船","今天收","到蓝","线的","鲸航","天收到","航线的"};
        String[] first={"蓝","鲸","航","票","船","收","今","线"};
        time("chineseFresh",i->s.query(phrases[i%phrases.length],1));
        time("chineseSingle",i->s.query(first[i%first.length],1));
        if (Boolean.getBoolean("cos.bench.frequent")) {
            int common=0;
            for (int i=1;i<n;i+=2) if (i%407!=1 && i%103!=0) common++;
            final int expected=common;
            time("chineseFrequent",i->s.query(i%2==0?"站台":"旅客",expected));
        }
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
        String[] last={null};
        time("stage",samples,i->{
            if (last[0]!=null) store.discard(last[0]);
            return 0;
        },i->{
            last[0]=store.stage(exported,k->{});
            return exported.length();
        });
        store.discard(last[0]);
    }

    private void transfers() throws Exception {
        // A freshly installed update has no hints from the old app. Remove
        // them outside the measured interval on the isolated test database.
        java.lang.reflect.Field helper=ChatStore.class.getDeclaredField("database");
        helper.setAccessible(true);
        android.database.sqlite.SQLiteDatabase db=((android.database.sqlite.SQLiteOpenHelper)
                helper.get(store)).getWritableDatabase();
        boolean indexed=android.database.DatabaseUtils.longForQuery(db,
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='page_hints_v1'",null)!=0;
        String token=prefs.getString("log_dense","");
        time("legacyClock",samples,i->{
            if (indexed) db.delete("page_hints_v1","chat=?",new String[]{token});
            return 0;
        },i->backgroundClock());
        time("reopenClock",i->backgroundClock());
        PagedChat dense=open("dense");
        turn(dense,cast,"",true);
        time("denseAppendAndSave",i->{
            dense.add(line(dense.size(),false));
            dense.add(line(dense.size(),false));
            store.save("dense",dense,true);
            return turn(dense,cast,"",true);
        });
    }

    private long backgroundClock() throws Exception {
        PagedChat log=open("dense");
        boolean[] ready={false};
        String[] day={null};
        log.prepare(copy->day[0]=new StoryDay.Clock(copy,cast,"",timeline).at(n),
                ()->ready[0]=true,()->fail("clock failed"));
        waitFor(()->ready[0]);
        assertEquals("第"+((n+999)/1000+1)+"天",day[0]);
        return day[0].hashCode();
    }

    private JSONObject soloLine(int i) throws Exception {
        JSONObject row=line(i,false);
        row.remove("audience");
        row.remove("speakerId");
        if ((i&1)!=0) row.put("name","青禾");
        return row;
    }

    private long soloTurn(PagedChat log) throws Exception {
        boolean[] done={false};
        int end=log.size();
        JSONObject base=new JSONObject();
        log.prepareTurn(null,"",timeline,false,24,true,true,copy->{
            PlotTrail.scan(copy,end,null,"",timeline);
            RoleState.evaluate(base,copy,"青禾",false,false);
        },()->done[0]=true,()->fail("solo failed"));
        waitFor(()->done[0]);
        assertNotNull(log.events);
        assertNotNull(log.window.recap);
        return RoleState.evaluate(base,log,"青禾",false,false).snapshot().toString().hashCode()
                +new StoryDay.Clock(log,null,"",timeline).at(end).hashCode()+log.window.recap.hashCode();
    }

    private void solo() throws Exception {
        store=new ChatStore(host,prefs,"history_",(id,raw,job)->fail());
        JSONArray lines=new JSONArray();
        for (int i=0;i<n;i++) lines.put(soloLine(i));
        prefs.edit().putString("history_solo",store.stage(lines,i->{})).commit();
        lines=null;
        time("soloCold",i->soloTurn(open("solo")));
        PagedChat log=open("solo");
        soloTurn(log);
        time("soloAppendAndSave",i->{
            log.add(soloLine(log.size()));
            log.add(soloLine(log.size()));
            store.save("solo",log,true);
            return soloTurn(log);
        });
        time("soloFavorite",i->{
            JSONObject row=log.get(n-49);
            row.put("favorite",!row.optBoolean("favorite"));
            store.update("solo",log,row);
            return soloTurn(log);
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
        if (part("turn") || part("io") || part("search") || part("transfer")) {
            install("warm",2000,false);
            turn(open("warm"),cast,"",true);
            if (part("turn") || part("io") || part("transfer")) install("dense",n,false);
            if (part("turn") || part("search")) install("sparse",n,true);
        }
        if (part("io")) io();
        if (part("turn")) turns();
        if (part("search")) searches();
        if (part("journal")) journal();
        if (part("transfer")) transfers();
        if (part("solo")) solo();
        System.out.println("checksum="+sum);
    }
}
