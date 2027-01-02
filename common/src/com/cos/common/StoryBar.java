package com.cos.common;

import android.content.SharedPreferences;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Public scene only. A cold clock reads the archive through an independent paged snapshot. */
public final class StoryBar extends TextView implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String ENABLED = "showStoryClock";
    private final SharedPreferences prefs;
    private final PagedChat rows;
    private final Runnable refresh;
    private final LinearLayout rail;
    private final TextView plots;
    private String archive;
    private int request;
    private String fullLabel="", secondLine="";

    public StoryBar(LinearLayout root, SharedPreferences prefs, List<JSONObject> rows,
                    Runnable refresh, Runnable editor, int color) {
        super(root.getContext());
        this.prefs=prefs;
        this.rows=(PagedChat)rows;
        this.refresh=refresh;
        setTextColor(color);
        setTextSize(13);
        int pad=(int)(getResources().getDisplayMetrics().density*8);
        setPadding(2*pad,pad,2*pad,pad);
        setOnClickListener(v -> editor.run());
        setOnLongClickListener(v -> { toggle(); return true; });
        setVisibility(GONE);
        setMaxLines(2);
        setEllipsize(android.text.TextUtils.TruncateAt.END);
        setMinHeight(6*pad);
        setGravity(android.view.Gravity.CENTER_VERTICAL);
        rail=new LinearLayout(getContext());
        rail.setGravity(android.view.Gravity.CENTER_VERTICAL);
        rail.addView(this,new LinearLayout.LayoutParams(0,-2,1f));
        plots=new TextView(getContext());
        plots.setTextSize(13);
        plots.setGravity(android.view.Gravity.CENTER);
        plots.setVisibility(GONE);
        rail.addView(plots);
        root.addView(rail,LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    public void journal(GlassTheme theme,Runnable open) {
        plots.setTextColor(theme.accent);
        plots.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        plots.setMinHeight(theme.dp(44));
        plots.setCompoundDrawablesRelative(new NavIcon("剧情簿",theme.accent,theme.dp(17)),null,null,null);
        plots.setCompoundDrawablePadding(theme.dp(5));
        plots.setText("剧情簿");
        plots.setBackground(theme.tap(new android.graphics.drawable.InsetDrawable(
                theme.pill(theme.field,16),0,theme.dp(6),0,theme.dp(6)),16));
        plots.setPadding(theme.dp(11),0,theme.dp(11),0);
        ((LinearLayout.LayoutParams)plots.getLayoutParams()).rightMargin=theme.dp(12);
        plots.setVisibility(VISIBLE);
        plots.setOnClickListener(v -> open.run());
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        prefs.registerOnSharedPreferenceChangeListener(this);
    }
    @Override protected void onDetachedFromWindow() {
        request++;
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key) {
        if (("timeline_"+archive).equals(key) || PlotStore.key(archive).equals(key) || PlotStore.off(archive).equals(key)) refresh.run();
    }
    public String option() {
        return (prefs.getBoolean(ENABLED,true)?"隐藏":"显示")+"顶部剧情时钟";
    }
    public void toggle() {
        prefs.edit().putBoolean(ENABLED,!prefs.getBoolean(ENABLED,true)).apply();
        refresh.run();
    }

    public void update(String id, List<String> viewers) {
        int ticket=++request;
        archive=id;
        if (!prefs.getBoolean(ENABLED,true)) {
            setVisibility(GONE);
            rail.setVisibility(GONE);
            return;
        }
        // Clear old details before a cold load or a change of audience.
        rail.setVisibility(VISIBLE);
        setVisibility(VISIBLE);
        fullLabel="";
        setText("正在读取剧情时间…");
        plots.setText("剧情簿");
        JSONArray dates=StoryBook.dates(prefs,id);
        StoryDay.Clock clock=new StoryDay.Clock(rows,viewers,"",dates);
        StoryDay.Cursor live=clock.cursor();
        String raw=PlotStore.raw(prefs,id);
        boolean cold=!raw.isEmpty() && PlotStore.enabled(prefs,id) && (rows.plots==null || !raw.equals(rows.plots.raw));
        if (!rows.paged() || (!cold && rows.size()-live.end<=PagedChat.PAGE)) {
            show(clock.moment(rows.size()),StoryBook.current(dates),viewers);
            return;
        }
        // Render and cast updates can fire together. Only start the latest cold read.
        post(() -> {
            if (ticket==request) warm(ticket,clock,dates,viewers);
        });
    }

    private void warm(int ticket, StoryDay.Clock clock, JSONArray dates, List<String> viewers) {
        StoryDay.Cursor live=clock.cursor();
        StoryDay.Cursor delta=live.checkpoint();
        String id=archive;
        rows.prepare(copy -> {
            PlotStore.prepare(prefs,id,viewers!=null,copy);
            StoryDay.Clock worker=new StoryDay.Clock(copy,viewers,"",dates);
            worker.resume(delta);
            worker.moment(copy.size());
            if (copy.broken()) throw new IllegalStateException("聊天页读取失败");
        }, () -> {
            if (ticket!=request) return;
            live.publish(delta);
            show(clock.moment(rows.size()),StoryBook.current(dates),viewers);
        }, () -> { if (ticket==request) setText("暂时无法读取剧情时间"); });
    }

    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        if (w!=oldw && !fullLabel.isEmpty()) fitLabel(w);
    }

    private void fitLabel(int width) {
        int space=width-getCompoundPaddingLeft()-getCompoundPaddingRight();
        String text=fullLabel;
        if (!secondLine.isEmpty() && space>0 && getPaint().measureText(text)>space) {
            String separator="  ·  ";
            int at=text.lastIndexOf(separator+secondLine);
            if (at>0) text=text.substring(0,at)+"\n"+text.substring(at+separator.length());
        }
        if (!text.contentEquals(getText())) setText(text);
    }

    private void show(StoryDay.Moment now,JSONObject state,List<String> viewers) {
        PlotView view=PlotStore.view(prefs,archive,rows,viewers,"",rows.size(),now);
        if (view!=null) {
            view.apply(state);
            int n=view.dueCount();
            if (n>0) plots.setText("剧情簿 · "+n+" 到期");
        }
        StringBuilder label=new StringBuilder();
        for (String part : new String[]{now.day,now.displayTime(),state.optString("所在地点"),state.optString("环境与天气")}) {
            if (part.isEmpty()) continue;
            if (label.length()>0) label.append("  ·  ");
            label.append(DiaryMemory.excerpt(part,24).replace('\n',' '));
        }
        if (label.length()==0) label.append("点按设置剧情时间与地点");
        if (!now.warning.isEmpty()) label.insert(0,"⚠ "+now.warning+"，点按修正\n");
        fullLabel=label.toString();
        String place=state.optString("所在地点"), weather=state.optString("环境与天气");
        secondLine=now.warning.isEmpty()?DiaryMemory.excerpt(place.isEmpty()?weather:place,24).replace('\n',' '):"";
        fitLabel(getWidth());
        setVisibility(VISIBLE);
    }
}
