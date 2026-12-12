package com.cos.common;

import org.json.JSONObject;
import java.util.*;
import java.util.regex.*;

/** Remove repeated decorative stage directions only from the outgoing context copy. */
public final class ReplyStyle {
    private static final Pattern ACTION = Pattern.compile("[（(]([^()（）\\n]{1,32})[）)]");
    private static final Pattern GESTURE = Pattern.compile(
            "(?:轻轻|微微|缓缓|不由得|又)?(?:挑了挑眉|挑眉|勾了勾嘴角|勾起嘴角|嘴角上扬|轻笑一声|笑了笑|眨了眨眼|歪了歪头|耸了耸肩|叹了口气)[。…]*");
    private final Set<String> seen = new HashSet<>();

    public String clean(String speaker, String text) {
        Matcher match = ACTION.matcher(text);
        StringBuffer result = new StringBuffer();
        while (match.find()) {
            String action = match.group(1).trim();
            if (GESTURE.matcher(action).matches() && !seen.add(speaker + "\n" + action)) {
                match.appendReplacement(result, "");
            }
        }
        return match.appendTail(result).toString().trim();
    }

    public static String guidance(List<JSONObject> log, int end, boolean group) {
        int questions = 0, lines = 0;
        for (int i = end - 1; i >= Math.max(0, end - 12) && lines < 3; i--) {
            JSONObject m = log.get(i);
            String who = m.optString("who", m.optString("role"));
            if ("user".equals(who) || "narrator".equals(who)) continue;
            String text = ChatApi.string(m, "content").trim();
            if (text.endsWith("？") || text.endsWith("?")) questions++;
            lines++;
        }
        return "\n【表达】按人设和当下情绪选择长短。直接接话，不复述玩家原句。避免重复最近的开头、动作和语气词，没必要时省略动作。"
                + (questions >= 2 ? "最近追问较多，这次用陈述句收尾。" : "不必每次都以问题结尾。")
                + (group ? "不同成员各说自己的看法，不轮流重复同一句意思。" : "") + "\n";
    }
}
