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

    @Test public void largeConversationLoadsOnePageAndKeepsEditsAcrossEviction() throws Exception {
        int n = RuntimeEnvironment.getApiLevel() == 34 ? 10000 : 600;
        List<JSONObject> original = sample(n);
        original.get(12).put("content", "开场消息");
        migrate("long", original);
        PagedChat log = new PagedChat();
        store.load("long", log);
        assertTrue(log.paged());
        assertEquals(n, log.size());
        assertEquals(60, log.tailSize());
        assertEquals(1, log.pagesRead());
        assertEquals(0, log.cachedPages());
        assertEquals(n - 2, ReplyChoices.player(log));
        assertEquals(24, SceneAccess.recent(log, Arrays.asList("other"), "", n, 24).size());
        DiaryBatch.pendingLabel(log, 0, null);
        assertEquals(1, log.pagesRead());
        System.out.println("SQLite " + n + " messages: startup reads " + log.pagesRead() + " page / "
                + log.tailSize() + " messages");
        log.bindWindow(5, 65);
        JSONObject edited = log.get(12);
        for (int i = 120; i < n; i += 60) log.get(i);
        assertEquals(3, log.cachedPages());
        assertSame(edited, log.get(12));
        assertEquals(12, log.indexOf(edited));
        edited.put("favorite", true).put("content", "校正后的开场消息");
        store.update("long", log, edited);
        log.bindWindow(n - 60, n);
        assertEquals("校正后的开场消息", log.get(12).getString("content"));
        assertTrue(log.get(12).getBoolean("favorite"));
        for (int i = 0; i < 91; i++) {
            log.add(ReplyChoices.line("user", "", "追加" + i));
            log.add(ReplyChoices.line("char", "林", "答复" + i));
            store.save("long", log, true);
            assertTrue(log.tailSize() < 120);
        }
        assertTrue(ReplyChoices.choose(log, 1, Collections.singletonList(ReplyChoices.line("char", "林", "另一条回复"))));
        store.save("long", log, true);
        store.load("long", log);
        assertEquals(n + 182, log.size());
        assertEquals("另一条回复", log.get(n + 181).getString("content"));
        assertTrue(ReplyChoices.choose(log, 0, null));
        assertEquals("答复90", log.get(n + 181).getString("content"));
        assertTrue(log.get(12).getBoolean("favorite"));
        assertEquals("校正后的开场消息", log.get(12).getString("content"));
        assertEquals(original.get(n / 2).toString(), log.get(n / 2).toString());
    }

    @Test public void relationshipCacheMatchesFullReplayAndSeparatesAudiences() throws Exception {
        List<JSONObject> original = sample(604);
        for (int i = 0; i < original.size(); i += 2) {
            JSONObject user = original.get(i);
            user.put("content", i % 14 == 0 ? "我讨厌你" : i % 4 == 0 ? "我会陪着你" : "你好");
            if (i % 14 == 0) original.get(i+1).put("privateTo", "member");
        }
        migrate("relationship", original);
        PagedChat log = new PagedChat();
        store.load("relationship", log);
        JSONObject base = new JSONObject();
        List<String> all = Arrays.asList("member", "other");
        for (boolean alternate : new boolean[] {false, true}) {
            for (String direct : new String[] {"", "member"}) {
                List<String> viewers = direct.isEmpty() ? all : Collections.singletonList(direct);
                List<JSONObject> full = SceneAccess.relationshipView(original, viewers, direct);
                List<JSONObject> scoped = SceneAccess.relationshipView(log, viewers, direct);
                RoleState expected = GroupRelations.promptState(base, full, "林", "member", viewers, direct, alternate);
                RoleState actual = GroupRelations.promptState(base, scoped, "林", "member", viewers, direct, alternate);
                assertEquals(expected.snapshot().toString(), actual.snapshot().toString());
                assertEquals(expected.reason, actual.reason);
            }
        }
        assertEquals(2, log.checkpoints.size());
        assertEquals(RoleState.evaluate(base, original, "林", false, false).snapshot().toString(),
                RoleState.evaluate(base, log, "林", false, false).snapshot().toString());
        int reads = log.pagesRead();
        for (int i = 0; i < 24; i++) {
            JSONObject user = ReplyChoices.line("user", "", i % 3 == 0 ? "我相信你" : "我讨厌你");
            JSONObject reply = ReplyChoices.line("char", "林", "我们和好吧");
            original.add(user); original.add(reply);
            log.add(user); log.add(reply);
            store.save("relationship", log, true);
            assertEquals(RoleState.evaluate(base, original, "林", false, false).snapshot().toString(),
                    RoleState.evaluate(base, log, "林", false, false).snapshot().toString());
        }
        assertEquals(reads, log.pagesRead());
        JSONObject old = log.get(10).put("content", "我骗了你");
        original.get(10).put("content", "我骗了你");
        store.update("relationship", log, old);
        assertTrue(log.checkpoints.isEmpty());
        assertEquals(RoleState.evaluate(base, original, "林", false, false).snapshot().toString(),
                RoleState.evaluate(base, log, "林", false, false).snapshot().toString());
    }

    @Test public void unreadablePageCannotOverwriteOriginalAndStaleMigrationCannotRebind() throws Exception {
        PagedChat log = new PagedChat();
        log.addAll(sample(320));
        store.save("a", log, true);
        writeOnWorker();
        log.clear();
        log.addAll(sample(320));
        log.get(0).put("content", "不同的存档");
        publish();
        assertFalse(log.paged());
        store.load("a", log);
        assertTrue(log.paged());
        String token = prefs.getString("log_a", "");
        helper().getWritableDatabase().execSQL("UPDATE lines SET data='{' WHERE chat=? AND seq=1", new Object[]{token});
        try {
            DiaryBatch.plan(log, 0, log.size(), 20, "林", null, 1);
            fail("a broken page must not become diary material");
        } catch (JSONException expected) { assertTrue(expected.getMessage().contains("聊天页")); }
        assertTrue(log.get(1).getString("content").contains("无法读取"));
        assertTrue(store.unreadable("a"));
        try { store.save("a", log, true); fail(); } catch (JSONException expected) {}
        assertEquals(320, store.count("a"));
    }

    @Test public void pagedRetryReadsOldRowsBeforeReplacingThem() throws Exception {
        List<JSONObject> expected = sample(423);
        migrate("recovery", expected);
        PagedChat log = new PagedChat();
        store.load("recovery", log);
        SQLiteDatabase db = helper().getWritableDatabase();
        db.execSQL("CREATE TRIGGER block_writes BEFORE INSERT ON lines BEGIN SELECT RAISE(ABORT,'full'); END");
        log.addAll(sample(10));
        try {
            store.save("recovery", log, true);
            fail("expected failed tail write");
        } catch (SQLiteException full) {
            assertEquals(new JSONArray(expected).toString(), store.read("recovery").toString());
        } finally {
            db.execSQL("DROP TRIGGER block_writes");
        }
        log.addAll(sample(6));
        expected.addAll(sample(10));
        expected.addAll(sample(6));
        store.save("recovery", log, true);
        assertEquals(new JSONArray(expected).toString(), store.read("recovery").toString());
    }

    @Test public void backgroundReplaysAreReusableAndNeverPublishedAcrossArchives() throws Exception {
        migrate("job", sample(380));
        PagedChat log = new PagedChat();
        store.load("job", log);
        JSONObject base = new JSONObject();
        for (boolean switchArchive : new boolean[] {false, true}) {
            int[] callbacks = new int[2];
            log.prepare(copy -> RoleState.evaluate(base, copy, "林", false, false),
                    () -> callbacks[0]++, () -> callbacks[1]++);
            if (switchArchive) store.load("other", log);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (callbacks[0] + callbacks[1] == 0 && System.nanoTime() < deadline) {
                Thread.sleep(5);
                publish();
            }
            if (switchArchive) {
                assertEquals(1, callbacks[1]);
                assertTrue(log.checkpoints.isEmpty());
                assertTrue(log.isEmpty());
            } else {
                assertEquals(1, callbacks[0]);
                assertEquals(1, log.checkpoints.size());
                RoleState.evaluate(base, log, "林", false, false);
                assertEquals(1, log.pagesRead());
            }
        }
    }

    @Test public void persistedBodySearchMatchesOriginalAndExportIsExactlyOneRowPerMessage() throws Exception {
        List<JSONObject> original=sample(434);
        original.get(3).put("content","旧港口 🌙");
        original.get(71).put("content","下雨了\n港口边的⚓").put("favorite",true);
        original.get(179).put("content","港口").put("otherReplies",
                new JSONArray().put(new JSONObject().put("content","隐藏分支")));
        original.get(240).put("content","\"}],\"metadata\":{},\"messages\":[{\"content\":\"港口");
        original.get(410).put("content","港口在尾页");
        migrate("projection",original);
        PagedChat log=new PagedChat();
        store.load("projection",log);
        PagedChat copy=log.snapshot();
        SearchIndex index=log.search("我","",Collections.emptyMap());
        SearchIndex.Matches hits=index.find(copy,"港口",null,false,null,index.revision());
        assertEquals(5,hits.size);
        int pos=0;
        for (int i:new int[]{410,240,179,71,3}) {
            assertEquals(i,hits.index(pos));
            assertEquals(original.get(i).getString("content").indexOf("港口"),hits.offset(pos++));
        }
        assertEquals(1,log.pagesRead());
        assertEquals(0,index.find(copy,"隐藏分支",null,false,null,index.revision()).size);
        assertEquals(71,index.find(copy,"港口",null,true,null,index.revision()).index(0));
        for (boolean gzip:new boolean[]{true,false}) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            store.export("projection",new JSONObject().put("messages",new JSONArray()),out,gzip,k->{});
            JSONObject backup=new JSONObject(ArchiveFiles.read(new ByteArrayInputStream(out.toByteArray())));
            assertEquals(1,backup.length());
            assertEquals(new JSONArray(original).toString(),backup.getJSONArray("messages").toString());
        }
    }

    @Test public void pageHintsSurviveReopeningAndRejectStaleOrDamagedData() throws Exception {
        List<JSONObject> rows=sample(647);
        rows.get(6).put("content","【第7天】下午3点，车站有风。").put("favorite",true);
        rows.get(132).put("content","次日，出发。");
        rows.get(523).put("content","未选中").put("otherReplies","隐藏版本");
        migrate("directory",rows);
        String token=prefs.getString("log_directory","");
        helper().close(); // database open and cache initialization, with no live Java index
        open();
        PagedChat log=new PagedChat();
        store.load("directory",log);
        assertNotNull(log.summary(0));
        assertEquals(1L<<6,log.summary(0).stars);
        assertEquals(1L<<6,log.summary(0).headings);
        assertEquals(1,log.pagesRead());
        assertEquals(RoleState.turnCount(rows),RoleState.turnCount(log));
        assertTrue(log.pagesRead()<=2); // last incomplete prefix
        SearchIndex search=log.search("我","",Collections.emptyMap());
        assertEquals(6,search.find(log,"车站",null,false,null,search.revision()).index(0));
        assertEquals(0,search.find(log,"隐藏版本",null,false,null,search.revision()).size);

        SQLiteDatabase db=helper().getWritableDatabase();
        // Right length, bad checksum. Another page is completely absent.
        db.execSQL("UPDATE page_hints_v1 SET data=zeroblob(length(data)) WHERE chat=? AND page=0",
                new Object[]{token});
        db.execSQL("DELETE FROM page_hints_v1 WHERE chat=? AND page=2",new Object[]{token});
        store.load("directory",log);
        assertNull(log.summary(0));
        assertNull(log.summary(120));
        PagedChat beforeEdit=log.snapshot();
        List<String> viewers=Collections.singletonList("member");
        assertEquals(new StoryDay.Clock(rows,viewers,"",null).at(rows.size()),
                new StoryDay.Clock(beforeEdit,viewers,"",null).at(rows.size()));
        assertNotNull(log.summary(0)); // repaired by the reader
        JSONObject first=log.get(6);
        first.put("content","【第22天】傍晚，到站。").remove("favorite");
        store.update("directory",log,first);
        rows.get(6).put("content","【第22天】傍晚，到站。").remove("favorite");
        beforeEdit.flushHints(); // worker captured before edit cannot write stale facts
        store.load("directory",log);
        assertNull(log.summary(0));
        assertEquals(new StoryDay.Clock(rows,viewers,"",null).at(rows.size()),
                new StoryDay.Clock(log,viewers,"",null).at(rows.size()));
        log.flushHints();
        store.load("directory",log);
        assertEquals(0L,log.summary(0).stars);
        assertEquals(1L<<6,log.summary(0).headings);
        assertEquals(0,log.search("我","",null).find(log,"车站",null,false,null,0).size);

        // A completely unindexed archive from an earlier release still works.
        db.execSQL("DELETE FROM page_hints_v1 WHERE chat=?",new Object[]{token});
        store.load("directory",log);
        assertNull(log.summary(60));
        assertEquals(RoleState.turnCount(rows),RoleState.turnCount(log));
        log.flushHints();
        store.load("directory",log);
        assertNotNull(log.summary(60));
        store.clear("directory",prefs.edit().remove("log_directory"));
        assertEquals(0,DatabaseUtils.longForQuery(db,
                "SELECT COUNT(*) FROM page_hints_v1 WHERE chat=?",new String[]{token}));
    }

    @Test public void editedCountAndMissingBoundaryRowCannotBypassContinuityChecks() throws Exception {
        migrate("gap",sample(1240));
        assertEquals(1240,store.count("gap"));
        assertEquals(1240,store.count("gap"));
        String token=prefs.getString("log_gap","");
        SQLiteDatabase db=helper().getWritableDatabase();
        db.delete("lines","chat=? AND seq=600",new String[]{token});
        assertEquals(1239,store.count("gap"));
        try { store.read("gap"); fail("hole at block boundary"); } catch (JSONException expected) {}
        try { store.load("gap",new PagedChat()); fail("stale cached count"); } catch (JSONException expected) {}
        assertTrue(store.unreadable("gap"));
        try {
            store.export("gap",new JSONObject().put("messages",new JSONArray()),
                    new ByteArrayOutputStream(),true,i->{});
            fail("incomplete backup");
        } catch (JSONException expected) {}
        assertEquals(token,prefs.getString("log_gap",""));
    }
}
