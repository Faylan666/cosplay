package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.util.Arrays;
import org.json.JSONArray;

/** UI for encrypted all-archive export. Passwords live only for the current operation. */
public final class SecureBackup {
    public static final int EXPORT = 3710, IMPORT = 3711;
    private static final String DAYS = "backupDays", LAST = "backupLast";
    private final Activity owner;
    private final ChatControls.Dialogs dialogs;
    private final SharedPreferences prefs;
    private final ArchiveSet set;
    private final Runnable reload;
    private volatile boolean cancelled;
    private AlertDialog progress;

    public SecureBackup(Activity owner, ChatControls.Dialogs dialogs, String app,
                        SharedPreferences prefs, ChatStore store, Runnable reload) {
        this.owner = owner;
        this.dialogs = dialogs;
        this.prefs = prefs;
        this.set = new ArchiveSet(app,prefs,store);
        this.reload = reload;
    }

    public void schedule() {
        int[] choices = {0,7,14,30};
        int checked = 0;
        for (int i=1; i<choices.length; i++) if (prefs.getInt(DAYS,0)==choices[i]) checked=i;
        dialogs.create().setTitle("打开应用时提醒备份")
                .setSingleChoiceItems(new String[]{"关闭","每 7 天","每 14 天","每 30 天"},checked,(d,i) -> {
                    prefs.edit().putInt(DAYS,choices[i]).putLong(LAST,System.currentTimeMillis()).apply();
                    d.dismiss();
                }).setNegativeButton("取消",null).show();
    }

    public void remind(Runnable open) {
        int days = prefs.getInt(DAYS,0);
        if (days<=0 || System.currentTimeMillis()-prefs.getLong(LAST,0)<days*86400000L) return;
        dialogs.create().setTitle("该备份存档了").setMessage("系统备份已关闭，建议将加密备份另存到安全的位置。")
                .setPositiveButton("去备份",(d,w) -> open.run())
                .setNegativeButton("明天提醒",(d,w) -> prefs.edit()
                        .putLong(LAST,System.currentTimeMillis()-(days-1)*86400000L).apply()).show();
    }

    private EditText password(LinearLayout layout,String hint) {
        EditText field = new EditText(owner);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setHint(hint);
        field.setSaveEnabled(false);
        field.setSingleLine(true);
        layout.addView(field);
        return field;
    }

    public void begin(Uri uri, boolean export, JSONArray list) {
        LinearLayout layout = new LinearLayout(owner);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(20*owner.getResources().getDisplayMetrics().density);
        layout.setPadding(pad,0,pad,0);
        EditText first = password(layout,export ? "设置至少 8 位密码" : "备份密码");
        EditText repeat = export ? password(layout,"再次输入密码") : null;
        AlertDialog dialog = dialogs.create().setTitle(export ? "加密备份全部存档" : "恢复加密备份")
                .setMessage(export ? "共 "+list.length()+" 份存档。包含聊天、角色、记忆、日记与剧情设置，不含图片、草稿、API Key 和应用设置。密码丢失无法找回。"
                        : "先验证完整性并预览，再决定是否创建副本。")
                .setView(layout).setNegativeButton("取消",null).setPositiveButton(export ? "备份" : "验证",null).show();
        dialog.getButton(-1).setOnClickListener(v -> {
            if (first.length() < 8) { first.setError("密码至少 8 位"); return; }
            if (repeat != null && !android.text.TextUtils.equals(first.getText(),repeat.getText())) {
                repeat.setError("两次密码不一致"); return;
            }
            char[] pass = new char[first.length()];
            first.getText().getChars(0,pass.length,pass,0);
            first.setText("");
            if (repeat != null) repeat.setText("");
            dialog.dismiss();
            String snapshot = export ? list.toString() : null;
            run(uri,pass,snapshot,null);
        });
    }

    private boolean alive() { return !owner.isDestroyed() && !owner.isFinishing(); }
    private void toast(String message) { Toast.makeText(owner,message,Toast.LENGTH_LONG).show(); }

