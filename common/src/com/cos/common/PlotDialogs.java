package com.cos.common;

import android.app.*;
import android.content.SharedPreferences;
import org.json.*;
import java.util.*;
import static com.cos.common.PlotJournal.*;

/** A short-lived UI session tied to a single archive, cast and log revision. */
public final class PlotDialogs {
    final PlotWidgets ui;
    final PagedChat rows;
    final List<String> present;
    final Map<String,String> names;
    final boolean group;
    final Runnable world;
    final GlassTheme theme;
    final String id;
    final SharedPreferences prefs;
    final StoryBook story;
    private final String roster;
    private final ChatNavigator navigator;
    private final ChatNavigator.Busy busy;
    private final int revision;
    private final String timeline;
    private PlotBoard board;
    private int ticket;
    PlotSnapshot snapshot;
    PlotJournal journal;
    StoryDay.Moment now;
    List<Integer> hints;

    public PlotDialogs(Activity owner,SharedPreferences prefs,String id,ChatControls.Dialogs dialogs,
                       List<JSONObject> rows,ChatNavigator navigator,GlassTheme theme,List<String> present,
                       ChatNavigator.Busy busy,Runnable world) {
        this.ui=new PlotWidgets(owner,theme,dialogs);
        this.prefs=prefs;
        this.id=id;
        this.rows=(PagedChat)rows;
        this.navigator=navigator;
        this.theme=theme;
        this.present=present;
        this.busy=busy;
        this.world=world;
        group=present!=null;
        revision=this.rows.revision();
        roster=prefs.getString("cast_"+id,"");
        timeline=prefs.getString("timeline_"+id,"");
        story=new StoryBook(prefs,id);
        names=group?story.names():Collections.emptyMap();
    }

    private boolean live() { return !ui.owner.isFinishing() && !ui.owner.isDestroyed(); }

    boolean current() {
        if (!live()) return false;
        if (busy.sending()) { ui.toast("请等生成结束再操作"); return false; }
        if (rows.revision()!=revision || rows.broken() || !roster.equals(prefs.getString("cast_"+id,""))
                || !timeline.equals(prefs.getString("timeline_"+id,""))
                || snapshot!=null && !PlotStore.raw(prefs,id).equals(snapshot.raw)) {
            ui.toast("聊天或存档已变化，请重新打开剧情簿");
            return false;
        }
        return true;
    }

    public void open(JSONObject message) {
        if (!current()) return;
        ui.closeKeyboard();
        int line=message==null?-1:rows.indexOf(message);
        if (message!=null && line<0) { ui.toast("原话已变化"); return; }
        load("",() -> {
            now=clock("").moment(rows.size());
            if (line>=0) fromMessage(line);
            else {
                board=new PlotBoard(this);
                board.open();
            }
        });
    }

    StoryDay.Clock clock(String uid) {
        return new StoryDay.Clock(rows,uid.isEmpty()?present:Collections.singletonList(uid),uid,story.timeline);
    }

    PlotView view(String uid) {
        StoryDay.Moment when=uid.isEmpty()?now:clock(uid).moment(rows.size());
        return new PlotView(snapshot,names,uid.isEmpty()?present:Collections.singletonList(uid),
                uid,rows.size(),when);
    }

    // Cold clocks and evidence pages may span several years. Prepare an independent
    // paged snapshot and publish only while the same screen and archive are active.
    void load(String uid,Runnable ready) {
        if (!current()) return;
        int request=++ticket;
        String raw=PlotStore.raw(prefs,id);
        StoryDay.Cursor liveClock=clock(uid).cursor();
        boolean cold=rows.plots==null || !rows.plots.raw.equals(raw);
        if (!rows.paged() || !cold && rows.size()-liveClock.end<=PagedChat.PAGE) {
            loaded(raw,ready);
            return;
        }
        AlertDialog progress=ui.dialogs.create().setMessage("正在核对剧情时间与原话…")
                .setNegativeButton("取消",(d,w) -> ticket++).setOnCancelListener(d -> ticket++).show();
        StoryDay.Cursor delta=liveClock.checkpoint();
        rows.prepare(copy -> {
            PlotSnapshot.read(raw,group,copy);
            StoryDay.Clock worker=new StoryDay.Clock(copy,uid.isEmpty()?present:Collections.singletonList(uid),
                    uid,story.timeline);
            worker.resume(delta);
            worker.moment(copy.size());
            if (copy.broken()) throw new IllegalStateException("聊天读取失败");
        },() -> {
            if (!live()) return;
            progress.dismiss();
            if (request!=ticket || !current()) return;
            liveClock.publish(delta);
            loaded(raw,ready);
        },() -> {
            if (live()) {
                progress.dismiss();
                if (request==ticket) ui.toast("聊天已变化或无法读取，请重新打开剧情簿");
            }
        });
    }

