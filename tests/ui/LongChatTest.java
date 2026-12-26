package com.cos.common;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 34)
@LooperMode(LooperMode.Mode.PAUSED)
public class LongChatTest {
    private ChatStore store;

    @org.junit.After public void closeDatabase() throws Exception {
        if (store == null) return;
        java.lang.reflect.Field database = ChatStore.class.getDeclaredField("database");
        database.setAccessible(true);
        ((android.database.sqlite.SQLiteOpenHelper) database.get(store)).close();
    }

    private static JSONObject archive(int n) throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < n; i++) {
            String text = i % 1000 == 0 ? "次日早晨，我来到了车站。我们约定在码头见面。" : "候车厅里的旅客陆续登上列车。🌧 " + i;
            if (i==1) text="我答应在金铃街给你修手表。";
            rows.put(new JSONObject().put("who", i % 2 == 0 ? "user" : "assistant").put("content", text));
        }
        return new JSONObject().put("format", "cos-archive").put("app", "cos").put("version", 1)
                .put("messages", rows).put("diaries", new JSONArray());
    }

    private static long heap() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / 1048576;
    }

    @Test public void transferAndFirstTurn() throws Exception {
        int[] sizes = Boolean.getBoolean("cos.stress") ? new int[]{50000, 100000} : new int[]{500};
        for (int n : sizes) exercise(n);
    }

    private void exercise(int n) throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("stress", 0);
        store = new ChatStore(app, prefs, "history_", (id, raw, run) -> fail());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        JSONObject data = archive(n);
        long[] peak = {heap(), 0};
        ArchiveFiles.write(out, data, true, i -> peak[0] = Math.max(peak[0], heap()));
        data = null;
        JSONObject file = ArchiveTransfer.decode(new ByteArrayInputStream(out.toByteArray()), "cos",
                i -> peak[1] = Math.max(peak[1], heap()));
        JSONArray rows = file.getJSONArray("messages");
        assertEquals(n, rows.length());
        assertTrue(rows.getJSONObject(n-1).getString("content").endsWith("🌧 " + (n-1)));
        String token = store.stage(rows, i -> peak[1] = Math.max(peak[1], heap()));
        SharedPreferences.Editor edit = prefs.edit();
        ArchiveBackup.restore(file, "test", edit, token);
        edit.commit();
        PagedChat log = new PagedChat();
        store.load("test", log);
        assertTrue(log.paged());
        long start = System.nanoTime();
        int[] done = {0};
        JSONObject base = new JSONObject();
        log.prepareTurn(null, "", null, false, 24, true, true, copy -> {
                    RoleState.evaluate(base, copy, "林", false, false);
                    PlotTrail.scan(copy,n,null,"",null);
                },
                () -> done[0]++, () -> fail("prepare"));
        long dispatch = System.nanoTime() - start;
        while (done[0] == 0 && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(180)) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals(1, done[0]);
        assertEquals("第" + ((n + 999) / 1000 + 1) + "天", new StoryDay.Clock(log,null,"",null).at(n));
        assertEquals("早晨",new StoryDay.Clock(log,null,"",null).moment(n).time);
        RoleState.evaluate(base, log, "林", false, false);
        assertNotNull(log.window.recap);
        assertNotNull(log.events);
        assertTrue(EventMemory.context(log,log,n,null,"",null,24,true,true).contains("码头"));
        assertSame(log.window.recap, StoryRecall.forTurn(log, log, n, 24));
        assertTrue(PlotTrail.scan(log,n,null,"",null).prompt("你答应过什么？",Collections.emptyMap(),24).contains("金铃街"));
        assertEquals(1, log.pagesRead());
        System.out.println(n + " rows, dispatch us=" + dispatch / 1000 + ", ready ms="
                + (System.nanoTime()-start)/1000000 + ", sampled JVM heap MiB export/import=" + Arrays.toString(peak));
        JSONObject metadata = ArchiveBackup.metadata("cos", new JSONObject(), prefs, "test");
        ByteArrayOutputStream exported = new ByteArrayOutputStream();
        store.export("test", metadata, exported, true, i -> {});
        assertEquals(0, metadata.getJSONArray("messages").length());
        if (n <= 500) {
            JSONObject restored = ArchiveTransfer.decode(new ByteArrayInputStream(exported.toByteArray()), "cos", i -> {});
            assertEquals(rows.toString(), restored.getJSONArray("messages").toString());
        }
        store.clear("test", prefs.edit().remove("history_test"));
    }

    @Test public void scopedDatesAndRecentMessagesStaySeparate() throws Exception {
        JSONArray rows = archive(500).getJSONArray("messages");
        for (int i = 2; i < rows.length(); i++)
            SceneAccess.stamp(rows.getJSONObject(i), new JSONArray().put("a"), "a");
        rows.getJSONObject(10).put("content", "三天后，我回来了。");
        PagedChat log = new PagedChat();
        log.open(500, (start, end) -> {
            JSONArray part = new JSONArray();
            for (int i = start; i < end; i++) part.put(rows.getJSONObject(i));
            return part;
        }, null);
        for (String target : new String[]{"a", "", "a"}) {
            List<String> viewers = target.isEmpty() ? Arrays.asList("a","b") : Collections.singletonList("a");
            boolean[] done = {false};
            log.prepareTurn(viewers, target, null, false, 24, false, true, copy -> {},
                    () -> done[0] = true, () -> fail("prepare"));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!done[0] && System.nanoTime() < deadline) {
                Thread.sleep(10);
                shadowOf(Looper.getMainLooper()).idle();
            }
            assertTrue(done[0]);
            assertEquals(target.isEmpty() ? "第2天" : "第5天",
                    new StoryDay.Clock(log, viewers, target, null).at(500));
            assertEquals(target.isEmpty() ? 2 : 24, SceneAccess.recent(log, viewers, target, 500, 24).size());
            assertEquals(1, log.pagesRead());
        }
        log.changed(10);
        assertNull(log.window);
        assertTrue(log.dayCursors.isEmpty());
    }

    @Test public void cancellationLeavesNoPublishedArchive() throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = app.getSharedPreferences("cancel", 0);
        store = new ChatStore(app, prefs, "history_", (id, raw, run) -> fail());
        try {
            store.stage(archive(500).getJSONArray("messages"), i -> {
                if (i >= 256) throw new InterruptedIOException();
            });
            fail("cancel ignored");
        } catch (JSONException expected) { assertEquals("已取消", expected.getMessage()); }
        assertTrue(prefs.getAll().isEmpty());
    }
}
