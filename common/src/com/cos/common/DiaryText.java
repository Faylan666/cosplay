package com.cos.common;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DiaryText {
    private static final String SIGNATURE = "# COS 日记";
    private static final Pattern HEADER = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}|未标日期)(?:[ T](\\d{2}:\\d{2}(?::\\d{2})?))?"
            + "(?=\\s|[·|<]|$)(.*)$");
    private static final Pattern TIMESTAMP = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2})(?:[ T](\\d{2}:\\d{2}(?::\\d{2})?))?.*$");
    private static final Pattern MOOD = Pattern.compile("<\\s*心情\\s*[:：]\\s*(.*?)\\s*>\\s*$");

    private DiaryText() {}

    public static String export(List<JSONObject> entries) {
        StringBuilder out = new StringBuilder();
        for (JSONObject entry : entries) {
            String content = ChatApi.string(entry, "content");
            if (content.trim().isEmpty()) continue;
            if (out.length() == 0) out.append(SIGNATURE).append('\n');
            String date = ChatApi.string(entry, "date");
            out.append(date.isEmpty() ? "未标日期" : date);
            String time = ChatApi.string(entry, "time");
            if (!time.isEmpty()) out.append(' ').append(time);
            String role = ChatApi.string(entry, "role");
            if (!role.isEmpty()) out.append(" · ").append(role);
            String mood = ChatApi.string(entry, "mood");
            if (!mood.isEmpty()) out.append(" · <心情：").append(mood).append('>');
            out.append('\n');
            for (String line : content.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
                if (HEADER.matcher(line.trim()).matches() || line.startsWith("\\")) out.append('\\');
                out.append(line).append('\n');
            }
            out.append('\n');
        }
        return out.toString();
    }

    public static List<JSONObject> parse(String input) throws JSONException {
        String text = input.replace("\r\n", "\n").replace('\r', '\n').trim();
        List<JSONObject> result = new ArrayList<>();
        if (text.isEmpty()) return result;
        if (text.startsWith("{") || text.matches("(?s)^\\[\\s*(?:[{\"\\[]|\\]).*")) {
            JSONArray entries = null;
            try {
                entries = jsonEntries(text);
            } catch (JSONException ignored) {
                // 旧版纯文本也可能以大括号开头。
            }
            if (entries != null) return readJson(entries);
        }

        String[] lines = text.split("\n", -1);
        boolean ownFormat = SIGNATURE.equals(lines[0]);
        String date = "", time = "", role = "", mood = "";
        StringBuilder body = new StringBuilder();
        boolean foundHeader = false;
        for (int i = ownFormat ? 1 : 0; i < lines.length; i++) {
            String line = lines[i];
            Matcher header = HEADER.matcher(line.trim());
            if (header.matches() && (ownFormat || isLegacyMetadata(header.group(3).trim()))) {
                add(result, date, time, role, mood, body.toString());
                body.setLength(0);
                foundHeader = true;
                date = "未标日期".equals(header.group(1)) ? "" : header.group(1);
                time = header.group(2) == null ? "" : header.group(2);
                String rest = header.group(3).trim();
                Matcher marker = MOOD.matcher(rest);
                mood = "";
                if (marker.find()) {
                    mood = marker.group(1).trim();
                    rest = rest.substring(0, marker.start()).trim();
                }
                role = rest.startsWith("·") ? rest.substring(1).trim().replaceFirst("\\s*·$", "").trim() : "";
            } else {
                if (ownFormat && line.startsWith("\\")) line = line.substring(1);
                body.append(line).append('\n');
            }
        }
        if (foundHeader || ownFormat) {
            add(result, date, time, role, mood, body.toString());
        }
        if (result.isEmpty() && !ownFormat) {
            for (String paragraph : text.split("\n\\s*\n")) add(result, "", "", "", "", paragraph);
        }
        return result;
    }

    private static boolean isLegacyMetadata(String rest) {
        if (rest.isEmpty() || rest.startsWith("·")) return true;
        return MOOD.matcher(rest.replaceFirst("^[-|]\\s*", "")).matches();
    }

    private static List<JSONObject> readJson(JSONArray entries) throws JSONException {
        List<JSONObject> result = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String content = ChatApi.string(entry, "content").trim();
            if (content.isEmpty()) content = ChatApi.string(entry, "text").trim();
            String date = ChatApi.string(entry, "date");
            String time = ChatApi.string(entry, "time");
            Matcher timestamp = TIMESTAMP.matcher(ChatApi.string(entry, "timestamp"));
            if (timestamp.matches()) {
                if (date.isEmpty()) date = timestamp.group(1);
                if (time.isEmpty() && timestamp.group(2) != null) time = timestamp.group(2);
            }
            add(result, date, time, ChatApi.string(entry, "role"), ChatApi.string(entry, "mood"), content);
        }
        return result;
    }

    private static JSONArray jsonEntries(String text) throws JSONException {
        if (text.startsWith("[")) return new JSONArray(text);
        JSONObject root = new JSONObject(text);
        JSONArray entries = root.optJSONArray("diary");
        if (entries == null) entries = root.optJSONArray("diaries");
        JSONObject nested = root.optJSONObject("data");
        if (entries == null && nested != null) {
            entries = nested.optJSONArray("diary");
            if (entries == null) entries = nested.optJSONArray("diaries");
        }
        if (entries == null && (root.has("content") || root.has("text"))) {
            entries = new JSONArray().put(root);
        }
        return entries;
    }

    private static void add(List<JSONObject> result, String date, String time, String role,
                            String mood, String body) throws JSONException {
        String content = body.trim();
        if (content.isEmpty()) return;
        result.add(new JSONObject().put("date", date).put("time", time).put("role", role)
                .put("mood", mood).put("content", content));
    }
}