    private void loaded(String raw,Runnable ready) {
        if (!raw.equals(PlotStore.raw(prefs,id))) { ui.toast("剧情簿已变化，请重新打开"); return; }
        snapshot=PlotSnapshot.read(raw,group,rows);
        journal=snapshot.journal;
        if (!snapshot.error.isEmpty()) { ui.toast(snapshot.error); return; }
        if (hints==null) hints=PlotHints.candidates(rows,journal,PlotReview.ignored(this));
        if (current()) ready.run();
    }

    Entry fact(String track) {
        List<Entry> changes=journal.changes(track);
        for (int i=changes.size()-1;i>=0;i--) if (changes.get(i).record()) return changes.get(i);
        throw new IllegalStateException("未找到剧情起点");
    }

    String label(String uid) { return PlotView.name(names,uid); }

    String audience(Collection<String> ids) {
        List<String> labels=new ArrayList<>();
        for (String id:ids) labels.add(label(id));
        return android.text.TextUtils.join("、",labels);
    }

    String scope(String mode,Collection<String> ids) {
        if (SELF.equals(mode)) return "仅自己可见";
        if (SOLO.equals(mode)) return "单聊角色可知";
        return (ROOM.equals(mode)?"共同知情 · ":"仅私聊 · ")+audience(ids);
    }

    void jump(int index) {
        if (!current()) return;
        if (board!=null) board.dismiss();
        navigator.showSource(index);
    }

    void save(String next,String notice) throws JSONException {
        if (!current()) throw new JSONException("请重新打开剧情簿");
        PlotStore.save(prefs,id,snapshot,next);
        ui.toast(notice);
        snapshot=null;
        hints=null;
        if (board!=null) load("",board::refresh);
    }

    void adjust(String next,String notice) {
        try { save(next,notice); }
        catch (JSONException | IllegalArgumentException error) { ui.toast(error.getMessage()); }
    }

    void refreshHints() {
        hints=PlotHints.candidates(rows,journal,PlotReview.ignored(this));
        if (board!=null) board.refresh();
    }

    void candidates() {
        if (!current()) return;
        if (hints.isEmpty()) {
            ui.dialogs.create().setTitle("从聊天整理").setMessage("最近 120 条消息中暂时没有新的候选。长按任何聊天气泡，选择「记入剧情簿」也能记录。")
                    .setPositiveButton("知道了",null).show();
            return;
        }
        List<Integer> choices=new ArrayList<>(hints);
        String[] labels=new String[choices.size()+1];
        for (int i=0;i<choices.size();i++) {
            JSONObject line=rows.get(choices.get(i));
            labels[i]=PlotHints.kind(ChatApi.string(line,"content"))+" · "
                    +(line.has("privateTo")?"私聊 · ":"")+DiaryMemory.excerpt(PlotHints.quote(line),44);
        }
        labels[choices.size()]="批量忽略…";
        ui.pick("本机候选 · 确认后才记入",labels,i -> {
            if (i<choices.size()) { fromMessage(choices.get(i)); return; }
            List<Integer> selected=new ArrayList<>();
            ui.dialogs.create().setTitle("忽略选中的候选")
                    .setMultiChoiceItems(Arrays.copyOf(labels,choices.size()),null,(d,k,checked) -> {
                        if (checked) selected.add(choices.get(k));
                        else selected.remove(choices.get(k));
                    }).setPositiveButton("忽略",(d,w) -> PlotReview.ignore(this,selected))
                    .setNegativeButton("取消",null).show();
        });
    }

