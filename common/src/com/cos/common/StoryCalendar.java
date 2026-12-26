package com.cos.common;

import java.util.*;
import org.json.*;

/** Local index of dated entries. Real recording dates never substitute for story dates. */
final class StoryCalendar {
    static final class Item {
        final String label;
        final int diary;
        final EventMemory.Event event;
        Item(String label,int diary,EventMemory.Event event) {
            this.label=label;
            this.diary=diary;
            this.event=event;
        }
    }

    final Map<String,List<Item>> days=new TreeMap<>((a,b) -> {
        boolean x=a.matches("第[0-9]{1,5}天"), y=b.matches("第[0-9]{1,5}天");
        if (x!=y) return x?1:-1;
        if (x && a.length()!=b.length()) return b.length()-a.length();
        return b.compareTo(a);
    });

    private void add(String day, Item item) {
        if (day.isEmpty()) return;
        if (!days.containsKey(day)) days.put(day,new ArrayList<>());
        days.get(day).add(item);
    }

    StoryCalendar(EventMemory index,String diaries,List<JSONObject> rows,List<String> viewers,
                  String direct,JSONArray timeline) {
        for (EventMemory.Event e:index.entries) if (e.important() && index.active(e))
            add(e.day,new Item(e.type+" · "+DiaryMemory.excerpt(e.text,52),-1,e));
        JSONArray entries;
        try { entries=new JSONArray(diaries); } catch (JSONException bad) { return; }
        boolean shared=viewers!=null && direct.isEmpty();
        List<JSONObject> visible=shared?SceneAccess.view(rows,viewers,"",true):null;
        StoryDay.Clock clock=shared?new StoryDay.Clock(rows,viewers,"",timeline):null;
        for (int i=0;i<entries.length();i++) {
            JSONObject d=entries.optJSONObject(i);
            if (d==null) continue;
            String day=StoryDay.normalize(ChatApi.string(d,"storyDay"));
            if (day.isEmpty()) continue;
            if (shared && !verified(d,visible,clock,day)) continue;
            if (!direct.isEmpty() && !direct.equals(ChatApi.string(d,"ownerId"))) continue;
            String author=ChatApi.string(d,"role");
            add(day,new Item(author+"日记 · "+DiaryMemory.excerpt(ChatApi.string(d,"content"),52),i,null));
        }
    }

    private boolean verified(JSONObject d,List<JSONObject> visible,StoryDay.Clock clock,String day) {
        JSONArray refs=d.optJSONArray("sources");
        if (refs==null || refs.length()==0 || PlotDiary.linked(refs)) return false;
        try {
            if (DiarySource.resolve(visible,refs,d.optString("role"),true,d.optString("ownerId")).length()==0)
                return false;
            for (int i=0;i<refs.length();i++)
                if (!day.equals(clock.row(refs.getJSONObject(i).getInt("from")))) return false;
            return true;
        } catch (JSONException invalid) { return false; }
    }
}
