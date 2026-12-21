package com.cos.common;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DiaryReply {
    private static final Pattern MOOD = Pattern.compile("<心情[:：]([^<>]*)>\\s*$");
    public final String content;
    public final String mood;
    public org.json.JSONArray sources;
    public String storyDay = "";

    private DiaryReply(String content, String mood) {
        this.content = content;
        this.mood = mood;
    }

    public static DiaryReply parse(String reply) throws IOException {
        Matcher match = MOOD.matcher(reply);
        String content = reply.trim();
        String mood = "";
        if (match.find()) {
            content = reply.substring(0, match.start()).trim();
            mood = match.group(1).trim();
        }
        if (content.isEmpty()) throw new IOException("模型没有返回日记正文");
        return new DiaryReply(content, mood);
    }
}
