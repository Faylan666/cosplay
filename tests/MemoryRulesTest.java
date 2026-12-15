package com.cos.common;

import org.json.*;
import java.util.*;

public final class MemoryRulesTest {
    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    private static JSONObject user(String text) throws JSONException {
        return new JSONObject().put("who", "user").put("content", text);
    }

    public static void main(String[] args) throws Exception {
        List<JSONObject> log = new ArrayList<>();
        log.add(user("我的生日是12月1日。"));
        log.add(user("以后叫我小梅。"));
        log.add(user("如果我喜欢你呢？"));
        log.add(user("我答应明天去接你。"));
        log.add(user("我的密码是123，我喜欢音乐。"));
        log.add(user("我不喜欢香菜。"));
        log.add(user("我不喜欢香菜。"));
        log.add(ReplyChoices.line("assistant", "白", "我喜欢雨天。"));
        log.add(user("我最喜欢冬天。").put("privateTo", "a"));
        log.add(user("我最喜欢秋天。").put("audience", new JSONArray().put("a")));
        log.add(user("我最喜欢夏天。").put("audience", new JSONArray().put("a").put("b")).put("limitedAudience", true));
        log.add(user("我最喜欢春天。").put("audience", new JSONArray().put("a").put("b")));
        List<String> members = Arrays.asList("a","b");
        List<JSONObject> choices = MemoryRules.collect(log, members, true, new HashSet<>());
        check(choices.size() == 5 && choices.get(0).getInt("sourceLine") == 12,
                "local cues, recent first, reject speculation, sensitive phrases, assistant and duplicates");
        check(choices.get(2).getString("type").equals("重要约定")
                && choices.get(2).getString("text").equals("我答应明天去接你。"), "promises stay in original tense");
        for (boolean smart : new boolean[]{true, false}) {
            String all = MemoryRules.collect(log, members, smart, new HashSet<>()).toString();
            check(all.contains("春天") && !all.contains("冬天") && !all.contains("秋天") && !all.contains("夏天"),
                    "DM and limited audience excluded from " + (smart ? "smart" : "manual") + " picks");
        }
        check(MemoryRules.conflict("我的生日是12月1日。","我的生日是3月1日。")
                && MemoryRules.conflict("以后叫我小梅。","叫我冬冬。")
                && MemoryRules.conflict("我叫小龙。","我的名字是小琴。"),"profile conflict warnings");
        check(MemoryRules.conflict("玩家原话：我喜欢吃香菜。","我不喜欢香菜了。")
                && !MemoryRules.conflict("我喜欢香菜","我讨厌芹菜"),"opposite preferences require a shared subject");
        check(StoryBook.expired(new JSONObject().put("expiresAt", 1234L).put("locked",true), 1234L)
                && !StoryBook.expired(new JSONObject(), 9999999L), "expiration overrides locked and legacy stays active");
        log.clear();
        for (int i = 0; i < 300; i++) log.add(user("我喜欢红茶" + i));
        check(MemoryRules.collect(log, null, true, new HashSet<>()).size() == 20, "bounded review list");
    }
}
