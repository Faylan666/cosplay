package com.cos.common;

import java.util.ArrayList;
import java.util.List;

public final class DiaryMemory {
    public static final int RECENT = 0;
    public static final int PINNED = 1;
    public static final int EXCLUDED = 2;

    public interface Entry {
        int memoryMode();
    }

    private DiaryMemory() {}

    public static <T extends Entry> List<T> select(List<T> diary, int limit) {
        return select(diary, limit, entry -> true);
    }

    public interface Eligible<T> { boolean include(T entry); }

    public static <T extends Entry> List<T> select(List<T> diary, int limit, Eligible<T> eligible) {
        boolean[] selected = new boolean[diary.size()];
        int remaining = limit;
        for (int mode = PINNED; mode >= RECENT && remaining > 0; mode--) {
            for (int i = diary.size() - 1; i >= 0 && remaining > 0; i--) {
                if (diary.get(i).memoryMode() == mode && eligible.include(diary.get(i))) {
                    selected[i] = true;
                    remaining--;
                }
            }
        }
        List<T> result = new ArrayList<>();
        for (int i = 0; i < diary.size(); i++) if (selected[i]) result.add(diary.get(i));
        return result;
    }

    public static int normalize(int mode) {
        return mode == PINNED || mode == EXCLUDED ? mode : RECENT;
    }

    public static String excerpt(String content, int limit) {
        if (content.length() <= limit) return content;
        if (limit > 0 && Character.isHighSurrogate(content.charAt(limit - 1))) limit--;
        return content.substring(0, limit) + "…";
    }
}
