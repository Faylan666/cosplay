package com.cos.common;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class DiaryTimestamp {
    public final String date;
    public final String time;

    private DiaryTimestamp(String date, String time) {
        this.date = date;
        this.time = time;
    }

    public static DiaryTimestamp now() {
        return from(System.currentTimeMillis(), TimeZone.getDefault());
    }

    static DiaryTimestamp from(long millis, TimeZone zone) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        format.setTimeZone(zone);
        String stamp = format.format(new Date(millis));
        int separator = stamp.indexOf(' ');
        return new DiaryTimestamp(stamp.substring(0, separator), stamp.substring(separator + 1));
    }
}
