package com.cos.common;

import org.json.*;
import java.util.*;
import java.util.regex.*;
import static com.cos.common.PlotJournal.*;

/** Local review queue. Finding a sentence never changes anybody's knowledge. */
final class PlotHints {
    private static final Pattern MAYBE=Pattern.compile("[?？]|(?:如果|假如|还没|没能|没有|并未|没把|未曾|不曾|不会|不打算|不要|别把|当年|曾经|记得那次|梦见|假设|要不|要是|也许|可能|设想|梦里|回忆|倒叙|打算|据说|听说|开玩笑|是否|能不能|好不好|吗[。！! ]*$)");
    private static final Pattern PLEDGE=Pattern.compile("改约|改到|改期|约定|约好|说好|说定|答应|承诺|拉钩|不见不散|失约|如约");
    private static final Pattern OBJECT=Pattern.compile("递给|交给|还给|送给|转交|接过|归还|收下|保管|放回|放在|放到|放进|装进|取出|捡起|丢失|弄丢|给了");
    private static final Pattern CLUES=Pattern.compile("线索|秘密|暗号|谜底|真相|原来是|证据|发现了|线人|实情|真凶|澄清|误会|初遇|第一次见面");
    private static final Pattern THREAD=Pattern.compile("目标|任务|出发|抵达|动身|启程|抵达了|终于|决定|调查|完成了|解决了|失败了|放弃了|计划是");
    private static final Pattern DATE=Pattern.compile("(?<![0-9])([0-9]{4}[-/年][0-9]{1,2}[-/月][0-9]{1,2}[日号]?|第[一二三四五六七八九十0-9]{1,5}天|今天|今晚|明天|明晚|后天|一周后|下周同一时间)(?![0-9])");
    private static final Pattern HOUR=Pattern.compile("^[的，, ]*((?:早晨|早上|上午|中午|下午|傍晚|晚上|凌晨)?(?:[零一二三四五六七八九十两]{1,3}|[0-2]?[0-9])(?:[:：][0-5][0-9]|点(?:半|[0-5]?[0-9]分)?))(?![0-9])");

    private static final Pattern STORAGE=Pattern.compile("放(?:回|进|在|到)(?:了)?([^，。？！、；,;!?\\n]{1,45}?(?:抽屉|柜子|箱子|保险柜|书柜|背包|柜|箱|袋)(?:里|内|中|上)?)了?[。！! ]*$");
    private static final Pattern PLANNED=Pattern.compile("(?:明天|明晚|下周|后天|等会|稍后|回头|我会|准备|将要|一周后).*?(?:递给|交给|还给|送给|转交|归还|放回|放进|放到|放在)",Pattern.DOTALL);
    private static final Pattern NEGATED=Pattern.compile("(?:没|未|不|别)(?:有|曾|再|能|愿|要|会)?(?:递给|交给|还给|送给|转交|归还|放回|放进|放到|放在)");

    static String storage(String text) {
        if (!ITEM.equals(kind(text))) return "";
        Matcher m=STORAGE.matcher(text);
        return m.find()?m.group(1).trim():"";
    }

    static String kind(String text) {
        if (text.isEmpty() || text.length()>1000 || MemoryRules.sensitive(text) || MAYBE.matcher(text).find()) return "";
        if (PLEDGE.matcher(text).find()) return PROMISE;
        if (OBJECT.matcher(text).find()) {
            if (NEGATED.matcher(text).find()) return "";
            if (PLANNED.matcher(text).find()) return PROMISE;
            return ITEM;
        }
        if (CLUES.matcher(text).find()) return CLUE;
        if (THREAD.matcher(text).find()) return ARC;
        return "";
    }

    static PlotTime due(String text,PlotTime when) {
        Matcher date=DATE.matcher(text);
        if (MAYBE.matcher(text).find() || !date.find()) return PlotTime.NONE;
        String part=date.group(), tail=text.substring(date.end());
        if (date.find()) return PlotTime.NONE;
        Matcher hour=HOUR.matcher(tail);
        String time=hour.find()?hour.group(1):"";
        if (!time.isEmpty() && (part.equals("明晚") || part.equals("今晚"))
                && !time.matches("^[上下早午晚凌傍].*")) time="晚上"+time;
        try {
            switch (part) {
                case "今天": case "今晚": return PlotTime.parse(when.day,time);
                case "明天": case "明晚": return PlotTime.parse(when.plus(1).day,time);
                case "后天": return PlotTime.parse(when.plus(2).day,time);
                case "一周后": return PlotTime.parse(when.plus(7).day,time);
                case "下周同一时间": return when.plus(7);
                default: return PlotTime.parse(part,time);
            }
        } catch (IllegalArgumentException ambiguous) { return PlotTime.NONE; }
    }

    static String quote(JSONObject row) {
        String text=ChatApi.string(row,"content").trim();
        String name="user".equals(DiarySource.speakerRole(row))?"玩家":ChatApi.string(row,"name");
        return (name.isEmpty()?"":DiaryMemory.excerpt(name,22)+"说")+ "「"+DiaryMemory.excerpt(text,250)+"」";
    }

    static List<Integer> candidates(List<JSONObject> rows,PlotJournal book) {
        return candidates(rows,book,Collections.emptySet());
    }

    static String token(int line,JSONObject row) {
        return line+"-"+fingerprint(row);
    }

    static List<Integer> candidates(List<JSONObject> rows,PlotJournal book,Set<String> ignored) {
        Set<Integer> used=new HashSet<>();
        for (Entry e:book.all()) if (e.line>=0) used.add(e.line);
        List<Integer> hits=new ArrayList<>();
        for (int i=rows.size()-1;i>=Math.max(0,rows.size()-120) && hits.size()<24;i--) {
            JSONObject row=rows.get(i);
            if (used.contains(i) || row.optBoolean(EventMemory.OMIT) || row.has(EventMemory.NOTE)
                    || "narrator".equals(DiarySource.speakerRole(row))) continue;
            if (!kind(ChatApi.string(row,"content")).isEmpty()
                    && (ignored.isEmpty() || !ignored.contains(token(i,row)))) hits.add(i);
        }
        return hits;
    }
}
