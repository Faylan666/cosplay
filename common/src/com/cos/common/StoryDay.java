package com.cos.common;

import org.json.*;
import java.util.*;
import java.util.regex.*;

/** Story dates are derived only from player scene headings and explicitly saved world dates. */
public final class StoryDay {
    private StoryDay() {}
    private static final String NUM = "[0-9]{1,5}|[一二两三四五六七八九十]{1,3}";
    private static final Pattern DATE = Pattern.compile("(?:(\\d{4})[-年/])?(\\d{1,2})[月/-](\\d{1,2})[日号]?");
    private static final Pattern DAY = Pattern.compile("第("+NUM+")天");
    private static final Pattern MOVE = Pattern.compile("次日|翌日|隔天|第二天|第2天|("+NUM+")(?:天|日)后");
    private static final Pattern HEAD = Pattern.compile(
            "^[【（(\\[＊*#\\s]*(?:(剧情日期|剧情时间|日期|时间来到|时间跳到|时间推进到|时间推进至|时间跳转到|转眼间到了|转眼到了|今天是|现在是|更正日期)[：: ]*)?"
            +"("+DATE+"|第(?:"+NUM+")天|次日|翌日|隔天|(?:"+NUM+")(?:天|日)后)"
            +"(?:(?:凌晨|清晨|早晨|早上|上午|中午|下午|傍晚|晚上|深夜|一早|夜里|夜晚|清早)"
            +"|(?=$|[\\s】）)\\]，,。！：:·、*]))");
    private static int number(String s) {
        if (Character.isDigit(s.charAt(0))) return Integer.parseInt(s);
        s = s.replace('两','二');
        String digits = "零一二三四五六七八九";
        if (s.length()==1 && !s.equals("十")) return digits.indexOf(s);
        if (!s.matches("[一二三四五六七八九]?十[一二三四五六七八九]?")) return 0;
        return (s.startsWith("十") ? 1 : digits.indexOf(s.charAt(0))) * 10
                + (s.endsWith("十") ? 0 : digits.indexOf(s.charAt(s.length()-1)));
    }

    private static String date(Matcher m, int delta) {
        boolean year = m.group(1)!=null;
        Calendar cal = new GregorianCalendar(TimeZone.getTimeZone("UTC"),Locale.US);
        cal.clear();
        cal.setLenient(false);
        cal.set(year ? Integer.parseInt(m.group(1)) : 2000,Integer.parseInt(m.group(2))-1,Integer.parseInt(m.group(3)));
        try {
            cal.getTimeInMillis();
            if (!year && delta>0 && cal.get(Calendar.MONTH)<=1 && cal.get(Calendar.DAY_OF_YEAR)+delta>=60)
                return m.group()+"后"+delta+"天";
            cal.add(Calendar.DATE,delta);
        } catch (IllegalArgumentException bad) { return ""; }
        return (year ? String.format(Locale.US,"%04d-",cal.get(Calendar.YEAR)) : "")
                + String.format(Locale.US,year ? "%02d-%02d" : "%d月%d日",cal.get(Calendar.MONTH)+1,cal.get(Calendar.DATE));
    }

    public static String normalize(String text) {
        String value = text.trim().replaceAll("[\\r\\n]+"," ");
        Matcher date = DATE.matcher(value), day = DAY.matcher(value);
        if (date.matches()) return date(date,0);
        if (day.matches()) return number(day.group(1))>0 ? "第"+number(day.group(1))+"天" : "";
        return DiaryMemory.excerpt(value,60);
    }

    private static Matcher heading(String content) {
        String text = content.substring(0,Math.min(120,content.length())).trim();
        Matcher head = HEAD.matcher(text);
        if (!head.find()) return null;
        String token = head.group(2);
        boolean explicit = head.group(1)!=null || text.matches("(?s)^[【（(\\[].*");
        if (!explicit && (MOVE.matcher(token).matches() || DATE.matcher(token).matches()) && head.end()==token.length()) {
            String tail = text.substring(head.end()).replaceFirst("^[\\s，,：:]+","");
            if (MOVE.matcher(token).matches() && tail.startsWith("我们约好")) return null;
            if (tail.matches("(?s)^(如果|要是|假如|可能|也许|再说|见面|见吧|见[。！!]|咱们|到时候|怎么样|好吗|是否|会不会|我们再|我们去|我们要|我想起|我记得).*")
                    || tail.matches("(?s).*[?？]$")) return null;
        }
        if (!explicit && DATE.matcher(token).matches() && (text.endsWith("?") || text.endsWith("？")
                || token.matches("\\d{1,2}[-/]\\d{1,2}"))) return null;
        return head;
    }

    // Relative headers have already advanced the clock. Only rewrite a copy of the prompt.
    static String forDiary(String content) {
        Matcher head = heading(content);
        if (head==null || !MOVE.matcher(head.group(2)).matches()) return content;
        String text=content.trim();
        return text.substring(0,head.start(2))+"当日"+text.substring(head.end(2));
    }

