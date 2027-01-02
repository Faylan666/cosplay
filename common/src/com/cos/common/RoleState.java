package com.cos.common;

import org.json.JSONObject;
import org.json.JSONArray;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replay only the visible turns since the last manual correction. No model calls. */
public final class RoleState {
    public static final String[] LENGTHS = {"随人设", "精简（一两句）", "展开（两到四句）"};
    public static final String[] SPEEDS = {"自然", "慢热", "敏锐", "随人设"};
    private static final Pattern SLOW = Pattern.compile("慢热|不轻易信任|戒心很重|谨慎内敛|很难敞开心扉");
    private static final Pattern FAST = Pattern.compile("情绪敏感|容易动情|热情直爽|自来熟|喜怒形于色");
    private static final Pattern HABIT = Pattern.compile("我(?:习惯|偏爱|最喜欢|喜欢喝|喜欢吃|不吃|不喝|对.{1,8}过敏|(?:平时|通常|每天|一般|向来|从来).{0,6}(?:吃|喝|用|喜欢|睡|起床|跑步|上班|散步|看书))");
    private static final Pattern REPAIR = Pattern.compile("我(?:已经|这次|今天)?(?:按(?:照)?约定(?:提前|准时)?(?:到了|来了|做到了|做完了|还了)|遵守了约定|兑现了(?:承诺|约定)|如约到了|准时到了|没有再迟到|把.{1,12}还给你了)");
    private static final Pattern ACK = Pattern.compile("提前到|准时|没迟到|没失约|说到做到|看到了|收到了|看见了|这回没差|照约定来的|做到了|守约|如约|还给我了");
    private static final Pattern DENY_REPAIR = Pattern.compile("不算|并没|没(?:有)?(?:做到|准时|守约|提前|看到|看见|收到)|并不准时|又迟到|没说好|没约|不信你|才怪");
    private static final Pattern FLASHBACK = Pattern.compile("^[\\s【（(]*(?:倒叙|回忆|闪回|梦境|假设|我想起|还记得|梦见)");
    private static final Pattern PRESSURE = Pattern.compile("你必须听我的|我不准你走|你没有选择|我不管你愿不愿意");
    private static final Pattern SPACE = Pattern.compile("我尊重你的选择|我不会勉强你|你可以拒绝|等你准备好了再说");
    private static final Pattern PLAN = Pattern.compile("我们一起|咱们一起|我们分工|咱们分工|我来负责");
    private static final Pattern AGREE = Pattern.compile("那就这么定了|我同意|我来配合|我们一起吧|按你说的办|好[，, ]*一起");
    private static final Pattern DISAGREE = Pattern.compile("我不同意|我反对|别替我做决定|我不赞成");
    private static final Pattern HURT = Pattern.compile("我骗了你|我故意骗你|我撒谎了|我又失约|我失约了|我爽约了|我又迟到了|我违背了承诺|我背叛了你|我讨厌你|我不信任你|我不相信你|别再来找我");
    private static final Pattern SORRY = Pattern.compile("我错了|对不起|我道歉|我很抱歉|是我的错");
    private static final Pattern PEACE = Pattern.compile("我们和好吧|咱们和好吧|我原谅你了|我们和好了");
    private static final Pattern CARE = Pattern.compile("我相信你|我信任你|我支持你|我会陪着你|我喜欢你|我很在乎你|我很感激你");
    private static final Pattern THANKS = Pattern.compile("谢谢你|多亏了你|辛苦你了");
    private static final Pattern WORRY = Pattern.compile("我很难过|我好累|我很害怕|我生病了|我不舒服|我受伤了");
    private static final Pattern REFUSE = Pattern.compile("不能当作没发生|信任.{0,6}(?:慢慢|没恢复)|没法当作没发生|不能说原谅|还没原谅|不能原谅|不想和好|没法原谅|不会原谅|还在生气|还没准备好原谅|(?:不能|没法|无法|不太敢|不敢|不会)(?:再|马上|立刻)?(?:相信|信任|信)你|不代表.{0,5}(?:原谅|和好|信任)|还没和好");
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

    public int trust, closeness, safety, rapport, speed;
    public int affection, familiarity, tension;
    public boolean autoSpeed;
    private JSONArray growth;
    private int growthLimit;
    private String confirmed="";
    private boolean apologized;
    private int lastHabit=-10, lastRepair=-10;
    private String pending="";
    public boolean hideScores;
    private int cooling;
    private final Deque<String> events = new ArrayDeque<>();
    private int lastPlan = -10, lastSpace = -10, lastPressure = -10;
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

