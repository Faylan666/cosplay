package com.cos.common;

import java.util.*;

/** Session-local page index. Hash collisions cause an extra page read, never a match.
 * Index exact CJK pairs; leave Unicode case folding and final offsets to Pattern. */
final class SearchIndex {
    private final Map<Integer, Page> pages = new HashMap<>();

    static final class Page {
        final Set<String> speakers = new LinkedHashSet<>();
        private final BitSet pairs = new BitSet(8192);

        private static int pair(String text, int i) {
            char a = text.charAt(i - 1), b = text.charAt(i);
            if (a < 0x3400 || a > 0x9fff || b < 0x3400 || b > 0x9fff) return -1;
            return (a * 257 + b) & 8191;
        }

        void add(String body, String speaker) {
            speakers.add(speaker);
            for (int i = 1; i < body.length(); i++) {
                int key = pair(body, i);
                if (key >= 0) pairs.set(key);
            }
        }

        boolean possible(String query) {
            for (int i = 1; i < query.length(); i++) {
                int key = pair(query, i);
                if (key >= 0 && !pairs.get(key)) return false;
            }
            return true;
        }
    }

    Page get(int number) { return pages.get(number); }
    void complete(int number, Page page) { pages.put(number, page); }
}
