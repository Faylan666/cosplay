package com.cos.common;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.lang.reflect.Method;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
public class SecureBackupDialogTest {
    private AlertDialog current() {
        shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private void choose(int index) {
        current().getListView().performItemClick(null,index,index);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void fields(View v,List<EditText> result) {
        if(v instanceof EditText)result.add((EditText)v);
        if(v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for(int j=0;j<group.getChildCount();j++)fields(group.getChildAt(j),result);
        }
    }

    @Test public void solo() throws Exception { menu(false); }
    @Test public void group() throws Exception { menu(true); }

    private void menu(boolean group) throws Exception {
        String name=group?"coss":"cos";
        SharedPreferences p=RuntimeEnvironment.getApplication().getSharedPreferences(name,0);
        p.edit().clear().putString("key","offline").commit();
        Activity app=group?Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                :Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        Method open=app.getClass().getDeclaredMethod("showArchiveBackup");
        open.setAccessible(true);
        String index=group?"archives":"slots";
        String original=p.getString(index,"");
        open.invoke(app);
        choose(6);
        choose(1);
        assertEquals(7,p.getInt("backupDays",0));
        assertTrue(p.contains("backupLast"));
        for(boolean export:new boolean[]{true,false}){
            open.invoke(app);
            choose(export?4:5);
            ShadowActivity.IntentForResult request=shadowOf(app).getNextStartedActivityForResult();
            assertEquals(export?SecureBackup.EXPORT:SecureBackup.IMPORT,request.requestCode);
            if(export) {
                assertEquals(Intent.ACTION_CREATE_DOCUMENT,request.intent.getAction());
                assertEquals(name+"-all.csb",request.intent.getStringExtra(Intent.EXTRA_TITLE));
            }
            shadowOf(app).receiveResult(request.intent,Activity.RESULT_OK,
                    new Intent().setData(Uri.parse("content://test/test.csb")));
            AlertDialog d=current();
            List<EditText> inputs=new ArrayList<>();
            fields(d.getWindow().getDecorView(),inputs);
            assertEquals(export?2:1,inputs.size());
            for(EditText field:inputs)assertFalse(field.isSaveEnabled());
            inputs.get(0).setText("short");
            d.getButton(-1).performClick();
            assertTrue(d.isShowing());
            assertNotNull(inputs.get(0).getError());
            if(export) {
                inputs.get(0).setText("synthetic-passphrase");
                inputs.get(1).setText("different");
                d.getButton(-1).performClick();
                assertTrue(d.isShowing());
                assertNotNull(inputs.get(1).getError());
            }
            d.getButton(-2).performClick();
            assertEquals(original,p.getString(index,""));
            assertFalse(p.getAll().toString().contains("synthetic-passphrase"));
        }
    }
}
