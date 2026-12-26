package com.cos.common;

import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

/** The journal and the model opt-in are separate. Importing another player's
 * journal never allows its contents into network requests without review. */
public final class PlotStore {
    private PlotStore() {}
    public static String key(String id) { return "plots_"+id; }
    static String off(String id) { return "plotsOff_"+id; }

    public static SharedPreferences.Editor clear(SharedPreferences.Editor edit,String id) {
        return edit.remove(key(id)).remove(off(id));
    }

    static String raw(SharedPreferences prefs,String id) {
        return prefs.getString(key(id),"");
    }

    public static boolean enabled(SharedPreferences prefs,String id) {
        return !prefs.getBoolean(off(id),false);
    }

    public static void inherit(SharedPreferences.Editor edit,String id,SharedPreferences prefs,String original) {
        edit.putBoolean(off(id),!enabled(prefs,original));
    }

    public static void prepare(SharedPreferences prefs,String id,boolean group,PagedChat rows) {
        String raw=raw(prefs,id);
        if (!raw.isEmpty() && enabled(prefs,id)) PlotSnapshot.read(raw,group,rows);
    }

    static PlotView view(SharedPreferences prefs,String id,List<JSONObject> rows,
                         Collection<String> viewers,String direct,int end,StoryDay.Moment moment) {
        String raw=raw(prefs,id);
        if (raw.isEmpty() || !enabled(prefs,id)) return null;
        PlotSnapshot copy=PlotSnapshot.read(raw,viewers!=null,rows);
        if (copy.journal.size()==0 || rows instanceof PagedChat && ((PagedChat)rows).broken()) return null;
        Map<String,String> names=viewers==null ? Collections.emptyMap() : new StoryBook(prefs,id).names();
        return new PlotView(copy,names,viewers,direct,end,moment);
    }

    // All authors run on the main thread. Compare to the exact revision the
    // player reviewed before publishing, including a concurrent archive reset.
    static void save(SharedPreferences prefs,String id,PlotSnapshot previous,String updated) throws JSONException {
        if (!previous.error.isEmpty() || !raw(prefs,id).equals(previous.raw))
            throw new JSONException("剧情簿已变化，请重新打开");
        new PlotJournal(updated,previous.journal.group);
        prefs.edit().putString(key(id),updated).apply();
    }
}
