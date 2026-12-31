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
    private void conditional() throws Exception {
        player("【第1天】","");
        Draft arc=draft(ARC,"寻找最后一张海图");
        Entry start=add(arc,true);
        Draft effect=draft(SCENE,"暗礁旁亮起三盏灯");
        effect.state="当前事件";
        effect.due=PlotTime.parse("第2天","18:00");
        effect.gate=start.id;
        effect.outcome="已完结";
        Entry schedule=add(effect,true);
        StoryDay.Moment early=when("第2天","17:59"),late=when("第2天","18:05");
        check(view("",1,late).latest(schedule.id)==null,"future knowledge without completed arc");
        player("找到了","uid_a");
        track=start.id;
        arc.state="已完结";
        arc.text="从书房找到了海图";
        arc.addressed(PERSON,Collections.singleton("uid_a"));
        add(arc,false);
        check(view("uid_a",2,early).latest(schedule.id)==null,"future revealed");
        check(view("uid_a",2,late).latest(schedule.id)!=null,"condition should activate privately");
        check(view("uid_b",2,late).latest(schedule.id)==null,"inferred a private completion");
        check(view("",2,late).latest(schedule.id)==null,"group inferred a private completion");
        Draft rumor=draft(ARC,"听说海图找到了");
        rumor.mode=DOUBT;
        add(rumor,false);
        check(view("",2,late).latest(schedule.id)==null,"a rumour triggered the world");
        arc.addressed(ROOM,party);
        add(arc,false);
        JSONObject world=new JSONObject();
        view("",2,late).apply(world);
        has(world.toString(),"暗礁旁亮起三盏灯");
        raw=book().undo(start.id);
        check(view("",2,late).latest(schedule.id)==null,"undo did not untrigger the effect");
        check(book().dependents(start.id)==1,"wrong dependent count");
        raw=book().delete(start.id);
        check(book().size()==0,"orphaned condition");
        System.out.println("PASS scoped conditional world changes require witnessed progress and a known time");
    }

    private StoryCalendar calendar(String uid,StoryDay.Moment now) throws Exception {
        List<String> people=uid.isEmpty()?new ArrayList<>(party):Collections.singletonList(uid);
        EventMemory index=EventMemory.scan(log,log.size(),people,uid,null,null);
        StoryCalendar cal=new StoryCalendar(index,"[]",log,people,uid,null);
        cal.plots(view(uid,log.size(),now));
        return cal;
    }

    private void calendarScopes() throws Exception {
        Draft a=draft(CLUE,"私密原话").addressed(PERSON,Collections.singleton("uid_a"));
        a.day="第1天";
        a.subject="不传递的原始标题";
        Entry root=add(a,true);
        Draft b=draft(CLUE,"蓝灯传闻").addressed(PERSON,Collections.singleton("uid_b"));
        b.day="第3天";
        b.mode=DOUBT;
        b.by="uid_a";
        b.via=root.id;
        add(b,false);
        Draft appointment=draft(PROMISE,"按时登船");
        appointment.day="第2天";
        appointment.due=PlotTime.parse("第5天","14:10");
        add(appointment,true);
        Draft scene=draft(SCENE,"渡船停航");
        scene.day="第1天";
        scene.due=PlotTime.parse("第6天","12:00");
        add(scene,true);
        StoryDay.Moment now=when("第4天","13:00");
        StoryCalendar room=calendar("",now);
        check(room.days.size()==2 && room.days.containsKey("第2天") && room.days.containsKey("第5天"),
                "calendar did not separate knowing a promise from the appointment day");
        check(!room.days.containsKey("第6天"),"future surprise in calendar");
        StoryCalendar privateB=calendar("uid_b",now);
        check(privateB.days.size()==3 && !privateB.days.containsKey("第1天"),"root leaked in calendar");
        StoryCalendar.Item spoken=privateB.days.get("第3天").get(0);
        has(spoken.progress,"阿岚","蓝灯传闻","尚未核实");
        excludes(spoken.progress+spoken.label,"私密原话","原始标题","uid_a",root.id);
        has(calendar("uid_a",now).days.get("第1天").get(0).progress,"私密原话");
        has(calendar("",when("第6天","12:00")).days.get("第6天").get(0).progress,"渡船停航");
        System.out.println("PASS calendar separates receipt, appointment, public projection and surprise dates");
    }

    private void limitedWindow() throws Exception {
        Draft rain=draft(SCENE,"阵雨");
        rain.due=PlotTime.parse("第2天","");
        Entry first=add(rain,true);
        Draft wind=draft(SCENE,"海上暴风");
        wind.due=PlotTime.parse("第2天","23:45");
        wind.until=wind.due.later(30);
        Entry storm=add(wind,true);
        check(storm.until.label().equals("第3天 00:15"),"cross midnight duration");
        StoryDay.Moment[] moments={when("第2天","23:44"),when("第2天","23:45"),when("第3天","00:14"),
                when("第3天","00:15"),when("第3天",""),when("第2天","23:50")};
        for (int i=0;i<moments.length;i++) {
            PlotView v=view("",0,moments[i]);
            boolean active=i==1 || i==2 || i==5;
            JSONObject state=new JSONObject().put("环境与天气","晴");
            v.apply(state);
            check((active?"海上暴风":"阵雨").equals(state.getString("环境与天气")),"window "+i);
            check((v.known(storm.id)!=null)==active,"expired or future effect escaped time range");
            check(v.known(first.id)!=null,"base scene lost");
        }
        wind.until=wind.due;
        reject(()->add(wind,true));
        wind.until=PlotTime.parse("2028-04-01","");
        reject(()->add(wind,true));
        wind.due=PlotTime.parse("第2天","");
        wind.until=PlotTime.parse("第2天","00:00");
        reject(()->add(wind,true));
        wind.kind=CLUE;
        wind.due=PlotTime.NONE;
        reject(()->add(wind,true));
        check("距离约定还剩1小时40分钟".equals(PlotTime.parse("第2天","19:00").until(
                PlotTime.parse("第2天","17:20"))),"computed hours");
        System.out.println("PASS temporary scenes revert, overlap, midnight, rewind, unknown hours and clock distance");
    }

    private void focused() throws Exception {
        Draft key=draft(ITEM,"放在衣兜里");
        key.subject="黄铜钥匙"; key.holder="uid_a";
        add(key,true);
        Draft film=draft(ITEM,"刚交给南星");
        film.subject="备用底片"; film.holder="uid_b";
        add(film,true);
        Draft silver=draft(ITEM,"锁箱用");
        silver.subject="银钥匙"; silver.holder="uid_b";
        add(silver,true);
        excludes(ask("","谁拿着黄铜钥匙？"),"银钥匙","锁箱用");
        has(ask("","黄铜钥匙和银钥匙在哪里？"),"银钥匙","黄铜钥匙");
        String named=ask("","现在谁拿着底片？");
        has(named,"备用底片","南星");
        excludes(named,"钥匙","阿岚");
        has(ask("","谁拿着钥匙和底片？"),"备用底片","黄铜钥匙");
        has(ask("","谁拿着哪些物品？"),"备用底片","黄铜钥匙");
        Draft appointment=draft(PROMISE,"首次约见时玩家迟到了");
        appointment.subject="交接"; appointment.state="已失约";
        appointment.due=PlotTime.parse("2028-02-28","19:00");
        add(appointment,true);
        appointment.addressed(PERSON,Collections.singleton("uid_a"));
        appointment.state="已取消"; appointment.text="天台的私约取消";
        add(appointment,false);
        appointment.addressed(ROOM,party);
        appointment.due=PlotTime.parse("2028-02-29","11:00");
        appointment.state="已兑现"; appointment.text="在书店完成补约";
        add(appointment,false);
        String difference=ask("","这次与上次结果有何不同？");
        has(difference,"已失约","已兑现","在书店完成补约");
        excludes(difference,"天台","已取消");
        String recap=ask("","能回顾一下交接约定吗？");
        has(recap,"已失约","已兑现","在书店完成补约","2028-02-28");
        excludes(recap,"天台","已取消");
        excludes(ask("","交接完成了吗？"),"天台","已取消","已失约");
        has(ask("uid_a","回顾失约和补约"),"天台","已取消","已兑现");
        System.out.println("PASS specific item questions and witnessed prior outcomes");
    }

    private static void suggestions() throws Exception {
        PlotTime now=PlotTime.parse("2028-02-28","23:50");
        check(now.later(30).label().equals("2028-02-29 00:20"),"clock rollover");
        check(PlotTime.parse("第3天","").later(30)==PlotTime.NONE,"invented an hour");
        check(PlotHints.due("我们约好明晚七点见",now).label().equals("2028-02-29 19:00"),"missed 明晚");
        check(PlotHints.due("下周同一时间再来",now).label().equals("2028-03-06 23:50"),"next week");
        check(PlotHints.due("明天还是后天",now)==PlotTime.NONE,"ambiguous date");
        check(PlotHints.kind("如果我答应你的要求呢？").isEmpty(),"hypothetical commitment");
        check(PlotHints.kind("我的银行卡密码是一条线索").isEmpty(),"sensitive");
        check(ITEM.equals(PlotHints.kind("我把纸条交给你。")),"handoff");
        for (String line:new String[]{"我还没把铜钥匙还给你","我没交给他","如果交给我","梦见丢失钥匙","你放在抽屉里了吗？","听说他弄丢了钥匙"})
            check(PlotHints.kind(line).isEmpty(),line);
        check(PROMISE.equals(PlotHints.kind("我明天把铜钥匙还给你。")),"future handoff");
        check(ITEM.equals(PlotHints.kind("铜钥匙放回左边抽屉了。")),"storage");
        check(PROMISE.equals(PlotHints.kind("改到明晚七点吧。")),"reschedule");
    }

    public static void main(String[] args) throws Exception {
        new PlotJournalTest(true).mystery();
        new PlotJournalTest(false).world();
        new PlotJournalTest(true).transfer();
        new PlotJournalTest(true).focused();
        new PlotJournalTest(true).conditional();
        new PlotJournalTest(false).limitedWindow();
        new PlotJournalTest(true).calendarScopes();
        suggestions();
    }
}
