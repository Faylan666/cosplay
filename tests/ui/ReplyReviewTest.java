package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class ReplyReviewTest {
    private static final String ORIGINAL = "等一下。\n晚安。\n晚安。";
    private static final String REVISED = "等一下。\n早点休息。\n晚安。";
    private HttpServer server;
    private final AtomicInteger calls = new AtomicInteger();
    private volatile String received;
    private SharedPreferences prefs;
    private String key;
    private JSONObject reply;
    private View row;

    @Before public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet();
            received = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"早点休息。\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) { out.write(response); }
        });
        server.start();
    }

    @Test public void alternateUsesRenamedMemberEvenIfAnotherHasTheOriginalName() throws Exception {
        JSONObject user = new JSONObject().put("who", "user").put("content", "想睡觉")
                .put("replySpeaker", "梅");
        JSONObject old = ReplyChoices.line("assistant", "梅", ORIGINAL).put("speakerId", "a");
        JSONArray viewers = new JSONArray().put("a").put("b");
        SceneAccess.stamp(user, viewers, "");
        SceneAccess.stamp(old, viewers, "");
        SharedPreferences state = RuntimeEnvironment.getApplication().getSharedPreferences("coss", 0);
        state.edit().putString("key", "offline").putString("base", "http://127.0.0.1:" + server.getAddress().getPort())
                .putString("cast_a0", "[{\"name\":\"林\",\"uid\":\"a\"},{\"name\":\"梅\",\"uid\":\"b\"}]")
                .putString("log_a0", new JSONArray().put(user).put(old).toString()).commit();
        Activity app = Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        java.lang.reflect.Method send = app.getClass().getDeclaredMethod("sendReply", boolean.class, boolean.class);
        send.setAccessible(true);
        send.invoke(app, true, true);
        for (int i = 0; i < 500 && !state.getString("log_a0", "").contains("早点休息"); i++) {
            Thread.sleep(10);
            shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals(1, calls.get());
        JSONArray saved = new JSONArray(state.getString("log_a0", ""));
        assertEquals("林", saved.getJSONObject(1).getString("name"));
        assertEquals("a", saved.getJSONObject(1).getString("speakerId"));
        assertEquals(2, ReplyChoices.count(saved.getJSONObject(0)));
    }

    @After public void stop() { server.stop(0); }

    @SuppressWarnings("unchecked")
    private void open(boolean group) throws Exception {
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences(group ? "coss" : "cos", 0);
        key = group ? "log_a0" : "history_default";
        JSONObject user = new JSONObject().put("who", "user").put("content", "我快睡着了");
        JSONObject line = ReplyChoices.line(group ? "assistant" : "char", "梅", ORIGINAL).put("favorite", true);
        JSONArray log = new JSONArray();
        if (group) {
            JSONObject secret = new JSONObject().put("who", "user").put("content", "私下约定");
            SceneAccess.stamp(secret, new JSONArray().put("a"), "a");
            log.put(secret);
            SceneAccess.stamp(user, new JSONArray().put("a"), "");
            SceneAccess.stamp(line, new JSONArray().put("a"), "");
            line.put("speakerId", "a");
        }
        prefs.edit().putString("key", "offline").putString("base", "http://127.0.0.1:" + server.getAddress().getPort())
                .putString("cast_a0", "[{\"name\":\"梅\",\"uid\":\"a\"}]").putString("cardName", "梅")
                .putString(key, log.put(user).put(line).toString()).commit();
        Activity app = group ? Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                : Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        Field field = app.getClass().getDeclaredField(group ? "log" : "history");
        field.setAccessible(true);
        List<JSONObject> messages = (List<JSONObject>)field.get(app);
        reply = messages.get(messages.size() - 1);
        row = app.getWindow().getDecorView().findViewWithTag(reply);
    }

    private AlertDialog dialog() {
        shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private void inspect() {
        assertTrue(row.performLongClick());
        ListView menu = dialog().getListView();
        int index = menu.getCount() - 1;
        assertEquals("检查 / 局部重写", menu.getItemAtPosition(index));
        menu.performItemClick(null, index, index);
    }

    private void selectPart() {
        inspect();
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        dialog().getListView().performItemClick(null, 2, 2);
        assertTrue(shadowOf(dialog()).getMessage().toString().contains("可能产生费用"));
        assertEquals("请求预览", dialog().getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertEquals(0, calls.get());
    }

    private void assertReply(String expected) throws Exception {
        assertEquals(expected, reply.getString("content"));
        JSONArray saved = new JSONArray(prefs.getString(key, ""));
        JSONObject last = saved.getJSONObject(saved.length() - 1);
        assertEquals(expected, last.getString("content"));
        assertTrue(last.getBoolean("favorite"));
    }

    private void preview() throws Exception {
        selectPart();
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        for (int i = 0; i < 500 && !shadowOf(dialog()).getMessage().toString().contains("替换后"); i++)
            Thread.sleep(10);
        assertTrue(shadowOf(dialog()).getMessage().toString().contains(REVISED));
        assertEquals(1, calls.get());
        assertTrue(received.contains("我快睡着了"));
        assertFalse(received.contains("私下约定"));
        assertReply(ORIGINAL);
    }

    @Test public void singleCancelAndConfirmOnePart() throws Exception {
        open(false);
        selectPart();
        dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertReply(ORIGINAL);
        preview();
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        dialog();
        assertReply(REVISED);
        assertEquals(1, calls.get());
    }

    @Test public void groupKeepOriginalAndExcludeDirectMessages() throws Exception {
        open(true);
        preview();
        dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        dialog();
        assertReply(ORIGINAL);
    }

    @Test public void diaryRecordedBeforeConfirmationPreventsOverwrite() throws Exception {
        open(false);
        preview();
        prefs.edit().putInt("diaryAnchor_default", 2).commit();
        dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        dialog();
        assertReply(ORIGINAL);
    }
}
