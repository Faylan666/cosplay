package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import java.lang.reflect.Method;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={23,34})
public class SecuritySettingsTest {
    private static EditText address(View v) {
        if (v instanceof EditText && ((EditText)v).getText().toString().startsWith("http"))
            return (EditText)v;
        if (v instanceof ViewGroup) {
            ViewGroup parent=(ViewGroup)v;
            for (int i=0;i<parent.getChildCount();i++) {
                EditText result=address(parent.getChildAt(i));
                if (result!=null) return result;
            }
        }
        return null;
    }

    private void exercise(boolean group) throws Exception {
        String appName=group ? "coss" : "cos";
        SharedPreferences prefs=RuntimeEnvironment.getApplication().getSharedPreferences(appName,0);
        String old="http://example.org/v1";
        prefs.edit().clear().putString("base",old).putString("key","synthetic-secret").commit();
        Activity app=group ? Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                : Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        Method open=app.getClass().getDeclaredMethod("showSettings");
        open.setAccessible(true);
        open.invoke(app);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        EditText base=address(dialog.getWindow().getDecorView());
        assertNotNull(base);
        dialog.getButton(-1).performClick();
        assertNotNull(base.getError());
        assertTrue(dialog.isShowing());
        base.setText("http://127.0.0.1:11434/v1");
        dialog.getButton(-1).performClick();
        if (Build.VERSION.SDK_INT==23) {
            assertTrue(dialog.isShowing());
            assertNotNull(base.getError());
            base.setText("https://example.org/v1");
            dialog.getButton(-1).performClick();
        }
        assertFalse(dialog.isShowing());
        assertEquals(base.getText().toString(),prefs.getString("base",""));
        JSONObject file=ArchiveBackup.capture(appName,new JSONObject().put("name","测试"),prefs,"test");
        assertFalse(file.toString().contains("synthetic-secret"));
    }

    @Test public void solo() throws Exception { exercise(false); }
    @Test public void group() throws Exception { exercise(true); }
}
