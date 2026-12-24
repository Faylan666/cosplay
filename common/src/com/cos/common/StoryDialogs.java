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
    private ChatNavigator navigator;

    public StoryDialogs withNavigator(ChatNavigator navigator) {
        this.navigator = navigator;
        return this;
    }

    private final Map<String,String> names;

    private String scopeLabel(JSONObject item) {
        if (members == null) return "";
        String flag = MemoryIndex.scope(item, true);
        if (MemoryIndex.PUBLIC.equals(flag)) return "全员共享 · ";
        if (MemoryIndex.UNKNOWN.equals(flag)) return "待确认（暂停召回） · ";
        String name = names.get(ChatApi.string(item, "ownerId"));
        return (name == null ? "已移除成员" : name) + "私聊 · ";
    }

    private void personalSource() {
        List<JSONObject> choices = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int i=log.size()-1; i>=Math.max(0,log.size()-120); i--) {
            JSONObject row = log.get(i);
            String uid = ChatApi.string(row,"privateTo");
            String raw = player(row);
            if (!names.containsKey(uid) || raw.isEmpty() || raw.length()>195
                    || MemoryRules.sensitive(raw) || !SceneAccess.visible(row,Collections.singleton(uid),uid)) continue;
            JSONObject item = memory(1, "玩家原话：" + raw, false);
            put(item, "sourceLine", i+1);
            put(item, "visibility", MemoryIndex.PRIVATE);
            put(item, "ownerId", uid);
            choices.add(item);
            labels.add(names.get(uid) + " · " + raw);
        }
        if (choices.isEmpty()) { toast("最近 120 条消息中没有可提取的私聊原话"); return; }
        dialogs.create().setTitle("从私聊提取 · 仅原角色可用")
                .setItems(labels.toArray(new String[0]), (d,i) -> edit(false,-1,choices.get(i)))
                .setNegativeButton("返回", (d,w) -> open(false)).show();
    }

    void fromEvent(EventMemory.Event event, String direct) {
        JSONObject item = memory("约定".equals(event.type) ? 2 : 1, event.text, false);
        put(item,"sourceLine",event.at+1);
        put(item,"sourceDigest",DiarySource.digest(log,event.at,event.at+1));
        put(item,"storyDay",event.day);
        put(item,"clue",event.type);
        if (!direct.isEmpty()) {
            put(item,"visibility",MemoryIndex.PRIVATE);
            put(item,"ownerId",direct);
        }
        edit(false,-1,item);
    }

    private boolean sourceMatches(JSONObject item, int at) {
        if (at < 0 || at >= log.size()) return false;
        JSONObject row = log.get(at);
        if (player(row).isEmpty()) return false;
        String uid = ChatApi.string(item, "ownerId");
        if (!MemoryRules.shared(row, members) && (uid.isEmpty()
                || !SceneAccess.visible(row,Collections.singleton(uid),uid))) return false;
        String digest = ChatApi.string(item, "sourceDigest");
        if (!digest.isEmpty()) return digest.equals(DiarySource.digest(log, at, at+1));
        String quote = MemoryRules.unquote(ChatApi.string(item, "text"));
        return !quote.isEmpty() && player(row).contains(quote);
    }

    private final ChatControls.Dialogs dialogs;
    private final List<JSONObject> log;
    private final Context ctx;
    private final Collection<String> members;

    public StoryDialogs(StoryBook book, ChatControls.Dialogs dialogs, List<JSONObject> log) {
        this(book, dialogs, log, null);
    }

    public StoryDialogs(StoryBook book, ChatControls.Dialogs dialogs, List<JSONObject> log,
                        Collection<String> members) {
        this.members = members;
        names = members == null ? Collections.emptyMap() : book.names();
        this.book = book;
        this.dialogs = dialogs;
        this.log = log;
        ctx = dialogs.create().getContext();
    }

    public void world() {
        new WorldEditor(book, dialogs, log, members).show();
    }

    public String memoryTitle() {
        int count = book.candidates(log, members).size();
        return count == 0 ? "长期记忆库" : "长期记忆库 · " + count + " 条待确认";
    }

    public void open(boolean timeline) {
        JSONArray rows = timeline ? book.timeline : book.memories;
        List<String> labels = new ArrayList<>();
        labels.add(timeline ? "＋ 新增节点（最后一个节点参与聊天）" : "＋ 新增记忆（优先使用锁定项，最多 6 条）");
        labels.add("从最近的玩家消息提取");
        labels.add("预览与召回依据");
        List<JSONObject> pending = timeline ? Collections.emptyList() : book.candidates(log, members);
        if (!timeline) labels.add("自动提取 · " + pending.size() + " 条待确认");
        if (!timeline && members != null) labels.add("从私聊提取 · 仅原角色可用");
        int actions = labels.size();
        long now = System.currentTimeMillis();
        for (int i = rows.length() - 1; i >= 0; i--) {
            JSONObject item = rows.optJSONObject(i);
            if (item == null) { labels.add("无效记录"); continue; }
            labels.add(timeline ? (i == rows.length() - 1 ? "最近保存 · " : "") + describe(item).trim().replace("\n", "  ")
                    : scopeLabel(item) + (expired(item, now) ? "已过期 · " : "") + (item.optBoolean("locked") ? "锁定 · " : "") + item.optString("type") + " · " + item.optString("text"));
        }
        dialogs.create().setTitle(timeline ? "剧情时间线" : "长期记忆库")
                .setItems(labels.toArray(new String[0]), (d, i) -> {
                    if (i == 1) { suggest(timeline); return; }
                    if (i == 2) {
                        String preview = book.preview(log,members);
                        dialogs.create().setTitle("剧情与记忆预览 · 依据仅本人可见").setMessage(preview.isEmpty() ? "暂无记录" : preview)
                                .setPositiveButton("返回", (x, w) -> open(timeline)).show();
                        return;
                    }
                    if (!timeline && i == 3) { review(pending); return; }
                    if (!timeline && members != null && i == 4) { personalSource(); return; }
                    int index = i == 0 ? -1 : rows.length() + actions - 1 - i;
                    JSONObject item = index < 0 ? (timeline ? book.current() : new JSONObject()) : rows.optJSONObject(index);
                    if (item != null) edit(timeline, index, item);
                }).setNegativeButton("关闭", null).show();
    }

    private void review(List<JSONObject> pending) {
        if (pending.isEmpty()) {
            dialogs.create().setTitle("暂无待确认的记忆")
                    .setMessage("在最近 120 条消息中查找玩家提到的生日、偏好和约定等线索。"
                            + (members == null ? "" : "只检查全员可见的群聊。")
                            + "只在本机识别，核对并保存后才会作为长期记忆使用。")
                    .setPositiveButton("返回", (d, w) -> open(false)).show();
            return;
        }
        String[] labels = new String[pending.size()];
        for (int i = 0; i < labels.length; i++) {
            JSONObject item = pending.get(i);
            labels[i] = item.optString("clue") + " · " + item.optString("text");
        }
        dialogs.create().setTitle("待确认 · 仅保存你选定的记忆").setItems(labels, (d, index) -> {
            JSONObject item = pending.get(index);
            put(item, "text", "玩家原话：" + item.optString("text"));
            edit(false, -1, item);
        }).setNegativeButton("返回", (d, w) -> open(false)).show();
    }

    private void suggest(boolean timeline) {
        List<JSONObject> items = MemoryRules.collect(log, members, false, new HashSet<>());
        if (items.isEmpty()) { toast("暂无可提取的短消息"); return; }
        String[] labels = new String[items.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = items.get(i).optString("text");
        dialogs.create().setTitle("选择原话，核对后保存").setItems(labels, (d, i) -> {
            JSONObject item = items.get(i);
            if (timeline) {
                JSONObject changes = WorldState.extract(labels[i]);
                if (changes.length() == 0) put(changes, FIELDS[3], "玩家原话：" + labels[i]);
                item = WorldState.merge(book.current(), changes);
            } else put(item, "text", "玩家原话：" + labels[i]);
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
        Spinner duration = new Spinner(ctx);
        long expiry = item.optLong("expiresAt", 0);
        if (members != null) {
            TextView warning = new TextView(ctx);
            warning.setText("保存后由本存档全员共享，含之后加入的成员。");
            col.addView(warning);
        }
        if (!timeline) {
            TextView source = new TextView(ctx);
            source.setText("来源 · " + MemoryRules.source(item));
            col.addView(source);
            type.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, TYPES));
            type.setSelection(Math.max(0, Arrays.asList(TYPES).indexOf(item.optString("type"))));
            col.addView(type);
            lock.setText("锁定并优先使用（取消锁定后可修改或删除）");
            lock.setChecked(item.optBoolean("locked"));
            String current = expiry <= 0 ? "长期有效" : "维持原期限 · "
                    + android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", expiry)
                    + (expiry <= System.currentTimeMillis() ? "（已过期）" : "");
            String[] options = {current, "保存起 1 天", "保存起 7 天", "保存起 30 天", "改为长期有效"};
            duration.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item,
                    expiry > 0 ? options : Arrays.copyOf(options, 4)));
            TextView note = new TextView(ctx);
            note.setText("有效期按设备时间计算，过期后保留但不参与聊天。");
            col.addView(note);
            col.addView(duration);
            col.addView(lock);
        }
        Spinner access = new Spinner(ctx);
        List<String> owners = new ArrayList<>(names.keySet());
        boolean scoped = !timeline && members != null;
        if (scoped) {
            String uid = ChatApi.string(item,"ownerId");
            String flag = MemoryIndex.scope(item,true);
            List<String> labels = new ArrayList<>(Arrays.asList("待确认 · 暂停召回", "全员共享 · 包括新成员"));
            for (String id : owners) labels.add("仅私聊 · " + names.get(id));
            if (MemoryIndex.PRIVATE.equals(flag) && !names.containsKey(uid)) {
                owners.add(uid);
                labels.add("原角色已移除 · 保留归属");
            }
            TextView title = new TextView(ctx);
            title.setText("谁可以记得这件事？" + (item.optString("storyDay").isEmpty() ? "" : "\n来源剧情日 · "+item.optString("storyDay")));
            col.addView(title);
            access.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, labels));
            access.setSelection(MemoryIndex.PRIVATE.equals(flag) ? 2+owners.indexOf(uid)
                    : MemoryIndex.PUBLIC.equals(flag) || index < 0 ? 1 : 0);
            if (MemoryIndex.PRIVATE.equals(flag) && item.has("sourceLine")) access.setEnabled(false);
            col.addView(access);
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
        duration.setEnabled(!lock.isChecked());
        fields[0].setEnabled(!lock.isChecked());
        lock.setOnCheckedChangeListener((v, checked) -> {
            type.setEnabled(!checked);
            duration.setEnabled(!checked);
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
        int at = item.optInt("sourceLine") - 1;
        if (!timeline && index < 0 && sourceMatches(item, at))
            put(item, "sourceDigest", DiarySource.digest(log,at,at+1));
        Button jump = new Button(ctx);
        if (!timeline && at >= 0 && navigator != null) {
            jump.setText("核对并跳转原文");
            col.addView(jump,1);
        }
        AlertDialog dialog = builder.show();
        jump.setOnClickListener(v -> {
            if (!sourceMatches(item,at)) { toast("原消息已变更或不可见"); return; }
            dialog.dismiss();
            navigator.showSource(at);
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject value = new JSONObject();
            if (timeline) {
                for (int i = 0; i < fields.length; i++) put(value, FIELDS[i], fields[i].getText().toString().trim());
                if (index>=0 && item.has("dateFrom")) put(value,"dateFrom",item.optInt("dateFrom"));
                else if ((index<0 || index==rows.length()-1) && (!value.optString(FIELDS[0]).equals(book.current().optString(FIELDS[0]))
                        || !value.optString(FIELDS[1]).equals(book.current().optString(FIELDS[1]))))
                    put(value,"dateFrom",log.size());
                if (describe(value).isEmpty()) { toast("请至少填写一项"); return; }
            } else {
                String text = fields[0].getText().toString().trim();
                if (text.isEmpty() || (!scoped && book.contains(text, index))) { toast("内容为空或已经存在"); return; }
                value = memory(type.getSelectedItemPosition(), text, lock.isChecked());
                for (String key : new String[]{"sourceLine", "sourceDigest", "clue"}) if (item.has(key)) put(value, key, item.opt(key));
                if (scoped) {
                    int which = access.getSelectedItemPosition();
                    put(value,"visibility",which == 0 ? MemoryIndex.UNKNOWN
                            : which == 1 ? MemoryIndex.PUBLIC : MemoryIndex.PRIVATE);
                    if (which >= 2) put(value,"ownerId",owners.get(which-2));
                    for (int i=0; i<rows.length(); i++) {
                        JSONObject old = rows.optJSONObject(i);
                        if (i!=index && old!=null && sameScope(old,value) && text.equals(ChatApi.string(old,"text"))) {
                            toast("该范围内已有相同记忆"); return;
                        }
                    }
                }
                if (item.has("storyDay")) put(value,"storyDay",item.optString("storyDay"));
                if (index < 0 && !item.has("storyDay") && sourceMatches(item,at)) {
                    String uid = ChatApi.string(value,"ownerId");
                    Collection<String> viewers = uid.isEmpty() ? members : Collections.singleton(uid);
                    put(value,"storyDay",new StoryDay.Clock(log,viewers,uid,book.timeline).row(at));
                }
                int choice = duration.getSelectedItemPosition();
                int days = choice == 1 ? 1 : choice == 2 ? 7 : choice == 3 ? 30 : 0;
                long until = choice == 0 ? expiry : days == 0 ? 0 : System.currentTimeMillis() + days * 86400000L;
                if (until > 0) put(value, "expiresAt", until);
                List<Integer> conflicts = book.conflicts(text, index);
                if (scoped) for (int i=conflicts.size()-1; i>=0; i--)
                    if (!sameScope(rows.optJSONObject(conflicts.get(i)),value)) conflicts.remove(i);
                if (!conflicts.isEmpty() && !expired(value, System.currentTimeMillis())) {
                    confirmConflict(dialog, index, value, conflicts);
                    return;
                }
            }
            save(dialog, timeline, index, value, Collections.emptyList());
        });
    }

    private void confirmConflict(AlertDialog editor, int index, JSONObject value, List<Integer> conflicts) {
        StringBuilder prompt = new StringBuilder("新内容\n").append(value.optString("text")).append("\n\n已有记忆");
        boolean locked = false;
        for (int i : conflicts) {
            JSONObject old = book.memories.optJSONObject(i);
            locked |= old.optBoolean("locked");
            prompt.append("\n").append(old.optBoolean("locked") ? "（已锁定）" : "• ").append(old.optString("text"));
        }
        if (locked) prompt.append("\n\n含已锁定条目，请先解锁再替换。");
        AlertDialog.Builder check = dialogs.create().setTitle("可能存在冲突").setMessage(prompt.toString())
                .setNegativeButton("继续编辑", null)
                .setNeutralButton("同时保留", (d, w) -> save(editor, false, index, value, Collections.emptyList()));
        if (!locked) check.setPositiveButton("替换上述旧记忆", (d, w) -> save(editor, false, index, value, conflicts));
        check.show();
    }

    private boolean sameScope(JSONObject a, JSONObject b) {
        return MemoryIndex.scope(a,true).equals(MemoryIndex.scope(b,true))
                && ChatApi.string(a,"ownerId").equals(ChatApi.string(b,"ownerId"));
    }

    private void save(AlertDialog editor, boolean timeline, int index, JSONObject value, List<Integer> remove) {
        JSONArray rows = timeline ? book.timeline : book.memories;
        try { rows.put(index < 0 ? rows.length() : index, value); }
        catch (JSONException bad) { toast("保存失败"); return; }
        for (int i = remove.size() - 1; i >= 0; i--) rows.remove(remove.get(i));
        book.save();
        editor.dismiss();
        open(timeline);
    }
}
