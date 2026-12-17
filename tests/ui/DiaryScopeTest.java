package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class DiaryScopeTest {
    private SharedPreferences prefs;

    private JSONObject line(String text, String target) throws Exception {
        JSONObject msg = new JSONObject().put("who","user").put("name","").put("content",text);
        SceneAccess.stamp(msg, new JSONArray().put("a"), target);
        return msg;
    }

    private JSONObject entry(String content, List<JSONObject> lines, int i) throws Exception {
        return new JSONObject().put("ownerId", "a").put("role", "林").put("content", content)
                .put("sources", DiarySource.capture(lines, i, i + 1));
    }

    private Activity launch(boolean group, List<JSONObject> lines, JSONArray diaries) {
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences(group ? "coss" : "cos", 0);
        prefs.edit().putString("key", "offline").putInt("memoryCount", 1)
                .putString(group ? "archives" : "slots", "[{\"id\":\"test\",\"name\":\"林\"}]")
                .putString("cast_test", "[{\"uid\":\"a\",\"name\":\"林\"},{\"uid\":\"b\",\"name\":\"梅\"}]")
                .putString(group ? "log_test" : "history_test", new JSONArray(lines).toString())
                .putString("diary_test", diaries.toString()).commit();
        return group ? Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                : Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
    }

    private String memory(Activity app) throws Exception {
        Field field = app.getClass().getDeclaredField("cast");
        field.setAccessible(true);
        Object role = ((List<?>)field.get(app)).get(0);
        Method method = app.getClass().getDeclaredMethod("buildMemoryBlock", role.getClass());
        method.setAccessible(true);
        return (String)method.invoke(app,role);
    }

    @Test public void privatePinnedEntryDoesNotDisplacePublicDiary() throws Exception {
        JSONObject shared = line("一起爬山", "");
        SceneAccess.stamp(shared, new JSONArray().put("a").put("b"), "");
        List<JSONObject> rows = Arrays.asList(shared, line("悄悄说", "a"), shared);
        Activity app = launch(true, rows, new JSONArray().put(entry("公开回忆", rows, 0))
                .put(entry("私密回忆", rows, 1).put("memoryMode", DiaryMemory.PINNED)));
        String prompt = memory(app);
        assertFalse(prompt.contains("私密回忆"));
        assertTrue(prompt.contains("公开回忆"));
    }

    @Test public void otherOwnersDiaryCannotBeSentToNamesake() throws Exception {
        List<JSONObject> rows = Collections.singletonList(line("你好", "a"));
        Activity app = launch(true, rows, new JSONArray()
                .put(entry("别人的日记", rows, 0).put("ownerId", "b")));
        assertFalse(memory(app).contains("别人的日记"));
    }

    @Test public void removingMemberRetainsLegacyDiaryWithOriginalIdentity() throws Exception {
        List<JSONObject> rows = Collections.singletonList(line("早安", "a"));
        JSONObject old = entry("旧日记", rows, 0).put("custom", 42);
        old.remove("ownerId");
        Activity app = launch(true, rows, new JSONArray().put(old));
        prefs.edit().putInt("diaryAnchor_test_林", 1).putInt("diaryAnchor_test_梅", 1)
                .putString("diaryStyles_test", "{\"林\":1,\"梅\":2}").commit();
        Method show = app.getClass().getDeclaredMethod("showRoleActions", int.class);
        show.setAccessible(true);
        show.invoke(app, 0);
        android.widget.ListView options = ShadowAlertDialog.getLatestAlertDialog().getListView();
        options.performItemClick(null, options.getCount() - 1, 0);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        JSONObject retained = new JSONArray(prefs.getString("diary_test", "[]")).getJSONObject(0);
        assertEquals("a", retained.getString("ownerId"));
        assertEquals(42, retained.getInt("custom"));
        assertFalse(prefs.contains("diaryAnchor_test_林"));
        assertEquals(1, prefs.getInt("diaryAnchor_test_梅", -1));
        JSONObject styles = new JSONObject(prefs.getString("diaryStyles_test", "{}"));
        assertFalse(styles.has("林"));
        assertEquals(2, styles.getInt("梅"));
    }

    private void clear(boolean group) throws Exception {
        List<JSONObject> rows = Collections.singletonList(line("晚安", "a"));
        Activity app = launch(group, rows, new JSONArray().put(entry("旧日记", rows, 0).put("custom", 42)));
        Method clear = app.getClass().getDeclaredMethod(group ? "confirmClearLog" : "confirmNewChat");
        clear.setAccessible(true);
        clear.invoke(app);
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("[]", prefs.getString(group ? "log_test" : "history_test", ""));
        JSONObject diary = new JSONArray(prefs.getString("diary_test", "[]")).getJSONObject(0);
        assertEquals("旧日记", diary.getString("content"));
        assertEquals(42, diary.getInt("custom"));
        JSONObject repeated = line("晚安", "");
        SceneAccess.stamp(repeated, new JSONArray().put("a").put("b"), "");
        assertEquals(0, DiarySource.resolve(Collections.singletonList(repeated),
                diary.optJSONArray("sources"), "林", group).length());
    }

    @Test public void soloNewChatDetachesOldSources() throws Exception { clear(false); }
    @Test public void groupNewChatDetachesOldSources() throws Exception { clear(true); }
}
