package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.text.*;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import org.json.JSONObject;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A read-only snapshot of the visible conversation. Never index unselected replies or metadata. */
public final class ChatSearch {
    public interface Jump { void open(JSONObject message, int offset, int length); }

    static final class Row {
        final JSONObject message;
        final int number;
        boolean favorite;
        final String body, speaker, label;

        Row(JSONObject message, int number, String player, String main, boolean group) {
            this.message = message;
            this.number = number;
            body = ChatApi.string(message, "content");
            favorite = message.optBoolean("favorite");
            String who = ChatApi.string(message, "who");
            if (who.isEmpty()) who = ChatApi.string(message, "role");
            String name = ChatApi.string(message, "name").trim();
            if ("user".equals(who)) speaker = player.isEmpty() ? "我" : "我 · " + player;
            else if ("narrator".equals(who)) speaker = "旁白";
            else {
                if (name.isEmpty()) name = group ? ChatApi.string(message, "privateName") : main;
                speaker = name.isEmpty() ? "角色" : "角色 · " + name;
            }
            label = group && message.has("privateTo")
                    ? ("user".equals(who) ? "我 · " : "") + SceneAccess.label(message)
                    : speaker;
        }
    }

    static final class Hit {
        final Row row;
        final int offset, length;
        Hit(Row row, int offset, int length) {
            this.row = row;
            this.offset = offset;
            this.length = length;
        }

        private int start() {
            int left = Math.max(0, offset - 16);
            if (left > 0 && Character.isLowSurrogate(row.body.charAt(left))) left--;
            return left;
        }

        String excerpt() {
            int left = start(), right = Math.min(row.body.length(), left + 88);
            if (right < row.body.length() && Character.isLowSurrogate(row.body.charAt(right))) right--;
            return (left > 0 ? "…" : "") + row.body.substring(left, right)
                    .replace('\n', ' ').replace('\r', ' ') + (right < row.body.length() ? "…" : "");
        }

