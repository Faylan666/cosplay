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
        return edit.remove(TurnDraft.key(id)).remove(PlotReview.key(id)).remove(key(id)).remove(off(id)).remove(PlotTrail.key(id));
    }

    static String raw(SharedPreferences prefs,String id) {
        return prefs.getString(key(id),"");
    }

    public static boolean enabled(SharedPreferences prefs,String id) {
        return !prefs.getBoolean(off(id),false);
    }

    public static void inherit(SharedPreferences.Editor edit,String id,SharedPreferences prefs,String original) {
        edit.putBoolean(off(id),!enabled(prefs,original))
                .putBoolean(PlotTrail.key(id),prefs.getBoolean(PlotTrail.key(original),false));
    }

    public static boolean afterChoice(SharedPreferences prefs,String id,boolean group,int player,int end) {
        if (player<0 || end<=player+1) return false;
        String prior=raw(prefs,id), timeline=prefs.getString("timeline_"+id,"");
        if (prior.isEmpty() && timeline.isEmpty()) return true;
        SharedPreferences.Editor edit=prefs.edit();
        try {
            if (!prior.isEmpty()) {
                String next=new PlotJournal(prior,group).afterChoice(player,end);
                if (next!=null) edit.putString(key(id),next);
            }
            if (!timeline.isEmpty()) {
                JSONArray nodes=new JSONArray(timeline);
                boolean changed=false;
                for (int i=0;i<nodes.length();i++) {
                    JSONObject node=nodes.getJSONObject(i);
                    int at=node.optInt("dateFrom",-1);
                    if (at>player+1 && at!=end) {
                        node.put("dateFrom",end);
                        changed=true;
                    }
                }
                if (changed) edit.putString("timeline_"+id,nodes.toString());
            }
            edit.apply();
            return true;
        } catch (JSONException | IllegalArgumentException invalid) {
            // Keep the original data available for inspection or export.
            return false;
        }
    }

    public static void prepare(SharedPreferences prefs,String id,boolean group,PagedChat rows) {
        String raw=raw(prefs,id);
        if (!raw.isEmpty() && enabled(prefs,id)) PlotSnapshot.read(raw,group,rows);
    }

    public static String replay(SharedPreferences prefs,String id,List<JSONObject> rows,List<String> viewers,
                                String direct,int end,JSONArray timeline,int window) {
        if (end<=0 || !enabled(prefs,id) || !prefs.getBoolean(PlotTrail.key(id),false)) return "";
        JSONObject row=rows.get(end-1);
        if (viewers!=null && !SceneAccess.visible(row,viewers,direct)) return "";
        String query=StoryBook.player(row);
        if (!PlotTrail.asks(query)) return "";
        PlotTrail trail=PlotTrail.scan(rows,end,viewers,direct,timeline);
        if (window<0 || rows instanceof PagedChat && ((PagedChat)rows).broken()) return "";
        return trail.prompt(query,viewers==null?Collections.emptyMap():StoryBook.names(prefs,id),window);
    }

    static PlotView view(SharedPreferences prefs,String id,List<JSONObject> rows,
                         Collection<String> viewers,String direct,int end,StoryDay.Moment moment) {
        String raw=raw(prefs,id);
        if (raw.isEmpty() || !enabled(prefs,id)) return null;
        PlotSnapshot copy=PlotSnapshot.read(raw,viewers!=null,rows);
        if (copy.journal.size()==0 || rows instanceof PagedChat && ((PagedChat)rows).broken()) return null;
        Map<String,String> names=viewers==null ? Collections.emptyMap() : StoryBook.names(prefs,id);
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
