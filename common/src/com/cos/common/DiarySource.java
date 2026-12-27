package com.cos.common;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class DiarySource {
    private DiarySource() {}

    public static int start(int anchor, int end) {
        return anchor < 0 || anchor > end ? 0 : anchor;
    }

    static String hash(String text) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            return new java.math.BigInteger(1, hash.digest(text.getBytes(StandardCharsets.UTF_8))).toString(16);
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    // Hash only the selected messages. Discarding alternate replies must not invalidate the link.
    static String digest(List<JSONObject> log, int from, int end) {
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

    // Identical same-day prose is stored once. Keep the later evidence when it follows
    // the same author's earlier ranges. Never add an unverified source to an imported entry.
    public static void appendDistinct(JSONArray existing, JSONArray next) {
        if (existing == null || next == null) return;
        JSONObject last = existing.optJSONObject(existing.length() - 1), first = next.optJSONObject(0);
        if (last == null || first == null || last.optInt("end", Integer.MAX_VALUE) > first.optInt("from", -1)) return;
        for (int i = 0; i < next.length(); i++) existing.put(next.opt(i));
    }

    static String speakerRole(JSONObject row) {
        String who = ChatApi.string(row, "who");
        return who.isEmpty() ? ChatApi.string(row, "role") : who;
    }

    public static JSONArray transcript(List<JSONObject> log, int from, int end, String author, boolean group)
            throws JSONException {
        return transcript(log, from, end, author, group, null);
    }

    static JSONArray transcript(List<JSONObject> log, int from, int end, String author,
                                boolean group, String authorId) throws JSONException {
        JSONArray transcript = new JSONArray();
        for (int i = from; i < end; i++) {
            JSONObject entry = log.get(i);
            String who = speakerRole(entry);
            String name = ChatApi.string(entry, "name");
            String content = ChatApi.string(entry, "content");
            if (content.trim().isEmpty() || (group && "narrator".equals(who))) continue;
            String speaker = name.isEmpty() ? (group ? "某人" : "我") : name;
            if ("user".equals(who)) speaker = "玩家";
            else if ("narrator".equals(who)) speaker = "旁白";
            else {
                String speakerId = ChatApi.string(entry, "speakerId");
                boolean own = authorId != null && !speakerId.isEmpty()
                        ? authorId.equals(speakerId) : name.equals(author);
                if (own) speaker = "我";
                else if (name.equals(author)) speaker = "同名的另一位成员";
            }
            JSONObject line=new JSONObject().put("发言者", speaker).put("内容", content);
            if (group && "user".equals(who)) {
                boolean direct=entry.has("privateTo");
                line.put("范围",direct?"与作者私聊":"群聊");
                if (!direct && content.contains("你") && !content.contains(author))
                    line.put("指代","本句没有点名日记作者。若无其他证据，请略去「你」所指的人，勿记为作者亲历。");
            }
            transcript.put(line);
        }
        return transcript;
    }

    public static JSONArray resolve(List<JSONObject> log, JSONArray refs, String author, boolean group)
            throws JSONException {
        return resolve(log, refs, author, group, null);
    }

    public static JSONArray resolve(List<JSONObject> log, JSONArray refs, String author,
                                    boolean group, String authorId) throws JSONException {
        JSONArray result = new JSONArray();
        if (refs == null) return result;
        // If A, B, A were recorded, deduplication attaches the last source to A.
        // A later same-day merge concatenates [A1, A2, B]. Restore the log order
        // before checking for overlaps and verifying each source independently.
        List<JSONObject> ordered = new ArrayList<>(refs.length());
        for (int i = 0; i < refs.length(); i++) ordered.add(refs.getJSONObject(i));
        if (ordered.size() > 1) Collections.sort(ordered,
                (a, b) -> Integer.compare(a.optInt("from"), b.optInt("from")));
        int last = 0;
        for (JSONObject ref : ordered) {
            int from = ref.getInt("from"), end = ref.getInt("end");
            if (from < last || end <= from || end > log.size() ||
                    !digest(log, from, end).equals(ref.optString("digest"))) return new JSONArray();
            JSONArray part = transcript(log, from, end, author, group, authorId);
            for (int j = 0; j < part.length(); j++) result.put(part.get(j));
            last = end;
        }
        return result;
    }
}
