package com.cos.common;

import org.json.JSONObject;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replay only the visible turns since the last manual correction. No model calls. */
public final class RoleState {
    public static final String[] LENGTHS = {"随人设", "精简（一两句）", "展开（两到四句）"};
    private static final Pattern HURT = Pattern.compile("我骗了你|我故意骗你|我撒谎了|我又失约|我失约了|我背叛了你|我讨厌你|我不信任你|我不相信你|别再来找我");
    private static final Pattern SORRY = Pattern.compile("我错了|对不起|我道歉|我很抱歉|是我的错");
    private static final Pattern PEACE = Pattern.compile("我们和好吧|咱们和好吧|我原谅你了|我们和好了");
    private static final Pattern CARE = Pattern.compile("我相信你|我信任你|我支持你|我会陪着你|我喜欢你|我很在乎你|我很感激你");
    private static final Pattern THANKS = Pattern.compile("谢谢你|多亏了你|辛苦你了");
    private static final Pattern WORRY = Pattern.compile("我很难过|我好累|我很害怕|我生病了|我不舒服|我受伤了");
    private static final Pattern REFUSE = Pattern.compile("还没原谅|不能原谅|不想和好|没法原谅|不会原谅|还在生气|还没准备好原谅|(?:不能|没法|无法|不太敢|不敢|不会)(?:再|马上|立刻)?(?:相信|信任|信)你|不代表.{0,5}(?:原谅|和好|信任)|还没和好");
    private static final Pattern ACCEPT = Pattern.compile("我原谅你了|我接受你的道歉|我们和好了|好[，, ]*我们和好吧");
    private static final Pattern SENTENCE = Pattern.compile("[^。！？!?；;\\n]+[。！？!?；;\\n]?");
    private static final Pattern UNCERTAIN = Pattern.compile(
            "假如|如果|比如|假设|要是|倘若|你说|他说|她说|有人说|不是我|并非我|没说|并不代表|不等于|不代表我原谅|开玩笑|[?？]|[吗么嘛][。！!；;\\s]*$");
    private static final Pattern CONDITION = Pattern.compile("[，,](?=如果|假如|要是|假设|倘若)");
    private static final Pattern QUOTE = Pattern.compile("“[^”]*”|「[^」]*」|【[^】]*】|\"[^\"]*\"|（[^）]*）|\\([^)]*\\)");
    // Skip sentence parsing on neutral turns when replaying long archives.
    // Each supported phrase has at least one of these characters.
    private static boolean possibleCue(String text, String markers) {
        int end = Math.min(text.length(), 800);
        for (int i = 0; i < end; i++) if (markers.indexOf(text.charAt(i)) >= 0) return true;
        return false;
    }

    public int trust, closeness;
    public String mood, conflict, impression, avoid;
    public boolean locked, enabled;
    public int length;
    public int turns;
    public String reason = "";
    private int interactions;
    private int lastCare = -10, lastHurt = -10;
    private String lastHurtCue = "";

    public static JSONObject read(String raw) {
        try { return new JSONObject(raw); }
        catch (org.json.JSONException ignored) { return new JSONObject(); }
    }

    private static int bounded(int value) { return Math.min(100, Math.max(0, value)); }

    public static RoleState readDefault() { return new RoleState(new JSONObject()); }

    private RoleState(JSONObject base) {
        trust = bounded(base.optInt("trust", 50));
        closeness = bounded(base.optInt("closeness", 50));
        mood = base.optString("mood", "");
        conflict = base.optString("conflict", "");
        impression = base.optString("impression", "");
        locked = base.optBoolean("locked");
        enabled = base.optBoolean("enabled", true);
        avoid = base.optString("avoid", "");
        length = base.optInt("length", 0);
        if (length < 0 || length >= LENGTHS.length) length = 0;
    }

    /** Carry the selected history forward, with the replay cursor relative to the new chat. */
    public static JSONObject newChat(JSONObject base, List<JSONObject> log, String name, boolean group) {
        RoleState state = evaluate(base, log, name, group, false);
        state.turns = 0;
        return state.snapshot();
    }

