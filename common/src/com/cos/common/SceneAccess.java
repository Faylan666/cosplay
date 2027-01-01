package com.cos.common;

import java.util.*;
import org.json.*;

/** Missing audience means a public message from a legacy archive. */
public final class SceneAccess {
    private SceneAccess() {}

    public static void stamp(JSONObject line, JSONArray audience, String direct) {
        try {
            line.put("audience", audience);
            if (!direct.isEmpty()) line.put("privateTo", direct);
        } catch (JSONException bad) { throw new IllegalArgumentException(bad); }
    }

    public static boolean visible(JSONObject line, Collection<String> viewers, String direct) {
        if (line.has("privateTo") && (direct.isEmpty() || !direct.equals(line.optString("privateTo")))) return false;
        if (!line.has("audience")) return !line.optBoolean("limitedAudience");
        JSONArray ids = line.optJSONArray("audience");
        if (ids == null || viewers.isEmpty()) return false;
        for (String viewer : viewers) {
            boolean found = false;
            for (int i = 0; i < ids.length(); i++) if (viewer.equals(ids.optString(i))) { found = true; break; }
            if (!found) return false;
        }
        return true;
    }

    /** Applied only after visibility filtering. Keep member IDs and audience lists local. */
    public static String channel(JSONObject visibleLine) {
        if (visibleLine.has("privateTo")) return "【私聊】";
        if (visibleLine.optBoolean("limitedAudience")) return "【群聊·你在场】";
        return visibleLine.has("audience") ? "【群聊】" : "";
    }

    static final class Window {
        final List<String> viewers;
        final String direct;
        final int end, limit;
        List<JSONObject> rows;
        String recap;
        String memoryScope;
        // Keep at most three short scoped windows. Do not pin giant messages.
        boolean small() {
            int remaining=256*1024;
            for (JSONObject row:rows) {
                remaining-=ChatApi.string(row,"content").length();
                if (remaining<0 || row.has("otherReplies")) return false;
            }
            return true;
        }

        Window(List<String> viewers, String direct, int end, int limit) {
            this.viewers = viewers;
            this.direct = direct;
            this.end = end;
            this.limit = limit;
        }
    }

    /** Walk backwards until we have enough visible messages for the prompt. */
    public static List<JSONObject> recent(List<JSONObject> log, Collection<String> viewers, String direct,
                                          int end, int limit) {
        Window cached = log instanceof PagedChat ? ((PagedChat) log).window : null;
        if (cached != null && cached.rows != null && cached.end == end && cached.limit == limit
                && cached.direct.equals(direct) && cached.viewers.equals(viewers)) return cached.rows;
        return extend(log,viewers,direct,end,limit,null);
    }

    // Only append to a previously filtered prefix of this exact audience. A
    // correction, rewind or archive switch discards those windows first.
    static List<JSONObject> extend(List<JSONObject> log,Collection<String> viewers,String direct,
                                   int end,int limit,Window prior) {
        List<JSONObject> rows = new ArrayList<>();
        int first=prior==null ? 0 : prior.end;
        for (int i = Math.min(end, log.size()) - 1; i >= first && rows.size() < limit; i--) {
            if (PagedChat.hidden(log,i,direct)) {
                i-=i%PagedChat.PAGE;
                continue;
            }
            JSONObject row = log.get(i);
            if (visible(row, viewers, direct)) rows.add(row);
        }
        Collections.reverse(rows);
        if (prior==null || rows.size()>=limit) return rows;
        int at=Math.max(0,prior.rows.size()-(limit-rows.size()));
        List<JSONObject> result=new ArrayList<>(prior.rows.subList(at,prior.rows.size()));
        result.addAll(rows);
        return result;
    }

    static final class Scoped extends AbstractList<JSONObject> {
        final PagedChat log;
        final String scope;
        final List<String> viewers;
        final String direct;
        final boolean turns;
        Scoped(PagedChat log, Collection<String> viewers, String direct, boolean turns) {
            this.log = log;
            this.viewers = new ArrayList<>(viewers);
            this.direct = direct;
            this.turns = turns;
            scope = new JSONArray().put(new JSONArray(this.viewers)).put(direct).put(turns).toString();
        }
        public int size() { return log.size(); }
        public JSONObject get(int i) {
            HistoryPages.Summary info=log.summary(i);
            if (info!=null && info.excludes(direct))
                return turns && (info.players & 1L<<(i%PagedChat.PAGE))!=0
                        ? StoryBook.put(new JSONObject(),"who","user") : new JSONObject();
            JSONObject line = log.get(i);
            if (visible(line, viewers, direct)) return line;
            if (turns && "user".equals(line.optString("who", line.optString("role"))))
                return StoryBook.put(new JSONObject(), "who", "user");
            return new JSONObject();
        }
    }

    public static List<JSONObject> view(List<JSONObject> log, Collection<String> viewers, String direct, boolean keepIndices) {
        if (keepIndices && log instanceof PagedChat && ((PagedChat) log).paged())
            return new Scoped((PagedChat) log, viewers, direct, false);
        List<JSONObject> result = new ArrayList<>();
        for (JSONObject m : log) {
            if (visible(m, viewers, direct)) result.add(m);
            else if (keepIndices) result.add(new JSONObject());
        }
        return result;
    }

    // Preserve the turn numbers used by manual relationship corrections without exposing hidden text.
    public static List<JSONObject> relationshipView(List<JSONObject> log, Collection<String> viewers, String direct) {
        if (log instanceof PagedChat && ((PagedChat) log).paged())
            return new Scoped((PagedChat) log, viewers, direct, true);
        List<JSONObject> result = new ArrayList<>();
        JSONObject placeholder = new JSONObject();
        try { placeholder.put("who", "user"); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        for (JSONObject line : log) {
            if (visible(line, viewers, direct)) result.add(line);
            else if ("user".equals(line.optString("who", line.optString("role")))) result.add(placeholder);
            else result.add(new JSONObject()); // Keep anchored growth evidence at its original index.
        }
        return result;
    }

    // A private target identifies the conversation. It is never proof of who
    // wrote the message. In particular, don't use it to rename the player.
    public static String label(JSONObject m, Map<String,String> members) {
        String name = ChatApi.string(m, "name").trim();
        if (!m.has("privateTo")) return name;
        String recipient=ChatApi.string(m,"privateTo");
        String old=ChatApi.string(m,"privateName").trim();
        if (old.isEmpty() && !"user".equals(DiarySource.speakerRole(m))) old=name;
        String current=members==null || recipient.isEmpty() ? null : members.get(recipient);
        if (current!=null && !current.trim().isEmpty()) return "私聊 · "+current;
        if (old.isEmpty()) return "私聊 · 原成员";
        return "私聊 · "+old+(members==null?"":"（原成员）");
    }
}
