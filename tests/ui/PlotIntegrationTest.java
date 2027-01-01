package com.cos.common;

import android.app.*;
import android.content.*;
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
import static com.cos.common.PlotJournal.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
public class PlotIntegrationTest {
    private Activity app;
    private SharedPreferences prefs;
    private PagedChat rows;
    private List<?> cast;
    private boolean group;

    private Object field(String name) throws Exception {
        Field field=app.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(app);
    }

    private Object call(String name,Object... args) throws Exception {
        for (Method m:app.getClass().getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterTypes().length!=args.length) continue;
            try { m.setAccessible(true); return m.invoke(app,args); }
            catch (IllegalArgumentException other) { /* overload */ }
        }
        throw new AssertionError(name);
    }

    private void launch(boolean group,boolean dark) throws Exception {
        this.group=group;
        prefs=RuntimeEnvironment.getApplication().getSharedPreferences(group?"coss":"cos",0);
        prefs.edit().clear().putBoolean("darkMode",dark)
                .putString(group?"archives":"slots","[{\"id\":\"home\",\"name\":\"林舟\",\"persona\":\"渡船人\"}]")
                .putString("cast_home","[{\"name\":\"林舟\",\"uid\":\"a-1\"},{\"name\":\"风铃\",\"uid\":\"b-2\"}]")
                .putString("timeline_home","[{\"dateFrom\":0,\"剧情日期\":\"2028-02-28\",\"剧情时间\":\"23:30\",\"环境与天气\":\"晴朗\"}]")
                .putString(group?"log_home":"history_home","[]").commit();
        app=group?Robolectric.buildActivity(com.coss.group.MainActivity.class).setup().get()
                :Robolectric.buildActivity(com.cos.chat.MainActivity.class).setup().get();
        if (group) cast=(List<?>)field("cast");
        rows=(PagedChat)field(group?"log":"history");
        rows.clear();
    }

    private JSONObject say(String text,String uid) throws Exception {
        JSONObject row=ReplyChoices.line("user","",text);
        if (group) SceneAccess.stamp(row,uid.isEmpty()?new JSONArray().put("a-1").put("b-2"):new JSONArray().put(uid),uid);
        rows.add(row);
        return row;
    }

    private PlotJournal book() throws Exception { return new PlotJournal(prefs.getString("plots_home",""),group); }

    private Entry add(Draft d,String track) throws Exception {
        prefs.edit().putString("plots_home",book().append(d,track,rows)).commit();
        return new ArrayList<>(book().all()).get(book().size()-1);
    }

    private static AlertDialog dialog() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    private static View find(View v,String value) {
        if (value.equals(v.getContentDescription()) || v instanceof TextView
                && !(v instanceof EditText) && value.contentEquals(((TextView)v).getText())
                && (v.isClickable() || v.getParent() instanceof View && ((View)v.getParent()).isClickable())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for (int i=0;i<group.getChildCount();i++) {
                View result=find(group.getChildAt(i),value);
                if (result!=null) return result;
            }
        }
        return null;
    }

    private static View get(AlertDialog d,String text) {
        View result=find(d.getWindow().getDecorView(),text);
        assertNotNull("missing "+text,result);
        return result;
    }

    private static void choose(AlertDialog d,int index) {
        ListView list=d.getListView();
        list.performItemClick(list.getChildAt(index),index,index);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static void confirm() {
        dialog().getButton(-1).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void soloClockNewPromiseAndWorldChange() throws Exception {
        launch(false,false);
        say("约好明天在车站碰头。","");
        call("refreshClock");
        assertTrue(find(app.getWindow().getDecorView(),"剧情簿").performClick());
        AlertDialog home=dialog();
        get(home,"写下第一条约定").performClick();
        AlertDialog entry=dialog();
        ((EditText)get(entry,"本次进展")).setText("到北门参加读书会");
        get(entry,"明天").performClick();
        assertEquals("2028-02-29",((EditText)get(entry,"约定日期")).getText().toString());
        ((EditText)get(entry,"具体时刻（可选）")).setText("00:30");
        confirm();
        assertEquals(0,book().size());
        confirm();
        assertEquals(1,book().size());
        get(home,"＋ 新建").performClick();
        choose(dialog(),4);
        ((EditText)get(dialog(),"本次进展")).setText("跑道起雾");
        get(dialog(),"明天").performClick();
        confirm(); confirm();
        assertEquals(2,book().size());
        home.dismiss();
        JSONObject past=(JSONObject)call("buildChatBody",0);
        assertTrue(past.toString().contains("到北门参加读书会"));
        assertFalse(past.toString().contains("跑道起雾"));
        say("两小时后，现在天气如何？","");
        call("refreshClock");
        String clock=((StoryBar)field("storyBar")).getText().toString();
        assertTrue(clock,clock.contains("跑道起雾"));
        assertNotNull(find(app.getWindow().getDecorView(),"剧情簿 · 1 到期"));
        JSONObject later=(JSONObject)call("buildChatBody",0);
        assertTrue(later.toString().contains("跑道起雾"));
        assertFalse(later.toString().contains("晴朗"));
        assertTrue(later.toString().contains("时间已过，结果未知"));
        assertTrue(prefs.getString("timeline_home","").contains("晴朗"));
    }

    @Test public void groupPrivateMessageAndReportFromActualDialogs() throws Exception {
        launch(true,true);
        JSONObject line=say("木屋的暗号是薄荷汽水","a-1");
        call("showPlots",line);
        choose(dialog(),0);
        assertNotNull(get(dialog(),"仅私聊 · 林舟  ▾"));
        ((EditText)get(dialog(),"标题（可选）")).setText("风暴计划");
        confirm(); confirm();
        assertEquals(1,book().size());
        assertTrue(find(app.getWindow().getDecorView(),"剧情簿").performClick());
        AlertDialog board=dialog();
        View title=get(board,"风暴计划");
        ((View)title.getParent()).performClick();
        get(dialog(),"转告 / 澄清").performClick();
        choose(dialog(),1);
        AlertDialog report=dialog();
        EditText words=(EditText)get(report,"接收人听到的话");
        assertEquals(0,words.length());
        get(report,"传话人  ·  玩家  ▾").performClick();
        choose(dialog(),1);
        get(report,"选择知情范围  ▾").performClick();
        choose(dialog(),1);
        AlertDialog people=dialog();
        assertEquals(1,people.getListView().getCount());
        people.getListView().performItemClick(people.getListView().getChildAt(0),0,0);
        confirm();
        assertNotNull(get(report,"仅私聊 · 风铃  ▾"));
        words.setText("好像是红茶");
        report.getButton(-1).performClick();
        confirm();
        assertEquals(2,book().size());
        board.dismiss();
        say("你听说暗号了吗？","b-2");
        String b=call("buildSpeakerBody",cast.get(1),cast).toString();
        assertTrue(b,b.contains("好像是红茶"));
        assertFalse(b.contains("薄荷汽水"));
        assertFalse(b.contains("风暴计划"));
        say("大家知道暗号吗？","");
        String publicRequest=call("buildStageBody",cast).toString();
        assertFalse(publicRequest.contains("红茶"));
        assertFalse(publicRequest.contains("薄荷汽水"));
        assertFalse(publicRequest.contains("风暴计划"));
    }

    private static String last(JSONObject body) throws Exception {
        JSONArray array=body.getJSONArray("messages");
        return array.getJSONObject(array.length()-1).getString("content");
    }

    @Test public void timeAndHolderQuestionsGetTheLatestVisibleEvidenceOnly() throws Exception {
        launch(true,false);
        Draft key=new Draft().addressed(ROOM,Arrays.asList("a-1","b-2"));
        key.kind=ITEM;
        key.subject="铜钥匙";
        key.text="我捡到铜钥匙。";
        Entry origin=add(key,"");
        Draft d=new Draft().addressed(ROOM,key.to);
        d.kind=PROMISE;
        d.subject="交底片";
        d.due=PlotTime.parse("2028-02-28","23:55");
        d.text="报社楼下交换底片";
        add(d,"");
        String question="谁记得钥匙在谁那里？还有多久？";
        JSONObject source=say(question,"");
        String shared=last((JSONObject)call("buildStageBody",cast));
        assertTrue(shared,shared.contains("玩家本人") && shared.contains("25分钟") && shared.contains("23:30"));
        assertFalse(shared.contains("群里还没提过"));
        String spoken=last((JSONObject)call("buildSpeakerBody",cast.get(1),cast));
        assertTrue(spoken,spoken.contains("你是风铃") && spoken.contains("第三人称"));
        assertEquals(question,source.getString("content"));
        key.addressed(PERSON,Collections.singleton("a-1"));
        key.holder="a-1";
        key.text="移交给林舟";
        add(key,origin.id);
        say("【2028年2月28日 23:42】你知道钥匙在谁那里吗？现在几点了？","a-1");
        String a=last((JSONObject)call("buildSpeakerBody",cast.get(0),cast));
        assertTrue(a,a.contains("本轮发言人自己") && a.contains("23:42"));
        say("你知道钥匙在谁那里吗？现在几点了？","b-2");
        String other=call("buildSpeakerBody",cast.get(1),cast).toString();
        assertFalse(other.contains("移交给林舟"));
        assertFalse(other.contains("23:42"));
        assertTrue(other,other.contains("玩家本人") && other.contains("23:30"));
        say("大家还记得谁拿了铜钥匙吗？","");
        String room=last((JSONObject)call("buildStageBody",cast));
        assertFalse(room.contains("由林舟持有"));
        assertTrue(room.contains("玩家本人"));
        say("早。","");
        assertFalse(last((JSONObject)call("buildStageBody",cast)).contains("本轮核对资料"));
    }

    @Test public void legacyPrivateTargetDoesNotImpersonateAnUnknownAuthor() throws Exception {
        launch(true,false);
        say("要去哪里？","a-1");
        JSONObject unknown=ReplyChoices.line("assistant","","先去取信。");
        SceneAccess.stamp(unknown,new JSONArray().put("a-1"),"a-1");
        rows.add(unknown);
        JSONObject signed=new JSONObject(unknown.toString()).put("speakerId","a-1").put("content","之后去码头。");
        rows.add(signed);
        say("顺序呢？","a-1");
        String raw=rows.toString();
        String text=call("buildSpeakerBody",cast.get(0),cast).toString();
        assertTrue(text,text.contains("未署名成员：先去取信。"));
        assertTrue(text,text.contains("林舟：之后去码头。"));
        assertFalse(text.contains("当时署名）"));
        assertFalse(text.contains("a-1"));
        assertEquals(raw,rows.toString());
    }

    @Test public void originalAndCurrentDisplayNamesStayWithTheSameSpeaker() throws Exception {
        launch(true,false);
        say("谁来帮我买东西？","");
        JSONObject quote=ReplyChoices.line("assistant","旧名字","我来买面包。").put("speakerId","a-1");
        SceneAccess.stamp(quote,new JSONArray().put("a-1").put("b-2"),"");
        rows.add(quote);
        JSONObject retired=ReplyChoices.line("assistant","林舟","我去买牛奶。").put("speakerId","removed");
        SceneAccess.stamp(retired,new JSONArray().put("a-1").put("b-2"),"");
        rows.add(retired);
        say("刚刚是谁说的？","");
        String text=call("buildStageBody",cast).toString();
        assertTrue(text,text.contains("林舟（当时署名旧名字）"));
        assertTrue(text,text.contains("已移出的成员（当时署名林舟）"));
        assertFalse(text.contains("removed"));
        assertEquals("旧名字",quote.getString("name"));
    }

    @Test public void newRecipientsDoNotInheritPrivateFields() throws Exception {
        launch(true,false);
        say("我来处理。","a-1");
        Draft d=new Draft().addressed(PERSON,Collections.singleton("a-1"));
        d.kind=PROMISE;
        d.subject="蓝鹊港";
        d.due=PlotTime.parse("2028-02-29","12:30");
        d.text="私下约定";
        add(d,"");
        call("showPlots",(Object)null);
        ((View)get(dialog(),d.subject).getParent()).performClick();
        get(dialog(),"记录进展").performClick();
        AlertDialog edit=dialog();
        assertEquals(d.subject,((EditText)get(edit,"标题（可选）")).getText().toString());
        assertEquals("12:30",((EditText)get(edit,"具体时刻（可选）")).getText().toString());
        get(edit,"仅私聊 · 林舟  ▾").performClick();
        choose(dialog(),0);
        for (String field:new String[]{"标题（可选）","具体时刻（可选）","约定日期","本次进展"})
            assertEquals(field,0,((EditText)get(edit,field)).length());
        ((EditText)get(edit,"本次进展")).setText("活动时间另行通知");
        edit.getButton(-1).performClick();
        confirm();
        say("什么活动？","");
        String sent=call("buildStageBody",cast).toString();
        assertTrue(sent.contains("活动时间另行通知"));
        for (String old:new String[]{d.subject,d.text,"12:30"}) assertFalse(sent.contains(old));
    }

    @Test public void diaryTracksLastVisibleUpdatePerStoryAndStillChecksEverySource() throws Exception {
        launch(true,false);
        Draft clue=new Draft().addressed(ROOM,Arrays.asList("a-1","b-2"));
        clue.text="第一次看见石碑";
        Entry first=add(clue,"");
        say("看到了。","");
        clue.text="石碑的字已经认清";
        add(clue,first.id);
        Draft arc=new Draft().addressed(PERSON,Collections.singleton("b-2"));
        arc.kind=ARC;
        arc.subject="寻找向导";
        arc.text="才刚开始找人";
        Entry thread=add(arc,"");
        say("继续往前走。","");
        DiaryBatch batch=DiaryBatch.plan(rows,0,2,20,"风铃","b-2",1).get(0);
        String sent=call("buildDiaryBody",cast.get(1),0,batch).toString();
        assertTrue(sent.contains(first.text));
        assertTrue(sent.contains(clue.text));
        assertTrue(sent.contains(arc.text));
        assertTrue(new PlotDiary(prefs,"home",rows,"b-2").recall(batch.sources));
        JSONArray partial=new JSONArray(batch.sources.toString());
        partial.getJSONObject(0).getJSONArray("plotLinks").getJSONObject(0).put("digest","invalid");
        assertFalse(new PlotDiary(prefs,"home",rows,"b-2").recall(partial));
        clue.addressed(PERSON,Collections.singleton("a-1"));
        clue.text="独自发现的第三行";
        add(clue,first.id);
        assertTrue(new PlotDiary(prefs,"home",rows,"b-2").recall(batch.sources));
        arc.state="已完结";
        arc.text="已经找到了向导";
        add(arc,thread.id);
        PlotDiary current=new PlotDiary(prefs,"home",rows,"b-2");
        assertFalse(current.recall(batch.sources));
        JSONArray original=current.resolve(batch.sources,false);
        assertEquals(3,original.length());
        assertFalse(original.toString().contains(arc.text));
        assertFalse(original.toString().contains(clue.text));
    }

    @Test public void personalDiaryAcrossHolesNoLeakThroughPublicQuotes() throws Exception {
        launch(true,false);
        say("早上好。","");
        say("私下的暗号是南瓜灯。","a-1");
        Draft d=new Draft().addressed(PERSON,Collections.singleton("b-2"));
        d.text="只有风铃听见的铃音";
        Entry e=add(d,"");
        say("我们继续吧。","");
        DiaryBatch batch=DiaryBatch.plan(rows,0,3,20,"风铃","b-2",1).get(0);
        JSONObject body=(JSONObject)call("buildDiaryBody",cast.get(1),0,batch);
        assertTrue(body.toString().contains(d.text));
        assertFalse(body.toString().contains("南瓜灯"));
        assertFalse(body.toString().contains(e.id));
        assertFalse(call("buildDiaryBody",cast.get(0),0,3).toString().contains(d.text));
        assertFalse(call("buildDiaryBody",cast.get(1),0,1).toString().contains(d.text));
        PlotDiary privateDiary=new PlotDiary(prefs,"home",rows,"b-2");
        assertTrue(privateDiary.recall(batch.sources));
        assertTrue(privateDiary.resolve(batch.sources,false).toString().contains(d.text));
        assertFalse(new PlotDiary(prefs,"home",rows,"a-1").recall(batch.sources));
        JSONObject author=new JSONObject().put("role","风铃").put("ownerId","b-2").put("content","这段是个人日记")
                .put("storyDay","2028-02-28").put("sources",batch.sources);
        prefs.edit().putString("diary_home",new JSONArray().put(author).toString()).commit();
        String publicBody=call("buildSpeakerBody",cast.get(1),cast).toString();
        assertFalse(publicBody.contains("这段是个人日记"));
        assertFalse(publicBody.contains(d.text));
        say("你记得吗","b-2");
        assertTrue(call("buildSpeakerBody",cast.get(1),cast).toString().contains("这段是个人日记"));
        prefs.edit().putString("plots_home",book().toggle(e.track)).commit();
        String paused=call("buildSpeakerBody",cast.get(1),cast).toString();
        assertFalse(paused.contains(d.text));
        assertFalse(paused.contains("这段是个人日记"));
    }

    private void switchLastVariant(boolean group) throws Exception {
        launch(group,false);
        say("谁来送信？","");
        call("commitTurn",Arrays.asList(ReplyChoices.line("narrator","","一阵风吹来"),
                ReplyChoices.line(group?"assistant":"char","林舟","我答应你，明早到石桥。")));
        JSONObject original=rows.get(2);
        Draft d=new Draft().source(rows,2);
        if (group) d.addressed(ROOM,Arrays.asList("a-1","b-2"));
        d.text="石桥送信";
        Entry quote=add(d,"");
        d.source(rows,-1);
        d.text="单独写下的进展";
        Entry note=add(d,"");
        StoryBook story=new StoryBook(prefs,"home");
        story.timeline.put(story.current().put("dateFrom",3).put("剧情时间","23:52"));
        story.save();
        Field flag=app.getClass().getDeclaredField("generatingChoice");
        flag.setAccessible(true);
        flag.setBoolean(app,true);
        call("commitTurn",Collections.singletonList(ReplyChoices.line(group?"assistant":"char","林舟","我再想想。")));
        flag.setBoolean(app,false);
        assertEquals(2,rows.size());
        assertEquals(2,book().get(note.id).at);
        assertEquals(2,new StoryBook(prefs,"home").timeline.getJSONObject(1).getInt("dateFrom"));
        PlotSnapshot shorter=PlotSnapshot.read(PlotStore.raw(prefs,"home"),group,rows);
        assertTrue(shorter.detached(quote));
        assertFalse(shorter.detached(note));
        // A new manual fact still saves after shortening a reply.
        d.text="码头营业时间";
        add(d,"");
        call("changeChoice",0);
        assertEquals(3,rows.size());
        assertEquals(3,book().get(note.id).at);
        assertEquals(3,new StoryBook(prefs,"home").timeline.getJSONObject(1).getInt("dateFrom"));
        assertFalse(PlotSnapshot.read(PlotStore.raw(prefs,"home"),group,rows).detached(quote));
        call("changeChoice",1);
        assertEquals(2,rows.size());
        rows.add(original);
        assertTrue(new PlotSnapshot(PlotStore.raw(prefs,"home"),group,rows).detached(quote));
    }

    @Test public void variantsDoNotShiftProofIntoAnotherTurn() throws Exception {
        switchLastVariant(false);
        switchLastVariant(true);
    }

    @Test public void temporaryWeatherRevertsAtTheChosenHour() throws Exception {
        launch(false,false);
        say("先留在这里。","");
        call("showPlots",(Object)null);
        AlertDialog board=dialog();
        get(board,"安排未来的场景").performClick();
        AlertDialog edit=dialog();
        ((EditText)get(edit,"本次进展")).setText("半小时暴雨");
        get(edit,"今天").performClick();
        ((EditText)get(edit,"具体时刻（可选）")).setText("23:30");
        get(edit,"持续到  ·  手动停用或被替代  ▾").performClick();
        get(dialog(),"半小时").performClick();
        assertEquals("2028-02-29",((EditText)get(dialog(),"结束日期")).getText().toString());
        confirm();
        edit.getButton(-1).performClick();
        assertTrue(Shadows.shadowOf(dialog()).getMessage().toString().contains("2028-02-29 00:00"));
        confirm();
        assertTrue(call("buildChatBody",0).toString().contains("半小时暴雨"));
        get(board,"推进时间").performClick();
        choose(dialog(),0);
        String preview=Shadows.shadowOf(dialog()).getMessage().toString();
        assertTrue(preview,preview.contains("晴朗（恢复）"));
        confirm();
        String sent=call("buildChatBody",0).toString();
        assertTrue(sent.contains("晴朗"));
        assertFalse(sent.contains("半小时暴雨"));
        assertFalse(prefs.getString("timeline_home","").contains("半小时暴雨"));
    }

    @Test public void advanceOnlyAfterApproval() throws Exception {
        launch(false,false);
        say("夜深了。","");
        Draft d=new Draft();
        d.kind=SCENE;
        d.due=PlotTime.parse("2028-02-29","00:10");
        d.text="航标灯熄灭";
        add(d,"");
        String original=prefs.getString("timeline_home","");
        call("showPlots",(Object)null);
        AlertDialog home=dialog();
        get(home,"推进时间").performClick();
        choose(dialog(),1);
        assertTrue(Shadows.shadowOf(dialog()).getMessage().toString().contains("航标灯熄灭"));
        assertEquals(original,prefs.getString("timeline_home",""));
        dialog().getButton(-2).performClick();
        assertEquals(original,prefs.getString("timeline_home",""));
        get(home,"推进时间").performClick();
        choose(dialog(),1);
        confirm();
        assertEquals(1,rows.size());
        JSONArray nodes=new JSONArray(prefs.getString("timeline_home",""));
        assertEquals(2,nodes.length());
        assertEquals("01:30",nodes.getJSONObject(1).getString("剧情时间"));
        assertFalse(nodes.toString().contains("航标灯"));
        String next=call("buildChatBody",0).toString();
        assertTrue(next.contains("航标灯熄灭"));
        assertTrue(next.contains("2028-02-29"));
    }

    private static String textOnScreen(View root) {
        StringBuilder result=new StringBuilder();
        if (root instanceof TextView) result.append(((TextView)root).getText()).append('\n');
        if (root instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)root;
            for (int i=0;i<group.getChildCount();i++) result.append(textOnScreen(group.getChildAt(i)));
        }
        return result.toString();
    }

    @Test public void recapFromOldChatRespectsReportsWithoutTurningRecallOn() throws Exception {
        launch(true,true);
        say("第一次见面是在岛上。","");
        JSONObject promise=ReplyChoices.line("assistant","林舟","我答应过要修好码头。").put("speakerId","a-1");
        SceneAccess.stamp(promise,new JSONArray().put("a-1").put("b-2"),"");
        rows.add(promise);
        say("私人暗号是蓝宝石。","a-1");
        JSONObject secret=ReplyChoices.line("assistant","林舟","我给你保管竹简。").put("speakerId","a-1");
        SceneAccess.stamp(secret,new JSONArray().put("a-1"),"a-1");
        rows.add(secret);
        Draft d=new Draft().addressed(PERSON,Collections.singleton("a-1"));
        d.subject="不可外传";
        d.text="绝密的灯影";
        Entry e=add(d,"");
        Draft relay=new Draft().addressed(PERSON,Collections.singleton("b-2"));
        relay.text="像是来自东海";
        relay.by="a-1"; relay.via=e.id; relay.mode=DOUBT;
        add(relay,e.track);
        Draft scene=new Draft().addressed(ROOM,Arrays.asList("a-1","b-2"));
        scene.kind=SCENE;
        scene.text="意外的烟火";
        scene.due=PlotTime.parse("2029-03-01","");
        add(scene,"");
        call("showPlots",(Object)null);
        AlertDialog board=dialog();
        get(board,"前情提要").performClick();
        String room=textOnScreen(dialog().getWindow().getDecorView());
        assertTrue(room,room.contains("第一次见面是在岛上") && room.contains("修好码头"));
        for (String hidden:new String[]{"竹简","蓝宝石","不可外传","灯影","东海","烟火"}) assertFalse(room,room.contains(hidden));
        dialog().dismiss();
        get(board,"玩家视角 · 全部记录  ▾").performClick();
        choose(dialog(),3);
        get(board,"前情提要").performClick();
        String b=textOnScreen(dialog().getWindow().getDecorView());
        assertTrue(b,b.contains("来自东海") && b.contains("尚未核实"));
        for (String hidden:new String[]{"竹简","蓝宝石","不可外传","灯影","烟火"}) assertFalse(b,b.contains(hidden));
        dialog().dismiss();
        get(board,"风铃 · 私聊  ▾").performClick();
        choose(dialog(),2);
        get(board,"前情提要").performClick();
        String a=textOnScreen(dialog().getWindow().getDecorView());
        assertTrue(a,a.contains("竹简") && a.contains("灯影"));
        assertFalse(a.contains("来自东海"));
        assertFalse(a.contains("烟火"));
        assertFalse(prefs.getBoolean(PlotTrail.key("home"),false));
        assertFalse(prefs.getBoolean(EventMemory.key("home"),false));
        assertEquals(4,rows.size());
    }

    @Test public void replayOptInAndPerQuoteExclusion() throws Exception {
        launch(true,true);
        JSONObject quote=ReplyChoices.line("assistant","林舟","我答应把漂流瓶给你。").put("speakerId","a-1");
        SceneAccess.stamp(quote,new JSONArray().put("a-1"),"a-1");
        rows.add(quote);
        for (int i=0;i<30;i++) say("好。","a-1");
        say("你答应过什么？","a-1");
        assertFalse(call("buildSpeakerBody",cast.get(0),cast).toString().contains("漂流瓶"));
        call("showPlots",(Object)null);
        AlertDialog home=dialog();
        get(home,"玩家视角 · 全部记录  ▾").performClick();
        choose(dialog(),2);
        get(home,"回放").performClick();
        AlertDialog quotes=dialog();
        get(quotes,"旧话召回 · 已关闭").performClick();
        confirm();
        assertTrue(call("buildSpeakerBody",cast.get(0),cast).toString().contains("漂流瓶"));
        ((View)get(quotes,"我答应把漂流瓶给你。").getParent()).performClick();
        dialog().getButton(-2).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(quote.optBoolean("trailOmit"));
        assertFalse(call("buildSpeakerBody",cast.get(0),cast).toString().contains("漂流瓶"));
        say("你答应过什么？","");
        assertFalse(call("buildStageBody",cast).toString().contains("漂流瓶"));
    }

    @Test public void restoredCopyFinishesItsOwnArcWithoutChangingTheOriginal() throws Exception {
        launch(false,false);
        Draft repair=new Draft();
        repair.kind=ARC;
        repair.subject="修补白鸥号";
        repair.text="还在寻找木料";
        Entry start=add(repair,"");
        say("准备去找材料。","");
        JSONObject copy=ArchiveBackup.capture("cos",new JSONObject().put("name","林舟"),prefs,"home");
        copy.put("messages",new JSONArray(rows));
        call("restoreArchiveBackup",copy,"修船副本",false);
        int active=(Integer)field("activeSlot");
        assertEquals(1,active);
        String id=(String)call("slotId",active);
        rows=(PagedChat)field("history");
        say("这艘船修完了吗？还有哪些任务？","");
        assertFalse(call("buildChatBody",active).toString().contains("还在寻找木料"));
        repair.state="已完结";
        repair.text="裂缝修补完毕，已经通过检查";
        String updated=new PlotJournal(PlotStore.raw(prefs,id),false).append(repair,start.id,rows);
        prefs.edit().putBoolean(PlotStore.off(id),false).putString(PlotStore.key(id),updated).commit();
        String answer=call("buildChatBody",active).toString();
        assertTrue(answer.contains("已完结"));
        assertTrue(answer.contains(repair.text));
        assertFalse(answer.contains("还在寻找木料"));
        call("switchSlot",0);
        rows=(PagedChat)field("history");
        say("修补白鸥号的进展怎么样？","");
        String original=call("buildChatBody",field("activeSlot")).toString();
        assertTrue(original.contains("还在寻找木料"));
        assertFalse(original.contains(repair.text));
    }

    @Test public void forkRoundTripAndDisabledOnImport() throws Exception {
        launch(false,false);
        Draft d=new Draft();
        d.text="开篇约定";
        Entry origin=add(d,"");
        say("到站了。","");
        d.text="后续变更";
        add(d,origin.id);
        say("走吧。","");
        JSONObject copy=ArchiveBackup.capture("cos",new JSONObject().put("name","舞台"),prefs,"home");
        copy.put("messages",new JSONArray(rows));
        String before=copy.toString();
        JSONObject fork=PlotBranch.fork(ArchiveBackup.parse(before,"cos"),1);
        assertEquals(1,new PlotJournal(fork.getString("plots"),false).size());
        SharedPreferences.Editor edit=prefs.edit();
        ArchiveBackup.restore(ArchiveBackup.parse(before,"cos"),"new",edit);
        edit.commit();
        assertEquals(prefs.getString("plots_home",""),prefs.getString("plots_new",""));
        StoryBook restored=new StoryBook(prefs,"new");
        StoryDay.Moment day=new StoryDay.Clock(rows,null,"",null).moment(rows.size());
        assertFalse(restored.turn(rows,false,"",day,rows,null,2,900).system.contains(d.text));
        prefs.edit().putBoolean(PlotStore.off("new"),false).commit();
        assertTrue(restored.turn(rows,false,"",day,rows,null,2,900).system.contains(d.text));
        assertEquals(before,copy.toString());
        try {
            ArchiveBackup.validate(copy.put("plots","{\"version\":100}"),"cos");
            fail("unknown format");
        } catch (JSONException expected) { assertTrue(expected.getMessage().contains("剧情簿")); }
    }

    @Test public void ignoredSuggestionsFollowExactSource() throws Exception {
        launch(false,false);
        JSONObject line=say("我明天把铜钥匙还给你。","");
        call("showPlots",(Object)null);
        AlertDialog home=dialog();
        get(home,"从聊天整理 · 1").performClick();
        choose(dialog(),0);
        AlertDialog choice=dialog();
        assertEquals("新建约定",choice.getListView().getAdapter().getItem(0));
        choose(choice,choice.getListView().getCount()-1);
        assertEquals(0,book().size());
        assertTrue(PlotHints.candidates(rows,book(),prefs.getStringSet(PlotReview.key("home"),null)).isEmpty());
        line.put("content","我已经把铜钥匙放回抽屉了。");
        assertEquals(1,PlotHints.candidates(rows,book(),prefs.getStringSet(PlotReview.key("home"),null)).size());
        get(home,"恢复已忽略的候选").performClick();
        assertFalse(prefs.contains(PlotReview.key("home")));
    }

    @Test public void compareOnlyMatchingAudienceAndInstant() throws Exception {
        launch(true,false);
        say("这是我的钥匙。","");
        Draft d=new Draft().addressed(ROOM,Arrays.asList("a-1","b-2"));
        d.kind=ITEM; d.subject="铜钥匙"; d.day="2028-02-28"; d.time="23:30"; d.text="玩家带着";
        Entry one=add(d,"");
        d.holder="a-1"; d.text="林舟带着";
        Entry two=add(d,"");
        assertTrue(PlotReview.conflict(one,two));
        d.time="23:31";
        assertFalse(PlotReview.conflict(one,add(d,"")));
        d.time="23:30";
        d.addressed(PERSON,Collections.singleton("a-1"));
        assertFalse(PlotReview.conflict(one,add(d,"")));
        call("showPlots",(Object)null);
        AlertDialog home=dialog();
        get(home,"核对同名记录 · 2").performClick();
        choose(dialog(),0);
        confirm();
        assertTrue(book().paused(one.track));
        assertFalse(book().paused(two.track));
        assertEquals(4,book().size());
    }

    @Test public void sourceExclusionsAreReversibleAndRevisionChecked() throws Exception {
        launch(true,false);
        String key="memories_home";
        String diary="diary_home";
        JSONObject row=new JSONObject().put("text","银钥匙在甲手里").put("locked",true)
                .put("ownerId","a-1").put("visibility","personal").put("expiresAt",4102444800000L);
        String raw=new JSONArray().put(row).toString();
        prefs.edit().putString(key,raw).commit();
        PlotSources choice=PlotSources.find(key,raw,false,"银钥匙").get(0);
        assertFalse(choice.restore);
        assertTrue(choice.apply(prefs));
        assertFalse(choice.apply(prefs));
        String changed=prefs.getString(key,"");
        JSONObject muted=new JSONArray(changed).getJSONObject(0);
        assertTrue(StoryBook.expired(muted,System.currentTimeMillis()));
        assertEquals("a-1",muted.getString("ownerId"));
        PlotSources restore=PlotSources.find(key,changed,false,"银钥匙").get(0);
        assertTrue(restore.restore);
        assertTrue(restore.apply(prefs));
        assertEquals(raw,prefs.getString(key,""));
        String entries=new JSONArray().put(new JSONObject().put("content","我的银钥匙")
                .put("memoryMode",DiaryMemory.PINNED).put("ownerId","a-1")).toString();
        prefs.edit().putString(diary,entries).commit();
        assertTrue(PlotSources.find(diary,entries,true,"银钥匙").get(0).apply(prefs));
        String quiet=prefs.getString(diary,"");
        assertEquals(DiaryMemory.EXCLUDED,new JSONArray(quiet).getJSONObject(0).getInt("memoryMode"));
        PlotSources undo=PlotSources.find(diary,quiet,true,"银钥匙").get(0);
        assertTrue(undo.apply(prefs));
        assertEquals(entries,prefs.getString(diary,""));
        prefs.edit().putString(diary,"[]").commit();
        assertFalse(undo.apply(prefs));
        assertEquals("[]",prefs.getString(diary,""));
    }

    @Test public void proposedStorageCannotMoveBeforeConfirmation() throws Exception {
        launch(false,false);
        say("先保管铜钥匙。","");
        Draft draft=new Draft();
        draft.kind=ITEM; draft.subject="铜钥匙"; draft.text="还在玩家手里";
        Entry key=add(draft,"");
        JSONObject line=say("铜钥匙已经放回书桌左边的抽屉里了。","");
        call("showPlots",line);
        choose(dialog(),0);
        assertEquals("书桌左边的抽屉里",((EditText)get(dialog(),"存放地点")).getText().toString());
        confirm();
        assertEquals(1,book().size());
        confirm();
        assertEquals(2,book().size());
        Entry result=book().changes(key.track).get(1);
        assertEquals("存放",result.state);
        assertEquals("书桌左边的抽屉里",result.place);
        assertTrue(result.matches(line));
    }

    @Test public void pendingRestartsInOriginalChatWithoutAutoSend() throws Exception {
        launch(true,false);
        JSONObject msg=say("你还记得吗？","a-1");
        new TurnDraft(prefs,"home",rows,"base","林舟",new JSONObject()).save("不能公开的片段",true);
        call("renderLog");
        assertNotNull(field("retryRow"));
        assertFalse((Boolean)field("sending"));
        assertEquals(1,rows.size());
        msg.put("privateTo","b-2");
        call("renderLog");
        assertNull(field("retryRow"));
        assertEquals(1,rows.size());
    }

    @Test public void planEditorAndPrivateReview() throws Exception {
        launch(true,false);
        say("准备下周的面试。","");
        call("showPlots",(Object)null);
        AlertDialog board=dialog();
        get(board,"角色计划").performClick();
        get(board,"＋ 新计划").performClick();
        AlertDialog edit=dialog();
        get(edit,"所属角色  ·  请选择  ▾").performClick();
        choose(dialog(),0);
        get(edit,"近期目标  ▾").performClick();
        choose(dialog(),2);
        get(edit,"优先级  ·  中  ▾").performClick();
        choose(dialog(),0);
        ((EditText)get(edit,"本次进展")).setText("准备渡船面试");
        ((EditText)get(edit,"阻碍（可选）")).setText("缺推荐信");
        edit.getButton(-1).performClick();
        assertTrue(edit.isShowing());
        assertEquals(0,book().size());
        get(edit,"明天").performClick();
        edit.getButton(-1).performClick();
        assertTrue(Shadows.shadowOf(dialog()).getMessage().toString().contains("推荐信"));
        assertEquals(0,book().size());
        confirm();
        Entry saved=book().all().iterator().next();
        assertEquals("a-1",saved.actor);
        assertEquals("高",saved.priority);
        assertEquals("日程",saved.horizon);
        assertEquals("缺推荐信",saved.blocker);
        assertEquals(Collections.singleton("a-1"),saved.to);
        get(board,"返回全部").performClick();
        get(board,"推进时间").performClick();
        choose(dialog(),3);
        AlertDialog cut=dialog();
        assertFalse(Shadows.shadowOf(cut).getMessage().toString().contains("推荐信"));
        cut.getButton(-3).performClick();
        choose(dialog(),0);
        String summary=Shadows.shadowOf(dialog()).getMessage().toString();
        assertTrue(summary,summary.contains("推荐信") && summary.contains("结果未知"));
        confirm();
        assertTrue(cut.isShowing());
        cut.getButton(-1).performClick();
        assertEquals("计划中",book().all().iterator().next().state);
    }

    @Test public void offstageIsPrivateAndDiscardable() throws Exception {
        launch(true,true);
        say("出发。","");
        call("showPlots",(Object)null);
        get(dialog(),"补写离场经历").performClick();
        choose(dialog(),1);
        AlertDialog form=dialog();
        ((EditText)get(form,"开始时刻")).setText("23:45");
        form.getButton(-3).performClick();
        assertSame(form,dialog());
        ((EditText)get(form,"开始时刻")).setText("09:00");
        form.getButton(-3).performClick();
        dialog().getButton(-2).performClick();
        assertTrue(form.isShowing());
        assertEquals(0,book().size());
        form.getButton(-3).performClick();
        ((EditText)get(dialog(),"经历草稿")).setText("在渡口等了一天。");
        confirm();
        Entry saved=book().all().iterator().next();
        assertEquals("在渡口等了一天。",saved.text);
        assertEquals(Collections.singleton("b-2"),saved.to);
        assertFalse(saved.visible(Arrays.asList("a-1","b-2"),""));
        assertEquals(1,rows.size());
    }

    @Test @Config(sdk=34) public void offstageSendsOnlyPreviewAfterConsent() throws Exception {
        launch(false,false);
        say("CHAT_MUST_STAY_LOCAL","");
        com.sun.net.httpserver.HttpServer server=com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1",0),0);
        List<String> sent=Collections.synchronizedList(new ArrayList<>());
        server.createContext("/v1/chat/completions",exchange -> {
            sent.add(new String(exchange.getRequestBody().readAllBytes(),"UTF-8"));
            byte[] data="{\"choices\":[{\"message\":{\"content\":\"在车站等车。\"}}]}".getBytes("UTF-8");
            exchange.sendResponseHeaders(200,data.length);
            exchange.getResponseBody().write(data);
            exchange.close();
        });
        server.start();
        try {
            prefs.edit().putString("base","http://127.0.0.1:"+server.getAddress().getPort()+"/v1")
                    .putString("key","local-only").putString("model","test-model").commit();
            call("showPlots",(Object)null);
            get(dialog(),"补写离场经历").performClick();
            AlertDialog form=dialog();
            ((EditText)get(form,"开始时刻")).setText("12:30");
            ((EditText)get(form,"补写提示（可选）")).setText("准备去车站");
            confirm();
            AlertDialog preview=dialog();
            assertTrue(Shadows.shadowOf(preview).getMessage().toString().contains("预计请求 1 次"));
            assertTrue(sent.isEmpty());
            confirm();
            for (int i=0;i<150 && find(dialog().getWindow().getDecorView(),"经历草稿")==null;i++)
                Thread.sleep(20);
            assertEquals(1,sent.size());
            assertTrue(sent.get(0).contains("准备去车站"));
            assertFalse(sent.get(0).contains("CHAT_MUST_STAY_LOCAL"));
            assertEquals(0,book().size());
            EditText draft=(EditText)get(dialog(),"经历草稿");
            assertEquals("在车站等车。",draft.getText().toString());
            draft.setText("在车站买票。");
            confirm();
            assertEquals("在车站买票。",book().all().iterator().next().text);
        } finally { server.stop(0); }
    }
}
