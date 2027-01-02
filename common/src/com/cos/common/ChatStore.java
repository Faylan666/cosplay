package com.cos.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.List;
import java.util.UUID;

/** Short chats retain the old format. Long chats switch only after a recovery snapshot
 * and a verified database write. The preference is the commit point for migration. */
public final class ChatStore {
    public interface Migration { void afterBackup(String id, String raw, Runnable worker); }
    public static final int THRESHOLD = 120;
    private static final String PREFIX = "@chat-v1/";
    private static final int PART = 65536; // Keep even giant messages below CursorWindow limits.
    private final SharedPreferences prefs;
    private final String prefix;
    private final Migration migration;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Database database;
    private final MemoryIndex memory;

    public StoryBook story(String id) { return new StoryBook(prefs, id, memory); }

    private String failed, retryFull;
    private long generation;

    // UI and pending backup jobs may outlive different Activity instances.
    private static Context owner;
    private static Database shared;
    private static MemoryIndex knowledge;
    private static boolean groupIndex;

    private static synchronized MemoryIndex memoryFor(Context app, boolean group) {
        if (knowledge == null || groupIndex != group) {
            if (knowledge != null) knowledge.close();
            knowledge = new MemoryIndex(app,group);
            groupIndex = group;
        }
        return knowledge;
    }

    private static synchronized Database databaseFor(Context app) {
        if (owner != app) {
            if (knowledge != null) knowledge.close();
            knowledge = null;
            owner = app;
            shared = new Database(app);
        }
        return shared;
    }

    private static final class Database extends SQLiteOpenHelper {
        final java.util.concurrent.atomic.AtomicLong writes = new java.util.concurrent.atomic.AtomicLong();
        private SQLiteDatabase connection;
        private long revision, localWrites, externalWrites;
        private final java.util.Map<String,Integer> counts=new java.util.HashMap<>();

        // Only reuse a count for the same open database with no intervening
        // writes. Also detect direct SQLite edits on this or another connection.
        int count(String token) {
            SQLiteDatabase db=getReadableDatabase();
            long version=writes.get(), local, other;
            try {
                local=DatabaseUtils.longForQuery(db,"SELECT total_changes()",null);
                other=DatabaseUtils.longForQuery(db,"PRAGMA data_version",null);
            } catch (android.database.sqlite.SQLiteException unsupported) {
                return countRows(db,token);
            }
            // Never hold the helper monitor while waiting for a connection.
            // Another thread may need the helper to finish a write transaction.
            synchronized (counts) {
                if (db!=connection || local!=localWrites || other!=externalWrites || version!=revision) {
                    counts.clear();
                    localWrites=local;
                    externalWrites=other;
                    revision=version;
                    connection=db;
                }
                Integer count=counts.get(token);
                if (count!=null) return count;
            }
            int size=countRows(db,token);
            synchronized (counts) {
                if (db==connection && local==localWrites && other==externalWrites && version==revision) {
                    if (counts.size()>=128) counts.clear();
                    counts.put(token,size);
                }
            }
            return size;
        }

        private int countRows(SQLiteDatabase db,String token) {
            return (int)DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM lines WHERE chat=? AND part=0",
                    new String[]{token});
        }

        private volatile boolean hasHints;

        @Override public void onOpen(SQLiteDatabase db) {
            hasHints=PageHints.initialize(db);
        }

        PageHints hints(String token) {
            return hasHints ? new PageHints(this,writes,token) : null;
        }

