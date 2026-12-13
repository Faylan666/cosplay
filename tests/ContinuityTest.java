import com.cos.common.*;
import java.util.*;
import org.json.*;

public class ContinuityTest {
    private static void check(boolean value, String note) {
        if (!value) throw new AssertionError(note);
        System.out.println("PASS " + note);
    }
    private static JSONObject user(String text) throws Exception {
        return new JSONObject().put("who","user").put("content",text);
    }
    public static void main(String[] args) throws Exception {
        for (boolean group : new boolean[]{false,true}) {
            JSONObject base = new JSONObject().put("trust",74).put("closeness",81).put("avoid","挑眉").put("length",1);
            List<JSONObject> log = Arrays.asList(user("我信任你"), ReplyChoices.line("assistant","梅","我很开心"));
            JSONObject carry = RoleState.newChat(base, log, "梅", group);
            check(carry.getInt("trust")==76 && carry.getInt("closeness")==83 && carry.getInt("after")==0,
                    "new conversation carries earned score " + group);
            check(RoleState.newChat(carry, Collections.emptyList(), "梅", group).getInt("closeness")==83,
                    "empty restart is idempotent " + group);
            RoleState next = RoleState.evaluate(new JSONObject(carry.toString()),log,"梅",group,false);
            check(next.closeness==85 && next.length==1 && next.avoid.equals("挑眉"),"first new turn and preferences " + group);
            base.put("locked",true).put("conflict","未说开");
            JSONObject locked=RoleState.newChat(base,log,"梅",group);
            check(locked.getInt("trust")==74 && locked.getBoolean("locked") && locked.getString("conflict").equals("未说开"),"locked state " + group);
        }
        JSONObject start=user("选路").put("otherReplies",new JSONArray().put("未来的答案"));
        JSONObject source = new JSONObject().put("messages", new JSONArray().put(start).put(ReplyChoices.line("char","梅","未来的答案")))
                .put("diaries",new JSONArray().put("未来的日记")).put("timeline","未来的事件").put("memories","未来的约定")
                .put("roles",new JSONArray().put(new JSONObject().put("relation",new JSONObject().put("after",2).put("mood","未来的情绪"))));
        JSONObject branch=PlotBranch.fork(new JSONObject(source.toString()),1);
        check(branch.getJSONArray("messages").length()==1 && !branch.toString().contains("未来"),"fork drops future content");
        check(source.getJSONArray("messages").length()==2 && start.has("otherReplies"),"original unchanged");
        check(PlotBranch.fork(new JSONObject(source.toString()),2).toString().equals(source.toString()),"full duplicate");
        List<JSONObject> log = new ArrayList<>();
        log.add(user("旧版公开"));
        JSONObject secret=user("私人消息"), missed=user("离场记录");
        SceneAccess.stamp(secret,new JSONArray().put("a"),"a");
        SceneAccess.stamp(missed,new JSONArray().put("a"),"");
        log.add(secret); log.add(missed);
        List<JSONObject> a=SceneAccess.view(log,Collections.singleton("a"),"a",true);
        List<JSONObject> b=SceneAccess.view(log,Collections.singleton("b"),"b",true);
        check(DiarySource.transcript(a,0,3,"梅",true).length()==3 && DiarySource.transcript(b,0,3,"叶",true).length()==1,"diary scopes");
        check(SceneAccess.view(log,Arrays.asList("a","b"),"",false).size()==1,"public intersection");
        check(SceneAccess.view(log,Collections.singleton("a"),"",false).size()==2,"private excluded from public reply");
        JSONArray refs=DiarySource.capture(a,0,3);
        check(DiarySource.resolve(b,refs,"叶",true).length()==0,"diary reference cannot cross audiences");
        StringBuilder longText=new StringBuilder("开头");
        for (int i=0;i<30000;i++) longText.append("🌸树影");
        longText.insert(60002,"琉璃兔在窗边");
        String[] fit=PromptBudget.fit("琉璃兔在哪里",longText+"末尾","短设定");
        check(fit[0].contains("琉璃兔在窗边") && fit[0].startsWith("开头") && fit[0].endsWith("末尾"),"relevant middle and boundaries");
        check(fit[1].equals("短设定") && fit[0].length()+fit[1].length()<=PromptBudget.LIMIT,"shared budget");
        check(java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(fit[0]),"Unicode boundaries");
    }
}
