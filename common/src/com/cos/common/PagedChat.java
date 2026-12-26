package com.cos.common;

import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * A disk-backed prefix and a mutable tail. Only appends and suffix replacement
 * (reply variants) are legal structural changes to a conversation.
 */
public final class PagedChat extends AbstractList<JSONObject> implements RandomAccess {
    static final int PAGE = 60;
    interface Reader { JSONArray read(int start, int end) throws JSONException; }

    private Reader reader;
    private int prefix;
    private List<JSONObject> tail = new ArrayList<>();
    private final LinkedHashMap<Integer, JSONArray> cache = new LinkedHashMap<Integer, JSONArray>(8, .75f, true) {
        protected boolean removeEldestEntry(Map.Entry<Integer, JSONArray> eldest) { return size() > 3; }
    };
    // Bound views hold message objects, not row numbers. Keep their identity even when
    // a scan for an older diary or relationship pushes their pages out of the LRU.
    private final Map<Integer, JSONObject> bound = new HashMap<>();
    private int playerIndex = -1;
    private JSONObject player;
    private boolean broken;
    private Runnable unavailable;
    private int pagesRead;

    final Map<String, RoleState.Checkpoint> checkpoints =
            new LinkedHashMap<String, RoleState.Checkpoint>(32, .75f, true) {
                protected boolean removeEldestEntry(Map.Entry<String, RoleState.Checkpoint> e) { return size() > 24; }
            };
    final Map<String, StoryDay.Cursor> dayCursors = new LinkedHashMap<String, StoryDay.Cursor>(32,.75f,true) {
        protected boolean removeEldestEntry(Map.Entry<String,StoryDay.Cursor> e) { return size()>24; }
    };
    int revision() { return modCount; }

    public interface ReadJob { void run(PagedChat snapshot); }

    SceneAccess.Window window;
    EventMemory events;
    PlotSnapshot plots;
    final Map<String,PlotTrail> trails=new LinkedHashMap<String,PlotTrail>(4,.75f,true) {
        protected boolean removeEldestEntry(Map.Entry<String,PlotTrail> e) { return size()>3; }
    };
    private StoryDay.Clock warming;
    private int warmEnd;

    /** Capture all mutable inputs before dispatch. Only publish for the same archive revision. */
    public void prepareTurn(List<String> viewers, String direct, JSONArray timeline, boolean alternate,
                            int historyWindow, boolean recall, ReadJob relationships, Runnable ready, Runnable failed) {
        prepareTurn(viewers, direct, timeline, alternate, historyWindow, recall, false, relationships, ready, failed);
    }

    public void prepareTurn(List<String> viewers, String direct, JSONArray timeline, boolean alternate,
                            int historyWindow, boolean recall, boolean remember, ReadJob relationships,
                            Runnable ready, Runnable failed) {
        List<String> audience = viewers == null ? null : new ArrayList<>(viewers);
        int end = alternate ? ReplyChoices.player(this) + 1 : size();
        StoryDay.Cursor live = new StoryDay.Clock(this, audience, direct, timeline).cursor();
        StoryDay.Cursor delta = live.checkpoint();
        int limit = historyWindow + (recall ? StoryRecall.LOOKBACK : 0);
        SceneAccess.Window recent = new SceneAccess.Window(audience, direct, end, limit);
        EventMemory previous = events;
        EventMemory[] built = new EventMemory[1];
        prepare(copy -> {
            StoryDay.Clock clock = new StoryDay.Clock(copy, audience, direct, timeline);
            clock.resume(delta);
            copy.warming = clock;
            copy.warmEnd = end;
            relationships.run(copy);
            copy.warming = null;
            clock.at(end);
            if (audience != null) recent.rows = SceneAccess.recent(copy, audience, direct, end, limit);
            if (remember) built[0] = EventMemory.scan(copy, end, audience, direct, timeline, previous);
            if (recall) recent.recap = audience == null ? EventMemory.recap(copy, end, historyWindow, built[0])
                    : EventMemory.recap(recent.rows, recent.rows.size(), historyWindow, built[0]);
        }, () -> {
            live.publish(delta);
            window = recent;
            events = built[0];
            ready.run();
        }, failed);
    }

