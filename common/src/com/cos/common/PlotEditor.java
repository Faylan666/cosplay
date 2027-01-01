package com.cos.common;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

/** A player-reviewed change. Widening the audience is always a new operation;
 * retelling starts with an empty form and never copies the secret into it. */
final class PlotEditor {
    private final PlotDialogs host;
    private final PlotWidgets ui;
    private final String track;
    private final Draft draft=new Draft();
    private final boolean record;
    private final JSONObject source;
    private final Entry previous;
    private final PlotTime clock;
    private final List<String> eligible=new ArrayList<>();
    private final Map<String,Entry> senders=new LinkedHashMap<>();
    private TextView audience, status, holder, speaker, trigger, resetNotice;
    private boolean inherited;
    private EditText title, text, place, date, hour;
    private TextView ends, owner, goal, rank;
    private EditText blocker;

    PlotEditor(PlotDialogs host,String track,String kind,String mode,int line) {
        this.host=host;
        ui=host.ui;
        this.track=track;
        previous=track.isEmpty()?null:host.fact(track);
        record=RECORD.equals(mode);
        source=line<0?null:host.rows.get(line);
        draft.kind=kind;
        draft.mode=mode;
        draft.source(host.rows,line);
        draft.state=states(kind)[0];
        String uid=source==null?"":ChatApi.string(source,"privateTo");
        StoryDay.Moment when=uid.isEmpty()?host.now:host.clock(uid).moment(host.rows.size());
        clock=PlotTime.now(when);
        draft.day=when.day;
        draft.time=when.time;
        if (host.group) {
            for (String member:host.names.keySet()) {
                boolean here=host.present.contains(member);
                if ((here || record && (source!=null || PLAN.equals(kind))) && (source==null
                        || SceneAccess.visible(source,Collections.singleton(member),member))) eligible.add(member);
                if (here && !record) for (Entry event:host.journal.changes(track)) {
                    if (!host.snapshot.detached(event) && event.to.contains(member) && !member.equals(event.by))
                        senders.put(member,event);
                }
            }
            draft.scope="";
            if (!uid.isEmpty() && eligible.contains(uid)) draft.addressed(PERSON,Collections.singleton(uid));
            else if (record && previous!=null && eligible.containsAll(previous.to)
                    && (!PLAN.equals(kind) || source!=null || previous.to.size()==1 && previous.to.contains(previous.actor)
                        || host.present.containsAll(previous.to))
                    && (!ROOM.equals(previous.scope) || previous.to.equals(new HashSet<>(host.present))))
                draft.addressed(previous.scope,previous.to);
            else if (source!=null && canShare()) draft.addressed(ROOM,host.present);
            else if (record && eligible.isEmpty()) draft.addressed(SELF,null);
        } else if (record && previous!=null && SELF.equals(previous.scope)) draft.addressed(SELF,null);
        if (record && PLAN.equals(kind)) {
            draft.actor=!host.group?"lead":previous!=null?previous.actor:eligible.size()==1?eligible.get(0):"";
            if (host.group && previous==null) {
                draft.addressed("",null);
                if (!draft.actor.isEmpty()) draft.addressed(PERSON,Collections.singleton(draft.actor));
            }
        }
        if (record && previous!=null && withinPreviousAudience()) {
            inherited=true;
            draft.state=previous.state;
            draft.subject=previous.subject;
            draft.due=previous.due;
            draft.holder=previous.holder;
            draft.place=previous.place;
            if (PLAN.equals(kind)) {
                draft.horizon=previous.horizon;
                draft.priority=previous.priority;
                draft.blocker=previous.blocker;
            }
        }
        if (source!=null) {
            draft.text=PlotHints.quote(source);
            if (record && ITEM.equals(kind)) {
                String location=PlotHints.storage(ChatApi.string(source,"content"));
                if (!location.isEmpty()) {
                    draft.state="存放";
                    draft.place=location;
                    draft.holder="";
                }
            }
            if (record && (PROMISE.equals(kind) || PLAN.equals(kind))) {
                PlotTime then=PlotTime.now(host.clock(uid).atLine(line));
                PlotTime suggested=PlotHints.due(ChatApi.string(source,"content"),then);
                if (suggested!=PlotTime.NONE) draft.due=suggested;
            }
        }
    }

    // A new recipient cannot see facts carried over from another version, even
    // through an unnoticed date, holder or title in the second part of the form.
    private boolean withinPreviousAudience() {
        if (SELF.equals(draft.scope)) return true;
        if (draft.scope.isEmpty() || SELF.equals(previous.scope)) return false;
        if (ROOM.equals(draft.scope) && !ROOM.equals(previous.scope)) return false;
        return previous.to.containsAll(draft.to);
    }

