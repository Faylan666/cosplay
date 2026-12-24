package com.cos.common;

import android.app.Activity;
import android.content.SharedPreferences;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Collections;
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

    private static JSONArray messages(Activity app, String method, Class<?>[] types, Object... args) throws Exception {
        Method m = app.getClass().getDeclaredMethod(method, types);
        m.setAccessible(true);
        return ((JSONObject)m.invoke(app, args)).getJSONArray("messages");
    }

    @Test public void soloOrdersSelectedDiariesBeforeCurrentFacts() throws Exception {
        SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("cos", 0);
        JSONArray entries = new JSONArray().put(new JSONObject().put("content", "之前约好去南门"))
                .put(new JSONObject().put("content", "更正，改到北门"));
        p.edit().clear().putString("key", "offline").putString("slots", "[{\"id\":\"test\",\"name\":\"林\"}]")
                .putString("diary_test", entries.toString())
                .putString("history_test", new JSONArray().put(user("我们约在哪？")).toString()).commit();
        Activity app = Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        String system = messages(app, "buildChatBody", new Class<?>[]{int.class}, 0).getJSONObject(0).getString("content");
        assertTrue(system.contains("之前约好去南门"));
        assertTrue(system.indexOf("之前约好去南门") < system.indexOf("更正，改到北门"));
        assertEquals(entries.toString(), p.getString("diary_test", ""));
    }

    @Test public void soloKeepsConfirmedPlaceAfterOldSceneAndMemory() throws Exception {
        SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("cos", 0);
        p.edit().putString("key", "offline").putString("slots", "[{\"id\":\"test\",\"name\":\"林\"}]")
                .putBoolean("layersScopedV2", true).putString("scene_test", "一开始在旧码头")
                .putString("history_test", new JSONArray().put(user("我们现在在哪？")).toString()).commit();
        StoryBook book = new StoryBook(p, "test");
        book.memories.put(StoryBook.memory(1, "上周在小广场见过", true));
        book.timeline.put(new JSONObject().put("所在地点", "历史节点甲"));
        book.timeline.put(new JSONObject().put("所在地点", "竹溪公园").put("后续约定", "明天去书店")
                .put("人物状态", "林左手扭伤").put("随身物品", "林右手拿着伞"));
        book.save();
        Activity app = Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        JSONArray request = messages(app, "buildChatBody", new Class<?>[]{int.class}, 0);
        String system = request.getJSONObject(0).getString("content");
        assertTrue(system.contains("旧码头") && system.contains("小广场"));
        assertTrue(system.indexOf("所在地点：竹溪公园") > system.indexOf("旧码头"));
        assertTrue(system.indexOf("所在地点：竹溪公园") > system.indexOf("小广场"));
        assertTrue(system.contains("后续约定：明天去书店"));
        assertTrue(system.contains("林左手扭伤") && system.contains("林右手拿着伞"));
        assertTrue(system.indexOf("左右手和物品归属") > system.indexOf("林右手拿着伞"));
        assertFalse(system.contains("历史节点甲"));
        assertEquals("玩家：我们现在在哪？", request.getJSONObject(1).getString("content"));
    }

    @Test public void speakerAndStageOnlyLabelVisibleHistoryAndPreserveCurrentQuestion() throws Exception {
        String a = "member-a", b = "member-b";
        JSONObject secret = user("我告诉你的暗号是银杏。");
        SceneAccess.stamp(secret, new JSONArray().put(a), a);
        JSONObject limited = user("梅走后，集合地点改为南门。").put("limitedAudience", true);
        SceneAccess.stamp(limited, new JSONArray().put(a), "");
        JSONObject said = ReplyChoices.line("assistant", "林", "记住了。").put("speakerId", a);
        SceneAccess.stamp(said, new JSONArray().put(a), a);
        JSONObject publicLine = user("晚上再去书店。");
        SceneAccess.stamp(publicLine, new JSONArray().put(a).put(b), "");
        JSONArray data = new JSONArray().put(publicLine).put(secret).put(said).put(limited);
        String question = "还记得集合地点和暗号吗？";
        SharedPreferences p = RuntimeEnvironment.getApplication().getSharedPreferences("coss", 0);
        p.edit().putString("key", "offline").putString("archives", "[{\"id\":\"test\",\"name\":\"群聊\"}]")
                .putString("cast_test", "[{\"uid\":\"member-a\",\"name\":\"林\"},{\"uid\":\"member-b\",\"name\":\"梅\"}]")
                .putString("timeline_test", "[{\"所在地点\":\"竹溪公园\",\"后续约定\":\"晚上去书店\"}]")
                .putString("log_test", data.toString()).commit();
        Activity app = Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        Field field = app.getClass().getDeclaredField("cast");
        field.setAccessible(true);
        List<?> cast = (List<?>)field.get(app);
        Method load = app.getClass().getDeclaredMethod("loadLog");
        load.setAccessible(true);
        for (String target : new String[]{a, b, ""}) {
            JSONObject last = user(question);
            SceneAccess.stamp(last, target.isEmpty() ? new JSONArray().put(a).put(b) : new JSONArray().put(target), target);
            data.put(4, last);
            p.edit().putString("log_test", data.toString()).commit();
            load.invoke(app);
            Object speaker = cast.get(b.equals(target) ? 1 : 0);
            JSONArray msgs = messages(app, "buildSpeakerBody", new Class<?>[]{speaker.getClass(), List.class},
                    speaker, target.isEmpty() ? cast : Collections.singletonList(speaker));
            String body = msgs.toString();
            String lastText = msgs.getJSONObject(msgs.length()-1).getString("content");
            if (target.isEmpty()) assertTrue(lastText.startsWith("玩家：" + question + "\n\n【本轮公开回复要求】"));
            else assertTrue(lastText.startsWith("玩家：" + question + "\n\n【本轮私聊回复要求】"));
            if (!target.isEmpty()) assertTrue(lastText.contains("【私聊对象】现在由"+(target.equals(a)?"林":"梅")+"本人"));
            else assertFalse(lastText.contains("【私聊对象】"));
            assertFalse(body.contains(a) || body.contains(b));
            assertTrue(body.contains("【群聊】玩家：晚上再去书店。") && body.contains("所在地点：竹溪公园"));
            assertEquals(target.isEmpty(), body.contains("多人聊天的群里"));
            assertEquals(target.equals(a), body.contains("【私聊】玩家：我告诉你的暗号是银杏。"));
            assertEquals(target.equals(a), body.contains("【私聊】林：记住了。"));
            assertEquals(target.equals(a), body.contains("【群聊·你在场】玩家：梅走后，集合地点改为南门。"));
            if (!a.equals(target)) assertFalse(body.contains("银杏") || body.contains("南门"));
            if (target.isEmpty()) {
                String stage = messages(app, "buildStageBody", new Class<?>[]{List.class}, cast).toString();
                assertTrue(stage.contains("所在地点：竹溪公园") && stage.contains("共同可见"));
                assertFalse(stage.contains("银杏") || stage.contains("南门") || stage.contains("记住了"));
            }
            assertEquals(data.toString(), p.getString("log_test", ""));
        }
    }
}
