package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.ViewGroup;
import android.view.View;
import android.text.TextUtils;
import android.widget.*;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Keep the original archive index when filtering, including in the calendar view. */
public final class DiaryBrowser {
    private DiaryBrowser() {}

    public interface Open { void detail(int index); }

    public static final class Entry {
        final int index;
        final String label, body, mood;

        public Entry(int index, String label, String body, String mood) {
            this.index = index;
            this.label = label;
            this.body = body;
            this.mood = mood;
        }

        @Override public String toString() { return label; }
    }

    public static void show(GlassTheme theme, ChatControls.Dialogs dialogs, String title, List<Entry> entries, Open open) {
        AlertDialog.Builder builder = dialogs.create();
        Context context = builder.getContext();
        int pad = Math.round(14 * context.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, 0, pad, 0);
        EditText query = new EditText(context);
        query.setSingleLine(true);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(512)});
        query.setHint("搜索日记正文、日期或心情");
        box.addView(query);
        TextView empty = new TextView(context);
        empty.setText("没有找到匹配的日记");
        empty.setPadding(pad, pad, pad, pad);
        box.addView(empty);
        ArrayAdapter<Entry> adapter = new ArrayAdapter<Entry>(context, android.R.layout.simple_list_item_1,
                new ArrayList<>(entries)) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                if (theme.active()) {
                    // Keep metadata on one line, independent of the body and the full searchable mood.
                    LinearLayout row = (LinearLayout) recycled;
                    if (row == null) {
                        row = new LinearLayout(context);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setBackground(theme.tap(theme.finish(theme.card,17,false),17));
                        row.setPadding(pad,theme.dp(11),pad,theme.dp(11));
                        TextView label = new TextView(context);
                        label.setTextColor(theme.accent);
                        label.setSingleLine(true);
                        label.setEllipsize(TextUtils.TruncateAt.END);
                        label.setTextSize(13);
                        row.addView(label,-1,-2);
                        TextView body = new TextView(context);
                        body.setMaxLines(2);
                        body.setEllipsize(TextUtils.TruncateAt.END);
                        body.setTextColor(theme.ink);
                        body.setTextSize(16);
                        body.setPadding(0,theme.dp(4),0,0);
                        row.addView(body,-1,-2);
                    }
                    Entry item = getItem(position);
                    ((TextView)row.getChildAt(0)).setText(item.label);
                    TextView body = (TextView)row.getChildAt(1);
                    String excerpt = DiaryMemory.excerpt(item.body,96).replace('\n',' ').trim();
                    body.setText(excerpt);
                    body.setVisibility(excerpt.isEmpty() || item.label.startsWith(excerpt) ? View.GONE : View.VISIBLE);
                    return row;
                }
                TextView title = (TextView) super.getView(position, recycled, parent);
                title.setSingleLine(true);
                title.setEllipsize(TextUtils.TruncateAt.END);
                title.setTextSize(16);
                return title;
            }
        };
        ListView list = new ListView(context);
        if (theme.active()) {
            list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            list.setDividerHeight(theme.dp(7));
            list.setPadding(0,theme.dp(9),0,theme.dp(6));
        }
        list.setAdapter(adapter);
        list.setEmptyView(empty);
        int height = context.getResources().getDisplayMetrics().heightPixels;
        int desired = Math.min((int) (height * .5f), entries.size() * pad * (theme.active() ? 7 : 5));
        box.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, desired, 1f));
        list.setOnItemClickListener((parent, row, position, id) -> open.detail(adapter.getItem(position).index));
        Filter filter = new Filter() {
            @Override protected FilterResults performFiltering(CharSequence text) {
                String term = text.toString().trim();
                Pattern p = term.isEmpty() ? null : Pattern.compile(term,
                        Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
                List<Entry> found = new ArrayList<>();
                for (Entry entry : entries) {
                    if (p == null || p.matcher(entry.label).find() || p.matcher(entry.mood).find()
                            || p.matcher(entry.body).find()) found.add(entry);
                }
                FilterResults result = new FilterResults();
                result.values = found;
                result.count = found.size();
                return result;
            }

            @SuppressWarnings("unchecked")
            @Override protected void publishResults(CharSequence text, FilterResults result) {
                if (!text.toString().contentEquals(query.getText())) return;
                adapter.setNotifyOnChange(false);
                adapter.clear();
                adapter.addAll((List<Entry>)result.values);
                adapter.notifyDataSetChanged();
                list.setSelection(0);
            }
        };
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { filter.filter(s.toString()); }
        });
        builder.setTitle(title + "（" + entries.size() + " 篇）").setView(box)
                .setNegativeButton("关闭", null).show();
    }
}
