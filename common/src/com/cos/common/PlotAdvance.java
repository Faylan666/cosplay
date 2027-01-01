package com.cos.common;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

/** Preview a player-directed cut. Advancing the story never simulates replies,
 * completes a promise, writes a diary or consults the phone clock. */
final class PlotAdvance {
    private final PlotDialogs host;
    private final PlotWidgets ui;
    private final PlotTime before;
    private final Runnable done;

    PlotAdvance(PlotDialogs host,Runnable done) {
        this.host=host;
        this.done=done;
        ui=host.ui;
        before=PlotTime.now(host.now);
    }

    void open() {
        if (before==PlotTime.NONE) { manual(); return; }
        List<String> labels=new ArrayList<>();
        List<PlotTime> choices=new ArrayList<>();
        offer(labels,choices,"半小时后",before.later(30));
        offer(labels,choices,"两小时后",before.later(120));
        offer(labels,choices,"明天",before.plus(1));
        offer(labels,choices,"一周后",before.plus(7));
        PlotTime next=nextChange();
        if (next!=PlotTime.NONE && !contains(choices,next))
            offer(labels,choices,"下一项日程",next);
        labels.add("指定日期与时刻");
        ui.pick("推进剧情时间",labels.toArray(new String[0]),i -> {
            if (i==choices.size()) manual(); else preview(choices.get(i),null);
        });
    }

    private static boolean contains(List<PlotTime> choices,PlotTime next) {
        for (PlotTime option:choices) if (option.compareTo(next)==0) return true;
        return false;
    }

    private void offer(List<String> labels,List<PlotTime> choices,String label,PlotTime next) {
        if (next==PlotTime.NONE) return;
        labels.add(label+" · "+next.label());
        choices.add(next);
    }

    private PlotTime nextChange() {
        if (!PlotStore.enabled(host.prefs,host.id)) return PlotTime.NONE;
        PlotTime next=PlotTime.NONE;
        PlotView common=host.view("");
        for (Entry e:host.journal.all()) {
            if (host.journal.paused(e.track) || host.snapshot.detached(e)
                    || !e.visible(host.present,"") || !e.due.comparable(before)) continue;
            if (SCENE.equals(e.kind)?!common.met(e):!e.pending() || common.fact(e.track)!=e) continue;
            PlotTime when=e.due.compareTo(before)>0?e.due:common.effective(e)?e.until:PlotTime.NONE;
            if (when!=PlotTime.NONE && (next==PlotTime.NONE || when.compareTo(next)<0)) next=when;
        }
        return next;
    }

    private void manual() {
        LinearLayout box=ui.form();
        ui.note(box,before==PlotTime.NONE?"从哪一天开始？也可以使用「第1天」这样的相对日期。"
                :"现在是 "+before.label()+"。这里只能向前推进，需要倒退或更换日历请到世界状态中校正。");
        EditText day=ui.field(box,"目标日期","2028-03-18 或 第3天",before.day,32,false);
        EditText time=ui.field(box,"目标时刻","可选，例如 21:30",before.time,16,false);
        AlertDialog editor=ui.dialogs.create().setTitle("剧情时间").setView(ui.scroll(box))
                .setNegativeButton("取消",null).setPositiveButton("预览",null).show();
        editor.getButton(-1).setOnClickListener(v -> {
            try {
                PlotTime next=PlotTime.parse(day.getText().toString(),time.getText().toString());
                if (next==PlotTime.NONE || before!=PlotTime.NONE &&
                        (!next.comparable(before) || next.compareTo(before)<=0)) {
                    day.setError("请填写晚于当前的同类剧情日期或时刻"); return;
                }
                preview(next,editor);
            } catch (IllegalArgumentException e) { ui.toast(e.getMessage()); }
        });
    }

    private void preview(PlotTime next,AlertDialog editor) {
        if (!host.current()) return;
        StoryDay.Moment moment=new StoryDay.Moment(next.day,next.time,"",false);
        PlotView future=new PlotView(host.snapshot,host.names,host.present,"",host.rows.size(),moment);
        StringBuilder note=new StringBuilder();
        if (before.day.equals(next.day) && !before.time.isEmpty())
            note.append(before.label()).append(" → ").append(next.time);
        else {
            if (!before.day.isEmpty()) note.append("原时间  ").append(before.label()).append("\n");
            note.append("新时间  ").append(next.label());
        }
        note.append("\n");
        if (host.group) note.append("所有角色将共用这个新时间。下方只预览在场成员共同知道的内容。\n");
        if (PlotStore.enabled(host.prefs,host.id)) {
            JSONObject changes=new JSONObject(), old=new JSONObject(), base=host.story.current();
            host.view("").apply(old);
            future.apply(changes);
            for (String field:SCENE_FIELDS) if (old.has(field) && !changes.has(field)) {
                String restored=ChatApi.string(base,field);
                StoryBook.put(changes,field,restored.isEmpty()?"恢复为未设置":restored+"（恢复）");
            }
            if (changes.length()>0) note.append("\n生效的场景\n").append(StoryBook.describe(changes));
            note.append(PlanSchedule.preview(future,before,next));
        } else note.append("剧情簿已暂停，排程暂不生效。\n");
        note.append("\n只在时间线中保存新时刻，不补写中途经历，不判定履约。");
        AlertDialog.Builder preview=ui.dialogs.create().setTitle("确认推进剧情？").setMessage(note.toString())
                .setNegativeButton("取消",null);
        if (host.group && !host.names.isEmpty() && PlotStore.enabled(host.prefs,host.id))
            preview.setNeutralButton("个人日程",null);
        AlertDialog dialog=preview.setPositiveButton("保存时间",(d,w) -> {
            if (!host.current()) return;
            StoryBook live=new StoryBook(host.prefs,host.id);
            JSONObject node=live.current();
            StoryBook.put(node,"剧情日期",next.day);
            if (next.time.isEmpty()) node.remove("剧情时间"); else StoryBook.put(node,"剧情时间",next.time);
            StoryBook.put(node,"dateFrom",host.rows.size());
            live.timeline.put(node);
            live.save();
            if (editor!=null) editor.dismiss();
            done.run();
            ui.toast("剧情时间已设为 "+next.label());
        }).show();
        if (dialog.getButton(-3)!=null) dialog.getButton(-3).setOnClickListener(v -> {
            List<String> ids=new ArrayList<>(host.names.keySet());
            ui.pick("单独核对，不会公开",host.names.values().toArray(new String[0]),i -> {
                String id=ids.get(i);
                PlotView personal=new PlotView(host.snapshot,host.names,Collections.singleton(id),id,host.rows.size(),moment);
                String summary=PlanSchedule.preview(personal,before,next);
                ui.dialogs.create().setTitle(host.label(id)+" · "+next.label())
                        .setMessage(summary.isEmpty()?"没有到期的个人事项":summary)
                        .setPositiveButton("返回",null).show();
            });
        });
    }
}
