package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.widget.*;
import java.util.*;
import org.json.JSONObject;
import static com.cos.common.StoryBook.*;
import static com.cos.common.WorldState.*;

/** All actions operate on the form. Only "保存状态" appends a confirmed timeline snapshot. */
final class WorldEditor {
    private final StoryBook book;
    private final ChatControls.Dialogs dialogs;
    private final List<JSONObject> log;
    private final Collection<String> members;
    private final EditText[] fields = new EditText[FIELDS.length];
    private final Context context;
    private final int pad;

    WorldEditor(StoryBook book, ChatControls.Dialogs dialogs, List<JSONObject> log, Collection<String> members) {
        this.book = book;
        this.dialogs = dialogs;
        this.log = log;
        this.members = members;
        context = dialogs.create().getContext();
        pad = (int) (context.getResources().getDisplayMetrics().density * 16);
    }

    private void action(LinearLayout box, String title, Runnable run) {
        Button button = new Button(context);
        button.setText(title);
        button.setOnClickListener(v -> run.run());
        box.addView(button, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private void toast(String text) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show(); }

    void show() {
        ScrollView scroll = new ScrollView(context);
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(pad, 0, pad, pad);
        scroll.addView(form);
        TextView note = new TextView(context);
        note.setText("保存后写入本存档的剧情时间线，剧情日期会跟随明确的换日标记，手动改期从保存处生效。"
                + (members == null ? "" : "群内所有成员共享，请勿填写私聊秘密。")
                + "本机只从最近 120 条消息提取玩家原话，勾选后仍需保存。"
                + (book.plotsActive()?"剧情簿中生效的场景会暂时覆盖同名字段，预览可查看叠加后的状态。":""));
        form.addView(note);
        action(form, "从聊天提取", this::suggest);
        if (book.timeline.length() > 1) action(form, "选择历史状态", this::history);
        for (int section = 0; section < ORDER.length; section++) {
            TextView title = new TextView(context);
            title.setText(SECTIONS[section]);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextSize(18);
            title.setPadding(0, pad, 0, pad / 2);
            form.addView(title);
            for (int i : ORDER[section]) {
                TextView label = new TextView(context);
                label.setText(FIELDS[i]);
                form.addView(label);
                EditText field = fields[i] = new EditText(context);
                field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LIMIT)});
                field.setHint(i == 4 || i == 5 ? "一行一件，可单独标记完成" :
                        i == 6 ? "填写姓名及当前状态，每人一行" : "不确定可留空");
                field.setContentDescription(FIELDS[i]);
                form.addView(field);
                if (i == 5) action(form, "标记事项已完成", this::finish);
            }
        }
        StoryDay.Moment clock = new StoryDay.Clock(log,members,"",book.timeline).moment(log.size());
        String inferred = clock.day;
        JSONObject initial = book.current();
        if (!inferred.isEmpty() && !inferred.equals(StoryDay.normalize(initial.optString(FIELDS[0])))) {
            put(initial,FIELDS[0],inferred);
            initial.remove(FIELDS[1]);
        }
        if (!clock.time.isEmpty()) put(initial,FIELDS[1],clock.time);
        fill(initial);
        AlertDialog editor = dialogs.create().setTitle("世界状态").setView(scroll)
                .setPositiveButton("保存状态", null).setNeutralButton("预览", null)
                .setNegativeButton("取消", null).show();
        editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            String text = describe(book.withScenes(read(),log,members));
            dialogs.create().setTitle("保存后参与聊天的状态").setMessage(text.isEmpty() ? "尚未填写" : text)
                    .setPositiveButton("继续编辑", null).show();
        });
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject state = read();
            if (state.length() == 0) { toast("请至少填写一项"); return; }
            String date = state.optString(FIELDS[0]);
            if (!date.isEmpty() && StoryDay.normalize(date).isEmpty()) { fields[0].setError("请检查剧情日期"); return; }
            boolean changed = !date.equals(book.current().optString(FIELDS[0]))
                    || !StoryDay.normalize(date).equals(inferred)
                    || !state.optString(FIELDS[1]).equals(initial.optString(FIELDS[1]))
                    || !state.optString(FIELDS[1]).equals(book.current().optString(FIELDS[1]));
            if (!changed && describe(state).equals(describe(book.current()))) { toast("状态没有变化"); return; }
            if (changed)
                put(state,"dateFrom",log.size());
            book.timeline.put(state);
            book.save();
            editor.dismiss();
            toast("世界状态已保存到剧情时间线");
        });
    }

    private JSONObject read() {
        JSONObject state = new JSONObject();
        for (int i = 0; i < FIELDS.length; i++) {
            String value = fields[i].getText().toString().trim();
            if (!value.isEmpty()) put(state, FIELDS[i], value);
        }
        return state;
    }

    private void fill(JSONObject state) {
        for (int i = 0; i < FIELDS.length; i++) fields[i].setText(ChatApi.string(state, FIELDS[i]));
    }

    private void history() {
        int count = book.timeline.length();
        String[] labels = new String[count];
        for (int i = 0; i < count; i++)
            labels[i] = "节点 " + (count - i) + " · " + DiaryMemory.excerpt(
                    describe(book.timeline.optJSONObject(count - i - 1)).trim().replace('\n', ' '), 75);
        dialogs.create().setTitle("选择历史状态").setItems(labels, (d, i) -> {
            JSONObject old = book.timeline.optJSONObject(count - i - 1);
            if (old == null) return;
            dialogs.create().setTitle("替换当前草稿？").setMessage(describe(old) + "\n保存后新增节点，保留原有时间线。")
                    .setPositiveButton("填入草稿", (x, w) -> fill(old)).setNegativeButton("取消", null).show();
        }).setNegativeButton("取消", null).show();
    }

    private void suggest() {
        List<Candidate> items = candidates(log, members);
        if (items.isEmpty()) { toast("最近 120 条消息中没有可提取的公开玩家陈述"); return; }
        String[] labels = new String[items.size()];
        for (int i = 0; i < labels.length; i++) {
            Candidate item = items.get(i);
            labels[i] = "第 " + item.number + " 条 · " + item.source;
        }
        dialogs.create().setTitle("选择玩家原话").setItems(labels, (d, i) -> review(items.get(i)))
                .setNegativeButton("取消", null).show();
    }

    private void review(Candidate item) {
        JSONObject now = read();
        List<String> labels = new ArrayList<>(), keys = new ArrayList<>(), values = new ArrayList<>();
        for (int i = 0; i < FIELDS.length; i++) {
            String key = FIELDS[i];
            if (!item.changes.has(key)) continue;
            String value = item.changes.optString(key), before = now.optString(key);
            if (i == 4 || i == 5 || i == 6 || i == 7) {
                List<String> lines = tasks(now, i);
                if (lines.contains(value)) continue;
                lines.add(value);
                value = lines(lines);
            }
            if (value.equals(before)) continue;
            if (value.length() > LIMIT) { toast(key + "超过 200 字，请手动整理"); continue; }
            labels.add(key + "\n" + (before.isEmpty() ? "空" : before) + " → " + value);
            keys.add(key);
            values.add(value);
        }
        if (keys.isEmpty()) { toast("没有可填入的新内容"); return; }
        boolean[] selected = new boolean[keys.size()];
        dialogs.create().setTitle("核对第 " + item.number + " 条消息")
                .setMultiChoiceItems(labels.toArray(new String[0]), selected, (d, i, checked) -> selected[i] = checked)
                .setPositiveButton("填入草稿", (d, w) -> {
                    for (int i = 0; i < keys.size(); i++) if (selected[i]) put(now, keys.get(i), values.get(i));
                    fill(now);
                }).setNegativeButton("取消", null).show();
    }

    private void finish() {
        JSONObject now = read();
        List<String> open = tasks(now, 4);
        int pending = open.size();
        open.addAll(tasks(now, 5));
        if (open.isEmpty()) { toast("暂无未完成事件或约定"); return; }
        dialogs.create().setTitle("选择已完成的事项").setItems(open.toArray(new String[0]), (d, i) -> {
            String item = open.get(i);
            EditText result = new EditText(context);
            result.setHint("填写实际结果");
            result.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LIMIT)});
            dialogs.create().setTitle("记录结果").setMessage(item).setView(result)
                    .setPositiveButton("移入已完成", (x, w) -> {
                        JSONObject changed = complete(now, i < pending ? 4 : 5, item, result.getText().toString());
                        if (changed == null) { toast("请填写结果，已完成事件总计最多 200 字"); return; }
                        fill(changed);
                    }).setNegativeButton("取消", null).show();
        }).setNegativeButton("取消", null).show();
    }
}
