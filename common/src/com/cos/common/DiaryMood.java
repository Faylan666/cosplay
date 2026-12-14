package com.cos.common;

import java.util.LinkedHashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The short label is only a preview. Keep the original sequence for details and export. */
public final class DiaryMood {
    private static final Pattern WORD = Pattern.compile("[^、，,；;\\r\\n]+");

    private DiaryMood() {}

    public static String summary(String raw) {
        Matcher matcher = WORD.matcher(raw);
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        StringBuilder label = new StringBuilder();
        while (matcher.find()) {
            String word = matcher.group().trim();
            if (word.isEmpty() || !seen.add(word)) continue;
            if (seen.size() > 3) return label.append('…').toString();
            if (label.length() > 0) label.append('、');
            label.append(word);
        }
        return label.toString();
    }
}
