package com.cos.common;

import java.util.*;
import org.json.*;

/** Owner only. A reversible exclusion operates on a single source, never on its audience. */
final class PlotSources {
    private static final String MARK="plotExcluded", PRIOR="plotPrior";
    final String key, raw, label;
    final int index;
    final boolean diary, restore;

    PlotSources(String key,String raw,int index,JSONObject row,boolean diary) {
        this.key=key;
        this.raw=raw;
        this.index=index;
        this.diary=diary;
        restore=row.has(MARK) && row.optLong(MARK,-1)==row.optLong(field(),0);
        label=(diary?"日记":"长期记忆")+" · 第 "+(index+1)+" 条";
    }

    private String field() { return diary?"memoryMode":"expiresAt"; }

    static List<PlotSources> find(String key,String raw,boolean diary,String subject) throws JSONException {
        List<PlotSources> found=new ArrayList<>();
        JSONArray entries=new JSONArray(raw);
        for (int i=entries.length()-1;i>=0 && found.size()<30;i--) {
            JSONObject row=entries.optJSONObject(i);
            if (row==null || !ChatApi.string(row,diary?"content":"text").contains(subject)) continue;
            PlotSources item=new PlotSources(key,raw,i,row,diary);
            if (!item.restore && (diary ? row.optInt("memoryMode")==DiaryMemory.EXCLUDED
                    : StoryBook.expired(row,System.currentTimeMillis()))) continue;
            found.add(item);
        }
        return found;
    }

    boolean apply(android.content.SharedPreferences prefs) throws JSONException {
        if (!raw.equals(prefs.getString(key,"[]"))) return false;
        JSONArray entries=new JSONArray(raw);
        JSONObject row=entries.getJSONObject(index);
        if (restore) {
            if (row.has(PRIOR)) row.put(field(),row.getLong(PRIOR));
            else row.remove(field());
            row.remove(MARK);
            row.remove(PRIOR);
        } else {
            if (row.has(field())) row.put(PRIOR,row.getLong(field()));
            else row.remove(PRIOR);
            long value=diary?DiaryMemory.EXCLUDED:System.currentTimeMillis();
            row.put(MARK,value).put(field(),value);
        }
        prefs.edit().putString(key,entries.toString()).apply();
        return true;
    }

    static void open(PlotDialogs host,String subject) {
        if (!host.current()) return;
        List<PlotSources> found=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        try {
            for (boolean diary:new boolean[]{false,true}) {
                String key=(diary?"diary_":"memories_")+host.id;
                String raw=host.prefs.getString(key,"[]");
                JSONArray rows=new JSONArray(raw);
                for (PlotSources item:find(key,raw,diary,subject)) {
                    JSONObject row=rows.getJSONObject(item.index);
                    String content=ChatApi.string(row,diary?"content":"text");
                    int start=Math.max(0,content.indexOf(subject)-24);
                    labels.add((item.restore?"恢复 · ":"排除 · ")+item.label+"\n"
                            +DiaryMemory.excerpt(content.substring(start),90));
                    found.add(item);
                }
            }
        } catch (JSONException bad) { host.ui.toast("原始资料无法读取，请核对备份"); return; }
        if (found.isEmpty()) { host.ui.toast("没有可调整的同名记忆或日记"); return; }
        host.ui.pick("玩家核对 · 每类最近 30 条匹配",labels.toArray(new String[0]),i -> {
            PlotSources item=found.get(i);
            String why=item.restore?"恢复之前的召回设置，仍受原有知情范围和有效期限制。":
                    "只将这一条"+(item.diary?"日记排除出记忆":"长期记忆标为过期")+"。保留原文、知情范围和其他来源。可从此处恢复。";
            host.ui.confirm(item.label,labels.get(i)+"\n\n"+why,item.restore?"恢复":"确认排除",() -> {
                if (!host.current()) return;
                try {
                    if (!item.apply(host.prefs)) { host.ui.toast("资料已变化，请重新核对"); return; }
                    host.ui.toast(item.restore?"已恢复之前的设置":"已排除这条资料");
                } catch (JSONException bad) { host.ui.toast("资料格式异常，未修改"); }
            });
        });
    }
}
