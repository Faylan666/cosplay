package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.util.JsonReader;
import android.util.JsonToken;
import android.widget.Toast;
import java.io.*;
import org.json.*;

/** One cancellable manual transfer. The destination is only opened after encoding succeeds. */
public final class ArchiveTransfer {
    private final Activity owner;
    private final AlertDialog dialog;
    private volatile boolean cancelled;
    private long nextUpdate;

    public ArchiveTransfer(Activity owner, ChatControls.Dialogs dialogs, String title) {
        this.owner = owner;
        dialog = dialogs.create().setTitle(title).setMessage("正在准备…").setCancelable(false)
                .setNegativeButton("取消", (d, w) -> cancelled = true).show();
    }

    private boolean active() {
        return !cancelled && !owner.isFinishing() && !owner.isDestroyed();
    }

    private void update(String text) throws IOException {
        if (!active()) throw new InterruptedIOException();
        long now = android.os.SystemClock.uptimeMillis();
        if (now < nextUpdate) return;
        nextUpdate = now + 150;
        owner.runOnUiThread(() -> { if (active()) dialog.setMessage(text); });
    }

    private interface Job { Runnable run() throws Exception; }

    private void run(Job job) {
        new Thread(() -> {
            try {
                Runnable done = job.run();
                owner.runOnUiThread(() -> {
                    if (!owner.isDestroyed()) dialog.dismiss();
                    done.run();
                });
            } catch (Exception | OutOfMemoryError | StackOverflowError error) {
                owner.runOnUiThread(() -> {
                    if (!active()) return;
                    dialog.dismiss();
                    toast(error instanceof Error ? "存档过大或结构过深" : "存档操作失败：" + error.getMessage());
                });
            }
        }, "archive-transfer").start();
    }

    private void toast(String text) {
        Toast.makeText(owner, text, Toast.LENGTH_LONG).show();
    }

    public void export(Uri uri, ArchiveRecovery.Source source, boolean gzip, ChatStore store, String id) {
        run(() -> {
            File tmp = File.createTempFile("archive-", ".partial", owner.getCacheDir());
            try {
                JSONObject file = source.capture();
                try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
                    store.export(id, file, out, gzip, i -> update("已打包 " + i + " 条消息"));
                }
                // Do not let a late cancel truncate an existing document.
                java.util.concurrent.CountDownLatch locked = new java.util.concurrent.CountDownLatch(1);
                owner.runOnUiThread(() -> {
                    if (active()) {
                        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
                        dialog.setMessage("正在写入文件…");
                    }
                    locked.countDown();
                });
                locked.await();
                if (!active()) return () -> {};
                try (InputStream in = new FileInputStream(tmp);
                     OutputStream out = owner.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("无法打开目标文件");
                    byte[] block = new byte[32768];
                    int n;
                    while ((n = in.read(block)) != -1) out.write(block, 0, n);
                }
            } finally { tmp.delete(); }
            return () -> { if (active()) toast("存档已备份"); };
        });
    }

    public void read(Uri uri, String app, ArchiveRecovery.Restore preview) {
        run(() -> {
            JSONObject backup;
            try (InputStream in = owner.getContentResolver().openInputStream(uri)) {
                backup = decode(in, app, i -> update("已读取 " + i + " 条消息"));
            }
            return () -> { if (active()) preview.preview(backup); };
        });
    }

    public interface Publish { void save(String token); }

    public void stage(ChatStore store, JSONArray messages, Publish publish) {
        run(() -> {
            int n = messages.length();
            String token = store.stage(messages, i -> update(i < n ? "正在写入 " + i + " / " + n
                    : "正在校验 " + (i - n) + " / " + n));
            return () -> {
                if (active()) publish.save(token);
                else new Thread(() -> store.discard(token)).start();
            };
        });
    }

    static JSONObject decode(InputStream in, String app, ArchiveFiles.Progress progress) throws Exception {
        try (JsonReader reader = new JsonReader(ArchiveFiles.reader(in))) {
            Object file = value(reader, 0, false, progress);
            if (!(file instanceof JSONObject) || reader.peek() != JsonToken.END_DOCUMENT)
                throw new JSONException("存档格式无效");
            return ArchiveBackup.validate((JSONObject) file, app);
        }
    }

    private static Object value(JsonReader in, int depth, boolean messages, ArchiveFiles.Progress progress)
            throws Exception {
        if (depth > 100) throw new JSONException("存档结构过深");
        switch (in.peek()) {
            case BEGIN_OBJECT:
                JSONObject object = new JSONObject();
                in.beginObject();
                while (in.hasNext()) {
                    String key = in.nextName();
                    object.put(key, value(in, depth + 1, depth == 0 && "messages".equals(key), progress));
                }
                in.endObject();
                return object;
            case BEGIN_ARRAY:
                JSONArray array = new JSONArray();
                in.beginArray();
                while (in.hasNext()) {
                    if (messages && (array.length() & 255) == 0) progress.update(array.length());
                    array.put(value(in, depth + 1, false, progress));
                }
                in.endArray();
                return array;
            case NUMBER:
                String raw = in.nextString();
                try { return Long.valueOf(raw); }
                catch (NumberFormatException decimal) { return Double.valueOf(raw); }
            case STRING: return in.nextString();
            case BOOLEAN: return in.nextBoolean();
            case NULL: in.nextNull(); return JSONObject.NULL;
            default: throw new JSONException("存档格式无效");
        }
    }
}
