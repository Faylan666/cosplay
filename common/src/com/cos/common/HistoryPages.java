package com.cos.common;

import java.util.*;
import org.json.*;

/**
 * Hints about complete 60-message pages already read from disk. No text, names
 * or unselected variants are kept. A miss always falls back to the original
 * reader. A page can exclude an audience but can never grant access to a row.
 */
final class HistoryPages {
    static final class Summary {
        final long players;
        final boolean allPrivate;
        private final String only;

        Summary(JSONArray page) {
            long mask=0;
            boolean direct=true;
            String target=null;
            for (int i=0;i<page.length();i++) {
                JSONObject line=page.optJSONObject(i);
                if ("user".equals(line.optString("who",line.optString("role")))) mask|=1L<<i;
                if (!line.has("privateTo")) direct=false;
                if (direct) {
                    String id=line.optString("privateTo");
                    if (i==0) target=id;
                    else if (!id.equals(target)) target=null;
                }
            }
            players=mask;
            allPrivate=direct;
            only=direct && target!=null && target.length()<=128 ? target : null;
        }

        boolean excludes(String direct) {
            return allPrivate && (direct.isEmpty() || only!=null && !only.equals(direct));
        }
    }

    private final Map<Integer,Summary> pages=new HashMap<>();
    private int revision;

    synchronized Summary get(int page) { return pages.get(page); }

    synchronized void add(int epoch,int page,JSONArray rows) {
        if (epoch==revision && rows.length()==PagedChat.PAGE && !pages.containsKey(page))
            pages.put(page,new Summary(rows));
    }

    // A late worker from before the edit cannot repopulate a removed hint.
    synchronized int edit(int page,boolean truncate) {
        if (truncate) {
            Iterator<Integer> it=pages.keySet().iterator();
            while (it.hasNext()) if (it.next()>=page) it.remove();
        } else pages.remove(page);
        return ++revision;
    }
}
