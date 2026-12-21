package com.cos.common;

import android.app.*;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.List;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class WorldEditorTest {
    private static Object field(Activity app, String name) throws Exception {
        Field f = app.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(app);
    }

    private static Object call(Activity app, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = app.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(app, args);
    }

    private static AlertDialog latest() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void choose(AlertDialog dialog, int i) {
        ListView list = dialog.getListView();
        list.performItemClick(list.getChildAt(i), i, i);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static View find(View v, String text) {
        if (text.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())
                || v instanceof Button && text.contentEquals(((Button) v).getText())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), text);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static AlertDialog open(Activity app) throws Exception {
        call(app, "showDiaryMenu", new Class<?>[]{});
        AlertDialog menu = latest();
        ListView list = menu.getListView();
        for (int i = 0; i < list.getCount(); i++) {
            if ("世界状态".equals(list.getItemAtPosition(i))) {
                choose(menu, i);
                return latest();
            }
        }
        throw new AssertionError("missing world menu item");
    }

    @Test public void single() throws Exception { exercise(com.cos.chat.MainActivity.class, false); }
    @Test public void group() throws Exception { exercise(com.coss.group.MainActivity.class, true); }

    @SuppressWarnings("unchecked")
    private void exercise(Class<? extends Activity> type, boolean group) throws Exception {
        SharedPreferences prefs = RuntimeEnvironment.getApplication().getSharedPreferences(group ? "coss" : "cos", 0);
        prefs.edit().putString("key", "offline").commit();
        Activity app = Robolectric.buildActivity(type).setup().get();
        int slot = group ? 0 : (int) field(app, "activeSlot");
        String id = (String) (group ? call(app, "archName", new Class<?>[]{})
                : call(app, "slotId", new Class<?>[]{int.class}, slot));
        List<JSONObject> log = (List<JSONObject>) field(app, group ? "log" : "history");
        log.add(ReplyChoices.line("user", "", "刚准备吃饭"));
        log.add(ReplyChoices.line("user", "", "我在学校").put("privateTo", "hidden"));
        StoryBook book = new StoryBook(prefs, id);
        book.timeline.put(new JSONObject().put("所在地点", "旧地点"));
        book.save();

        AlertDialog editor = open(app);
        View form = editor.getWindow().getDecorView();
        EditText place = (EditText)find(form, "所在地点");
        assertEquals("旧地点", place.getText().toString());
        place.setText("新车站");
        ((EditText)find(form,"剧情日期")).setText("2028-02-28");
        find(form, "从聊天提取").performClick();
        assertEquals(1, latest().getListView().getCount());
        choose(latest(), 0);
        AlertDialog review = latest();
        assertFalse(review.getListView().isItemChecked(0));
        choose(review, 0);
        review.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        latest();
        assertEquals("刚准备吃饭", ((EditText)find(form, "未完成事件")).getText().toString());
        assertEquals(1, new StoryBook(prefs, id).timeline.length());
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        latest();
        assertEquals(2, new StoryBook(prefs, id).timeline.length());
        assertEquals(log.size(),new StoryBook(prefs,id).timeline.getJSONObject(1).getInt("dateFrom"));
        log.add(ReplyChoices.line("user","","第二天早上我仍在等车。"));
        JSONArray payload = group ? (JSONArray) call(app, "buildMessages", new Class<?>[]{String.class}, "")
                : ((JSONObject) call(app, "buildChatBody", new Class<?>[]{int.class}, slot)).getJSONArray("messages");
        String prompt = payload.getJSONObject(0).getString("content");
        assertTrue(prompt.contains("所在地点：新车站"));
        assertTrue(prompt.contains("剧情日期：2028-02-29"));
        assertFalse(prompt.contains("2028-02-28"));
        assertTrue(prompt.contains("未完成事件：刚准备吃饭"));
        assertFalse(prompt.contains("旧地点"));
        editor = open(app);
        form = editor.getWindow().getDecorView();
        find(form, "选择历史状态").performClick();
        choose(latest(), 1);
        latest().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        latest();
        assertEquals("旧地点", ((EditText)find(form, "所在地点")).getText().toString());
        editor.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        latest();
        assertEquals("新车站", new StoryBook(prefs, id).current().getString("所在地点"));
    }
}
