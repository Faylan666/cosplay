package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.Toast;
import java.util.*;
import org.json.*;
import static com.cos.common.EventMemory.*;

/** Local, source-linked event browser. Only the per-archive switch controls model access. */
public final class EventDialogs {
    private final Activity owner;
    private final ChatStore store;
    private final SharedPreferences prefs;
    private final String id;
    private final ChatControls.Dialogs dialogs;
    private final PagedChat rows;
    private final ChatNavigator navigator;
    private final ChatNavigator.Save save;
    private final ChatNavigator.Busy busy;
    private List<String> viewers;
    private Map<String,String> memberNames;
    private String direct = "", title = "单聊";
    private EventMemory index;
    private int version;

    public EventDialogs(Activity owner, SharedPreferences prefs, ChatStore store, String id, ChatControls.Dialogs dialogs,
                        List<JSONObject> rows, ChatNavigator navigator, ChatNavigator.Save save, ChatNavigator.Busy busy) {
        this.owner = owner;
        this.store = store;
        this.prefs = prefs;
        this.id = id;
        this.dialogs = dialogs;
        this.rows = (PagedChat)rows;
        this.navigator = navigator;
        this.save = save;
        this.busy = busy;
    }

    public interface ReadDiary { void open(int index); }
    private ReadDiary readDiary;
    private StoryCalendar calendar;
    private String diaries, plots;
    private boolean plotsEnabled;

    public void calendar(List<String> present,Map<String,String> names,ReadDiary reader) {
        readDiary=reader;
        diaries=prefs.getString("diary_"+id,"[]");
        plots=PlotStore.raw(prefs,id);
        plotsEnabled=PlotStore.enabled(prefs,id);
        open(present,names);
    }

    private void build(PagedChat source,JSONArray timeline,EventMemory prior) {
        index=scan(source,source.size(),viewers,direct,timeline,prior);
        if (readDiary!=null) {
            calendar=new StoryCalendar(index,diaries,source,viewers,direct,timeline);
            if (plotsEnabled && !plots.isEmpty()) {
                StoryDay.Moment now=new StoryDay.Clock(source,viewers,direct,timeline).moment(source.size());
                calendar.plots(PlotStore.view(prefs,id,source,viewers,direct,source.size(),now));
            }
        }
        if (source.broken()) throw new IllegalStateException("记录不可用");
    }

    private void dates() {
        if (calendar.days.isEmpty()) {
            dialogs.create().setTitle("剧情日历 · "+title)
                    .setMessage("此范围暂无标注剧情日期的日记、剧情簿进展或重要事件。请在消息开头写【2028年3月18日 21:30】，或在世界状态里设定时间。")
                    .setPositiveButton("知道了",null).show();
            return;
        }
        List<String> days=new ArrayList<>(calendar.days.keySet());
        String[] labels=new String[days.size()];
        for (int i=0;i<labels.length;i++) {
            List<StoryCalendar.Item> items=calendar.days.get(days.get(i));
            int n=0;
            for (StoryCalendar.Item item:items) if (item.diary>=0) n++;
            labels[i]=days.get(i)+"  ·  "+n+" 篇日记  ·  "+(items.size()-n)+" 件事";
        }
        dialogs.create().setTitle("剧情日历 · "+title).setItems(labels,(d,w) -> {
            if (!current()) return;
            String day=days.get(w);
            List<StoryCalendar.Item> items=calendar.days.get(day);
            String[] lines=new String[items.size()];
            for (int i=0;i<lines.length;i++) lines[i]=items.get(i).label;
            dialogs.create().setTitle(day).setItems(lines,(x,y) -> {
                if (!current()) return;
                StoryCalendar.Item item=items.get(y);
                if (item.event!=null) detail(item.event);
                else if (!item.progress.isEmpty()) {
                    dialogs.create().setTitle(day+" · 剧情簿").setMessage(item.progress)
                            .setPositiveButton("返回日历",(a,b) -> list()).show();
                } else if (diaries.equals(prefs.getString("diary_"+id,"[]"))) readDiary.open(item.diary);
                else toast("日记已变化，请重新打开");
            }).setNegativeButton("返回",(x,y) -> list()).show();
        }).setNegativeButton("关闭",null).show();
    }

    public void open(List<String> present, Map<String,String> names) {
        if (busy.sending()) { toast("请等生成结束后再查看"); return; }
        if (present == null) { load(); return; }
        memberNames = new LinkedHashMap<>(names);
        List<String> ids = new ArrayList<>(names.keySet());
        List<String> labels = new ArrayList<>();
        labels.add("群聊 · 当前在场成员共同可见");
        for (String uid : ids) labels.add("私聊 · " + names.get(uid));
        dialogs.create().setTitle("选择记忆范围").setItems(labels.toArray(new String[0]), (d,w) -> {
            title = labels.get(w);
            direct = w == 0 ? "" : ids.get(w - 1);
            viewers = w == 0 ? present : Collections.singletonList(direct);
            load();
        }).show();
    }

