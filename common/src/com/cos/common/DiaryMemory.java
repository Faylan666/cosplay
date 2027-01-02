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

    /** Read-only source for prompt selection. Visibility, sources, speaker
     * and pin policy must be checked afresh on every selection. Editing
     * dialogs always parse their own mutable copy. */
    public static final class Source<T extends Entry> {
        public interface Decoder<T> { T read(org.json.JSONObject object) throws Exception; }
        private String archive, raw;
        private List<T> entries;

        public List<T> read(android.content.SharedPreferences prefs,String id,Decoder<T> decoder) {
            String text;
            try { text=prefs.getString("diary_"+id,""); }
            catch (ClassCastException invalid) { text=""; }
            if (text!=null && text.equals(raw) && id.equals(archive)) return entries;
            entries=null;
            raw=archive=null;
            List<T> list=new ArrayList<>();
            if (text==null || text.isEmpty()) return list;
            try {
                org.json.JSONArray data=new org.json.JSONArray(text);
                for (int i=0;i<data.length();i++) {
                    org.json.JSONObject row=data.optJSONObject(i);
                    if (row!=null) list.add(decoder.read(row));
                }
            } catch (Exception invalid) { return list; }
            if (text.length()<=512*1024 && list.size()<=2000) {
                raw=text;
                archive=id;
                entries=java.util.Collections.unmodifiableList(list);
            }
            return list;
        }
    }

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
