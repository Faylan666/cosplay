package com.cos.common;

import java.util.*;
import org.json.*;

public final class WorldStateTest {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("PASS " + what);
    }

    private static JSONObject player(String text) { return ReplyChoices.line("user", "", text); }

    public static void main(String[] args) throws Exception {
        JSONObject initial = WorldState.extract("3月18日晚上八点，我在学校，外面下雨了。");
        check("学校".equals(initial.optString("所在地点")) && "3月18日".equals(initial.optString("剧情日期"))
                && "晚上八点".equals(initial.optString("剧情时间")) && initial.has("环境与天气"), "clock and location");
        JSONObject mixed = WorldState.extract("我在咖啡馆，刚准备吃饭");
        check("咖啡馆".equals(mixed.optString("所在地点")) && mixed.has("未完成事件")
                && !mixed.has("已完成事件"), "separate current clause from plans");
        check("下午3点05分".equals(WorldState.extract("现在是下午3点05分").optString("剧情时间")),
                "keep explicit minutes");
        check(!WorldState.extract("我有一点累").has("剧情时间") &&
                !WorldState.extract("时间是26:99").has("剧情时间"), "avoid false clock readings");
        JSONObject promise = WorldState.extract("约好明天晚上九点我在公园等你");
        check(promise.length() == 1 && promise.has("后续约定"), "plans cannot advance the clock");
        JSONObject draft = WorldState.merge(initial, promise);
        draft = WorldState.merge(draft, WorldState.extract("刚准备吃饭"));
        draft = WorldState.merge(draft, WorldState.extract("林受伤了，手里拿着雨伞"));
        check(draft.has("人物状态") && draft.has("随身物品") && draft.has("未完成事件")
                && !draft.has("已完成事件") && !initial.has("后续约定")
                && "学校".equals(draft.optString("所在地点")), "independent snapshots and unfinished events");
        draft.put("未完成事件", "准备吃饭\n等车");
        JSONObject complete = WorldState.complete(draft, 4, "准备吃饭", "已经吃完饭");
        check("等车".equals(complete.optString("未完成事件")) && "已经吃完饭".equals(complete.optString("已完成事件"))
                && draft.optString("未完成事件").contains("吃饭") && complete.has("后续约定"), "move a single task");
        check(WorldState.complete(draft, 4, "准备吃饭", "") == null &&
                WorldState.complete(draft, 4, "准备吃饭", String.join("", Collections.nCopies(201, "字"))) == null,
                "no loss on invalid result");
        List<JSONObject> log = new ArrayList<>();
        log.add(player("我在车站"));
        for (int i = 0; i < 120; i++) log.add(player("嗯"));
        log.add(player("我现在在学校"));
        log.add(player("如果我在家里"));
        log.add(player("还在下雨了吗？"));
        log.add(player("她说“我在家里”"));
        log.add(player("我在餐厅").put("privateTo", "a"));
        log.add(player("我在展馆").put("limitedAudience", true));
        log.add(player("我在公园").put("audience", new JSONArray().put("a")));
        log.add(player("我的密码是秘密，我在家里"));
        log.add(ReplyChoices.line("char", "林", "我在家里"));
        log.add(ReplyChoices.line("narrator", "", "我在家里"));
        List<WorldState.Candidate> candidates = WorldState.candidates(log, Arrays.asList("a", "b"));
        check(candidates.size() == 1 && candidates.get(0).number == 122
                && "学校".equals(candidates.get(0).changes.optString("所在地点")), "visibility, source and uncertainty");
        check(WorldState.candidates(log, null).size() == 1, "solo blocks scoped sources");
    }
}
