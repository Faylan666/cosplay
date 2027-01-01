package com.cos.common;

import org.json.*;
import java.util.*;

/**
 * Confirmed adjustments are small, fixed descriptions, never edits to a character file.
 * Source indices refer to the original log, including invisible placeholders.
 */
final class PersonaGrowth {
    static final String[] LIMITS={"保持原设定","轻微变化（每项最多一步）","渐进变化（每项最多两步）"};
    static final String[] AXES={"托付","表达需要","协作"};
    private static final String[][] EFFECTS={
        {"托付事情时多核实一次","对低风险的小事愿意试着托付"},
        {"更早说明自己的界限","有顾虑时愿意说出一点自己的需要"},
        {"合作前倾向先讲清分工","有共同目标时愿意提出分工"}
    };
    static final int MAX=12;
    final List<JSONObject> rows;
    final String name,uid;
    final int end;
    int limit;
    final JSONArray steps;

    PersonaGrowth(JSONObject base,List<JSONObject> rows,int end,String name,String uid) {
        this.rows=rows; this.end=Math.min(end,rows.size()); this.name=name; this.uid=uid;
        limit=Math.max(0,Math.min(2,base.optInt("growthLimit",1)));
        JSONArray saved=base.optJSONArray("growth");
        steps=new JSONArray();
        for (int i=0;saved!=null && i<Math.min(MAX,saved.length());i++) {
            JSONObject item=saved.optJSONObject(i);
            if (item!=null) steps.put(item);
        }
    }

    static String effect(int cue) { return EFFECTS[Math.abs(cue)-1][cue>0?1:0]; }
    static String axis(int cue) { return AXES[Math.abs(cue)-1]; }

    static final class Evidence {
        final int user,reply,cue;
        final String digest,text,channel,excerpt;

        Evidence(int user,int reply,int cue,JSONObject a,JSONObject b) {
            this.user=user; this.reply=reply; this.cue=cue;
            digest=PlotJournal.fingerprint(a)+"."+PlotJournal.fingerprint(b);
            text=ChatApi.string(a,"content").trim().replaceAll("[\\p{P}\\s]+","");
            channel=a.has("privateTo")?"私聊":"对话";
            excerpt=channel+" · 第 "+(user+1)+" 条\n玩家："+DiaryMemory.excerpt(a.optString("content"),96)
                    +"\n回应："+DiaryMemory.excerpt(b.optString("content"),96);
        }
    }

    private Evidence evidence(int index) {
        if (index<0 || index>=end-1) return null;
        JSONObject player=rows.get(index);
        if (!"user".equals(DiarySource.speakerRole(player))) return null;
        String text=ChatApi.string(player,"content").trim();
        if (text.isEmpty() || text.length()>800) return null;
        int reply=index+1;
        while (reply<end && reply-index<5 && "narrator".equals(DiarySource.speakerRole(rows.get(reply)))) reply++;
        if (reply>=end) return null;
        JSONObject answer=rows.get(reply);
        String role=DiarySource.speakerRole(answer);
        if (!"assistant".equals(role) && !"char".equals(role)) return null;
        if (!player.optString("privateTo").equals(answer.optString("privateTo"))) return null;
        if (!uid.isEmpty()) {
            if (!uid.equals(ChatApi.string(answer,"speakerId"))) return null;
            if (!SceneAccess.visible(player,Collections.singleton(uid),uid)
                    || !SceneAccess.visible(answer,Collections.singleton(uid),uid)) return null;
            String speaker=answer.optString("name");
            if (text.startsWith("@") && !text.startsWith("@"+speaker+" ") && !text.startsWith("@"+speaker+"，")) return null;
        } else if (!answer.optString("name",name).isEmpty() && !name.equals(answer.optString("name",name))) return null;
        int cue=RoleState.growthCue(text,ChatApi.string(answer,"content"));
        return cue==0?null:new Evidence(index,reply,cue,player,answer);
    }

