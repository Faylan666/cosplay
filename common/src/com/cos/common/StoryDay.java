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
    private static final String PART="凌晨|清晨|早晨|早上|上午|中午|下午|傍晚|晚上|深夜|一早|夜里|夜晚|清早|午夜|黄昏";
    private static final String HOUR="(?:[01]?\\d|2[0-3]|[一二两三四五六七八九十零]{1,3})";
    private static final String EXACT=HOUR+"(?:[:：][0-5]\\d|点(?:半|[0-5]?\\d分)?)";
    private static final Pattern TIME = Pattern.compile("("+PART+")?("+HOUR+")(?:[:：]([0-5]\\d)|点(半|[0-5]?\\d分)?)");
    private static final Pattern HOURS = Pattern.compile("("+NUM+"|几)(?:个)?小时后|半小时后");
    private static final Pattern WEEK = Pattern.compile("("+NUM+")(?:个)?(?:星期|周)(?:过去了|后)");
    private static final Pattern MOVE = Pattern.compile("次日|翌日|隔天|第二天|第2天|("+NUM+")(?:天|日)后");
    private static final String SEP = "[\\s】）)\\]，,。！!：:·、*]";
    private static final Pattern HEAD = Pattern.compile(
            "^[【（(\\[＊*#\\s]*(?:(剧情日期|剧情时间|日期|时间来到|时间跳到|时间推进到|时间推进至|时间跳转到|转眼间到了|转眼到了|今天是|现在是|更正日期)[：: ]*)?"
            +"("+DATE+"|第(?:"+NUM+")天|"+MOVE+"|"+WEEK+"|"+HOURS+"|睡了一觉|(?:"+PART+")?(?:"+EXACT+")|"+PART+")"
            +"(?=$|"+SEP+"|"+PART+"|"+EXACT+")");
    private static final Pattern FOLLOW = Pattern.compile("^[ ·，,]*((?:"+PART+")?(?:"+EXACT+")|"+PART+")(?![0-9])");
    private static final Pattern PLAN = Pattern.compile("^(如果|要是|假如|假设|可能|也许|再说|见面|见吧|见[。！!]|咱们|到时候|怎么样|好吗|是否|会不会|我们再|我们去|我们要|我们约好|我想起|我记得|我要|我想去|我打算|打算|计划|约定|记得|再去|再来|去|见$|再见|要去|回忆|倒叙|闪回|梦里)");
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

    // The exact grammar is the final check. The fast path only rejects
    // characters that cannot begin a heading, including its optional prefix.
    private static boolean couldStart(String text) {
        if (text.isEmpty()) return false;
        char c=text.charAt(0);
        return "【（([＊*#剧日时转今现更第次翌隔半几睡凌清早上中下傍晚深一夜午黄零二两三四五六七八九十".indexOf(c)>=0
                || Character.isHighSurrogate(c) || Character.isDigit(c) || Character.isWhitespace(c) || Character.isSpaceChar(c) || c=='\u0085';
    }

    static boolean candidate(String content) {
        String text=content.substring(0,Math.min(120,content.length())).trim();
        return couldStart(text) && HEAD.matcher(text).find();
    }

    private static Matcher heading(String content) {
        String text = content.substring(0,Math.min(120,content.length())).trim();
        if (!couldStart(text)) return null;
        Matcher head = HEAD.matcher(text);
        if (!head.find()) return null;
        String token = head.group(2);
        String tail = text.substring(head.end());
        boolean explicit = head.group(1)!=null || "【（([".indexOf(text.charAt(0))>=0;
        String scene=FOLLOW.matcher(tail).replaceFirst("").replaceFirst("^[\\s，,：:】）)\\]]+","");
        if (scene.matches("(?s)^[（(【]?(?:回忆|倒叙|闪回|梦境|假设).*")) return null;
        if (!explicit) {
            if (token.matches("\\d{1,2}[-/]\\d{1,2}")) return null;
            // A settled scene followed by a question differs from a proposed meeting.
            if (text.endsWith("?") || text.endsWith("？")) {
                boolean elapsed=token.endsWith("过去了") || token.equals("睡了一觉");
                boolean separate=scene.matches("(?s)^.*[。！!\\n].+");
                boolean current=scene.matches("(?s)^(?:大家[，, ]*)?(?:现在|今天|此刻|当前|我们现在).*");
                if (!elapsed && !separate && !current) return null;
            }
            if (token.equals("一点")) return null;
            // A numbered chapter such as 第一天，见面 is an anchor, not an invitation.
            boolean anchor=DAY.matcher(token).matches() && !MOVE.matcher(token).matches();
            if (!anchor && PLAN.matcher(scene).find() && !(DATE.matcher(token).matches() && scene.startsWith("我们约好")))
                return null;
        }
        return head;
    }

    // Extra cooling units for a completed scene transition. Never infer elapsed time
    // from the phone clock, a flashback, or a calendar heading without a prior date.
    static int coolingSteps(String content) {
        Matcher head=heading(content);
        if (head==null || ordinal(head)) return 0;
        String token=head.group(2);
        if (WEEK.matcher(token).matches()) return 5;
        Matcher move=MOVE.matcher(token);
        if (move.matches()) return move.group(1)==null ? 2 : Math.min(5,number(move.group(1))*2);
        if (token.equals("睡了一觉")) return 1;
        Matcher hours=HOURS.matcher(token);
        if (!hours.matches() || hours.group(1)==null) return 0;
        if (hours.group(1).equals("几")) return 1;
        return Math.min(5,number(hours.group(1))/2);
    }

    // A relative hour heading describes elapsed time, not a future appointment.
    // Rephrase only the outgoing player message. Keep the source intact for replay.
    public static String forChat(String content) {
        Matcher head=heading(content);
        if (head!=null && !ordinal(head) && (WEEK.matcher(head.group(2)).matches() || MOVE.matcher(head.group(2)).matches())) {
            String scene=content.trim();
            if (head.group(2).endsWith("后"))
                scene=scene.substring(0,head.end(2)-1)+"已经过去"+scene.substring(head.end(2));
            return scene+"\n【时间核对】本次转场已计入当前日期，勿再次累加。空白期间的互动未知，不能据此认定守约或失约。";
        }
        if (head==null || !HOURS.matcher(head.group(2)).matches()) return content;
        String text=content.trim();
        return text.substring(0,head.end(2)-1)+"已经过去"+text.substring(head.end(2));
    }

    // Resolve relative days only. Keep sleep and elapsed hours as evidence in the diary.
    static String forDiary(String content) {
        Matcher head = heading(content);
        if (head==null || ordinal(head)) return content;
        String token=head.group(2);
        if (!MOVE.matcher(token).matches() && !WEEK.matcher(token).matches()) return content;
        String text=content.trim();
        return text.substring(0,head.start(2))+"当日"+text.substring(head.end(2));
    }

    private static boolean ordinal(Matcher head) {
        return head.group(2).startsWith("第") && (head.group(1)!=null || head.group().startsWith("【"));
    }

    static String plus(String previous, int delta) {
        if (delta<=0) return previous;
        Matcher day = DAY.matcher(previous), date = DATE.matcher(previous);
        if (date.matches()) return date(date,delta);
        if (previous.isEmpty() || day.matches())
            return "第"+((previous.isEmpty()?1:number(day.group(1)))+delta)+"天";
        return normalize(previous+"后"+delta+"天");
    }

    static int minutes(String text) {
        Matcher m = TIME.matcher(text);
        if (!m.matches()) return -1;
        int h = m.group(2).equals("零") ? 0 : number(m.group(2));
        if (h>23 || h==0 && !m.group(2).matches("0|00|零")) return -1;
        String part = m.group(1);
        if (part!=null) {
            if (h<12 && (part.matches("下午|傍晚|晚上|夜里|夜晚|深夜|黄昏") || part.equals("中午") && h<=5)) h+=12;
            else if (h==12 && part.matches("凌晨|午夜|晚上|深夜|夜里")) h=0;
        }
        int min=m.group(3)!=null ? Integer.parseInt(m.group(3)) : m.group(4)==null ? 0 :
                "半".equals(m.group(4)) ? 30 : Integer.parseInt(m.group(4).replace("分",""));
        return h*60+min;
    }

    static String format(int min) {
        return String.format(Locale.US,"%02d:%02d",min/60%24,min%60);
    }

    public static final class Moment {
        public final String day, time, warning;
        private final boolean moved;
        Moment(String day, String time, String warning, boolean moved) {
            this.day=day;
            this.time=time;
            this.warning=warning;
            this.moved=moved;
        }
        public String displayTime() {
            int min=minutes(time);
            if (min<0) return time;
            int h=min/60;
            return (h<5?"凌晨":h<9?"早晨":h<12?"上午":h<14?"中午":h<18?"下午":h<19?"傍晚":h<22?"晚上":"深夜")
                    +" "+format(min);
        }
        boolean same(Moment other) {
            return day.equals(other.day) && time.equals(other.time) && moved==other.moved && warning.equals(other.warning);
        }
    }
    private static final Moment EMPTY = new Moment("","","",false);

    static String advance(String previous, String content) {
        return tick(new Moment(previous,"","",false),content).day;
    }

    static Moment tick(Moment before, String content) {
        Matcher head=heading(content);
        if (head==null) return before.moved || !before.warning.isEmpty()
                ? new Moment(before.day,before.time,"",false) : before;
        String token=head.group(2), day=before.day, time=before.time, warning="";
        Matcher move=MOVE.matcher(token), week=WEEK.matcher(token), hours=HOURS.matcher(token);
        String tail=content.substring(0,Math.min(content.length(),120)).trim().substring(head.end());
        Matcher next=FOLLOW.matcher(tail);
        String specified=next.find()?next.group(1):"";
        boolean moved=false;
        if ((move.matches() && !ordinal(head)) || week.matches()) {
            int delta=week.matches()?7*number(week.group(1)):move.group(1)==null?1:number(move.group(1));
            if (delta<=0) return before;
            day=plus(day,delta);
            moved=delta==1;
            time="";
        } else if (token.equals("睡了一觉")) {
            if (minutes(time)>=18*60 || time.matches("傍晚|晚上|夜里|夜晚|深夜|黄昏")) {
                day=plus(day,1);
                time="早晨";
                moved=true;
            } else time="睡醒后（时刻未定）";
        } else if (hours.matches()) {
            int min=minutes(time);
            int delta=hours.group(1)==null ? 30 : number(hours.group(1))*60;
            if (min<0 || delta<=0) {
                day=plus(day,delta/1440);
                time=token+"（时刻未定）";
            } else {
                int total=min+delta;
                day=plus(day,total/1440);
                time=format(total);
            }
        } else if (DATE.matcher(token).matches() || DAY.matcher(token).matches()) {
            String value=normalize(token);
            if (value.isEmpty()) return before;
            Matcher oldDay=DAY.matcher(day), newDay=DAY.matcher(value);
            if (oldDay.matches() && newDay.matches() && number(oldDay.group(1))>number(newDay.group(1))
                    || day.matches("\\d{4}-\\d\\d-\\d\\d") && value.matches("\\d{4}-\\d\\d-\\d\\d") && day.compareTo(value)>0)
                warning="日期倒退 · 原为 "+day;
            if (!value.equals(day)) time="";
            day=value;
        } else specified=token;
        // Two narrated days can be intentional. Suppress only consecutive bare day headings.
        moved = moved && content.length()<=120 && tail.substring(specified.isEmpty()?0:next.end()).matches(SEP+"*");
        if (moved && before.moved)
            return new Moment(before.day,before.time,"疑似重复换日，已保留前一次日期",true);
        if (!specified.isEmpty()) {
            int min=minutes(specified);
            if (min<0 && !specified.matches(PART)) return before;
            if (day.equals(before.day) && min>=0 && minutes(before.time)>min) warning="时刻倒退 · 原为 "+before.time;
            time=min>=0?format(min):specified;
        }
        return new Moment(day,time,warning,moved);
    }

    static final class Cursor {
        int end;
        TreeMap<Integer,Moment> changes = new TreeMap<>();

        // Seed a worker with just the latest change, never a mutable UI-owned map.
        Cursor checkpoint() {
            Cursor seed = new Cursor();
            seed.end = end;
            if (!changes.isEmpty()) seed.changes.put(changes.lastKey(), changes.lastEntry().getValue());
            return seed;
        }

        void truncate(int from) {
            if (end<=from) return;
            changes.tailMap(from).clear();
            end=from;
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
        private final NavigableMap<Integer,Moment> manual = new TreeMap<>();
        private Cursor cursor = new Cursor();

        public Clock(List<JSONObject> rows, Collection<String> viewers, String direct, JSONArray timeline) {
            this.rows = rows;
            this.viewers = viewers;
            this.direct = direct;
            if (timeline!=null) for (int i=0;i<timeline.length();i++) {
                JSONObject state=timeline.optJSONObject(i);
                if (state!=null && state.optInt("dateFrom",-1)>=0)
                    manual.put(state.optInt("dateFrom"),new Moment(normalize(ChatApi.string(state,"剧情日期")),
                            ChatApi.string(state,"剧情时间"),"",false));
            }
            if (rows instanceof PagedChat) {
                JSONArray key = new JSONArray().put(viewers==null ? null : new JSONArray(viewers)).put(direct);
                for (Map.Entry<Integer,Moment> e:manual.entrySet()) key.put(e.getKey()).put(e.getValue().day).put(e.getValue().time);
                String scope=key.toString();
                Map<String,Cursor> cache = ((PagedChat)rows).dayCursors;
                Cursor old = cache.get(scope);
                if (old!=null) cursor=old;
                else cache.put(scope,cursor);
            }
        }

        Cursor cursor() { return cursor; }
        void resume(Cursor checkpoint) { cursor = checkpoint; }

        public String at(int end) { return moment(end).day; }
        public String row(int index) { return read(index).day; }
        Moment atLine(int index) { return read(index); }

        public Moment moment(int end) {
            if (manual.containsKey(end)) return manual.get(end);
            return end==0 ? EMPTY : read(end-1);
        }

        private Moment read(int index) {
            Map.Entry<Integer,Moment> change=cursor.changes.floorEntry(index);
            Moment day=change==null ? EMPTY : change.getValue();
            PagedChat paged=rows instanceof PagedChat ? (PagedChat)rows : null;
            while (cursor.end<=index) {
                int i=cursor.end;
                HistoryPages.Summary summary=paged==null ? null : paged.summary(i);
                if (summary!=null) {
                    // The next visible player line can clear a move or warning
                    // even if it contains no heading. Never skip a manual date.
                    long mask=viewers!=null && summary.excludes(direct) ? 0 :
                            day.moved || !day.warning.isEmpty() ? summary.clockUsers : summary.headings;
                    int bit=i%PagedChat.PAGE;
                    long pending=mask>>>bit;
                    int skip=pending==0 ? PagedChat.PAGE-bit : Long.numberOfTrailingZeros(pending);
                    if (skip>0) {
                        int stop=Math.min(index+1,i+skip);
                        Integer manualAt=manual.ceilingKey(i);
                        if (manualAt!=null) stop=Math.min(stop,manualAt);
                        if (stop>i) { cursor.end=stop; continue; }
                    }
                }
                JSONObject row=rows.get(i);
                if (rows instanceof PagedChat && ((PagedChat)rows).broken())
                    return EMPTY;
                Moment next=manual.containsKey(i) ? manual.get(i) : day;
                if ("user".equals(DiarySource.speakerRole(row))
                        && (viewers==null || SceneAccess.visible(row,viewers,direct)))
                    next=tick(next,ChatApi.string(row,"content"));
                if (!next.same(day)) cursor.changes.put(i,next);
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

    private static final Pattern CLOCK_QUESTION=Pattern.compile(
            "现在几点|现在是几点|几点了|此刻几点|当前时刻|现在的时间|现在的表|钟表|还有多久|时分|现在呢|当前时间|现在什么时间|来得及"
            +"|(?:现在|当前|今天|此刻).{0,12}(?:几点|时刻|时间|几分|多晚)|过了多久|还要多久|过去多久|迟到了吗");

    static String clockReminder(Moment moment,String question) {
        if (moment.time.isEmpty() || !CLOCK_QUESTION.matcher(DiaryMemory.excerpt(question,500)).find()) return "";
        String time=moment.displayTime();
        return "\n【当前钟表】"+(minutes(moment.time)<0?"只知"+time+"，具体钟点不明，不要编造。":
                "此刻已是"+time+"。按这个时分作答，前文的报时只代表过去，不能沿用。");
    }

    public static JSONArray focus(JSONArray messages, String day, String question) throws JSONException {
        if (day.isEmpty() || messages.length()<2) return messages;
        boolean exact=dateOnly(question);
        if (!exact && !question.matches("(?s).*(?:现在|今天|此刻|当前)(?:是|到)?(?:几号|几月几号|几月几日|第几天|什么日期)了?[呢吗？?。 ]*")) return messages;
        JSONObject last = messages.getJSONObject(messages.length()-1);
        if (!"user".equals(last.optString("role"))) return messages;
        JSONObject copy = new JSONObject(last.toString());
        if (!exact) {
            // Anchor relative transitions at the point of the question. Keep other
            // requests and the complete visible context in this turn.
            copy.put("content",last.getString("content")+"\n【当前日期】剧情时钟已经结算完毕，今天是"+day+"，直接使用这个日期，不再叠加天数。");
            JSONArray result = new JSONArray();
            for (int i=0;i<messages.length()-1;i++) result.put(messages.get(i));
            return result.put(copy);
        }
        copy.put("content",last.getString("content")+"\n【本轮日期核对】当前剧情日期已经确定为「"+day+"」。保留角色标签，正文只写引号内的日期原文，不加称呼、语气词或标点。");
        return new JSONArray().put(messages.getJSONObject(0)).put(copy);
    }

    public static String memory(String story, String date) {
        return story.isEmpty() ? "记录日期 "+date+"（剧情日期未知）" : "剧情日期 "+story;
    }
}
