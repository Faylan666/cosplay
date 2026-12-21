package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Map;

public final class ChatAppearance {
    private static final int[] SIZES = {15, 17, 19, 22, 13};
    private static final int[] GAPS = {2, 5, 8, 0};
    private static final Typeface[] FACES = {Typeface.DEFAULT, Typeface.SERIF, Typeface.MONOSPACE};
    private final Activity activity;
    private final SharedPreferences prefs;
    private final ChatPhotos photos;
    private final ImageView wall;
    private final Runnable redraw;
    private final View[] headers;
    private final TextView exit;
    private final int foreground, background;
    private final int normalFlags;
    private CheckBox avatarToggle;
    private int primary, card, mineText, narrationText;
    private ChatBubble bubbles;
    private GlassTheme glass;
    private android.graphics.Bitmap wallpaper;

    public void theme(GlassTheme theme) {
        if (theme.active()) {
            glass = theme;
            wall.setVisibility(View.GONE);
            applyMode();
        }
    }

    public ChatAppearance(Activity activity, Bundle state, ScrollView scroll, LinearLayout inputBar,
                          int foreground, int background, Runnable redraw, View... headers) {
        this.activity = activity;
        this.redraw = redraw;
        this.headers = headers;
        this.foreground = foreground;
        this.background = background;
        prefs = activity.getSharedPreferences("chatAppearance", Activity.MODE_PRIVATE);
        photos = new ChatPhotos(activity, state);
        LinearLayout root = (LinearLayout) scroll.getParent();
        int index = root.indexOfChild(scroll);
        FrameLayout page = new FrameLayout(activity);
        root.removeView(scroll);
        root.addView(page, index, scroll.getLayoutParams());
        wall = new ImageView(activity) {
            @Override public void setImageBitmap(android.graphics.Bitmap bitmap) {
                wallpaper = bitmap;
                if (glass == null) super.setImageBitmap(bitmap);
                else glass.wallpaper(bitmap, getAlpha());
            }
        };
        wall.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wall.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.addView(wall, -1, -1);
        page.addView(scroll, -1, -1);
        exit = new TextView(activity);
        exit.setText("退出");
        exit.setContentDescription("退出沉浸模式");
        exit.setGravity(Gravity.CENTER);
        exit.setTextColor(foreground);
        exit.setOnClickListener(v -> leave());
        inputBar.addView(exit, 0, new LinearLayout.LayoutParams(dp(48), dp(48)));
        normalFlags = activity.getWindow().getDecorView().getSystemUiVisibility();
        applyMode();
    }

    private int dp(int n) {
        return Math.round(n * activity.getResources().getDisplayMetrics().density);
    }

    private void applyMode() {
        boolean focus = prefs.getBoolean("focus", false);
        for (View header : headers) header.setVisibility(focus ? View.GONE : View.VISIBLE);
        exit.setVisibility(focus ? View.VISIBLE : View.GONE);
        activity.getWindow().getDecorView().setSystemUiVisibility(focus
                ? normalFlags | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                : normalFlags);
        wall.setAlpha(new float[]{0.24f, 0.40f, 0.12f}[prefs.getInt("strength", 0)]);
        if (glass != null) glass.wallpaper(wallpaper, wall.getAlpha());
    }

    public boolean leave() {
        if (!prefs.getBoolean("focus", false)) return false;
        prefs.edit().putBoolean("focus", false).apply();
        applyMode();
        return true;
    }

    public void select(String archive) {
        photos.select(archive);
        photos.bind(ChatPhotos.WALL, wall);
    }

    public void delete(String archive) { photos.delete(archive); }
    public void removeMember(String uid) { photos.clear("member-" + uid); }
    public void save(Bundle state) { photos.save(state); }
    public boolean result(int request, int result, Intent data) {
        return photos.result(request, result, data, () -> {
            if (avatarToggle != null) avatarToggle.setChecked(true);
            if (!avatars()) {
                prefs.edit().putBoolean("avatars", true).apply();
                redraw.run();
            }
        });
    }

    public void style(TextView text, int offset) {
        style(text, offset, prefs.getInt("size", 0), prefs.getInt("gap", 0), prefs.getInt("face", 0));
    }

    private void style(TextView text, int offset, int size, int gap, int face) {
        text.setTextSize(SIZES[size] + offset);
        text.setTypeface(FACES[face]);
        text.setLineSpacing(dp(GAPS[gap]), 1f);
    }

    public void bubbleDefaults(int primary, int card, int mineText, int narrationText) {
        this.primary = primary;
        this.card = card;
        this.mineText = mineText;
        this.narrationText = narrationText;
        loadBubbles();
    }

    private void loadBubbles() {
        bubbles = palette(prefs.getInt("tint", 0), prefs.getInt("opacity", 0), prefs.getInt("actions", 0));
    }

    private ChatBubble palette(int tint, int opacity, int actions) {
        return new ChatBubble(primary, card, mineText, foreground, narrationText, tint, opacity, actions == 1);
    }

