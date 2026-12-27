package com.cos.common;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

public final class ChatSearchTest {
    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    public static void main(String[] args) throws Exception {
        JSONObject player = new JSONObject().put("role", "user").put("content", "等我一下");
        JSONObject old = new JSONObject().put("role", "assistant").put("content", "A.B 等我一下")
                .put("favorite", true).put("otherReplies", "未选中的版本");
        JSONObject narration = new JSONObject().put("who", "narrator").put("role", "assistant")
                .put("content", "风停了");
        JSONObject guest = new JSONObject().put("who", "char").put("name", "白").put("content", "等我一下");
        List<ChatSearch.Row> rows = new ArrayList<>();
        for (JSONObject message : Arrays.asList(player, old, narration, guest)) {
            rows.add(new ChatSearch.Row(message, rows.size() + 1, "洛", "梅", false));
        }
        List<ChatSearch.Hit> all = ChatSearch.find(rows, "等我", null, false);
        check(all.size() == 3 && all.get(0).row.number == 4 && all.get(2).row.message == player,
                "duplicate messages retain positions and identity in reverse order");
        check(ChatSearch.find(rows, "a.b", "角色 · 梅", true).size() == 1
                && ChatSearch.find(rows, "a.*b", null, false).isEmpty(), "case-insensitive literal matching");
        check(ChatSearch.find(rows, "", "旁白", false).get(0).row.message == narration
                && ChatSearch.find(rows, "等", "角色 · 白", false).size() == 1
                && ChatSearch.find(rows, "等", "我 · 洛", true).isEmpty(), "speaker and favorite intersection");
        check(ChatSearch.find(rows, "", null, true).get(0).row.message == old
                && ChatSearch.find(rows, "未选中", null, false).isEmpty(), "favorites exclude hidden variants");

        JSONObject direct = new JSONObject().put("who", "assistant").put("name", "冬")
                .put("privateTo", "123").put("privateName", "冬").put("content", "再见");
        ChatSearch.Row dm = new ChatSearch.Row(direct, 1, "", "", true);
        ChatSearch.Row dmPlayer = new ChatSearch.Row(new JSONObject(direct.toString()).put("who", "user"),
                2, "", "", true);
        check(dm.label.equals("私聊 · 冬") && dmPlayer.label.equals("我 · 私聊 · 冬")
                && !dm.speaker.equals(dmPlayer.speaker), "private conversations distinguish sender and target");
        JSONObject legacy = new JSONObject().put("role","user").put("name","玩家名字")
                .put("privateTo","id-a").put("content","一封旧信");
        String raw=legacy.toString();
        Map<String,String> members=Collections.singletonMap("id-a","明");
        ChatSearch.Row mail=new ChatSearch.Row(legacy,1,"洛","",true,members);
        check("我 · 私聊 · 明".equals(mail.label) && "我 · 洛".equals(mail.speaker)
                && raw.equals(legacy.toString()), "legacy private recipient from stable ID without changing sender or row");
        check("私聊 · 原成员".equals(SceneAccess.label(legacy, Collections.singletonMap("new","明"))),
                "departed recipient is not resolved by name or player identity");
        legacy.put("role","assistant").put("name","").put("speakerId","id-a");
        ChatSearch.Row author=new ChatSearch.Row(legacy,1,"洛","",true,members);
        check("角色 · 明".equals(author.speaker) && "私聊 · 明".equals(author.label),
                "search uses current sender name when the original signature is missing");
        legacy.put("privateName","明");
        check("私聊 · 明（原成员）".equals(SceneAccess.label(legacy,Collections.singletonMap("id-b","明"))),
                "historical label kept for removed member");

        StringBuilder text = new StringBuilder("🌙");
        for (int i = 0; i < 5000; i++) text.append("松林");
        text.append("🌙123456789012345线索\n");
        for (int i = 0; i < 100; i++) text.append("🌙");
        rows.add(new ChatSearch.Row(new JSONObject().put("content", text.toString()), 5, "", "", false));
        ChatSearch.Hit result = ChatSearch.find(rows, "线索", null, false).get(0);
        check(result.offset == text.indexOf("线索") && result.length == 2,
                "jump offset and length are UTF-16 indices into original text");
        String excerpt = result.excerpt();
        check(excerpt.contains("线索") && excerpt.length() <= 90 && !excerpt.contains("\n")
                && StandardCharsets.UTF_8.newEncoder().canEncode(excerpt), "long message excerpt and Unicode boundaries");
        rows.clear();
        for (int i = 0; i < 20000; i++) {
            JSONObject row = new JSONObject().put("who","user").put("content","车站" + i);
            if (i % 10 == 0) row.put("favorite",true);
            rows.add(new ChatSearch.Row(row,i+1,"洛","梅",false));
        }
        List<ChatSearch.Hit> hits = ChatSearch.find(rows, "车站1", "我 · 洛", true);
        check(hits.size() == 1111 && hits.get(0).row.number == 19991,
                "combined search on 20,000 entries");
        check(ChatSearch.find(Collections.emptyList(), "", null, false).isEmpty(), "empty archive");
    }
}
