package com.cos.common;

import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

/** Owner-only comparisons. Nothing here is appended to a prompt or an archive. */
final class PlotReview {
    private PlotReview() {}

    static String key(String id) { return "plotIgnore_"+id; }

    static Set<String> ignored(PlotDialogs host) {
        return host.prefs.getStringSet(key(host.id),Collections.emptySet());
    }

    static void ignore(PlotDialogs host,List<Integer> lines) {
        if (!host.current()) return;
        Set<String> next=new HashSet<>();
        Set<String> old=ignored(host);
        for (int i=Math.max(0,host.rows.size()-120);i<host.rows.size();i++) {
            String token=PlotHints.token(i,host.rows.get(i));
            if (old.contains(token) || lines.contains(i)) next.add(token);
        }
        host.prefs.edit().putStringSet(key(host.id),next).apply();
        host.refreshHints();
    }

    static boolean related(Entry e,String kind,String text) {
        return e.kind.equals(kind) && !e.subject.isEmpty() && text.contains(e.subject);
    }

    // Compare independent tracks within the same audience. Never merge people’s versions.
    static boolean conflict(Entry a,Entry b) {
        if (a.track.equals(b.track) || !a.record() || !b.record()
                || !a.kind.equals(b.kind) || a.subject.isEmpty() || !a.subject.equals(b.subject)
                || !a.scope.equals(b.scope) || !a.to.equals(b.to)
                || a.day.isEmpty() || a.time.isEmpty() || !a.timestamp().equals(b.timestamp())) return false;
        if (ITEM.equals(a.kind)) return !a.holder.equals(b.holder) || !a.place.equals(b.place)
                || !a.state.equals(b.state);
        return PROMISE.equals(a.kind) && (!a.due.label().equals(b.due.label()) || !a.state.equals(b.state));
    }

    static List<Entry> conflicts(PlotDialogs host) {
        Map<String,List<Entry>> seen=new LinkedHashMap<>();
        Set<Entry> result=new LinkedHashSet<>();
        for (String track:host.journal.tracks()) {
            Entry e=host.fact(track);
            if (host.journal.paused(track) || host.snapshot.detached(e)
                    || e.subject.isEmpty() || !(ITEM.equals(e.kind)||PROMISE.equals(e.kind))) continue;
            String key=e.kind+e.subject;
            if (!seen.containsKey(key)) seen.put(key,new ArrayList<>());
            List<Entry> group=seen.get(key);
            for (Entry other:group) if (conflict(other,e)) {
                result.add(other);
                result.add(e);
            }
            group.add(e);
        }
        return new ArrayList<>(result);
    }

    static String summary(PlotDialogs host,Entry e) {
        String where=e.line<0?"手动记录":"第 "+(e.line+1)+" 条";
        return e.timestamp()+" · "+where+" · "+host.scope(e.scope,e.to)+"\n"
                +PlotView.line(e,host.names,PlotTime.now(host.now));
    }

    static void compare(PlotDialogs host,String track) {
        if (!host.current()) return;
        Entry e=host.fact(track);
        StringBuilder out=new StringBuilder("仅供玩家核对 · 同名可能是不同事物。暂停仅影响该条剧情线及依赖它的场景，日记、记忆和聊天原文仍保留。\n");
        for (String other:host.journal.tracks()) {
            Entry current=host.fact(other);
            if (!current.kind.equals(e.kind) || !current.subject.equals(e.subject)) continue;
            out.append("\n").append(track.equals(other)?"【当前】":"【同名】");
            if (host.journal.paused(other)) out.append("已暂停 · ");
            if (host.snapshot.detached(current)) out.append("来源已变 · ");
            out.append(summary(host,current)).append("\n");
            if (out.length()>6000) { out.append("其余同名记录请用剧情簿查找。\n"); break; }
        }
        relatedText(out,new StoryBook(host.prefs,host.id).memories,e.subject,"长期记忆");
        try { relatedText(out,new JSONArray(host.prefs.getString("diary_"+host.id,"[]")),e.subject,"日记"); }
        catch (JSONException invalid) { out.append("\n日记暂无法核对"); }
        boolean paused=host.journal.paused(track);
        host.ui.dialogs.create().setTitle("核对 · "+e.subject).setMessage(out)
                .setPositiveButton(paused?"恢复当前记录":"暂停当前记录",(d,w) ->
                    host.adjust(host.journal.toggle(track),paused?"已恢复":"已暂停，可在记录详情恢复"))
                .setNegativeButton("保持原样",null)
                .setNeutralButton("修正进展",(d,w) -> {
                    if (!host.current()) return;
                    if (paused) { host.ui.toast("请先恢复记录"); return; }
                    host.edit(track,e.kind,RECORD,-1);
                }).show();
    }

    private static void relatedText(StringBuilder out,JSONArray rows,String subject,String label) {
        int found=0;
        for (int i=rows.length()-1;i>=0 && found<4;i--) {
            JSONObject row=rows.optJSONObject(i);
            if (row==null) continue;
            String text=row.optString("text",row.optString("content",""));
            int hit=text.indexOf(subject);
            if (hit<0) continue;
            if (found++==0) out.append("\n").append(label).append("相关原文（含私人内容，仅对照）\n");
            out.append("第 ").append(i+1).append(" 条 · ")
                    .append(DiaryMemory.excerpt(text.substring(Math.max(0,hit-35)),110)).append("\n");
        }
    }
}