    private void run(Uri uri, char[] pass, String snapshot, ArchiveSet.Preview preview) {
        cancelled = false;
        progress = dialogs.create().setTitle(snapshot!=null ? "加密备份" : preview==null ? "校验文件" : "创建副本")
                .setCancelable(false).setMessage("正在处理密码…").setNegativeButton("取消",(d,w) -> cancelled=true).show();
        new Thread(() -> {
            int[] shown = {-1};
            ArchiveFiles.Progress update = i -> {
                if (cancelled || !alive()) throw new InterruptedIOException();
                if (shown[0]==i) return;
                shown[0]=i;
                owner.runOnUiThread(() -> { if (alive() && !cancelled) progress.setMessage("正在处理第 "+(i+1)+" 份存档…"); });
            };
            try {
                if (snapshot!=null) {
                    export(uri,pass,new JSONArray(snapshot),update);
                    prefs.edit().putLong(LAST,System.currentTimeMillis()).apply();
                    finish("已加密备份全部存档");
                } else if (preview==null) {
                    ArchiveSet.Preview checked;
                    try (InputStream in=owner.getContentResolver().openInputStream(uri)) {
                        checked=set.inspect(in,pass,update);
                    }
                    owner.runOnUiThread(() -> confirm(uri,checked));
                } else {
                    ArchiveSet.Pending pending;
                    try (InputStream in=owner.getContentResolver().openInputStream(uri)) {
                        pending=set.stage(in,preview,update);
                    }
                    try {
                        lock();
                        pending.publish();
                    } finally { pending.discard(); }
                    owner.runOnUiThread(() -> {
                        if (!alive()) return;
                        progress.dismiss();
                        reload.run();
                        toast("已恢复 "+preview.count+" 份存档副本");
                    });
                }
            } catch (Exception | OutOfMemoryError | StackOverflowError e) {
                String reason = e instanceof EOFException ? "文件不完整" : e instanceof Error ? "存档过大或结构过深"
                        : e instanceof IOException ? e.getMessage() : "文件格式错误或设备无法处理";
                finish("操作失败，请检查文件、密码与存储空间。"+(reason==null ? "" : reason));
            } finally {
                Arrays.fill(pass,'\0');
            }
        },"encrypted-archive").start();
    }

    private void finish(String message) {
        owner.runOnUiThread(() -> {
            if (!alive() || cancelled) return;
            progress.dismiss();
            toast(message);
        });
    }

    private void confirm(Uri uri,ArchiveSet.Preview checked) {
        if (!alive() || cancelled) return;
        progress.dismiss();
        dialogs.create().setTitle("恢复预览").setMessage(checked.summary())
                .setPositiveButton("创建副本",(d,w) -> run(uri,new char[0],null,checked))
                .setNegativeButton("取消",null).show();
    }

    private void lock() throws Exception {
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        owner.runOnUiThread(() -> {
            try {
                if (alive() && !cancelled) {
                    progress.getButton(-2).setEnabled(false);
                    progress.setMessage("正在保存，请勿退出…");
                }
            } finally { ready.countDown(); }
        });
        ready.await();
        if (!alive() || cancelled) throw new InterruptedIOException();
    }

    private void export(Uri uri,char[] pass,JSONArray list,ArchiveFiles.Progress update) throws Exception {
        File file = File.createTempFile("all-", ".encrypted",owner.getCacheDir());
        try {
            EncryptedArchive written;
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file))) {
                written = set.export(out,pass,list,update);
            }
            try (InputStream in = new FileInputStream(file)) {
                set.verify(in,written,list.length(),update);
            }
            lock();
            try (OutputStream out=owner.getContentResolver().openOutputStream(uri,"wt");
                 InputStream in=new FileInputStream(file)) {
                if (out==null) throw new IOException("无法打开目标文件");
                byte[] buf = new byte[32768];
                int n;
                while ((n=in.read(buf))!=-1) out.write(buf,0,n);
            }
        } finally { file.delete(); }
    }
}
