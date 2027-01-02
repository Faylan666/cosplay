package com.cos.common;

import org.json.JSONObject;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local heuristics produce reviewable quotes, never inferred facts. */
final class MemoryRules {
    private MemoryRules() {}

    private static final Pattern INDIRECT = Pattern.compile(
            "[?？]|如果|假设|假如|要是|你说|他说|她说|有人说|开玩笑|[“”「」\"]|吗[。！! ]*$");
    private static final Pattern PREFERENCE = Pattern.compile(
            "我(?:(?:吃|喝)[^，。！、,;；\\s]{1,12}[，,])?(?:现在|以前|已经|最近|其实)?(?:最|特别|很|比较|再也)?(不再喜欢|不喜欢|讨厌|不爱|喜欢|爱吃|不吃|爱喝|不喝)(?:吃|喝)?([^，。！、,;；\\s]{1,20})");
    private static final Pattern NAME = Pattern.compile("我(?:的名字是|叫)(?!你|他|她)([^，。！、,;；\\s]{1,12})");
    private static final Pattern ADDRESS = Pattern.compile("(?:请|以后|叫我就|可以)?叫我([^，。！、,;；\\s]{1,12})");
    private static final Pattern BIRTHDAY = Pattern.compile("(?:我的?|^)生日(?:是|在)?([0-9一二三四五六七八九十零〇两年月日号/-]{2,16})");
    private static final Pattern PROMISE = Pattern.compile("约好|答应|下次|明天|说定|约定|承诺|记得要");
    private static final Pattern SENSITIVE = Pattern.compile("密码|验证码|密钥|身份证|银行卡|sk-|https?://", Pattern.CASE_INSENSITIVE);
    private static final Pattern SENTENCE = Pattern.compile("[^。！？!?；;\\n]+[。！？!?；;]?");
    private static final LiteralGroups TOPICS=new LiteralGroups(
            "吃|喝|点餐|点菜|菜单|食物|餐厅|饭|口味|过敏|忌口|香菜|茶|咖啡|加糖|加冰",
            "生日|礼物|纪念日|庆祝",
            "称呼|怎么叫|名字|叫我|我叫|昵称|外号",
            "约好|答应|说定|约定|承诺|下次|说好|之前说");
    static final String[] TOPIC_NAMES = {"饮食", "生日与纪念日", "姓名与称呼", "约定"};

    static int topics(String text) { return TOPICS.find(text); }

    static boolean sensitive(String text) {
        // All URL/key spellings require a literal colon or hyphen. Preserve
        // the provider-key case folding of the platform regular expression.
        if (text.indexOf(':')>=0 || text.indexOf('-')>=0) return SENSITIVE.matcher(text).find();
        return text.contains("密码") || text.contains("验证码") || text.contains("密钥")
                || text.contains("身份证") || text.contains("银行卡");
    }

    static String clue(String text) {
        if (text.isEmpty() || sensitive(text) || INDIRECT.matcher(text).find()) return "";
        if (BIRTHDAY.matcher(text).find() || text.contains("我的生日")) return "生日";
        if (ADDRESS.matcher(text).find() || NAME.matcher(text).find()) return "姓名与称呼";
        if (text.contains("我") && (text.contains("过敏") || text.contains("忌口"))) return "饮食与过敏";
        if (PREFERENCE.matcher(text).find() || text.contains("我习惯") || text.contains("我害怕")) return "偏好";
        if (PROMISE.matcher(text).find() && (text.contains("我") || text.contains("约好") || text.contains("说定")))
            return "约定或计划";
        if (text.contains("我们第一次") || text.contains("我们一起去过")) return "共同经历";
        return "";
    }

    static String unquote(String text) {
        return text.startsWith("玩家原话：") ? text.substring("玩家原话：".length()).trim() : text.trim();
    }

    static boolean conflict(String first, String second) {
        first = unquote(first);
        second = unquote(second);
        if (first.equals(second)) return false;
        for (Pattern pattern : new Pattern[]{NAME, ADDRESS, BIRTHDAY}) {
            Matcher old = pattern.matcher(first), now = pattern.matcher(second);
            if (old.find() && now.find() && !old.group(1).equals(now.group(1))) return true;
        }
        Matcher old = PREFERENCE.matcher(first), now = PREFERENCE.matcher(second);
        return old.find() && now.find() && old.group(2).replaceFirst("了$", "").equals(now.group(2).replaceFirst("了$", ""))
                && negative(old.group(1)) != negative(now.group(1));
    }

    private static boolean negative(String verb) { return verb.startsWith("不") || verb.equals("讨厌"); }

    static String source(JSONObject item) {
        int line = item.optInt("sourceLine");
        return line > 0 ? "提取时第 " + line + " 条消息 · " + item.optString("clue", "玩家原话")
                : "手动或旧版记录";
    }

    static boolean shared(JSONObject message, Collection<String> members) {
        if (message.has("privateTo") || message.optBoolean("limitedAudience")) return false;
        return !message.has("audience") || members != null && SceneAccess.visible(message, members, "");
    }

    static List<JSONObject> collect(List<JSONObject> log, Collection<String> members, boolean automatic, Set<String> seen) {
        List<JSONObject> result = new ArrayList<>();
        int first = Math.max(0, log.size() - (automatic ? 120 : 40));
        for (int i = log.size() - 1; i >= first; i--) {
            JSONObject line = log.get(i);
            if (!shared(line, members)) continue;
            String raw = StoryBook.player(line);
            if (raw.isEmpty()) continue;
            if (!automatic) {
                if (raw.length() > 195 || !seen.add(raw)) continue;
                int category = PROMISE.matcher(raw).find() ? 2
                        : StoryBook.matches(raw, "喜欢|讨厌|生日|过敏|害怕|我叫|叫我|习惯|不吃") ? 0
                        : StoryBook.matches(raw, "以前|曾经|第一次|上次|一起去过") ? 1
                        : StoryBook.matches(raw, "世界|规则|设定") ? 4 : 3;
                result.add(StoryBook.put(StoryBook.memory(category, raw, false), "sourceLine", i + 1));
                continue;
            }
            if (raw.length() > 2000 || SENSITIVE.matcher(raw).find()) continue;
            Matcher sentences = SENTENCE.matcher(raw);
            while (sentences.find()) {
                String text = sentences.group().trim();
                if (text.length() > 195 || seen.contains(text)) continue;
                String kind = clue(text);
                if (kind.isEmpty()) continue;
                seen.add(text);
                int type = kind.equals("共同经历") ? 1 : kind.equals("约定或计划") ? 2 : 0;
                JSONObject candidate = StoryBook.memory(type, text, false);
                StoryBook.put(candidate, "sourceLine", i + 1);
                result.add(StoryBook.put(candidate, "clue", kind));
                if (result.size() == 20) return result;
            }
        }
        return result;
    }
}
