package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowKeyguardManager;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34}, shadows = ChatPrivacyTest.Device.class)
public class ChatPrivacyTest {
    @Implements(KeyguardManager.class)
    public static class Device extends ShadowKeyguardManager {
        @Implementation protected Intent createConfirmDeviceCredentialIntent(CharSequence title, CharSequence message) {
            return new Intent("test.confirm");
        }
    }

    private Activity app;
    private ChatPrivacy privacy;
    private LinearLayout chat;

    private void launch(Bundle state) {
        app = Robolectric.buildActivity(Activity.class).setup().get();
        privacy = new ChatPrivacy(app, state);
        chat = new LinearLayout(app);
        app.setContentView(chat);
        privacy.attach();
        privacy.addSettings(chat, this::dialog);
    }

    private AlertDialog.Builder dialog() {
        return privacy.dialog(android.R.style.Theme_Material_Light_Dialog_Alert);
    }

    @Before public void setup() {
        launch(null);
        shadowOf((KeyguardManager) app.getSystemService(Activity.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
    }

    private static boolean secure(Window window) {
        return (window.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0;
    }

    private static TextView find(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText())) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView result = find(group.getChildAt(i), label);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private void toggle(String label) {
        find(chat, "隐私与应用锁").performClick();
        idle();
        AlertDialog settings = ShadowAlertDialog.getLatestAlertDialog();
        find(settings.getWindow().getDecorView(), label).performClick();
        settings.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    private int request() { return shadowOf(app).getNextStartedActivityForResult().requestCode; }

    private void enable() {
        toggle("应用锁");
        assertTrue(privacy.result(request(), Activity.RESULT_OK));
        assertTrue(secure(app.getWindow()));
        assertFalse(privacy.locked());
    }

    private int unlock() {
        find(app.getWindow().getDecorView(), "验证设备锁屏密码").performClick();
        return request();
    }

    @Test public void optInAndCancellation() {
        assertFalse(privacy.locked());
        assertFalse(secure(app.getWindow()));
        toggle("应用锁");
        privacy.result(request(), Activity.RESULT_CANCELED);
        privacy.pause();
        assertFalse(privacy.locked());
        enable();
        privacy.pause();
        assertTrue(privacy.locked());
        assertEquals(View.INVISIBLE, chat.getVisibility());
        int request = unlock();
        assertFalse(privacy.result(8203, Activity.RESULT_OK));
        assertTrue(privacy.locked());
        privacy.result(request, Activity.RESULT_CANCELED);
        assertTrue(privacy.locked());
        assertNull(shadowOf(app).getNextStartedActivityForResult());
        privacy.result(request, Activity.RESULT_OK);
        assertTrue(privacy.locked());
        privacy.result(unlock(), Activity.RESULT_OK);
        assertFalse(privacy.locked());
        assertEquals(View.VISIBLE, chat.getVisibility());
        toggle("应用锁");
        privacy.pause();
        privacy.result(request(), Activity.RESULT_OK);
        privacy.pause();
        assertFalse(privacy.locked());
        assertFalse(secure(app.getWindow()));
    }

    @Test public void screenGuardAndDialogs() {
        AlertDialog existing = dialog().setMessage("hidden").create();
        existing.show();
        toggle("防截屏与最近任务预览保护");
        assertTrue(secure(app.getWindow()));
        assertTrue(secure(existing.getWindow()));
        existing.dismiss();
        privacy.pause();
        assertFalse(privacy.locked());
        enable();
        existing.show();
        idle();
        AlertDialog reused = dialog().setMessage("reused").show();
        reused.dismiss();
        idle();
        privacy.pause();
        reused.show();
        assertEquals(0f, reused.getWindow().getAttributes().alpha, 0f);
        AlertDialog pending = dialog().setMessage("pending import").show();
        idle();
        assertTrue(secure(pending.getWindow()));
        assertEquals(View.GONE, pending.getWindow().getDecorView().getVisibility());
        assertEquals(View.GONE, existing.getWindow().getDecorView().getVisibility());
        privacy.result(unlock(), Activity.RESULT_OK);
        idle();
        assertEquals(View.VISIBLE, pending.getWindow().getDecorView().getVisibility());
        assertEquals(View.VISIBLE, existing.getWindow().getDecorView().getVisibility());
        assertEquals(View.VISIBLE, reused.getWindow().getDecorView().getVisibility());
        assertEquals(1f, reused.getWindow().getAttributes().alpha, 0f);
        assertEquals(1f, pending.getWindow().getAttributes().alpha, 0f);
    }

    @Test public void neverRestoreUnlockedState() {
        enable();
        Bundle state = new Bundle();
        privacy.save(state);
        launch(state);
        assertTrue(privacy.locked());
        shadowOf((KeyguardManager) app.getSystemService(Activity.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
        int request = unlock();
        privacy.save(state);
        launch(state);
        assertTrue(privacy.locked());
        privacy.result(request, Activity.RESULT_OK);
        assertFalse(privacy.locked());
    }

    @Test public void noDeviceCredential() {
        shadowOf((KeyguardManager) app.getSystemService(Activity.KEYGUARD_SERVICE)).setIsDeviceSecure(false);
        toggle("应用锁");
        privacy.pause();
        assertFalse(privacy.locked());
        assertFalse(secure(app.getWindow()));
        assertNull(shadowOf(app).getNextStartedActivityForResult());
    }
}