    static final class Change {
        final Evidence a,b;
        final int cue;
        Change(Evidence a,Evidence b) { this.a=a; this.b=b; cue=a.cue; }
        JSONObject encode() {
            try {
                return new JSONObject().put("a",a.user).put("b",b.user).put("end",b.reply+1)
                        .put("proof",a.digest+"."+b.digest).put("cue",cue);
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        String preview() { return axis(cue)+" · "+effect(cue)+"\n\n"+a.excerpt+"\n\n"+b.excerpt; }
    }

    private static boolean pair(Evidence a,Evidence b) {
        return a!=null && b!=null && a.reply<b.user && a.cue==b.cue && !a.text.equals(b.text) && a.channel.equals(b.channel);
    }

    Change check(JSONObject step) {
        Evidence a=evidence(step.optInt("a",-1)), b=evidence(step.optInt("b",-1));
        if (!pair(a,b) || step.optInt("cue")!=a.cue || !step.optString("proof").equals(a.digest+"."+b.digest)) return null;
        return new Change(a,b);
    }

    int[] levels() {
        int[] values=new int[AXES.length];
        if (limit==0) return values;
        Set<Integer> used=new HashSet<>();
        for (int i=0;i<steps.length();i++) {
            Change change=check(steps.optJSONObject(i));
            if (change==null || used.contains(change.a.user) || used.contains(change.b.user)) continue;
            used.add(change.a.user);
            used.add(change.b.user);
            int axis=Math.abs(change.cue)-1;
            values[axis]=Math.max(-2,Math.min(2,values[axis]+Integer.signum(change.cue)));
        }
        for (int i=0;i<values.length;i++) values[i]=Math.max(-limit,Math.min(limit,values[i]));
        return values;
    }

    List<Change> proposals() {
        List<Change> result=new ArrayList<>();
        if (limit==0 || steps.length()>=MAX) return result;
        int[] levels=levels();
        Map<String,Evidence> latest=new LinkedHashMap<>();
        Set<String> done=new HashSet<>();
        Set<Integer> used=new HashSet<>();
        Set<String> repeated=new HashSet<>();
        for (int i=0;i<steps.length();i++) {
            JSONObject step=steps.optJSONObject(i);
            used.add(step.optInt("a")); used.add(step.optInt("b"));
            Change c=check(step);
            if (c!=null) {
                repeated.add(c.a.channel+c.a.text);
                repeated.add(c.b.channel+c.b.text);
            }
        }
        for (int i=end-2;i>=Math.max(0,end-240);i--) {
            if (used.contains(i)) continue;
            Evidence a=evidence(i);
            if (a==null || repeated.contains(a.channel+a.text) || levels[Math.abs(a.cue)-1]*Integer.signum(a.cue)>=limit) continue;
            String k=a.channel+a.cue;
            if (done.contains(k)) continue;
            Evidence b=latest.get(k);
            if (b==null) latest.put(k,a);
            else if (pair(a,b)) { result.add(new Change(a,b)); done.add(k); }
        }
        return result;
    }

    String summary() {
        int[] current=levels();
        StringBuilder out=new StringBuilder();
        for (int i=0;i<current.length;i++) {
            int n=current[i];
            if (n==0) continue;
            out.append(Math.abs(n)==1?"偶尔":"逐渐习惯").append(" · ").append(effect(Integer.signum(n)*(i+1))).append("。");
        }
        return out.toString();
    }

    void save(JSONObject target) {
        try { target.put("growthLimit",limit).put("growth",steps); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    static void trim(JSONObject base,int end) throws JSONException {
        JSONArray entries=base.optJSONArray("growth");
        if (entries==null) return;
        for (int i=entries.length()-1;i>=0;i--) {
            JSONObject step=entries.optJSONObject(i);
            if (step==null || step.optInt("end",Integer.MAX_VALUE)>end) entries.remove(i);
        }
    }
}
