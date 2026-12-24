package com.cos.common;

import org.json.*;
import java.util.*;

public class StoryClockTest {
    private static JSONObject player(String s) throws JSONException {
        return new JSONObject().put("who","user").put("content",s);
    }
    private static void equal(Object expected,Object actual) {
        if (!expected.equals(actual)) throw new AssertionError(expected+" != "+actual);
    }
    private static StoryDay.Moment check(String expected,String... lines) throws Exception {
        PagedChat rows=new PagedChat();
        for (String line:lines) rows.add(player(line));
        StoryDay.Moment now=new StoryDay.Clock(rows,null,"",null).moment(rows.size());
        equal(expected,(now.day+" "+now.time).trim());
        return now;
    }
    public static void main(String[] args) throws Exception {
        String ask="一周过去了，下午三点。现在几号了？";
        StoryDay.Moment now=check("2028-03-09 15:00","【2028年2月28日 19:00】第一次见面",
                "次日早晨，今天几号？","两天后，我提前到了。",ask);
        JSONArray turn=new JSONArray().put(new JSONObject()).put(player("旧对话"))
                .put(new JSONObject().put("role","user").put("content",ask));
        JSONArray focused=StoryDay.focus(turn,now.day,ask);
        equal(3,focused.length());
        equal(true,focused.getJSONObject(2).getString("content").contains("2028-03-09"));
        equal(ask,turn.getJSONObject(2).getString("content"));
        String start="【2028年2月28日 23:45】我们初遇在车站";
        check("2028-02-29 00:15",start,"半小时后，雨停了。");
        check("2028-03-01 00:45",start,"二十五小时后，我回来了。");
        check("2028-03-06",start,"一周过去了。");
        check("2028-03-13 21:30",start,"两星期后晚上九点半，回来了。");
        equal("凌晨 01:15",check("2029-01-01 01:15","【2028-12-31 22:15】","3个小时后").displayTime());
        check("第3天 02:00","【第1天 22:00】","28小时后");
        check("2028-02-29 早晨",start,"睡了一觉，醒来。");
        check("第1天 睡醒后（时刻未定）","【第1天 下午】","睡了一觉。");
        check("2028-02-28 几小时后（时刻未定）",start,"几小时后，我到了。");
        check("2028-02-28 23:45",start,"【倒叙】2023年1月1日","一周后，我们再出发。",
                "三小时后见！","下午三点，我们去车站。","2027-02-29","【回忆】昨天晚上","次日早晨要去吗？",
                "回忆起2024年8月","假如睡了一觉","【25:99】","【2027年1月1日（回忆）】");
        check("2028-02-28 23:45",start,"【2018年1月1日 12:00】（倒叙）旧事","3月1日，见面。");
        equal("睡了一觉，雨停了。",StoryDay.forDiary("睡了一觉，雨停了。"));
        equal("半小时后，回家。",StoryDay.forDiary("半小时后，回家。"));
        equal(true,check("2028-02-27",start,"【2028年2月27日】").warning.contains("日期倒退"));
        equal(true,check("2028-02-28 09:00",start,"【09:00】").warning.contains("时刻倒退"));
        equal(true,check("2028-02-29 早晨",start,"次日早晨","第二天早晨").warning.contains("重复换日"));
        check("2028-03-01",start,"次日，我到了。","再见。","次日，雨停了。");
        check("2028-03-01",start,"次日，雨停了。","次日，我离开了。");
        System.out.println("PASS story clock, leap day, dayparts, ambiguity, duplicate and reverse transitions");

        PagedChat rows=new PagedChat();
        rows.add(player(start));
        rows.add(player("三小时后，我们约定在码头见。").put("privateTo","a"));
        rows.add(player("【2030-02-01】").put("who","assistant"));
        List<String> all=Arrays.asList("a","b");
        StoryDay.Clock shared=new StoryDay.Clock(rows,all,"",null);
        equal("23:45",shared.moment(3).time);
        equal("02:45",new StoryDay.Clock(rows,Collections.singletonList("a"),"a",null).moment(3).time);
        equal("23:45",new StoryDay.Clock(rows,Collections.singletonList("b"),"b",null).moment(3).time);
        JSONArray timeline=new JSONArray().put(new JSONObject().put("dateFrom",3)
                .put("剧情日期","2028-02-28").put("剧情时间","上午十点半").put("未完成事件","未来"));
        rows.add(player("两小时后，到了。"));
        StoryDay.Clock manual=new StoryDay.Clock(rows,all,"",timeline);
        equal("12:30",manual.moment(4).time);
        equal("上午十点半",manual.moment(3).time);
        equal("23:45",manual.moment(2).time);
        rows.add(player("次日早晨，回来。"));
        timeline.put(new JSONObject().put("dateFrom",5).put("剧情日期","未来"));
        JSONObject branch=PlotBranch.fork(new JSONObject().put("timeline",timeline.toString()).put("messages",new JSONArray(rows)),4);
        equal(false,branch.toString().contains("未来"));
        equal("12:30",new StoryDay.Clock(rows,all,"",new JSONArray(branch.getString("timeline"))).moment(4).time);
        System.out.println("PASS audience, manual time boundary, history and branch clock");

        JSONArray diaries=new JSONArray().put(new JSONObject().put("ownerId","a").put("role","林")
                .put("storyDay","2028-02-29").put("content","秘密").put("sources",DiarySource.capture(rows,1,2)))
                .put(new JSONObject().put("storyDay","2028-02-28").put("role","林").put("ownerId","a")
                        .put("content","共享日记").put("sources",DiarySource.capture(rows,0,1)))
                .put(new JSONObject().put("date","2030-01-01").put("content","现实日期"));
        EventMemory index=EventMemory.scan(rows,rows.size(),all,"",null,null);
        StoryCalendar calendar=new StoryCalendar(index,diaries.toString(),rows,all,"",null);
        equal(1,calendar.days.size());
        equal(2,calendar.days.get("2028-02-28").size());
        List<String> own=Collections.singletonList("a");
        index=EventMemory.scan(rows,rows.size(),own,"a",null,null);
        calendar=new StoryCalendar(index,diaries.toString(),rows,own,"a",null);
        equal(2,calendar.days.get("2028-02-29").size());
        equal(false,calendar.days.containsKey("2030-01-01"));
        System.out.println("PASS story calendar, private diary and event visibility");
    }
}
