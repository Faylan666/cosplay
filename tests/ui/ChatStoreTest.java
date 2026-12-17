package com.cos.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Looper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
@LooperMode(LooperMode.Mode.PAUSED)
public class ChatStoreTest {
    private Context context;
    private SharedPreferences prefs;
    private ChatStore store;
    private final Deque<Runnable> waitingForBackup = new ArrayDeque<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("chat-store-test", 0);
        open();
    }

    private void open() {
        store = new ChatStore(context, prefs, "log_", (id, raw, run) -> waitingForBackup.addLast(run));
    }

    private SQLiteOpenHelper helper() throws Exception {
        Field field = ChatStore.class.getDeclaredField("database");
        field.setAccessible(true);
        return (SQLiteOpenHelper)field.get(store);
    }

    @After public void close() throws Exception {
        io.shutdownNow();
        helper().close();
    }

    private static List<JSONObject> sample(int size) throws Exception {
        List<JSONObject> lines = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            JSONObject line = new JSONObject().put("who", i % 2 == 0 ? "user" : "assistant")
                    .put("name", i % 2 == 0 ? "" : "林").put("content", "第" + i + "句 🌿");
            if (i % 7 == 0) line.put("audience", new JSONArray().put("member")).put("privateTo", "member");
            lines.add(line);
        }
        return lines;
    }

    private void writeOnWorker() throws Exception {
        io.submit(waitingForBackup.removeFirst()).get(30, TimeUnit.SECONDS);
    }

    private void publish() { shadowOf(Looper.getMainLooper()).idle(); }

    private void migrate(String id, List<JSONObject> lines) throws Exception {
        store.save(id, lines, false);
        assertTrue(prefs.getString("log_" + id, "").startsWith("["));
        writeOnWorker();
        publish();
        assertTrue(prefs.getString("log_" + id, "").startsWith("@chat-v1/"));
    }

    @Test public void migrationWaitsForBackupAndPublishesOnMainThread() throws Exception {
        store.save("a", sample(119), false);
        assertTrue(waitingForBackup.isEmpty());
        assertEquals(119, store.count("a"));
        List<JSONObject> lines = sample(120);
        store.save("a", lines, true);
        String json = new JSONArray(lines).toString();
        assertEquals(json, prefs.getString("log_a", null));
        assertEquals(json, store.read("a").toString());
        assertEquals(1, waitingForBackup.size());
        writeOnWorker();
        assertEquals(json, prefs.getString("log_a", null));
        publish();
        assertTrue(prefs.getString("log_a", "").startsWith("@chat-v1/"));
        assertEquals(120, store.count("a"));
        assertEquals(json, store.read("a").toString());
    }

    @Test public void legacyLoadAndStaleJobsCannotOverwriteNewerEditsOrDeletion() throws Exception {
        prefs.edit().putString("log_a", new JSONArray(sample(124)).toString()).commit();
        List<JSONObject> loaded = new ArrayList<>();
        store.load("a", loaded);
        assertEquals(124, loaded.size());
        loaded.get(1).put("content", "备份前修改");
        store.save("a", loaded, false);
        writeOnWorker(); // launch after the preference was replaced
        publish();
        assertEquals("备份前修改", store.read("a").getJSONObject(1).getString("content"));
        writeOnWorker(); // migration verified, main thread has not published yet
        loaded.get(1).put("content", "提交前修改");
        store.save("a", loaded, false);
        publish();
        assertEquals("提交前修改", store.read("a").getJSONObject(1).getString("content"));
        writeOnWorker();
        store.clear("a", prefs.edit().remove("log_a").putInt("cursor", 0));
        publish();
        assertFalse(prefs.contains("log_a"));
        assertEquals(0, store.count("a"));
        assertEquals(0, DatabaseUtils.longForQuery(helper().getReadableDatabase(),
                "SELECT COUNT(*) FROM lines", null));
    }

    @Test public void longConversationPersistsEditsVariantsAndTailAcrossReopen() throws Exception {
        List<JSONObject> lines = sample(2000);
        migrate("a", lines);
        lines.get(3).put("favorite", true).put("content", "久远的消息");
        SQLiteDatabase db = helper().getWritableDatabase();
        db.execSQL("CREATE TRIGGER keep_others BEFORE DELETE ON lines WHEN OLD.seq != 3 BEGIN SELECT RAISE(ABORT,'unrelated row'); END");
        store.update("a", lines, lines.get(3));
        db.execSQL("DROP TRIGGER keep_others");
        assertTrue(ReplyChoices.choose(lines, 1, Arrays.asList(
                ReplyChoices.line("assistant", "林", "版本二"),
                ReplyChoices.line("narrator", "", "雨停了"))));
        store.save("a", lines, true);
        assertEquals(2001, store.count("a"));
        lines.clear();
        store.load("a", lines);
        assertEquals(2, ReplyChoices.count(lines.get(1998)));
        assertEquals("版本二", lines.get(1999).getString("content"));
        assertTrue(ReplyChoices.choose(lines, 0, null));
        store.save("a", lines, true);
        assertEquals(2000, store.count("a"));
        ReplyChoices.discard(lines.get(1998));
        lines.add(new JSONObject().put("role", "user").put("content", "继续"));
        store.save("a", lines, true);
        helper().close();
        open();
        JSONArray result = store.read("a");
        assertEquals(2001, result.length());
        assertTrue(result.getJSONObject(3).getBoolean("favorite"));
        assertFalse(result.getJSONObject(1998).has("otherReplies"));
        assertEquals(new JSONArray(lines).toString(), result.toString());
        assertTrue(waitingForBackup.isEmpty());
    }

    @Test public void giantMessageSplitsAcrossSurrogateAndCursorWindowBoundaries() throws Exception {
        List<JSONObject> lines = sample(122);
        JSONObject large = new JSONObject().put("content", "");
        int prefix = large.toString().indexOf("\"\"") + 1;
        StringBuilder body = new StringBuilder();
        while (body.length() < 65535 - prefix) body.append('风');
        body.append("🌙");
        while (body.length() < 730000) body.append("黄昏时分。");
        lines.set(0, large.put("content", body.toString()));
        migrate("a", lines);
        assertEquals(122, store.count("a"));
        assertEquals(body.toString(), store.read("a").getJSONObject(0).getString("content"));
        lines.get(0).put("content", "短消息");
        store.update("a", lines, lines.get(0));
        assertEquals("短消息", store.read("a").getJSONObject(0).getString("content"));
        assertEquals(122, DatabaseUtils.longForQuery(helper().getReadableDatabase(),
                "SELECT COUNT(*) FROM lines", null));
    }

    @Test public void isolatedArchivesAndClearCommitMetadata() throws Exception {
        migrate("a", sample(121));
        migrate("b", sample(240));
        store.clear("a", prefs.edit().remove("log_a").putString("archives", "b").putInt("cursor", 7));
        assertEquals("b", prefs.getString("archives", ""));
        assertEquals(7, prefs.getInt("cursor", -1));
        assertEquals(0, store.read("a").length());
        assertEquals(240, store.count("b"));
        store.save("b", Collections.emptyList(), false);
        assertEquals("[]", prefs.getString("log_b", ""));
        assertEquals(0, store.count("b"));
        assertEquals(0, DatabaseUtils.longForQuery(helper().getReadableDatabase(),
                "SELECT COUNT(*) FROM lines", null));
    }

    @Test public void backupRestoresBothAppsWithoutDependingOnDatabaseTokens() throws Exception {
        for (boolean group : new boolean[]{true, false}) {
            String app = group ? "coss" : "cos";
            String prefix = group ? "log_" : "history_";
            String anchor = group ? "diaryAnchor_a_林" : "diaryAnchor_a";
            helper().close();
            store = new ChatStore(context, prefs, prefix, (id, raw, run) -> waitingForBackup.addLast(run));
            List<JSONObject> lines = sample(150);
            lines.get(4).put("favorite", true);
            prefs.edit().putString("cast_a", "[{\"name\":\"林\",\"uid\":\"member\"}]")
                    .putInt(anchor, 42).putString("diary_a", "[{\"content\":\"夜雨。\"}]")
                    .putString("memories_a", "[{\"content\":\"约定\"}]").apply();
            store.save("a", lines, false);
            writeOnWorker();
            publish();
            assertTrue(prefs.getString(prefix + "a", "").startsWith("@chat-v1/"));
            lines.get(149).put("content", "迁移后的新回复");
            store.save("a", lines, true);
            JSONObject metadata = new JSONObject().put("name", "林").put("persona", "老师");
            JSONObject backup = ArchiveBackup.capture(app, metadata, prefs, "a", store);
            assertEquals(new JSONArray(lines).toString(), backup.getJSONArray("messages").toString());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ArchiveFiles.write(out, backup, true);
            JSONObject fork = PlotBranch.fork(backup, 5);
            assertEquals(5, fork.getJSONArray("messages").length());
            assertEquals(0, fork.getJSONArray("diaries").length());
            assertEquals(150, store.count("a"));
            store.clear("a", prefs.edit().remove(prefix + "a"));
            JSONObject copy = ArchiveBackup.parse(ArchiveFiles.read(new ByteArrayInputStream(out.toByteArray())), app);
            SharedPreferences.Editor editor = prefs.edit();
            ArchiveBackup.restore(copy, "b", editor);
            editor.commit();
            assertEquals(new JSONArray(lines).toString(), store.read("b").toString());
            assertEquals(42, prefs.getInt(group ? "diaryAnchor_b_林" : "diaryAnchor_b", -1));
            assertEquals(prefs.getString("diary_a", ""), prefs.getString("diary_b", ""));
            assertEquals(prefs.getString("memories_a", ""), prefs.getString("memories_b", ""));
            if (group) assertEquals(prefs.getString("cast_a", ""), prefs.getString("cast_b", ""));
            else assertEquals("老师", copy.getString("persona"));
        }
    }

    @Test public void tailSaveRepairsSkippedTurnsAfterFailedTransaction() throws Exception {
        List<JSONObject> lines = sample(120);
        migrate("a", lines);
        String original = new JSONArray(lines).toString();
        SQLiteDatabase db = helper().getWritableDatabase();
        db.execSQL("CREATE TRIGGER block_inserts BEFORE INSERT ON lines BEGIN SELECT RAISE(ABORT,'full'); END");
        lines.get(3).put("favorite", true);
        lines.addAll(sample(4));
        try {
            store.save("a", lines, false);
            fail("write should roll back");
        } catch (SQLiteException expected) {
            assertEquals(original, store.read("a").toString());
        } finally {
            db.execSQL("DROP TRIGGER block_inserts");
        }
        lines.addAll(sample(2));
        store.save("a", lines, true);
        assertEquals(new JSONArray(lines).toString(), store.read("a").toString());
    }

    @Test public void malformedLegacyHistoryIsNeverPartiallyDisplayedOrMigrated() throws Exception {
        for (String raw : new String[]{"[{},false]", "[{}]broken"}) {
            prefs.edit().putString("log_a", raw).commit();
            List<JSONObject> displayed = sample(1);
            try {
                store.load("a", displayed);
                fail("invalid messages accepted");
            } catch (JSONException expected) {
                assertTrue(displayed.isEmpty());
                assertTrue(store.unreadable("a"));
                assertEquals(raw, prefs.getString("log_a", ""));
                assertTrue(waitingForBackup.isEmpty());
            }
        }
    }

    @Test public void invalidDiaryPreventsPartialReset() throws Exception {
        migrate("a", sample(120));
        prefs.edit().putString("diary_a", "[{}]broken").putInt("progress", 7).commit();
        assertFalse(store.startFresh("a", prefs.edit().remove("progress")));
        assertEquals(120, store.count("a"));
        assertEquals(7, prefs.getInt("progress", 0));
        assertEquals("[{}]broken", prefs.getString("diary_a", ""));
    }

    @Test public void missingDatabaseRowsDoNotSilentlyEraseConversation() throws Exception {
        String token = "@chat-v1/absent";
        prefs.edit().putString("log_a", token).commit();
        try {
            store.load("a", new ArrayList<>());
            fail("missing rows accepted");
        } catch (JSONException expected) { }
        try {
            store.save("a", Collections.emptyList(), false);
            fail("unreadable archive overwritten");
        } catch (JSONException expected) { }
        assertEquals(token, prefs.getString("log_a", null));
    }
}
