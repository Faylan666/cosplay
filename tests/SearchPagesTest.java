package com.cos.common;

import java.util.*;
import org.json.*;

/** Differential tests for the short-chat scanner and the paged, cancellable scanner. */
public final class SearchPagesTest {
    private static final Map<String,String> MEMBERS=Collections.singletonMap("a","阿白");
    private static final String[] QUERIES={"","车","站","飞","蓝","㐀","㐁","车站","车站里","🚗","A.B","a.*b","abc","key","SUS",
            "ß","ſ","Σ","i̇","ä","İ","Ｋ","飞行记录","未选版本","第 17","\n","FoObar","Key","ıİi","\u3400\u3401"};
    private static void equal(Object want,Object got,String where) {
        if (!Objects.equals(want,got)) throw new AssertionError(where+" expected="+want+" actual="+got);
    }
    private static void verify(PagedChat log,List<JSONObject> rows) {
        SearchIndex index=log.search("洛","",MEMBERS);
        List<ChatSearch.Row> all=new ArrayList<>();
        Set<String> people=new LinkedHashSet<>();
        for (JSONObject r:rows) {
            ChatSearch.Row row=new ChatSearch.Row(r,all.size()+1,"洛","",true,MEMBERS);
            all.add(row);
            people.add(row.speaker);
        }
        for (String query:QUERIES) for (boolean favorites:new boolean[]{true,false})
            for (String who:new String[]{null,"旁白","我 · 洛","角色 · 阿白","角色 · 零"}) {
                List<ChatSearch.Hit> baseline=ChatSearch.find(all,query,who,favorites);
                Set<String> names=new LinkedHashSet<>();
                SearchIndex.Matches hits=index.find(log,query,who,favorites,names,index.revision());
                String id=query+"/"+who+"/"+favorites;
                equal(people,names,id+" labels");
                equal(baseline.size(),hits.size,id+" size");
                for (int i=0;i<hits.size;i++) {
                    ChatSearch.Hit hit=baseline.get(i);
                    equal(hit.row.number,hits.index(i)+1,id+" row");
                    equal(hit.offset,hits.offset(i),id+" offset");
                    equal(hit.length,hits.length(i),id+" length");
                }
            }
    }
    public static void main(String[] args) throws Exception {
        // These collide if the two alphabets share a 12-bit hash space.
        SearchIndex.Terms digits=new SearchIndex.Terms();
        for (int i=0;i<10000;i++) digits.add(" " + i);
        equal(false,digits.possible("蓝鲸"),"ASCII should never set CJK bits");
        equal(true,digits.possible("159"),"trigrams remain searchable");
        digits.add("纸上有一只蓝鲸");
        equal(true,digits.possible("蓝鲸"),"CJK remains searchable");
        equal(true,digits.possible("鲸"),"first character");
        equal(false,digits.possible("雪"),"unrelated first character");
        String[] samples={"🚗车站里的阿白\nA.B abc","FoObAr🚗㐀㐁","新 Key Iıİi ſuſ","A.*B","ä Σ ß","飞行记录","KEY ABC"};
        List<JSONObject> rows=new ArrayList<>();
        for (int i=0;i<517;i++) {
            JSONObject row=ReplyChoices.line(i%3==0?"user":i%5==0?"narrator":"char","白",
                    samples[i<120?i%2:i%samples.length]+"第 "+i);
            row.put("otherReplies","未选版本");
            if (i%19==0) row.put("favorite",true);
            if (i%3!=0) row.put("speakerId","a");
            if (i%5==0) row.put("privateTo","a").put("privateName","之前的名字");
            rows.add(row);
        }
        PagedChat log=PageReplayTest.paged(new ArrayList<>(rows));
        verify(log,rows);
        SearchIndex index=log.search("洛","",MEMBERS);
        PagedChat worker=log.snapshot();
        int reads=worker.pagesRead(),version=index.revision();
        index.find(worker,"火车航班",null,false,new HashSet<>(),version);
        if (worker.pagesRead()-reads>1) throw new AssertionError("reread excluded pages");
        log.get(64).put("content","飞行记录").put("favorite",true);
        log.changed(64);
        log.get(73).put("favorite",true);
        log.changed(73,true);
        log.subList(260,log.size()).clear();
        rows.subList(260,rows.size()).clear();
        // A previous worker finishing now must not overwrite the edited page.
        index.find(worker,"abc",null,false,new HashSet<>(),version);
        for (int i=0;i<91;i++) {
            JSONObject row=ReplyChoices.line("user","","重新开始 "+i);
            log.add(row); rows.add(row);
        }
        verify(log,rows);
        if (log.search("洛","",Collections.singletonMap("a","新名"))==index) throw new AssertionError("old names");
        log.clear();
        if (log.search("洛","",MEMBERS)==index) throw new AssertionError("cross archive");
        System.out.println("PASS paged search, Unicode offsets, speakers, edits and rewind");
    }
}
