package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.widget.*;
import org.json.*;
import java.util.*;
import static com.cos.common.StoryBook.*;

public final class StoryDialogs {
    private final StoryBook book;
    private final ChatControls.Dialogs dialogs;
    private final List<JSONObject> log;
    private final Context ctx;

    public StoryDialogs(StoryBook book, ChatControls.Dialogs dialogs, List<JSONObject> log) {
        this.book = book;
        this.dialogs = dialogs;
        this.log = log;
        ctx = dialogs.create().getContext();
    }

    public void open(boolean timeline) {
        JSONArray rows = timeline ? book.timeline : book.memories;
        List<String> labels = new ArrayList<>();
        labels.add(timeline ? "＋ 新增节点（最后一个节点参与聊天）" : "＋ 新增记忆（优先使用锁定项，最多 6 条）");
        labels.add("从最近的玩家消息提取");
        labels.add("预览当前发送内容");
        for (int i = rows.length() - 1; i >= 0; i--) {
            JSONObject item = rows.optJSONObject(i);
            if (item == null) { labels.add("无效记录"); continue; }
            labels.add(timeline ? (i == rows.length() - 1 ? "当前 · " : "") + describe(item).trim().replace("\n", "  ")
                    : (item.optBoolean("locked") ? "锁定 · " : "") + item.optString("type") + " · " + item.optString("text"));
        }
        dialogs.create().setTitle(timeline ? "剧情时间线" : "长期记忆库")
                .setItems(labels.toArray(new String[0]), (d, i) -> {
                    if (i == 1) { suggest(timeline); return; }
                    if (i == 2) {
                        String preview = book.context(log, false);
                        dialogs.create().setTitle("剧情与记忆预览").setMessage(preview.isEmpty() ? "暂无记录" : preview)
                                .setPositiveButton("返回", (x, w) -> open(timeline)).show();
                        return;
                    }
                    int index = i == 0 ? -1 : rows.length() + 2 - i;
                    JSONObject item = index < 0 ? new JSONObject() : rows.optJSONObject(index);
                    if (item != null) edit(timeline, index, item);
                }).setNegativeButton("关闭", null).show();
    }

    private void suggest(boolean timeline) {
        List<JSONObject> items = suggestions(log);
        if (items.isEmpty()) { toast("暂无可提取的短消息"); return; }
        String[] labels = new String[items.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = items.get(i).optString("text");
        dialogs.create().setTitle("选择原话，核对后保存").setItems(labels, (d, i) -> {
            JSONObject item = timeline ? draft(labels[i]) : items.get(i);
            if (!timeline) put(item, "text", "玩家原话：" + labels[i]);
            edit(timeline, -1, item);
        })
                .setNegativeButton("返回", (d, w) -> open(timeline)).show();
    }

    private void toast(String s) { Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show(); }

    private void edit(boolean timeline, int index, JSONObject item) {
        JSONArray rows = timeline ? book.timeline : book.memories;
        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (ctx.getResources().getDisplayMetrics().density * 16);
        col.setPadding(pad, 0, pad, pad);
        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(col);
        Spinner type = new Spinner(ctx);
        CheckBox lock = new CheckBox(ctx);
        if (!timeline) {
            type.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, TYPES));
            type.setSelection(Math.max(0, Arrays.asList(TYPES).indexOf(item.optString("type"))));
            col.addView(type);
            lock.setText("锁定并优先使用（取消锁定后可修改或删除）");
            lock.setChecked(item.optBoolean("locked"));
            col.addView(lock);
        }
        EditText[] fields = new EditText[timeline ? FIELDS.length : 1];
        for (int i = 0; i < fields.length; i++) {
            TextView label = new TextView(ctx);
            label.setText(timeline ? FIELDS[i] : "记忆内容");
            col.addView(label);
            EditText field = fields[i] = new EditText(ctx);
            field.setHint(timeline ? "不确定可留空" : "写清是谁的经历、偏好或约定");
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(timeline ? 200 : 300)});
            field.setText(item.optString(timeline ? FIELDS[i] : "text"));
            col.addView(field);
        }
        type.setEnabled(!lock.isChecked());
        fields[0].setEnabled(!lock.isChecked());
        lock.setOnCheckedChangeListener((v, checked) -> {
            type.setEnabled(!checked);
            fields[0].setEnabled(!checked);
        });
        AlertDialog.Builder builder = dialogs.create().setTitle(timeline ? "剧情节点" : "长期记忆")
                .setView(scroll).setNegativeButton("返回", (d, w) -> open(timeline)).setPositiveButton("保存", null);
        if (index >= 0) builder.setNeutralButton("删除", (d, w) -> {
            if (lock.isChecked()) { toast("请先取消锁定"); open(false); return; }
            dialogs.create().setTitle("删除这条记录？").setPositiveButton("删除", (x, y) -> {
                rows.remove(index);
                book.save();
                open(timeline);
            }).setNegativeButton("取消", (x, y) -> open(timeline)).show();
        });
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject value = new JSONObject();
            if (timeline) {
                for (int i = 0; i < fields.length; i++) put(value, FIELDS[i], fields[i].getText().toString().trim());
                if (describe(value).isEmpty()) { toast("请至少填写一项"); return; }
            } else {
                String text = fields[0].getText().toString().trim();
                if (text.isEmpty() || book.contains(text, index)) { toast("内容为空或已经存在"); return; }
                value = memory(type.getSelectedItemPosition(), text, lock.isChecked());
            }
            try { rows.put(index < 0 ? rows.length() : index, value); }
            catch (JSONException bad) { toast("保存失败"); return; }
            book.save();
            dialog.dismiss();
            open(timeline);
        });
    }
}
