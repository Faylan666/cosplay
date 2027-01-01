package com.cos.common;

import android.app.AlertDialog;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

/** The player can inspect all records, or switch to the exact local knowledge of
 * one character. Character pages never render a hidden title, counter or quote. */
final class PlotBoard {
    private final PlotDialogs host;
    private final PlotWidgets ui;
    private final GlassTheme theme;
    private final List<String> matches=new ArrayList<>();
    private String filter="", search="", direct="";
    private boolean player=true;
    private AlertDialog dialog;
    private LinearLayout body, toolbar, filters;
    private ScrollView scroll;
    private TextView perspective, options;
    private PlotView view;
    private PlotTime now;
    private int limit;

    PlotBoard(PlotDialogs host) {
        this.host=host;
        ui=host.ui;
        theme=host.theme;
    }

    void open() {
        LinearLayout root=ui.form();
        LinearLayout header=ui.row(root);
        ui.stretch(ui.text(header,"剧情簿",23,theme.ink,true));
        ui.button(header,"回放",false,() -> new PlotReplay(host,direct,this::dismiss).open())
                .setBackground(theme.tap(null,14));
        options=ui.button(header,"设置",false,this::options);
        options.setBackground(theme.tap(null,14));
        ui.button(header,"关闭",false,this::dismiss).setBackground(theme.tap(null,14));
        LinearLayout controls=ui.column();
        root.addView(controls,-1,-2);
        LinearLayout row=ui.row(controls);
        perspective=ui.single(ui.button(row,"",false,this::perspectives));
        ui.stretch(perspective);
        ui.button(row,"查找",false,this::search);
        filters=ui.row(controls);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        body=ui.column();
        body.setPadding(0,0,0,ui.dp(12));
        LinearLayout content=ui.column();
        content.addView(body,-1,-2);
        scroll=ui.scroll(content);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        toolbar=ui.row(root);
        refresh();
        dialog=ui.dialogs.create().setView(root).show();
        ui.fitSheet(dialog,root,controls,content,true);
    }

    void dismiss() { if (dialog!=null) dialog.dismiss(); }

    private void perspectives() {
        List<String> choices=new ArrayList<>(), ids=new ArrayList<>();
        choices.add("玩家视角 · 所有记录");
        choices.add(host.group?"群聊 · 在场者共同所知":"单聊角色所知");
        for (Map.Entry<String,String> person:host.names.entrySet()) {
            ids.add(person.getKey());
            choices.add(person.getValue()+" · 私聊"+(host.present.contains(person.getKey())?"":"（离场）"));
        }
        ui.pick("切换视角",choices.toArray(new String[0]),i -> {
            String id=i<2?"":ids.get(i-2);
            host.load(id,() -> {
                player=i==0;
                direct=id;
                search="";
                filter="";
                refresh();
            });
        });
    }

    private void search() {
        LinearLayout box=ui.form();
        EditText field=ui.field(box,"在当前视角内查找","标题、人物、进展或关键词",search,80,false);
        ui.dialogs.create().setView(ui.scroll(box)).setNegativeButton("取消",null)
                .setNeutralButton("清空",(d,w) -> { search=""; refresh(); })
                .setPositiveButton("查找",(d,w) -> {
                    search=field.getText().toString().trim();
                    refresh();
                }).show();
    }

    private String perspectiveName() {
        if (player) return "玩家视角 · 全部记录";
        if (!host.group) return "单聊角色所知";
        return direct.isEmpty()?"群聊 · 共同所知":host.label(direct)+" · 私聊";
    }

