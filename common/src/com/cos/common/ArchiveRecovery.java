package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/** One rotating file per kind per archive. Serialize writes, restores and removals. */
public final class ArchiveRecovery {
    public interface Source { JSONObject capture() throws JSONException; }
    public interface Restore { void preview(JSONObject backup); }

    private static final Executor IO = Executors.newSingleThreadExecutor();
    private static final int RESET = 0, DAILY = 1, MIGRATION = 2;
    private static final String[] LABELS = {"清空或覆盖前", "定期备份", "存储升级前"};
    private static final long DAY = 86400000L;
    private final Activity owner;
    private final String app;
    private final SharedPreferences options;
    private final ChatControls.Dialogs dialogs;

    public ArchiveRecovery(Activity owner, String app, ChatControls.Dialogs dialogs) {
        this.owner = owner;
        this.app = app;
        this.dialogs = dialogs;
        options = owner.getSharedPreferences("archiveRecovery", Context.MODE_PRIVATE);
    }

    private File file(String id, int kind) {
        File dir = owner.getNoBackupFilesDir();
        if (dir == null) throw new IllegalStateException("存储不可用");
        return new File(dir, "archive-" + UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8))
                + "-" + kind + ".json.gz");
    }

    private boolean active() { return !owner.isDestroyed() && !owner.isFinishing(); }

    private void notifyUser(String message) {
        owner.runOnUiThread(() -> {
            if (active()) Toast.makeText(owner, message, Toast.LENGTH_LONG).show();
        });
    }

    private void save(File target, Source source) throws IOException, JSONException {
        File tmp = new File(target.getPath() + ".tmp");
        try {
            JSONObject archive = source.capture();
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                ArchiveFiles.write(out, archive, true);
                out.getFD().sync();
            }
            if (!tmp.renameTo(target)) throw new IOException("无法写入副本");
        } finally {
            tmp.delete();
        }
    }

    private JSONObject readBackup(File backup) throws IOException, JSONException {
        try (InputStream in = new FileInputStream(backup)) {
            return ArchiveBackup.parse(ArchiveFiles.read(in), app);
        }
    }

    /** Called before migrating a legacy archive. A cleared archive may reuse the same ID. */
    public void migration(String id, Source source, Runnable success) {
        IO.execute(() -> {
            try {
                JSONObject current = source.capture();
                if (current == null) return; // Snapshot was superseded before the worker ran.
                File backup = file(id, MIGRATION);
                if (backup.isFile()) {
                    try {
                        JSONObject prior = readBackup(backup);
                        if (!prior.getJSONArray("messages").toString().equals(current.getJSONArray("messages").toString()))
                            save(backup, () -> current);
                    } catch (IOException | JSONException corrupt) {
                        save(backup, () -> current);
                    }
                } else {
                    save(backup, () -> current);
                }
            } catch (Exception | OutOfMemoryError | StackOverflowError failure) {
                notifyUser("升级前备份失败，已保留原存储格式");
                return;
            }
            success.run();
        });
    }

    public boolean dailyEnabled(String id) {
        return options.getBoolean("daily_" + id, false);
    }

    public void afterTurn(String id, Source source) {
        if (!dailyEnabled(id)) return;
        IO.execute(() -> {
            try {
                File target = file(id, DAILY);
                long age = System.currentTimeMillis() - target.lastModified();
                if (age < 0 || age >= DAY || !target.isFile()) save(target, source);
            } catch (Exception | OutOfMemoryError | StackOverflowError failure) {
                notifyUser("定期备份失败，请检查设备空间");
            }
        });
    }

    public String notice(String id) {
        return options.getBoolean("before_" + id, false)
                ? "\n操作前将自动创建本机副本，覆盖上一份清空或覆盖前备份。"
                : "\n已有本机副本会保留，可在「备份 / 恢复存档」中清除。";
    }

    public void before(String id, Source source, Runnable change) {
        if (!options.getBoolean("before_" + id, false)) {
            change.run();
            return;
        }
        AlertDialog progress = dialogs.create().setMessage("正在备份当前存档…").setCancelable(false).show();
        IO.execute(() -> {
            boolean written;
            try {
                save(file(id, RESET), source);
                written = true;
            } catch (Exception | OutOfMemoryError | StackOverflowError failure) {
                written = false;
            }
            final boolean ok = written;
            owner.runOnUiThread(() -> {
                if (!active()) return;
                progress.dismiss();
                if (ok) change.run();
                else dialogs.create().setTitle("备份失败，原内容已保留")
                        .setMessage("请检查设备空间，或选择跳过本次备份后继续。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("跳过备份并继续", (d,w) -> change.run()).show();
            });
        });
    }

    public void forget(String id) {
        options.edit().remove("before_" + id).remove("daily_" + id).apply();
        erase(id);
    }

    private void erase(String id) {
        IO.execute(() -> {
            boolean failed = false;
            for (int i = 0; i < LABELS.length; i++) {
                try {
                    File target = file(id, i);
                    File tmp = new File(target.getPath() + ".tmp");
                    if (tmp.exists() && !tmp.delete()) failed = true;
                    if (target.exists() && !target.delete()) failed = true;
                } catch (RuntimeException failure) {
                    failed = true;
                }
            }
            if (failed) notifyUser("部分本机备份未能清除，请检查设备存储");
        });
    }

    private void read(String id, int kind, Restore restore) {
        AlertDialog progress = dialogs.create().setMessage("读取备份…").setCancelable(false).show();
        IO.execute(() -> {
            JSONObject data;
            try {
                data = readBackup(file(id, kind));
            } catch (Exception | OutOfMemoryError | StackOverflowError failure) {
                data = null;
            }
            final JSONObject result = data;
            owner.runOnUiThread(() -> {
                if (!active()) return;
                progress.dismiss();
                if (result == null) notifyUser("本机副本不可用，原存档未更改");
                else restore.preview(result);
            });
        });
    }

    public void show(String id, Restore restore) {
        AlertDialog.Builder builder = dialogs.create();
        Context context = builder.getContext();
        ScrollView scroll = new ScrollView(context);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        scroll.addView(box);
        TextView note = new TextView(context);
        note.setText("仅限当前存档。每类保留最新一份，含聊天、私聊和日记，不含接口配置和图片。副本位于应用私有目录，未加密。关闭开关不会删除已有副本。删除存档会一并删除本机副本。");
        box.addView(note);
        CheckBox before = new CheckBox(context);
        before.setText("清空聊天、清空日记或覆盖前自动备份");
        before.setChecked(options.getBoolean("before_" + id, false));
        box.addView(before);
        CheckBox daily = new CheckBox(context);
        daily.setText("收到新回复后定期备份（每 24 小时一次）");
        daily.setChecked(dailyEnabled(id));
        box.addView(daily);
        AlertDialog dialog = builder.setTitle("本机自动备份").setView(scroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d,w) -> options.edit()
                        .putBoolean("before_" + id, before.isChecked())
                        .putBoolean("daily_" + id, daily.isChecked()).apply())
                .setNeutralButton("清除副本", (d,w) -> dialogs.create().setTitle("清除本存档的所有本机备份？")
                        .setMessage("不影响当前存档或导出文件。自动备份设置保持不变。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清除", (dd,ww) -> erase(id)).show()).create();
        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int i = 0; i < LABELS.length; i++) {
            final int kind = i;
            long time;
            try { time = file(id, i).lastModified(); }
            catch (RuntimeException unavailable) { time = 0; }
            if (time == 0) continue;
            Button button = new Button(context);
            button.setText("恢复 · " + LABELS[i] + " · " + format.format(new Date(time)));
            button.setOnClickListener(v -> { dialog.dismiss(); read(id, kind, restore); });
            box.addView(button);
        }
        dialog.show();
    }
}
