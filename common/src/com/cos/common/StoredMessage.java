package com.cos.common;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Most persisted lines are flat objects of unescaped strings, booleans and
 * arrays of speaker IDs. Recognize only that complete, compact JSON subset.
 * Everything else (even a single escape) goes through the original decoder.
 */
final class StoredMessage {
    private StoredMessage() {}

    static String body(String row) throws JSONException {
        String value=simple(row,true);
        return value!=null ? value : ChatApi.string(new JSONObject(row),"content");
    }

    static String checked(String row) throws JSONException {
        if (simple(row,false)!=null) return row;
        String normalized=new JSONObject(row).toString();
        if (normalized==null) throw new JSONException("消息格式无效");
        return normalized;
    }

    // Return the closing quote, or -1 for anything needing the full parser.
    private static int end(String row,int first) {
        for (int i=first;i<row.length();i++) {
            char c=row.charAt(i);
            if (c=='"') return i;
            if (c=='\\' || c<' ') return -1;
        }
        return -1;
    }

    static String simple(String row,boolean extract) {
        int n=row.length();
        if (n<2 || row.charAt(0)!='{' || row.charAt(n-1)!='}') return null;
        int p=1, start=-1, stop=-1;
        long keys=0;
        while (p<n-1) {
            if (row.charAt(p++)!='"') return null;
            int key=p, hash=0;
            while (p<n && row.charAt(p)!='"') {
                char c=row.charAt(p++);
                if (!(c>='a' && c<='z' || c>='A' && c<='Z')) return null;
                hash=31*hash+c;
            }
            // Duplicate keys must preserve JSONObject's last-value rules.
            // Hash collisions only take the fallback.
            long bit=1L<<(hash^(hash>>>16));
            if ((keys&bit)!=0 || p==key || p+2>=n) return null;
            keys|=bit;
            boolean content=p-key==7 && row.startsWith("content",key);
            if (row.charAt(++p)!=':') return null;
            char value=row.charAt(++p);
            if (value=='"') {
                int close=end(row,p+1);
                if (close<0) return null;
                if (content) { start=p+1; stop=close; }
                p=close+1;
            } else if (value=='[') {
                p++;
                if (p>=n) return null;
                if (row.charAt(p)!=']') {
                    while (true) {
                        if (p>=n || row.charAt(p++)!='"') return null;
                        int close=end(row,p);
                        if (close<0 || close+1>=n) return null;
                        p=close+1;
                        if (row.charAt(p)==']') break;
                        if (row.charAt(p++)!=',') return null;
                    }
                }
                p++;
            } else if (row.startsWith("true",p)) p+=4;
            else if (row.startsWith("false",p)) p+=5;
            else return null;
            if (p==n-1 && start>=0) return extract ? row.substring(start,stop) : row;
            if (p>=n-1 || row.charAt(p++)!=',') return null;
        }
        return null;
    }
}
