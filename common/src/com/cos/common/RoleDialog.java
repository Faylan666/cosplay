package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.*;
import org.json.JSONObject;

public final class RoleDialog {
    public interface Save { void update(JSONObject value); }

    private static EditText field(LinearLayout box, String label, String value, int limit) {
        TextView title = new TextView(box.getContext());
        title.setText(label);
        box.addView(title);
        EditText text = new EditText(box.getContext());
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        text.setText(value);
        box.addView(text);
        return text;
    }

    private static int number(EditText text) {
        try {
            int value = Integer.parseInt(text.getText().toString());
            if (value >= 0 && value <= 100) return value;
        } catch (NumberFormatException ignored) { }
        text.setError("请输入 0 到 100 的整数");
        text.requestFocus();
        return -1;
    }

    public static void show(ChatControls.Dialogs dialogs, String name, JSONObject base, RoleState state, Save save) {
        JSONObject before = state.snapshot();
        AlertDialog.Builder builder = dialogs.create();
        Context ctx = builder.getContext();
        ScrollView scroll = new ScrollView(ctx);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(ctx.getResources().getDisplayMetrics().density * 18);
        box.setPadding(pad, pad / 2, pad, pad);
        scroll.addView(box);
        TextView help = new TextView(ctx);
        help.setText("根据已回复的对话在本机估算。50 表示沿用人设，数值只影响语气。保存修正后，从下一轮继续变化。"
                + (state.reason.isEmpty() ? "" : "\n最近依据：" + state.reason));
        box.addView(help);
        CheckBox enable = new CheckBox(ctx);
        enable.setText("聊天时使用关系与情绪");
        enable.setChecked(state.enabled);
        box.addView(enable);
        CheckBox lock = new CheckBox(ctx);
        lock.setText("锁定当前状态，不随对话变化");
        lock.setChecked(state.locked);
        box.addView(lock);
        EditText trust = field(box, "信任程度（0–100）", String.valueOf(state.trust), 3);
        EditText closeness = field(box, "亲近程度（0–100）", String.valueOf(state.closeness), 3);
        trust.setInputType(InputType.TYPE_CLASS_NUMBER);
        closeness.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText mood = field(box, "当前情绪", state.mood, 40);
        EditText conflict = field(box, "尚未解决的矛盾", state.conflict, 120);
        EditText impression = field(box, "对玩家的印象", state.impression, 120);
        EditText avoid = field(box, "尽量避免的词语或动作（用逗号分隔）", state.avoid, 150);
        TextView title = new TextView(ctx);
        title.setText("回复长度");
        box.addView(title);
        Spinner length = new Spinner(ctx);
        length.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, RoleState.LENGTHS));
        length.setSelection(state.length);
        box.addView(length);
        AlertDialog dialog = builder.setTitle(name + " · 关系与表达").setView(scroll)
                .setPositiveButton("保存", null).setNegativeButton("取消", null)
                .setNeutralButton("重置", (d, w) -> dialogs.create().setTitle("重置关系和表达偏好？")
                        .setMessage("从下一轮重新积累。聊天和日记保留。")
                        .setNegativeButton("取消", null).setPositiveButton("重置", (x, y) -> {
                            RoleState reset = RoleState.readDefault();
                            reset.turns = state.turns;
                            save.update(reset.snapshot());
                        }).show()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int a = number(trust), b = number(closeness);
            if (a < 0 || b < 0) return;
            state.trust = a;
            state.closeness = b;
            state.mood = mood.getText().toString().trim();
            state.conflict = conflict.getText().toString().trim();
            state.impression = impression.getText().toString().trim();
            state.avoid = avoid.getText().toString().trim();
            state.enabled = enable.isChecked();
            state.locked = lock.isChecked();
            state.length = length.getSelectedItemPosition();
            save.update(state.changes(base, before));
            dialog.dismiss();
        });
    }
}
