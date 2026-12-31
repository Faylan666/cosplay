package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE, sdk={23,34})
public class ChatOptionsTest {
    private final Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
    private final SharedPreferences prefs=activity.getSharedPreferences("tuning-test",0);

    private JSONObject row(String role,String value) throws Exception {
        return new JSONObject().put("role",role).put("content",value);
    }

    @Test public void excerptOnlyHistory() throws Exception {
        String longText=new String(new char[5000]).replace('\0','雨');
        for (int i=0;i<4;i++) {
            prefs.edit().putInt("chatMode",i).putInt("chatBudget",1024).commit();
            ChatTuning tuning=new ChatTuning(prefs);
            assertEquals(new int[]{4096,12288,32768,1024}[i],tuning.budget);
            JSONArray source=new JSONArray().put(row("system","人设")).put(row("user","上文"))
                    .put(row("assistant",longText)).put(row("user","本轮"));
            JSONObject body=tuning.configure(new JSONObject().put("messages",source));
            assertEquals(1024,body.getInt("max_tokens"));
            JSONArray sent=body.getJSONArray("messages");
            assertEquals(4,sent.length());
            assertEquals(longText,source.getJSONObject(2).getString("content"));
            assertEquals(i==0 || i==3,sent.getJSONObject(2).getString("content").contains("节选"));
            source.getJSONObject(3).put("content",longText);
            JSONArray next=tuning.configure(new JSONObject().put("messages",source)).getJSONArray("messages");
            assertEquals(longText,next.getJSONObject(next.length()-1).getString("content"));
        }
    }

    @Test public void previewAndCancel() throws Exception {
        prefs.edit().putBoolean("chatPreview",true).commit();
        JSONObject body=new JSONObject().put("messages",new JSONArray().put(row("user","台词")));
        boolean[] state={false,false};
        ChatFlow flow=new ChatFlow(body,new ChatApi.Request("https://example.org","private-key"),
                prefs,()->new AlertDialog.Builder(activity),()->true,()->state[0]=true,true);
        flow.start(()->state[1]=true);
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        TextView message=dialog.findViewById(android.R.id.message);
        assertTrue(message.getText().toString().contains("台词"));
        assertFalse(message.getText().toString().contains("private-key"));
        dialog.cancel();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(state[0]);
        assertFalse(state[1]);
    }

    @Test public void foldWithoutSplittingEmoji() {
        TextView text=new TextView(activity);
        String half=new String(new char[449]).replace('\0','雪');
        String raw=half+"🌧"+half;
        text.setText(raw);
        ChatNavigator.fold(text);
        assertTrue(text.getText().toString().startsWith(half+"…"));
        text.performClick();
        assertTrue(text.getText().toString().startsWith(raw));
        text.performClick();
        assertTrue(text.length()<500);
    }

    @Test public void restoreDefaults() {
        prefs.edit().putInt("chatMode",3).putInt("chatOutput",512).putInt("chatTemp",135).commit();
        LinearLayout box=new LinearLayout(activity);
        ChatOptions options=new ChatOptions(box,prefs);
        LinearLayout panel=(LinearLayout)box.getChildAt(1);
        panel.getChildAt(panel.getChildCount()-1).performClick();
        SharedPreferences.Editor edit=prefs.edit();
        assertTrue(options.save(edit));
        edit.commit();
        ChatTuning tuning=new ChatTuning(prefs);
        assertEquals(1,tuning.mode);
        assertEquals(1024,tuning.output);
        assertEquals(0.8,tuning.temperature,0.001);
    }

    @Test public void pendingBoundToTurnAudienceAndRequest() throws Exception {
        prefs.edit().clear().commit();
        JSONObject user=row("user","钥匙在哪？").put("privateTo","a");
        java.util.List<JSONObject> rows=java.util.Collections.singletonList(user);
        JSONObject body=new JSONObject().put("model","a").put("messages",new JSONArray().put(user));
        TurnDraft first=new TurnDraft(prefs,"home",rows,"https://example.org/v1","甲",body);
        first.save("私下说的片段",true);
        assertTrue(TurnDraft.pending(prefs,"home",rows));
        assertFalse(TurnDraft.pending(prefs,"copy",rows));
        assertFalse(prefs.getString(TurnDraft.key("home"),"").contains("钥匙在哪"));
        TurnDraft again=new TurnDraft(prefs,"home",rows,"https://example.org/v1","甲",body);
        assertEquals("私下说的片段",again.read());
        assertTrue(again.matches());
        assertFalse(new TurnDraft(prefs,"home",rows,"https://example.org/v1","乙",body).matches());
        assertFalse(new TurnDraft(prefs,"home",rows,"https://other.invalid","甲",body).matches());
        assertFalse(new TurnDraft(prefs,"home",rows,"https://example.org/v1","甲",body.put("model","b")).matches());
        user.put("privateTo","b");
        assertFalse(TurnDraft.pending(prefs,"home",rows));
        assertEquals("",new TurnDraft(prefs,"home",rows,"https://example.org/v1","甲",body).read());
        user.remove("privateTo");
        assertFalse(TurnDraft.pending(prefs,"home",rows));
        PlotStore.clear(prefs.edit(),"home").commit();
        assertEquals("",first.read());
    }

    @Test public void restartRequiresChoiceAndPreview() throws Exception {
        prefs.edit().clear().putBoolean("chatPreview",true).commit();
        JSONObject user=row("user","先等一下");
        java.util.List<JSONObject> rows=java.util.Collections.singletonList(user);
        JSONObject body=new JSONObject().put("messages",new JSONArray().put(user));
        new TurnDraft(prefs,"one",rows,"base","甲",body).save("上次的半句话",true);
        ChatFlow flow=new ChatFlow(body,new ChatApi.Request("https://example.org","test"),
                prefs,()->new AlertDialog.Builder(activity),()->true,()->{},true);
        flow.bind(prefs,"one",rows,"base","甲");
        flow.start(()->fail("unexpected network request"));
        AlertDialog recover=ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("继续生成",recover.getButton(-1).getText().toString());
        recover.getButton(-1).performClick();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        AlertDialog preview=ShadowAlertDialog.getLatestAlertDialog();
        String text=((TextView)preview.findViewById(android.R.id.message)).getText().toString();
        assertTrue(text.contains("上次的半句话") && text.contains("断线续写"));
        assertEquals(1,body.getJSONArray("messages").length());
        assertTrue(TurnDraft.pending(prefs,"one",rows));
        flow.complete();
        assertFalse(TurnDraft.pending(prefs,"one",rows));
    }

    @Test public void focusExitLeavesOtherControlsVisible() {
        prefs.edit().putBoolean(FocusBar.KEY,true).commit();
        LinearLayout root=new LinearLayout(activity);
        TextView title=new TextView(activity);
        root.addView(title);
        FocusBar.attach(root,title,title,prefs,0xff555555);
        TextView exit=(TextView)root.getChildAt(1);
        title.setText("林舟");
        assertTrue(exit.getText().toString().contains("林舟"));
        assertEquals(android.view.View.GONE,title.getVisibility());
        exit.performClick();
        assertEquals(android.view.View.VISIBLE,title.getVisibility());
        assertFalse(prefs.getBoolean(FocusBar.KEY,true));
    }
}