    private void toast(String s) { Toast.makeText(owner, s, Toast.LENGTH_SHORT).show(); }
    private boolean live() { return !owner.isFinishing() && !owner.isDestroyed(); }
    private boolean current() {
        if (!live()) return false;
        if (readDiary!=null && (!plots.equals(PlotStore.raw(prefs,id))
                || plotsEnabled!=PlotStore.enabled(prefs,id))) {
            toast("剧情簿已变化，请重新打开日历"); return false;
        }
        if (busy.sending() || version != rows.revision()) {
            toast("聊天已变化，请重新打开记忆"); return false;
        }
        return true;
    }

    private void load() {
        version = rows.revision();
        JSONArray timeline = store.story(id).dateTimeline();
        if (!rows.paged()) {
            build(rows,timeline,null);
            list();
            return;
        }
        AlertDialog loading = dialogs.create().setMessage("正在本机整理剧情…").setNegativeButton("关闭",null).show();
        EventMemory prior = rows.events;
        rows.prepare(copy -> build(copy,timeline,prior), () -> {
            if (!live() || !loading.isShowing()) return;
            loading.dismiss();
            if (current()) {
                rows.events = index;
                list();
            }
        }, () -> {
            if (live() && loading.isShowing()) {
                loading.dismiss();
                toast("记录变化或读取失败，请重试");
            }
        });
    }

    private String status(Event e) {
        return e.omitted ? "已停用" : !index.active(e) ? "已过时" : e.corrected ? "已校正" : e.type;
    }

    private void list() {
        if (calendar!=null) { dates(); return; }
        boolean on = prefs.getBoolean(key(id),false);
        List<String> labels = new ArrayList<>();
        labels.add("本存档自动召回 · " + (on ? "已开启" : "已关闭"));
        labels.add("查看章节摘要");
        labels.add("预览召回内容与来源");
        List<Event> all = index.entries;
        for (int i = all.size()-1; i >= 0; i--) {
            Event e = all.get(i);
            labels.add(status(e) + " · 第 " + (e.at+1) + " 条  " + e.day + "\n" + DiaryMemory.excerpt(e.text, 52));
        }
        dialogs.create().setTitle("记忆 2.0 · " + title).setItems(labels.toArray(new String[0]), (d,w) -> {
            if (!current()) return;
            if (w == 0) {
                dialogs.create().setTitle(on ? "关闭本存档自动召回？" : "开启本存档自动召回？")
                        .setMessage("从玩家原话中识别初遇、约定、关系变化等事件。开启后，聊天会附带最多 6 条可见事件给模型服务商。群聊和私聊共用开关，按知情范围分别提取。关闭不会清除校正，也不影响手动记忆和动态回顾。")
                        .setPositiveButton(on ? "关闭" : "开启", (x,y) -> {
                            if (!current()) return;
                            prefs.edit().putBoolean(key(id), !on).apply();
                            if (on) rows.events = null;
                            list();
                        }).setNegativeButton("返回",(x,y) -> list()).show();
            } else if (w == 1) chapters();
            else if (w == 2) preview();
            else detail(all.get(all.size() - 1 - (w-3)));
        }).setPositiveButton("关闭",null).setNeutralButton("说明",(d,w) -> dialogs.create()
                .setTitle("事件从哪里来？")
                .setMessage("自动整理当前存档的玩家陈述，不额外请求模型。仅提取明确线索，可能有遗漏或误判。最多保留 768 条，优先保留开篇和重要经历。点事件可查看原文、校正或停用。历史聊天仍保留原话。")
                .setPositiveButton("返回",(x,y) -> list()).show()).show();
    }

    private void preview() {
        int last = ReplyChoices.player(rows);
        String query = last < 0 ? "" : StoryBook.player(rows.get(last));
        if (last >= 0 && viewers != null && !SceneAccess.visible(rows.get(last), viewers, direct)) query = "";
        List<Event> selected = index.select(query);
        if (selected.isEmpty()) { toast("暂无可召回事件"); list(); return; }
        String[] lines = new String[selected.size()];
        for (int i = 0; i < lines.length; i++) {
            Event e = selected.get(i);
            lines[i] = e.label() + " · 第 " + (e.at+1) + " 条\n" + e.text;
        }
        dialogs.create().setTitle(prefs.getBoolean(key(id), false) ? "当前召回预览" : "模拟召回 · 尚未开启")
                .setItems(lines, (d,w) -> detail(selected.get(w))).setNegativeButton("返回",(d,w) -> list()).show();
    }

