package com.cos.common;

import java.util.*;
import org.json.*;

/**
 * Optional hints for complete pages. No message, name or unselected variant is
 * stored. An absent hint always falls back to the source. A match is never a
 * grant of access: recheck every visible row against the actual audience.
 */
final class HistoryPages {
    static final int MAX_PAGES=5000;
    static final long FULL=(1L<<PagedChat.PAGE)-1;

    static final class Summary {
        final long players, clockUsers, headings, stars, privateTargets;
        final SearchIndex.Terms terms;

        Summary(JSONArray page,int start) {
            long users=0, dates=0, heads=0, favorites=0, targets=0;
            boolean direct=true;
            terms=new SearchIndex.Terms();
            for (int i=0;i<PagedChat.PAGE;i++) {
                JSONObject line=page.optJSONObject(start+i);
                String text=ChatApi.string(line,"content");
                terms.add(text);
                if ("user".equals(line.optString("who",line.optString("role")))) users|=1L<<i;
                if ("user".equals(DiarySource.speakerRole(line))) {
                    dates|=1L<<i;
                    if (StoryDay.candidate(text)) heads|=1L<<i;
                }
                if (line.optBoolean("favorite")) favorites|=1L<<i;
                if (!line.has("privateTo")) direct=false;
                if (direct) targets|=1L<<(line.optString("privateTo").hashCode()&63);
            }
            players=users; clockUsers=dates; headings=heads; stars=favorites;
            privateTargets=direct ? targets : 0;
        }

        Summary(long players,long users,long headings,long stars,long targets,SearchIndex.Terms terms) {
            this.players=players;
            clockUsers=users;
            this.headings=headings;
            this.stars=stars;
            privateTargets=targets;
            this.terms=terms;
        }

        boolean excludes(String direct) {
            return privateTargets!=0 && (direct.isEmpty() || (privateTargets & 1L<<(direct.hashCode()&63))==0);
        }
    }

    interface Storage {
        Map<Integer,Summary> load();
        void save(Map<Integer,Summary> records);
    }

    private final Map<Integer,Summary> pages=new HashMap<>();
    private final Map<Integer,Summary> pending=new HashMap<>();
    private Storage store;
    private boolean loaded;
    private int revision;

    synchronized void attach(Storage storage) {
        store=storage;
    }

    Summary get(int epoch,int page) {
        Storage source;
        synchronized (this) {
            if (epoch!=revision || page>=MAX_PAGES) return null;
            if (loaded || store==null) return pages.get(page);
            source=store;
            loaded=true;
        }
        Map<Integer,Summary> directory=source.load();
        synchronized (this) {
            if (epoch!=revision || source!=store) return null;
            pages.putAll(directory);
            return pages.get(page);
        }
    }

    void add(int epoch,int page,JSONArray rows) {
        if (rows.length()!=PagedChat.PAGE || page>=MAX_PAGES) return;
        synchronized (this) {
            if (epoch!=revision || pages.containsKey(page)) return;
        }
        Summary summary=new Summary(rows,0);
        synchronized (this) {
            if (epoch!=revision || pages.containsKey(page)) return;
            pages.put(page,summary);
            if (store!=null) pending.put(page,summary);
        }
    }

    // Workers flush accumulated pages in a single optional transaction. Do not
    // hold the UI's history lock while writing to SQLite.
    void flush(int epoch) {
        Storage destination;
        Map<Integer,Summary> data;
        synchronized (this) {
            if (epoch!=revision || store==null || pending.isEmpty()) return;
            data=new HashMap<>(pending);
            pending.clear();
            destination=store;
        }
        destination.save(data);
    }

    // A late worker from before the edit cannot repopulate a removed hint.
    synchronized int edit(int page,boolean truncate) {
        loaded=true;
        if (truncate) {
            Iterator<Integer> it=pages.keySet().iterator();
            while (it.hasNext()) if (it.next()>=page) it.remove();
        } else pages.remove(page);
        pending.clear();
        return ++revision;
    }
}
