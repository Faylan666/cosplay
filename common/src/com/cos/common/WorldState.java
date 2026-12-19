package com.cos.common;

import java.util.*;
import org.json.*;
import java.util.regex.*;
import static com.cos.common.StoryBook.*;

/** Confirmed snapshots share the existing timeline. Drafts never write to storage. */
final class WorldState {
    private WorldState() {}
    static final int LIMIT = 200;
    static final String[] SECTIONS = {"时空与环境", "在场人物与物品", "剧情进度"};
    static final int[][] ORDER = {{0, 1, 2, 8}, {6, 7}, {3, 4, 5, 9}};

    static JSONObject merge(JSONObject previous, JSONObject changes) {
        JSONObject next = new JSONObject();
        for (String key : FIELDS) {
            String text = changes != null && changes.has(key) ? ChatApi.string(changes, key)
                    : previous == null ? "" : ChatApi.string(previous, key);
            if (!text.trim().isEmpty()) put(next, key, text.trim());
        }
        return next;
    }

    static List<String> tasks(JSONObject value, int field) {
        List<String> list = new ArrayList<>();
        for (String row : value.optString(FIELDS[field]).split("[\n；;]+")) {
            String text = row.trim();
            if (!text.isEmpty() && !list.contains(text)) list.add(text);
        }
        return list;
    }

    static String lines(List<String> items) {
        StringBuilder s = new StringBuilder();
        for (String item : items) {
            if (s.length() > 0) s.append('\n');
            s.append(item);
        }
        return s.toString();
    }

    static JSONObject complete(JSONObject current, int field, String text, String result) {
        List<String> open = tasks(current, field);
        if ((field != 4 && field != 5) || !open.remove(text) || result.trim().isEmpty()) return null;
        List<String> done = tasks(current, 9);
        if (!done.contains(result.trim())) done.add(result.trim());
        String joined = lines(done);
        if (joined.length() > LIMIT) return null;
        JSONObject changes = put(new JSONObject(), FIELDS[field], lines(open));
        put(changes, FIELDS[9], joined);
        return merge(current, changes);
    }

    static final class Candidate {
        final String source;
        final int number;
        final JSONObject changes;
        Candidate(String source, int number, JSONObject changes) {
            this.source = source;
            this.number = number;
            this.changes = changes;
        }
    }

    static List<Candidate> candidates(List<JSONObject> log, Collection<String> members) {
        List<Candidate> items = new ArrayList<>();
        for (int i = log.size() - 1; i >= Math.max(0, log.size() - 120) && items.size() < 12; i--) {
            JSONObject row = log.get(i);
            if (!MemoryRules.shared(row, members)) continue;
            String text = player(row);
            if (text.isEmpty() || text.length() > LIMIT || MemoryRules.sensitive(text)) continue;
            JSONObject changes = extract(text);
            if (changes.length() > 0) items.add(new Candidate(text, i + 1, changes));
        }
        return items;
    }

    private static final Pattern PLAN = Pattern.compile("约好|约定|答应|明天|后天|下次|下周|明年|今晚要|稍后|到时候|等会|一会儿");
    private static final Pattern PENDING = Pattern.compile("准备|还没|尚未|打算|计划|想要|将要|正要|快要|即将|待办|待完成|别忘|要去|要到|将会|以后|之前|之后");
    private static final Pattern LOCATION = Pattern.compile("(?:所在地点|地点|现在位于|我们现在在|我现在在|我到了|我们到了)[是为：: ]*([^，,。！？、；\\s]{1,24})");
    private static final Pattern CLOCK = Pattern.compile(
            "(?<![0-9])(?:早上|上午|中午|下午|晚上|凌晨)?(?:[01]?[0-9]|2[0-3]|[零一二三四五六七八九十两]{1,3})"
                    + "(?:点(?:半|[0-5]?[0-9]分)?|[:：][0-5][0-9])(?![0-9])");

    // Keep the original wording. A plan cannot set the current clock or location.
    static JSONObject extract(String text) {
        JSONObject out = new JSONObject();
        if (matches(text, "[?？“”「」『』\"]|如果|假如|假设|要是|也许|可能|似乎|好像|要不要|是不是|据说|听说|他说|她说|你说|开玩笑|梦见|回忆|昨天|上次|曾经|吗[。！! ]*$"))
            return out;
        Matcher plan = PLAN.matcher(text), pending = PENDING.matcher(text);
        int future = text.length();
        if (plan.find()) {
            put(out, FIELDS[5], text);
            future = plan.start();
        }
        if (pending.find()) {
            if (future == text.length()) put(out, FIELDS[4], text);
            future = Math.min(future, pending.start());
        }
        if (future < text.length()) {
            // Only an earlier, separate clause may describe the current scene.
            while (future > 0 && "，,。；;".indexOf(text.charAt(future - 1)) == -1) future--;
            if (future == 0) return out;
            text = text.substring(0, future).trim();
        }
        JSONObject parsed = draft(text.replace(',', '，'));
        if (parsed.has(FIELDS[0])) put(out, FIELDS[0], parsed.optString(FIELDS[0]));
        Matcher clock = CLOCK.matcher(text);
        if (clock.find() && (!clock.group().equals("一点") || matches(text, "现在是?一点|时间[是：: ]*一点")))
            put(out, FIELDS[1], clock.group());
        Matcher location = LOCATION.matcher(text);
        if (parsed.has(FIELDS[2])) put(out, FIELDS[2], parsed.optString(FIELDS[2]));
        else if (location.find()) put(out, FIELDS[2], location.group(1));
        if (matches(text, "正在|进行中|开始了|当前事件")) put(out, FIELDS[3], text);
        if (matches(text, "受伤了|发烧了|睡着了|醒了|昏迷|离场了|回来了|在场|人物状态")) put(out, FIELDS[6], text);
        if (matches(text, "拿着|带着|随身|背着|手里有|物品")) put(out, FIELDS[7], text);
        if (matches(text, "下雨了|下雪了|雨停了|天晴了|起雾了|天黑了|天气")) put(out, FIELDS[8], text);
        // Completions are recorded through the explicit task action, never inferred from narration.
        return out;
    }
}
