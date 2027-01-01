package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.*;
import org.json.JSONObject;
import java.util.Collection;
import java.util.List;

public final class RoleDialog {
    public interface Save { void update(JSONObject value); }

    private static EditText field(LinearLayout box, String label, String value, int limit) {
        TextView title = new TextView(box.getContext());
        title.setText(label);
        box.addView(title);
        EditText text = new EditText(box.getContext());
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        text.setContentDescription(label);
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

    public static void show(ChatControls.Dialogs dialogs, String name, JSONObject base, RoleState state, List<JSONObject> log, Save save) {
        show(dialogs, name, base, state, null, null, new PersonaGrowth(base,log,log.size(),name,""), save);
    }

    public static void showGroup(ChatControls.Dialogs dialogs, String name, String uid, JSONObject base,
                                 List<JSONObject> log, Collection<String> all, Save save) {
        show(dialogs, name, base, GroupRelations.personal(base, log, name, uid),
                GroupRelations.shared(base, log, name, uid, all), all, new PersonaGrowth(base,log,log.size(),name,uid), save);
    }

    private static void show(ChatControls.Dialogs dialogs, String name, JSONObject base, RoleState state,
                             RoleState common, Collection<String> all, PersonaGrowth growth, Save save) {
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
        help.setText("根据已回复的对话在本机估算。情绪可随剧情时间回落，失约等矛盾仍需处理。"
                + (common == null ? "" : "这里包含本人私聊。群聊只使用共同可见的依据。手动改动的项目对两处生效。"));
        box.addView(help);
        Button history = new Button(ctx);
        history.setText("查看近期变化");
        history.setOnClickListener(v -> dialogs.create().setTitle("最近 8 次变化")
                .setMessage(state.history().isEmpty() ? "本次对话暂无记录。" : state.history())
                .setPositiveButton("关闭", null).show());
        box.addView(history);
        CheckBox enable = new CheckBox(ctx);
        enable.setText("聊天时使用关系与情绪");
        enable.setChecked(state.enabled);
        box.addView(enable);
        CheckBox lock = new CheckBox(ctx);
        lock.setText("锁定当前状态，不随对话变化");
        lock.setChecked(state.locked);
        box.addView(lock);
        GrowthPanel.add(box,dialogs,growth,enable,lock);
        CheckBox hide = new CheckBox(ctx);
        hide.setText("隐藏关系数值");
        hide.setChecked(state.hideScores);
        box.addView(hide);
        TextView summary = new TextView(ctx);
        summary.setText("好感 · " + RoleState.level(state.affection) + "    熟悉 · " + RoleState.level(state.familiarity)
                + "\n矛盾 · " + RoleState.tensionLevel(state.tension)
                + "\n信任 · " + RoleState.level(state.trust) + "    亲近 · " + RoleState.level(state.closeness)
                + "\n安心 · " + RoleState.level(state.safety) + "    默契 · " + RoleState.level(state.rapport));
        box.addView(summary);
        LinearLayout scores = new LinearLayout(ctx);
        scores.setOrientation(LinearLayout.VERTICAL);
        box.addView(scores);
        TextView scale = new TextView(ctx);
        scale.setText("范围 0–100。矛盾从 0 开始，其余以 50 为人设基准。");
        scores.addView(scale);
        EditText affection = field(scores, "好感程度", String.valueOf(state.affection), 3);
        EditText familiarity = field(scores, "熟悉程度", String.valueOf(state.familiarity), 3);
        EditText tension = field(scores, "矛盾程度", String.valueOf(state.tension), 3);
        EditText trust = field(scores, "信任程度", String.valueOf(state.trust), 3);
        EditText closeness = field(scores, "亲近程度", String.valueOf(state.closeness), 3);
        EditText safety = field(scores, "相处安全感", String.valueOf(state.safety), 3);
        EditText rapport = field(scores, "合作默契", String.valueOf(state.rapport), 3);
        for (EditText item : new EditText[]{affection, familiarity, tension, trust, closeness, safety, rapport})
            item.setInputType(InputType.TYPE_CLASS_NUMBER);
        Runnable visibility = () -> {
            scores.setVisibility(hide.isChecked() ? LinearLayout.GONE : LinearLayout.VISIBLE);
            summary.setVisibility(hide.isChecked() ? LinearLayout.VISIBLE : LinearLayout.GONE);
        };
        visibility.run();
        hide.setOnCheckedChangeListener((button, checked) -> visibility.run());
        TextView speedLabel = new TextView(ctx);
        speedLabel.setText("反应速度 · 调整后从下一轮生效" + (state.autoSpeed ? "（当前为"+RoleState.SPEEDS[state.speed]+"）" : ""));
        box.addView(speedLabel);
        Spinner speed = new Spinner(ctx);
        speed.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, RoleState.SPEEDS));
        speed.setSelection(state.autoSpeed ? 3 : state.speed);
        box.addView(speed);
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
                        .setMessage("清除已确认的成长，从下一轮重新积累。原人设、聊天和日记保留。")
                        .setNegativeButton("取消", null).setPositiveButton("重置", (x, y) -> {
                            RoleState reset = RoleState.readDefault();
                            reset.turns = state.turns;
                            save.update(reset.snapshot());
                        }).show()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int a = number(trust), b = number(closeness), c = number(safety), e = number(rapport);
            int liking = number(affection), familiarityScore = number(familiarity), tensionScore = number(tension);
            if (a < 0 || b < 0 || c < 0 || e < 0 || liking < 0 || familiarityScore < 0 || tensionScore < 0) { hide.setChecked(false); return; }
            state.affection = liking;
            state.familiarity = familiarityScore;
            state.tension = tensionScore;
            state.trust = a;
            state.closeness = b;
            state.safety = c;
            state.rapport = e;
            state.hideScores = hide.isChecked();
            state.autoSpeed = speed.getSelectedItemPosition()==3;
            if (!state.autoSpeed) state.speed = speed.getSelectedItemPosition();
            state.mood = mood.getText().toString().trim();
            state.conflict = conflict.getText().toString().trim();
            state.impression = impression.getText().toString().trim();
            state.avoid = avoid.getText().toString().trim();
            state.enabled = enable.isChecked();
            state.locked = lock.isChecked();
            state.length = length.getSelectedItemPosition();
            boolean adjusted = RoleState.adjusted(state.snapshot(), before);
            JSONObject changed = state.changes(base, before);
            if (common != null && adjusted) GroupRelations.correct(changed, before, common, all);
            growth.save(changed);
            save.update(changed);
            dialog.dismiss();
        });
    }
}
