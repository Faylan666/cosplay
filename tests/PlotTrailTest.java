package com.cos.common;

import java.util.*;
import org.json.*;

public class PlotTrailTest {
    static void check(boolean ok,String detail) {
        if (!ok) throw new AssertionError(detail);
    }
    static JSONObject line(String name,String uid,String text) throws JSONException {
        return ReplyChoices.line("assistant",name,text).put("speakerId",uid);
    }
    public static void main(String[] args) throws Exception {
        PagedChat log=new PagedChat();
        List<String> group=Arrays.asList("a","b"), a=Collections.singletonList("a"), b=Collections.singletonList("b");
        JSONObject privateRow=line("阿岚","a","我答应过你会去萤火码头。");
        SceneAccess.stamp(privateRow,new JSONArray(a),"a");
        log.add(privateRow);
        log.add(line("阿岚","a","那年我把羽毛交给小满。").put("audience",new JSONArray(group)));
        log.add(line("阿岚","a","约定的密码是蓝色。").put("favorite",true));
        log.add(line("阿岚","a","约好在废柴巷见。").put("trailOmit",true));
        log.add(ReplyChoices.line("narrator","","旧约定在水塘边"));
        log.add(ReplyChoices.line("user","","我答应去花市"));
        for (int i=0;i<200;i++) log.add(line("小满","b","听，大海。"));
        Map<String,String> names=new HashMap<>();
        names.put("a","蒹葭"); names.put("b","小满");
        PlotTrail room=PlotTrail.scan(log,log.size(),group,"",null);
        String prompt=room.prompt("回顾前情",names,20);
        check(prompt.contains("羽毛") && prompt.contains("蒹葭"),prompt);
        for (String hidden:new String[]{"萤火码头","蓝色","废柴巷","水塘","花市","阿岚"}) check(!prompt.contains(hidden),hidden);
        check(room==PlotTrail.scan(log,log.size(),group,"",null),"no cache");
        check(!PlotTrail.scan(log,log.size(),b,"b",null).prompt("回顾前情",names,20).contains("萤火码头"),"private leak");
        PlotTrail first=PlotTrail.scan(log,log.size(),a,"a",null);
        check(first.prompt("你答应过我什么？",names,24).contains("萤火码头"),"personal quote");
        check(first.prompt("今天天气如何",names,12).isEmpty(),"irrelevant query");
        check(log.trails.size()==3,"scope count");
        for (int i=0;i<4000;i++) log.add(line("阿岚","a","我保证会在星期"+i+"出发"));
        PlotTrail next=PlotTrail.scan(log,log.size(),a,"a",null);
        check(next.highlights.size()<=512,"bounded");
        check(next.prompt("还记得萤火码头的约定吗？",names,24).contains("萤火码头"),"lost opening");
        log.subList(1,log.size()).clear();
        check(log.trails.isEmpty(),"truncation");
        privateRow.put("content","换了一句普通话");
        log.changed(0);
        check(PlotTrail.scan(log,1,a,"a",null).highlights.isEmpty(),"edit");
        log.clear();
        JSONObject voice=line("阿岚","a","我答应过明天一起去看河灯");
        SceneAccess.stamp(voice,new JSONArray(group),"");
        log.add(voice);
        for (int i=0;i<100;i++) log.add(privateRow);
        check(PlotTrail.scan(log,log.size(),group,"",null).prompt("回顾",names,12).isEmpty(),
                "private traffic changed public quote position");
        System.out.println("PASS character replay visibility, role IDs, recent window, provenance and compaction");
    }
}
