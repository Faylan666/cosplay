package com.cos.common;

import java.util.regex.*;

/** A date on the story clock. Never compare two different calendars or use wall time. */
final class PlotTime implements Comparable<PlotTime> {
    static final String FUTURE = "未到期", TODAY = "就在今天", DUE = "已到期", PAST = "已过期", UNKNOWN = "待校时";
    private static final Pattern ABSOLUTE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern ORDINAL = Pattern.compile("第[1-9][0-9]{0,4}天");
    static final PlotTime NONE = new PlotTime("", "");
    final String day, time;
    private final int minute, number;

    private PlotTime(String day, String time) {
        this.day = day;
        this.time = time;
        minute = StoryDay.minutes(time);
        number = ORDINAL.matcher(day).matches() ? Integer.parseInt(day.substring(1,day.length()-1)) : 0;
    }

    static PlotTime parse(String date, String hour) {
        String day = StoryDay.normalize(date);
        if (day.isEmpty() && hour.trim().isEmpty() && date.trim().isEmpty()) return NONE;
        if (!ORDINAL.matcher(day).matches() && !ABSOLUTE.matcher(day).matches())
            throw new IllegalArgumentException("日期请用 2028-03-18 或 第3天");
        int m = StoryDay.minutes(hour.trim());
        if (m < 0 && !hour.trim().isEmpty()) throw new IllegalArgumentException("时刻请用 21:30 或留空");
        return new PlotTime(day, m < 0 ? "" : StoryDay.format(m));
    }

    static PlotTime now(StoryDay.Moment clock) {
        if (clock == null || clock.day.isEmpty()) return NONE;
        try {
            return parse(clock.day, StoryDay.minutes(clock.time)<0 ? "" : clock.time);
        } catch (IllegalArgumentException unknown) { return NONE; }
    }

    PlotTime plus(int delta) {
        if (day.isEmpty()) return NONE;
        try { return parse(StoryDay.plus(day,delta),time); }
        catch (IllegalArgumentException overflow) { return NONE; }
    }

    PlotTime later(int amount) {
        if (amount<0 || amount>24*60 || minute<0) return NONE;
        int target=minute+amount;
        PlotTime date=plus(target/1440);
        return date==NONE?NONE:new PlotTime(date.day,StoryDay.format(target));
    }

    String label() { return time.isEmpty() ? day : day+" "+time; }

    boolean comparable(PlotTime other) {
        return !day.isEmpty() && !other.day.isEmpty() && (number == 0) == (other.number == 0);
    }

    private int compareDay(PlotTime other) {
        return number > 0 ? Integer.compare(number, other.number) : day.compareTo(other.day);
    }

    @Override public int compareTo(PlotTime other) {
        if (!comparable(other)) throw new IllegalArgumentException("剧情日历不同");
        int days = compareDay(other);
        return days == 0 ? Integer.compare(minute, other.minute) : days;
    }

    // "Today, time unknown" never fires a precise appointment. A day without an
    // hour is a whole-day window, not a deadline missed one minute past midnight.
    String status(PlotTime now) {
        if (day.isEmpty()) return "";
        if (!comparable(now)) return UNKNOWN;
        int days = compareDay(now);
        if (days != 0) return days < 0 ? PAST : FUTURE;
        if (minute < 0) return TODAY;
        if (now.minute < 0) return UNKNOWN;
        return minute < now.minute ? PAST : minute == now.minute ? DUE : FUTURE;
    }

    String until(PlotTime now) {
        if (!day.equals(now.day) || minute<0 || now.minute<0 || minute<=now.minute) return "";
        int difference=minute-now.minute;
        return "距离约定还剩"+(difference>=60?difference/60+"小时":"")
                +(difference%60==0?"":difference%60+"分钟");
    }

    boolean reached(PlotTime now) {
        String status = status(now);
        return TODAY.equals(status) || DUE.equals(status) || PAST.equals(status);
    }
}