    boolean exclude(int index, boolean skip) {
        boolean saved=navigator.excludeReplay(index,skip);
        if (saved) ui.toast(skip?"已从旧话召回排除，原消息和其他记忆仍保留":"已恢复旧话召回资格");
        return saved;
    }

    void fromMessage(int line) {
        if (!current()) return;
        JSONObject message=rows.get(line);
        String content=ChatApi.string(message,"content");
        if (content.trim().isEmpty() || MemoryRules.sensitive(content)) {
            ui.toast("原话为空或可能含敏感信息，请改用手动新建");
            return;
        }
        String suggestion=PlotHints.kind(content);
        List<String> actions=new ArrayList<>();
        List<Entry> related=new ArrayList<>();
        if (!suggestion.isEmpty()) {
            for (String track:journal.tracks()) {
                Entry e=fact(track);
                if (!journal.paused(track) && !snapshot.detached(e) && PlotReview.related(e,suggestion,content))
                    related.add(e);
            }
            for (Entry e:related)
                actions.add((related.size()>1?"同名待选":"建议更新")+" · "+PlotReview.summary(this,e));
            actions.add("新建"+suggestion);
        }
        actions.add("选择记录类型");
        if (journal.size()>0) {
            actions.add("更新已有进展");
            if (group) actions.add("作为转述或澄清的原话");
        }
        if (hints.contains(line)) actions.add("忽略这条候选");
        ui.pick("第 "+(line+1)+" 条 · "+DiaryMemory.excerpt(content,24),actions.toArray(new String[0]),i -> {
            String choice=actions.get(i);
            if (i<related.size()) edit(related.get(i).track,suggestion,RECORD,line);
            else if (choice.startsWith("忽略")) PlotReview.ignore(this,Collections.singletonList(line));
            else if (choice.startsWith("新建")) edit("",suggestion,RECORD,line);
            else if (choice.startsWith("选择")) create(line);
            else selectTrack(line,choice.startsWith("作为"));
        });
    }

    private void selectTrack(int line,boolean report) {
        List<String> tracks=new ArrayList<>(), titles=new ArrayList<>();
        for (String track:journal.tracks()) {
            Entry e=fact(track);
            if (SCENE.equals(e.kind) || journal.paused(track) || snapshot.detached(e)) continue;
            tracks.add(track);
            titles.add(PlotReview.summary(this,e));
        }
        if (tracks.isEmpty()) { ui.toast("没有可更新的记录"); return; }
        Collections.reverse(tracks);
        Collections.reverse(titles);
        ui.pick("选择已有记录",titles.toArray(new String[0]),i -> {
            String track=tracks.get(i);
            if (report) report(track,line); else edit(track,fact(track).kind,RECORD,line);
        });
    }

    void create(int line) {
        ui.pick("想记下什么？",new String[]{"线索 · 秘密、经历与发现","剧情线 · 从目标追踪到结局",
                "约定 · 到期提醒与结果","物品 · 持有人与去向","场景变化 · 按剧情时间生效","计划 · 目标、愿望与日程"},
                i -> edit("",KINDS[i],RECORD,line));
    }

    void report(String track,int line) {
        ui.pick("这次传递什么？",new String[]{"转述 · 只传递写下的说法","存疑 · 可能听错或理解有误",
                "澄清 · 纠正收到的消息"},i -> edit(track,fact(track).kind,new String[]{RELAY,DOUBT,CLARIFY}[i],line));
    }

    void edit(String track,String kind,String mode,int line) {
        if (!current()) return;
        JSONObject source=line<0?null:rows.get(line);
        String uid=source==null?"":ChatApi.string(source,"privateTo");
        if (!uid.isEmpty() && !names.containsKey(uid)) { ui.toast("原私聊成员已移除，请用仅自己可见的手记记录"); return; }
        load(uid,() -> new PlotEditor(this,track,kind,mode,line).show());
    }
}