        CharSequence preview() {
            String meta = (row.favorite ? "★ " : "") + "第 " + row.number + " 条 · " + row.label;
            SpannableString text = new SpannableString(meta + "\n" + excerpt());
            text.setSpan(new RelativeSizeSpan(.82f), 0, meta.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (length > 0) {
                int pos = meta.length() + 1 + offset - start() + (start() > 0 ? 1 : 0);
                text.setSpan(new StyleSpan(Typeface.BOLD), pos, Math.min(text.length(), pos + length),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return text;
        }
    }

    static List<Hit> find(List<Row> rows, String keyword, String speaker, boolean favoritesOnly) {
        List<Hit> hits = new ArrayList<>();
        Pattern pattern = keyword.isEmpty() ? null : Pattern.compile(keyword,
                Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (Thread.currentThread().isInterrupted()) break;
            Row row = rows.get(i);
            if (favoritesOnly && !row.favorite || speaker != null && !speaker.equals(row.speaker)) continue;
            if (pattern == null) hits.add(new Hit(row, 0, 0));
            else {
                Matcher match = pattern.matcher(row.body);
                if (match.find()) hits.add(new Hit(row, match.start(), match.end() - match.start()));
            }
        }
        return hits;
    }

    private final List<Row> rows = new ArrayList<>();
    private ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AlertDialog dialog;
    private final EditText query;
    private final Button speaker;
    private final CheckBox favorites;
    private final TextView status;
    private final ListView list;
    private final ArrayAdapter<Hit> adapter;
    private int selection, revision;
    private Future<?> task;

    public static AlertDialog show(ChatControls.Dialogs dialogs, List<JSONObject> messages, String playerName,
                            String mainName, boolean group, boolean favoritesOnly, Jump jump) {
        return new ChatSearch(dialogs, messages, playerName, mainName, group, favoritesOnly, jump).dialog;
    }

    private ChatSearch(ChatControls.Dialogs dialogs, List<JSONObject> messages, String playerName,
                       String mainName, boolean group, boolean favoritesOnly, Jump jump) {
        Set<String> speakers = new LinkedHashSet<>();
        speakers.add("全部发言");
        for (JSONObject message : messages) {
            Row row = new Row(message, rows.size() + 1, playerName, mainName, group);
            rows.add(row);
            speakers.add(row.speaker);
        }
        String[] options = speakers.toArray(new String[0]);
        AlertDialog.Builder builder = dialogs.create();
        Context context = builder.getContext();
        int pad = Math.round(12 * context.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, 0, pad, 0);
        query = new EditText(context);
        query.setHint("输入消息关键词");
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(512)});
        query.setSingleLine(true);
        box.addView(query);
        LinearLayout filters = new LinearLayout(context);
        speaker = new Button(context);
        speaker.setText(options[0]);
        speaker.setSingleLine(true);
        speaker.setEllipsize(TextUtils.TruncateAt.END);
        filters.addView(speaker, new LinearLayout.LayoutParams(0, -2, 1f));
        favorites = new CheckBox(context);
        favorites.setText("只看收藏");
        favorites.setChecked(favoritesOnly);
        filters.addView(favorites);
        box.addView(filters);
        status = new TextView(context);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(status);
        list = new ListView(context);
        adapter = new ArrayAdapter<Hit>(context, android.R.layout.simple_list_item_1) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView cell = recycled == null ? new TextView(context) : (TextView) recycled;
                cell.setPadding(pad / 2, pad, pad / 2, pad);
                cell.setTextSize(15);
                cell.setText(getItem(position).preview());
                return cell;
            }
        };
        list.setAdapter(adapter);
        int height = context.getResources().getDisplayMetrics().heightPixels;
        box.addView(list, new LinearLayout.LayoutParams(-1, (int)(height * .42f), 1f));
        dialog = builder.setTitle("查找聊天记录").setView(box)
                .setNegativeButton("关闭", null).show();
        dialog.setOnShowListener(d -> {
            if (!worker.isShutdown()) return;
            worker = Executors.newSingleThreadExecutor();
            boolean changed = false;
            for (Row row : rows) {
                boolean favorite = row.message.optBoolean("favorite");
                if (favorite != row.favorite) {
                    row.favorite = favorite;
                    changed = true;
                }
            }
            if (changed || task != null) refresh();
        });
        dialog.setOnDismissListener(d -> {
            revision++;
            worker.shutdownNow();
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            Hit hit = adapter.getItem(position);
            dialog.dismiss();
            jump.open(hit.row.message, hit.offset, hit.length);
        });
        speaker.setOnClickListener(v -> dialogs.create().setTitle("按发言者筛选")
                .setSingleChoiceItems(options, selection, (d, index) -> {
                    selection = index;
                    speaker.setText(options[index]);
                    d.dismiss();
                    refresh();
                }).show());
        favorites.setOnCheckedChangeListener((button, checked) -> refresh());
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable text) { refresh(); }
        });
        refresh();
    }

    private void refresh() {
        if (worker.isShutdown()) return;
        int version = ++revision;
        if (task != null) task.cancel(true);
        String keyword = query.getText().toString().trim();
        String name = selection == 0 ? null : speaker.getText().toString();
        boolean starred = favorites.isChecked();
        if (keyword.isEmpty()) {
            display(find(rows, keyword, name, starred), 0);
            return;
        }
        adapter.clear();
        status.setText("正在查找…");
        task = worker.submit(() -> {
            List<Hit> hits = find(rows, keyword, name, starred);
            if (!Thread.currentThread().isInterrupted()) query.post(() -> {
                if (revision == version) display(hits, keyword.length());
            });
        });
    }

    private void display(List<Hit> hits, int length) {
        task = null;
        adapter.setNotifyOnChange(false);
        adapter.clear();
        adapter.addAll(hits);
        adapter.notifyDataSetChanged();
        list.setSelection(0);
        if (!hits.isEmpty()) status.setText(hits.size() + " 条 · 从新到旧，点按定位");
        else if (rows.isEmpty()) status.setText("当前存档还没有聊天记录");
        else if (length == 0 && selection == 0 && favorites.isChecked())
            status.setText("还没有收藏，长按聊天消息即可收藏");
        else status.setText("没有匹配的消息，试试其他关键词或筛选条件");
    }
}
