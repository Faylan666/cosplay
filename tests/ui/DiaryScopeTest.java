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

    @Test public void delayedDiaryTracksItsAuthorAcrossNameReuse() throws Exception {
        List<JSONObject> rows=Collections.singletonList(line("书店的秘密","a"));
        Activity app=launch(true,rows,new JSONArray());
        Field field=app.getClass().getDeclaredField("cast");
        field.setAccessible(true);
        List<?> cast=(List<?>)field.get(app);
        Field name=cast.get(0).getClass().getDeclaredField("name");
        name.setAccessible(true);
        DiaryBatch batch=DiaryBatch.plan(rows,0,1,20,"林","a",1,new JSONArray()).get(0);
        assertEquals("a",batch.uid);
        assertEquals("与作者私聊",batch.transcript.getJSONObject(0).getString("范围"));
        name.set(cast.get(0),"岚");
        name.set(cast.get(1),"林");
        Method finish=app.getClass().getDeclaredMethod("finishDiary",ChatApi.Request.class,
                String.class,String.class,int.class,int.class,DiaryTimestamp.class,DiaryReply.class,Exception.class);
        finish.setAccessible(true);
        DiaryReply reply=DiaryReply.parse("我会保密。");
        reply.sources=batch.sources;
        finish.invoke(app,null,"test",batch.uid,1,1,DiaryTimestamp.now(),reply,null);
        JSONArray saved=new JSONArray(prefs.getString("diary_test",""));
        assertEquals(1,saved.length());
        assertEquals("岚",saved.getJSONObject(0).getString("role"));
        assertEquals("a",saved.getJSONObject(0).getString("ownerId"));
        assertEquals(1,prefs.getInt("diaryAnchor_test_岚",-1));
        assertFalse(prefs.contains("diaryAnchor_test_林"));
        cast.remove(0);
        finish.invoke(app,null,"test",batch.uid,2,1,DiaryTimestamp.now(),DiaryReply.parse("不可交给同名成员"),null);
        assertEquals(saved.toString(),prefs.getString("diary_test",""));
    }

    @Test public void witnessIsNotTheSpeaker() throws Exception {
        JSONObject other=new JSONObject().put("who","assistant").put("name","梅")
                .put("speakerId","b").put("content","我答应转交信鸽。");
        SceneAccess.stamp(other,new JSONArray().put("a").put("b"),"");
        List<JSONObject> rows=Arrays.asList(line("我送了你一支钢笔。",""),other);
        DiaryBatch batch=DiaryBatch.plan(rows,0,2,20,"林","a",1,new JSONArray()).get(0);
        JSONObject body=DiaryPrompt.build("offline","林","",batch.transcript);
        assertEquals("群聊",batch.transcript.getJSONObject(0).getString("范围"));
        assertTrue(body.toString().contains("本段作者没有发言"));
        assertTrue(body.toString().contains("接收者不明"));
        assertTrue(body.toString().contains("旁听者"));
        assertTrue(body.toString().contains("本句没有点名日记作者"));
        assertFalse(body.toString().contains("speakerId"));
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

    @Test public void restrictedDateCannotTravelWithLaterPublicText() throws Exception {
        JSONObject shared = line("还在门口", "");
        SceneAccess.stamp(shared,new JSONArray().put("a").put("b"),"");
        List<JSONObject> rows=Arrays.asList(line("【第99天】秘密",""),shared);
        Activity app=launch(true,rows,new JSONArray().put(entry("还在门口",rows,1).put("storyDay","第99天")));
        assertFalse(memory(app).contains("第99天"));
    }

    private static void confirmAction(Activity app,String action) throws Exception {
        Method read=app.getClass().getDeclaredMethod("readDiaries",String.class);
        read.setAccessible(true);
        Object first=((List<?>)read.invoke(app,"test")).get(0);
        Method edit=app.getClass().getDeclaredMethod(action,String.class,int.class,first.getClass());
        edit.setAccessible(true);
        edit.invoke(app,"test",0,first);
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        if ("editStoryDay".equals(action)) {
            android.widget.EditText field=(android.widget.EditText)org.robolectric.Shadows.shadowOf(dialog).getView();
            field.setText("2028年2月29日");
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    private void merge(boolean group) throws Exception {
        JSONArray entries=new JSONArray();
        for (String day:new String[]{"第1天","第2天","第1天",""}) {
            entries.put(new JSONObject().put("role","林").put("ownerId","a").put("storyDay",day)
                    .put("content","内容"+entries.length()).put("date",entries.length()==2?"2027-04-02":"2027-04-01"));
        }
        Activity app=launch(group,Collections.emptyList(),entries);
        confirmAction(app,"mergeDay");
        JSONArray saved=new JSONArray(prefs.getString("diary_test","[]"));
        assertEquals(3,saved.length());
        assertEquals("内容0\n\n内容2",saved.getJSONObject(0).getString("content"));
        assertEquals("第2天",saved.getJSONObject(1).getString("storyDay"));
        assertFalse(saved.getJSONObject(2).has("storyDay"));
        confirmAction(app,"editStoryDay");
        JSONObject first=new JSONArray(prefs.getString("diary_test","[]")).getJSONObject(0);
        assertEquals("2028-02-29",first.getString("storyDay"));
        assertEquals("2027-04-01",first.getString("date"));
    }

    @Test public void groupMergeAndCorrection() throws Exception { merge(true); }
    @Test public void singleMergeAndCorrection() throws Exception { merge(false); }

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
