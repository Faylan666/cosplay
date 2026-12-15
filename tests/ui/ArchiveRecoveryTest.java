package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class ArchiveRecoveryTest {
    private Activity app;
    private ArchiveRecovery recovery;
    private static final String ID = "存档/甲";

    @Before public void setup() {
        app = Robolectric.buildActivity(Activity.class).setup().get();
        recovery = new ArchiveRecovery(app, "cos", () -> new AlertDialog.Builder(app));
    }

    private static JSONObject archive(String name) throws JSONException {
        return new JSONObject().put("format", "cos-archive").put("version", 1).put("app", "cos")
                .put("messages", new JSONArray()).put("diaries", new JSONArray()).put("name", name);
    }

    private static void drain() throws Exception {
        Field io = ArchiveRecovery.class.getDeclaredField("IO");
        io.setAccessible(true);
        ((ExecutorService)io.get(null)).submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private File[] files() {
        return app.getNoBackupFilesDir().listFiles((dir,name) -> name.startsWith("archive-"));
    }

    private String read(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            return ArchiveBackup.parse(ArchiveFiles.read(in), "cos").getString("name");
        }
    }

    private static TextView find(View view, String prefix) {
        if (view instanceof TextView && ((TextView)view).getText().toString().startsWith(prefix))
            return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView result = find(group.getChildAt(i), prefix);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static AlertDialog latest() {
        shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private void enable() throws Exception {
        recovery.show(ID, backup -> fail());
        AlertDialog d = latest();
        find(d.getWindow().getDecorView(), "清空聊天").performClick();
        find(d.getWindow().getDecorView(), "收到新回复").performClick();
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        drain();
        assertTrue(recovery.dailyEnabled(ID));
        assertFalse(recovery.dailyEnabled("其他"));
    }

    @Test public void dailyIsOptInAndRotatesOncePerDay() throws Exception {
        recovery.afterTurn(ID, () -> archive("关闭"));
        drain();
        assertEquals(0, files().length);
        enable();
        recovery.afterTurn(ID, () -> archive("首次"));
        recovery.afterTurn(ID, () -> archive("同日"));
        drain();
        assertEquals(1, files().length);
        File file = files()[0];
        assertEquals("首次", read(file));
        assertTrue(file.setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(25)));
        recovery.afterTurn(ID, () -> archive("次日"));
        drain();
        assertEquals("次日", read(file));
        assertEquals(1, files().length);
    }

    @Test public void failedBackupDoesNotApplyChangeOrDestroyPreviousSnapshot() throws Exception {
        AtomicInteger changed = new AtomicInteger();
        recovery.before(ID, () -> archive("关闭"), changed::incrementAndGet);
        assertEquals(1, changed.get());
        assertEquals(0, files().length);
        enable();
        recovery.before(ID, () -> archive("清空前"), changed::incrementAndGet);
        drain();
        assertEquals(2, changed.get());
        recovery.before(ID, () -> { throw new JSONException("数据损坏"); }, changed::incrementAndGet);
        drain();
        assertEquals(2, changed.get());
        assertEquals(1, files().length);
        assertEquals("清空前", read(files()[0]));
        latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        drain();
        assertEquals(3, changed.get());
    }

    @Test public void localRecoveryPreviewsOnlyValidFiles() throws Exception {
        enable();
        recovery.before(ID, () -> archive("预览"), () -> {});
        drain();
        AtomicReference<JSONObject> preview = new AtomicReference<>();
        recovery.show(ID, preview::set);
        find(latest().getWindow().getDecorView(), "恢复 · 清空").performClick();
        drain();
        assertEquals("预览", preview.get().getString("name"));
        preview.set(null);
        try (FileOutputStream out = new FileOutputStream(files()[0])) {
            out.write(0);
        }
        recovery.show(ID, preview::set);
        find(latest().getWindow().getDecorView(), "恢复 · 清空").performClick();
        drain();
        assertNull(preview.get());
    }

    @Test public void newConversationReplacesOldMigrationCopyAndStaleWorkIsIgnored() throws Exception {
        recovery.migration(ID, () -> archive("旧对话"), () -> {});
        recovery.migration(ID, () -> archive("新对话").put("messages",
                new JSONArray().put(new JSONObject().put("content", "这次是新对话"))), () -> {});
        recovery.migration(ID, () -> null, () -> fail("过期任务不应执行"));
        drain();
        assertEquals(1, files().length);
        assertEquals("新对话", read(files()[0]));
    }

    @Test public void migrationKeepsFirstCopyAndForgetIsScopedToArchive() throws Exception {
        AtomicInteger migrated = new AtomicInteger();
        recovery.migration(ID, () -> { throw new JSONException("无效"); }, migrated::incrementAndGet);
        drain();
        assertEquals(0, migrated.get());
        recovery.migration(ID, () -> archive("原版"), migrated::incrementAndGet);
        recovery.migration(ID, () -> archive("重试"), migrated::incrementAndGet);
        drain();
        assertEquals(2, migrated.get());
        assertEquals("原版", read(files()[0]));
        try (FileOutputStream out = new FileOutputStream(files()[0])) {
            out.write(0);
        }
        recovery.migration(ID, () -> archive("重新备份"), migrated::incrementAndGet);
        drain();
        assertEquals(3, migrated.get());
        assertEquals("重新备份", read(files()[0]));
        enable();
        recovery.migration("其他", () -> archive("其他"), () -> {});
        recovery.afterTurn(ID, () -> archive("每日"));
        recovery.before(ID, () -> archive("清空前"), () -> {});
        drain();
        assertEquals(4, files().length);
        recovery.forget(ID);
        drain();
        assertFalse(recovery.dailyEnabled(ID));
        assertEquals(1, files().length);
        assertEquals("其他", read(files()[0]));
    }
}
