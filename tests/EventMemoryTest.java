package com.cos.common;

import java.util.*;
import org.json.*;

public final class EventMemoryTest {
    static JSONObject user(String s) throws Exception {
        return new JSONObject().put("who","user").put("content",s);
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        System.out.println("PASS " + message);
    }

    static EventMemory scan(List<JSONObject> rows) {
        return EventMemory.scan(rows,rows.size(),null,"",null,null);
    }

    public static void main(String[] args) throws Exception {
        List<JSONObject> log = new ArrayList<>();
        log.add(user("【2028年3月18日】我们第一次见面在白桦车站的旧报亭。"));
        log.add(user("明晚约定在车站东门见面。"));
        log.add(user("更正，改到西门。"));
        log.add(user("次日清晨，我们大吵了一架。"));
        log.add(user("后来我们和好了。"));
        log.add(user("我的生日是8月16日。"));
        log.add(user("更正，我的生日是8月17日。"));
        log.add(user("我答应记住这个验证码123456。"));
        log.add(user("如果我们分手了怎么办？"));
        log.add(user("我们结婚了。").put("who","assistant"));
        for (int i=0; i<1500; i++) log.add(user("下雨了。"));
        log.add(user("我们第一次见面在哪里？"));
        EventMemory first = scan(log);
        String memory = first.prompt("第一次见面在哪里？");
        check(memory.contains("旧报亭") && memory.contains("西门") && !memory.contains("东门"),"cross-window recall and short correction");
        check(memory.contains("8月17日") && !memory.contains("8月16日")
                && !memory.contains("123456") && !memory.contains("结婚") && !memory.contains("分手"),"facts and exclusions");
        check(first.superseded.get(1) == 2 && first.superseded.get(5) == 6, "track correction source");
        check(first.chapters().size()==2 && first.prompt("回顾剧情").contains("2028-03-19"),"dated chapter digest");
        check(first.entries.get(0).at == 0 && first.entries.get(0).day.equals("2028-03-18"),"original source");
        check(EventMemory.context(log,log,log.size(),null,"",null,24,false,false).isEmpty(),"disabled by default");

        List<JSONObject> scope = new ArrayList<>();
        JSONObject secret = user("【2029年4月1日】我答应把红宝石交给你。");
        SceneAccess.stamp(secret,new JSONArray().put("a"),"a");
        scope.add(secret);
        JSONObject limited = user("我们初遇在湖畔。");
        SceneAccess.stamp(limited,new JSONArray().put("a"),"");
        scope.add(limited);
        scope.add(user("我们约定一起坐船。"));
        EventMemory personal = EventMemory.scan(scope,3,Collections.singletonList("a"),"a",null,null);
        EventMemory shared = EventMemory.scan(scope,3,Arrays.asList("a","b"),"",null,personal);
        EventMemory other = EventMemory.scan(scope,3,Collections.singletonList("b"),"b",null,personal);
        check(personal.prompt("").contains("红宝石") && personal.prompt("").contains("湖畔"),"private scope");
        for (EventMemory m : Arrays.asList(shared,other)) {
            String text = m.prompt("");
            check(text.contains("坐船") && !text.contains("红宝石") && !text.contains("湖畔")
                && !text.contains("2029"),"no private event or inherited date in other scopes");
        }
        scope.add(user("约定一起吃饭。"));
        EventMemory continued = EventMemory.scan(scope,4,Arrays.asList("a","b"),"",null,shared);
        check(continued.entries.size()==2 && shared.entries.size()==1, "incremental immutable replay");
        check(EventMemory.scan(scope,2,Arrays.asList("a","b"),"",null,continued).entries.isEmpty(),"no future facts after rewind");
        List<JSONObject> mixed=new ArrayList<>();
        mixed.add(user("约好在书店的东门见。"));
        JSONObject code=user("只在海边使用的暗号是靛蓝风筝。");
        SceneAccess.stamp(code,new JSONArray().put("a"),"a");
        mixed.add(code);
        mixed.add(user("我的密码也是暗号是不能记录的部分"));
        mixed.add(user("我喝乌龙，不喜欢加糖。"));
        List<String> bothMembers=Arrays.asList("a","b");
        EventMemory start=EventMemory.scan(mixed,mixed.size(),bothMembers,"",null,null);
        for (int i=0;i<1400;i++) mixed.add(secret);
        mixed.add(user("更正，改到西门。"));
        EventMemory resumed=EventMemory.scan(mixed,mixed.size(),bothMembers,"",null,start);
        EventMemory clean=EventMemory.scan(mixed,mixed.size(),bothMembers,"",null,null);
        check(resumed.prompt("约定的暗号").equals(clean.prompt("约定的暗号"))
                && resumed.prompt("").contains("西门") && !resumed.prompt("").contains("东门"),
                "a long private aside does not age or split public evidence on resume");
        check(resumed.prompt("之前我说茶里不要加什么？").contains("乌龙"),"drink preference without identical bigrams");
        EventMemory firstMember=EventMemory.scan(mixed,mixed.size(),Collections.singletonList("a"),"a",null,null);
        check(firstMember.prompt("还记得暗号吗？").contains("靛蓝风筝") && !firstMember.prompt("聊天").contains("靛蓝风筝")
                && !resumed.prompt("暗号是？").contains("靛蓝风筝") && !firstMember.prompt("暗号是？").contains("密码"),
                "a private signal is retrieved on topic only, without credentials or audience expansion");
        List<JSONObject> edits = new ArrayList<>();
        edits.add(user("我们第一次见面在竹林。").put("eventNote","初遇在海边。"));
        edits.add(user("我们约定到游乐园。").put("eventOmit",true));
        for (int i=0; i<35; i++) edits.add(user("今天晴。"));
        edits.add(user("还记得约定和第一次见面吗？"));
        String both = EventMemory.context(edits,edits,edits.size(),null,"",null,24,true,true);
        check(both.contains("海边") && !both.contains("竹林") && !both.contains("游乐园"),"legacy recap respects corrections");
        for (int i=0; i<1800; i++) log.add(user("我们约定去公园第" + i + "号门。"));
        EventMemory dense = scan(log);
        check(dense.entries.size()<=768 && dense.prompt("初遇").contains("旧报亭") && dense.select("约定").size()<=6,"bounded dense archive");
    }
}
