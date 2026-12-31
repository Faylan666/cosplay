package com.cos.common;

import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.List;

/** A local streaming checkpoint. A changed prompt can never silently replay an old prefix. */
public final class TurnDraft {
    private static final int MAX=65536;
    private final SharedPreferences prefs;
    private final String key, turn, request;
    private long savedAt;

    static String key(String id) { return "unfinished_"+id; }
    private static String turn(List<JSONObject> rows) {
        if (ChatApi.lastUserMessage(rows).isEmpty()) return "";
        return rows.size()+"-"+PlotJournal.fingerprint(rows.get(rows.size()-1));
    }

    public static boolean pending(SharedPreferences prefs,String id,List<JSONObject> rows) {
        String value=prefs.getString(key(id),"");
        return !value.isEmpty() && value.startsWith(turn(rows)+"\n");
    }

    public static void clear(SharedPreferences prefs,String id) {
        if (prefs.contains(key(id))) prefs.edit().remove(key(id)).apply();
    }

    TurnDraft(SharedPreferences prefs,String id,List<JSONObject> rows,String endpoint,String actor,JSONObject body) {
        this.prefs=prefs;
        key=key(id);
        turn=turn(rows);
        request=DiarySource.hash(new org.json.JSONArray().put(endpoint).put(actor).put(body).toString());
    }

    String read() {
        String value=prefs.getString(key,"");
        if (turn.isEmpty() || !value.startsWith(turn+"\n")) return "";
        int split=value.indexOf('\n',turn.length()+1);
        return split<0?"":value.substring(split+1);
    }

    boolean matches() { return prefs.getString(key,"").startsWith(turn+"\n"+request+"\n"); }

    void save(String prefix,boolean force) {
        if (turn.isEmpty() || prefix.isEmpty()) return;
        if (prefix.length()>MAX) { discard(); return; }
        long now=android.os.SystemClock.elapsedRealtime();
        if (!force && savedAt!=0 && now-savedAt<750) return;
        savedAt=now;
        prefs.edit().putString(key,turn+"\n"+request+"\n"+prefix).apply();
    }

    void discard() {
        if (prefs.getString(key,"").startsWith(turn+"\n")) prefs.edit().remove(key).apply();
    }
}
