package com.cos.common;

import android.content.SharedPreferences;

public final class ChatDraft {
    private ChatDraft() {}

    public static String key(String archiveId) {
        return "draft_" + archiveId;
    }

    public static void save(SharedPreferences prefs, String archiveId, String text) {
        String key = key(archiveId);
        if (text.equals(prefs.getString(key, ""))) return;
        SharedPreferences.Editor edit = prefs.edit();
        if (text.isEmpty()) edit.remove(key);
        else edit.putString(key, text);
        edit.apply();
    }
}
