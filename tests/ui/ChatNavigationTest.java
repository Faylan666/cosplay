import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.view.WindowManager;
import org.robolectric.android.controller.ActivityController;
import android.content.Context;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import com.cos.common.DiarySource;
import com.cos.common.ArchiveBackup;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class ChatNavigationTest {
    private static Object field(Activity app, String key) throws Exception {
        Field f = app.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f.get(app);
    }

    private static void call(Activity app, String key) throws Exception {
        Method m = app.getClass().getDeclaredMethod(key);
        m.setAccessible(true);
        m.invoke(app);
    }

    private static <T extends View> T find(View view, Class<T> type, String text) {
        if (type.isInstance(view) && (text == null ||
                view instanceof TextView && text.contentEquals(((TextView)view).getText()))) return type.cast(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                T child = find(group.getChildAt(i), type, text);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static void idle() { shadowOf(Looper.getMainLooper()).idle(); }

    private static void toggle(TextView text, String action) {
        assertTrue(text.performLongClick());
        idle();
        ListView list = ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertEquals(action, list.getItemAtPosition(4));
        list.performItemClick(null, 4, 4);
        idle();
    }

    private static void waitFor(ListView list, int count) throws Exception {
        for (int attempt = 0; attempt < 100; attempt++) {
            idle();
            if (list.getCount() == count) return;
            Thread.sleep(20);
        }
        assertEquals(count, list.getCount());
    }

    @Test public void single() throws Exception { exercise(com.cos.chat.MainActivity.class, false); }
    @Test public void group() throws Exception { exercise(com.coss.group.MainActivity.class, true); }

    @Test
    @Config(shadows = com.cos.common.ChatPrivacyTest.Device.class)
    public void activityLockCoversOpenSearch() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("chatPrivacy", 0).edit().putBoolean("lock", true).commit();
        context.getSharedPreferences("cos", 0).edit().putString("key", "offline").commit();
        ActivityController<com.cos.chat.MainActivity> controller =
                Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup();
        Activity app = controller.get();
        shadowOf((KeyguardManager)app.getSystemService(Context.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
        View root = app.getWindow().getDecorView();
        TextView title = (TextView)field(app, "titleView");
        assertFalse(title.isShown());
        TextView unlock = find(root, TextView.class, "验证设备锁屏密码");
        assertTrue(unlock.isShown());
        unlock.performClick();
        Intent intent = shadowOf(app).getNextStartedActivityForResult().intent;
        shadowOf(app).receiveResult(intent, Activity.RESULT_OK, null);
        idle();
        assertTrue(title.isShown());
        assertFalse(unlock.isShown());
        title.performClick();
        idle();
        AlertDialog search = ShadowAlertDialog.getLatestAlertDialog();
        View panel = search.getWindow().getDecorView();
        assertTrue(panel.isShown());
        assertNotEquals(0, search.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
        controller.pause().stop().restart().start().resume();
        idle();
        assertFalse(panel.isShown());
        assertFalse(title.isShown());
        assertTrue(unlock.isShown());
        unlock.performClick();
        shadowOf(app).receiveResult(shadowOf(app).getNextStartedActivityForResult().intent, Activity.RESULT_OK, null);
        idle();
        assertTrue(panel.isShown());
        assertTrue(title.isShown());
        search.dismiss();
        controller.pause().stop().destroy();
    }

    @Test public void singleDiaryMoods() throws Exception { checkMoods(com.cos.chat.MainActivity.class, false); }
    @Test public void groupDiaryMoods() throws Exception { checkMoods(com.coss.group.MainActivity.class, true); }

    private void checkMoods(Class<? extends Activity> type, boolean group) throws Exception {
        String key = group ? "diary_a0" : "diary_default";
        String mood = "嘴硬、嘴硬、害羞，又高兴、害羞、安心";
        JSONArray entries = new JSONArray();
        for (int i = 0; i < 33; i++) {
            entries.put(new JSONObject().put("date", i < 2 ? "2026-12-14" : "2026-12-13")
                    .put("role", "梅").put("time", "02:11:31")
                    .put("mood", i == 0 ? mood : "嘴硬").put("content", "正文" + i));
        }
        android.content.SharedPreferences prefs = RuntimeEnvironment.getApplication()
                .getSharedPreferences(group ? "coss" : "cos", 0);
        prefs.edit().putString("key", "offline").putString(key, entries.toString()).commit();
        Activity app = Robolectric.buildActivity(type).setup().get();
        for (int step = 0; step < 2; step++) {
            call(app, "viewDiaries");
            idle();
            AlertDialog browser = ShadowAlertDialog.getLatestAlertDialog();
            View panel = browser.getWindow().getDecorView();
            ListView list = find(panel, ListView.class, null);
            assertEquals(33 - step, list.getCount());
            find(panel, EditText.class, null).setText("安心");
            waitFor(list, 1);
            ViewGroup card = (ViewGroup)list.getAdapter().getView(0, null, list);
            TextView row = (TextView)card.getChildAt(0);
            TextView excerpt = (TextView)card.getChildAt(1);
            assertEquals(2, excerpt.getMaxLines());
            assertTrue(excerpt.getText().toString().contains("正文"));
            assertEquals(1, row.getMaxLines());
            assertEquals(android.text.TextUtils.TruncateAt.END, row.getEllipsize());
            assertTrue(row.getText().toString().endsWith("嘴硬、害羞、又高兴…"));
            list.performItemClick(null, 0, 0);
            idle();
            AlertDialog detail = ShadowAlertDialog.getLatestAlertDialog();
            TextView text = detail.findViewById(android.R.id.message);
            assertTrue(text.getText().toString().contains(step == 0 ? mood : mood + "、嘴硬"));
            if (step == 0) {
                assertEquals(entries.toString(), prefs.getString(key, ""));
                detail.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                idle();
                ShadowAlertDialog.getLatestAlertDialog().getListView().performItemClick(null, 5, 5);
                idle();
                ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                JSONObject merged = new JSONArray(prefs.getString(key, "")).getJSONObject(0);
                assertEquals("正文0\n\n正文1", merged.getString("content"));
                assertEquals("嘴硬、害羞、又高兴…", merged.getString("mood"));
                assertTrue(com.cos.common.DiaryText.export(java.util.Collections.singletonList(merged))
                        .contains(mood + "、嘴硬"));
            } else detail.dismiss();
            browser.dismiss();
        }
    }

    @Test public void diarySearchUsesOriginalIndex() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        JSONArray diary = new JSONArray()
                .put(new JSONObject().put("date","2026-12-08").put("role","白").put("content","雨天"))
                .put(new JSONObject().put("date","2026-12-10").put("role","梅").put("content","First.[月光]"))
                .put(new JSONObject().put("date","2026-12-10").put("role","林").put("content","晴天"));
        context.getSharedPreferences("coss", 0).edit().putString("key","offline")
                .putString("diary_a0", diary.toString()).commit();
        Activity app = Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        Method calendar = app.getClass().getDeclaredMethod("viewDiaries", String.class);
        calendar.setAccessible(true);
        calendar.invoke(app, "2026-12-10");
        idle();
        AlertDialog browser = ShadowAlertDialog.getLatestAlertDialog();
        View panel = browser.getWindow().getDecorView();
        ListView list = find(panel, ListView.class, null);
        EditText query = find(panel, EditText.class, null);
        assertEquals(2, list.getCount());
        query.setText("雨天");
        waitFor(list, 0);
        query.setText("梅");
        waitFor(list, 1);
        assertTrue(list.getItemAtPosition(0).toString().contains("梅"));
        query.setText("");
        waitFor(list, 2);
        query.setText("first.[月光]");
        waitFor(list, 1);
        list.performItemClick(null, 0, 0);
        idle();
        AlertDialog detail = ShadowAlertDialog.getLatestAlertDialog();
        TextView body = detail.findViewById(android.R.id.message);
        assertTrue(body.getText().toString().contains("First.[月光]"));
        detail.dismiss();
        browser.dismiss();
    }

    @SuppressWarnings("unchecked")
    private void exercise(Class<? extends Activity> type, boolean group) throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(group ? "coss" : "cos", 0).edit().putString("key", "offline").commit();
        context.getSharedPreferences("chatAppearance",0).edit().putBoolean("avatars",true).putInt("actions",1).commit();
        Activity app = Robolectric.buildActivity(type).setup().get();
        List<JSONObject> messages = (List<JSONObject>)field(app, group ? "log" : "history");
        String repeated = "（抬头）看 🌙 月光";
        for (int i = 0; i < 40; i++) {
            JSONObject row = new JSONObject().put("who", group ? "assistant" : "char").put("name", "梅")
                    .put("content", i == 9 || i == 29 ? repeated : "第" + i + "条");
            if (group && i == 9) row.put("privateTo","old").put("privateName","梅");
            messages.add(row);
        }
        JSONArray refs = DiarySource.capture(messages, 9, 10);
        String render = group ? "renderLog" : "renderHistory";
        call(app, render);
        EditText draft = (EditText)field(app, "input");
        draft.setText("未发送");
        View root = app.getWindow().getDecorView();
        TextView title = (TextView)field(app, "titleView");
        TextView target = root.findViewWithTag(messages.get(9));
        toggle(target, "收藏消息");
        assertNotNull(target.getCompoundDrawablesRelative()[0]);
        call(app, group ? "loadLog" : "loadHistory");
        assertTrue(messages.get(9).optBoolean("favorite"));
        String name = group ? "coss" : "cos";
        JSONObject archive = ((JSONArray)field(app, group ? "archives" : "saveSlots")).getJSONObject(0);
        JSONObject backup = ArchiveBackup.capture(name, archive, app.getSharedPreferences(name, 0), archive.getString("id"));
        JSONObject parsed = ArchiveBackup.parse(backup.toString(), name);
        assertTrue(parsed.getJSONArray("messages").getJSONObject(9).getBoolean("favorite"));
        assertFalse(parsed.has("key"));
        assertFalse(messages.get(29).has("favorite"));
        assertEquals(1, DiarySource.resolve(messages, refs, "梅", group).length());
        call(app, render);
        idle();
        title.performClick();
        idle();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        View panel = dialog.getWindow().getDecorView();
        ListView list = find(panel, ListView.class, null);
        EditText query = find(panel, EditText.class, null);
        query.setText("没有匹配");
        query.setText("月光");
        waitFor(list, 2);
        find(panel, CheckBox.class, "只看收藏").performClick();
        waitFor(list, 1);
        String cell = ((TextView)list.getAdapter().getView(0,null,list)).getText().toString();
        assertTrue(cell.contains("第 10 条"));
        if (group) assertTrue(cell.contains("私聊 · 梅"));
        list.performItemClick(null, 0, 0);
        idle();
        target = root.findViewWithTag(messages.get(9));
        root.getViewTreeObserver().dispatchOnPreDraw();
        assertTrue("target visible after jump", target.getGlobalVisibleRect(new android.graphics.Rect()));
        Spanned highlighted = (Spanned)target.getText();
        assertEquals(repeated, highlighted.toString());
        BackgroundColorSpan[] hits = highlighted.getSpans(0, highlighted.length(), BackgroundColorSpan.class);
        assertEquals(1, hits.length);
        assertEquals(repeated.indexOf("月光"), highlighted.getSpanStart(hits[0]));
        assertEquals(1, highlighted.getSpans(0, highlighted.length(), ForegroundColorSpan.class).length);
        assertTrue(find(root, TextView.class, "返回结果").isShown());
        toggle(target, "取消收藏");
        find(root, TextView.class, "返回结果").performClick();
        idle();
        assertEquals("月光", query.getText().toString());
        waitFor(list, 0);
        String empty = "没有匹配的消息，试试其他关键词或筛选条件";
        for (int i = 0; i < 100 && find(panel, TextView.class, empty) == null; i++) {
            Thread.sleep(20);
            idle();
        }
        assertNotNull(find(panel, TextView.class, empty));
        dialog.dismiss();
        idle();
        find(root, TextView.class, "回到最新").performClick();
        idle();
        assertFalse(find(root, TextView.class, "返回结果").isShown());
        assertEquals("未发送", draft.getText().toString());
        assertFalse(messages.get(9).has("favorite"));
        title.performLongClick();
        idle();
        AlertDialog favorites = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(find(favorites.getWindow().getDecorView(), CheckBox.class, "只看收藏").isChecked());
        favorites.dismiss();
    }
}
