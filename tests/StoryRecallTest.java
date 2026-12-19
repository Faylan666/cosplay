package com.cos.common;

import org.json.*;
import java.util.*;

public final class StoryRecallTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        System.out.println("PASS " + message);
    }

    private static JSONObject user(String text) throws Exception {
        return new JSONObject().put("role", "user").put("content", text);
    }

    public static void main(String[] args) throws Exception {
        List<JSONObject> history = new ArrayList<>();
        history.add(user("我计划去海边，还没出发。").put("otherReplies", new JSONArray().put("我已经回来了")));
        history.add(ReplyChoices.line("char", "林", "答应你先看天气。"));
        history.add(ReplyChoices.line("char", "林", "答应你先看天气。"));
        history.add(user("记得密码是青柠"));
        for (int i = 0; i < 23; i++) history.add(user("近况" + i));
        history.add(user("海边的天气怎么样？"));
        int end = history.size();
        history.add(ReplyChoices.line("char", "林", "废弃候选"));
        String before = new JSONArray(history).toString();
        String recap = StoryRecall.summary(history, end, 24);
        check(recap.contains("玩家「我计划去海边，还没出发。」") && recap.contains("林「答应你先看天气。」")
                && recap.indexOf("去海边") < recap.indexOf("答应"), "quote plans in order, keep speaker and tense");
        check(!recap.contains("青柠") && !recap.contains("近况") && !recap.contains("已经回来了") && !recap.contains("废弃候选")
                && recap.indexOf("答应") == recap.lastIndexOf("答应"), "exclude window, alternatives and duplicates");
        check(new JSONArray(history).toString().equals(before) && StoryRecall.summary(history, 24, 24).isEmpty(),
                "read only, no quotes within history window");
        SceneAccess.stamp(history.get(0), new JSONArray().put("a"), "a");
        for (int i = 1; i <= 2; i++) SceneAccess.stamp(history.get(i), new JSONArray().put("a"), "");
        List<JSONObject> shared = SceneAccess.view(history, Arrays.asList("a","b"), "", false);
        check(StoryRecall.summary(shared, shared.size(), 24).isEmpty(), "no private or absence quotes in public");
        List<JSONObject> privateA = SceneAccess.view(history, Collections.singleton("a"), "a", false);
        check(StoryRecall.summary(privateA, end, 24).contains("还没出发"), "recipient can recall their own conversation");
        history.clear();
        String same = "约定周末见";
        JSONObject dm = user(same);
        SceneAccess.stamp(dm, new JSONArray().put("member-a"), "member-a");
        JSONObject restricted = user(same).put("limitedAudience", true);
        SceneAccess.stamp(restricted, new JSONArray().put("member-a"), "");
        history.add(dm);
        history.add(restricted);
        history.add(ReplyChoices.line("assistant", "林", same));
        history.add(ReplyChoices.line("assistant", "林", same));
        history.add(user("记得约定吗？"));
        List<JSONObject> personal = SceneAccess.recent(history, Collections.singleton("member-a"), "member-a", 5, 5);
        recap = StoryRecall.summary(personal, personal.size(), 1);
        check(recap.contains("【私聊】玩家「" + same + "」") && recap.contains("【群聊·你在场】玩家「" + same + "」")
                && recap.contains("林「" + same + "」") && recap.split(same, -1).length == 4
                && !recap.contains("member-a"), "keep distinct speakers and channels without audience IDs");
        List<JSONObject> other = SceneAccess.recent(history, Collections.singleton("member-b"), "member-b", 5, 5);
        recap = StoryRecall.summary(other, other.size(), 1);
        check(!recap.contains("玩家「") && !recap.contains("私聊") && !recap.contains("群聊·你在场")
                && recap.contains("林「" + same + "」"), "a hidden source cannot be inferred from a duplicate");
        history.clear();
        history.add(user("喜欢旧记忆"));
        for (int i = 0; i < 2000; i++) history.add(user("喜欢" + i + "号色"));
        StringBuilder longText = new StringBuilder("海边的天气");
        while (longText.length() < 139) longText.append('晴');
        history.add(user(longText + "🌙"));
        history.add(user("海边的天气如何"));
        recap = StoryRecall.summary(history, history.size(), 1);
        check(!recap.contains("旧记忆") && recap.contains("海边的天气") && recap.length() < 1000
                && recap.split("「").length == 6 && !recap.contains("\ud83c"), "bounded relevance ranking and surrogate-safe cut");
        history.clear();
        for (int i = 0; i < 8; i++) history.add(user("演出集合地点在旧剧场，第" + i + "排。"));
        StringBuilder noise = new StringBuilder();
        for (int i = 0; i < 2600; i++) noise.append("🌳");
        history.add(user(noise + "更正一下，集合地点改到白塔门口。"));
        history.add(user("验证码" + noise + "更正一下，集合地点改到西门。"));
        history.add(user("演出集合地点在哪？"));
        recap = StoryRecall.summary(history, history.size(), 1);
        check(recap.contains("集合地点改到白塔门口") && !recap.contains("西门")
                && recap.lastIndexOf("白塔门口") > recap.lastIndexOf("旧剧场") && recap.length() < 1000,
                "long-message corrections outrank repeated stale details, sensitive rows excluded in full");
        check(recap.equals(new String(recap.getBytes("UTF-8"), "UTF-8")), "no broken emoji in long excerpts");
        history.clear();
        history.add(user("我叫小栀，以后都这样叫我。"));
        history.add(user("我的名字是什么？"));
        check(StoryRecall.summary(history, 2, 1).contains("小栀"), "retrieve name by topic without literal overlap");
        history.clear();
        history.add(user("蓝鲸音乐会入口在东门。"));
        history.add(ReplyChoices.line("char", "林", "收到。"));
        history.add(user("说错了，换成北门。"));
        for (int i = 0; i < 8; i++) history.add(user("计划整理书架" + i));
        history.add(user("蓝鲸音乐会入口在哪？"));
        recap = StoryRecall.summary(history, history.size(), 1);
        check(recap.contains("蓝鲸音乐会入口在东门") && recap.indexOf("换成北门") > recap.indexOf("在东门")
                && recap.split("「").length == 6, "retain terse follow-up corrections within five excerpts");
        history.set(2, user("更正，密码是北门。"));
        check(!StoryRecall.summary(history, history.size(), 1).contains("北门"), "follow-ups also respect sensitive filtering");
    }
}