    public JSONObject snapshot() {
        JSONObject o = new JSONObject();
        try {
            return o.put("trust", bounded(trust)).put("closeness", bounded(closeness))
                    .put("mood", mood).put("conflict", conflict).put("impression", impression)
                    .put("locked", locked).put("enabled", enabled).put("after", turns)
                    .put("avoid", avoid).put("length", length);
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    // Changing only the writing style must not freeze the current candidate into the relationship.
    public JSONObject changes(JSONObject base, JSONObject before) {
        JSONObject now = snapshot();
        for (String key : new String[]{"trust", "closeness", "mood", "conflict", "impression", "locked", "enabled"}) {
            if (!now.optString(key).equals(before.optString(key))) return now;
        }
        try {
            return read(base.toString()).put("length", length).put("avoid", avoid);
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    private static String speech(String raw) {
        String text = raw.substring(0, Math.min(raw.length(), 800));
        if (text.contains("“") || text.contains("「") || text.contains("（") || text.contains("(")
                || text.contains("【") || text.contains("\"")) text = QUOTE.matcher(text).replaceAll(" ");
        if (text.indexOf('，') >= 0 || text.indexOf(',') >= 0)
            text = CONDITION.matcher(text).replaceAll("。");
        Matcher sentences = SENTENCE.matcher(text);
        StringBuilder clear = new StringBuilder();
        while (sentences.find()) {
            String part = sentences.group().trim();
            if (!UNCERTAIN.matcher(part).find()) clear.append(part).append('\n');
        }
        return clear.toString();
    }

    private void settle() {
        if (!mood.isEmpty() && !reason.isEmpty()) mood = conflict.isEmpty() ? "平静" : "谨慎";
    }

    private void apply(String user, String reply) {
        interactions++;
        if (!possibleCue(user, "骗谎约叛厌信别错歉对和谅支陪欢乎感谢亏辛难累怕病舒伤")
                && !possibleCue(reply, "谅和气信歉开心兴望")) {
            settle();
            return;
        }
        String text = speech(user);
        String answer = speech(reply);
        Matcher hurt = HURT.matcher(text);
        if (hurt.find()) {
            // Repeating the same admission during one dispute is not a new incident.
            if (conflict.isEmpty() || !hurt.group().equals(lastHurtCue) || interactions - lastHurt > 3) {
                trust -= 8;
                closeness -= 4;
            }
            lastHurtCue = hurt.group();
            lastHurt = interactions;
            if (conflict.isEmpty()) conflict = "信任或相处方式出现分歧，尚未解决";
            mood = "受伤、谨慎";
            reason = "玩家表达疏远或承认失信";
        } else if (!conflict.isEmpty() && (SORRY.matcher(text).find() || PEACE.matcher(text).find())) {
            mood = "有所缓和，仍有顾虑";
            reason = "玩家表达歉意或和解意愿";
        } else if (WORRY.matcher(text).find()) {
            mood = "担心";
            reason = "玩家提到身体或情绪不适";
        } else if (CARE.matcher(text).find() || THANKS.matcher(text).find()) {
            // Politeness can warm a conversation without establishing trust or settling disputes.
            if (conflict.isEmpty() && interactions - lastCare > 3) {
                if (CARE.matcher(text).find()) {
                    trust += 2;
                    closeness += 2;
                } else if (closeness < 55) {
                    closeness++;
                }
            }
            lastCare = interactions;
            mood = conflict.isEmpty() ? "温暖" : "有些触动，仍有顾虑";
            if (impression.isEmpty()) impression = "表达过感谢、支持或好感";
            reason = "玩家表达感谢、支持或好感";
        } else {
            settle();
        }
        if (REFUSE.matcher(answer).find()) {
            if (conflict.isEmpty()) conflict = "角色明确表示尚未释怀";
            mood = "仍有芥蒂";
            reason = "角色尚未接受和解";
        } else if (!conflict.isEmpty() && ACCEPT.matcher(answer).find()) {
            conflict = "";
            mood = "释然";
            trust += 3;
            reason = "角色明确接受和解";
        } else if (answer.contains("我很开心") || answer.contains("我很高兴")) {
            mood = "开心";
            reason = "角色表达高兴";
        } else if (answer.contains("我很生气") || answer.contains("我很失望")) {
            mood = "不快";
            reason = "角色表达不满";
        }
        trust = bounded(trust);
        closeness = bounded(closeness);
    }

    public static int turnCount(List<JSONObject> log) {
        int count = 0;
        for (JSONObject line : log) if (isUser(line)) count++;
        return count;
    }

    private static boolean isUser(JSONObject line) {
        return "user".equals(line.optString("who", line.optString("role")));
    }

    // In group mode only participants who actually replied inherit the interaction.
    // A pending turn is left to the model, so failed requests never change a relationship.
    public static RoleState evaluate(JSONObject base, List<JSONObject> log, String name, boolean group, boolean alternate) {
        RoleState state = new RoleState(base);
        int after = Math.max(0, base.optInt("after"));
        int end = alternate ? ReplyChoices.player(log) + 1 : log.size();
        String user = "";
        String first = "", addressed = "";
        StringBuilder replies = new StringBuilder();
        for (int i = 0; i <= end; i++) {
            JSONObject line = i < end ? log.get(i) : null;
            if (line == null || isUser(line)) {
                if (state.enabled && !state.locked && state.turns > after && replies.length() > 0) {
                    boolean direct = !group || (!addressed.isEmpty() ? name.equals(addressed)
                            : !user.trim().startsWith("@") && (name.equals(first) || user.contains("你们") || user.contains("大家")));
                    if (direct) state.apply(user, replies.toString());
                }
                if (line == null) break;
                state.turns++;
                user = ChatApi.string(line, "content").trim();
                first = addressed = "";
                replies.setLength(0);
            } else if (state.enabled && !state.locked && state.turns > after && !"narrator".equals(line.optString("who"))) {
                String speaker = ChatApi.string(line, "name");
                if (first.isEmpty()) first = speaker;
                if (group && speaker.length() > addressed.length() && (user.contains("@" + speaker)
                        || user.startsWith(speaker + "，") || user.startsWith(speaker + ","))) addressed = speaker;
                if (speaker.equals(name) || (!group && speaker.isEmpty())) {
                    if (replies.length() < 800) {
                        String content = ChatApi.string(line, "content");
                        replies.append(content, 0, Math.min(800, content.length())).append('\n');
                    }
                }
            }
        }
        return state;
    }

    private static String level(int score) {
        if (score < 30) return "低";
        if (score < 50) return "有所保留";
        if (score == 50) return "按原本人设";
        return score < 60 ? "略有提升" : score < 75 ? "较高" : "高";
    }

    public String prompt(String name) {
        StringBuilder out = new StringBuilder();
        if (enabled && (trust != 50 || closeness != 50 || !mood.isEmpty() || !conflict.isEmpty() || !impression.isEmpty())) {
            out.append("\n【").append(name).append("对玩家的态度参考】信任：").append(level(trust))
                    .append("，亲近：").append(level(closeness));
            if (!mood.isEmpty()) out.append("，情绪：").append(DiaryMemory.excerpt(mood, 40));
            if (!conflict.isEmpty()) out.append("，未解决：").append(DiaryMemory.excerpt(conflict, 120));
            if (!impression.isEmpty()) out.append("，印象：").append(DiaryMemory.excerpt(impression, 120));
            out.append("。仅影响语气，尊重人设和聊天事实，不复述状态，不虚构缘由。接受道歉不等于恢复信任，亲近不等于恋爱。\n");
        }
        if (length != 0) out.append(name).append("的回复长度：").append(LENGTHS[length]).append("。\n");
        if (!avoid.isEmpty()) out.append(name).append("尽量避开以下措辞或动作（只作表达偏好）：")
                .append(DiaryMemory.excerpt(avoid, 150)).append("\n");
        return out.toString();
    }
}