    private void changedAudience() {
        showScope();
        if (!inherited || withinPreviousAudience()) return;
        inherited=false;
        if (title!=null && previous.subject.contentEquals(title.getText())) title.setText("");
        if (place!=null && previous.place.contentEquals(place.getText())) place.setText("");
        if (date!=null && previous.due.day.contentEquals(date.getText()) && previous.due.time.contentEquals(hour.getText())) {
            date.setText("");
            hour.setText("");
        }
        if (blocker!=null) {
            blocker.setText("");
            draft.horizon=GOALS[0];
            draft.priority="中";
            showPlan();
        }
        if (draft.holder.equals(previous.holder)) draft.holder="";
        if (draft.state.equals(previous.state)) draft.state=states(draft.kind)[0];
        showState();
        resetNotice.setVisibility(android.view.View.VISIBLE);
    }

    private boolean canShare() {
        return host.group && !host.present.isEmpty() && eligible.containsAll(host.present)
                && (source==null || !source.has("privateTo"));
    }

    void show() {
        if (!record && source!=null && !"user".equals(DiarySource.speakerRole(source))) {
            draft.by=ChatApi.string(source,"speakerId");
            Entry via=senders.get(draft.by);
            if (via==null) { ui.toast("无法确认原发言人知情，请核对角色和来源"); return; }
            draft.via=via.id;
        }
        if (record && PLAN.equals(draft.kind) && host.group && previous==null && eligible.isEmpty()) {
            ui.toast("没有可选择的角色"); return;
        }
        if (!record && eligible.isEmpty()) { ui.toast("没有符合条件的在场接收人"); return; }
        LinearLayout box=ui.form();
        String heading=record?(previous==null?"新建":"更新")+draft.kind:draft.mode;
        if (inherited && previous!=null)
            ui.note(box,"上次记录 · "+PlotReview.summary(host,previous));
        if (source!=null && record && (ITEM.equals(draft.kind)||PROMISE.equals(draft.kind)))
            ui.note(box,"原话只作依据。请核对持有人、地点或履约结果，未来计划和问句不能证明已交接。");
        if (source!=null)
            ui.note(box,"关联第 "+(draft.line+1)+" 条"+(source.has("privateTo")?"私聊":"消息")+"。原话或可见范围变化后，这条记录会暂停使用。");
        if (!record) {
            ui.note(box,"只传递这次写下的内容和传话人。接收人不会因此获得原始记录，其他角色的认知保持原样。");
            speaker=ui.button(box,"",false,this::chooseSpeaker);
            showSpeaker();
        }
        if (record && PLAN.equals(draft.kind)) plan(box);
        if (host.group) ui.note(box,"群聊只用在场者共同知情的公开记录。仅私聊的内容不会在群聊中使用。");
        audience=ui.button(box,"",false,this::chooseAudience);
        showScope();
        if (record) {
            if (previous!=null) {
                resetNotice=ui.note(box,"知情范围已变化，没有沿用旧版本的预填信息，请重新确认状态、标题和细节。");
                resetNotice.setVisibility(inherited?android.view.View.GONE:android.view.View.VISIBLE);
            }
            status=ui.button(box,"",false,() -> ui.pick("选择状态",states(draft.kind),i -> {
                draft.state=states(draft.kind)[i];
                showState();
            }));
            if (ITEM.equals(draft.kind)) {
                holder=ui.button(box,"",false,this::chooseHolder);
                place=ui.field(box,"存放地点","例如 车站的储物柜",draft.place,60,false);
            }
            showState();
            if (!SCENE.equals(draft.kind))
                title=ui.field(box,ITEM.equals(draft.kind)?"物品名称":"标题（可选）",
                        ITEM.equals(draft.kind)?"例如 黄铜钥匙":"用于检索，也会随记录发送",draft.subject,60,false);
        }
        text=ui.field(box,record?"本次进展":"接收人听到的话",hint(),draft.text,320,true);
        if (record && PLAN.equals(draft.kind))
            blocker=ui.field(box,"阻碍（可选）","例如 还缺一份推荐信",draft.blocker,100,true);
        if (record && (PROMISE.equals(draft.kind) || SCENE.equals(draft.kind) || PLAN.equals(draft.kind))) dates(box);
        if (SCENE.equals(draft.kind)) {
            ends=ui.button(box,"持续到  ·  手动停用或被替代  ▾",false,this::setEnd);
            trigger=ui.button(box,"条件  ·  仅按时间  ▾",false,this::chooseTrigger);
            ui.note(box,"可再要求一条剧情达到指定状态。每个视角只按自己亲历的进展判断；听说、猜测和离场期间的变化不算。");
        }
        if (!PlotStore.enabled(host.prefs,host.id)) ui.note(box,"本存档暂不带入聊天和日记。");
        AlertDialog editor=ui.dialogs.create().setTitle(heading).setView(ui.scroll(box))
                .setNegativeButton("取消",null).setPositiveButton("核对",null).show();
        editor.getButton(-1).setOnClickListener(v -> preview(editor));
    }

