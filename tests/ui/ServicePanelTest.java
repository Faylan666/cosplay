package com.cos.common;

import android.app.*;
import android.content.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
public class ServicePanelTest {
    private final Activity host=Robolectric.buildActivity(Activity.class).setup().get();
    private final SharedPreferences prefs=host.getSharedPreferences("service",0);
    private final LinearLayout box=new LinearLayout(host);
    private final EditText key=new EditText(host),base=new EditText(host),model=new EditText(host);
    private ServicePanel panel;
    private void setup(String url) {
        box.setOrientation(LinearLayout.VERTICAL);
        base.setText(url);key.setText("fixture");model.setText("manual");
        for (View v:new View[]{base,key,model}) { box.addView(new TextView(host)); box.addView(v); }
        panel=new ServicePanel(box,new GlassTheme(host,prefs,true),()->new AlertDialog.Builder(host),prefs,base,key,model);
        host.setContentView(box);
    }
    private static <T extends View> T find(View root,Class<T> type,String label) {
        if (type.isInstance(root) && (label==null || label.contentEquals(((TextView)root).getText()))) return type.cast(root);
        if (root instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)root;
            for (int i=0;i<group.getChildCount();i++) {
                T found=find(group.getChildAt(i),type,label);
                if (found!=null) return found;
            }
        }
        return null;
    }
    @Test public void selectionIsLocalAndContinuationIsScoped() throws Exception {
        setup("https://example.org/v1");
        assertTrue(find(box,Button.class,"OpenAI").isSelected());
        assertEquals("fixture",key.getText().toString());
        find(box,Button.class,"Anthropic").performClick();
        assertFalse(prefs.contains(ServicePanel.PROTOCOL));
        assertEquals("fixture",key.getText().toString());
        SharedPreferences.Editor edit=prefs.edit();
        assertTrue(panel.save(edit));edit.commit();
        assertEquals("ANTHROPIC",prefs.getString(ServicePanel.PROTOCOL,""));
        String address=base.getText().toString();
        ChatApi.Request req=ServicePanel.request(prefs,address,"fixture");
        assertNotEquals(address,req.identity(address));
        JSONObject body=new JSONObject().put("model","one").put("messages",new JSONArray());
        assertTrue(req.wire(body).has("max_tokens"));
        find(box,Button.class,"Responses").performClick();
        assertTrue(panel.save(edit));edit.commit();
        assertTrue(ServicePanel.request(prefs,address,"fixture").wire(body).has("input"));
        assertNotEquals(req.identity(address),ServicePanel.request(prefs,address,"fixture").identity(address));
        base.setText("https://example.net");
        assertEquals(0,key.length());
        model.setText("");
        assertFalse(panel.save(edit));
    }

    @Test public void themePreservesSelectionOnReopen() {
        prefs.edit().putString(ServicePanel.PROTOCOL,"ANTHROPIC").commit();
        setup("https://example.org/v1");
        ((ViewGroup)box.getParent()).removeView(box);
        AlertDialog settings=new AlertDialog.Builder(host).setView(box).show();
        GlassTheme theme=new GlassTheme(host,prefs,false);
        theme.dialog(settings);
        Button selected=find(box,Button.class,"Anthropic");
        Button other=find(box,Button.class,"OpenAI");
        assertTrue(selected.isSelected());
        assertNotEquals(other.getCurrentTextColor(),selected.getCurrentTextColor());
        assertTrue(selected.getBackground() instanceof android.graphics.drawable.GradientDrawable);
        settings.dismiss();
    }

    @Test public void modelListSearchAndChoose() throws Exception {
        if (android.os.Build.VERSION.SDK_INT<24) {
            setup("http://127.0.0.1:8080/v1");
            find(box,Button.class,"获取模型").performClick();
            assertNotNull(base.getError());return;
        }
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        CountDownLatch received=new CountDownLatch(1);
        server.createContext("/v1/models",e->{
            StringBuilder catalog=new StringBuilder("{\"data\":[{\"id\":\"alpha\"},{\"id\":\"chat-BETA\"}");
            for (int i=0;i<2048;i++) catalog.append(",{\"id\":\"entry-").append(i).append("\"}");
            byte[] data=catalog.append("]}").toString().getBytes("UTF-8");
            e.sendResponseHeaders(200,data.length);e.getResponseBody().write(data);e.close();received.countDown();
        });
        server.start();
        try {
            setup("http://127.0.0.1:"+server.getAddress().getPort()+"/v1");
            Button fetch=find(box,Button.class,"获取模型");
            fetch.performClick();
            assertTrue(received.await(5,TimeUnit.SECONDS));
            for (int i=0;i<100 && !fetch.isEnabled();i++) {
                Thread.sleep(20);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
            AlertDialog picker=ShadowAlertDialog.getLatestAlertDialog();
            assertNotNull(picker);
            View root=picker.getWindow().getDecorView();
            EditText filter=find(root,EditText.class,null);
            ListView list=find(root,ListView.class,null);
            filter.setText("beta");
            assertEquals("chat-BETA",list.getItemAtPosition(0));
            filter.setText("不存在");
            assertEquals(0,list.getCount());
            filter.setText("");
            assertEquals(2050,list.getCount());
            filter.setText("ENTRY-2047");
            assertEquals("entry-2047",list.getItemAtPosition(0));
            filter.setText("  BeTa  ");
            assertEquals(1,list.getCount());
            list.performItemClick(null,0,0);
            assertEquals("chat-BETA",model.getText().toString());
            assertFalse(picker.isShowing());
            assertFalse(prefs.contains("model"));
        } finally { panel.invalidate(); server.stop(0); }
    }

    @Test public void confirmThenSaveAndUndo() throws Exception {
        List<JSONObject> rows=new ArrayList<>();
        for (String line:new String[]{"我尊重你的选择。","你可以拒绝。"}) {
            rows.add(new JSONObject().put("who","user").put("content",line));
            rows.add(new JSONObject().put("who","char").put("content","我会考虑的。"));
        }
        JSONObject[] result={new JSONObject()};
        for (int pass=0;pass<2;pass++) {
            RoleDialog.show(()->new AlertDialog.Builder(host),"林",result[0],
                    RoleState.evaluate(result[0],rows,"林",false,false),rows,value->result[0]=value);
            AlertDialog parent=ShadowAlertDialog.getLatestAlertDialog();
            Button button=find(parent.getWindow().getDecorView(),Button.class,pass==0?"查看成长建议":"成长记录与回退 · 1 / 12");
            assertNotNull(button);
            button.performClick();
            AlertDialog choice=ShadowAlertDialog.getLatestAlertDialog();
            Shadows.shadowOf(choice).clickOnItem(0);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(pass==0?"确认这一步":"撤销这一步",confirm.getButton(-1).getText().toString());
            confirm.getButton(-1).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(pass,result[0].has("growth")?result[0].getJSONArray("growth").length():0);
            parent.getButton(-1).performClick();
            assertEquals(1-pass,result[0].getJSONArray("growth").length());
        }
    }
}
