package com.cos.common;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Hide only toolbar actions. Recipient indicators, stop, story clock and app lock stay intact. */
public final class FocusBar {
    public static final String KEY="compactToolbar";
    private FocusBar() {}

    public static void attach(LinearLayout root,View bar,TextView title,SharedPreferences prefs,int color) {
        if (!prefs.getBoolean(KEY,false)) return;
        TextView exit=new TextView(root.getContext());
        exit.setGravity(Gravity.CENTER);
        exit.setTextSize(13);
        exit.setTextColor(color);
        exit.setMinHeight(Math.round(40*root.getResources().getDisplayMetrics().density));
        exit.setSingleLine(true);
        exit.setEllipsize(android.text.TextUtils.TruncateAt.END);
        Runnable refresh=() -> exit.setText("展开工具栏  ·  "+title.getText());
        title.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) { refresh.run(); }
            public void afterTextChanged(android.text.Editable e) {}
        });
        refresh.run();
        bar.setVisibility(View.GONE);
        root.addView(exit,-1,-2);
        exit.setOnClickListener(v -> {
            bar.setVisibility(View.VISIBLE);
            exit.setVisibility(View.GONE);
            prefs.edit().putBoolean(KEY,false).apply();
        });
    }

    public static CheckBox setting(LinearLayout box,SharedPreferences prefs,int color) {
        CheckBox option=new CheckBox(box.getContext());
        option.setText("沉浸模式 · 收起顶部工具栏，点标题退出");
        option.setTextColor(color);
        option.setChecked(prefs.getBoolean(KEY,false));
        box.addView(option);
        return option;
    }
}