    private void plan(LinearLayout box) {
        if (host.group && previous==null) {
            owner=ui.button(box,"",false,() -> {
                String[] labels=new String[eligible.size()];
                for (int i=0;i<labels.length;i++) labels[i]=host.label(eligible.get(i));
                ui.pick("谁的计划？",labels,i -> {
                    draft.actor=eligible.get(i);
                    draft.addressed(PERSON,Collections.singleton(draft.actor));
                    changedAudience();
                    showPlan();
                });
            });
        } else ui.note(box,"所属角色  ·  "+host.label(draft.actor));
        LinearLayout row=ui.row(box);
        goal=ui.button(row,"",false,() -> ui.pick("计划类别",GOALS,i -> {
            draft.horizon=GOALS[i];
            showPlan();
        }));
        rank=ui.button(row,"",false,() -> ui.pick("优先级",PRIORITIES,i -> {
            draft.priority=PRIORITIES[i];
            showPlan();
        }));
        ui.stretch(goal);
        ui.stretch(rank);
        showPlan();
    }

    private void showPlan() {
        if (owner!=null) owner.setText("所属角色  ·  "+(draft.actor.isEmpty()?"请选择":host.label(draft.actor))+"  ▾");
        goal.setText(draft.horizon+"  ▾");
        rank.setText("优先级  ·  "+draft.priority+"  ▾");
    }

    private String hint() {
        if (!record) return DOUBT.equals(draft.mode)?"例如 好像约在西塔，没听清时间":"只写准备告诉对方的话";
        switch (draft.kind) {
            case PLAN: return "例如 周三去面试，想提前练习自我介绍";
            case PROMISE: return "例如 约好在灯塔下交换信件";
            case SCENE: return "例如 海雾散去，远处亮起了灯光";
            case ITEM: return "例如 从旧行李箱里找到，装在蓝布袋内";
            case ARC: return "例如 正在找失踪的船员，下一站去码头";
            default: return "例如 木门的暗号是月桂";
        }
    }

    private void showState() {
        status.setText((SCENE.equals(draft.kind)?"生效字段":"状态")+"  ·  "+draft.state+"  ▾");
        if (holder!=null) {
            String name=draft.holder.isEmpty()?"玩家":host.label(draft.holder);
            holder.setText("持有人  ·  "+name+"  ▾");
            holder.setVisibility("持有".equals(draft.state)?0:8);
            boolean stored="存放".equals(draft.state);
            LinearLayout parent=(LinearLayout)place.getParent();
            place.setVisibility(stored?0:8);
            parent.getChildAt(parent.indexOfChild(place)-1).setVisibility(stored?0:8);
        }
    }

    private void chooseHolder() {
        List<String> ids=host.group?new ArrayList<>(host.names.keySet()):Collections.singletonList("lead");
        String[] labels=new String[ids.size()+1];
        labels[0]="玩家";
        for (int i=0;i<ids.size();i++) labels[i+1]=host.label(ids.get(i));
        ui.pick("现在由谁持有？",labels,i -> {
            draft.holder=i==0?"":ids.get(i-1);
            showState();
        });
    }

    private void dates(LinearLayout box) {
        boolean scene=SCENE.equals(draft.kind);
        ui.note(box,scene?"按剧情时钟生效，未到时不发送。相同字段采用最近生效的变化，优先于手动世界状态。暂停后恢复原状态。"
                :PLAN.equals(draft.kind)?"日程需填写日期，目标和愿望可留空。时间过去后结果仍未知，请手动更新。"
                :"可留空。时间过去只会提醒，结果需要手动记录。");
        date=ui.field(box,scene?"生效日期":PLAN.equals(draft.kind)?"计划日期":"约定日期","2028-03-18 或 第3天",draft.due.day,32,false);
        if (clock!=PlotTime.NONE) {
            LinearLayout shortcuts=ui.row(box);
            String[] labels={"今天","明天","一周后"};
            int[] offsets={0,1,7};
            for (int i=0;i<labels.length;i++) {
                int delta=offsets[i];
                ui.stretch(ui.button(shortcuts,labels[i],false,() -> date.setText(clock.plus(delta).day)));
            }
        }
        hour=ui.field(box,"具体时刻（可选）","21:30，留空表示全天",draft.due.time,16,false);
    }