    private void options() {
        boolean enabled=PlotStore.enabled(host.prefs,host.id);
        ui.pick("剧情簿设置",new String[]{enabled?"暂停带入聊天与日记":"开启带入聊天与日记",
                "设置时间与世界状态","玩法与知情规则"},i -> {
            if (i==1) { dismiss(); host.world.run(); return; }
            if (i==2) {
                ui.dialogs.create().setTitle("让故事接得上")
                        .setMessage("长按消息保存线索、约定、物品或剧情线。更新进展会保留旧版本；到期不会自动判定失约。安排场景变化后，剧情时钟到达时同名字段生效。\n\n"
                                +(host.group?"在场公开只对当时选中的成员有效。个人记录不会进入群聊。转述时只发送本次写的说法和传话人，澄清只改变接收人的认知。\n\n":"")
                                +"只影响后续请求。已写下的聊天、日记、世界设定和长期记忆都单独保存。导出存档会包含所有视角，分享前请检查隐私。")
                        .setPositiveButton("知道了",null).show();
                return;
            }
            ui.confirm(enabled?"暂停剧情簿？":"启用剧情簿？",enabled?
                    "保留本机记录，之后的聊天、日记和时钟不再使用剧情簿。已有聊天和日记不会删除。":
                    "请先核对内容与知情范围。与本轮有关的记录会按角色发送至当前模型服务，场景排程将重新生效。",
                    enabled?"暂停":"启用",() -> {
                        if (!host.current()) return;
                        host.prefs.edit().putBoolean(PlotStore.off(host.id),enabled).apply();
                        refresh();
                    });
        });
    }

    private void preview() {
        String uid=direct;
        LinearLayout form=ui.form();
        EditText query=ui.field(form,"模拟本轮提问","例如 那把钥匙还在谁手里？","",500,true);
        ui.note(form,"只演示此视角下剧情簿提供的上下文，不会联网。实际请求还会带入聊天和其他设定。");
        ui.dialogs.create().setTitle(perspectiveName()).setView(ui.scroll(form))
                .setPositiveButton("本机预览",(d,w) -> {
                    if (!host.current()) return;
                    String text="";
                    if (PlotStore.enabled(host.prefs,host.id)) {
                        PlotView v=host.view(uid);
                        JSONObject world=new JSONObject();
                        v.apply(world);
                        text=StoryBook.describe(world)+v.prompt(query.getText().toString(),new ChatTuning(host.prefs).plotBudget());
                    }
                    ui.dialogs.create().setTitle("剧情簿 · 本轮可见内容")
                            .setMessage(text.trim().isEmpty()?"本轮没有带入内容":text.trim())
                            .setPositiveButton("返回",null).show();
                }).setNegativeButton("取消",null).show();
    }

    private Entry display(String track) {
        if (player) return host.fact(track);
        return view.latest(track);
    }

