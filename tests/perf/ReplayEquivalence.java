package com.cos.common;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Produce stable, comparable evidence with either the previous or the current binary. */
public final class ReplayEquivalence {
    private static final List<String> ids=Arrays.asList("Aa","BB","c"); // Java hash collision is intentional
    private static final List<String> labels=Arrays.asList("青","青禾","岚");
    private static final Map<String,String> names=new HashMap<>();
    private static final String[] player={
        "【第七天】清晨，收到信了。","第二天晚上，我错了。","如果我们见面，你会原谅我吗？","我支持你。",
        "@青禾 我又失约了。","大家，我相信你。","你们，咱们一起去吧。","青，别再来找我。",
        "我准时到了。","我这次把钥匙还给你了。","对不起，我在这里。","我也没说过。","我不会勉强你。",
        "我尊重你的选择。","我爱你，别担心。","次日，车站。","隔天清晨，等雨停。","睡了一觉。",
        "【日期：2028-02-28】晚上。","三天后 10:21","２小时后，我再来。","【回忆】我很生气。",
        "记得那次约定吗？","约好明天西门见。","更正，改到北门。","我平时喜欢喝绿茶。","我习惯早起散步。",
        "（闪回）我没有失约。","我很难过。","我不管你愿不愿意。","谢啦。","我很感激你。","半小时后，再试试。"
    };
    private static final String[] answer={
        "我同意。","阿青，我没说过。","青禾，我还需要时间。","我没有原谅你。","我很开心。","我不能再相信你。",
        "我很生气。","我很失望。","我们和好了。","我接受你的道歉。","看到了。","我原谅你了。","我不同意。",
        "我会替你保管钥匙。","我答应明天去。","原来是海风引起的误会。","如果放在口袋里呢？","我们终于抵达。",
        "你手里是地图。","我叫小白。","别担心。","我会陪你。","嗯，雨停了。","我发现了红色车票。","我没法当作没发生。"
    };
    private static final Method batch=prepare();
    private static Method prepare() {
        try { return GroupRelations.class.getDeclaredMethod("prepare",List.class,List.class,List.class,
                    List.class,Collection.class,String.class); }
        catch (NoSuchMethodException previous) { return null; }
    }

    private final List<JSONObject> source=new ArrayList<>();
    private final PagedChat log=new PagedChat();
    private final JSONArray timeline=new JSONArray();
    private final MessageDigest digest;
    private int fields;

    ReplayEquivalence(int seed) throws Exception {
        digest=MessageDigest.getInstance("SHA-256");
        Random random=new Random(seed);
        for (int at:new int[]{0,58,60,137,239,265,300,315,390,418,631}) {
            timeline.put(new JSONObject().put("dateFrom",at).put("剧情日期","第"+(random.nextInt(20)+1)+"天")
                    .put("剧情时间",at%2==0?"10:30":"深夜"));
        }
        for (int i=0;i<740+seed;i++) {
            int role=random.nextInt(3);
            boolean user=i%4==0 || i%27==1;
            String who=user?"user":i%19==0?"narrator":"assistant";
            String[] words=user?player:answer;
            JSONObject row=ReplyChoices.line(who,user?"":labels.get(role),words[random.nextInt(words.length)]);
            if (user && i%36==0) { row.remove("who"); row.put("role","user"); }
            if (!user && i%7!=0) row.put("speakerId",ids.get(role));
            if (i%73==0) row.put("favorite",true);
            if (i%97==0) row.put("eventOmit",true);
            if (i%113==0) row.put("eventNote","修订后的约定");
            String direct=i>=120 && i<420 ? ids.get(i%3==0?0:1) : random.nextInt(4)==0 ? ids.get(role) : "";
            SceneAccess.stamp(row,new JSONArray(direct.isEmpty()?i%5==1?ids.subList(0,2):ids:
                    Collections.singleton(direct)),direct);
            source.add(row);
        }
        log.open(source.size(),(first,last)->new JSONArray(source.subList(first,last)),null);
    }