    private void setEnd() {
        LinearLayout box=ui.form();
        ui.note(box,"到结束时间就恢复上一项仍在生效的场景，没有其他场景时恢复手动世界状态。结束时刻留空表示当天一开始就恢复。");
        EditText day=ui.field(box,"结束日期","2028-03-19 或 第4天",draft.until.day,32,false);
        EditText time=ui.field(box,"结束时刻（可选）","例如 06:30",draft.until.time,16,false);
        PlotTime start=PlotTime.NONE;
        try { start=PlotTime.parse(date.getText().toString(),hour.getText().toString()); }
        catch (IllegalArgumentException ignored) { /* Validate all dates at preview. */ }
        if (start!=PlotTime.NONE) {
            LinearLayout row=ui.row(box);
            String[] labels={"半小时","两小时","一天"};
            int[] durations={30,120,1440};
            for (int i=0;i<labels.length;i++) {
                PlotTime finish=i==2?start.plus(1):start.later(durations[i]);
                if (finish==PlotTime.NONE) continue;
                ui.stretch(ui.button(row,labels[i],false,() -> {
                    day.setText(finish.day);
                    time.setText(finish.time);
                }));
            }
        }
        AlertDialog picker=ui.dialogs.create().setTitle("设置场景结束时间").setView(ui.scroll(box))
                .setNeutralButton("不设结束",(d,w) -> until(PlotTime.NONE))
                .setNegativeButton("取消",null).setPositiveButton("确定",null).show();
        picker.getButton(-1).setOnClickListener(v -> {
            try {
                until(PlotTime.parse(day.getText().toString(),time.getText().toString()));
                picker.dismiss();
            } catch (IllegalArgumentException invalid) { ui.toast(invalid.getMessage()); }
        });
    }

    private void until(PlotTime value) {
        draft.until=value;
        ends.setText("持续到  ·  "+(value==PlotTime.NONE?"手动停用或被替代":value.label())+"  ▾");
    }

    private void chooseTrigger() {
        List<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        labels.add("仅按时间");
        for (String track:host.journal.tracks()) {
            Entry e=host.fact(track);
            if (SCENE.equals(e.kind) || SELF.equals(e.scope) || host.journal.paused(track) || host.snapshot.detached(e))
                continue;
            ids.add(track);
            labels.add(e.kind+" · "+DiaryMemory.excerpt(e.subject.isEmpty()?e.text:e.subject,32));
        }
        if (ids.isEmpty()) { ui.toast("可先创建角色知情的约定、物品、剧情线或线索"); return; }
        ui.pick("还需要哪件事？",labels.toArray(new String[0]),i -> {
            if (i==0) {
                draft.gate=draft.outcome="";
                trigger.setText("条件  ·  仅按时间  ▾");
                return;
            }
            String id=ids.get(i-1);
            String[] outcomes=states(host.fact(id).kind);
            ui.pick("需要达到的状态",outcomes,j -> {
                draft.gate=id;
                draft.outcome=outcomes[j];
                trigger.setText("条件  ·  "+labels.get(i)+" → "+draft.outcome+"  ▾");
            });
        });
    }

    private void chooseSpeaker() {
        if (source!=null) { ui.toast("传话人由关联的原话确定"); return; }
        List<String> people=new ArrayList<>(senders.keySet());
        String[] labels=new String[people.size()+1];
        labels[0]="玩家";
        for (int i=0;i<people.size();i++) labels[i+1]=host.label(people.get(i));
        ui.pick("选择知情且在场的传话人",labels,i -> {
            draft.by=i==0?"":people.get(i-1);
            draft.via=i==0?"":senders.get(draft.by).id;
            if (PERSON.equals(draft.scope) && draft.to.remove(draft.by) && draft.to.isEmpty()) draft.scope="";
            showSpeaker();
            showScope();
        });
    }

    private void showSpeaker() {
        speaker.setText("传话人  ·  "+(draft.by.isEmpty()?"玩家":host.label(draft.by))+(source==null?"  ▾":""));
    }

    private void showScope() {
        audience.setText(draft.scope.isEmpty()?"选择知情范围  ▾":host.scope(draft.scope,draft.to)+"  ▾");
    }

