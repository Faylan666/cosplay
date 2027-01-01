package com.cos.common;

import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

public final class PlanTest {
    private static final List<JSONObject> rows=Collections.emptyList();
    private static final List<String> present=Arrays.asList("a","b","c");
    private static final PlotTime monday=PlotTime.parse("2028-02-28","08:00");
    private static final PlotTime thursday=monday.plus(3);
    private static final Map<String,String> names=new LinkedHashMap<>();
    private static String raw="";

    private static Draft plan(String actor,String title,String hour) {
        Draft d=new Draft().addressed(ROOM,present);
        d.kind=PLAN;
        d.horizon="日程";
        d.actor=actor;
        d.subject=title;
        d.due=PlotTime.parse("2028-03-01",hour);
        d.text="准备"+title;
        return d;
    }

    private static Entry save(Draft d,String track) throws Exception {
        raw=new PlotJournal(raw,true).append(d,track,rows);
        List<Entry> all=new ArrayList<>(new PlotJournal(raw,true).all());
        return all.get(all.size()-1);
    }

    private static PlotView view(String id) {
        return new PlotView(new PlotSnapshot(raw,true,rows),names,id.isEmpty()?present:Collections.singleton(id),id,0,
                new StoryDay.Moment(thursday.day,thursday.time,"",false));
    }

    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static void reject(Draft d,String track) throws Exception {
        String old=raw;
        try { save(d,track); throw new AssertionError("invalid plan saved"); }
        catch (JSONException | IllegalArgumentException expected) { check(old.equals(raw)); }
    }

    public static void main(String[] args) throws Exception {
        names.put("a","林舟"); names.put("b","风铃"); names.put("c","阿青");
        Draft interview=plan("a","面试","10:00");
        interview.priority="高";
        Entry root=save(interview,"");
        save(plan("b","阅读","10:00"),"");
        save(plan("a","旅行",""),"");
        check(!PlanSchedule.preview(view(""),monday,thursday).contains("冲突"));
        Draft secret=plan("a","私人复查","10:00").addressed(PERSON,Collections.singleton("a"));
        secret.blocker="病历不齐";
        Entry hidden=save(secret,"");
        String shared=PlanSchedule.preview(view(""),monday,thursday);
        String own=PlanSchedule.preview(view("a"),monday,thursday);
        check(!shared.contains("私人") && !shared.contains("冲突") && !shared.contains("病历"));
        check(own.contains("时间冲突") && own.contains("病历") && own.indexOf("面试")<own.indexOf("私人复查"));
        check(view("a").dueCount()==4 && view("").dueCount()==3);
        check(view("b").prompt("面试怎么样？",1200).contains("结果未知"));
        check(view("a").prompt("今晚有空吗",1200).contains("改约"));
        secret.due=monday.plus(4);
        save(secret,hidden.id);
        check(!PlanSchedule.preview(view("a"),monday,thursday).contains("时间冲突"));
        interview.state="已完成";
        interview.text="拿到了绿岛录用信";
        interview.addressed(PERSON,Collections.singleton("a"));
        Entry result=save(interview,root.id);
        check(view("a").prompt("面试结果",1200).contains("绿岛"));
        check(!view("").prompt("面试结果",1200).contains("绿岛"));
        check(!view("b").forDiary(0,new JSONArray()).toString().contains("绿岛"));
        check(view("b").display(view("b").fact(root.id)).contains("结果未知"));
        check(view("a").dueCount()==2);
        Draft report=new Draft().addressed(PERSON,Collections.singleton("b"));
        report.kind=PLAN; report.mode=RELAY; report.text="已经收到通知"; report.by="a"; report.via=result.id;
        save(report,root.id);
        String diary=view("b").forDiary(0,new JSONArray()).toString();
        check(diary.contains("收到通知") && !diary.contains("绿岛") && !diary.contains("病历"));
        check(!view("c").prompt("结果",1200).contains("收到通知"));
        check(!view("").prompt("结果",1200).contains("收到通知"));
        check(view("a").forDiary(0,new JSONArray()).toString().contains("绿岛"));
        reject(plan("b","换人","10:00"),root.id);
        reject(plan("a","无本人","10:00").addressed(PERSON,Collections.singleton("b")),"");
        Draft invalid=plan("b","迟到","");
        invalid.due=PlotTime.NONE;
        reject(invalid,"");
        invalid.horizon="长期愿望";
        invalid.priority="无限";
        reject(invalid,"");
        invalid.priority="低";
        Entry wish=save(invalid,"");
        PlotView room=view("");
        check(!room.due().contains(room.fact(wish.id)));
        raw=new PlotJournal(raw,true).toggle(root.id);
        check(!view("a").prompt("结果",1200).contains("绿岛"));
        raw=new PlotJournal(raw,true).toggle(root.id);
        raw=new PlotJournal(raw,true).undo(root.id);
        check(!view("b").prompt("结果",1200).contains("收到通知"));
        System.out.println("Role plans, conflicts, rescheduling, diary and hearsay isolation passed");
    }
}
