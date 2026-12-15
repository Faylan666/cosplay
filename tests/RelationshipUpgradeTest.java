package com.cos.common;

import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

public final class RelationshipUpgradeTest {
    private static final List<String> ALL = Arrays.asList("a", "b");
    private static final List<String> ONE = Collections.singletonList("a");

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    private static JSONObject reply(String uid, String name, String text) throws Exception {
        return ReplyChoices.line("assistant", name, text).put("speakerId", uid);
    }

    private static void turn(List<JSONObject> log, String user, String answer,
                             List<String> audience, String direct) throws Exception {
        JSONObject player = ReplyChoices.line("user", "", user);
        JSONObject role = reply("a", "梅", answer);
        SceneAccess.stamp(player, new JSONArray(audience), direct);
        SceneAccess.stamp(role, new JSONArray(audience), direct);
        log.add(player);
        log.add(role);
    }

    private static RoleState replay(JSONObject base, List<JSONObject> log) {
        return RoleState.evaluate(base, log, "梅", false, false);
    }

    private static void dimensions() throws Exception {
        JSONObject base = new JSONObject();
        List<JSONObject> log = new ArrayList<>();
        turn(log, "我尊重你的选择。我们一起去吧。", "我同意。", ALL, "");
        RoleState state = replay(base, log);
        check(state.safety == 53 && state.rapport == 52 && state.trust == 50 && state.closeness == 50,
                "respect and agreement affect separate dimensions");
        String prompt = state.prompt("梅");
        check(prompt.contains("相处安全感") && prompt.contains("合作默契")
                && !prompt.contains("53") && !prompt.contains("52"), "prompt describes levels without scores");
        check(state.history().contains("安心↑") && state.history().contains("默契↑")
                && state.snapshot().getJSONArray("events").length() == 1, "one event summarizes both changes");
        JSONObject before = state.snapshot();
        state.hideScores = true;
        JSONObject prefs = state.changes(base, before);
        log.get(1).put("content", "我不同意。");
        state = replay(prefs, log);
        check(state.hideScores && state.rapport == 48 && state.history().contains("默契↓")
                && !state.history().contains("默契↑"), "hiding scores still replays edited replies");
        for (String answer : new String[]{"如果我同意呢？", "她说我同意。", "“我同意”是台词。", "再说吧。"}) {
            log.get(1).put("content", answer);
            check(replay(base, log).rapport == 50, "no agreement from " + answer);
        }
        log.clear();
        for (int i = 0; i < 10; i++) turn(log, "你必须听我的。", "嗯。", ALL, "");
        state = replay(base, log);
        JSONArray events = state.snapshot().getJSONArray("events");
        check(state.safety == 44 && !state.conflict.isEmpty(), "repeated pressure does not stack");
        check(events.length() == 8 && events.getString(0).contains("第3轮")
                && events.getString(7).contains("第10轮"), "bounded event history");
        JSONObject next = RoleState.newChat(base, log, "梅", false);
        check(next.getInt("after") == 0 && next.getJSONArray("events").length() == 0
                && next.getInt("safety") == 44 && !next.getString("conflict").isEmpty(),
                "new chat retains relationship and clears turn references");
        log.clear();
        for (int i = 0; i < 3; i++) turn(log, "嗯。", "嗯。", ALL, "");
        check(replay(next, log).mood.equals("谨慎") && !replay(next, log).conflict.isEmpty(),
                "settling mood does not resolve a dispute");
        turn(log, "我尊重你的选择。", "我很开心。", ALL, "");
        RoleState locked = replay(new JSONObject().put("locked", true), log);
        check(locked.history().isEmpty() && locked.safety == 50 && locked.mood.isEmpty(), "locked state");
    }

    private static void cooling(int speed, int gain, int duration) throws Exception {
        List<JSONObject> log = new ArrayList<>();
        JSONObject base = new JSONObject().put("speed", speed);
        turn(log, "我尊重你的选择。", "我很开心。", ALL, "");
        RoleState initial = replay(base, log);
        check(initial.safety == 50 + gain && initial.mood.equals("开心"), "role reaction at speed " + speed);
        for (int i = 0; i < duration - 1; i++) turn(log, "嗯。", "嗯。", ALL, "");
        log.add(ReplyChoices.line("user", "", "再见。"));
        check(replay(initial.snapshot(), log).mood.contains("渐缓"), "pending turn does not cool at speed " + speed);
        log.add(reply("a", "梅", "再见。"));
        RoleState settled = replay(initial.snapshot(), log);
        check(settled.mood.equals("平静") && settled.safety == initial.safety
                && settled.history().contains("情绪回落"), "mood settles on schedule at speed " + speed);
    }

