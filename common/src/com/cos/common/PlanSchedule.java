package com.cos.common;

import java.util.*;
import static com.cos.common.PlotJournal.*;

/** Pure projection of one audience's knowledge. Never read other versions
 * to infer the outcome of a missed appointment or a schedule conflict. */
final class PlanSchedule {
    static int compare(Entry a,Entry b,PlotTime clock) {
        boolean left=a.due.comparable(clock), right=b.due.comparable(clock);
        if (left!=right) return left?-1:1;
        int order=left?a.due.compareTo(b.due):0;
        if (order!=0) return order;
        return Integer.compare(priority(a),priority(b));
    }

    private static int priority(Entry e) {
        return "高".equals(e.priority)?0:"低".equals(e.priority)?2:1;
    }

    static String preview(PlotView future,PlotTime before,PlotTime next) {
        List<Entry> due=future.due();
        Collections.sort(due,(a,b) -> compare(a,b,next));
        Map<String,Set<String>> slots=new HashMap<>();
        Set<String> clashes=new HashSet<>();
        for (Entry e:due) {
            if (!PLAN.equals(e.kind) || e.due.time.isEmpty()) continue;
            Set<String> owners=slots.get(e.due.label());
            if (owners==null) slots.put(e.due.label(),owners=new HashSet<>());
            if (!owners.add(e.actor)) clashes.add(e.actor+"|"+e.due.label());
        }
        StringBuilder result=new StringBuilder();
        for (Entry e:due) {
            String label=e.due.reached(before)?"此前到期":PlotTime.PAST.equals(e.due.status(next))?"已过时间":"到期";
            if (clashes.contains(e.actor+"|"+e.due.label())) label+=" · 时间冲突";
            result.append("\n· ").append(label).append("  ").append(DiaryMemory.excerpt(future.display(e),160));
        }
        return due.isEmpty()?"":"\n待核对 "+due.size()+" 项 · 未确认的结果仍未知"+result+"\n";
    }
}