        Database(Context context) { super(context, "chat.db", null, 1); }
        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE lines (chat TEXT, seq INTEGER, part INTEGER, data TEXT NOT NULL,"
                    + " PRIMARY KEY(chat,seq,part))");
        }
        @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
            throw new IllegalStateException("不支持的聊天数据库版本");
        }
    }

    public ChatStore(Context context, SharedPreferences prefs, String prefix, Migration migration) {
        this.prefs = prefs;
        this.prefix = prefix;
        this.migration = migration;
        database = databaseFor(context.getApplicationContext());
        memory = memoryFor(context.getApplicationContext(), "log_".equals(prefix));
    }

    public JSONArray read(String id) throws JSONException {
        String raw = prefs.getString(prefix + id, "");
        if (raw.startsWith(PREFIX)) return rows(raw);
        return ArchiveBackup.storedArray(raw);
    }

    // Independent reader for manual exports. No migration or mutation of the active chat.
    void export(String id, JSONObject metadata, java.io.OutputStream out, boolean gzip,
                ArchiveFiles.Progress progress) throws Exception {
        long version = database.writes.get();
        String key = prefix + id;
        String raw = prefs.getString(key, "");
        if (!raw.startsWith(PREFIX)) {
            metadata.put("messages", ArchiveBackup.storedArray(raw));
            ArchiveFiles.write(out, metadata, gzip, progress);
            return;
        }
        int size = count(id);
        long last = DatabaseUtils.longForQuery(database.getReadableDatabase(),
                "SELECT MAX(seq) FROM lines WHERE chat=?", new String[]{raw});
        if (size <= 0 || last != size - 1) throw new JSONException("聊天记录不连续");
        ArchiveFiles.write(out, metadata, gzip, progress, (writer, notify) -> {
            try {
                scan(raw,0,size,(index,text) -> {
                    if ((index & 255)==0) notify.update(index);
                    if (index>0) writer.write(',');
                    // Verify the entire row before including it in the backup.
                    writer.write(StoredMessage.checked(text));
                });
            } catch (JSONException invalid) { throw new java.io.IOException(invalid); }
        });
        if (version != database.writes.get() || !raw.equals(prefs.getString(key, "")))
            throw new JSONException("备份期间聊天记录有变化，请重试");
    }

    public int count(String id) throws JSONException {
        String raw = prefs.getString(prefix + id, "");
        if (!raw.startsWith(PREFIX)) return raw.isEmpty() ? 0 : new JSONArray(raw).length();
        return database.count(raw);
    }

    // Loading is explicit, so a broken database can never silently turn into an empty save.
    public void load(String id, List<JSONObject> log) throws JSONException {
        failed = id;
        log.clear();
        generation++;
        String raw = prefs.getString(prefix + id, "");
        if (raw.startsWith(PREFIX) && log instanceof PagedChat) {
            int size = count(id);
            long end = DatabaseUtils.longForQuery(database.getReadableDatabase(),
                    "SELECT MAX(seq) FROM lines WHERE chat=?", new String[]{raw});
            if (size <= 0 || end != size - 1) throw new JSONException("聊天记录不连续");
            ((PagedChat)log).open(size, reader(raw), () -> failed = id);
            ((PagedChat)log).hints(database.hints(raw));
        } else {
            JSONArray rows = read(id);
            for (int i = 0; i < rows.length(); i++) log.add(rows.getJSONObject(i));
        }
        failed = null;
        retryFull = null;
        if (log.size() >= THRESHOLD) schedule(id, raw, log);
    }

    private void attach(List<JSONObject> log, String token, String id) {
        if (log instanceof PagedChat) {
            ((PagedChat)log).persisted(reader(token), () -> failed = id);
            ((PagedChat)log).hints(database.hints(token));
        }
    }

    private void schedule(String id, String raw, List<JSONObject> log) {
        long revision = generation;
        int version = log instanceof PagedChat ? ((PagedChat)log).revision() : 0;
        if (raw.isEmpty() || raw.startsWith(PREFIX)) return;
        String key = prefix + id;
        migration.afterBackup(id, raw, () -> {
            if (!raw.equals(prefs.getString(key, null))) return;
            String token = PREFIX + UUID.randomUUID();
            try {
                JSONArray source = ArchiveBackup.storedArray(raw);
                replace(token, 0, source.length(), source::getJSONObject, true);
                int length = source.length();
                verify(token, source, null);
                main.post(() -> {
                    // A switched activity may have reused the same list for another archive.
                    if (raw.equals(prefs.getString(key, null))) {
                        prefs.edit().putString(key, token).apply();
                        if (revision == generation && log.size() == length && log instanceof PagedChat
                                && version == ((PagedChat)log).revision()) attach(log, token, id);
                    } else discard(token);
                });
            } catch (RuntimeException | JSONException | OutOfMemoryError | StackOverflowError unavailable) {
                // Original JSON is still authoritative. Retry on the next load or save.
                discard(token);
            }
        });
    }

    public boolean unreadable(String id) { return id.equals(failed); }

    /** A favorite or text edit does not change positions or other messages. */
    public void update(String id, List<JSONObject> messages, JSONObject message) throws JSONException {
        int index = messages.indexOf(message);
        if (index < 0 || unreadable(id)) throw new JSONException("原消息已变化");
        String token = prefs.getString(prefix + id, "");
        if (!token.startsWith(PREFIX) || id.equals(retryFull)) {
            save(id, messages, false);
            if (messages instanceof PagedChat) ((PagedChat)messages).changed(index);
            return;
        }
        boolean favoriteOnly=false;
        if (messages instanceof PagedChat) {
            // Decide using the committed row, not a UI hint. A caller may edit
            // content, visibility and the favorite flag in one operation.
            JSONObject old=rows(token,index,index+1).getJSONObject(0);
            old.put("favorite",message.opt("favorite"));
            favoriteOnly=old.toString().equals(message.toString());
        }
        replace(token, index, index + 1, messages::get, false);
        if (messages instanceof PagedChat) {
            ((PagedChat)messages).changed(index,favoriteOnly);
            ((PagedChat)messages).hints(database.hints(token));
        }
    }

    public void save(String id, List<JSONObject> messages, boolean tail) throws JSONException {
        if (id.equals(failed)) throw new JSONException("原聊天未能读取，已阻止覆盖");
        String key = prefix + id;
        String raw = prefs.getString(key, "");
        if (raw.startsWith(PREFIX) && !messages.isEmpty()) {
            int from = 0;
            if (tail && !id.equals(retryFull)) {
                // Sending the next message also removes variants from the previous player turn.
                int players = 0;
                for (int i = messages.size() - 1; i >= 0; i--) {
                    JSONObject line = messages.get(i);
                    if ("user".equals(line.optString("who", line.optString("role"))) && ++players == 2) {
                        from = i;
                        break;
                    }
                }
            }
            // On failure the transaction rolls back, but the in-memory list can keep growing.
            // Repair all skipped turns and earlier edits before resuming incremental writes.
            retryFull = id;
            if (id.equals(failed)) throw new JSONException("聊天读取失败，已阻止覆盖");
            replace(raw, from, messages.size(), index -> {
                JSONObject line = messages.get(index);
                if (id.equals(failed)) throw new JSONException("聊天读取失败，已阻止覆盖");
                return line;
            }, true, messages instanceof PagedChat && ((PagedChat)messages).paged());
            retryFull = null;
            attach(messages, raw, id);
            return;
        }
        String json = new JSONArray(messages).toString();
        if (json == null) throw new JSONException("聊天记录无效");
        if (raw.startsWith(PREFIX)) clear(id, prefs.edit().putString(key, json));
        else prefs.edit().putString(key, json).apply();
        if (messages.size() >= THRESHOLD) schedule(id, json, messages);
    }

    /** Message positions are local to one conversation. Keep diary text and unknown fields,
     * but never let identical messages in a new chat reactivate old source links. */
    public boolean startFresh(String id, SharedPreferences.Editor edit) {
        String key = "diary_" + id;
        String raw = prefs.getString(key, "");
        if (!raw.isEmpty()) {
            try {
                JSONArray entries = ArchiveBackup.storedArray(raw);
                boolean changed = false;
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject diary = entries.getJSONObject(i);
                    if (PlotDiary.linked(diary.optJSONArray("sources")))
                        diary.put("memoryMode",DiaryMemory.EXCLUDED);
                    if (diary.remove("sources") != null) changed = true;
                }
                if (changed) edit.putString(key, entries.toString());
            } catch (JSONException invalid) {
                return false;
            }
        }
        String memoryKey = "memories_" + id;
        String rawMemories = prefs.getString(memoryKey, "");
        if (!rawMemories.isEmpty()) {
            try {
                JSONArray entries = ArchiveBackup.storedArray(rawMemories);
                for (int i = 0; i < entries.length(); i++) {
                    entries.getJSONObject(i).remove("sourceLine");
                    entries.getJSONObject(i).remove("sourceDigest");
                }
                edit.putString(memoryKey, entries.toString());
            } catch (JSONException invalid) { return false; }
        }
        clear(id, edit.putString(prefix + id, "[]"));
        return true;
    }

    /** The same editor also carries archive metadata, diary cursors and relation changes. */
    public void clear(String id, SharedPreferences.Editor edit) {
        memory.forget(id);
        generation++;
        String previous = prefs.getString(prefix + id, "");
        if (!previous.startsWith(PREFIX)) edit.apply();
        else if (edit.commit()) discard(previous);
        if (id.equals(failed)) failed = null;
        if (id.equals(retryFull)) retryFull = null;
    }

    // New imports have no live token until the archive list and its metadata are published together.
    String stage(JSONArray messages, ArchiveFiles.Progress progress) throws Exception {
        String token = PREFIX + UUID.randomUUID();
        boolean complete = false;
        try {
            replace(token, 0, messages.length(), i -> {
                if ((i & 255) == 0) {
                    try { progress.update(i); }
                    catch (java.io.IOException cancelled) { throw new JSONException("已取消"); }
                }
                return messages.getJSONObject(i);
            }, true);
            verify(token, messages, progress);
            complete = true;
            return token;
        } finally {
            if (!complete) discard(token);
        }
    }

    void discard(String token) {
        try {
            SQLiteDatabase db=database.getWritableDatabase();
            db.beginTransaction();
            try {
                db.delete("lines","chat=?",new String[]{token});
                database.writes.incrementAndGet();
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
        catch (RuntimeException ignored) { /* Never erase the authoritative preference. */ }
    }

    private interface Source { JSONObject at(int index) throws JSONException; }

    // 32 pieces per step stays well below older SQLite parameter limits.
    // Use one numbered slot for the shared archive token.
    private static final int BATCH=32;
    private static final String INSERT="INSERT INTO lines(chat,seq,part,data) VALUES";
    private static String blockInsert() {
        StringBuilder sql=new StringBuilder(INSERT);
        for (int i=0;i<BATCH;i++) {
            if (i>0) sql.append(',');
            sql.append("(?1,?,?,?)");
        }
        return sql.toString();
    }

    private void replace(String token, int from, int end, Source items, boolean throughEnd) throws JSONException {
        replace(token, from, end, items, throughEnd, false);
    }

    private void replace(String token, int from, int end, Source items, boolean throughEnd,
                         boolean paged) throws JSONException {
        SQLiteDatabase db = database.getWritableDatabase();
        db.beginTransaction();
        try (SQLiteStatement add=db.compileStatement(INSERT+"(?,?,?,?)");
             SQLiteStatement block=!paged && end-from>=BATCH ? db.compileStatement(blockInsert()) : null) {
            int removed = db.delete("lines", throughEnd ? "chat=? AND seq>=?" : "chat=? AND seq=?",
                    new String[]{token, String.valueOf(paged ? end : from)});
            if (!throughEnd && removed == 0) throw new JSONException("原消息不存在");
            add.bindString(1,token);
            if (block!=null) block.bindString(1,token);
            int buffered=0;
            for (int i = from; i < end; i++) {
                String json = items.at(i).toString();
                if (json == null) throw new JSONException("消息格式无效");
                // An older page can be the source of a retry. Read it before replacing it.
                if (paged) db.delete("lines", "chat=? AND seq=?", new String[]{token, String.valueOf(i)});
                // Reserve a block only when at least that many whole rows
                // remain. Additional fragments can finish a block early.
                boolean batch=block!=null && (buffered>0 || end-i>=BATCH);
                for (int pos = 0, part = 0; pos < json.length(); part++) {
                    int next = Math.min(json.length(), pos + PART);
                    if (next < json.length() && Character.isLowSurrogate(json.charAt(next))) next--;
                    SQLiteStatement write=batch ? block : add;
                    int slot=2+buffered*3;
                    write.bindLong(slot,i);
                    write.bindLong(slot+1,part);
                    write.bindString(slot+2,json.substring(pos,next));
                    if (!batch || ++buffered==BATCH) {
                        write.executeInsert();
                        buffered=0;
                        batch=false;
                    }
                    pos = next;
                }
            }
            if (buffered!=0) throw new JSONException("消息片段不完整");
            database.writes.incrementAndGet();
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private JSONArray rows(String token) throws JSONException {
        long last=DatabaseUtils.longForQuery(database.getReadableDatabase(),
                "SELECT MAX(seq) FROM lines WHERE chat=?", new String[]{token});
        if (last<0 || last>=Integer.MAX_VALUE) throw new JSONException("聊天记录序号无效");
        return rows(token,0,(int)last+1);
    }

    private interface StoredRow {
        void accept(int index,String json) throws JSONException, java.io.IOException;
    }

    // One cursor per block for sequential transfers. Limit the range so a new
    // CursorWindow never has to walk from the beginning of a long archive.
    private void scan(String token,int from,int end,StoredRow consumer) throws JSONException, java.io.IOException {
        SQLiteDatabase db=database.getReadableDatabase();
        int index=from;
        while (index<end) {
            int limit=index+Math.min(600,end-index);
            String single=null;
            StringBuilder multi=null;
            int part=0;
            try (Cursor cur=db.rawQuery(
                    "SELECT seq,part,data FROM lines WHERE chat=? AND seq>=? AND seq<? ORDER BY seq,part",
                    new String[]{token,String.valueOf(index),String.valueOf(limit)})) {
                while (cur.moveToNext()) {
                    int piece=cur.getInt(1);
                    if (piece==0 && single!=null) {
                        consumer.accept(index++,multi==null ? single : multi.toString());
                        part=0;
                        multi=null;
                    }
                    if (cur.getInt(0)!=index || piece!=part++) throw new JSONException("聊天记录不连续");
                    String value=cur.getString(2);
                    if (value==null || value.length()==0) throw new JSONException("消息片段无效");
                    if (piece==0) single=value;
                    else {
                        if (multi==null) multi=new StringBuilder(single);
                        multi.append(value);
                    }
                }
            }
            if (single!=null) consumer.accept(index++,multi==null ? single : multi.toString());
            if (index==limit) continue;
            throw new JSONException(index==from ? "聊天数据库没有对应记录" : "聊天页不完整");
        }
        if (from==index) throw new JSONException("聊天数据库没有对应记录");
    }

    // Compare the exact stored bytes after assembling every part. Re-parsing
    // and then normalizing each row could conceal a change during migration.
    private void verify(String token,JSONArray messages,ArchiveFiles.Progress progress) throws JSONException {
        int size=messages.length();
        if (size==0) return;
        PageHints hints=database.hints(token);
        java.util.Map<Integer,HistoryPages.Summary> pages=new java.util.HashMap<>();
        try {
            scan(token,0,size,(i,text)->{
                if (progress!=null && i%PagedChat.PAGE==0) progress.update(size+i);
                if (!text.equals(messages.getJSONObject(i).toString())) throw new JSONException("存档校验失败");
                if (hints!=null && (i+1)%PagedChat.PAGE==0 && pages.size()<HistoryPages.MAX_PAGES)
                    pages.put(i/PagedChat.PAGE,new HistoryPages.Summary(messages,i+1-PagedChat.PAGE));
            });
            if (hints!=null) hints.save(pages);
        } catch (java.io.IOException cancelled) { throw new JSONException("已取消"); }
    }

    private PagedChat.Reader reader(String token) {
        return new PagedChat.BodyReader() {
            public JSONArray read(int start,int end) throws JSONException {
                return rows(token,start,end);
            }
            public String[] bodies(int start,int end) throws JSONException {
                String[] result=new String[end-start];
                try { scan(token,start,end,(index,text)->result[index-start]=StoredMessage.body(text)); }
                catch (java.io.IOException impossible) { throw new AssertionError(impossible); }
                return result;
            }
        };
    }

    private JSONArray rows(String token, int from, int end) throws JSONException {
        JSONArray result=new JSONArray();
        try { scan(token,from,end,(i,text)->result.put(new JSONObject(text))); }
        catch (java.io.IOException impossible) { throw new AssertionError(impossible); }
        return result;
    }
}
