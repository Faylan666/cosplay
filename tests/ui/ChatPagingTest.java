import android.app.Activity;
import android.database.sqlite.SQLiteOpenHelper;
import com.cos.common.ArchiveRecovery;
import com.cos.common.ChatStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import android.app.AlertDialog;
import android.graphics.Rect;
import android.os.Looper;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class ChatPagingTest {
    private static Object field(Activity app, String name) throws Exception {
        Field f = app.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(app);
    }

    private static <T extends View> T find(View root, Class<T> type, String text) {
        if (type.isInstance(root) && (text == null || root instanceof TextView
                && text.contentEquals(((TextView) root).getText()))) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                T found = find(group.getChildAt(i), type, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void draw(View root) {
        shadowOf(Looper.getMainLooper()).idle();
        root.getViewTreeObserver().dispatchOnPreDraw();
    }

    private static int y(View root, JSONObject message) {
        View target = root.findViewWithTag(message);
        int[] coordinates = new int[2];
        target.getLocationOnScreen(coordinates);
        return coordinates[1];
    }

    @Test public void single() throws Exception { exercise(com.cos.chat.MainActivity.class, false); }
    @Test public void group() throws Exception { exercise(com.coss.group.MainActivity.class, true); }

    @SuppressWarnings("unchecked")
    private void exercise(Class<? extends Activity> type, boolean group) throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences(group ? "coss" : "cos", 0)
                .edit().putString("key", "offline").commit();
        RuntimeEnvironment.getApplication().getSharedPreferences("chatAppearance", 0)
                .edit().putBoolean("avatars", true).commit();
        Activity app = Robolectric.buildActivity(type).setup().get();
        View root = app.getWindow().getDecorView();
        ScrollView scroll = (ScrollView)field(app, "scroll");
        LinearLayout box = (LinearLayout)field(app, "msgContainer");
        EditText draft = (EditText)field(app, "input");
        draft.setText("仍未发送");
        List<JSONObject> messages = (List<JSONObject>)field(app, group ? "log" : "history");
        for (int i = 0; i < 2000; i++) messages.add(new JSONObject().put("who", i % 3 == 0 ? "narrator" : "user")
                .put("content", "第" + i + "句").put("favorite", i == 3));
        Method render = type.getDeclaredMethod(group ? "renderLog" : "renderHistory");
        render.setAccessible(true);
        render.invoke(app);
        draw(root);
        assertTrue(box.getChildCount() <= 62);
        assertNull(root.findViewWithTag(messages.get(1939)));
        assertTrue(root.findViewWithTag(messages.get(1999)).getGlobalVisibleRect(new Rect()));
        scroll.scrollTo(0, 0);
        int top = y(root, messages.get(1940));
        View retained=root.findViewWithTag(messages.get(1942));
        find(root, TextView.class, "查看更早消息").performClick();
        draw(root);
        assertEquals(top, y(root, messages.get(1940)));
        assertSame(retained,root.findViewWithTag(messages.get(1942)));
        assertNotNull(root.findViewWithTag(messages.get(1910)));
        assertNull(root.findViewWithTag(messages.get(1999)));
        scroll.scrollTo(0, box.getHeight());
        int bottom = y(root, messages.get(1969));
        find(root, TextView.class, "查看后续消息").performClick();
        draw(root);
        assertEquals(bottom, y(root, messages.get(1969)));
        assertSame(retained,root.findViewWithTag(messages.get(1942)));
        find(root, TextView.class, "回到最新").performClick();
        draw(root);
        assertTrue(root.findViewWithTag(messages.get(1999)).getGlobalVisibleRect(new Rect()));

        ((TextView)field(app, "titleView")).performLongClick();
        draw(root);
        AlertDialog results = ShadowAlertDialog.getLatestAlertDialog();
        ListView list = find(results.getWindow().getDecorView(), ListView.class, null);
        assertEquals(1, list.getCount());
        list.performItemClick(null, 0, 0);
        draw(root);
        TextView old = root.findViewWithTag(messages.get(3));
        assertTrue(old.getGlobalVisibleRect(new Rect()));
        assertTrue(old.getText() instanceof Spanned);
        assertEquals(1, ((Spanned)old.getText()).getSpans(0, old.length(), BackgroundColorSpan.class).length);
        assertNull(root.findViewWithTag(messages.get(1999)));
        find(root, TextView.class, "返回结果").performClick();
        draw(root);
        assertTrue(results.isShowing());
        results.dismiss();
        draw(root);
        app.onBackPressed();
        draw(root);
        assertTrue(root.findViewWithTag(messages.get(1999)).getGlobalVisibleRect(new Rect()));
        assertEquals("仍未发送", draft.getText().toString());

        // A single multi-speaker turn may itself exceed the window size.
        List<JSONObject> turn = new ArrayList<>();
        for (int i = 0; i < 100; i++) turn.add(new JSONObject().put("who", group ? "assistant" : "char")
                .put("name", "白").put("content", "回复" + i));
        Method commit = type.getDeclaredMethod("commitTurn", List.class);
        commit.setAccessible(true);
        commit.invoke(app, turn);
        draw(root);
        // Drain the actual migration job before the sandbox destroys its application context.
        Field io = ArchiveRecovery.class.getDeclaredField("IO");
        io.setAccessible(true);
        ((ExecutorService) io.get(null)).submit(() -> {}).get(30, TimeUnit.SECONDS);
        draw(root);
        ChatStore store = (ChatStore) field(app, "chatStore");
        Field helper = ChatStore.class.getDeclaredField("database");
        helper.setAccessible(true);
        assertEquals(2100, messages.size());
        assertTrue(box.getChildCount() <= 63);
        assertTrue(root.findViewWithTag(messages.get(2099)).getGlobalVisibleRect(new Rect()));
        find(root, TextView.class, "查看更早消息").performClick();
        draw(root);
        // Changing settings or finishing a pending diary refreshes the choice controls.
        Method choices = type.getDeclaredMethod("showChoices");
        choices.setAccessible(true);
        choices.invoke(app);
        assertNull(((View)field(app, "choiceRow")).getParent());
        find(root, TextView.class, "回到最新").performClick();
        draw(root);
        assertSame(box, ((View)field(app, "choiceRow")).getParent());
        // Run the actual disk-backed search and navigate outside the cached window.
        assertTrue(((com.cos.common.PagedChat)messages).paged());
        ((TextView)field(app, "titleView")).performLongClick();
        draw(root);
        results = ShadowAlertDialog.getLatestAlertDialog();
        list = find(results.getWindow().getDecorView(), ListView.class, null);
        find(results.getWindow().getDecorView(), EditText.class, null).setText("第3句");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (list.getCount() == 0 && System.nanoTime() < deadline) {
            Thread.sleep(10);
            draw(root);
        }
        assertEquals(1, list.getCount());
        list.performItemClick(null, 0, 0);
        draw(root);
        old = root.findViewWithTag(messages.get(3));
        assertTrue(old.getGlobalVisibleRect(new Rect()));
        assertEquals(1, ((Spanned)old.getText()).getSpans(0, old.length(), BackgroundColorSpan.class).length);
        ((SQLiteOpenHelper) helper.get(store)).close();
    }
}
