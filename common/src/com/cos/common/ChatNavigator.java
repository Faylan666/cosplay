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
    private static final int PAGE = PagedChat.PAGE;
    public interface RenderPage { void draw(int from, int end); }
    public interface Save { void changed(JSONObject message) throws JSONException; }
    public interface Busy { boolean sending(); }

    private final LinearLayout container;
    private final RenderPage render;
    private final Busy busy;
    private final int accent;
    private int first;
    private boolean atEnd, bottomPending;
    private final ChatControls.Dialogs dialogs;
    private final List<JSONObject> messages;
    private final Save save;
    private final ScrollView scroll;
    private final LinearLayout actions;
    private AlertDialog results;
    private TextView highlighted;
    private CharSequence original;

    public ChatNavigator(ChatControls.Dialogs dialogs, List<JSONObject> messages, Save save,
                         ScrollView scroll, LinearLayout inputBar, TextView title, int color,
                         LinearLayout container, RenderPage render, Busy busy) {
        this.container = container;
        this.render = render;
        this.busy = busy;
        this.accent = color;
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
        action("回到最新", color, this::latest);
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

    // Keep the original message objects in the archive. Only materialize one window of views.
    public void showLatestPage() {
        showPage(messages.size() - PAGE);
        scrollToBottom();
    }

    public void latest() {
        reset();
        if (!atEnd) showLatestPage();
        else scrollToBottom();
    }

    // Small appends stay cheap. Periodically trim the oldest views, even on very long sessions.
    public boolean needsRefresh(int extra) {
        return !atEnd || messages.size() - first + extra > PAGE + PAGE / 2;
    }

    // A half-page move keeps up to 30 existing bubbles. Only the synchronous
    // redraw may reattach them, and only for the identical bound message.
    private final java.util.Map<JSONObject,View> overlap=new java.util.IdentityHashMap<>();

    public boolean reattach(JSONObject message) {
        View view=overlap.remove(message);
        if (view==null || view.getParent()!=null) return false;
        container.addView(view);
        return true;
    }

    private void showPage(int requested) { showPage(requested,false); }

    private void showPage(int requested,boolean paging) {
        clearHighlight();
        first = Math.max(0, Math.min(requested, messages.size() - PAGE));
        int end = Math.min(messages.size(), first + PAGE);
        atEnd = end == messages.size();
        if (messages instanceof PagedChat) ((PagedChat)messages).bindWindow(first, end);
        if (paging) for (int i=0;i<container.getChildCount();i++) {
            View root=container.getChildAt(i);
            JSONObject bound=boundMessage(root);
            if (bound!=null) overlap.put(bound,root);
        }
        try {
            container.removeAllViews();
            if (first > 0) pageLink("查看更早消息", first, -PAGE / 2);
            render.draw(first,end);
            if (!atEnd) pageLink("查看后续消息",end-1,PAGE/2);
        } finally { overlap.clear(); }
    }

    private void pageLink(String label, int edge, int shift) {
        TextView link = new TextView(container.getContext());
        link.setText(label);
        link.setTextColor(accent);
        link.setGravity(Gravity.CENTER);
        link.setOnClickListener(v -> {
            if (busy.sending()) {
                Toast.makeText(v.getContext(), "请等回复结束再翻页", Toast.LENGTH_SHORT).show();
                return;
            }
            // Retain half the previous page and keep its shared edge at the same screen Y.
            JSONObject anchor = messages.get(edge);
            View before = scroll.findViewWithTag(anchor);
            int offset = before == null ? 0 : top(before) - scroll.getScrollY();
            showPage(first+shift,true);
            showActions();
            View after = scroll.findViewWithTag(anchor);
            if (after != null) beforeDraw(() -> {
                if (active() && after.isAttachedToWindow()) scroll.scrollTo(0, top(after) - offset);
            });
        });
        container.addView(link, -1, dp(48));
    }

    private int top(View target) {
        Rect rect = new Rect();
        target.getDrawingRect(rect);
        scroll.offsetDescendantRectToMyCoords(target, rect);
        return rect.top;
    }

    private void beforeDraw(Runnable task) {
        scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                task.run();
                return true;
            }
        });
        scroll.invalidate();
    }

    public void scrollToBottom() {
        if (bottomPending) return;
        bottomPending = true;
        beforeDraw(() -> {
            bottomPending = false;
            if (!active()) scroll.scrollTo(0, Math.max(0, container.getHeight() - scroll.getHeight()));
        });
    }

    private void showActions() {
        actions.getChildAt(0).setVisibility(results == null ? View.GONE : View.VISIBLE);
        actions.setVisibility(View.VISIBLE);
    }

    public void search(String player, String main, java.util.Map<String,String> members, boolean favoritesOnly) {
        boolean browsing = active();
        reset();
        if (browsing) showActions();
        results = ChatSearch.show(dialogs, messages, player, main, members, favoritesOnly, this::jump);
    }

    private ReplyReview review;
    private ChatControls.Record record;
    public void setRecord(ChatControls.Record record) { this.record=record; }
    public void setReview(ReplyReview review) { this.review = review; }

    // The avatar frame is added after binding and can be on either side.
    private static JSONObject boundMessage(View view) {
        if (view instanceof TextView && view.getTag() instanceof JSONObject)
            return (JSONObject)view.getTag();
        if (view instanceof ViewGroup) {
            ViewGroup parent=(ViewGroup)view;
            for (int i=0;i<parent.getChildCount();i++) {
                JSONObject message=boundMessage(parent.getChildAt(i));
                if (message!=null) return message;
            }
        }
        return null;
    }

    public void bind(View row, JSONObject message, Runnable branch, ChatControls.Edit edit) {
        while (row instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)row;
            row=group.getChildAt(group.getChildCount()-1);
        }
        TextView body=(TextView)row;
        fold(body);
        body.setTag(message);
        marker(body, message);
        ChatControls.bind(body, dialogs, message, () -> toggle(body, message), branch, edit, review, record);
    }

    static void fold(TextView body) {
        CharSequence full = body.getText();
        if (full.length() > 800) {
            int cut = Character.isLowSurrogate(full.charAt(450)) ? 449 : 450;
            CharSequence folded = new android.text.SpannableStringBuilder(full, 0, cut).append("…\n展开全文 ▾");
            body.setText(folded);
            body.setOnClickListener(v -> body.setText(body.length() == folded.length()
                    ? new android.text.SpannableStringBuilder(full).append("\n收起 ▴") : folded));
        }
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
            save.changed(message);
            marker(body, message);
            Toast.makeText(body.getContext(), mark ? "已收藏，长按聊天标题查看" : "已取消收藏",
                    Toast.LENGTH_SHORT).show();
        } catch (JSONException | RuntimeException invalid) {
            try {
                if (mark) message.remove("favorite");
                else message.put("favorite", true);
            } catch (JSONException ignored) {}
            Toast.makeText(body.getContext(), "收藏失败，请检查可用空间", Toast.LENGTH_SHORT).show();
        }
    }

    boolean excludeReplay(int index,boolean skip) {
        JSONObject row=messages.get(index);
        Object before=row.opt(PlotTrail.OMIT);
        try {
            row.put(PlotTrail.OMIT,skip?Boolean.TRUE:null);
            save.changed(row);
            return true;
        } catch (JSONException | RuntimeException bad) {
            StoryBook.put(row,PlotTrail.OMIT,before);
            Toast.makeText(scroll.getContext(),"保存失败，请检查可用空间",Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    void showSource(int index) {
        if (index < 0 || index >= messages.size()) return;
        reset();
        highlight(messages.get(index), 0, 0);
    }

    private void jump(JSONObject message, int offset, int length) {
        if (results != null) highlight(message, offset, length);
    }

    private void highlight(JSONObject message, int offset, int length) {
        clearHighlight();
        if (scroll.findViewWithTag(message) == null) {
            int index = messages.indexOf(message);
            if (index < 0) return;
            showPage(index - PAGE / 2);
        }
        TextView target = scroll.findViewWithTag(message);
        if (target == null) return;
        if (target.hasOnClickListeners() && target.getText().toString().endsWith("展开全文 ▾"))
            target.performClick();
        highlighted = target;
        original = target.getText();
        SpannableString copy = new SpannableString(original);
        int start = Math.min(offset, copy.length());
        int end = length == 0 ? copy.length() : Math.min(start + length, copy.length());
        if (end > start) copy.setSpan(new BackgroundColorSpan(0x72FFBD32), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        target.setText(copy);
        showActions();
        // Wait for the keyboard and the result controls to resize the viewport.
        beforeDraw(() -> {
            if (highlighted != target || target.getLayout() == null) return;
            Layout layout = target.getLayout();
            int line = layout.getLineTop(layout.getLineForOffset(start));
            scroll.scrollTo(0, top(target) + target.getTotalPaddingTop() + line - scroll.getHeight() / 3);
        });
    }

    private void clearHighlight() {
        if (highlighted != null) highlighted.setText(original);
        highlighted = null;
        original = null;
    }

    public boolean showingLatest() { return atEnd; }

    public boolean active() { return actions.getVisibility() == View.VISIBLE; }

    public void reset() {
        clearHighlight();
        actions.setVisibility(View.GONE);
        if (results != null) results.dismiss();
        results = null;
    }
}
