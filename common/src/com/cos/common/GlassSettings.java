package com.cos.common;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;

/** Preview choices locally. Persist them together with the rest of the settings. */
public final class GlassSettings {
    private final GlassTheme theme;
    private int mode, color;
    private final Button style, palette;
    private final TextView hint;
    private final ChatControls.Dialogs dialogs;

    public GlassSettings(GlassTheme theme, LinearLayout parent, ChatControls.Dialogs dialogs) {
        this.theme = theme;
        this.dialogs = dialogs;
        mode = theme.mode;
        color = theme.color;
        style = new Button(parent.getContext());
        palette = new Button(parent.getContext());
        hint = new TextView(parent.getContext());
        hint.setTextSize(13);
        hint.setTextColor(theme.active() ? theme.muted : theme.ink);
        hint.setPadding(theme.dp(6),theme.dp(4),theme.dp(6),theme.dp(8));
        parent.addView(style,-1,-2);
        parent.addView(palette,-1,-2);
        parent.addView(hint,-1,-2);
        style.setOnClickListener(v -> choose(true));
        palette.setOnClickListener(v -> choose(false));
        preview();
    }

    private void choose(boolean styles) {
        dialogs.create().setTitle(styles ? "界面风格" : "主题色")
                .setSingleChoiceItems(styles ? GlassTheme.STYLES : GlassTheme.COLORS,
                        styles ? mode : color, (d, i) -> {
                            if (styles) mode = i; else color = i;
                            preview();
                            d.dismiss();
                        }).show();
    }

    private void preview() {
        GlassTheme sample = new GlassTheme(style.getContext(), theme.dark, mode, color);
        style.setText("界面风格  ·  " + GlassTheme.STYLES[mode] + "   ▾");
        palette.setVisibility(sample.active() ? View.VISIBLE : View.GONE);
        palette.setText("主题色  ·  " + GlassTheme.COLORS[color] + "   ▾");
        GradientDrawable dot = sample.pill(sample.accent,10);
        dot.setBounds(0,0,sample.dp(16),sample.dp(16));
        palette.setCompoundDrawablesRelative(dot,null,null,null);
        hint.setText(new String[]{"根据聊天背景的明暗自动调整玻璃浓度。","更通透的玻璃，带有高光和轻微放大效果。",
                "加深磨砂效果，减少背景对阅读的干扰。","保留原版配色、文字导航和实色界面。"}[mode]);
    }

    public boolean changed() { return mode != theme.mode || color != theme.color; }

    public SharedPreferences.Editor save(SharedPreferences.Editor edit) {
        return edit.putInt("glassMode",mode).putInt("themeColor",color);
    }

    public static LinearLayout section(GlassTheme theme, LinearLayout page, String label) {
        if (!theme.active()) return page;
        LinearLayout card = new LinearLayout(page.getContext());
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(theme.finish(theme.card,19,false));
        int p = theme.dp(12);
        card.setPadding(p,p,p,p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin = p;
        page.addView(card,lp);
        TextView heading = new TextView(page.getContext());
        heading.setText(label);
        heading.setTextColor(theme.accent);
        heading.setTextSize(14);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setPadding(theme.dp(3),0,0,theme.dp(6));
        card.addView(heading);
        return card;
    }
}
