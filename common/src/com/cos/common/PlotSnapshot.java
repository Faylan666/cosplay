package com.cos.common;

import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

/**
 * The original line and its audience have to match every time a save is opened,
 * edited or truncated. A detached source also invalidates dependent retellings.
 * Cached by PagedChat across appends only. The last reduction is scoped to
 * the exact audience, channel, names, position and clock.
 */
final class PlotSnapshot {
    final String raw;
    final PlotJournal journal;
    final String error;
    volatile PlotView.Reduction reduction;
    final int lastPosition;
    private final Set<String> detached=new HashSet<>();

    PlotSnapshot(String raw, boolean group, List<JSONObject> rows) {
        this.raw=raw;
        PlotJournal parsed;
        String problem="";
        try { parsed=new PlotJournal(raw,group); }
        catch (JSONException | IllegalArgumentException e) {
            problem="剧情簿格式异常，已暂停使用。请保留原存档并检查备份。";
            try { parsed=new PlotJournal("",group); }
            catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        journal=parsed;
        error=problem;
        // Sort all references by page, so opening 1,000 links never reads the
        // same page 1,000 times. A chat can contain hundreds of thousands of rows.
        TreeMap<Integer,List<Entry>> evidence=new TreeMap<>();
        int last=0;
        for (Entry e:journal.all()) {
            last=Math.max(last,e.at);
            if (e.at>rows.size() || e.line>=e.at) detached.add(e.id);
            else if (e.line>=0) {
                if (!evidence.containsKey(e.line)) evidence.put(e.line,new ArrayList<>());
                evidence.get(e.line).add(e);
            }
        }
        lastPosition=last;
        for (Map.Entry<Integer,List<Entry>> slot:evidence.entrySet()) {
            JSONObject row=rows.get(slot.getKey());
            for (Entry e:slot.getValue()) if (!e.matches(row)) detached.add(e.id);
        }
        for (Entry e:journal.all())
            if (detached.contains(e.track) || detached.contains(e.via)) detached.add(e.id);
    }

    boolean detached(Entry e) { return detached.contains(e.id); }

    static PlotSnapshot read(String raw,boolean group,List<JSONObject> rows) {
        PagedChat log=rows instanceof PagedChat ? (PagedChat)rows : null;
        if (log!=null && log.plots!=null && log.plots.journal.group==group && log.plots.raw.equals(raw))
            return log.plots;
        PlotSnapshot result=new PlotSnapshot(raw,group,rows);
        if (log!=null && !log.broken()) log.plots=result;
        return result;
    }
}
