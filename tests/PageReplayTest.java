package com.cos.common;

import java.util.*;
import org.json.*;

/** Compare incremental reads with a fresh replay, including edits and reused row numbers. */
public final class PageReplayTest {
    static final List<String> IDS=Arrays.asList("a","b","c");
    static final List<String> NAMES=Arrays.asList("风","风铃","小林");

    static void same(Object actual,Object expected,String where) {
        if (!Objects.equals(actual,expected)) throw new AssertionError(where+" "+actual+" != "+expected);
    }

    static PagedChat paged(List<JSONObject> rows) throws JSONException {
        PagedChat log=new PagedChat();
        log.open(rows.size(),(first,last)->new JSONArray(rows.subList(first,last)),null);
        return log;
    }

    private static JSONObject line(int i,int role,String who,String text) throws Exception {
        JSONObject row=ReplyChoices.line(who,NAMES.get(role),text);
        boolean privateLine=i>=120 && i<360;
        if ("char".equals(who)) row.put("speakerId",IDS.get(role));
        SceneAccess.stamp(row,new JSONArray(privateLine ? Collections.singleton("a")
                : i%5==0 ? IDS.subList(0,2) : IDS),privateLine?"a":"");
        if (i%41==0) row.put("favorite",true);
        return row;
    }

    private static void replay(PagedChat log,List<JSONObject> rows,List<JSONObject> bases,String direct) {
        List<String> viewers=direct.isEmpty()?IDS:Collections.singletonList(direct);
        List<JSONObject> visible=SceneAccess.relationshipView(log,viewers,direct);
        List<JSONObject> expected=SceneAccess.relationshipView(rows,viewers,direct);
        GroupRelations.prepare(bases,visible,NAMES,IDS,viewers,direct);
        for (int i=0;i<IDS.size();i++) {
            for (boolean variant:new boolean[]{false,true}) {
                RoleState a=GroupRelations.promptState(bases.get(i),visible,NAMES.get(i),IDS.get(i),viewers,direct,variant);
                RoleState b=GroupRelations.promptState(bases.get(i),expected,NAMES.get(i),IDS.get(i),viewers,direct,variant);
                same(a.snapshot().toString(),b.snapshot().toString(),"roles "+direct+i);
                same(a.history(),b.history(),"history");
                same(a.reason,b.reason,"last reason");
            }
        }
        for (int size:new int[]{12,61,700}) {
            int end=rows.size();
            SceneAccess.Window prior=new SceneAccess.Window(viewers,direct,end-20,size);
            prior.rows=SceneAccess.recent(log,viewers,direct,end-20,size);
            same(SceneAccess.extend(log,viewers,direct,end,size,prior),SceneAccess.recent(rows,viewers,direct,end,size),"recent");
        }
        same(RoleState.turnCount(log),RoleState.turnCount(rows),"turn count");
        if (!direct.isEmpty()) {
            same(DiaryBatch.pending(log,135,direct),DiaryBatch.pending(rows,135,direct),"diary");
            try {
                List<DiaryBatch> a=DiaryBatch.plan(log,121,rows.size(),20,"风",direct,4);
                List<DiaryBatch> b=DiaryBatch.plan(rows,121,rows.size(),20,"风",direct,4);
                same(a.size(),b.size(),"batches");
                for (int i=0;i<b.size();i++) {
                    same(a.get(i).transcript.toString(),b.get(i).transcript.toString(),"transcript");
                    same(a.get(i).sources.toString(),b.get(i).sources.toString(),"refs");
                    same(a.get(i).storyDay,b.get(i).storyDay,"day");
                }
            } catch (JSONException invalid) { throw new AssertionError(invalid); }
        }
    }

    private static String trail(PlotTrail t) {
        StringBuilder result=new StringBuilder();
        for (PlotTrail.Quote q:t.browse()) result.append(q.at).append(q.kind).append(q.text).append(q.day)
                .append(q.favorite).append(q.position);
        return result.toString();
    }

    private static String events(EventMemory m) {
        StringBuilder result=new StringBuilder();
        for (EventMemory.Event e:m.entries) result.append(e.at).append(e.type).append(e.text)
                .append(e.day).append(e.position).append(m.active(e));
        return result.toString();
    }