    private void chooseAudience() {
        List<String> labels=new ArrayList<>(), scopes=new ArrayList<>();
        if (!host.group) { labels.add("单聊角色可知"); scopes.add(SOLO); }
        if (canShare() && (draft.actor.isEmpty() || host.present.contains(draft.actor))) { labels.add("在场公开 · "+host.audience(host.present)); scopes.add(ROOM); }
        List<String> choices=new ArrayList<>(eligible);
        choices.remove(draft.by);
        if (record && PLAN.equals(draft.kind) && source==null) {
            for (Iterator<String> it=choices.iterator();it.hasNext();) {
                String id=it.next();
                if (!host.present.contains(id) && !draft.actor.equals(id)) it.remove();
            }
        }
        if (!choices.isEmpty()) { labels.add("指定成员 · 仅用于他们的私聊"); scopes.add(PERSON); }
        if (record) { labels.add("仅自己可见 · 不发给模型"); scopes.add(SELF); }
        if (labels.isEmpty()) { ui.toast("当前没有可接收消息的成员"); return; }
        ui.pick("谁能知道这件事？",labels.toArray(new String[0]),i -> {
            String mode=scopes.get(i);
            if (PERSON.equals(mode)) { members(choices); return; }
            draft.addressed(mode,ROOM.equals(mode)?host.present:null);
            changedAudience();
        });
    }

    private void members(List<String> ids) {
        boolean[] checked=new boolean[ids.size()];
        String[] names=new String[ids.size()];
        for (int i=0;i<ids.size();i++) {
            checked[i]=PERSON.equals(draft.scope) && draft.to.contains(ids.get(i));
            names[i]=host.label(ids.get(i));
        }
        ui.dialogs.create().setTitle("仅用于选中成员的私聊").setMultiChoiceItems(names,checked,(d,i,value) -> checked[i]=value)
                .setNegativeButton("取消",null).setPositiveButton("确定",(d,w) -> {
                    List<String> chosen=new ArrayList<>();
                    for (int i=0;i<ids.size();i++) if (checked[i]) chosen.add(ids.get(i));
                    if (chosen.isEmpty()) { ui.toast("请至少选择一名成员"); return; }
                    draft.addressed(PERSON,chosen);
                    changedAudience();
                }).show();
    }

    private void preview(AlertDialog editor) {
        if (!host.current()) return;
        draft.text=text.getText().toString().trim();
        if (draft.text.isEmpty()) { text.setError("请填写内容"); return; }
        if (title!=null) draft.subject=title.getText().toString().trim();
        if (draft.scope.isEmpty()) { ui.toast("请选择知情范围"); return; }
        if (date!=null) try {
            draft.due=PlotTime.parse(date.getText().toString(),hour.getText().toString());
        } catch (IllegalArgumentException bad) { ui.toast(bad.getMessage()); return; }
        if ("存放".equals(draft.state)) draft.place=place.getText().toString().trim();
        else draft.place="";
        if (!"持有".equals(draft.state)) draft.holder="";
        if (blocker!=null) draft.blocker=blocker.getText().toString().trim();
        if (MemoryRules.sensitive(draft.text+" "+draft.subject+" "+draft.place+" "+draft.blocker) && !SELF.equals(draft.scope)) {
            ui.toast("内容疑似含有敏感信息，请移除或改为仅自己可见");
            return;
        }
        if (!record && ROOM.equals(draft.scope) && !draft.by.isEmpty() && draft.to.size()<2) {
            ui.toast("没有其他在场成员可接收转述");
            return;
        }
        try {
            String raw=host.journal.append(draft,track,host.rows);
            Entry next=new Entry(draft.freeze(track,host.rows.size()),host.group);
            String description=host.scope(next.scope,next.to)+"\n\n"+PlotView.line(next,host.names,clock);
            if (next.until!=PlotTime.NONE) description+="\n\n在 "+next.until.label()+" 结束，自动恢复之前的场景。";
            if (!draft.gate.isEmpty()) description+="\n\n"+trigger.getText()+"。到时仍需满足条件，否则不会生效。";
            if (ROOM.equals(next.scope)) description+="\n\n这次写下的内容会用于这些成员的群聊和私聊。此后加入或此刻离场的成员不会自动获知。";
            if (!record) description+="\n\n不会附带原话、原来的标题或其他角色的版本。";
            if (previous!=null && record && (!next.scope.equals(previous.scope) || !next.to.equals(previous.to)))
                description+="\n\n本次知情范围与之前不同，请核对标题和内容。没有收到更新的角色会保留旧认知。";
            ui.confirm("核对后记入剧情簿",description,"确认记入",() -> {
                try {
                    host.save(raw,"已记入剧情簿");
                    editor.dismiss();
                } catch (JSONException | IllegalArgumentException failure) { ui.toast(failure.getMessage()); }
            });
        } catch (JSONException | IllegalArgumentException failure) { ui.toast(failure.getMessage()); }
    }
}
