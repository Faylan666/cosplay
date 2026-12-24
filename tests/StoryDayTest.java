package com.cos.common;

import java.util.*;
import org.json.*;

public class StoryDayTest {
    private static void equal(Object want,Object actual) {
        if (!want.equals(actual)) throw new AssertionError(want+" != "+actual);
    }
    private static JSONObject line(String text) throws Exception {
        return new JSONObject().put("who","user").put("content",text);
    }
    public static void main(String[] args) throws Exception {
        String day="2028-02-28";
        equal(true,StoryDay.forChat("三天后，我到了。").startsWith("三天已经过去，我到了。"));
        equal("三天后，我们再出发。",StoryDay.forChat("三天后，我们再出发。"));
        equal(true,StoryDay.dateOnly("现在剧情里是哪一天？只回答剧情日期。"));
        equal(false,StoryDay.dateOnly("现在帮我回忆上次见面，只回答日期。"));
        equal(false,StoryDay.dateOnly("今天要做什么？"));
        for (String plan:new String[]{"明天去看海。","想起昨天的事。","如果第二天下雨","三天后见！","三天后，我们再出发。",
                "次日是假日吗？","上次说的第二天早上","“次日，天亮了”","2/3 的蛋糕","2027-02-29，我回来了。"})
            equal(day,StoryDay.advance(day,plan));
        equal("2028-02-29",StoryDay.advance(day,"（第二天清晨）我还没出发。"));
        equal("2028-03-02",StoryDay.advance(day,"三天后，我到了。"));
        equal("2027-01-01",StoryDay.advance("2026-12-31","翌日早上，我醒了。"));
        equal("第24天",StoryDay.advance("第3天","二十一天后，见到了。"));
        equal("第2天",StoryDay.advance("第7天","【第2天】回到营地"));
        equal("2026-12-31",StoryDay.advance("","2026年12月31日，我们约好明天见。"));
        equal("3月1日",StoryDay.advance("3月1日","我们约好明天见。"));
        System.out.println("PASS leap day, rollover, relative jumps, references and plans");

        List<JSONObject> log=Arrays.asList(line("第一天，见面。"),line("第二天清晨，出发。"),
                line("三天后，我回来了。"),line("翌日，我在家。").put("who","char"));
        List<DiaryBatch> jobs=DiaryBatch.plan(log,0,4,20,"梅",null,5);
        equal(3,jobs.size());
        equal(true,DiaryBatch.crossedDay(log,0,null,null));
        equal(false,DiaryBatch.crossedDay(log,2,null,null));
        equal(false,DiaryBatch.crossedDay(Arrays.asList(line("第一天，问好"),line("明天再见！")),0,null,null));
        equal("第1天",jobs.get(0).storyDay);
        equal("第2天",jobs.get(1).storyDay);
        equal("第5天",jobs.get(2).storyDay);
        equal(4,jobs.get(2).end);
        equal("第5天",DiaryBatch.plan(log,2,4,20,"梅",null,1).get(0).storyDay);
        DiaryBatch last=jobs.get(2);
        String request=DiaryPrompt.build("test","梅","舟",last.transcript,0,last.storyDay).toString();
        equal(true,request.contains("第5天") && !request.contains("三天后"));
        equal(true,last.transcript.toString().contains("三天后"));
        equal(last.transcript.toString(),DiarySource.resolve(log,last.sources,"梅",false).toString());
        System.out.println("PASS daily boundaries, resume, immutable sources and prompt");

        PagedChat paged=new PagedChat();
        paged.addAll(log);
        JSONArray timeline=new JSONArray().put(new JSONObject().put("dateFrom",2).put("剧情日期",day));
        StoryDay.Clock clock=new StoryDay.Clock(paged,null,"",timeline);
        equal("2028-03-02",clock.at(4));
        equal(day,clock.at(2));
        equal("第2天",clock.row(1));
        equal("第1天",clock.at(1));
        paged.subList(2,4).clear();
        paged.add(line("另一个结局"));
        equal(day,new StoryDay.Clock(paged,null,"",timeline).at(3));
        paged.get(2).put("content","三天后，出发");
        paged.changed(2);
        equal("2028-03-02",new StoryDay.Clock(paged,null,"",timeline).at(3));
        paged.clear();
        paged.add(line("你好"));
        equal("",new StoryDay.Clock(paged,null,"",null).at(1));
        System.out.println("PASS world date takes effect at its own boundary, rewind and reset");

        List<JSONObject> lines=Arrays.asList(line("第一天，出门。"),line("【第9天】秘密").put("privateTo","a"),
                line("还在门口。"),line("【第8天】独处").put("audience",new JSONArray().put("b")));
        equal("第1天",new StoryDay.Clock(lines,Arrays.asList("a","b"),"",null).at(4));
        equal("第9天",new StoryDay.Clock(lines,Collections.singleton("a"),"a",null).at(4));
        List<DiaryBatch> own=DiaryBatch.plan(lines,0,4,20,"梅","a",5);
        equal(3,own.size());
        equal("第1天",own.get(2).storyDay);
        equal("第8天",DiaryBatch.plan(lines,0,4,20,"舟","b",5).get(1).storyDay);
        System.out.println("PASS group and private days respect visibility");

        JSONObject entry=new JSONObject().put("date","2030-01-02").put("time","05:00:00")
                .put("storyDay",day).put("content","雨停了");
        for(String data:new String[]{DiaryText.export(Collections.singletonList(entry)),entry.toString()}) {
            JSONObject loaded=DiaryText.parse(data).get(0);
            equal(day,loaded.getString("storyDay"));
            equal("2030-01-02",loaded.getString("date"));
        }
        System.out.println("PASS dual dates in text and JSON diaries");
    }
}