    // Prepare cold relationship replays outside the UI thread. Checkpoints are immutable.
    public void prepare(ReadJob work, Runnable ready, Runnable failed) {
        int version = revision();
        PagedChat copy = snapshot();
        copy.checkpoints.putAll(checkpoints);
        copy.plots = plots;
        copy.trails.putAll(trails);
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            try {
                work.run(copy);
                main.post(() -> {
                    if (version == revision() && !broken) {
                        checkpoints.putAll(copy.checkpoints);
                        if (!copy.broken()) {
                            if (copy.plots != null) plots = copy.plots;
                            trails.putAll(copy.trails);
                        }
                        ready.run();
                    } else failed.run();
                });
            } catch (RuntimeException invalid) { main.post(failed); }
        }, "chat-prepare").start();
    }

    public boolean paged() { return reader != null; }
    boolean broken() { return broken; }
    int pagesRead() { return pagesRead; }
    int tailSize() { return tail.size(); }
    int cachedPages() { return cache.size(); }

    void open(int length, Reader source, Runnable onFailure) throws JSONException {
        window = null;
        events = null;
        plots = null;
        trails.clear();
        dayCursors.clear();
        int from = Math.max(0, length - PAGE);
        JSONArray recent = source.read(from, length);
        List<JSONObject> current = new ArrayList<>(PAGE);
        for (int i = 0; i < recent.length(); i++) current.add(recent.getJSONObject(i));
        reader = source;
        unavailable = onFailure;
        tail = current;
        prefix = from;
        pagesRead = 1;
        modCount++;
    }

    // Called only after the SQLite write has committed. Never drop an unsaved row.
    void persisted(Reader source, Runnable onFailure) {
        reader = source;
        unavailable = onFailure;
        int transfer = (tail.size() / PAGE - 1) * PAGE;
        if (transfer <= 0) return;
        prefix += transfer;
        tail = new ArrayList<>(tail.subList(transfer, tail.size()));
        cache.clear();
    }

    private static final String[] READ_FIELDS = {
        "who", "role", "content", "name", "speakerId", "privateTo", "privateName", "audience", "limitedAudience", "favorite", PlotTrail.OMIT, EventMemory.NOTE, EventMemory.OMIT
    };

    /** Background readers have their own cache and no access to live mutable JSON. */
    PagedChat snapshot() {
        PagedChat copy = new PagedChat();
        copy.reader = reader;
        copy.prefix = prefix;
        try {
            // Strings are immutable. Reuse them rather than serializing large messages and
            // inactive reply variants on the UI thread. Copy the only array these jobs read.
            for (JSONObject row : tail) {
                JSONObject line = new JSONObject(row, READ_FIELDS);
                JSONArray ids = row.optJSONArray("audience");
                if (ids != null) {
                    JSONArray audience = new JSONArray();
                    for (int i = 0; i < ids.length(); i++) audience.put(ids.optString(i));
                    line.put("audience", audience);
                }
                copy.tail.add(line);
            }
        } catch (JSONException invalid) { throw new IllegalStateException(invalid); }
        return copy;
    }

    @Override public int size() { return prefix + tail.size(); }

    @Override public JSONObject get(int index) {
        if (index < 0 || index >= size()) throw new IndexOutOfBoundsException();
        if (index >= prefix) return tail.get(index - prefix);
        if (index == playerIndex) return player;
        JSONObject visible = bound.get(index);
        if (visible != null) return visible;
        int first = index / PAGE * PAGE;
        JSONArray page = cache.get(first);
        if (page == null && !broken) {
            try {
                page = reader.read(first, Math.min(prefix, first + PAGE));
                pagesRead++;
                cache.put(first, page);
                // Reuse pages already loaded for relationship replay. row() now hits this
                // cached page only. An incomplete replay is finished by clock.at(end).
                if (warming != null && warming.cursor().end >= first
                        && warming.cursor().end < Math.min(warmEnd, first + page.length()))
                    warming.row(Math.min(warmEnd, first + page.length()) - 1);
            } catch (JSONException | RuntimeException invalid) {
                broken = true;
                if (unavailable == null) throw new IllegalStateException("聊天读取失败", invalid);
                unavailable.run();
            }
        }
        return page == null ? ReplyChoices.line("narrator", "", "⚠ 此页无法读取，请从备份恢复")
                : page.optJSONObject(index - first);
    }

    void bindWindow(int from, int end) {
        Map<Integer, JSONObject> next = new HashMap<>();
        for (int i = from; i < end; i++) next.put(i, get(i));
        bound.clear();
        bound.putAll(next);
    }

    void changed(int index) {
        window = null;
        events = null;
        plots = null;
        trails.clear();
        dayCursors.clear();
        cache.remove(index / PAGE * PAGE);
        checkpoints.clear();
        modCount++;
    }

    void keepPlayer(int index, JSONObject row) {
        playerIndex = index;
        player = row;
    }

    @Override public int indexOf(Object row) {
        if (row == null) return -1;
        if (row == player) return playerIndex;
        for (Map.Entry<Integer, JSONObject> e : bound.entrySet())
            if (e.getValue() == row) return e.getKey();
        int index = tail.indexOf(row);
        if (index >= 0) return index + prefix;
        for (Map.Entry<Integer, JSONArray> page : cache.entrySet()) {
            JSONArray lines = page.getValue();
            for (int i = 0; i < lines.length(); i++)
                if (lines.optJSONObject(i) == row) return page.getKey() + i;
        }
        return -1;
    }

    @Override public boolean contains(Object row) { return indexOf(row) >= 0; }

    @Override public void add(int index, JSONObject item) {
        if (index != size()) throw new UnsupportedOperationException("聊天只能在末尾追加");
        window = null;
        tail.add(item);
        modCount++;
    }

    @Override protected void removeRange(int from, int to) {
        window = null;
        events = null;
        plots = null;
        trails.clear();
        dayCursors.clear();
        if (from < 0 || from > to || to != size()) throw new UnsupportedOperationException();
        Iterator<RoleState.Checkpoint> cursors = checkpoints.values().iterator();
        while (cursors.hasNext()) if (cursors.next().cursor > from) cursors.remove();
        if (from < prefix) {
            prefix = from;
            tail.clear();
            cache.clear();
        } else tail.subList(from - prefix, tail.size()).clear();
        Iterator<Integer> it = bound.keySet().iterator();
        while (it.hasNext()) if (it.next() >= from) it.remove();
        if (playerIndex >= from) keepPlayer(-1, null);
        modCount++;
    }

    @Override public void clear() {
        window = null;
        events = null;
        plots = null;
        trails.clear();
        dayCursors.clear();
        checkpoints.clear();
        reader = null;
        unavailable = null;
        broken = false;
        prefix = pagesRead = 0;
        tail = new ArrayList<>();
        cache.clear();
        bound.clear();
        keepPlayer(-1, null);
        modCount++;
    }
}
