package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
@LooperMode(LooperMode.Mode.PAUSED)
public class SearchSessionTest {
    private final PagedChat log=new PagedChat();
    private final List<JSONObject> data=new ArrayList<>();
    private Activity host;
    private AlertDialog dialog;
    private EditText input;
    private ListView results;
    private View root;
    private ChatSearch.Jump jump=(row,offset,length)->fail("unexpected navigation");

    @Before public void setup() throws Exception {
        host=Robolectric.buildActivity(Activity.class).setup().get();
        for (int i=0;i<480;i++) {
            JSONObject row=ReplyChoices.line(i%2==0?"user":"char","旧名","候车室片段 "+i);
            if (i%2!=0) row.put("speakerId","a");
            if (i==3 || i==4) row.put("favorite",true);
            data.add(row);
        }
    }

    @After public void close() {
        if (dialog!=null) dialog.dismiss();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private <T extends View> T find(View view,Class<T> type) {
        if (type==view.getClass() || type.isInstance(view) && !(view instanceof CheckBox)) return type.cast(view);
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                T found=find(group.getChildAt(i),type);
                if (found!=null) return found;
            }
        }
        return null;
    }

    private void open(PagedChat.Reader source) throws Exception {
        log.open(data.size(),source,null);
        dialog=ChatSearch.show(()->new AlertDialog.Builder(host),log,"旅人","",
                Collections.singletonMap("a","青禾"),false,jump);
        root=dialog.getWindow().getDecorView();
        results=find(root,ListView.class);
        input=find(root,EditText.class);
        assertEquals(480,results.getCount());
        assertEquals(1,log.pagesRead());
    }

    private void await(BooleanSupplier condition) throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
        do {
            shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(4);
        } while (System.nanoTime()<until);
        fail("search did not settle");
    }

    @Test public void speakerSelectionAfterLazyOpenUsesCurrentNameAndIntersectsFavorites() throws Exception {
        open((first,last)->new JSONArray(data.subList(first,last)));
        input.setText("不会命中");
        assertNull(results.getAdapter().getItem(0));
        input.setText("候车室片段 3");
        await(()->results.getCount()==111);
        Button select=find(root,Button.class);
        assertTrue(select.performClick());
        await(()->ShadowAlertDialog.getLatestAlertDialog()!=dialog);
        ListView choices=ShadowAlertDialog.getLatestAlertDialog().getListView();
        int at=-1;
        for (int i=0;i<choices.getCount();i++)
            if ("角色 · 青禾".equals(choices.getItemAtPosition(i))) at=i;
        assertTrue(at>=0);
        choices.performItemClick(null,at,at);
        await(()->results.getCount()==56);
        find(root,CheckBox.class).setChecked(true);
        await(()->results.getCount()==1);
        ChatSearch.Hit hit=(ChatSearch.Hit)results.getItemAtPosition(0);
        assertEquals(4,hit.row.number);
        assertEquals("角色 · 青禾",hit.row.speaker);
        assertEquals("候车室片段 3".length(),hit.length);
    }

    @Test public void previewsStayOffTheLiveReaderAndJumpUsesTheCurrentMessage() throws Exception {
        data.get(2).put("content","🚢旧站夜雨和寂静");
        int[] jumps={0};
        jump=(row,offset,length)->{
            assertSame(log.get(2),row);
            assertEquals(4,offset);
            assertEquals(2,length);
            jumps[0]++;
        };
        // Read fresh JSON objects each time, as a SQLite cursor does.
        open((first,last)->new JSONArray(new JSONArray(data.subList(first,last)).toString()));
        input.setText("旧站");
        await(()->results.getCount()==1);
        input.setText("夜雨");
        await(()->results.getCount()==1);
        TextView cell=(TextView)results.getAdapter().getView(0,null,results);
        assertTrue(cell.getText().toString().contains("旧站夜雨"));
        assertEquals(1,log.pagesRead());
        assertTrue(results.performItemClick(cell,0,0));
        assertEquals(1,jumps[0]);
        assertEquals(2,log.pagesRead());
        assertFalse(dialog.isShowing());
        shadowOf(Looper.getMainLooper()).idle();
        data.get(2).put("content","已更换的回复");
        log.changed(2);
        dialog.show();
        await(()->results.getCount()==0);
        input.setText("更换");
        await(()->results.getCount()==1);
        assertEquals(3,((ChatSearch.Hit)results.getItemAtPosition(0)).row.number);
    }

    @Test public void staleWorkerCannotReadANewArchiveUsingTheOldDialog() throws Exception {
        CountDownLatch began=new CountDownLatch(1),unblock=new CountDownLatch(1);
        open((first,last)->{
            if (first<360) {
                began.countDown();
                try { unblock.await(10,TimeUnit.SECONDS); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            }
            return new JSONArray(data.subList(first,last));
        });
        input.setText("候车室片段");
        try {
            assertTrue(began.await(10,TimeUnit.SECONDS));
            log.open(1,(first,last)->new JSONArray().put(ReplyChoices.line("user","","换档后的私聊")),null);
        } finally { unblock.countDown(); }
        await(()->!dialog.isShowing());
        assertEquals(0,results.getCount());
        assertEquals(1,log.pagesRead());
    }
}
