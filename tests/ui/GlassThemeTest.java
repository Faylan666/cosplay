package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={23,34})
public class GlassThemeTest {
    private static SharedPreferences prefs(String key) {
        return RuntimeEnvironment.getApplication().getSharedPreferences(key,0);
    }

    private static Object field(Object target, String key) throws Exception {
        Field f = target.getClass().getDeclaredField(key);
        f.setAccessible(true);
        return f.get(target);
    }

    private static TextView find(View v, String prefix) {
        if (v instanceof TextView && ((TextView)v).getText().toString().startsWith(prefix))
            return (TextView)v;
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)v;
            for (int i=0;i<group.getChildCount();i++) {
                TextView child = find(group.getChildAt(i),prefix);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static AlertDialog latest() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static void choose(View page, String title, int item) {
        find(page,title).performClick();
        latest().getListView().performItemClick(null,item,item);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void soloSettingsCancelAndSave() throws Exception {
        SharedPreferences p = prefs("cos");
        p.edit().clear().putString("key","offline").commit();
        Activity app = Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        View root = app.findViewById(android.R.id.content);
        assertNotNull(find(root,"日记").getCompoundDrawables()[1]);
        assertEquals(0,((GlassTheme)field(app,"glass")).mode);
        ((EditText)field(app,"input")).setText("草稿");
        for (boolean save : new boolean[]{false,true}) {
            find(root,"设置").performClick();
            AlertDialog settings = latest();
            View panel = settings.getWindow().getDecorView();
            assertNotNull(find(panel,"界面风格  ·  自适应玻璃"));
            assertNotNull(find(panel,"主题色  ·  樱花粉"));
            choose(panel,"界面风格",2);
            choose(panel,"主题色",3);
            assertNotNull(find(panel,"界面风格  ·  柔雾玻璃"));
            assertNotNull(find(panel,"主题色  ·  松石绿"));
            settings.getButton(save ? -1 : -2).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (!save) assertEquals("草稿", ((EditText)field(app,"input")).getText().toString());
            assertEquals(save ? 2 : 0,p.getInt("glassMode",0));
            assertEquals(save ? 3 : 0,p.getInt("themeColor",0));
        }
        assertEquals("offline",p.getString("key",""));
    }

    @Test public void narrowTitlePrioritizesArchiveAndKeepsAccessibleLabel() {
        TextView title = new TextView(RuntimeEnvironment.getApplication());
        GlassTheme theme = new GlassTheme(title.getContext(),false,0,0);
        theme.title(title,"coss","海风");
        title.layout(0,0,8,48);
        assertEquals("海风",title.getText().toString());
        assertTrue(title.getContentDescription().toString().startsWith("coss · 海风"));
        theme.title(title,"coss","海边");
        title.layout(0,0,600,48);
        assertEquals("coss · 海边",title.getText().toString());
    }

    @Test public void dialogKeepsMultilinePersonaHeight() throws Exception {
        prefs("cos").edit().clear().putString("key","offline")
                .putString("slots","[{\"id\":\"test\",\"persona\":\"角色描述\"}]").commit();
        Activity app = Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        Method edit = app.getClass().getDeclaredMethod("editSlotPersona",int.class);
        edit.setAccessible(true);
        edit.invoke(app,0);
        AlertDialog dialog = latest();
        TextView editor = find(dialog.getWindow().getDecorView(),"角色描述");
        assertTrue(editor instanceof EditText);
        assertEquals(8,editor.getMinLines());
    }

    @Test public void classicRestoresOriginalControlsAndCompactDiary() throws Exception {
        prefs("coss").edit().clear().putBoolean("darkMode",true).putInt("glassMode",3)
                .putString("key","offline").putString("diary_a0","[{\"date\":\"2026-12-12\",\"content\":\"一封信\"}]").commit();
        Activity app = Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get();
        View root = app.findViewById(android.R.id.content);
        assertNull(find(root,"成员").getCompoundDrawables()[1]);
        assertTrue(((ViewGroup)root).getChildAt(0).getBackground() instanceof ColorDrawable);
        Method diary = app.getClass().getDeclaredMethod("viewDiaries");
        diary.setAccessible(true);
        diary.invoke(app);
        AlertDialog dialog = latest();
        ListView list = findList(dialog.getWindow().getDecorView());
        TextView row = (TextView)list.getAdapter().getView(0,null,list);
        assertEquals(1,row.getMaxLines());
        assertFalse(row.getText().toString().contains("一封信"));
        dialog.dismiss();
        find(root,"设置").performClick();
        View panel = latest().getWindow().getDecorView();
        assertEquals(View.GONE,find(panel,"主题色").getVisibility());
        choose(panel,"界面风格",1);
        assertEquals(View.VISIBLE,find(panel,"主题色  ·  冰川蓝").getVisibility());
    }

    private static ListView findList(View v) {
        if (v instanceof ListView) return (ListView)v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup)v;
            for (int i=0;i<g.getChildCount();i++) {
                ListView child = findList(g.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    @Test public void autoContrastUsesCurrentWallpaperAndMode() {
        Bitmap photo = Bitmap.createBitmap(12,12,Bitmap.Config.ARGB_8888);
        for (boolean dark : new boolean[]{false,true}) {
            for (int mode=0;mode<3;mode++) {
                GlassTheme theme = new GlassTheme(RuntimeEnvironment.getApplication(),dark,mode,1);
                photo.eraseColor(Color.WHITE);
                theme.wallpaper(photo,.4f);
                int white = theme.opacity;
                theme.wallpaper(null,.4f);
                photo.eraseColor(Color.BLACK);
                theme.wallpaper(photo,.4f);
                if (mode == 0) assertTrue(dark ? white > theme.opacity : white < theme.opacity);
                else assertEquals(white,theme.opacity);
            }
        }
    }
}
