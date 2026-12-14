package com.cos.common;

import android.app.AlertDialog;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;
import java.util.List;

/** Find the exact bound message even with duplicate text, avatar wrappers and private labels. */
public final class ChatNavigator {
    private final ChatControls.Dialogs dialogs;
    private final List<JSONObject> messages;
    private final Runnable save;
    private final ScrollView scroll;
    private final LinearLayout actions;
    private AlertDialog results;
    private TextView highlighted;
    private CharSequence original;

    public ChatNavigator(ChatControls.Dialogs dialogs, List<JSONObject> messages, Runnable save,
                         ScrollView scroll, LinearLayout inputBar, TextView title, int color, Runnable latest) {
        this.dialogs = dialogs;
        this.messages = messages;
        this.save = save;
        this.scroll = scroll;
        Drawable icon = title.getContext().getDrawable(android.R.drawable.ic_menu_search).mutate();
        icon.setTint(color);
        icon.setBounds(0, 0, dp(20), dp(20));
        title.setCompoundDrawablesRelative(icon, null, null, null);
        title.setCompoundDrawablePadding(dp(5));
        title.setMinHeight(dp(40));
        title.setGravity(Gravity.CENTER_VERTICAL);
        actions = new LinearLayout(inputBar.getContext());
        actions.setVisibility(View.GONE);
        LinearLayout root = (LinearLayout) inputBar.getParent();
        root.addView(actions, root.indexOfChild(inputBar), new LinearLayout.LayoutParams(-1, -2));
        action("返回结果", color, () -> { if (results != null) results.show(); });
        action("回到最新", color, () -> { reset(); latest.run(); });
    }

    private int dp(int n) {
        return Math.round(n * scroll.getResources().getDisplayMetrics().density);
    }

    private void action(String title, int color, Runnable click) {
        TextView link = new TextView(actions.getContext());
        link.setText(title);
        link.setTextSize(14);
        link.setTextColor(color);
        link.setGravity(Gravity.CENTER);
        link.setOnClickListener(v -> click.run());
        actions.addView(link, new LinearLayout.LayoutParams(0, dp(44), 1f));
    }

    public void search(String player, String main, boolean group, boolean favoritesOnly) {
        reset();
        results = ChatSearch.show(dialogs, messages, player, main, group, favoritesOnly, this::jump);
    }

    public void bind(View row, JSONObject message, Runnable branch, ChatControls.Edit edit) {
        while (row instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) row;
            row = group.getChildAt(group.getChildCount() - 1);
        }
        TextView body = (TextView) row;
        body.setTag(message);
        marker(body, message);
        ChatControls.bind(body, dialogs, message, () -> toggle(body, message), branch, edit);
    }

    private void marker(TextView body, JSONObject message) {
        Drawable star = null;
        if (message.optBoolean("favorite")) {
            star = body.getContext().getDrawable(android.R.drawable.star_big_on).mutate();
            star.setTint(body.getCurrentTextColor());
            star.setBounds(0, 0, dp(16), dp(16));
        }
        body.setCompoundDrawablePadding(star == null ? 0 : dp(5));
        body.setCompoundDrawablesRelative(star, null, null, null);
    }

    private void toggle(TextView body, JSONObject message) {
        if (!messages.contains(message)) return;
        boolean mark = !message.optBoolean("favorite");
        try {
            if (mark) message.put("favorite", true);
            else message.remove("favorite");
            save.run();
            marker(body, message);
            Toast.makeText(body.getContext(), mark ? "已收藏，长按聊天标题查看" : "已取消收藏",
                    Toast.LENGTH_SHORT).show();
        } catch (JSONException invalid) {
            Toast.makeText(body.getContext(), "收藏失败", Toast.LENGTH_SHORT).show();
        }
    }

    private void jump(JSONObject message, int offset, int length) {
        clearHighlight();
        TextView target = scroll.findViewWithTag(message);
        if (target == null || results == null) return;
        highlighted = target;
        original = target.getText();
        SpannableString copy = new SpannableString(original);
        int start = Math.min(offset, copy.length());
        int end = length == 0 ? copy.length() : Math.min(start + length, copy.length());
        if (end > start) copy.setSpan(new BackgroundColorSpan(0x72FFBD32), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        target.setText(copy);
        actions.setVisibility(View.VISIBLE);
        // Wait for the keyboard and the result controls to resize the viewport.
        scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if (highlighted != target || target.getLayout() == null) return true;
                Rect rect = new Rect();
                target.getDrawingRect(rect);
                scroll.offsetDescendantRectToMyCoords(target, rect);
                Layout layout = target.getLayout();
                int top = rect.top + target.getTotalPaddingTop() + layout.getLineTop(layout.getLineForOffset(start));
                scroll.scrollTo(0, top - scroll.getHeight() / 3);
                return true;
            }
        });
    }

    private void clearHighlight() {
        if (highlighted != null) highlighted.setText(original);
        highlighted = null;
        original = null;
    }

    public boolean active() { return highlighted != null; }

    public void reset() {
        clearHighlight();
        actions.setVisibility(View.GONE);
        if (results != null) results.dismiss();
        results = null;
    }
}
