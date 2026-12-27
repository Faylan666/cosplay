package com.cos.common;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import org.json.JSONObject;

public final class ChatControls {
    private ChatControls() {}

    public interface Dialogs { AlertDialog.Builder create(); }
    public interface Record { void open(JSONObject message); }
    public interface Edit { void save(String text); }

    static void bind(TextView row, Dialogs dialogs, JSONObject message, Runnable favorite,
                     Runnable branch, Edit edit, ReplyReview review, Record record) {
        String content = message.optString("content");
        row.setOnLongClickListener(v -> {
            AlertDialog.Builder menu = dialogs.create();
            Context ctx = menu.getContext();
            String star = message.optBoolean("favorite") ? "取消收藏" : "收藏消息";
            java.util.List<String> items = new java.util.ArrayList<>(java.util.Arrays.asList(
                    "编辑消息", "复制全文", "选择文字", "从这里创建分支", star));
            int plotIndex = items.size();
            if (record != null) items.add("记入剧情簿");
            int reviewIndex = items.size();
            if (review != null && ReplyQuality.character(message)) items.add("检查 / 局部重写");
            menu.setItems(items.toArray(new String[0]), (dialog, which) -> {
                if (record!=null && which==plotIndex) { record.open(message); return; }
                if (which == reviewIndex && review != null) { review.open(message); return; }
                if (which == 4) { favorite.run(); return; }
                if (which == 3) { branch.run(); return; }
                if (which == 1) {
                    ClipboardManager cb = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                    cb.setPrimaryClip(ClipData.newPlainText("聊天消息", content));
                    return;
                }
                if (which == 2) {
                    TextView text = new TextView(ctx);
                    text.setText(content);
                    text.setTextIsSelectable(true);
                    text.setPadding(36, 24, 36, 24);
                    android.widget.ScrollView scroll = new android.widget.ScrollView(ctx);
                    scroll.addView(text);
                    dialogs.create().setView(scroll).setPositiveButton("关闭", null).show();
                    return;
                }
                EditText field = new EditText(ctx);
                field.setText(content);
                field.setSelection(content.length());
                field.setMaxLines(10);
                AlertDialog editor = dialogs.create().setTitle("编辑消息")
                        .setMessage("只修改这一条，后续消息和已有日记保持原样。")
                        .setView(field).setPositiveButton("保存", null).setNegativeButton("取消", null).show();
                editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                    String value = field.getText().toString().trim();
                    if (value.isEmpty()) { field.setError("消息不能为空"); return; }
                    if (!value.equals(content)) edit.save(value);
                    editor.dismiss();
                });
            }).show();
            return true;
        });
    }

    public static View choices(Context ctx, int color, int index, int count,
                               Runnable previous, Runnable next, Runnable generate) {
        LinearLayout row = new LinearLayout(ctx);
        row.setGravity(Gravity.CENTER);
        if (count > 1) {
            action(row, "‹", color, previous);
            TextView position = action(row, (index + 1) + " / " + count, color, next);
            float[] start = new float[1];
            position.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) start[0] = event.getX();
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    float dx = event.getX() - start[0];
                    if (Math.abs(dx) < v.getWidth() / 4f) v.performClick();
                    else if (dx < 0) next.run();
                    else previous.run();
                }
                return true;
            });
            action(row, "›", color, next);
        }
        if (count < ReplyChoices.LIMIT) action(row, "＋ 再生成", color, generate);
        return row;
    }

    private static TextView action(LinearLayout row, String label, int color, Runnable click) {
        TextView text = new TextView(row.getContext());
        int unit = Math.round(12 * row.getResources().getDisplayMetrics().density);
        text.setMinWidth(4 * unit);
        text.setMinHeight(4 * unit);
        text.setPadding(unit, 0, unit, 0);
        text.setGravity(Gravity.CENTER);
        text.setText(label);
        text.setTextColor(color);
        text.setOnClickListener(v -> click.run());
        row.addView(text);
        return text;
    }

    public static RadioGroup pace(LinearLayout box, int color, int mode) {
        RadioGroup options = new RadioGroup(box.getContext());
        String[] labels = {"被动 · 等我推动剧情", "自然 · 角色自由回应", "主动 · 角色主动引出事件"};
        TextView title = new TextView(box.getContext());
        title.setText("剧情推进（始终由你决定自己的行动）");
        title.setTextColor(color);
        box.addView(title);
        for (int i = 0; i < labels.length; i++) {
            RadioButton option = new RadioButton(box.getContext());
            option.setId(100 + i);
            option.setText(labels[i]);
            option.setTextColor(color);
            options.addView(option);
            if (i == mode) options.check(option.getId());
        }
        box.addView(options);
        return options;
    }
}