    /** Keep the old explicit reaction setting. Read only a bounded persona prefix. */
    public static JSONObject profile(JSONObject base, String persona) {
        if (base.has("speed") && !base.optBoolean("autoSpeed")) return base;
        String text=persona.substring(0,Math.min(persona.length(),2000));
        int reaction=SLOW.matcher(text).find()?1:FAST.matcher(text).find()?2:0;
        try {
            return read(base.toString()).put("autoSpeed",true).put("speed",reaction);
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    private RoleState(JSONObject base) {
        growth=base.optJSONArray("growth");
        growthLimit=Math.max(0,Math.min(2,base.optInt("growthLimit",1)));
        trust = bounded(base.optInt("trust", 50));
        closeness = bounded(base.optInt("closeness", 50));
        safety = bounded(base.optInt("safety", 50));
        rapport = bounded(base.optInt("rapport", 50));
        affection=bounded(base.optInt("affection",50));
        familiarity=bounded(base.optInt("familiarity",50));
        tension=bounded(base.optInt("tension",base.optString("conflict").isEmpty()?0:25));
        autoSpeed=base.optBoolean("autoSpeed",!base.has("speed"));
        speed = base.optInt("speed");
        if (speed < 0 || speed >= 3) speed = 0;
        hideScores = base.optBoolean("hideScores");
        cooling = Math.min(5, Math.max(0, base.optInt("cooling")));
        JSONArray history = base.optJSONArray("events");
        if (history != null) for (int i = Math.max(0, history.length() - 8); i < history.length(); i++) {
            String event = history.optString(i);
            if (!event.isEmpty()) events.addLast(DiaryMemory.excerpt(event, 160));
        }
        apologized=base.optBoolean("apologized");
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
        state.startOver();
        return state.snapshot();
    }

    void startOver() {
        turns = 0;
        events.clear();
        growth=null;
        confirmed="";
    }

    public String history() {
        StringBuilder text = new StringBuilder();
        for (String event : events) text.append(event).append("\n");
        return text.toString().trim();
    }

    private void record(String summary) {
        if (events.size() >= 8) events.removeFirst();
        events.addLast("第" + turns + "轮 · " + summary);
    }

    public JSONObject snapshot() {
        JSONObject o = new JSONObject();
        try {
            if (growth!=null) o.put("growth",growth);
            if (growthLimit!=1) o.put("growthLimit",growthLimit);
            return o.put("trust", bounded(trust)).put("closeness", bounded(closeness))
                    .put("safety", bounded(safety)).put("rapport", bounded(rapport))
                    .put("affection",affection).put("familiarity",familiarity).put("tension",tension)
                    .put("autoSpeed",autoSpeed).put("speed", speed).put("hideScores", hideScores).put("cooling", cooling)
                    .put("events", new JSONArray(events)).put("apologized",apologized)
                    .put("mood", mood).put("conflict", conflict).put("impression", impression)
                    .put("locked", locked).put("enabled", enabled).put("after", turns)
                    .put("avoid", avoid).put("length", length);
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    // Changing only the writing style must not freeze the current candidate into the relationship.
    static final String[] FIELDS = {"trust", "closeness", "safety", "rapport", "mood", "conflict", "impression", "locked", "enabled", "speed", "autoSpeed", "affection", "familiarity", "tension"};

    static boolean adjusted(JSONObject now, JSONObject before) {
        for (String key : FIELDS)
            if (!now.optString(key).equals(before.optString(key))) return true;
        return false;
    }

    public JSONObject changes(JSONObject base, JSONObject before) {
        if (adjusted(snapshot(), before)) {
            if (!mood.equals(before.optString("mood"))) cooling = 0;
            if (!conflict.equals(before.optString("conflict"))) {
                apologized=false;
                if (conflict.isEmpty() && tension==before.optInt("tension")) tension=0;
            }
            record("手动调整关系或反应设置");
            return snapshot();
        }
        try {
            return read(base.toString()).put("hideScores", hideScores).put("length", length).put("avoid", avoid);
        } catch (org.json.JSONException e) { throw new IllegalStateException(e); }
    }

    private static final Pattern APOLOGY=Pattern.compile("^(对不起|我很抱歉|是我的错|我错了)[，,]");
    private static String speech(String raw) {
        String text = raw.substring(0, Math.min(raw.length(), 800));
        if (FLASHBACK.matcher(text).find()) return "";
        text=APOLOGY.matcher(text).replaceFirst("$1。");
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

    private static final Pattern RETURNED=Pattern.compile("还齐了|(?:东西|笔|书|钥匙|物品|它)?我收下了|是还了|已经归还|都还清了");
    private static final Pattern DENY_RETURN=Pattern.compile("没(?:有)?还|并未|不算|才怪|还差|没收|不收|不代表|还没(?:有)?(?:还|收到|拿到|齐)|不能算|不承认|没有收|没拿到");

    // Only completed interactions count. Repeating an apology is never evidence of renewed trust.
    static int growthCue(String user,String reply) {
        if (reply.trim().isEmpty() || !possibleCue(user,"骗谎约叛厌信别必准选管尊勉拒等起工负责守兑按到还爽违")) return 0;
        String said=speech(user), response=speech(reply);
        if (said.isEmpty() || response.isEmpty()) return 0;
        if (HURT.matcher(said).find()) return -1;
        if (PRESSURE.matcher(said).find()) return -2;
        if (REPAIR.matcher(said).find() && !DENY_REPAIR.matcher(response).find()
                && !REFUSE.matcher(response).find()) {
            boolean handoff=said.contains("还给你了");
            if (handoff && DENY_RETURN.matcher(response).find()) return 0;
            if (ACK.matcher(response).find() || (handoff && RETURNED.matcher(response).find())) return 1;
        }
        if (SPACE.matcher(said).find()) return 2;
        if (PLAN.matcher(said).find()) {
            if (DISAGREE.matcher(response).find()) return -3;
            if (AGREE.matcher(response).find()) return 3;
        }
        return 0;
    }

    static String exchangeKind(String first, String second) {
        String a = speech(first), b = speech(second);
        if (DISAGREE.matcher(b).find()) return "表达分歧";
        if (REFUSE.matcher(b).find()) return "仍有顾虑";
        if (PLAN.matcher(a).find() && AGREE.matcher(b).find()) return "约定合作";
        if (SORRY.matcher(a).find() && ACCEPT.matcher(b).find()) return "接受道歉";
        if (THANKS.matcher(b).find() || THANKS.matcher(a).find()) return "表达感谢";
        if (CARE.matcher(a).find() || CARE.matcher(b).find()) return "表达支持或好感";
        return "对话";
    }

    private int step(int points) {
        if (speed == 1) return Math.max(1, points / 2);
        if (speed == 2) return points + (points + 1) / 2;
        return points;
    }

    // Cool only on completed, addressed turns. Time offline and other members' chats do not count.
    private void settle(int extra) {
        if (cooling == 0) return;
        cooling = Math.max(0,cooling-1-extra);
        if (cooling == 1 && !mood.isEmpty()) mood += "（渐缓）";
        if (cooling > 0) return;
        mood = conflict.isEmpty() ? "平静" : "谨慎";
        reason = extra>0 ? "剧情推进后情绪回落" : "连续交谈后情绪回落";
        record(reason + " · " + mood);
    }

    private static String delta(String label, int from, int to) {
        return from == to ? "" : "  " + label + (to > from ? "↑" : "↓");
    }

    private void dispute(String issue) {
        if (conflict.contains(issue)) return;
        conflict=DiaryMemory.excerpt(conflict.isEmpty()?issue:conflict+"；"+issue,120);
        apologized=false;
    }

    // The two non-literal player rules (habit, repair) always start
    // with 我. Only refusal/acceptance and mood can originate in a reply
    // without any matching player rule. The actual rules still run in order.
    private static final LiteralGroups PLAYER_PHRASES=new LiteralGroups(
            HURT.pattern(),PRESSURE.pattern(),SPACE.pattern(),SORRY.pattern(),PEACE.pattern(),
            CARE.pattern(),THANKS.pattern(),WORRY.pattern(),PLAN.pattern());
    private static final LiteralGroups RESPONSE_PHRASES=new LiteralGroups(
            "没发生|信|原谅|和好|生气|道歉|我很开心|我很高兴|我很失望");

    private void apply(String user, String reply) {
        if (FLASHBACK.matcher(user).region(0,Math.min(800,user.length())).lookingAt()) return;
        interactions++;
        int extra=cooling==0?0:StoryDay.coolingSteps(user);
        if ((!possibleCue(user, "骗谎约叛厌信别错歉对和谅支陪欢乎感谢亏辛难累怕病舒伤必准选管尊勉拒等起工负责平习通每般向从偏最喝吃过守兑按到还爽违")
                && !possibleCue(reply, "谅和气信歉开心兴望同反决定赞配起办"))
                || user.length()<=800 && reply.length()<=800 && user.indexOf('我')<0
                        && PLAYER_PHRASES.find(user)==0 && RESPONSE_PHRASES.find(reply)==0) {
            settle(extra);
            return;
        }
        String text = speech(user);
        String answer = speech(reply);
        int oldTrust = trust, oldCloseness = closeness, oldSafety = safety, oldRapport = rapport;
        int oldAffection=affection, oldFamiliarity=familiarity, oldTension=tension;
        String previous = reason;
        reason = "";
        Matcher hurt = HURT.matcher(text);
        if (hurt.find()) {
            // Repeating the same admission during one dispute is not a new incident.
            if (conflict.isEmpty() || !hurt.group().equals(lastHurtCue) || interactions - lastHurt > 3) {
                affection -= step(5);
                tension += step(30);
                trust -= step(8);
                closeness -= step(4);
                safety -= step(4);
            }
            lastHurtCue = hurt.group();
            lastHurt = interactions;
            String cue=hurt.group();
            String issue=cue.contains("约") || cue.contains("迟到") || cue.contains("承诺") ? "玩家未能守约"
                    : cue.contains("背叛") ? "玩家承认背叛" : cue.contains("骗") || cue.contains("谎") ? "玩家承认说谎" : "玩家明确表达疏远";
            dispute(issue);
            mood = "受伤、谨慎";
            reason = "玩家表达疏远或承认失信";
        } else if (PRESSURE.matcher(text).find()) {
            if (interactions - lastPressure > 3) {
                safety -= step(6);
                tension += step(20);
                affection -= step(3);
            }
            lastPressure = interactions;
            dispute("个人选择没有得到尊重");
            mood = "戒备";
            reason = "玩家施加压力";
        } else if (REPAIR.matcher(text).find() && ACK.matcher(answer).find()
                && !DENY_REPAIR.matcher(answer).find() && !REFUSE.matcher(answer).find()) {
            if (interactions-lastRepair>3) {
                trust += step(2);
                tension = Math.max(conflict.isEmpty()?0:1,tension-step(8));
                reason = "履行约定得到回应";
                mood = conflict.isEmpty()?"安心":"有所放松，仍需观察";
            }
            lastRepair=interactions;
        } else if (SPACE.matcher(text).find()) {
            if (interactions - lastSpace > 3) safety += step(3);
            lastSpace = interactions;
            mood = conflict.isEmpty() ? "安心" : "放松了一些，仍有顾虑";
            reason = "玩家明确尊重选择";
        } else if (!conflict.isEmpty() && (SORRY.matcher(text).find() || PEACE.matcher(text).find())) {
            // Words can ease tension once, but never earn trust on their own.
            if (tension>10 && !apologized) tension=Math.max(10,tension-step(6));
            apologized=true;
            mood = "有所缓和，仍有顾虑";
            reason = "玩家表达歉意或和解意愿";
        } else if (WORRY.matcher(text).find()) {
            mood = "担心";
            reason = "玩家提到身体或情绪不适";
        } else if (CARE.matcher(text).find() || THANKS.matcher(text).find()) {
            // Politeness can warm a conversation without establishing trust or settling disputes.
            if (conflict.isEmpty() && interactions - lastCare > 3) {
                if (CARE.matcher(text).find()) {
                    affection += step(3);
                    trust += step(2);
                    closeness += step(2);
                } else if (closeness < 55) {
                    closeness = Math.min(55, closeness + step(1));
                }
            }
            lastCare = interactions;
            mood = conflict.isEmpty() ? "温暖" : "有些触动，仍有顾虑";
            if (impression.isEmpty()) impression = "表达过感谢、支持或好感";
            reason = "玩家表达感谢、支持或好感";
        }
        boolean habitOnly=false;
        if (HABIT.matcher(text).find()) {
            if (interactions-lastHabit>3 && familiarity<85) {
                familiarity=Math.min(85,familiarity+step(3));
                habitOnly=reason.isEmpty();
                reason+=(reason.isEmpty()?"":"，")+"玩家分享生活习惯";
            }
            lastHabit=interactions;
        }
        if (PLAN.matcher(text).find()) {
            boolean opposed = DISAGREE.matcher(answer).find();
            if (opposed || AGREE.matcher(answer).find()) {
                if (interactions - lastPlan > 3) rapport += (opposed ? -1 : 1) * step(2);
                lastPlan = interactions;
                habitOnly=false;
                if (reason.isEmpty()) mood = opposed ? "有分歧" : "合拍";
                reason += (reason.isEmpty() ? "" : "，") + (opposed ? "角色反对提议" : "双方约定合作");
            }
        }
        String cause = reason;
        boolean reserved = answer.contains("还需要时间")
                && (SORRY.matcher(text).find() || ACCEPT.matcher(answer).find());
        if (REFUSE.matcher(answer).find() || reserved) {
            if (conflict.isEmpty()) {
                dispute("角色明确表示尚未释怀");
                tension=Math.max(tension,step(15));
            }
            mood = "仍有芥蒂";
            reason = "角色尚未接受和解";
        } else if (!conflict.isEmpty() && ACCEPT.matcher(answer).find()) {
            conflict = "";
            tension=0;
            apologized=false;
            mood = "释然";
            trust += step(3);
            reason = "角色明确接受和解";
        } else if (answer.contains("我很开心") || answer.contains("我很高兴")) {
            mood = "开心";
            reason = "角色表达高兴";
        } else if (answer.contains("我很生气") || answer.contains("我很失望")) {
            mood = "不快";
            reason = "角色表达不满";
        }
        if (reason.isEmpty()) {
            reason = previous;
            settle(extra);
            return;
        }
        if (!cause.isEmpty() && !cause.equals(reason)) reason = cause + "，" + reason;
        affection=bounded(affection);
        tension=bounded(tension);
        trust = bounded(trust);
        closeness = bounded(closeness);
        safety = bounded(safety);
        rapport = bounded(rapport);
        if (habitOnly && reason.equals(cause)) {
            reason=previous;
            record(cause+delta("熟悉",oldFamiliarity,familiarity));
            settle(extra);
            return;
        }
        cooling = speed == 1 ? 5 : speed == 2 ? 2 : 3;
        record(reason + delta("信任", oldTrust, trust) + delta("亲近", oldCloseness, closeness)
                + delta("安心", oldSafety, safety) + delta("默契", oldRapport, rapport)
                + delta("好感",oldAffection,affection) + delta("熟悉",oldFamiliarity,familiarity)
                + delta("矛盾",oldTension,tension) + (mood.isEmpty()?"":" · "+mood));
    }

    public static int turnCount(List<JSONObject> log) {
        if (log instanceof PagedChat) return ((PagedChat)log).turnCount();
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
        return evaluate(base, log, name, group, alternate, "");
    }

    static final class Checkpoint {
        final int cursor;
        final RoleState state;
        Checkpoint(int cursor, RoleState state) { this.cursor = cursor; this.state = state; }
    }

    private RoleState copy() {
        RoleState value = new RoleState(snapshot());
        value.turns = turns;
        value.reason = reason;
        value.interactions = interactions;
        value.lastPlan = lastPlan;
        value.lastSpace = lastSpace;
        value.lastPressure = lastPressure;
        value.lastHabit=lastHabit;
        value.lastRepair=lastRepair;
        value.lastCare = lastCare;
        value.lastHurt = lastHurt;
        value.lastHurtCue = lastHurtCue;
        return value;
    }

    static RoleState evaluate(JSONObject base, List<JSONObject> log, String name, boolean group,
                              boolean alternate, String uid) {
        RoleState state = new RoleState(base);
        int after = Math.max(0, base.optInt("after"));
        SceneAccess.Scoped scoped = log instanceof SceneAccess.Scoped ? (SceneAccess.Scoped) log : null;
        PagedChat source = scoped != null ? scoped.log : log instanceof PagedChat ? (PagedChat) log : null;
        int from = 0;
        if (source != null && source.paged()) {
            int cursor = ReplyChoices.player(log);
            if (cursor < 0) return state;
            String key = checkpointKey(base,name,uid,group,scoped);
            Checkpoint saved = source.checkpoints.get(key);
            if (saved != null && saved.cursor <= cursor) {
                from = saved.cursor;
                state = saved.state.copy();
            }
            // Always leave the last, selectable turn outside the checkpoint.
            if (from < cursor) {
                replay(state, after, log, from, cursor, name, group, uid);
                if (!source.broken()) source.checkpoints.put(key, new Checkpoint(cursor, state.copy()));
            }
            from = cursor;
        }
        int end = alternate ? ReplyChoices.player(log) + 1 : log.size();
        replay(state, after, log, from, end, name, group, uid);
        state.includeGrowth(base,log,end,name,uid);
        if (end>0 && state.enabled && !state.locked && isUser(log.get(end-1)))
            state.pending=ChatApi.string(log.get(end-1),"content");
        return state;
    }

    /** A cold group has the same stream of visible turns for every participant.
     * Read it once while keeping the checkpoint and decisions of each role separate. */
    private static final class Participant {
        final RoleState state;
        final int after, from;
        final String name, uid;
        final StringBuilder replies=new StringBuilder();
        boolean listening, first, addressed;

        Participant(RoleState state,int after,int from,String name,String uid) {
            this.state=state;
            this.after=after;
            this.from=from;
            this.name=name;
            this.uid=uid;
        }

        void finish(String user,boolean group,int addressLength) {
            if (!listening || replies.length()==0) return;
            boolean direct=!group || (addressLength>0 ? addressed
                    : !user.startsWith("@") && (first || user.contains("你们") || user.contains("大家")));
            if (direct) state.apply(user,replies.toString());
        }

        boolean start(int index) {
            if (index<from) return false;
            state.turns++;
            first=addressed=false;
            replies.setLength(0);
            listening=state.enabled && !state.locked && state.turns>after;
            return listening;
        }
    }

    private static String checkpointKey(JSONObject base,String name,String uid,boolean group,SceneAccess.Scoped scoped) {
        return new JSONArray().put(base.toString()).put(name).put(uid).put(group)
                .put(scoped==null?"":scoped.scope).toString();
    }

    static void prepareGroup(List<JSONObject> bases,SceneAccess.Scoped log,List<String> names,List<String> ids) {
        int cursor=ReplyChoices.player(log);
        if (cursor<=0) return;
        PagedChat source=log.log;
        List<Participant> active=new java.util.ArrayList<>();
        List<String> keys=new java.util.ArrayList<>();
        int start=cursor;
        for (int i=0;i<names.size();i++) {
            JSONObject base=bases.get(i);
            String key=checkpointKey(base,names.get(i),ids.get(i),true,log);
            Checkpoint saved=source.checkpoints.get(key);
            if (saved!=null && saved.cursor==cursor) continue;
            boolean resume=saved!=null && saved.cursor<cursor;
            int from=resume?saved.cursor:0;
            RoleState state=resume?saved.state.copy():new RoleState(base);
            active.add(new Participant(state,Math.max(0,base.optInt("after")),from,names.get(i),ids.get(i)));
            keys.add(key);
            start=Math.min(start,from);
        }
        if (active.isEmpty()) return;
        replay(active,log,start,cursor,true);
        if (!source.broken()) for (int i=0;i<active.size();i++)
            source.checkpoints.put(keys.get(i),new Checkpoint(cursor,active.get(i).state));
    }

    private static void replay(RoleState state,int after,List<JSONObject> log,int from,int end,
                               String name,boolean group,String uid) {
        replay(java.util.Collections.singletonList(new Participant(state,after,from,name,uid)),log,from,end,group);
    }

    private static void replay(List<Participant> roles,List<JSONObject> log,int from,int end,boolean group) {
        String user="";
        int addressLength=0;
        Set<String> speakers=new HashSet<>();
        JSONObject previous=null;
        boolean listening=false;
        for (int i=from;i<=end;i++) {
            JSONObject line=i<end ? log.get(i) : null;
            if (line!=null && line.length()==0) continue;
            if (line==null || isUser(line)) {
                for (Participant role:roles) role.finish(user,group,addressLength);
                if (line==null) break;
                user=ChatApi.string(line,"content").trim();
                previous=null;
                addressLength=0;
                listening=false;
                for (Participant role:roles) listening|=role.start(i);
                if (group && listening) {
                    speakers.clear();
                    for (int j=i+1;j<end;j++) {
                        JSONObject next=log.get(j);
                        if (next.length()==0) continue;
                        if (isUser(next)) break;
                        if (!"narrator".equals(next.optString("who"))) speakers.add(next.optString("name"));
                    }
                }
            } else if (listening && !"narrator".equals(line.optString("who"))) {
                String speaker=ChatApi.string(line,"name");
                boolean addressed=group && speaker.length()>addressLength && (user.contains("@"+speaker)
                        || user.startsWith(speaker+"，") || user.startsWith(speaker+","));
                if (addressed) addressLength=speaker.length();
                boolean peer=group && speakers.size()>1 && GroupRelations.memberReply(line,previous,speakers);
                for (Participant role:roles) {
                    if (!role.listening) continue;
                    boolean matches=!role.uid.isEmpty() && line.has("speakerId")
                            ? role.uid.equals(line.optString("speakerId")) : speaker.equals(role.name) || !group && speaker.isEmpty();
                    if (previous==null) role.first=matches;
                    if (addressed) role.addressed=matches;
                    if (matches && role.replies.length()<800 && !peer) {
                        String content=ChatApi.string(line,"content");
                        role.replies.append(content,0,Math.min(800,content.length())).append('\n');
                    }
                }
                previous=line;
            }
        }
    }

    static String level(int score) {
        if (score < 30) return "低";
        if (score < 50) return "有所保留";
        if (score == 50) return "按原本人设";
        return score < 60 ? "略有提升" : score < 75 ? "较高" : "高";
    }

    static String tensionLevel(int value) {
        return value==0?"无":value<15?"轻微":value<40?"有芥蒂":value<70?"明显":"强烈";
    }

    // Project the current heading for the model without committing a failed or alternate turn.
    private String currentMood() {
        if (cooling==0 || pending.isEmpty()) return mood;
        int elapsed=StoryDay.coolingSteps(pending);
        if (elapsed>=cooling) return conflict.isEmpty()?"平静":"谨慎";
        if (elapsed>0 && !mood.contains("渐缓")) return mood+"（渐缓）";
        return mood;
    }

    void includeGrowth(JSONObject base,List<JSONObject> log,int end,String name,String uid) {
        JSONArray steps=base.optJSONArray("growth");
        if (enabled && steps!=null && steps.length()>0)
            confirmed=new PersonaGrowth(base,log,end,name,uid).summary();
    }

    public String prompt(String name) {
        StringBuilder out = new StringBuilder();
        if (enabled && (affection!=50 || familiarity!=50 || tension>0 || trust != 50 || closeness != 50 || safety != 50 || rapport != 50 || !mood.isEmpty() || !conflict.isEmpty() || !impression.isEmpty())) {
            out.append("\n【").append(name).append("对玩家的态度参考】信任：").append(level(trust))
                    .append("，亲近：").append(level(closeness));
            if (affection!=50) out.append("，好感：").append(level(affection));
            if (familiarity!=50) out.append("，熟悉：").append(level(familiarity));
            if (tension>0) out.append("，矛盾程度：").append(tensionLevel(tension));
            if (safety != 50) out.append("，相处安全感：").append(level(safety));
            if (rapport != 50) out.append("，合作默契：").append(level(rapport));
            if (!mood.isEmpty()) out.append("，情绪：").append(DiaryMemory.excerpt(currentMood(), 40));
            if (!conflict.isEmpty()) out.append("，未解决：").append(DiaryMemory.excerpt(conflict, 120));
            if (!impression.isEmpty()) out.append("，印象：").append(DiaryMemory.excerpt(impression, 120));
            out.append("。用称呼、距离和选择自然表现，不报数值或复述设定。好感与亲近不等于恋爱。");
            if (trust<50 || tension>0 || !conflict.isEmpty())
                out.append("情绪平复和道歉不能代替履约。看实际行动再恢复信任，涉及秘密、托付时可以保留或拒绝。当玩家转向饮食、天气等日常话题时，直接聊新话题，不追问旧事。");
            if (familiarity!=50) out.append("熟悉程度只影响相处方式，习惯以本人说过的话为准，不补写共同经历。");
            out.append('\n');
        }
        if (enabled && !confirmed.isEmpty()) {
            out.append("【").append(name).append("与玩家相处的变化】").append(confirmed)
                    .append("只在相关场合自然体现，不能违背原设定、替代信任修复或推广到其他人。\n");
        }
        if (length != 0) out.append(name).append("的回复长度：").append(LENGTHS[length]).append("。\n");
        if (!avoid.isEmpty()) out.append(name).append("尽量避开以下措辞或动作（只作表达偏好）：")
                .append(DiaryMemory.excerpt(avoid, 150)).append("\n");
        return out.toString();
    }
}
