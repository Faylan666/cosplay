package com.cos.common;

import android.app.AlertDialog;
import android.widget.*;
import java.util.*;
import org.json.*;

/** On-demand character quotes. Local browsing never enables automatic recall. */
final class PlotReplay {
    private final PlotDialogs host;
    private final PlotWidgets ui;
    private final String direct;
    private final List<String> viewers;
    private final Runnable closeBoard;
    private List<PlotTrail.Quote> sorted;
    private final List<PlotTrail.Quote> results=new ArrayList<>();
    private AlertDialog dialog;
    private LinearLayout list;
    private ScrollView scroll;
    private String filter="";
    private TextView setting, search;

    PlotReplay(PlotDialogs host,String direct,Runnable closeBoard) {
        this.host=host;
        ui=host.ui;
        this.direct=direct;
        this.viewers=direct.isEmpty()?host.present:Collections.singletonList(direct);
        this.closeBoard=closeBoard;
    }

    void open() {
        if (!host.current()) return;
        PagedChat rows=host.rows;
        if (!rows.paged()) { show(scan(rows)); return; }
        AlertDialog progress=ui.dialogs.create().setMessage("正在按知情范围整理角色原话…")
                .setNegativeButton("取消",null).show();
        PlotTrail[] built=new PlotTrail[1];
        rows.prepare(copy -> {
            built[0]=scan(copy);
            if (copy.broken()) throw new IllegalStateException("无法读取聊天");
        },() -> {
            if (!progress.isShowing()) return;
            progress.dismiss();
            if (host.current()) show(built[0]);
        },() -> {
            if (!progress.isShowing()) return;
            progress.dismiss();
            ui.toast("聊天已变化或无法读取，请重试");
        });
    }

    private PlotTrail scan(PagedChat rows) {
        return PlotTrail.scan(rows,rows.size(),viewers,direct,host.story.dateTimeline());
    }

    private void show(PlotTrail trail) {
        sorted=trail.browse();
        LinearLayout box=ui.form();
        String scope=host.group?(direct.isEmpty()?"在场者共同可见":host.label(direct)+"的私聊视角"):"单聊";
        LinearLayout controls=ui.column();
        box.addView(controls,-1,-2);
        ui.text(controls,"角色回放 · "+scope,18,ui.theme.ink,true);
        ui.note(controls,"按时间倒序收录近期回复和重要旧话。只证明说过，计划仍需确认。点按可追溯原话。");
        LinearLayout actions=ui.row(controls);
        search=ui.button(actions,"筛选",false,this::search);
        setting=ui.button(actions,"",false,this::toggle);
        ui.stretch(setting);
        settingLabel();
        list=ui.column();
        list.setPadding(0,0,0,ui.dp(8));
        LinearLayout content=ui.column();
        content.addView(list,-1,-2);
        scroll=ui.scroll(content);
        box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        refresh();
        ui.button(box,"返回剧情簿",false,() -> dialog.dismiss());
        dialog=ui.dialogs.create().setView(box).show();
        ui.fitSheet(dialog,box,controls,content,false);
    }

    private void settingLabel() {
        setting.setText(enabled()?"旧话召回 · 已开启":"旧话召回 · 已关闭");
    }

    private boolean enabled() {
        return host.prefs.getBoolean(PlotTrail.key(host.id),false);
    }

    private void toggle() {
        boolean on=enabled();
        if (!on && !PlotStore.enabled(host.prefs,host.id)) { ui.toast("请先在剧情簿设置中启用带入"); return; }
        ui.confirm(on?"关闭旧话召回？":"为当前存档开启旧话召回？",
                on?"仍可在本机查看回放。其他聊天记忆设置不变。":
                "之后问起往事、约定或物品等话题时，最多附带 3 条可见的角色旧话给模型，可能增加用量。"
                +"选项对本存档的所有视角生效，各自按知情范围筛选。不会自动确认剧情，也不单独调用模型。",
                on?"关闭":"开启",() -> {
                    if (!host.current()) return;
                    host.prefs.edit().putBoolean(PlotTrail.key(host.id),!on).apply();
                    settingLabel();
                });
    }

    private void search() {
        LinearLayout box=ui.form();
        EditText input=ui.field(box,"筛选角色旧话","角色、话题、日期或关键词",filter,60,false);
        ui.dialogs.create().setView(ui.scroll(box)).setNegativeButton("取消",null)
                .setNeutralButton("全部",(d,w) -> { filter=""; refresh(); })
                .setPositiveButton("筛选",(d,w) -> {
                    filter=input.getText().toString().trim().toLowerCase(Locale.ROOT);
                    refresh();
                }).show();
    }

    private void refresh() {
        results.clear();
        for (PlotTrail.Quote q:sorted) {
            String match=q.kind+" "+q.label(host.names)+" "+q.text;
            if (filter.isEmpty() || match.toLowerCase(Locale.ROOT).contains(filter)) results.add(q);
        }
        search.setText(filter.isEmpty()?"筛选":"筛选 · "+results.size());
        list.removeAllViews();
        if (results.isEmpty()) ui.note(list,filter.isEmpty()?"当前视角下还没有角色原话。":"没有匹配的原话，请更换关键词。");
        append(0);
        scroll.scrollTo(0,0);
    }

    private void append(int start) {
        int end=Math.min(start+16,results.size());
        for (int i=start;i<end;i++) {
            PlotTrail.Quote q=results.get(i);
            LinearLayout card=ui.card(list,false);
            card.setFocusable(true);
            card.setBackground(ui.theme.tap(ui.theme.pill(ui.theme.card,16),16));
            String tag=q.skipped?"已排除":q.kind.isEmpty()?"近期":q.kind;
            ui.text(card,tag+"  /  "+q.label(host.names),13,ui.theme.accent,true);
            ui.text(card,q.text,15,ui.theme.ink,false);
            card.setOnClickListener(v -> detail(q));
        }
        if (end<results.size()) ui.button(list,"再看更早的原话",false,() -> {
            list.removeViewAt(list.getChildCount()-1);
            append(end);
        });
    }

    private void detail(PlotTrail.Quote q) {
        if (!host.current()) return;
        AlertDialog.Builder builder=ui.dialogs.create().setTitle(q.label(host.names))
                .setMessage(DiaryMemory.excerpt(ChatApi.string(host.rows.get(q.at),"content"),1200))
                .setPositiveButton("跳转原话",(d,w) -> { dialog.dismiss(); host.jump(q.at); })
                .setNegativeButton(q.skipped?"恢复召回":"排除此条",(d,w) -> {
                    if (!host.current()) return;
                    if (host.exclude(q.at,!q.skipped)) {
                        dialog.dismiss();
                        closeBoard.run();
                    }
                });
        if (!q.skipped) builder.setNeutralButton("记入剧情簿",(d,w) -> {
            dialog.dismiss();
            host.fromMessage(q.at);
        });
        builder.show();
    }
}