    private GradientDrawable rounded(int color, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(14));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    public void bubble(TextView view, String content, boolean mine, int stroke) {
        style(view, 0);
        drawBubble(view, content, mine, stroke, bubbles);
    }

    private void drawBubble(TextView view, String content, boolean mine, int stroke, ChatBubble colors) {
        view.setTextColor(mine ? colors.playerInk : colors.roleInk);
        int fill = mine ? colors.playerFill : colors.roleFill;
        if (glass == null) view.setBackground(rounded(fill, stroke));
        else {
            boolean original = mine && fill == primary;
            GradientDrawable surface = glass.finish(fill,19,original);
            float r = dp(19), small = dp(7);
            surface.setCornerRadii(mine ? new float[]{r,r,r,r,small,small,r,r}
                    : new float[]{r,r,r,r,r,r,small,small});
            if (stroke == glass.accent) surface.setStroke(dp(1),GlassTheme.alpha(glass.accent,72));
            view.setBackground(surface);
            view.setElevation(dp(1));
        }
        view.setText(colors.display(content));
    }

    public void stream(TextView view, String content) {
        view.setText(bubbles.display(content));
    }

    public void narrator(TextView view, String content, int offset) {
        style(view, offset);
        view.setText(content);
        drawNarrator(view, bubbles);
    }

    private void drawNarrator(TextView view, ChatBubble colors) {
        view.setTextColor(colors.narrationInk);
        if (glass != null) view.setBackground(glass.pill(GlassTheme.alpha(glass.card,155),16));
        else view.setBackground(colors.actionInk == 0 ? null : rounded(colors.roleFill, 0));
    }

    private TextView sample(LinearLayout box, int gravity) {
        TextView text = new TextView(box.getContext());
        text.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = gravity;
        lp.bottomMargin = dp(4);
        box.addView(text, lp);
        return text;
    }

    public boolean avatars() { return prefs.getBoolean("avatars", false); }

    public void decorate(LinearLayout container, View message, boolean mine, String key, String name) {
        FrameLayout badge = new FrameLayout(activity);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(background);
        badge.setBackground(circle);
        badge.setClipToOutline(true);
        TextView initial = new TextView(activity);
        initial.setGravity(Gravity.CENTER);
        initial.setTextSize(14);
        initial.setTextColor(foreground);
        initial.setText(initial(name, mine));
        badge.addView(initial, -1, -1);
        if (key != null) {
            ImageView avatar = new ImageView(activity);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            badge.addView(avatar, -1, -1);
            photos.bind(key, avatar);
        }
        // Keep the original bubble tree intact for editing and streaming.
        LinearLayout row = new LinearLayout(activity);
        container.removeView(message);
        row.addView(message, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
        lp.topMargin = dp(4);
        if (mine) lp.setMarginStart(dp(6)); else lp.setMarginEnd(dp(6));
        row.addView(badge, mine ? 1 : 0, lp);
        container.addView(row, -1, -2);
    }

    /** The adapter keeps the original action indices. Only the current archive owns bound images. */
    public AlertDialog.Builder profiles(AlertDialog.Builder dialog, String[] labels, String[] names,
                                        String[] keys, android.content.DialogInterface.OnClickListener open) {
        if (glass == null) return dialog.setItems(labels,open);
        ArrayAdapter<String> rows = new ArrayAdapter<String>(dialog.getContext(),android.R.layout.simple_list_item_1,labels) {
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                if (position >= names.length) {
                    TextView action = (TextView)super.getView(position,null,parent);
                    action.setTextColor(glass.accent);
                    action.setTextSize(15);
                    return action;
                }
                LinearLayout row = new LinearLayout(getContext());
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(new android.graphics.drawable.InsetDrawable(
                        glass.finish(glass.card,18,false),0,dp(3),0,dp(3)));
                row.setPadding(dp(17),dp(13),dp(17),dp(13));
                FrameLayout badge = new FrameLayout(getContext());
                badge.setBackground(glass.pill(GlassTheme.blend(glass.card,glass.accent,.16f),24));
                badge.setClipToOutline(true);
                TextView initial = new TextView(getContext());
                initial.setText(initial(names[position],false));
                initial.setTextColor(glass.accent);
                initial.setGravity(Gravity.CENTER);
                badge.addView(initial,-1,-1);
                if (keys[position] != null && avatars()) {
                    ImageView photo = new ImageView(getContext());
                    photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    photos.bind(keys[position],photo);
                    badge.addView(photo,-1,-1);
                }
                row.addView(badge,dp(40),dp(40));
                TextView label = new TextView(getContext());
                label.setText(labels[position]);
                label.setTextSize(15);
                label.setTextColor(glass.ink);
                label.setPadding(dp(10),0,0,0);
                label.setMaxLines(2);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                return row;
            }
        };
        return dialog.setAdapter(rows,open);
    }

