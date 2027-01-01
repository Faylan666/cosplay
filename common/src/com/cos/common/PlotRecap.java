package com.cos.common;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import org.json.*;
import java.util.*;
import static com.cos.common.PlotJournal.*;

/** A local catch-up page. Only use scoped, active sources after choosing a
 * perspective. This view does not change the model's context or save a summary. */
final class PlotRecap {
    private final PlotDialogs host;
    private final PlotWidgets ui;
    private final String direct;
    private final List<String> viewers;
    private final PlotView view;
    private final PlotTime now;
    private AlertDialog dialog;
    private final Set<Integer> linked=new HashSet<>();

    PlotRecap(PlotDialogs host,String direct,PlotView view,PlotTime now) {
        this.host=host;
        this.ui=host.ui;
        this.direct=direct;
        this.view=view;
        this.now=now;
        viewers=direct.isEmpty()?host.present:Collections.singletonList(direct);
    }

    private static final class Sources {
        final EventMemory player;
        final PlotTrail cast;
        Sources(PagedChat rows,List<String> viewers,String direct,JSONArray dates,EventMemory prior) {
            player=EventMemory.scan(rows,rows.size(),viewers,direct,dates,prior);
            cast=PlotTrail.scan(rows,rows.size(),viewers,direct,dates);
            if (rows.broken()) throw new IllegalStateException("聊天读取失败");
        }
    }

    void open() {
        if (!host.current()) return;
        PagedChat rows=host.rows;
        JSONArray dates=host.story.dateTimeline();
        EventMemory prior=rows.events;
        if (!rows.paged()) {
            show(new Sources(rows,viewers,direct,dates,prior));
            return;
        }
        AlertDialog loading=ui.dialogs.create().setMessage("正在按当前视角整理前情…")
                .setNegativeButton("取消",null).show();
        Sources[] result=new Sources[1];
        rows.prepare(copy -> result[0]=new Sources(copy,viewers,direct,dates,prior),() -> {
            if (!loading.isShowing()) return;
            loading.dismiss();
            if (host.current()) show(result[0]);
        },() -> {
            if (loading.isShowing()) {
                loading.dismiss();
                ui.toast("无法核对原文，请重新打开");
            }
        });
    }

    private void show(Sources sources) {
        host.rows.events=sources.player;
        LinearLayout box=ui.form();
        String scope=!host.group?"单聊":direct.isEmpty()?"群聊 · 在场者共同所知":host.label(direct)+" · 私聊视角";
        ui.text(box,scope,17,ui.theme.accent,true);
        ui.note(box,"仅在本机整理。点按带箭头的条目可回到原话，旧话只代表当时的说法。");
        JSONObject state=host.story.current();
        if (PlotStore.enabled(host.prefs,host.id)) view.apply(state);
        else ui.note(box,"剧情簿已暂停，以下手记仅供回看。");
        StringBuilder scene=new StringBuilder(now.label());
        for (String field:new String[]{"所在地点","环境与天气","当前事件","未完成事件","后续约定"}) {
            String value=ChatApi.string(state,field).trim();
            if (value.isEmpty()) continue;
            if (scene.length()>0) scene.append("\n");
            scene.append(field).append("  ").append(DiaryMemory.excerpt(value,110));
        }
        if (scene.length()>0) ui.text(ui.card(box,true),scene.toString(),15,ui.theme.ink,true);
        int start=box.getChildCount();
        facts(box);
        quotes(box,sources);
        if (box.getChildCount()==start)
            ui.note(box,"这个视角还没有可回顾的进展。聊几句，或在剧情簿记下一条线索。");
        dialog=ui.dialogs.create().setTitle("前情提要").setView(ui.scroll(box))
                .setPositiveButton("返回",null).show();
    }

    private void facts(LinearLayout box) {
        List<Entry> promises=new ArrayList<>(), arcs=new ArrayList<>(), items=new ArrayList<>(),
                news=new ArrayList<>(), closed=new ArrayList<>();
        List<Entry> visible=view.knownChanges();
        for (int i=visible.size()-1;i>=0;i--) {
            Entry e=visible.get(i);
            if (SCENE.equals(e.kind)) continue;
            if (!e.record()) {
                if (view.latest(e.track)==e) news.add(e);
                continue;
            }
            if (view.fact(e.track)!=e) continue;
            // Do not repeat an original claim alongside a later correction.
            Entry latest=view.latest(e.track);
            if (latest!=null && CLARIFY.equals(latest.mode)) continue;
            if (e.closed()) closed.add(e);
            else if (PROMISE.equals(e.kind)) promises.add(e);
            else if (ARC.equals(e.kind) || PLAN.equals(e.kind)) arcs.add(e);
            else if (ITEM.equals(e.kind)) items.add(e);
            else news.add(e);
        }
        Collections.sort(promises,(a,b) -> {
            boolean left=a.due.comparable(now), right=b.due.comparable(now);
            if (left!=right) return left?-1:1;
            return left?a.due.compareTo(b.due):0;
        });
        section(box,"待核对的约定",promises,4);
        section(box,"剧情进展与计划",arcs,4);
        section(box,"物品去向",items,4);
        section(box,"线索与消息",news,4);
        section(box,"最近的结果",closed,3);
    }

    private void section(LinearLayout box,String heading,List<Entry> list,int limit) {
        if (list.isEmpty()) return;
        LinearLayout card=ui.card(box,false);
        ui.text(card,heading,16,ui.theme.accent,true);
        for (int i=0;i<Math.min(limit,list.size());i++) {
            Entry e=list.get(i);
            String description=view.display(e);
            if (!e.timestamp().isEmpty() && !e.record()) description=e.timestamp()+" · "+description;
            line(card,description,e.line);
        }
        if (list.size()>limit) ui.note(card,"还有 "+(list.size()-limit)+" 项，可在剧情簿查看");
    }

    private void quotes(LinearLayout box,Sources sources) {
        TreeMap<Integer,String> quotes=new TreeMap<>();
        int count=0;
        for (EventMemory.Event e:sources.player.select("")) {
            if (linked.contains(e.at)) continue;
            quotes.put(e.at,e.label()+" · "+(e.corrected?"玩家校正":"玩家")+"\n"+e.text);
            if (++count==3) break;
        }
        count=0;
        for (PlotTrail.Quote q:sources.cast.browse()) {
            if (q.skipped || linked.contains(q.at)) continue;
            quotes.put(q.at,q.label(host.names)+"\n"+q.text);
            if (++count==3) break;
        }
        if (quotes.isEmpty()) return;
        LinearLayout card=ui.card(box,false);
        ui.text(card,"相关原话 · 由早到晚",16,ui.theme.accent,true);
        for (Map.Entry<Integer,String> q:quotes.entrySet()) line(card,q.getValue(),q.getKey());
    }

    private void line(LinearLayout card,String text,int at) {
        android.widget.TextView t=ui.text(card,DiaryMemory.excerpt(text,240)+(at>=0?"  ›":""),15,ui.theme.ink,false);
        t.setPadding(0,ui.dp(8),0,ui.dp(7));
        if (at<0) return;
        linked.add(at);
        t.setFocusable(true);
        t.setBackground(ui.theme.tap(null,10));
        t.setOnClickListener(v -> {
            if (!host.current()) return;
            dialog.dismiss();
            host.jump(at);
        });
    }
}
