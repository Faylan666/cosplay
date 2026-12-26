package com.cos.common;

import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

/** No network. Replay a mystery from independent viewpoints across a long trip. */
public final class PlotJournalTest {
    private final List<JSONObject> log=new ArrayList<>();
    private final Map<String,String> names=new LinkedHashMap<>();
    private String raw="";
    private String track="";
    private final boolean group;
    private final List<String> party=Arrays.asList("uid_a","uid_b");
    PlotJournalTest(boolean group) {
        this.group=group;
        names.put("uid_a","阿岚"); names.put("uid_b","南星"); names.put("uid_c","白露");
    }
    static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }
    static void has(String text,String... terms) {
        for (String term:terms) check(text.contains(term),"missing "+term+" in "+text);
    }
    static void excludes(String text,String... terms) {
        for (String term:terms) check(!text.contains(term),"unexpected "+term+" in "+text);
    }
    interface Invalid { void run() throws Exception; }
    static void reject(Invalid action) throws Exception {
        try { action.run(); }
        catch (JSONException | IllegalArgumentException expected) { return; }
        throw new AssertionError("invalid record accepted");
    }
    PlotJournal book() throws JSONException { return new PlotJournal(raw,group); }
    Draft draft(String kind,String text) {
        Draft d=new Draft();
        d.kind=kind;
        d.text=text;
        if(group) d.addressed(ROOM,party);
        return d;
    }
    Entry add(Draft d,boolean start) throws Exception {
        raw=book().append(d,start?"":track,log);
        List<Entry> all=new ArrayList<>(book().all());
        Entry last=all.get(all.size()-1);
        track=last.track;
        return last;
    }
    void player(String text,String uid) throws Exception {
        JSONObject msg=new JSONObject().put("who","user").put("content",text);
        if(group) SceneAccess.stamp(msg,new JSONArray(uid.isEmpty()?party:Collections.singleton(uid)),uid);
        log.add(msg);
    }
    PlotView view(String uid,int end,StoryDay.Moment when) {
        Collection<String> audience=!group ? null : uid.isEmpty()?party:Collections.singleton(uid);
        return new PlotView(new PlotSnapshot(raw,group,log),names,audience,uid,end,when);
    }
    String ask(String uid,String query) {
        return view(uid,log.size(),null).prompt(query,1400);
    }
    private void mystery() throws Exception {
        player("把萤石藏在东塔，暗号鹿鸣","uid_a");
        Draft start=draft(CLUE,"萤石在东塔").addressed(PERSON,Collections.singleton("uid_a")).source(log,0);
        start.subject="绝密鹿鸣";
        Entry first=add(start,true);
        String before=ask("uid_a","石头在哪");
        has(before,"东塔","绝密鹿鸣");
        excludes(before,"uid_a",first.id);
        check(ask("uid_b","在哪").isEmpty(),"private leak to B");
        check(ask("","在哪").isEmpty(),"private leak to group");
        reject(()->book().append(start.addressed(ROOM,party),"",log));
        reject(()->book().append(start.addressed(PERSON,Collections.singleton("uid_b")),"",log));
        player("【次日】天刚破晓。","");
        Draft story=draft(CLUE,"据说在西塔").addressed(PERSON,Collections.singleton("uid_b"));
        story.mode=DOUBT; story.by="uid_c"; story.via=first.id;
        reject(()->book().append(story,track,log));
        story.by="uid_a";
        Entry told=add(story,false);
        String b=ask("uid_b","谁说过塔");
        has(b,"西塔","阿岚","尚未核实");
        excludes(b,"东塔","鹿鸣","萤石","uid_a","uid_b",told.id,first.id);
        check(before.equals(ask("uid_a","石头在哪")),"A's view changed without new evidence");
        check(view("uid_b",1,null).prompt("",1000).isEmpty(),"report leaked before transfer");
        check(ask("","塔").isEmpty(),"both knowing a different version is not a public grant");
        names.put("uid_a","岚姐");
        names.put("uid_c","阿岚");
        has(ask("uid_b","哪座塔"),"岚姐","西塔");
        check(ask("uid_c","消息").isEmpty(),"inherited a reused name");
        player("旅店门口见。","");
        Draft correction=draft(CLUE,"地点其实是北塔").addressed(PERSON,Collections.singleton("uid_b"));
        correction.mode=CLARIFY;
        add(correction,false);
        has(ask("uid_b","转述"),"北塔","澄清");
        excludes(ask("uid_b","转述"),"西塔","东塔","鹿鸣");
        String diary=view("uid_b",2,null).forDiary(1,new JSONArray()).toString();
        has(diary,"西塔"); excludes(diary,"东塔","北塔","鹿鸣");
        String old=raw;
        raw=book().undo(track);
        has(ask("uid_b","塔"),"西塔");
        raw=book().toggle(track);
        check(ask("uid_b","信息").isEmpty(),"paused report recalled");
        raw=book().toggle(track);
        has(ask("uid_b","塔"),"西塔");
        raw=old;
        Draft publicVersion=draft(CLUE,"塔楼已封锁");
        publicVersion.mode=RELAY;
        add(publicVersion,false);
        has(ask("","塔"),"塔楼已封锁");
        excludes(ask("","塔"),"东塔","西塔","北塔","鹿鸣","萤石");
        List<String> returned=Arrays.asList("uid_a","uid_b","uid_c");
        PlotView stage=new PlotView(new PlotSnapshot(raw,true,log),names,returned,"",3,null);
        check(stage.prompt("塔",1024).isEmpty(),"returnee learned absence");
        raw=book().prefix(3);
        has(ask("uid_b","塔"),"西塔");
        excludes(ask("uid_b","塔"),"北塔","封锁");
        raw=old;
        log.get(0).put("favorite",true);
        has(ask("uid_a","石头"),"鹿鸣");
        log.get(0).put("content","原话已修改");
        check(ask("uid_a","石头").isEmpty(),"stale source");
        check(ask("uid_b","塔").isEmpty(),"stale indirect evidence");
        raw=book().delete(track);
        check(book().size()==0,"deletion failed");
        System.out.println("PASS plot knowledge, private reports, clarification, evidence and branch boundaries");
    }
    private static StoryDay.Moment when(String date,String time) {
        return new StoryDay.Moment(date,time,"",false);
    }
    private void world() throws Exception {
        PlotTime leap=PlotTime.parse("2028年2月28日","晚上九点半").plus(1);
        check("2028-02-29 21:30".equals(leap.label()),"leap day");
        check(!leap.reached(PlotTime.parse("2028-02-29","")),"unknown hour");
        check(!leap.reached(PlotTime.parse("第90天","23:00")),"mixed epoch");
        reject(()->PlotTime.parse("2027-02-29",""));
        reject(()->PlotTime.parse("第0天","08:00"));
        reject(()->PlotTime.parse("第1天","24:10"));
        Draft rain=draft(SCENE,"阵雨停了");
        rain.due=leap;
        add(rain,true);
        Draft surprise=draft(SCENE,"突然起雾");
        surprise.due=PlotTime.parse("2028-03-01","15:00");
        add(surprise,true);
        Draft appointment=draft(PROMISE,"和明溪在钟楼会合");
        appointment.due=leap;
        add(appointment,true);
        for (String clock:new String[]{"21:29","","黄昏","21:30","21:31"}) {
            boolean hit=clock.equals("21:30") || clock.equals("21:31");
            PlotView view=view("",0,when("2028-02-29",clock));
            JSONObject state=new JSONObject().put("环境与天气","下雨");
            view.apply(state);
            check((hit?"阵雨停了":"下雨").equals(state.getString("环境与天气")),"schedule "+clock);
            check(view.dueCount()==(hit?1:0),"due count "+clock);
            excludes(view.prompt("赴约",600),"突然起雾");
            if (clock.equals("21:31")) has(view.prompt("约定",1000),"时间已过，结果未知");
        }
        JSONObject finalState=new JSONObject();
        view("",0,when("2028-03-02","")).apply(finalState);
        has(finalState.toString(),"突然起雾");
        appointment.state="已兑现";
        appointment.text="明溪已见到我";
        add(appointment,false);
        PlotView after=view("",0,when("2028-03-02",""));
        check(after.dueCount()==0,"resolved reminder");
        has(after.prompt("明溪的约定",600),"已兑现");
        excludes(after.prompt("明溪的约定",600),"待兑现");
        Draft arc=draft(ARC,"在仓库找到信");
        arc.subject="失踪的水手";
        add(arc,true);
        arc.text="出发前往盐岛";
        add(arc,false);
        has(ask("","回顾失踪的水手"),"在仓库找到信","出发前往盐岛");
        Draft secret=draft(CLUE,"幕后真凶").addressed(SELF,null);
        add(secret,true);
        excludes(ask("","真凶"),"幕后真凶");
        System.out.println("PASS story deadlines, unknown clocks, future surprises, confirmed outcome and arc recap");
    }
    private void transfer() throws Exception {
        Draft item=draft(ITEM,"装在木匣中");
        item.subject="玉簪"; item.holder="uid_a";
        add(item,true);
        String groupBefore=ask("","玉簪");
        has(groupBefore,"阿岚","玉簪");
        item.holder="uid_b"; item.text="悄悄放入口袋";
        item.addressed(PERSON,Collections.singleton("uid_b"));
        add(item,false);
        has(ask("uid_b","玉簪"),"南星","口袋");
        excludes(ask("uid_b","玉簪"),"阿岚","木匣");
        check(groupBefore.equals(ask("","玉簪")),"hidden transfer changed public prompt");
        has(ask("uid_a","玉簪"),"阿岚","木匣");
        excludes(ask("uid_a","玉簪"),"口袋","南星");
        item.state="已消耗";
        reject(()->book().append(item,track,log));
        System.out.println("PASS item ownership diverges between groups without exposing a private handoff");
    }
    public static void main(String[] args) throws Exception {
        new PlotJournalTest(true).mystery();
        new PlotJournalTest(false).world();
        new PlotJournalTest(true).transfer();
    }
}
