package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Color;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** The device handles authentication. Never save an unlocked state across creation. */
public final class ChatPrivacy {
    private static final int VERIFY = 8211;
    private static final int UNLOCK = 1, ENABLE = 2, DISABLE = 3;
    private final Activity activity;
    private final SharedPreferences prefs;
    private final Set<Dialog> dialogs = Collections.newSetFromMap(new WeakHashMap<Dialog, Boolean>());
    private GlassTheme glass;
    public void theme(GlassTheme theme) { glass = theme.active() ? theme : null; }
    private View chat;
    private LinearLayout cover;
    private boolean locked, pendingSecure;
    private int pending;

    public ChatPrivacy(Activity activity, Bundle state) {
        this.activity = activity;
        prefs = activity.getSharedPreferences("chatPrivacy", Context.MODE_PRIVATE);
        locked = enabled();
        if (state != null) {
            pending = state.getInt("privacyRequest");
            pendingSecure = state.getBoolean("privacySecure");
        }
        secure(activity.getWindow());
    }

    private boolean enabled() { return prefs.getBoolean("lock", false); }
    public boolean locked() { return locked; }

    private void secure(Window window) {
        int flag = WindowManager.LayoutParams.FLAG_SECURE;
        if (enabled() || prefs.getBoolean("secure", false)) window.addFlags(flag);
        else window.clearFlags(flag);
    }

    public void attach() {
        ViewGroup content = activity.findViewById(android.R.id.content);
        chat = content.getChildAt(0);
        cover = new LinearLayout(activity);
        cover.setOrientation(LinearLayout.VERTICAL);
        cover.setGravity(Gravity.CENTER);
        TextView label = new TextView(activity);
        label.setText("聊天已锁定");
        label.setTextSize(20);
        if (glass != null) {
            cover.setBackgroundColor(glass.page);
            label.setTextColor(glass.ink);
        } else if (chat.getBackground() instanceof ColorDrawable) {
            int color = ((ColorDrawable) chat.getBackground()).getColor();
            cover.setBackgroundColor(color);
            label.setTextColor(Color.green(color) < 128 ? Color.WHITE : Color.BLACK);
        }
        cover.addView(label);
        Button unlock = new Button(activity);
        unlock.setText("验证设备锁屏密码");
        unlock.setOnClickListener(v -> verify(UNLOCK, false));
        cover.addView(unlock);
        content.addView(cover, -1, -1);
        refresh();
    }

    // Dialogs have separate windows. Include both dialogs open on pause and
    // dialogs created later by a pending file import or model response.
    public AlertDialog.Builder dialog(int theme) {
        return new AlertDialog.Builder(activity, theme) {
            @Override public AlertDialog create() { return protect(super.create()); }
        };
    }

    public <T extends Dialog> T protect(T dialog) {
        dialogs.add(dialog);
        dialog.setOnShowListener(d -> {
            if (locked) dialog.hide();
            if (glass != null && dialog instanceof AlertDialog && !(dialog instanceof android.app.DatePickerDialog))
                glass.dialog((AlertDialog)dialog);
        });
        refreshDialog(dialog);
        return dialog;
    }

    // Dialog.show() may be called again after dismiss(), even while locked.
    // Protect the window before its first frame, independent of onShow callbacks.
    private void refreshDialog(Dialog dialog) {
        Window window = dialog.getWindow();
        secure(window);
        WindowManager.LayoutParams params = window.getAttributes();
        int mask = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (locked) {
            params.alpha = 0;
            params.flags |= mask;
            window.setAttributes(params);
            dialog.hide();
        } else if (params.alpha == 0) {
            params.alpha = 1;
            params.flags &= ~mask;
            window.setAttributes(params);
            View decor = window.peekDecorView();
            if (decor != null && decor.getVisibility() == View.GONE) decor.setVisibility(View.VISIBLE);
        }
    }

    private void refresh() {
        secure(activity.getWindow());
        chat.setVisibility(locked ? View.INVISIBLE : View.VISIBLE);
        cover.setVisibility(locked ? View.VISIBLE : View.GONE);
        for (Dialog dialog : dialogs) refreshDialog(dialog);
    }

    public void pause() {
        if (!enabled() || locked) return;
        locked = true;
        InputMethodManager ime = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (ime != null) ime.hideSoftInputFromWindow(chat.getWindowToken(), 0);
        refresh();
    }

    public boolean back() {
        if (!locked) return false;
        if (!activity.moveTaskToBack(true)) activity.finish();
        return true;
    }

    public void save(Bundle state) {
        state.putInt("privacyRequest", pending);
        state.putBoolean("privacySecure", pendingSecure);
    }

    @SuppressWarnings("deprecation")
    private void verify(int action, boolean secure) {
        KeyguardManager device = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
        try {
            Intent intent = device == null || !device.isDeviceSecure() ? null
                    : device.createConfirmDeviceCredentialIntent("验证身份", "请使用本机锁屏凭据");
            if (intent == null) {
                toast("请先到系统设置中配置锁屏密码、图案或 PIN，再返回验证。");
                return;
            }
            pending = action;
            pendingSecure = secure;
            activity.startActivityForResult(intent, VERIFY);
        } catch (RuntimeException unavailable) {
            pending = 0;
            toast("无法打开系统身份验证，请检查设备的锁屏设置。");
        }
    }

    public boolean result(int request, int result) {
        if (request != VERIFY) return false;
        int action = pending;
        pending = 0;
        if (action == 0 || result != Activity.RESULT_OK) return true;
        if (action == ENABLE || action == DISABLE) {
            prefs.edit().putBoolean("lock", action == ENABLE).putBoolean("secure", pendingSecure).apply();
            toast(action == ENABLE ? "已开启应用锁" : "已关闭应用锁");
        }
        locked = false;
        refresh();
        return true;
    }

    private void toast(String text) { Toast.makeText(activity, text, Toast.LENGTH_LONG).show(); }

    public void addSettings(LinearLayout parent, ChatControls.Dialogs dialogs) {
        Button button = new Button(parent.getContext());
        button.setText("隐私与应用锁");
        parent.addView(button);
        button.setOnClickListener(v -> {
            AlertDialog.Builder dialog = dialogs.create();
            LinearLayout box = new LinearLayout(dialog.getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
            box.setPadding(pad, 0, pad, 0);
            CheckBox lock = new CheckBox(box.getContext());
            lock.setText("应用锁");
            lock.setChecked(enabled());
            box.addView(lock);
            CheckBox secure = new CheckBox(box.getContext());
            secure.setText("防截屏与最近任务预览保护");
            boolean previous = prefs.getBoolean("secure", false);
            secure.setChecked(previous || enabled());
            secure.setEnabled(!enabled());
            lock.setOnCheckedChangeListener((b, checked) -> {
                secure.setEnabled(!checked);
                secure.setChecked(checked || previous);
            });
            box.addView(secure);
            dialog.setTitle("隐私与应用锁")
                    .setMessage("开启应用锁后，每次打开应用或从后台返回（含选图和选文件）都需验证设备锁屏凭据，并自动开启防截屏。\n\n设置在此处立即保存。应用锁不会加密存档或导出文件。")
                    .setView(box).setNegativeButton("取消", null)
                    .setPositiveButton("应用", (d, which) -> {
                        if (lock.isChecked() != enabled()) {
                            verify(lock.isChecked() ? ENABLE : DISABLE, lock.isChecked() ? previous : secure.isChecked());
                        } else if (!enabled()) {
                            prefs.edit().putBoolean("secure", secure.isChecked()).apply();
                            refresh();
                        }
                    }).show();
        });
    }
}
