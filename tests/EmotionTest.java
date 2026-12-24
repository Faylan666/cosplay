package com.cos.common;

import org.json.*;
import java.util.*;

public class EmotionTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        System.out.println("PASS "+message);
    }
    private static JSONObject player(String text) { return ReplyChoices.line("user","",text); }
    private static JSONObject reply(String text) { return ReplyChoices.line("assistant","林",text); }
    private static void turn(List<JSONObject> log,String player,String answer) {
        log.add(player(player));
        log.add(reply(answer));
    }
    private static RoleState state(JSONObject base,List<JSONObject> log) {
        return RoleState.evaluate(base,log,"林",false,false);
    }
    public static void main(String[] args) throws Exception {
        List<JSONObject> log=new ArrayList<>();
        JSONObject base=RoleState.profile(new JSONObject(),"林，慢热，喜欢修钟表。");
        String start="【2028年2月28日 23:40】我平时喝咖啡不加糖，放在窗边就好。你那边修完了吗？";
        turn(log,start,"不加糖，记住了。");
        RoleState first=state(base,log);
        check(first.familiarity==51 && first.trust==50 && first.affection==50 && first.speed==1,"habit is independent of trust and affection");
        turn(log,"两小时后，我失约了。","你那边出了什么事吗？");
        RoleState hurt=state(base,log);
        check(hurt.tension==15 && hurt.trust==46 && hurt.affection==48 && hurt.conflict.contains("守约"),"slow relationship and concrete conflict");
        turn(log,"对不起，能当作什么都没发生过吗？","不能当作没发生过。");
        RoleState sorry=state(base,log);
        check(sorry.tension<hurt.tension && sorry.trust==hurt.trust && !sorry.conflict.isEmpty(),"apology in a question reduces tension without restoring trust");
        turn(log,"对不起。","我接受你的道歉，但信任要慢慢恢复。");
        check(state(base,log).tension==sorry.tension && state(base,log).trust==hurt.trust,"qualified acceptance and repeated apologies");
        String week="一周过去了，下午三点。今天几月几号？你现在还介意那次的事吗？";
        log.add(player(week));
        RoleState pending=state(base,log);
        check(pending.mood.contains("芥蒂") && pending.prompt("林").contains("情绪：谨慎"),"pending time jump affects the prompt only");
        StoryDay.Moment time=new StoryDay.Clock(log,null,"",null).moment(log.size());
        check(time.day.equals("2028-03-07") && time.time.equals("15:00"),"elapsed scene plus question across leap day");
        log.add(reply("三月七号。"));
        RoleState cooled=state(base,log);
        check(cooled.mood.equals("谨慎") && cooled.trust==hurt.trust && cooled.tension==sorry.tension
                && !cooled.conflict.isEmpty(),"one story week cools mood, not conflict");
        turn(log,"明天我按约定准时到。","好，记得准时。");
        check(state(base,log).trust==hurt.trust,"future plan earns no repair");
        turn(log,"我按约定提前到了。","你并没有准时到。");
        check(state(base,log).trust==hurt.trust,"contradicted repair is not evidence");
        turn(log,"【2028年3月8日 15:00】我按约定准时到了，手里拿着两杯咖啡。你看到我了吗？",
                "看到了。三点整，这回没差。咖啡给我一杯吧。");
        RoleState repaired=state(base,log);
        check(repaired.trust>hurt.trust && repaired.trust<50 && repaired.tension<cooled.tension && !repaired.conflict.isEmpty(),"confirmed follow-through rebuilds trust gradually");
        turn(log,"我按约定提前到了。","准时。");
        check(state(base,log).trust==repaired.trust,"repeated repair is rate limited");
        turn(log,"我们和好吧。","我原谅你了。");
        check(state(base,log).tension==0 && state(base,log).conflict.isEmpty(),"explicit reconciliation");
        check(ReplyChoices.choose(log,1,Collections.singletonList(reply("我还没原谅你。")))
                && !state(base,log).conflict.isEmpty(),"alternative response replays the dispute");
        JSONObject carry=RoleState.newChat(base,log,"林",false);
        RoleState next=state(carry,Collections.emptyList());
        check(next.familiarity==51 && next.tension==repaired.tension && next.history().isEmpty(),"new conversation carries relationship, no turn references");
        JSONObject old=new JSONObject().put("trust",72).put("conflict","旧事").put("speed",0);
        RoleState legacy=state(RoleState.profile(old,"慢热"),Collections.emptyList());
        check(legacy.speed==0 && legacy.trust==72 && legacy.familiarity==50 && legacy.tension==25,"legacy speed and manual scores survive");
        check(state(RoleState.profile(new JSONObject(),"热情直爽"),log.subList(0,4)).tension==45,"sensitive persona");
        log.clear();
        turn(log,"我相信你。","我很开心。");
        RoleState happy=state(base,log);
        check(happy.affection>50 && happy.familiarity==50 && happy.tension==0,"affection grows separately");
        turn(log,"【倒叙】我骗了你。","我还没原谅你。");
        check(state(base,log).conflict.isEmpty(),"flashback cannot create a live dispute");
        turn(log,"你那边修完了吗？","修表还需要时间。");
        check(state(base,log).conflict.isEmpty(),"ordinary waiting is not a conflict");
        log.clear();
        turn(log,"【2028年3月2日 18:30】大家好。","你好。");
        turn(log,"半小时后见吗？","好。");
        turn(log,"半小时后，大家，今天几号几点？明天打算去哪儿？","七点。");
        check(new StoryDay.Clock(log,null,"",null).moment(log.size()).time.equals("19:00"),"question after time jump versus future plan");
        check(StoryDay.forChat("半小时后，大家，今天几号几点？").equals("半小时已经过去，大家，今天几号几点？")
                && StoryDay.forChat("半小时后见吗？").equals("半小时后见吗？")
                && StoryDay.forChat("【两小时后】出发。").equals("【两小时已经过去】出发。"),
                "elapsed time in outgoing messages never schedules a second jump");
        String line="一周过去了。你还记得吗？";
        check(ChatPerspective.groupReply("【玩家："+line+"】\n\n【私聊】林：记得。",line).equals("林：记得。")
                && ChatPerspective.groupReply("【群聊】林：好的\n【群聊·你在场】梅：我也去",line).equals("林：好的\n梅：我也去")
                && ChatPerspective.groupReply("【玩家：不同的内容】\n【旧街】",line).contains("不同的内容"),"exact prompt echoes and channel prefixes");
        log.clear();
        turn(log,"我骗了你。","我还没原谅你。");
        for(JSONObject row:log) SceneAccess.stamp(row,new JSONArray().put("a"),"a");
        turn(log,"我习惯晚上看书。","好。");
        List<String> all=Arrays.asList("a","b");
        JSONObject saved=GroupRelations.carry(new JSONObject(),log,"林","a",all,true);
        RoleState own=GroupRelations.personal(saved,Collections.emptyList(),"林","a");
        RoleState shared=GroupRelations.shared(saved,Collections.emptyList(),"林","a",all);
        check(own.tension>0 && shared.tension==0 && shared.affection==50 && own.affection<50
                && shared.familiarity>50 && !shared.prompt("林").contains("说谎"),"private dispute never enters the public baseline");
        JSONObject before=own.snapshot();
        own.familiarity=79;
        JSONObject changed=GroupRelations.correct(own.changes(saved,before),before,shared,all);
        RoleState updated=GroupRelations.shared(changed,Collections.emptyList(),"林","a",all);
        check(updated.familiarity==79 && updated.tension==0 && updated.conflict.isEmpty(),"only the edited dimension is shared");
    }
}
