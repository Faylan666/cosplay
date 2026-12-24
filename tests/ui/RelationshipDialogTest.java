package com.cos.common;

import android.app.*;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={23,34})
public class RelationshipDialogTest {
    private View item(View view,String label) {
        if (label.equals(view.getContentDescription()) ||
                view instanceof CheckBox && label.contentEquals(((CheckBox)view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup box=(ViewGroup)view;
            for (int i=0;i<box.getChildCount();i++) {
                View v=item(box.getChildAt(i),label);
                if (v!=null) return v;
            }
        }
        return null;
    }
    private static AlertDialog open(Activity app,boolean group) throws Exception {
        if (group) {
            Field f=app.getClass().getDeclaredField("cast");
            f.setAccessible(true);
            Object role=((List<?>)f.get(app)).get(0);
            Method m=app.getClass().getDeclaredMethod("showRelation",role.getClass());
            m.setAccessible(true);
            m.invoke(app,role);
        } else {
            Method m=app.getClass().getDeclaredMethod("showRelation");
            m.setAccessible(true);
            m.invoke(app);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }
    @Test public void solo() throws Exception { exercise(false); }
    @Test public void group() throws Exception { exercise(true); }

    private void exercise(boolean group) throws Exception {
        SharedPreferences prefs=RuntimeEnvironment.getApplication().getSharedPreferences(group?"coss":"cos",0);
        String role="[{\"name\":\"林\",\"id\":\"test\",\"uid\":\"a\",\"persona\":\"慢热\"}]";
        prefs.edit().putString("key","offline").putString(group?"archives":"slots",role).putString("cast_test",role).commit();
        Activity app=group? Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                :Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        AlertDialog dialog=open(app,group);
        View root=dialog.getWindow().getDecorView();
        EditText liking=(EditText)item(root,"好感程度");
        EditText familiarity=(EditText)item(root,"熟悉程度");
        EditText tension=(EditText)item(root,"矛盾程度");
        CheckBox hide=(CheckBox)item(root,"隐藏关系数值");
        Button save=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        assertEquals("0",tension.getText().toString());
        liking.setText("101");
        save.performClick();
        assertNotNull(liking.getError());
        assertTrue(dialog.isShowing());
        liking.setText("65");
        familiarity.setText("70");
        tension.setText("23");
        hide.performClick();
        assertEquals(View.GONE,((View)liking.getParent()).getVisibility());
        save.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        JSONObject stored=group?new JSONArray(prefs.getString("cast_test","")).getJSONObject(0).getJSONObject("relation")
                :new JSONObject(prefs.getString("relation_test",""));
        assertEquals(65,stored.getInt("affection"));
        assertEquals(70,stored.getInt("familiarity"));
        assertEquals(23,stored.getInt("tension"));
        assertTrue(stored.getBoolean("hideScores"));
        assertTrue(stored.getBoolean("autoSpeed"));
        assertEquals(1,stored.getInt("speed"));
        if (group) {
            assertEquals(23,stored.getJSONObject("shared").getInt("tension"));
            Method guard=app.getClass().getDeclaredMethod("wrongSpeaker",String.class,String.class);
            guard.setAccessible(true);
            assertEquals(true,guard.invoke(app,"林：还没定。","梅"));
            assertEquals(true,guard.invoke(app,"梅：好。\n林：明天。","梅"));
            assertEquals(false,guard.invoke(app,"林：还没定。","林"));
            assertEquals(false,guard.invoke(app,"时间：明天。","林"));
            Method parse=app.getClass().getDeclaredMethod("parseStage",String.class);
            parse.setAccessible(true);
            String text=ChatPerspective.groupReply("【群聊】林：今晚七点。","");
            String[] row=(String[])((List<?>)parse.invoke(app,text)).get(0);
            assertEquals("林",row[0]);
        }
        root=open(app,group).getWindow().getDecorView();
        assertTrue(((CheckBox)item(root,"隐藏关系数值")).isChecked());
        assertEquals("65",((EditText)item(root,"好感程度")).getText().toString());
    }
}
