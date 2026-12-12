import com.cos.common.ReplyChoices;
import com.cos.common.ReplyStyle;
import com.cos.common.RoleState;
import java.util.*;
import org.json.JSONObject;

public final class RoleStateTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }
    private static JSONObject user(String content) throws Exception {
        return new JSONObject().put("who", "user").put("content", content);
    }
    private static JSONObject role(String text) {
        return ReplyChoices.line("assistant", "阿梅", text);
    }
    private static RoleState current(List<JSONObject> log) {
        return RoleState.evaluate(new JSONObject(), log, "阿梅", true, false);
    }
    public static void main(String[] args) throws Exception {
        List<JSONObject> log = new ArrayList<>();
        log.add(user("我骗了你。"));
        check(current(log).trust == 50, "pending or stopped turn");
        log.add(ReplyChoices.line("narrator", "", "我很开心"));
        log.add(role("先别说了。"));
        log.add(role("我想静一静。"));
        check(current(log).trust == 42, "one update per turn despite multiple segments");
        check(RoleState.evaluate(new JSONObject(),log,"小叶",true,false).trust == 50, "silent member");
        log.add(ReplyChoices.line("assistant", "小叶", "你们先冷静一下。"));
        check(RoleState.evaluate(new JSONObject(),log,"小叶",true,false).trust == 50, "mediator unaffected");
        log.get(0).put("content", "@小叶 我骗了你。");
        check(current(log).trust == 50 && RoleState.evaluate(new JSONObject(),log,"小叶",true,false).trust == 42,
                "addressed speaker takes precedence");
        log.get(0).put("content", "我骗了你。");
        log.add(user("对不起，我们和好吧。"));
        log.add(role("我还没原谅你。"));
        check(!current(log).conflict.isEmpty(), "apology does not erase conflict");
        check(ReplyChoices.choose(log, 1, Collections.singletonList(role("我接受你的道歉。"))), "new alternative");
        check(current(log).conflict.isEmpty() && current(log).trust == 45, "explicit reconciliation");
        check(!RoleState.evaluate(new JSONObject(),log,"阿梅",true,true).conflict.isEmpty(), "alternate prompt omits live reply");
        RoleState state = current(log);
        JSONObject before = state.snapshot();
        state.avoid = "挑眉";
        JSONObject preferences = state.changes(new JSONObject(), before);
        ReplyChoices.choose(log, 0, null);
        RoleState changed = RoleState.evaluate(preferences,log,"阿梅",true,false);
        check(!changed.conflict.isEmpty() && changed.prompt("阿梅").contains("挑眉"), "style does not commit unselected answer");
        changed.locked = true;
        changed.trust = 73;
        JSONObject fixed = changed.snapshot();
        log.add(user("我又失约了"));
        log.add(role("我很生气"));
        check(RoleState.evaluate(fixed,log,"阿梅",true,false).trust == 73, "lock");
        fixed.put("locked",false);
        check(RoleState.evaluate(fixed,log,"阿梅",true,false).trust == 65, "manual baseline");
        for (String text : new String[]{"如果我骗了你呢", "我骗了你？", "她说我骗了你", "“我骗了你”是台词"}) {
            check(current(Arrays.asList(user(text),role("嗯"))).trust == 50, "ignore " + text);
        }
        log.clear();
        for (String text : new String[]{"不是我骗了你", "我骗了你吗", "@小叶 我骗了你", "我没说我骗了你"}) {
            check(current(Arrays.asList(user(text), role("嗯"))).trust == 50, "ignore " + text);
        }
        log.add(user("我骗了你。你说我该怎么办？"));
        log.add(role("我很失望。"));
        check(current(log).trust == 42, "question does not mask a separate statement");
        log.add(user("我骗了你。"));
        log.add(role("我知道。"));
        check(current(log).trust == 42, "repeating an admission does not compound penalty");
        log.add(user("对不起"));
        log.add(role("我接受你的道歉，但我现在不太敢信你。"));
        check(!current(log).conflict.isEmpty() && current(log).trust == 42, "qualified acceptance");
        for (int i = 0; i < 30; i++) {
            log.add(user("谢谢你"));
            log.add(role("嗯"));
        }
        check(current(log).trust == 42 && current(log).closeness == 46, "gratitude cannot bypass conflict");
        log.clear();
        for (int i = 0; i < 30; i++) {
            log.add(user("谢谢你"));
            log.add(role("嗯"));
        }
        check(current(log).trust == 50 && current(log).closeness == 51, "politeness has diminishing returns");
        log.clear();
        log.add(user("谢谢你！"));
        log.add(role("（挑了挑眉）真的？"));
        log.add(role("（挑了挑眉）怎么了？"));
        check(current(log).closeness > 50 && current(log).mood.equals("温暖"), "positive cue");
        check(ReplyStyle.guidance(log,log.size(),false).contains("陈述句"), "question streak");
        ReplyStyle style = new ReplyStyle();
        check(style.clean("甲","（挑了挑眉）好").contains("挑") && style.clean("甲","（挑了挑眉）嗯").equals("嗯")
                && style.clean("乙","（挑了挑眉）嗯").contains("挑"), "gesture suppression per speaker");
        check(style.clean("甲","（拿起钥匙）").equals(style.clean("甲","（拿起钥匙）")), "preserve plot actions");
        log.get(0).put("content","明天见");
        check(current(log).closeness == 50, "edited player line");
    }
}
