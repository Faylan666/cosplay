package com.cos.common;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Only the selected turn lives in the transcript. Other variants belong to its user message. */
public final class ReplyChoices {
    public static final int LIMIT = 5;
    private static final String OTHERS = "otherReplies";
    private static final String INDEX = "replyIndex";
    private ReplyChoices() {}

    public static int player(List<JSONObject> log) {
        for (int i = log.size() - 1; i >= 0; i--) {
            JSONObject m = log.get(i);
            if ("user".equals(m.optString("who", m.optString("role")))) {
                if (log instanceof PagedChat) ((PagedChat)log).keepPlayer(i, m);
                return i;
            }
        }
        return -1;
    }

    public static int count(JSONObject player) {
        JSONArray variants = player.optJSONArray(OTHERS);
        return variants == null ? 1 : Math.min(LIMIT, variants.length() + 1);
    }

    public static int index(JSONObject player) {
        int i = player.optInt(INDEX);
        return i >= 0 && i < count(player) ? i : 0;
    }

    public static void discard(JSONObject player) {
        player.remove(OTHERS);
        player.remove(INDEX);
    }

    public static JSONObject line(String who, String name, String content) {
        try {
            return new JSONObject().put("who", who).put("name", name).put("role", "assistant")
                    .put("content", content);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // Insert the live turn at its original index, then extract the requested turn.
    public static boolean choose(List<JSONObject> log, int target, List<JSONObject> generated) {
        int p = player(log);
        if (p < 0 || p + 1 == log.size()) return false;
        JSONObject user = log.get(p);
        int n = count(user);
        if (target < 0 || target >= LIMIT || (generated == null ? target >= n : target != n)) return false;
        JSONArray stored = user.optJSONArray(OTHERS);
        JSONArray live = new JSONArray(log.subList(p + 1, log.size()));
        JSONArray remaining = new JSONArray();
        JSONArray selected = null;
        int current = index(user);
        for (int i = 0, j = 0; i < n; i++) {
            JSONArray turn = i == current ? live : stored.optJSONArray(j++);
            if (turn == null) return false;
            if (i == target) selected = turn;
            else remaining.put(turn);
        }
        if (generated != null) selected = new JSONArray(generated);
        if (selected == null || selected.length() == 0) return false;
        List<JSONObject> next = new ArrayList<>();
        for (int i = 0; i < selected.length(); i++) {
            JSONObject m = selected.optJSONObject(i);
            if (m == null || ChatApi.string(m, "content").trim().isEmpty()) return false;
            String who = ChatApi.string(m, "who");
            if (!("char".equals(who) || "assistant".equals(who) || "narrator".equals(who))) return false;
            next.add(m);
        }
        try {
            user.put(OTHERS, remaining).put(INDEX, target);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        log.subList(p + 1, log.size()).clear();
        log.addAll(next);
        return true;
    }
}
