package com.cos.common;

import android.app.Activity;
import android.content.SharedPreferences;
import java.lang.reflect.Method;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class RecallPayloadTest {
    private static JSONObject user(String text) throws Exception {
        return new JSONObject().put("who", "user").put("content", text);
    }

    private static JSONArray archive() throws Exception {
        JSONArray log = new JSONArray().put(user("约定去游乐园"));
        for (int i = 0; i < 28; i++) log.put(user("路过" + i));
        log.put(user("记得吗"));
        return log;
    }

    @Test public void soloRecallIsOptInAndDoesNotModifyArchive() throws Exception {
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences("cos", 0);
        String original = archive().toString();
        prefs.edit().putString("key", "offline").putString("slots", "[{\"id\":\"test\",\"name\":\"林\"}]")
                .putString("history_test", original).commit();
        Activity app = Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        Method body = app.getClass().getDeclaredMethod("buildChatBody", int.class);
        body.setAccessible(true);
        assertFalse(body.invoke(app, 0).toString().contains("游乐园"));
        prefs.edit().putBoolean(StoryRecall.ENABLED, true).commit();
        assertTrue(body.invoke(app, 0).toString().contains("游乐园"));
        assertEquals(original, prefs.getString("history_test", ""));
    }

    @Test public void groupUsesOnlyCommonHistoryAndPrivateRecipientHasSeparateScope() throws Exception {
        JSONArray log = archive();
        JSONObject privateLine = user("约定去红杉林"), restricted = user("约定去紫竹院");
        SceneAccess.stamp(privateLine, new JSONArray().put("a"), "a");
        SceneAccess.stamp(restricted, new JSONArray().put("a"), "");
        log.put(1, privateLine).put(2, restricted);
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences("coss", 0);
        prefs.edit().putString("key", "offline").putBoolean(StoryRecall.ENABLED, true)
                .putString("archives", "[{\"id\":\"test\",\"name\":\"群聊\"}]")
                .putString("cast_test", "[{\"uid\":\"a\",\"name\":\"林\"},{\"uid\":\"b\",\"name\":\"梅\"}]")
                .putString("log_test", log.toString()).commit();
        Activity app = Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        Method body = app.getClass().getDeclaredMethod("buildMessages", String.class);
        body.setAccessible(true);
        String shared = body.invoke(app, "").toString();
        assertTrue(shared.contains("游乐园"));
        assertFalse(shared.contains("红杉林"));
        assertFalse(shared.contains("紫竹院"));
        Method load = app.getClass().getDeclaredMethod("loadLog");
        load.setAccessible(true);
        for (String target : new String[]{"a", "b"}) {
            JSONObject question = user("还记得吗");
            SceneAccess.stamp(question, new JSONArray().put(target), target);
            log.put(log.length() - 1, question);
            prefs.edit().putString("log_test", log.toString()).commit();
            load.invoke(app);
            String direct = body.invoke(app, "").toString();
            assertEquals(target.equals("a"), direct.contains("红杉林"));
            assertEquals(target.equals("a"), direct.contains("紫竹院"));
        }
    }
}
