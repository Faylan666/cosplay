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
    private String archive;
    private int request;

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
        root.addView(this,LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT);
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
        if (("timeline_"+archive).equals(key)) refresh.run();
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
        setVisibility(GONE);
        if (!prefs.getBoolean(ENABLED,true)) return;
        StoryBook book=new StoryBook(prefs,id);
        StoryDay.Clock clock=new StoryDay.Clock(rows,viewers,"",book.timeline);
        StoryDay.Cursor live=clock.cursor();
        if (!rows.paged() || rows.size()-live.end<=PagedChat.PAGE) {
            show(clock.moment(rows.size()),book.current());
            return;
        }
        // Render and cast updates can fire together. Only start the latest cold read.
        post(() -> {
            if (ticket==request) warm(ticket,clock,book,viewers);
        });
    }

    private void warm(int ticket, StoryDay.Clock clock, StoryBook book, List<String> viewers) {
        StoryDay.Cursor live=clock.cursor();
        StoryDay.Cursor delta=live.checkpoint();
        rows.prepare(copy -> {
            StoryDay.Clock worker=new StoryDay.Clock(copy,viewers,"",book.timeline);
            worker.resume(delta);
            worker.moment(copy.size());
            if (copy.broken()) throw new IllegalStateException("聊天页读取失败");
        }, () -> {
            if (ticket!=request) return;
            live.publish(delta);
            show(clock.moment(rows.size()),book.current());
        }, () -> {});
    }

    private void show(StoryDay.Moment now,JSONObject state) {
        StringBuilder label=new StringBuilder();
        for (String part : new String[]{now.day,now.displayTime(),state.optString("所在地点"),state.optString("环境与天气")}) {
            if (part.isEmpty()) continue;
            if (label.length()>0) label.append("  ·  ");
            label.append(DiaryMemory.excerpt(part,24).replace('\n',' '));
        }
        if (label.length()==0) label.append("点按设置剧情时间与地点");
        if (!now.warning.isEmpty()) label.insert(0,"⚠ "+now.warning+"，点按修正\n");
        setText(label.toString());
        setVisibility(VISIBLE);
    }
}
