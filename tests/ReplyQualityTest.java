package com.cos.common;

import java.util.*;
import org.json.*;
import com.cos.common.ReplyQuality.Actor;
import com.cos.common.ReplyQuality.Part;

public final class ReplyQualityTest {
    private static void check(boolean test, String reason) {
        if (!test) throw new AssertionError(reason);
        System.out.println("PASS " + reason);
    }

    private static JSONObject line(String who, String name, String text, String direct, String... audience)
            throws Exception {
        JSONObject line = new JSONObject().put("who",who).put("name",name).put("content",text);
        SceneAccess.stamp(line, new JSONArray(Arrays.asList(audience)), direct);
        return line;
    }

    public static void main(String[] args) throws Exception {
        Actor role = new Actor("梅", "她从不说「再见」。", "挑眉、咂舌");
        JSONObject player = line("user","","还在吗？","");
        JSONObject reply = line("char","梅","第二天（看了我一眼）你点了点头。（挑眉）再见。\n【玩家】好","");
        String before = reply.toString();
        List<String> hints = ReplyQuality.check(Arrays.asList(reply,player,reply),2,role,"冬");
        check(hints.size()==8 && reply.toString().equals(before), "eight advisory rules, no message mutation");
        JSONObject calm = line("char","梅","（放下杯子）我还在这里。","");
        check(ReplyQuality.check(Arrays.asList(player,calm),1,role,"冬").isEmpty(),"clean reply");
        JSONObject nextDay = line("user","","第二天醒了。","");
        JSONObject response = line("char","梅","第二天早上，雨停了。","");
        check(ReplyQuality.check(Arrays.asList(nextDay,response),1,role,"冬").isEmpty(),"player-authorized time jump");
        String original = "🌙 我在。\r\n我在。\r\n晚安。";
        Part chosen = ReplyQuality.parts(original).get(2);
        check(chosen.replace("别怕。","梅").equals("🌙 我在。\r\n别怕。\r\n晚安。"), "second duplicate only, CRLF and Unicode");
        check(ReplyQuality.parts("好。再见！").get(1).replace("好呀。","梅").equals("好呀。再见！"),"single paragraph split");
        for (String invalid : new String[]{" ", "【玩家】我同意", "梅：你好", "好。\n旁白：天亮了"}) {
            try { chosen.replace(invalid,"梅"); throw new AssertionError("unexpected output"); }
            catch (IllegalArgumentException expected) { }
        }
        check(true,"empty and multi-speaker replies rejected");
        JSONObject hidden = line("assistant","梅","离场秘密（挑眉）","","m");
        JSONObject dm = line("assistant","梅","私聊秘密（挑眉）","m","m");
        JSONObject source = line("user","","公开话题","","m","b").put("otherReplies","候选秘密");
        JSONObject answer = line("assistant","梅","（挑眉）好的。","","m","b").put("speakerId","m");
        List<JSONObject> group = Arrays.asList(hidden,dm,source,answer);
        Actor groupRole = Actor.group(answer,"m","梅","当前角色","");
        check(ReplyQuality.check(group,3,groupRole,"").isEmpty(),"hidden context cannot trigger duplicate warnings");
        String body = ReplyQuality.request("model",groupRole,group,3,ReplyQuality.parts(answer.getString("content")).get(0),
                "冬","世界","街道","自然").toString();
        check(body.contains("公开话题") && body.contains("当前角色") && !body.contains("秘密") && !body.contains("speakerId"),
                "preserve exact audience and omit unselected variants");
        check(Actor.group(answer,"b","梅","","")==null && Actor.group(dm,"b","梅","","")==null,
                "renamed or replaced speaker cannot impersonate original UID");
        JSONObject otherDm = line("user","","乙的私聊","b","b");
        JSONObject direct = line("user","","梅的私聊","m","m");
        group = Arrays.asList(source,otherDm,direct,dm);
        String privateBody = ReplyQuality.request("model",Actor.group(dm,"m","梅","",""),group,3,
                ReplyQuality.parts(dm.getString("content")).get(0),"","","","").toString();
        check(!privateBody.contains("乙的私聊") && privateBody.contains("梅的私聊")
                && privateBody.contains("公开话题"), "private rewrite limited to speaker");
        try {
            ReplyQuality.request("model",role,Arrays.asList(player,calm,player),1,
                    ReplyQuality.parts(calm.getString("content")).get(0),"","","","");
            throw new AssertionError("allowed old round");
        } catch (JSONException expected) {}
        check(true, "stale round refused");
        JSONObject question = line("user", "", "你知道备用地点吗？", "", "m", "b");
        JSONObject denial = line("assistant", "梅", "群里没提过，我确实不知道。", "", "m", "b");
        String unchanged = denial.toString();
        List<String> publicHints = ReplyQuality.check(Arrays.asList(question, denial), 1, groupRole, "");
        check(publicHints.size() == 1 && publicHints.get(0).contains("群聊记录") && unchanged.equals(denial.toString()),
                "public knowledge warning is advisory only");
        JSONObject hiddenFact = line("user", "", "备用地点是「北门」。", "m", "m");
        JSONObject quoted = line("assistant", "梅", "「北门」我都没听人提过。", "", "m", "b");
        check(ReplyQuality.check(Arrays.asList(hiddenFact, question, quoted), 2, groupRole, "")
                        .equals(ReplyQuality.check(Arrays.asList(question, quoted), 1, groupRole, "")),
                "hidden private fact cannot change public review");
        JSONObject askPrivate = line("user", "", "你还记得备用地点吗？", "m", "m");
        JSONObject quotePrivate = line("assistant", "梅", "「北门」我都没听人提过。", "m", "m");
        Actor personal = Actor.group(quotePrivate, "m", "梅", "", "");
        hints = ReplyQuality.check(Arrays.asList(hiddenFact, askPrivate, quotePrivate), 2, personal, "");
        check(hints.size() == 1 && hints.get(0).contains("自相矛盾"), "repeated answer followed by denial");
        check(ReplyQuality.check(Arrays.asList(askPrivate, quotePrivate), 1, personal, "").isEmpty(),
                "no implicit knowledge without a visible fact");
        JSONObject cautious = line("assistant", "梅", "这事群里还没提过。", "", "m", "b");
        check(ReplyQuality.check(Arrays.asList(question, cautious), 1, groupRole, "").isEmpty(),
                "scoped uncertainty is allowed");
        check(ReplyQuality.check(Arrays.asList(question, denial), 1, role, "").isEmpty(),
                "no group-specific hints in solo chat");
    }
}
