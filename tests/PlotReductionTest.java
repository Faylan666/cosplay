package com.cos.common;

import java.util.*;
import org.json.*;
import static com.cos.common.PlotJournal.*;

public final class PlotReductionTest {
    private static String content(PlotView view) {
        return view.prompt("你还记得上次的面试和约定吗？",1500)+" / "+view.dueCount();
    }
    private static void includes(String result,String word,boolean expected) {
        if (result.contains(word)!=expected) throw new AssertionError(word+" / "+result);
    }
    public static void main(String[] args) throws Exception {
        List<String> cast=new ArrayList<>(Arrays.asList("a","b"));
        Map<String,String> names=new HashMap<>();
        names.put("a","小林"); names.put("b","阿白");
        List<JSONObject> rows=Arrays.asList(ReplyChoices.line("user","","今天见。"),
                ReplyChoices.line("user","","我会带上笔记。"));
        Draft plan=new Draft().addressed(ROOM,cast);
        plan.kind=PLAN; plan.actor="a"; plan.text="一起去面试"; plan.subject="下次约定";
        plan.due=PlotTime.parse("第3天","11:00");
        Draft secret=new Draft().addressed(PERSON,Collections.singleton("a"));
        secret.kind=CLUE; secret.text="私聊才知道的桥边记号";
        JSONArray entries=new JSONArray().put(plan.freeze("",1)).put(secret.freeze("",2));
        String raw=new JSONObject().put("version",1).put("entries",entries).put("paused",new JSONArray()).toString();
        PlotSnapshot snapshot=new PlotSnapshot(raw,true,rows);
        StoryDay.Moment early=new StoryDay.Moment("第3天","09:00","",false);
        StoryDay.Moment late=new StoryDay.Moment("第3天","13:00","",false);
        PlotView group=new PlotView(snapshot,names,cast,"",2,early);
        String start=content(group);
        includes(start,"小林",true); includes(start,"桥边记号",false);
        if (group.dueCount()!=0) throw new AssertionError("premature reminder");
        PlotView.Reduction before=snapshot.reduction;
        new PlotView(snapshot,new HashMap<>(names),new LinkedHashSet<>(cast),"",50,early);
        if (snapshot.reduction!=before) throw new AssertionError("unchanged scope");
        cast.remove("b");
        String self=content(new PlotView(snapshot,names,cast,"a",2,late));
        includes(self,"桥边记号",true); includes(self,"结果未知",true);
        includes(content(new PlotView(snapshot,names,cast,"a",1,late)),"桥边记号",false);
        includes(content(new PlotView(snapshot,names,cast,"",2,late)),"桥边记号",false);
        cast.add("b"); names.put("a","小雨");
        PlotView renamed=new PlotView(snapshot,names,cast,"",2,late);
        includes(content(renamed),"小雨",true);
        includes(content(renamed),"小林",false);
        if (renamed.dueCount()!=1) throw new AssertionError("missed reminder");
        renamed.due().clear();
        if (renamed.dueCount()!=1 || !start.equals(content(group))) throw new AssertionError("mutable reduction");
        cast.add("outsider");
        if (!new PlotView(snapshot,names,cast,"",2,late).knownChanges().isEmpty())
            throw new AssertionError("uninvited viewer");
        System.out.println("PASS immutable plot view, clocks, renamed participants, DM and rewind");
    }
}