    private static void privacy() throws Exception {
        List<JSONObject> log = new ArrayList<>();
        JSONObject base = new JSONObject();
        turn(log, "我相信你。", "嗯。", ALL, "");
        turn(log, "我骗了你。", "嗯。", ONE, "a");
        turn(log, "我们一起走吧。", "我同意。", ONE, "");
        RoleState own = GroupRelations.personal(base, log, "梅", "a");
        RoleState shared = GroupRelations.shared(base, log, "梅", "a", ALL);
        check(own.trust == 44 && own.safety == 46 && own.rapport == 52 && !own.conflict.isEmpty(),
                "private and limited-audience turns affect the participant");
        check(shared.trust == 52 && shared.safety == 50 && shared.rapport == 50
                && shared.conflict.isEmpty() && shared.snapshot().getJSONArray("events").length() == 1
                && shared.snapshot().getInt("cooling") == 3, "hidden turns neither leak nor cool public mood");
        check(GroupRelations.shared(base, log, "梅", "a", ONE).trust == 52,
                "DM stays private even when only the recipient is on stage");
        check(GroupRelations.personal(base, log, "梅", "new").trust == 50,
                "reused display name does not inherit earlier speaker's replies");
        JSONObject renamed = GroupRelations.carry(base, log, "梅", "a", ALL, false);
        turn(log, "我尊重你的选择。", "嗯。", ALL, "");
        RoleState after = GroupRelations.shared(renamed, log, "小梅", "a", ALL);
        check(after.safety == 53 && after.trust == 52 && after.turns == 4,
                "rename and hidden turns preserve replay cursor");
        JSONObject next = GroupRelations.carry(base, log, "梅", "a", ALL, true);
        List<JSONObject> empty = Collections.emptyList();
        RoleState publicNext = GroupRelations.promptState(next, empty, "梅", "a", ALL, "", false);
        RoleState directNext = GroupRelations.promptState(next, empty, "梅", "a", ONE, "a", false);
        check(publicNext.trust == 52 && publicNext.conflict.isEmpty() && publicNext.history().isEmpty()
                && directNext.trust == 44 && !directNext.conflict.isEmpty() && directNext.history().isEmpty(),
                "public and DM baselines remain distinct across chats");
        check(GroupRelations.shared(next, empty, "梅", "a", Arrays.asList("a", "b", "c")).trust == 50
                && GroupRelations.shared(own.snapshot(), empty, "梅", "a", ALL).trust == 50,
                "new viewers cannot see previous or unscoped baselines");
        JSONObject before = own.snapshot();
        own.closeness = 75;
        JSONObject corrected = GroupRelations.correct(own.changes(base, before), before, shared, ALL);
        RoleState visible = GroupRelations.shared(corrected, empty, "梅", "a", ALL);
        check(visible.closeness == 75 && visible.trust == 52 && visible.conflict.isEmpty()
                && visible.safety == 50 && visible.rapport == 50, "only edited fields are shared");
    }

    private static void exchanges() throws Exception {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("a", "梅");
        names.put("b", "林");
        List<JSONObject> log = new ArrayList<>();
        turn(log, "早上好。", "林，我们一起走吧。", ALL, "");
        log.add(reply("b", "林", "我同意。"));
        check(GroupRelations.exchanges(log, names).contains("约定合作"), "addressed member exchange");
        SceneAccess.stamp(log.get(1), new JSONArray(ONE), "a");
        check(!GroupRelations.exchanges(log, names).contains("一起走"), "DM excluded from exchange evidence");
        log.set(1, reply("a", "梅", "我们一起走吧。"));
        check(!GroupRelations.exchanges(log, names).contains("一起走"), "adjacent speakers alone are insufficient");

        JSONObject base = new JSONObject();
        log.set(1, reply("a", "梅", "林，我还没原谅你。"));
        check(GroupRelations.shared(base, log, "梅", "a", ALL).history().isEmpty()
                && GroupRelations.personal(base, log, "梅", "a").conflict.isEmpty(),
                "dispute addressed to another member does not involve the player");
        log.get(0).put("content", "大家，我们一起走吧。");
        log.set(1, reply("a", "梅", "@林 我不同意。"));
        check(GroupRelations.shared(base, log, "梅", "a", ALL).rapport == 50
                && GroupRelations.shared(base, log, "林", "b", ALL).rapport == 50,
                "both sides of a member exchange are excluded on a group invitation");
        log.add(1, reply("a", "梅", "我同意。"));
        check(GroupRelations.shared(base, log, "梅", "a", ALL).rapport == 52,
                "independent answer to the player in the same turn still counts");
        log.clear();
        turn(log, "早上好。", "林，我还没原谅你。", ALL, "");
        log.add(ReplyChoices.line("user", "", "嗯。"));
        log.add(reply("b", "林", "我知道。"));
        check(!GroupRelations.shared(base, log, "梅", "a", ALL).conflict.isEmpty(),
                "another turn's speaker does not reclassify earlier player replies");
    }

    public static void main(String[] args) throws Exception {
        dimensions();
        cooling(0, 3, 3);
        cooling(1, 1, 5);
        cooling(2, 5, 2);
        privacy();
        exchanges();
    }
}