    static String advance(String previous, String content) {
        Matcher head=heading(content);
        if (head==null) return previous;
        String token = head.group(2);
        Matcher move = MOVE.matcher(token);
        boolean ordinal = token.startsWith("第") && (head.group(1)!=null || content.trim().startsWith("【"));
        if (move.matches() && !ordinal) {
            int delta = move.group(1)==null ? 1 : number(move.group(1));
            if (delta<=0) return previous;
            Matcher day = DAY.matcher(previous), date = DATE.matcher(previous);
            if (date.matches()) return date(date,delta);
            if (previous.isEmpty() || day.matches())
                return "第"+((previous.isEmpty()?1:number(day.group(1)))+delta)+"天";
            return normalize(previous+"后"+delta+"天");
        }
        String next = normalize(token);
        return next.isEmpty() ? previous : next;
    }

    static final class Cursor {
        int end;
        TreeMap<Integer,String> changes = new TreeMap<>();

        // Seed a worker with just the latest change, never a mutable UI-owned map.
        Cursor checkpoint() {
            Cursor seed = new Cursor();
            seed.end = end;
            if (!changes.isEmpty()) seed.changes.put(changes.lastKey(), changes.lastEntry().getValue());
            return seed;
        }

        void publish(Cursor delta) {
            if (delta.end <= end) return;
            if (end == 0) changes = delta.changes;
            else changes.putAll(delta.changes.tailMap(end));
            end = delta.end;
        }
    }

    /** Replay only visible events. Cache prefixes per audience, never across a rewind or archive switch. */
    public static final class Clock {
        private final List<JSONObject> rows;
        private final Collection<String> viewers;
        private final String direct;
        private final Map<Integer,String> manual = new HashMap<>();
        private Cursor cursor = new Cursor();

        public Clock(List<JSONObject> rows, Collection<String> viewers, String direct, JSONArray timeline) {
            this.rows = rows;
            this.viewers = viewers;
            this.direct = direct;
            if (timeline!=null) for (int i=0;i<timeline.length();i++) {
                JSONObject state=timeline.optJSONObject(i);
                if (state!=null && state.optInt("dateFrom",-1)>=0)
                    manual.put(state.optInt("dateFrom"),normalize(ChatApi.string(state,"剧情日期")));
            }
            if (rows instanceof PagedChat) {
                JSONArray key = new JSONArray().put(viewers==null ? null : new JSONArray(viewers)).put(direct);
                for (Map.Entry<Integer,String> e:manual.entrySet()) key.put(e.getKey()).put(e.getValue());
                String scope=key.toString();
                Map<String,Cursor> cache = ((PagedChat)rows).dayCursors;
                Cursor old = cache.get(scope);
                if (old!=null) cursor=old;
                else cache.put(scope,cursor);
            }
        }

        Cursor cursor() { return cursor; }
        void resume(Cursor checkpoint) { cursor = checkpoint; }

        public String at(int end) {
            if (manual.containsKey(end)) return manual.get(end);
            return end==0 ? "" : row(end-1);
        }

        public String row(int index) {
            Map.Entry<Integer,String> change=cursor.changes.floorEntry(index);
            String day=change==null ? "" : change.getValue();
            while (cursor.end<=index) {
                int i=cursor.end;
                JSONObject row=rows.get(i);
                if (rows instanceof PagedChat && ((PagedChat)rows).broken())
                    return "";
                String next=manual.containsKey(i) ? manual.get(i) : day;
                if ("user".equals(DiarySource.speakerRole(row))
                        && (viewers==null || SceneAccess.visible(row,viewers,direct)))
                    next=advance(next,ChatApi.string(row,"content"));
                if (!next.equals(day)) cursor.changes.put(i,next);
                cursor.end++;
                day=next;
            }
            return day;
        }
    }

    /** Only a narrow request for the current date can omit distracting historical dates. */
    public static boolean dateOnly(String text) {
        return text.length()<=80 && text.trim().matches(
                "(?:请问|告诉我)?(?:现在|今天|当前|此刻)(?:的|剧情里|剧情|故事里|故事中|剧情中|的剧情)?(?:是|到了)?"
                +"(?:哪一天|哪天|几月几号|几月几日|几号|第几天|日期|什么日期|什么日子)[呢吗？?，,。 ]*"
                +"只(?:要|说|回答|回复|告诉我|给出)(?:当前|今天的?|剧情)?(?:日期|第几天)[。！.! ]*");
    }

    public static JSONArray focus(JSONArray messages, String day, String question) throws JSONException {
        if (day.isEmpty() || !dateOnly(question) || messages.length()<2) return messages;
        JSONObject last = messages.getJSONObject(messages.length()-1);
        if (!"user".equals(last.optString("role"))) return messages;
        JSONObject copy = new JSONObject(last.toString());
        copy.put("content",last.getString("content")+"\n【本轮日期核对】当前剧情日期已经确定为「"+day+"」。保留角色标签，正文只写引号内的日期原文，不加称呼、语气词或标点。");
        return new JSONArray().put(messages.getJSONObject(0)).put(copy);
    }

    public static String memory(String story, String date) {
        return story.isEmpty() ? "记录日期 "+date+"（剧情日期未知）" : "剧情日期 "+story;
    }
}