    private void chapters() {
        List<List<Event>> chapters = index.chapters();
        if (chapters.isEmpty()) { toast("暂无可整理的事件"); list(); return; }
        String[] labels = new String[chapters.size()];
        for (int i=0; i<labels.length; i++) {
            List<Event> group = chapters.get(i);
            labels[i] = "第 " + (i+1) + " 章 · " + group.size() + " 件事  " + group.get(0).day
                    + "\n" + EventMemory.summary(group);
        }
        dialogs.create().setTitle("章节摘要 · 按剧情日或消息间隔分章").setItems(labels, (d,w) -> {
            List<Event> group = chapters.get(w);
            String[] events = new String[group.size()];
            for (int i=0; i<events.length; i++) events[i] = group.get(i).label() + "\n" + group.get(i).text;
            dialogs.create().setTitle("第 " + (w+1) + " 章").setItems(events, (x,y) -> detail(group.get(y)))
                    .setNegativeButton("返回",(x,y) -> chapters()).show();
        }).setNegativeButton("返回",(d,w) -> list()).show();
    }

    private String audience(JSONObject source) {
        if (memberNames == null) return "";
        if (!source.has("audience") && !source.has("privateTo"))
            return "旧版群聊原话，未记录在场名单";
        List<String> names = new ArrayList<>();
        for (Map.Entry<String,String> person : memberNames.entrySet()) {
            String uid = person.getKey();
            if (SceneAccess.visible(source,Collections.singleton(uid),uid)) names.add(person.getValue());
        }
        return (source.has("privateTo") ? "私聊对象" : "原话可见成员")
                + " · " + (names.isEmpty() ? "无现有成员" : android.text.TextUtils.join("、",names));
    }

    private void keep(Event e) {
        if (!current() || !index.active(e)) { toast("只能另存正在使用的事件"); return; }
        JSONObject source = rows.get(e.at);
        Collection<String> members = memberNames==null ? null : memberNames.keySet();
        if (rows.broken() || !e.raw.equals(DiaryMemory.excerpt(StoryBook.player(source),220))) {
            toast("无法核对原文"); return;
        }
        if (direct.isEmpty() && !MemoryRules.shared(source,members)) {
            toast("这条消息并非全员可见，请从对应角色的私聊视角另存"); return;
        }
        StoryBook book = store.story(id);
        new StoryDialogs(book,dialogs,rows,members).withNavigator(navigator).fromEvent(e,direct);
    }

    private void detail(Event e) {
        if (!current()) return;
        Integer next = index.superseded.get(e.at);
        String text = e.label() + " · 第 " + (e.at+1) + " 条\n" + e.raw;
        if (memberNames!=null) text += "\n\n"+audience(rows.get(e.at));
        if (next != null) text += "\n\n已被第 " + (next+1) + " 条更新";
        if (e.corrected) text += "\n\n校正记录：" + e.text;
        dialogs.create().setTitle(status(e)).setMessage(text)
                .setPositiveButton("跳转原文",(d,w) -> { if (current()) navigator.showSource(e.at); })
                .setNeutralButton("管理",(d,w) -> manage(e)).setNegativeButton("返回",(d,w) -> list()).show();
    }

    private void manage(Event e) {
        dialogs.create().setTitle("仅修改记忆 2.0，不改聊天原文")
                .setItems(new String[]{"校正内容", e.omitted ? "恢复召回" : "停用此条", "还原原话", "另存为独立长期记忆"}, (d,w) -> {
                    if (!current()) return;
                    if (w == 3) { keep(e); return; }
                    if (w > 0) { update(e, w == 2 ? null : e.corrected ? e.text : null, w == 1 && !e.omitted); return; }
                    EditText input = new EditText(owner);
                    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(220)});
                    input.setText(e.text);
                    dialogs.create().setTitle("校正 · 沿用原消息可见范围").setView(input)
                            .setMessage("校正会随存档备份。编辑原消息后，校正和停用标记将重置。")
                            .setPositiveButton("保存",(x,y) -> {
                                String value = input.getText().toString().trim();
                                if (value.isEmpty() || MemoryRules.sensitive(value)) { toast("请填写不含敏感信息的内容"); return; }
                                update(e, value, false);
                            }).setNegativeButton("取消",null).show();
                }).setNegativeButton("返回",(d,w) -> detail(e)).show();
    }

    private void update(Event e, String note, boolean omit) {
        if (!current()) return;
        JSONObject row = rows.get(e.at);
        if (rows.broken() || !e.raw.equals(DiaryMemory.excerpt(StoryBook.player(row),220))) {
            toast("无法核对原文，请重新打开"); return;
        }
        Object previous = row.opt(NOTE), hidden = row.opt(OMIT);
        try {
            row.put(NOTE, note).put(OMIT, omit ? Boolean.TRUE : null);
            save.changed(row);
        } catch (JSONException | RuntimeException error) {
            StoryBook.put(row, NOTE, previous);
            StoryBook.put(row, OMIT, hidden);
            toast("保存失败，已保留原记录"); return;
        }
        load();
    }
}