    private boolean contains(String track) {
        if (search.isEmpty()) return true;
        for (Entry e:player?host.journal.changes(track):view.changes(track))
            if (PlotView.line(e,host.names,now).toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    void refresh() {
        view=host.view(direct);
        now=PlotTime.now(direct.isEmpty()?host.now:host.clock(direct).moment(host.rows.size()));
        boolean enabled=PlotStore.enabled(host.prefs,host.id);
        perspective.setText(perspectiveName()+"  ▾");
        options.setText(enabled?"设置":"已暂停");
        filters.removeAllViews();
        for (String kind:new String[]{"",ARC,PROMISE,ITEM,CLUE,SCENE}) {
            ui.filter(filters,kind.isEmpty()?"全部":SCENE.equals(kind)?"场景":kind,filter.equals(kind),() -> { filter=kind; refresh(); });
        }
        toolbar.removeAllViews();
        if (player) {
            ui.stretch(ui.button(toolbar,"从聊天整理"+(host.hints.isEmpty()?"":" · "+host.hints.size()),false,host::candidates));
            ui.stretch(ui.button(toolbar,"＋ 新建",true,() -> host.create(-1)));
        } else {
            ui.stretch(ui.button(toolbar,"回到玩家视角",false,() -> {
                direct=""; player=true; search=""; filter=""; refresh();
            }));
            ui.stretch(ui.button(toolbar,"预览召回",true,this::preview));
        }
        body.removeAllViews();
        if (search.isEmpty() && (filter.isEmpty() || PLAN.equals(filter))) {
            LinearLayout plans=ui.row(body);
            ui.stretch(ui.button(plans,filter.isEmpty()?"角色计划":"返回全部",false,() -> {
                filter=filter.isEmpty()?PLAN:"";
                refresh();
            }));
            if (player) ui.stretch(ui.button(plans,filter.isEmpty()?"补写离场经历":"＋ 新计划",false,() -> {
                if (filter.isEmpty()) new Offstage(host).open();
                else host.edit("",PLAN,RECORD,-1);
            }));
        }
        if (player && filter.isEmpty() && search.isEmpty()) {
            List<Entry> conflicts=PlotReview.conflicts(host);
            if (!conflicts.isEmpty()) ui.button(body,"核对同名记录 · "+conflicts.size(),false,() -> {
                String[] labels=new String[conflicts.size()];
                for (int i=0;i<labels.length;i++) labels[i]=PlotReview.summary(host,conflicts.get(i));
                ui.pick("同一时刻有不同记录，请核对",labels,i -> PlotReview.compare(host,conflicts.get(i).track));
            });
            if (!PlotReview.ignored(host).isEmpty()) ui.button(body,"恢复已忽略的候选",false,() -> {
                if (!host.current()) return;
                host.prefs.edit().remove(PlotReview.key(host.id)).apply();
                host.refreshHints();
            });
        }
        if (!enabled) ui.note(body,"当前仅在本机查看。点按「已暂停」可重新启用。");
        if (!search.isEmpty()) ui.button(body,"清除查找 · "+DiaryMemory.excerpt(search,12)+"  ×",false,() -> { search=""; refresh(); });
        matches.clear();
        // Order by last visible update, independent of undisclosed events.
        List<Entry> entries=new ArrayList<>(host.journal.all());
        Collections.reverse(entries);
        Set<String> seen=new HashSet<>();
        for (Entry e:entries) {
            if (!player && view.latest(e.track)!=e || !seen.add(e.track)) continue;
            Entry current=display(e.track);
            if (current!=null && (filter.isEmpty() || filter.equals(current.record()?current.kind:CLUE)) && contains(e.track))
                matches.add(e.track);
        }
        Collections.sort(matches,(a,b) -> {
            int order=Integer.compare(priority(a),priority(b));
            if (order!=0 || !PLAN.equals(filter)) return order;
            return PlanSchedule.compare(display(a),display(b),now);
        });
        if (filter.isEmpty() && search.isEmpty()) overview();
        if (matches.isEmpty()) {
            LinearLayout box=ui.card(body,false);
            if (player && filter.isEmpty() && host.journal.size()==0) {
                ui.text(box,"从一句话开始",18,theme.ink,true);
                ui.note(box,"长按聊天气泡记下原话，或直接新建。每次变化都能回看，角色只会拿到自己知道的部分。");
                ui.button(box,"写下第一条约定",false,() -> host.edit("",PROMISE,RECORD,-1));
                ui.button(box,"安排未来的场景",false,() -> host.edit("",SCENE,RECORD,-1));
            } else ui.note(box,"此视角下没有符合条件的记录。");
        }
        limit=0;
        more();
        scroll.scrollTo(0,0);
    }

    private int priority(String track) {
        Entry e=display(track);
        if (host.journal.paused(track) || host.snapshot.detached(e)) return 4;
        if (e.closed() || e.until.reached(now)) return 3;
        if (e.pending() && e.due.reached(now)) return 0;
        if (SCENE.equals(e.kind) && !e.due.reached(now)) return 2;
        return 1;
    }

    private void overview() {
        LinearLayout card=ui.card(body,true);
        String day=now.label();
        if (day.isEmpty()) day="剧情时间待设置";
        int due=0,active=0;
        for (String t:matches) {
            int p=priority(t);
            if (p==0) due++;
            if (p<3) active++;
        }
        LinearLayout title=ui.row(card);
        ui.stretch(ui.text(title,day,17,theme.accent,true));
        if (player) {
            TextView advance=ui.button(title,now==PlotTime.NONE?"设置时间":"推进时间",false,
                    () -> new PlotAdvance(host,this::dismiss).open());
            advance.setBackground(theme.tap(theme.pill(theme.card,12),12));
        }
        LinearLayout stats=ui.row(card);
        ui.stretch(ui.note(stats,matches.size()+" 项记录   "+active+" 跟进中   "+due+" 到期"));
        TextView recap=ui.button(stats,"前情提要",false,() -> new PlotRecap(host,direct,view,now).open());
        recap.setBackground(theme.tap(null,12));
        recap.setPadding(ui.dp(3),0,ui.dp(3),0);
        if (player) {
            card.setOnClickListener(v -> { dismiss(); host.world.run(); });
            JSONObject state=host.story.current();
            if (PlotStore.enabled(host.prefs,host.id)) view.apply(state);
            String place=(state.optString("所在地点")+"  "+state.optString("环境与天气")).trim();
            ui.single(ui.note(card,(place.isEmpty()?"调整世界状态":place)+"  ›"));
        } else ui.note(card,"只展示当前能知道的版本。点按记录可回看获知过程。");
    }

    private void more() {
        int end=Math.min(limit+20,matches.size());
        for (;limit<end;limit++) {
            String track=matches.get(limit);
            Entry e=display(track);
            LinearLayout box=ui.card(body,false);
            box.setBackground(theme.tap(theme.pill(theme.card,17),17));
            String kind=e.record()?e.kind:e.mode;
            String flag=host.journal.paused(track)?"已停用  ·  ":host.snapshot.detached(e)?"原话失效  ·  ":"";
            String state=PlotView.state(e,host.names,now);
            ui.text(box,flag+kind+"   /   "+state,13,theme.accent,true);
            if (!e.subject.isEmpty()) ui.text(box,e.subject,17,theme.ink,true);
            TextView content=ui.text(box,e.text,15,theme.ink,false);
            content.setMaxLines(3);
            content.setEllipsize(TextUtils.TruncateAt.END);
            if (player) {
                int count=host.journal.changes(track).size();
                String last=host.scope(e.scope,e.to);
                if (SCENE.equals(e.kind)) last=sceneState(e)+" · "+last;
                ui.single(ui.note(box,(count>1?count+" 次记录  ·  ":"")+last));
            }
            box.setFocusable(true);
            box.setOnClickListener(v -> detail(track));
        }
        if (end<matches.size()) ui.button(body,"查看更多",false,() -> {
            body.removeViewAt(body.getChildCount()-1);
            more();
        });
    }

    private String sceneState(Entry e) {
        if (e.until.reached(now)) return "已结束";
        if (PlotTime.UNKNOWN.equals(e.due.status(now)) || PlotTime.UNKNOWN.equals(e.until.status(now))) return "等待校时";
        if (!e.due.reached(now)) return "等待生效";
        if (!e.visible(host.present,"")) return "按各自时钟生效";
        if (!view.met(e)) return "等待条件";
        return view.effective(e)?"生效中":"已被替代";
    }

    private void detail(String track) {
        if (!host.current()) return;
        Entry e=display(track);
        LinearLayout box=ui.form();
        AlertDialog detail=ui.dialogs.create().setTitle(e.record()?e.kind+"进展":"获知过程")
                .setView(ui.scroll(box)).setNegativeButton("返回",null).create();
        if (player) {
            boolean paused=host.journal.paused(track);
            if (!paused && !SCENE.equals(e.kind) && !host.snapshot.detached(e)) {
                LinearLayout actions=ui.row(box);
                ui.stretch(ui.button(actions,ITEM.equals(e.kind)?"交接 / 更新":"记录进展",true,() -> {
                    detail.dismiss(); host.edit(track,e.kind,RECORD,-1);
                }));
                if (host.group) ui.stretch(ui.button(actions,"转告 / 澄清",false,() -> {
                    detail.dismiss(); host.report(track,-1);
                }));
            }
            if (host.group) ui.button(box,SCENE.equals(e.kind)?"哪些成员受影响？":"谁知道这件事？",false,() -> knowledge(track));
            if (!e.subject.isEmpty() && !SCENE.equals(e.kind) && !host.snapshot.detached(e))
                ui.button(box,"核对同名记录、记忆和日记",false,() -> {
                    detail.dismiss(); PlotReview.compare(host,track);
                });
            if (!e.subject.isEmpty() && !SCENE.equals(e.kind))
                ui.button(box,"管理相关记忆与日记",false,() -> {
                    detail.dismiss(); PlotSources.open(host,e.subject);
                });
            ui.button(box,paused?"恢复使用 / 管理":"停用 / 撤销 / 删除",false,() -> manage(detail,track));
        }
        List<Entry> chain=new ArrayList<>(player?host.journal.changes(track):view.changes(track));
        Collections.reverse(chain);
        history(box,detail,chain,0);
        detail.show();
    }

    private void history(LinearLayout box,AlertDialog detail,List<Entry> events,int start) {
        int end=Math.min(events.size(),start+20);
        for (int i=start;i<end;i++) {
            Entry e=events.get(i);
            LinearLayout card=ui.card(box,i==0);
            ui.text(card,(e.timestamp().isEmpty()?"":e.timestamp()+" · ")+e.mode,14,theme.accent,true);
            ui.text(card,PlotView.line(e,host.names,now),15,theme.ink,false);
            if (!player) continue;
            ui.note(card,host.scope(e.scope,e.to));
            if (e.until!=PlotTime.NONE) ui.note(card,"结束于 "+e.until.label());
            if (!e.gate.isEmpty()) {
                Entry gate=host.fact(e.gate);
                ui.note(card,"还需要「"+DiaryMemory.excerpt(gate.subject.isEmpty()?gate.text:gate.subject,36)+"」达到「"+e.outcome+"」");
            }
            ui.note(card,e.at==0?"开篇记录":"记于第 "+e.at+" 条消息之后");
            if (host.snapshot.detached(e)) ui.note(card,"来源已变化，暂停带入");
            else if (e.line>=0) ui.button(card,"跳到第 "+(e.line+1)+" 条原话",false,() -> {
                detail.dismiss(); host.jump(e.line);
            });
        }
        if (end<events.size()) ui.button(box,"查看更早进展",false,() -> {
            box.removeViewAt(box.getChildCount()-1);
            history(box,detail,events,end);
        });
    }

    private void knowledge(String track) {
        LinearLayout box=ui.form();
        ui.note(box,"按角色编号追踪。只反映剧情簿记录，不代表模型一定会按记录回答。");
        for (String uid:host.names.keySet()) {
            LinearLayout card=ui.card(box,false);
            ui.text(card,host.label(uid)+(host.present.contains(uid)?"":" · 离场"),16,theme.accent,true);
            Entry known=null;
            for (Entry e:host.journal.changes(track))
                if (!host.snapshot.detached(e) && e.to.contains(uid) && !uid.equals(e.by)) known=e;
            if (known==null) ui.note(card,SCENE.equals(host.fact(track).kind)?"不在生效范围":"尚未知情");
            else {
                ui.note(card,(SCENE.equals(known.kind)?"排程":known.mode)+" · "+(known.timestamp().isEmpty()?"未标日期":known.timestamp()));
                ui.text(card,PlotView.line(known,host.names,now),15,theme.ink,false);
                if (host.journal.paused(track)) ui.note(card,"已停用");
                if (SCENE.equals(known.kind)) ui.note(card,"仅在该角色的剧情时间和条件均满足时生效");
            }
        }
        ui.dialogs.create().setTitle("各自知道什么").setView(ui.scroll(box)).setPositiveButton("返回",null).show();
    }

    private void manage(AlertDialog detail,String track) {
        boolean paused=host.journal.paused(track);
        boolean single=host.journal.changes(track).size()==1;
        String toggle=paused?"恢复使用":"停用整条记录";
        String[] choices=single?new String[]{toggle,"删除整条记录"}:new String[]{toggle,"撤销最后一次变化","删除整条记录"};
        ui.pick("管理剧情",choices,i -> {
            boolean delete=i==choices.length-1;
            String message=i==0?"保留记录与来源。只影响之后的模型请求和场景状态。":
                    "不会删除聊天、独立保存的记忆或日记。此操作无法恢复。";
            int linked=host.journal.dependents(track);
            if (delete && linked>0) message="同时删除依赖这条剧情的 "+linked+" 项场景排程。"+message;
            ui.confirm(choices[i]+"？",message,"确定",() -> {
                detail.dismiss();
                String next=delete?host.journal.delete(track):i==0?host.journal.toggle(track):host.journal.undo(track);
                host.adjust(next,"剧情簿已更新");
            });
        });
    }
}
