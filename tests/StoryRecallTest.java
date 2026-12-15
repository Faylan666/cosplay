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
        history.add(user("喜欢旧记忆"));
        for (int i = 0; i < 2000; i++) history.add(user("喜欢" + i + "号色"));
        StringBuilder longText = new StringBuilder("海边的天气");
        while (longText.length() < 139) longText.append('晴');
        history.add(user(longText + "🌙"));
        history.add(user("海边的天气如何"));
        recap = StoryRecall.summary(history, history.size(), 1);
        check(!recap.contains("旧记忆") && recap.contains("海边的天气") && recap.length() < 1000
                && recap.split("「").length == 6 && !recap.contains("\ud83c"), "bounded relevance ranking and surrogate-safe cut");
    }
}