    public static boolean matches(org.json.JSONObject message, String uid, String name) {
        if (message.has("privateTo")) return uid.equals(message.optString("privateTo"));
        if (message.has("speakerId")) return uid.equals(message.optString("speakerId"));
        if (!name.equals(message.optString("name"))) return false;
        return SceneAccess.visible(message, java.util.Collections.singleton(uid), "");
    }

    static String initial(String name, boolean mine) {
        String label = name == null ? "" : name.trim();
        return label.isEmpty() ? (mine ? "我" : "角") : label.substring(0, label.offsetByCodePoints(0, 1));
    }

    private Button button(LinearLayout box, String title) {
        Button button = new Button(box.getContext());
        button.setText(title);
        box.addView(button, -1, -2);
        return button;
    }

    public void show(ChatControls.Dialogs dialogs, Map<String, String> members) {
        AlertDialog.Builder dialog = dialogs.create();
        ScrollView scroll = new ScrollView(dialog.getContext());
        LinearLayout box = new LinearLayout(scroll.getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(8));
        scroll.addView(box);
        TextView narration = sample(box, Gravity.CENTER_HORIZONTAL);
        narration.setText("雨停了。");
        TextView preview = sample(box, Gravity.START);
        TextView player = sample(box, Gravity.END);
        String[] keys = {"size", "face", "gap", "strength", "tint", "opacity", "actions"};
        String[] labels = {"字号", "字体", "行距", "背景浓度", "气泡配色", "气泡不透明度", "动作与旁白"};
        String[][] options = {{"15", "17", "19", "22", "13"}, {"系统", "衬线", "等宽"},
                {"标准", "宽松", "加宽", "紧凑"}, {"标准", "清晰", "淡雅"},
                {"默认", "松绿", "雾蓝", "暮紫", "杏橙"}, {"100%", "90%", "80%"},
                {"默认", "括号动作与旁白分色"}};
        int[] values = new int[keys.length];
        Button[] buttons = new Button[keys.length];
        Runnable refresh = () -> {
            ChatBubble colors = palette(values[4], values[5], values[6]);
            style(narration, -2, values[0], values[2], values[1]);
            drawNarrator(narration, colors);
            style(preview, 0, values[0], values[2], values[1]);
            drawBubble(preview, "（推开窗）出去走走吗？", false, 0, colors);
            style(player, 0, values[0], values[2], values[1]);
            drawBubble(player, "好啊，等我拿件外套。", true, 0, colors);
            for (int i = 0; i < keys.length; i++)
                buttons[i].setText(labels[i] + "  ·  " + options[i][values[i]] + "   ▾");
        };
        for (int i = 0; i < keys.length; i++) {
            int index = i;
            values[i] = prefs.getInt(keys[i], 0);
            buttons[i] = button(box, "");
            buttons[i].setOnClickListener(v -> dialogs.create().setTitle(labels[index])
                    .setSingleChoiceItems(options[index], values[index], (d, choice) -> {
                        values[index] = choice;
                        refresh.run();
                        d.dismiss();
                    }).show());
        }
        refresh.run();
        CheckBox show = new CheckBox(box.getContext());
        show.setText("显示头像");
        show.setChecked(avatars());
        box.addView(show);
        avatarToggle = show;
        CheckBox focus = new CheckBox(box.getContext());
        focus.setText("沉浸模式（点输入框旁的「退出」恢复）");
        focus.setChecked(prefs.getBoolean("focus", false));
        box.addView(focus);
        TextView tip = new TextView(box.getContext());
        tip.setText("排版、配色和开关在本应用内通用。半透明或分色时，气泡会自动调整明暗。下方图片仅用于当前存档，选择或移除后立即生效。");
        tip.setPadding(0, dp(12), 0, dp(6));
        box.addView(tip);
        imageButton(box, dialogs, "聊天背景", ChatPhotos.WALL);
        imageButton(box, dialogs, "我的头像", "player");
        for (Map.Entry<String, String> entry : members.entrySet())
            imageButton(box, dialogs, entry.getValue() + "的头像", entry.getKey());
        dialog.setOnDismissListener(d -> avatarToggle = null).setView(scroll).setTitle("聊天外观").setPositiveButton("应用", (d, which) -> {
            SharedPreferences.Editor edit = prefs.edit();
            for (int i = 0; i < keys.length; i++) edit.putInt(keys[i], values[i]);
            edit.putBoolean("avatars", show.isChecked()).putBoolean("focus", focus.isChecked()).apply();
            loadBubbles();
            applyMode();
            redraw.run();
        }).setNegativeButton("关闭", null).setNeutralButton("恢复默认排版", (d, which) -> {
            prefs.edit().clear().apply();
            loadBubbles();
            applyMode();
            redraw.run();
        }).show();
    }

    private void imageButton(LinearLayout box, ChatControls.Dialogs dialogs, String title, String key) {
        button(box, title).setOnClickListener(v -> dialogs.create().setTitle(title)
                .setItems(new String[]{"选择图片", "移除图片"}, (d, which) -> {
                    if (which == 0) photos.pick(key);
                    else photos.clear(key);
                }).show());
    }
}
