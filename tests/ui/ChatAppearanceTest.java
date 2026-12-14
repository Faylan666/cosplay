import android.app.*;
import android.content.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {23, 34})
public class ChatAppearanceTest {
    private static Object field(Activity app, String key) throws Exception {
        Field f = app.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f.get(app);
    }

    private static void call(Activity app, String method) throws Exception {
        Method m = app.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(app);
    }

    private static TextView text(View view, String value) {
        if (view instanceof TextView && value.contentEquals(((TextView) view).getText())) return (TextView)view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = text(group.getChildAt(i), value);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static AlertDialog dialog() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void click(String value) {
        TextView button = text(dialog().getWindow().getDecorView(), value);
        assertNotNull(value, button);
        button.performClick();
    }

    @Test public void single() throws Exception { exercise(com.cos.chat.MainActivity.class, false); }
    @Test public void group() throws Exception { exercise(com.coss.group.MainActivity.class, true); }

    private void exercise(Class<? extends Activity> type, boolean group) throws Exception {
        SharedPreferences appPrefs = RuntimeEnvironment.getApplication()
                .getSharedPreferences(group ? "coss" : "cos", 0);
        appPrefs.edit().putString("key", "offline").putBoolean("darkMode", group).commit();
        Activity app = Robolectric.buildActivity(type).setup().get();
        List<JSONObject> rows = (List<JSONObject>)field(app, group ? "log" : "history");
        rows.add(new JSONObject().put("who", "user").put("content", "消息正文"));
        rows.add(new JSONObject().put("who", "narrator").put("content", "旁白"));
        rows.add(new JSONObject().put("who", "assistant").put("name","白").put("content","回信"));
        call(app, group ? "renderLog" : "renderHistory");
        View page = app.getWindow().getDecorView();
        TextView title = (TextView)field(app,"titleView");
        EditText draft = (EditText)field(app,"input");
        draft.setText("草稿");
        float original = text(page, "消息正文").getTextSize();
        assertNull(text(page, "我"));
        call(app, "showSettings");
        AlertDialog settings = dialog();
        click("聊天外观");
        click("显示头像");
        click("沉浸模式（点输入框旁的「退出」恢复）");
        AlertDialog style = dialog();
        click("字号  ·  15   ▾");
        ListView sizes = dialog().getListView();
        sizes.performItemClick(null, 2, 2);
        style.getButton(-1).performClick();
        settings.dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(text(page, "我"));
        assertNotNull(text(page, "白"));
        assertTrue(text(page,"消息正文").getTextSize() > original);
        assertEquals("草稿", draft.getText().toString());
        assertEquals(View.GONE, ((View)title.getParent()).getVisibility());
        text(page, "退出").performClick();
        assertEquals(View.VISIBLE, ((View)title.getParent()).getVisibility());
        assertTrue(text(page, "消息正文").performLongClick());
        assertEquals("编辑消息", dialog().getListView().getItemAtPosition(0));
    }
}
