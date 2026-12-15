package com.cos.common;

import android.app.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import java.util.*;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={23,34})
public class StoryDialogsTest {
    private static AlertDialog active() {
        shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void choose(int i) {
        ListView list = active().getListView();
        list.performItemClick(null, i, i);
    }

    private static void spinners(View v, List<Spinner> result) {
        if (v instanceof Spinner) result.add((Spinner)v);
        else if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i = 0; i < group.getChildCount(); i++) spinners(group.getChildAt(i), result);
        }
    }

    @Test public void confirmationExpiryAndConflict() throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        StoryBook book = new StoryBook(a.getSharedPreferences("test", 0), "archive");
        book.memories.put(StoryBook.memory(0,"我喜欢香菜。", false));
        List<JSONObject> log = Collections.singletonList(new JSONObject().put("who", "user").put("content", "我不喜欢香菜了。"));
        StoryDialogs ui = new StoryDialogs(book, () -> new AlertDialog.Builder(a), log);
        assertTrue(ui.memoryTitle().contains("1 条"));
        ui.open(false);
        choose(3); // review
        choose(0);
        List<Spinner> inputs = new ArrayList<>();
        spinners(active().getWindow().getDecorView(), inputs);
        inputs.get(1).setSelection(1);
        active().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals("替换上述旧记忆", active().getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
        assertEquals(1, book.memories.length());
        assertEquals("我喜欢香菜。", book.memories.getJSONObject(0).getString("text"));
        active().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        active();
        assertEquals("长期记忆库", ui.memoryTitle());
        assertEquals(1, book.memories.length());
        StoryBook fromDisk = new StoryBook(a.getSharedPreferences("test",0), "archive");
        long expires = fromDisk.memories.getJSONObject(0).getLong("expiresAt");
        assertTrue(expires > System.currentTimeMillis());
        assertTrue(fromDisk.context(log,false,true,expires-1).contains("提取时第 1 条"));
        assertFalse(fromDisk.context(log,false,false,expires-1).contains("提取时"));
        assertTrue(fromDisk.context(log,false,false,expires).isEmpty());
        active().dismiss();
    }

    @Test public void topicMatchingAndLockedConflict() throws Exception {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        StoryBook book = new StoryBook(a.getSharedPreferences("test", 0), "archive");
        book.memories.put(StoryBook.memory(0,"我不吃香菜。", false));
        book.memories.put(StoryBook.memory(0,"我喜欢冬天。", true));
        for(int i=0;i<8;i++) book.memories.put(StoryBook.memory(0,"旅行"+i, false));
        List<JSONObject> log = Collections.singletonList(new JSONObject().put("who", "user").put("content","点餐吧。"));
        String preview = book.context(log,false,true,System.currentTimeMillis());
        assertTrue(preview.contains("香菜") && preview.contains("相关话题 · 饮食"));
        assertTrue(preview.contains("冬天") && preview.contains("已锁定"));
        StoryDialogs ui = new StoryDialogs(book, () -> new AlertDialog.Builder(a),
                Collections.singletonList(new JSONObject().put("who","user").put("content","我讨厌冬天。")));
        ui.open(false);
        choose(3);
        choose(0);
        active().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertFalse(active().getButton(AlertDialog.BUTTON_POSITIVE).isShown());
        assertEquals(10, book.memories.length());
        active().dismiss();
    }
}
