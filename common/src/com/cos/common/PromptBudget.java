package com.cos.common;

import org.json.JSONObject;
import java.util.*;

/** A character budget for settings, independent of history and fixed system instructions. */
public final class PromptBudget {
    public static final int LIMIT = 24000;
    private static final String GAP = "\n…〔节选〕…\n";
    private PromptBudget() {}

    // Short fields keep their full text. Unused space goes to the remaining long fields.
    public static String[] fit(String query, String... fields) {
        return fitWithin(LIMIT, query, fields);
    }

    // The current player message must always reach the model verbatim.
    public static String[] history(List<JSONObject> rows, int from, int end) {
        if (from >= end) return new String[0];
        String latest = ChatApi.string(rows.get(end - 1), "content");
        String[] old = new String[end - from - 1];
        for (int i = from; i < end - 1; i++) old[i - from] = ChatApi.string(rows.get(i), "content");
        String[] result = Arrays.copyOf(fitWithin(48000, latest, old), old.length + 1);
        result[old.length] = latest;
        return result;
    }

    private static String[] fitWithin(int left, String query, String[] fields) {
        String[] result = fields.clone();
        int count = fields.length;
        boolean[] done = new boolean[count];
        boolean changed;
        do {
            changed = false;
            for (int i = 0; i < fields.length && count > 0; i++) {
                if (!done[i] && fields[i].length() <= left / count) {
                    done[i] = true;
                    left -= fields[i].length();
                    count--;
                    changed = true;
                }
            }
        } while (changed && count > 0);
        if (count == 0) return result;
        Set<String> terms = new LinkedHashSet<>();
        for (int i = query.length() - 1; i > 0 && terms.size() < 64; i--) {
            if (Character.isLetterOrDigit(query.charAt(i)) && Character.isLetterOrDigit(query.charAt(i-1)))
                terms.add(query.substring(i-1, i+1));
        }
        for (int i = 0; i < fields.length; i++)
            if (!done[i]) result[i] = excerpt(fields[i], left / count, terms);
        return result;
    }

    private static int cut(String s, int i) {
        return i > 0 && i < s.length() && Character.isLowSurrogate(s.charAt(i)) ? i - 1 : i;
    }

    private static String excerpt(String s, int limit, Set<String> terms) {
        if (limit < 64) return s.substring(0, cut(s, limit));
        int room = limit - 2 * GAP.length() - 3;
        int head = cut(s, room / 3);
        int tail = cut(s, s.length() - room / 3);
        int width = room / 3;
        int at = head, highest = 0;
        // Score middle windows by distinct matches, without allocating substrings for every character.
        for (int start = head; !terms.isEmpty() && start < tail; start += width) {
            String window = s.substring(start, Math.min(start + width, tail));
            int score = 0;
            for (String term : terms) if (window.contains(term)) score++;
            if (score > highest) { highest = score; at = start; }
        }
        at = cut(s, Math.min(at, tail - width));
        return s.substring(0, head) + (at > head ? GAP : "") + s.substring(at, cut(s, at + width))
                + GAP + s.substring(tail);
    }

    public static String query(List<JSONObject> log) {
        int p = ReplyChoices.player(log);
        return p < 0 ? "" : ChatApi.string(log.get(p), "content");
    }
}
