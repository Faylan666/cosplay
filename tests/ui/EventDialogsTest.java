package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.lang.reflect.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23,34})
public class EventDialogsTest {
    private static AlertDialog dialog() {
        shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }
    private static void choose(int pos) {
        dialog().getListView().performItemClick(null,pos,pos);
    }
    private static void click(int button) {
        dialog().getButton(button).performClick();
    }
    private static EditText input(View v) {
        if (v instanceof EditText) return (EditText)v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i=0; i<group.getChildCount(); i++) {
                EditText result = input(group.getChildAt(i));
                if (result != null) return result;
            }
        }
        return null;
    }
    @Test public void savePrivateEventWithProvenance() throws Exception {
        SharedPreferences prefs=RuntimeEnvironment.getApplication().getSharedPreferences("coss",0);
        JSONObject line=ReplyChoices.line("user","","【2028年3月9日】我们约定在桥头见。");
        SceneAccess.stamp(line,new JSONArray().put("a"),"a");
        prefs.edit().clear().putString("key","offline").putString("archives","[{\"id\":\"x\",\"name\":\"群聊\"}]")
                .putString("cast_x","[{\"uid\":\"a\",\"name\":\"素秋\"},{\"uid\":\"b\",\"name\":\"五月\"}]")
                .putString("log_x",new JSONArray().put(line).toString()).commit();
        Activity activity=Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        Method menu=activity.getClass().getDeclaredMethod("showDiaryMenu");
        menu.setAccessible(true);
        menu.invoke(activity);
        choose(11); choose(1); choose(3);
        String text=((TextView)dialog().findViewById(android.R.id.message)).getText().toString();
        assertTrue(text.contains("私聊对象 · 素秋"));
        assertFalse(text.contains("五月"));
        click(AlertDialog.BUTTON_NEUTRAL);
        choose(3);
        click(AlertDialog.BUTTON_POSITIVE);
        dialog();
        JSONObject memory=new JSONArray(prefs.getString("memories_x","[]")).getJSONObject(0);
        assertEquals("personal",memory.getString("visibility"));
        assertEquals("a",memory.getString("ownerId"));
        assertEquals("2028-03-09",memory.getString("storyDay"));
        assertEquals(1,memory.getInt("sourceLine"));
        assertFalse(memory.getString("sourceDigest").isEmpty());
        assertEquals(new JSONArray().put(line).toString(),prefs.getString("log_x",""));
    }

    @Test public void solo() throws Exception { exercise(false); }
    @Test public void group() throws Exception { exercise(true); }

    private void exercise(boolean group) throws Exception {
        String app = group ? "coss" : "cos";
        String key = group ? "log_test" : "history_test";
        SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences(app,0);
        JSONArray messages = new JSONArray();
        for (int i=0; i<90; i++) messages.put(new JSONObject().put("who","user")
                .put("content", i==0 ? "我们初遇在车站。" : "下雨了。"));
        p.edit().putString("key","offline").putString(group?"archives":"slots","[{\"id\":\"test\",\"name\":\"林\"}]")
                .putString("cast_test","[{\"uid\":\"a\",\"name\":\"林\"}]")
                .putString(key,messages.toString()).commit();
        Activity a = group ? Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                : Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        Method menu = a.getClass().getDeclaredMethod("showDiaryMenu");
        menu.setAccessible(true);
        menu.invoke(a);
        choose(group ? 11 : 10);
        if (group) choose(0);
        assertEquals(4,dialog().getListView().getCount());
        choose(0);
        click(AlertDialog.BUTTON_POSITIVE);
        dialog();
        assertTrue(p.getBoolean(EventMemory.key("test"),false));
        choose(3);
        click(AlertDialog.BUTTON_NEUTRAL);
        choose(0);
        input(dialog().getWindow().getDecorView()).setText("我们初遇在码头。");
        click(AlertDialog.BUTTON_POSITIVE);
        dialog();
        JSONObject source = new JSONArray(p.getString(key,"")).getJSONObject(0);
        assertEquals("我们初遇在车站。",source.getString("content"));
        assertEquals("我们初遇在码头。",source.getString(EventMemory.NOTE));
        JSONObject backup = ArchiveBackup.capture(app,new JSONObject(),p,"test");
        assertEquals("我们初遇在码头。",backup.getJSONArray("messages").getJSONObject(0).getString(EventMemory.NOTE));
        choose(1);
        choose(0);
        choose(0);
        click(AlertDialog.BUTTON_POSITIVE);
        shadowOf(Looper.getMainLooper()).idle();
        Field field = a.getClass().getDeclaredField(group?"log":"history");
        field.setAccessible(true);
        JSONObject original = ((PagedChat)field.get(a)).get(0);
        assertNotNull(a.getWindow().getDecorView().findViewWithTag(original));
    }
}
