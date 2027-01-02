package com.cos.common;

import org.json.*;
import java.util.*;

/** Visible messages only. All positions refer to the original log, even in private chats. */
public final class DiaryBatch {
    public static final int MAX_MESSAGES = 20, MAX_CALLS = 5;
    public final int from, end;
    public final String storyDay, uid;
    public final JSONArray transcript = new JSONArray(), sources = new JSONArray();

    private DiaryBatch(List<JSONObject> rows, List<Integer> indices, String author, String uid, String day, int start)
            throws JSONException {
        this.from=start;
        this.uid=uid;
        storyDay = day;
        end = indices.get(indices.size() - 1) + 1;
        // Keep separate source ranges across holes. No hidden content or digest enters this diary.
        for (int i = 0; i < indices.size();) {
            int from = indices.get(i++), to = from + 1;
            while (i < indices.size() && indices.get(i) == to) { i++; to++; }
            sources.put(DiarySource.capture(rows, from, to).getJSONObject(0));
            JSONArray part = DiarySource.transcript(rows, from, to, author, uid != null, uid);
            for (int j = 0; j < part.length(); j++) transcript.put(part.get(j));
        }
    }

    private static boolean include(JSONObject row, Set<String> viewers, String uid) {
        if (uid != null && ("narrator".equals(DiarySource.speakerRole(row))
                || !SceneAccess.visible(row, viewers, uid))) return false;
        return !ChatApi.string(row, "content").trim().isEmpty();
    }

    public static String pendingLabel(List<JSONObject> rows, int anchor, String uid) {
        if (rows instanceof PagedChat && ((PagedChat) rows).paged()
                && rows.size() - DiarySource.start(anchor, rows.size()) > 120) return "按批次查找待记消息";
        return "待记 " + pending(rows, anchor, uid) + " 条";
    }

    public static int pending(List<JSONObject> rows, int anchor, String uid) {
        Set<String> viewers = Collections.singleton(uid);
        int count = 0;
        for (int i = DiarySource.start(anchor, rows.size()); i < rows.size(); i++) {
            if (uid!=null && PagedChat.hidden(rows,i,uid)) { i+=PagedChat.PAGE-i%PagedChat.PAGE-1; continue; }
            if (include(rows.get(i), viewers, uid)) count++;
        }
        return count;
    }

    /** Optional early flush. Compare only the current and previous visible player turns. */
    public static boolean crossedDay(List<JSONObject> rows, int anchor, String uid, JSONArray timeline) {
        Set<String> viewers = Collections.singleton(uid);
        int last = -1;
        int start = DiarySource.start(anchor,rows.size());
        for (int i=rows.size()-1;i>=start;i--) {
            if (uid!=null && PagedChat.hidden(rows,i,uid)) { i-=i%PagedChat.PAGE; continue; }
            JSONObject row = rows.get(i);
            if (!"user".equals(DiarySource.speakerRole(row)) || !include(row,viewers,uid)) continue;
            if (last<0) { last=i; continue; }
            String direct = uid!=null && rows.get(last).has("privateTo") ? uid : "";
            StoryDay.Clock clock = new StoryDay.Clock(rows,uid==null ? null : viewers,direct,timeline);
            String today = clock.row(last);
            return !today.isEmpty() && !today.equals(clock.row(i));
        }
        return false;
    }

    public static List<DiaryBatch> plan(List<JSONObject> rows, int anchor, int cutoff,
            int span, String author, String uid, int calls) throws JSONException {
        return plan(rows,anchor,cutoff,span,author,uid,calls,null);
    }

    public static List<DiaryBatch> plan(List<JSONObject> rows, int anchor, int cutoff,
            int span, String author, String uid, int calls, JSONArray timeline) throws JSONException {
        int limit = Math.max(1, Math.min(MAX_MESSAGES, span));
        int stop = Math.max(0, Math.min(cutoff, rows.size()));
        // A frozen cutoff may predate an otherwise valid saved cursor.
        int cursor = DiarySource.start(anchor, rows.size());
        Set<String> viewers = Collections.singleton(uid);
        List<DiaryBatch> batches = new ArrayList<>();
        StoryDay.Clock shared = new StoryDay.Clock(rows,uid==null ? null : viewers,"",timeline);
        StoryDay.Clock personal = uid==null ? shared : new StoryDay.Clock(rows,viewers,uid,timeline);
        while (cursor < stop && batches.size() < Math.min(MAX_CALLS, calls)) {
            List<Integer> indices = new ArrayList<>();
            String day = null;
            int turn = 0;
            for (int i = cursor; i < stop; i++) {
                if (uid!=null && PagedChat.hidden(rows,i,uid)) { i+=PagedChat.PAGE-i%PagedChat.PAGE-1; continue; }
                JSONObject row = rows.get(i);
                if (rows instanceof PagedChat && ((PagedChat) rows).broken())
                    throw new JSONException("聊天页无法读取，未推进日记进度");
                if (!include(row, viewers, uid)) continue;
                String current = (row.has("privateTo") ? personal : shared).row(i);
                if (rows instanceof PagedChat && ((PagedChat) rows).broken())
                    throw new JSONException("无法确认剧情日期，未推进日记进度");
                if (day!=null && !day.equals(current)) break;
                day=current;
                boolean player = "user".equals(DiarySource.speakerRole(row));
                if (indices.size() == limit) {
                    // Keep the last exchange together unless it alone exceeds the limit.
                    if (!player && turn > 0) indices.subList(turn, indices.size()).clear();
                    break;
                }
                if (player) turn = indices.size();
                indices.add(i);
            }
            if (indices.isEmpty()) break;
            DiaryBatch next = new DiaryBatch(rows, indices, author, uid, day, cursor);
            batches.add(next);
            cursor = next.end;
        }
        return batches;
    }
}
