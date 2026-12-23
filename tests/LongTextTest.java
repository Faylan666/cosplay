package com.cos.common;

import java.util.*;
import org.json.*;

public class LongTextTest {
    public static void main(String[] args) throws Exception {
        List<JSONObject> history = new ArrayList<>();
        String longText = "候车厅🌙".repeat(20000);
        for (int i = 0; i < 24; i++) history.add(new JSONObject().put("content", longText));
        String[] result = PromptBudget.history(history, 0, 24);
        int size = 0;
        for (int i = 0; i < 23; i++) {
            size += result[i].length();
            if (!result[i].contains("节选") || !result[i].equals(new String(result[i].getBytes("UTF-8"), "UTF-8")))
                throw new AssertionError("invalid excerpt");
        }
        if (size > 48000 || !result[23].equals(longText) || !history.get(0).getString("content").equals(longText))
            throw new AssertionError("history budget");
        if (!"好。".equals(ContextFilter.sanitizeForContext("行，我认。好。", 1))
                || !ContextFilter.dropWholeTurn("行，我认。", 2)) throw new AssertionError("context filter");
        JSONArray transcript = new JSONArray().put(new JSONObject().put("发言者","我")
                .put("内容","林把两张车票放进了蓝色背包的内袋。"));
        String prompt = DiaryPrompt.build("test","林","",transcript)
                .getJSONArray("messages").getJSONObject(0).getString("content");
        String named = DiaryPrompt.build("test","林","舟",transcript)
                .getJSONArray("messages").getJSONObject(0).getString("content");
        if (!prompt.contains("第一人称") || !prompt.contains("未填写玩家名字") || named.contains("未填写玩家名字"))
            throw new AssertionError("diary perspective");
        SearchIndex.Page page = new SearchIndex.Page();
        page.add("白桦车站是我们的约定地点", "林");
        if (!page.possible("白桦车站") || page.possible("森林公园") || !page.possible("Aa") || !page.possible("站"))
            throw new AssertionError("page index");
        System.out.println("PASS long context, original, emoji, filter and page index");
    }
}
