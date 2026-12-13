package com.cos.common;

import java.util.*;
import org.json.*;

/** Missing audience means a public message from a legacy archive. */
public final class SceneAccess {
    private SceneAccess() {}

    public static void stamp(JSONObject line, JSONArray audience, String direct) {
        try {
            line.put("audience", audience);
            if (!direct.isEmpty()) line.put("privateTo", direct);
        } catch (JSONException bad) { throw new IllegalArgumentException(bad); }
    }

    public static boolean visible(JSONObject line, Collection<String> viewers, String direct) {
        if (line.has("privateTo") && (direct.isEmpty() || !direct.equals(line.optString("privateTo")))) return false;
        if (!line.has("audience")) return true;
        JSONArray ids = line.optJSONArray("audience");
        if (ids == null || viewers.isEmpty()) return false;
        for (String viewer : viewers) {
            boolean found = false;
            for (int i = 0; i < ids.length(); i++) if (viewer.equals(ids.optString(i))) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    public static List<JSONObject> view(List<JSONObject> log, Collection<String> viewers, String direct, boolean keepIndices) {
        List<JSONObject> result = new ArrayList<>();
        for (JSONObject m : log) {
            if (visible(m, viewers, direct)) result.add(m);
            else if (keepIndices) result.add(new JSONObject());
        }
        return result;
    }

    // Preserve the turn numbers used by manual relationship corrections without exposing hidden text.
    public static List<JSONObject> relationshipView(List<JSONObject> log, Collection<String> viewers, String direct) {
        List<JSONObject> result = new ArrayList<>();
        JSONObject placeholder = new JSONObject();
        try { placeholder.put("who", "user"); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        for (JSONObject line : log) {
            if (visible(line, viewers, direct)) result.add(line);
            else if ("user".equals(line.optString("who", line.optString("role")))) result.add(placeholder);
        }
        return result;
    }

    public static String label(JSONObject m) {
        String name = ChatApi.string(m, "name");
        if (!m.has("privateTo")) return name;
        return "私聊 · " + m.optString("privateName", name);
    }
}