    private static void sharedReads(List<JSONObject> rows) throws Exception {
        JSONArray dates=new JSONArray().put(new JSONObject().put("dateFrom",135).put("剧情日期","第8天"))
                .put(new JSONObject().put("dateFrom",260).put("剧情日期","第17天"));
        int end=rows.size();
        for (String target:new String[]{"","a","b"}) {
            List<String> viewers=target.isEmpty()?IDS:Collections.singletonList(target);
            String expected=events(EventMemory.scan(rows,end,viewers,target,dates,null));
            for (int mode=0;mode<4;mode++) {
                PagedChat reader=paged(rows);
                int order=mode;
                EventMemory memory=EventMemory.duringReplay(reader,end,viewers,target,dates,null,copy->{
                    if (order==0) for (int i=0;i<end;i++) copy.get(i);
                    if (order==1) for (int i=end-1;i>=0;i-=60) copy.get(i);
                    if (order==2) { copy.get(0); copy.get(301); copy.get(61); }
                    // The last case deliberately reads nothing.
                });
                same(events(memory),expected,"event cursor replay "+mode+" "+target);
                if (mode==0 && reader.pagesRead()>1+(end+59)/60)
                    throw new AssertionError("sequential replay read the archive twice");
                // A second call may start halfway through a page or have an
                // already preloaded first page. Neither can skip a correction.
                PagedChat alternate=paged(rows);
                int mid=end-168;
                EventMemory prefix=EventMemory.scan(alternate,mid,viewers,target,dates,null);
                EventMemory resumed=EventMemory.duringReplay(alternate,end,viewers,target,dates,prefix,copy->{
                    for (int i=mid;i<end;i++) copy.get(i);
                });
                same(events(resumed),expected,"resumed events "+target);
            }
        }
    }

    private static void edits(List<JSONObject> rows) throws Exception {
        PagedChat log=paged(rows);
        int end=log.size();
        StoryDay.Clock clock=new StoryDay.Clock(log,IDS,"",null);
        clock.at(end);
        PlotTrail original=PlotTrail.scan(log,end,IDS,"",null);
        EventMemory history=EventMemory.scan(log,end,IDS,"",null,null);
        int cut=end-12;
        log.subList(cut,end).clear();
        rows.subList(cut,end).clear();
        for (int j=0;j<12;j++) {
            JSONObject entry=line(j,j%3,j%2==0?"user":"char",j%2==0?"次日早晨，去车站见面。":"我会交给你。");
            log.add(entry);
            rows.add(entry);
        }
        PlotTrail next=PlotTrail.scan(log,end,IDS,"",null);
        EventMemory current=EventMemory.scan(log,end,IDS,"",null,history.before(cut));
        same(events(current),events(EventMemory.scan(rows,end,IDS,"",null,null)),"rewound events");
        same(trail(next),trail(PlotTrail.scan(rows,end,IDS,"",null)),"rewound quotes");
        same(clock.at(end),new StoryDay.Clock(rows,IDS,"",null).at(end),"rewound clock");
        if (original==next) throw new AssertionError("stale trail");
        int position=end-5;
        JSONObject selected=log.get(position);
        selected.put("favorite",!selected.optBoolean("favorite"));
        log.changed(position,true);
        same(trail(PlotTrail.scan(log,end,IDS,"",null)),trail(PlotTrail.scan(rows,end,IDS,"",null)),"favorite");
        PagedChat worker=log.snapshot();
        log.get(130).remove("privateTo");
        log.get(130).put("audience",new JSONArray(IDS));
        log.changed(130);
        worker.get(130);
        same(log.summary(130),null,"late worker reintroduced stale summary");
        same(DiaryBatch.pending(log,127,"b"),DiaryBatch.pending(rows,127,"b"),"new visibility after edit");
        log.clear();
        same(log.summary(1),null,"archive reset");
    }

    public static void main(String[] args) throws Exception {
        String[] player={"我支持你。","@风铃 我失约了。","次日早晨，约好在车站等。","我会等你准备好。",
                "大家，我们一起去吧。","你们，我失约了。","风，我准时到了。","我错了。","我不会勉强你。"};
        String[] reply={"风铃，我同意。","我会帮你拿钥匙。","我原谅你了。","好，我们一起吧。","我还没准备好原谅你。","看到了。"};
        Random random=new Random(83);
        List<JSONObject> rows=new ArrayList<>();
        for (int i=0;i<632;i++) {
            String who=i%4==0?"user":i%17==0?"narrator":"char";
            String[] pool=i%4==0?player:reply;
            rows.add(line(i,random.nextInt(3),who,pool[random.nextInt(pool.length)]));
        }
        PagedChat log=paged(rows);
        List<JSONObject> bases=Arrays.asList(new JSONObject(),new JSONObject().put("after",60),new JSONObject().put("locked",true));
        for (String uid:new String[]{"","a","b","c",""}) replay(log,rows,bases,uid);
        int reads=log.pagesRead();
        for (int i=0;i<20;i++) same(RoleState.turnCount(log),158,"cached turns");
        same(log.pagesRead(),reads,"unexpected reread");
        bases.get(0).put("after",97);
        for (int i=0;i<21;i++) {
            JSONObject e=line(632+i,1,i%3==0?"user":"char",i%3==0?"大家，我错了。":"我原谅你了。");
            log.add(e); rows.add(e);
        }
        replay(log,rows,bases,"");
        sharedReads(rows);
        edits(rows);
        System.out.println("PASS paged audience, role replay, diary and suffix invalidation");
    }
}
