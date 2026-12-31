package com.cos.common;

import java.util.*;
import org.json.*;

public final class PersonaGrowthTest {
    private static void check(boolean ok,String msg) { if (!ok) throw new AssertionError(msg); }

    static JSONObject row(String role,String content) throws Exception {
        return new JSONObject().put("who",role).put("content",content);
    }
    static void turn(List<JSONObject> rows,String line,String reply) throws Exception {
        rows.add(row("user",line)); rows.add(row("char",reply));
    }
    static PersonaGrowth growth(JSONObject base,List<JSONObject> log) {
        return new PersonaGrowth(base,log,log.size(),"林舟","");
    }
    static String prompt(JSONObject base,List<JSONObject> rows,boolean alternate) {
        return RoleState.evaluate(base,rows,"林舟",false,alternate).prompt("林舟");
    }
    public static void main(String[] args) throws Exception {
        JSONObject base=new JSONObject();
        List<JSONObject> log=new ArrayList<>();
        turn(log,"我失约了。","我很生气。");
        int initial=RoleState.evaluate(base,log,"林舟",false,false).trust;
        for (int i=0;i<3;i++) turn(log,"对不起","给我时间。");
        check(initial==RoleState.evaluate(base,log,"林舟",false,false).trust,"repeated apologies");
        check(growth(base,log).proposals().isEmpty(),"apologies cannot change personality");
        turn(log,"如果我准时到了，你会来吗？","看到了。");
        turn(log,"我准时到了。","没看到你。");
        turn(log,"我准时到了。","没迟到。");
        turn(log,"我准时到了！","准时。");
        check(growth(base,log).proposals().isEmpty(),"duplicates and hypotheticals");
        turn(log,"我已经兑现了承诺。","说到做到。");
        PersonaGrowth g=growth(base,log);
        check(g.proposals().size()==1,"two distinct exchanges");
        check(!prompt(base,log,false).contains("低风险"),"candidate leaked");
        g.steps.put(g.proposals().get(0).encode()); g.save(base);
        check(prompt(base,log,false).contains("低风险"),"confirmed growth");
        check(!prompt(base,log,true).contains("低风险"),"alternate");
        JSONObject fork=PlotBranch.fork(new JSONObject().put("messages",new JSONArray(log))
                .put("relation",base.toString()),log.size()-1);
        check(new JSONObject(fork.getString("relation")).getJSONArray("growth").length()==0,"historical branch");
        JSONObject old=log.get(log.size()-1);
        log.set(log.size()-1,row("char","没迟到。"));
        check(!prompt(base,log,false).contains("低风险"),"changed quote");
        log.set(log.size()-1,old);
        turn(log,"今天我如约到了。","看到了。");
        turn(log,"明天另说。今天我把书还给你了。","收到了。");
        g=growth(base,log);
        check(g.proposals().isEmpty(),"light limit");
        g.limit=2;
        check(!g.proposals().isEmpty(),"second step");
        g.steps.put(g.proposals().get(0).encode());
        check(g.levels()[0]==2,"two steps");
        g.limit=1;check(g.levels()[0]==1,"tighten limit");
        g.limit=0;check(g.summary().isEmpty(),"pause");
        g.limit=2;g.steps.remove(1);check(g.levels()[0]==1,"undo");
        g.steps.put(g.steps.getJSONObject(0));check(g.levels()[0]==1,"duplicate imported proof");
        check(!RoleState.newChat(base,log,"林舟",false).has("growth"),"no unanchored transfer");
        check(RoleState.growthCue("我们一起去吧","我同意。")==3,"cooperation");
        check(RoleState.growthCue("你必须听我的","别替我做决定。")==-2,"coercion");
        check(RoleState.growthCue("我尊重你的选择","谢谢你。")==2,"respect");
        String returned="今天我把借的笔还给你了。";
        for (String yes:new String[]{"还齐了，我登记一下。","笔我收下了。","笔是还了，旧账另算。"})
            check(RoleState.growthCue(returned,yes)==1,"return acknowledged "+yes);
        for (String no:new String[]{"你确定还齐了吗？","还齐了才怪。","笔没还齐。","我收下了？","如果我收下了。","还齐了？还差两支。","收到了，但我还没原谅你。"})
            check(RoleState.growthCue(returned,no)==0,"ambiguous return "+no);
        log.clear();
        turn(log,"我尊重你的选择。","我自己会考虑。");
        turn(log,"你可以拒绝。","好。");
        for (int i=0;i<log.size();i++) {
            JSONObject r=log.get(i);
            if (i%2==1) r.put("who","assistant").put("speakerId","a").put("name","林舟");
            SceneAccess.stamp(r,new JSONArray().put("a"),"a");
        }
        base=new JSONObject();
        g=new PersonaGrowth(base,log,log.size(),"林舟","a");
        check(new PersonaGrowth(base,log,log.size(),"乙","b").proposals().isEmpty(),"absent role");
        check(g.proposals().size()==1,"personal");
        g.steps.put(g.proposals().get(0).encode());g.save(base);
        for (String direct:new String[]{"a","","b"}) {
            List<String> audience=direct.isEmpty()?Arrays.asList("a","b"):Collections.singletonList(direct);
            String text=GroupRelations.promptState(base,SceneAccess.relationshipView(log,audience,direct),
                    "新名字","a",audience,direct,false).prompt("新名字");
            check(text.contains("自己的需要")==direct.equals("a"),"audience "+direct);
        }
        check(!base.toString().contains("你可以拒绝"),"no raw private quote");
        System.out.println("PASS persona boundaries, apology replay, consent, limits, undo, provenance, forks and private visibility");
    }
}
