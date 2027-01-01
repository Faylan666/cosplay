package com.cos.common;

import org.json.*;
import java.util.*;

/** Personal baselines may include DMs. Never replay them into a shared prompt. */
public final class GroupRelations {
    private GroupRelations() {}

    private static JSONObject sharedBase(JSONObject base, Collection<String> viewers) {
        JSONObject shared = base.optJSONObject("shared");
        JSONArray audience = base.optJSONArray("sharedFor");
        // Older snapshots have no audience. Keep their scores for the owner only.
        if (shared == null || audience == null || !covers(audience, viewers))
            shared = new JSONObject();
        JSONObject result = RoleState.read(shared.toString());
        try {
            for (String key : new String[]{"after", "length", "avoid", "speed", "autoSpeed", "locked", "enabled"})
                if (base.has(key)) result.put(key, base.get(key));
            return result;
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    private static boolean covers(JSONArray audience, Collection<String> viewers) {
        Set<String> permitted = new HashSet<>();
        for (int i = 0; i < audience.length(); i++) permitted.add(audience.optString(i));
        return !viewers.isEmpty() && permitted.containsAll(viewers);
    }

    /** The interaction list already has the caller's exact per-turn visibility and placeholders. */
    public static RoleState promptState(JSONObject base, List<JSONObject> interaction, String name,
                                        String uid, Collection<String> viewers, String direct, boolean alternate) {
        JSONObject scoped = !direct.isEmpty() && direct.equals(uid) ? base : sharedBase(base, viewers);
        RoleState state=RoleState.evaluate(scoped, interaction, name, true, alternate, uid);
        // Use proof from the personal record only when both exchanges are visible to this audience.
        if (scoped!=base) state.includeGrowth(base,interaction,
                alternate?ReplyChoices.player(interaction)+1:interaction.size(),name,uid);
        return state;
    }

    public static void prepare(List<JSONObject> bases,List<JSONObject> interaction,List<String> names,
                               List<String> ids,Collection<String> viewers,String direct) {
        if (!(interaction instanceof SceneAccess.Scoped)) return;
        List<JSONObject> scoped=new ArrayList<>(bases.size());
        for (int i=0;i<bases.size();i++)
            scoped.add(!direct.isEmpty() && direct.equals(ids.get(i)) ? bases.get(i) : sharedBase(bases.get(i),viewers));
        RoleState.prepareGroup(scoped,(SceneAccess.Scoped)interaction,names,ids);
    }

    static RoleState personal(JSONObject base, List<JSONObject> log, String name, String uid) {
        List<JSONObject> view = SceneAccess.relationshipView(log, Collections.singleton(uid), uid);
        return RoleState.evaluate(base, view, name, true, false, uid);
    }

    static RoleState shared(JSONObject base, List<JSONObject> log, String name, String uid, Collection<String> all) {
        List<JSONObject> view = SceneAccess.relationshipView(log, all, "");
        return promptState(base, view, name, uid, all, "", false);
    }

    private static JSONObject combine(JSONObject personal, JSONObject shared, Collection<String> all) {
        try {
            return personal.put("shared", shared).put("sharedFor", new JSONArray(all));
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    public static JSONObject carry(JSONObject base, List<JSONObject> log, String name, String uid,
                                   Collection<String> all, boolean clear) {
        RoleState own = personal(base, log, name, uid);
        RoleState common = shared(base, log, name, uid, all);
        if (clear) {
            own.startOver();
            common.startOver();
        }
        return combine(own.snapshot(), common.snapshot(), all);
    }

    // Only explicit user corrections are shared. Untouched DM-derived fields remain personal.
    static JSONObject correct(JSONObject edited, JSONObject before, RoleState common, Collection<String> all) {
        JSONObject shared = common.snapshot();
        try {
            for (String key : RoleState.FIELDS) {
                if (before.optString(key).equals(edited.optString(key))) continue;
                shared.put(key, edited.get(key));
                if ("conflict".equals(key)) shared.put("apologized",false);
                if ("mood".equals(key)) shared.put("cooling", 0);
            }
            return combine(edited, shared, all);
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    private static boolean addresses(String text, String name) {
        return !name.isEmpty() && (text.startsWith(name + "，") || text.startsWith(name + ",")
                || text.startsWith(name + "：") || text.startsWith(name + "！") || text.equals("@" + name)
                || text.startsWith("@" + name + " ") || text.startsWith("@" + name + "，"));
    }

    // Only names in the visible turn are evidence. A name in another turn or a DM
    // must not change how replies in this turn are interpreted.
    static boolean memberReply(JSONObject line, JSONObject previous, Set<String> speakers) {
        String speaker = line.optString("name");
        if (previous != null && !speaker.equals(previous.optString("name"))
                && addresses(previous.optString("content").trim(), speaker)) return true;
        String text = line.optString("content").trim();
        for (String other : speakers) {
            if (!other.equals(speaker) && addresses(text, other)) return true;
        }
        return false;
    }

    /**
     * Show evidence, never infer bonds from merely being present. Public pairs require stable
     * speaker IDs, an explicit address and replies by both speakers within the same turn.
     */
    public static String exchanges(List<JSONObject> log, Map<String, String> members) {
        Deque<String> events = new ArrayDeque<>();
        JSONObject previous = null;
        int turn = 0;
        for (JSONObject line : log) {
            String who = line.optString("who", line.optString("role"));
            if ("user".equals(who)) turn++;
            String id = line.optString("speakerId");
            if (turn == 0 || "user".equals(who) || "narrator".equals(who) || line.has("privateTo")
                    || !members.containsKey(id) || !SceneAccess.visible(line, members.keySet(), "")) {
                previous = null;
                continue;
            }
            if (previous != null) {
                String other = previous.optString("speakerId");
                String a = previous.optString("content").trim(), b = line.optString("content").trim();
                if (!other.equals(id) && !a.isEmpty() && !b.isEmpty() &&
                        (addresses(a, line.optString("name")) || addresses(b, previous.optString("name")))) {
                    if (events.size() == 12) events.removeLast();
                    events.addFirst("第" + turn + "轮 · " + members.get(other) + " 与 " + members.get(id)
                            + " · " + RoleState.exchangeKind(a, b)
                            + "\n" + members.get(other) + "：" + DiaryMemory.excerpt(a, 64)
                            + "\n" + members.get(id) + "：" + DiaryMemory.excerpt(b, 64));
                }
            }
            previous = line;
        }
        StringBuilder out = new StringBuilder();
        if (events.isEmpty()) return "暂无可核对的成员互动。";
        for (String event : events) out.append(event).append("\n\n");
        return out.toString().trim();
    }
}
