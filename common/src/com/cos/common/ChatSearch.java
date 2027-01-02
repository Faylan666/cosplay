package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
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
            this(message,number,player,main,group,null);
        }

        Row(JSONObject message, int number, String player, String main, boolean group, Map<String,String> members) {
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
                String by = ChatApi.string(message, "speakerId");
                if (members!=null && !by.isEmpty() && members.containsKey(by)) name=members.get(by);
                if (name.isEmpty()) name = group ? ChatApi.string(message, "privateName") : main;
                speaker = name.isEmpty() ? "角色" : "角色 · " + name;
            }
            label = group && message.has("privateTo")
                    ? ("user".equals(who) ? "我 · " : "") + SceneAccess.label(message,members)
                    : speaker;
        }

    }

    static final class Hit {
        final Row row;
        final int offset, length;
        private final int left;
        Hit(Row row, int offset, int length) {
            this.row = row;
            this.offset = offset;
            this.length = length;
            int start = Math.max(0, offset - 16);
            if (start > 0 && Character.isLowSurrogate(row.body.charAt(start))) start--;
            left = start;
        }

        String excerpt() {
            int right = Math.min(row.body.length(), left + 88);
            if (right < row.body.length() && Character.isLowSurrogate(row.body.charAt(right))) right--;
            return (left > 0 ? "…" : "") + row.body.substring(left, right)
                    .replace('\n', ' ').replace('\r', ' ') + (right < row.body.length() ? "…" : "");
        }

        CharSequence preview() {
            String meta = (row.favorite ? "★ " : "") + "第 " + row.number + " 条 · " + row.label;
            SpannableString text = new SpannableString(meta + "\n" + excerpt());
            text.setSpan(new RelativeSizeSpan(.82f), 0, meta.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (length > 0) {
                int pos = meta.length() + 1 + offset - left + (left > 0 ? 1 : 0);
                text.setSpan(new StyleSpan(Typeface.BOLD), pos, Math.min(text.length(), pos + length),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return text;
        }
    }

    static List<Hit> find(List<Row> rows, String keyword, String speaker, boolean favoritesOnly) {
        List<Hit> hits=new ArrayList<>();
        Matcher matcher=keyword.isEmpty() ? null : Pattern.compile(keyword,
                Pattern.LITERAL | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher("");
        for (int i=rows.size()-1;i>=0;i--) {
            if (Thread.currentThread().isInterrupted()) break;
            Row row=rows.get(i);
            if (favoritesOnly && !row.favorite || speaker!=null && !speaker.equals(row.speaker)) continue;
            if (matcher==null) hits.add(new Hit(row,0,0));
            else if (matcher.reset(row.body).find()) hits.add(new Hit(row,matcher.start(),matcher.end()-matcher.start()));
        }
        return hits;
    }

    private static final class Results extends BaseAdapter {
        private List<Hit> hits=Collections.emptyList();
        final int pad;
        Results(int pad) { this.pad=pad; }
        void show(List<Hit> rows) {
            hits=rows;
            notifyDataSetChanged();
        }
        @Override public int getCount() { return hits.size(); }
        @Override public Hit getItem(int position) {
            // A tap from the last layout can arrive after a query clears it.
            return position<0 || position>=hits.size() ? null : hits.get(position);
        }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position,View recycled,ViewGroup parent) {
            TextView cell=recycled==null ? new TextView(parent.getContext()) : (TextView)recycled;
            if (recycled==null) {
                cell.setPadding(pad/2,pad,pad/2,pad);
                cell.setTextSize(15);
            }
            Hit hit=getItem(position);
            cell.setText(hit==null ? "聊天已变化，请重新查找" : hit.preview());
            return cell;
        }
    }

    private final PagedChat paged;
    private String[] options;
    private final ChatControls.Dialogs dialogs;
    private final List<Row> rows = new ArrayList<>();
    private ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AlertDialog dialog;
    private final EditText query;
    private final Button speaker;
    private final CheckBox favorites;
    private final TextView status;
    private final ListView list;
    private final Results adapter;
    private int selection, revision;
    private Future<?> task;
    private final SearchIndex index;
    private final Handler mainThread = new Handler(Looper.getMainLooper());
    // Only the single search worker reads this snapshot. A new executor or
    // archive revision must start with its own tail and three-page cache.
    private PagedChat source;
    private int sourceVersion;

    public static AlertDialog show(ChatControls.Dialogs dialogs, List<JSONObject> messages, String playerName,
                            String mainName, Map<String,String> members, boolean favoritesOnly, Jump jump) {
        return new ChatSearch(dialogs, messages, playerName, mainName, members, favoritesOnly, jump).dialog;
    }

    private ChatSearch(ChatControls.Dialogs dialogs, List<JSONObject> messages, String playerName,
                       String mainName, Map<String,String> members, boolean favoritesOnly, Jump jump) {
        this.dialogs=dialogs;
        paged = messages instanceof PagedChat && ((PagedChat)messages).paged() ? (PagedChat)messages : null;
        index=paged==null ? null : paged.search(playerName,mainName,members);
        Set<String> speakers = new LinkedHashSet<>();
        speakers.add("全部发言");
        if (paged == null) for (JSONObject message : messages) {
            Row row = new Row(message, rows.size() + 1, playerName, mainName, members!=null, members);
            rows.add(row);
            speakers.add(row.speaker);
        }
        options = speakers.toArray(new String[0]);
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
        adapter=new Results(pad);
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
            if (paged != null || changed || task != null) refresh();
        });
        dialog.setOnDismissListener(d -> {
            revision++;
            worker.shutdownNow();
            source=null;
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            Hit hit = adapter.getItem(position);
            if (hit==null) { refresh(); return; }
            // A prefetched preview belongs to the snapshot. Navigation needs
            // the live object's identity, including rows already on screen.
            JSONObject target=paged==null ? hit.row.message : paged.get(hit.row.number-1);
            if (paged!=null && paged.broken()) return;
            dialog.dismiss();
            jump.open(target, hit.offset, hit.length);
        });
        speaker.setOnClickListener(v -> {
            if (paged!=null && options.length==1) refresh(true);
            else chooseSpeaker();
        });
        favorites.setOnCheckedChangeListener((button, checked) -> refresh());
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable text) { refresh(); }
        });
        refresh();
    }

    private void chooseSpeaker() {
        dialogs.create().setTitle("按发言者筛选")
                .setSingleChoiceItems(options,selection,(dialog,index) -> {
                    selection=index;
                    speaker.setText(options[index]);
                    dialog.dismiss();
                    refresh();
                }).show();
    }

    private void refresh() { refresh(false); }

    private void refresh(boolean choose) {
        if (worker.isShutdown()) return;
        if (paged!=null && !paged.owns(index)) {
            dialog.dismiss();
            return;
        }
        int version=++revision;
        if (task!=null) task.cancel(true);
        String keyword=query.getText().toString().trim();
        String name=selection==0 ? null : speaker.getText().toString();
        boolean starred=favorites.isChecked();
        if (paged==null && keyword.isEmpty()) {
            display(find(rows,keyword,name,starred),0);
            return;
        }
        int chatVersion=paged==null ? 0 : paged.revision();
        // The unfiltered list is a reverse range. Bind excerpts only for
        // actual ListView cells, without launching a full-database search.
        if (paged!=null && keyword.isEmpty() && name==null && !starred && !choose) {
            display(lazy(null,chatVersion,null),0);
            return;
        }
        adapter.show(Collections.emptyList());
        status.setText(choose?"正在读取发言者…":"正在查找…");
        if (paged!=null && (source==null || sourceVersion!=chatVersion)) {
            source=paged.snapshot();
            sourceVersion=chatVersion;
        }
        PagedChat snapshot=source;
        if (choose) speaker.setEnabled(false);
        int epoch=index==null ? 0 : index.revision();
        task=worker.submit(() -> {
            try {
                if (snapshot!=null && snapshot.broken()) throw new IllegalStateException("聊天读取失败");
                Set<String> names=new LinkedHashSet<>();
                names.add("全部发言");
                List<Hit> local=snapshot==null ? find(rows,keyword,name,starred) : null;
                SearchIndex.Matches hits=snapshot==null ? null :
                        index.find(snapshot,keyword,name,starred,choose || name!=null ? names : null,epoch);
                Hit[] first=hits==null ? null : new Hit[Math.min(12,hits.size)];
                if (first!=null) for (int i=0;i<first.length;i++) {
                    if (Thread.currentThread().isInterrupted()) return;
                    first[i]=new Hit(index.row(snapshot,hits.index(i)),hits.offset(i),hits.length(i));
                }
                // View.post can lose a background callback before attachment
                // on older Android. The dialog revision guards this main post.
                if (!Thread.currentThread().isInterrupted()) mainThread.post(() -> {
                    if (revision!=version) return;
                    if (paged!=null && (chatVersion!=paged.revision() || !paged.owns(index))) {
                        refresh(choose);
                        return;
                    }
                    if (snapshot!=null && (choose || name!=null)) {
                        options=names.toArray(new String[0]);
                        selection=name==null ? 0 : Arrays.asList(options).indexOf(name);
                        if (selection<0) {
                            selection=0;
                            speaker.setText(options[0]);
                            refresh(choose);
                            return;
                        }
                    }
                    display(snapshot==null ? local : lazy(hits,chatVersion,first),keyword.length());
                    if (choose) chooseSpeaker();
                });
            } catch (IllegalStateException unavailable) {
                mainThread.post(() -> {
                    if (source==snapshot) source=null;
                    if (revision==version) {
                        if (paged!=null && !paged.owns(index)) { dialog.dismiss(); return; }
                        speaker.setEnabled(true);
                        status.setText("读取聊天失败，请重新打开存档");
                    }
                });
            }
        });
    }

    private List<Hit> lazy(SearchIndex.Matches matches,int chatVersion,Hit[] first) {
        int count=matches==null ? paged.size() : matches.size;
        return new AbstractList<Hit>() {
            @Override public int size() { return count; }
            @Override public Hit get(int position) {
                if (!paged.owns(index) || chatVersion!=paged.revision() || position<0 || position>=count) return null;
                if (first!=null && position<first.length) return first[position];
                int number=matches==null ? count-1-position : matches.index(position);
                Row row=index.row(paged,number);
                if (paged.broken()) return null;
                return matches==null ? new Hit(row,0,0) : new Hit(row,matches.offset(position),matches.length(position));
            }
        };
    }

    private void display(List<Hit> hits,int length) {
        task=null;
        speaker.setEnabled(true);
        adapter.show(hits);
        list.setSelection(0);
        if (!hits.isEmpty()) status.setText(hits.size()+" 条 · 从新到旧，点按定位");
        else if ((paged==null ? rows : paged).isEmpty()) status.setText("当前存档还没有聊天记录");
        else if (length==0 && selection==0 && favorites.isChecked())
            status.setText("还没有收藏，长按聊天消息即可收藏");
        else status.setText("没有匹配的消息，试试其他关键词或筛选条件");
    }
}
