package com.cos.common;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.List;

public final class DiarySource {
    private DiarySource() {}

    public static int start(int anchor, int end, int span) {
        if (anchor < 0 || anchor > end) anchor = 0;
        return Math.max(anchor, end - Math.max(1, span));
    }

    // Hash only the selected messages. Discarding alternate replies must not invalidate the link.
    private static String digest(List<JSONObject> log, int from, int end) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            for (int i = from; i < end; i++) {
                JSONObject line = log.get(i);
                JSONArray data = new JSONArray();
                for (String key : new String[]{"who","role","name","content"}) data.put(ChatApi.string(line, key));
                hash.update(data.toString().getBytes(StandardCharsets.UTF_8));
            }
            return new java.math.BigInteger(1, hash.digest()).toString(16);
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    public static JSONArray capture(List<JSONObject> log, int from, int end) throws JSONException {
        return new JSONArray().put(new JSONObject().put("from", from).put("end", end)
                .put("digest", digest(log, from, end)));
    }

    public static JSONArray transcript(List<JSONObject> log, int from, int end, String author, boolean group)
            throws JSONException {
        JSONArray transcript = new JSONArray();
        for (int i = from; i < end; i++) {
            JSONObject entry = log.get(i);
            String who = ChatApi.string(entry, "who");
            String name = ChatApi.string(entry, "name");
            String content = ChatApi.string(entry, "content");
            if (content.trim().isEmpty() || (group && "narrator".equals(who))) continue;
            String speaker = name.isEmpty() ? (group ? "某人" : "我") : name;
            if ("user".equals(who) || "user".equals(ChatApi.string(entry, "role"))) speaker = "玩家";
            else if ("narrator".equals(who)) speaker = "旁白";
            else if (name.equals(author)) speaker = "我";
            transcript.put(new JSONObject().put("发言者", speaker).put("内容", content));
        }
        return transcript;
    }

    public static JSONArray resolve(List<JSONObject> log, JSONArray refs, String author, boolean group)
            throws JSONException {
        JSONArray result = new JSONArray();
        if (refs == null) return result;
        int last = 0;
        for (int i = 0; i < refs.length(); i++) {
            JSONObject ref = refs.getJSONObject(i);
            int from = ref.getInt("from"), end = ref.getInt("end");
            if (from < last || end <= from || end > log.size() ||
                    !digest(log, from, end).equals(ref.optString("digest"))) return new JSONArray();
            JSONArray part = transcript(log, from, end, author, group);
            for (int j = 0; j < part.length(); j++) result.put(part.get(j));
            last = end;
        }
        return result;
    }
}