    private void add(Object... values) {
        for (Object value:values) {
            byte[] data=String.valueOf(value).getBytes(StandardCharsets.UTF_8);
            digest.update(String.valueOf(data.length).getBytes(StandardCharsets.US_ASCII));
            digest.update((byte)0);
            digest.update(data);
            fields++;
        }
    }

    private void run(String direct,int round) throws Exception {
        List<String> audience=direct.isEmpty()?ids:Collections.singletonList(direct);
        int end=log.size();
        List<JSONObject> history=SceneAccess.relationshipView(log,audience,direct);
        List<JSONObject> bases=Arrays.asList(new JSONObject(),new JSONObject().put("after",16),
                new JSONObject().put("speed",2).put("sharedFor",new JSONArray(ids)).put("shared",new JSONObject().put("trust",63)));
        if (batch!=null) batch.invoke(null,bases,history,labels,ids,audience,direct);
        for (int m=0;m<ids.size();m++) for (boolean alternate:new boolean[]{false,true}) {
            RoleState role=GroupRelations.promptState(bases.get(m),history,labels.get(m),ids.get(m),audience,direct,alternate);
            add(role.snapshot(),role.reason,role.history(),role.prompt(labels.get(m)));
        }
        StoryDay.Clock clock=new StoryDay.Clock(log,audience,direct,timeline);
        add(clock.at(end),RoleState.turnCount(log));
        for (int i=end-1;i>=0;i--) {
            StoryDay.Moment moment=clock.atLine(i);
            add(moment.day,moment.time,moment.warning);
        }
        PlotTrail trail=PlotTrail.scan(log,end,audience,direct,timeline);
        EventMemory memory=EventMemory.scan(log,end,audience,direct,timeline,null);
        for (PlotTrail.Quote q:trail.browse()) add(q.at,q.position,q.day,q.kind,q.text,q.favorite);
        for (EventMemory.Event e:memory.entries) add(e.at,e.position,e.day,e.type,e.text,memory.active(e));
        for (String q:new String[]{"以前的钥匙呢？","记得那次约定吗？","上次是谁说要保管车票？","回顾一下。"})
            add(trail.prompt(q,names,12),memory.prompt(q));
        List<JSONObject> visible=SceneAccess.recent(log,audience,direct,end,1240);
        add(visible.size(),EventMemory.recap(visible,visible.size(),20,memory));
        if (!direct.isEmpty()) {
            add(DiaryBatch.pending(log,79,direct));
            for (DiaryBatch part:DiaryBatch.plan(log,73,end,25,names.get(direct),direct,6,timeline))
                add(part.storyDay,part.transcript,part.sources);
        }
        String fingerprint=Base64.getEncoder().encodeToString(digest.digest());
        System.out.println(round+" "+direct+" "+fields+" "+fingerprint);
        fields=0;
    }

    private void change(int round) throws Exception {
        if (round==1) {
            int position=log.size()-30;
            log.get(position).put("content","【第八天】中午，我们会再见的。").put("favorite",true);
            log.changed(position);
        }
        if (round==2) {
            int cut=log.size()-91;
            log.subList(cut,log.size()).clear();
            for (int i=0;i<38;i++) {
                JSONObject row=ReplyChoices.line(i%2==0?"user":"assistant",i%2==0?"":"青禾",i%2==0?"一周后，我们见面。":"我很开心。");
                SceneAccess.stamp(row,new JSONArray(ids),"");
                log.add(row);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        for (int i=0;i<ids.size();i++) names.put(ids.get(i),labels.get(i));
        for (int seed=1;seed<=Integer.parseInt(args[0]);seed++) {
            ReplayEquivalence example=new ReplayEquivalence(seed);
            for (int round=0;round<3;round++) {
                example.change(round);
                for (String scope:new String[]{"","Aa","BB","c"}) example.run(scope,round);
            }
        }
    }
}
