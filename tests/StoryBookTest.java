package com.cos.common;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.reflect.Proxy;
import java.util.*;

public final class StoryBookTest {
    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
    }

    public static void main(String[] args) throws Exception {
        Map<String, Object> values = new HashMap<>();
        SharedPreferences.Editor edit = (SharedPreferences.Editor) Proxy.newProxyInstance(
                StoryBookTest.class.getClassLoader(), new Class[]{SharedPreferences.Editor.class},
                (proxy, method, params) -> {
                    if ("apply".equals(method.getName())) return null;
                    values.put((String) params[0], params[1]);
                    return proxy;
                });
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
                StoryBookTest.class.getClassLoader(), new Class[]{SharedPreferences.class},
                (proxy, method, params) -> "edit".equals(method.getName()) ? edit :
                        values.getOrDefault((String) params[0], params[1]));
        StoryBook book = new StoryBook(prefs, "a");
        List<JSONObject> log = new ArrayList<>();
        JSONObject user = new JSONObject().put("who", "user").put("content", "3月18日晚上八点，我在家里，还没出门，花生过敏。");
        log.add(user);
        log.add(ReplyChoices.line("narrator", "", "窗外"));
        log.add(ReplyChoices.line("assistant", "阿梅", "要不要留份粥？"));
        List<JSONObject> suggestions = StoryBook.suggestions(log);
        check(suggestions.size() == 1 && "人物".equals(suggestions.get(0).getString("type")), "player only");
        JSONObject time = StoryBook.draft(user.getString("content"));
        check("3月18日".equals(time.getString("剧情日期")) && "晚上八点".equals(time.getString("剧情时间"))
                && "家里".equals(time.getString("所在地点")) && time.has("未完成事件"), "date, location and pending state");
        book.timeline.put(StoryBook.draft("上次逛街")).put(time);
        book.memories.put(StoryBook.memory(0, "锁定项", true)).put(StoryBook.memory(0,"花生过敏",false));
        for (int i = 0; i < 8; i++) book.memories.put(StoryBook.memory(1, "经历" + i, false));
        book.save();
        String context = new StoryBook(prefs, "a").context(log, false);
        check(context.contains("锁定项") && context.contains("人物：花生过敏") && !context.contains("经历3")
                && !context.contains("上次逛街") && context.contains("家里"), "priority, relevance, cap and latest event");
        check(new StoryBook(prefs, "b").context(log, false).isEmpty(), "archive isolation");
        JSONObject privateTurn = ReplyChoices.line("user", "", "私事甲，花生过敏注意什么？");
        SceneAccess.stamp(privateTurn, new JSONArray().put("a"), "a");
        List<JSONObject> dm = Collections.singletonList(privateTurn);
        String personal = book.chatContext(dm, false, "a");
        check(personal.contains("人物：花生过敏") && !personal.contains("私事甲")
                && !book.chatContext(dm, false, "b").contains("人物：花生过敏")
                && !book.context(dm, false).contains("人物：花生过敏"),
                "only the recipient can use their private query to rank shared memory");
        values.put("relation_a",new JSONObject().put("trust", 72).put("mood", "期待").toString());
        values.put("cast_a",new JSONArray().put(new JSONObject().put("name","乙")
                .put("relation", new JSONObject().put("trust", 36))).toString());
        for (String app : new String[]{"cos","coss"}) {
            String backup = ArchiveBackup.capture(app, new JSONObject(), prefs,"a").toString();
            ArchiveBackup.restore(ArchiveBackup.parse(backup, app),app,edit);
            check(context.equals(new StoryBook(prefs, app).context(log,false)), app + " backup roundtrip");
            if (app.equals("cos")) check(values.get("relation_a").equals(values.get("relation_cos")), "solo relationship restored");
            else check(values.get("cast_a").equals(values.get("cast_coss")), "member relationship restored");
        }
        JSONArray refs = DiarySource.capture(log, 0, 3);
        user.put("otherReplies", new JSONArray().put("不可见"));
        JSONArray lines = DiarySource.resolve(log, refs, "阿梅", true);
        check(lines.length() == 2 && !lines.toString().contains("不可见"), "no hidden replies or group narrator");
        check(DiarySource.resolve(log, refs, "阿梅", false).length() == 3, "solo narrator preserved");
        check(DiaryPrompt.build("test","阿梅","小林", lines, 2).toString().contains("口语随笔"), "style");
        user.put("content","改过了");
        check(DiarySource.resolve(log,refs,"阿梅",true).length()==0, "changed text invalidates source");
        log.clear();
        check(DiarySource.resolve(log,refs,"阿梅",true).length()==0, "clearing chat invalidates source");
    }
}
