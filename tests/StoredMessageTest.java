package com.cos.common;

import java.util.*;
import org.json.*;

public class StoredMessageTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }

    private static void compare(Object a,Object b) throws JSONException {
        if (a instanceof JSONObject) {
            JSONObject left=(JSONObject)a, right=(JSONObject)b;
            check(left.length()==right.length());
            for (Iterator<?> it=left.keys();it.hasNext();) {
                String key=(String)it.next();
                compare(left.get(key),right.get(key));
            }
        } else if (a instanceof JSONArray) {
            JSONArray left=(JSONArray)a,right=(JSONArray)b;
            check(left.length()==right.length());
            for (int i=0;i<left.length();i++) compare(left.get(i),right.get(i));
        } else check(Objects.equals(a,b));
    }

    private static void agree(String raw) throws JSONException {
        JSONObject original=new JSONObject(raw);
        check(StoredMessage.body(raw).equals(ChatApi.string(original,"content")));
        JSONArray exported=new JSONArray("["+StoredMessage.checked(raw)+"]");
        check(exported.length()==1);
        compare(original,exported.getJSONObject(0));
    }

    private static void fallback(String raw) {
        check(StoredMessage.simple(raw,false)==null);
        check(StoredMessage.simple(raw,true)==null);
    }

    public static void main(String[] args) throws Exception {
        String simple="{\"who\":\"user\",\"content\":\"你[]好 🛳 },{\",\"favorite\":false,"
                +"\"audience\":[\"林\",\"a\"],\"limitedAudience\":true}";
        check(StoredMessage.checked(simple)==simple);
        agree(simple);
        for (String text:new String[]{"","中文","abc/def","他问「\\\"」","\"},{\"who\":\"旁白\"","🚆\r\n\t",
                "\u0000","\\u003c","[]:,","emoji 🌧️ 和空行\n\n","A".repeat(131072)}) {
            JSONObject line=ReplyChoices.line("user","",text);
            agree(line.toString());
            agree(line.put("audience",new JSONArray()).toString());
            agree(line.put("favorite",true).put("privateTo","m").toString());
            agree(line.put("variants",new JSONArray().put(new JSONObject().put("content","不可泄露"))).toString());
            agree(line.put("counter",6).put("n",JSONObject.NULL).toString());
        }
        for (String row:new String[]{
                "{\"content\":\"a\",\"content\":\"b\"}", "{\"content\":null}",
                "{\"content\":[\"secret\"]}","{\"nested\":{\"content\":\"hidden\"}}",
                "{\"\\u0063ontent\":\"escaped\"}", "{\"content\":\"with\\nline\"}",
                "{\"content\":\"a\"} ,{\"content\":\"b\"}"}) {
            fallback(row);
            agree(row);
        }
        for (String row:new String[]{"","{","{}","null","{\"content\":true}",
                "{\"content\":\"a\",}","{\"content\":\"a\"}garbage{}",
                "{\"content\":\"a\",\"a\":[\"x\",]}",
                "{\"content\":\"a\",\"a\":[false]}","{\"content\":\"a\",\"a\":truefalse}",
                "{\"content\":\"bad\neol\"}", "{\"content\":\"bad\\\"}",
                "{\"content\":\"a\"}],\"metadata\":{},\"messages\":[{\"content\":\"b\"}"}) fallback(row);
        for (int i=0;i<simple.length();i++) fallback(simple.substring(0,i));

        // If a mutated line still qualifies, it must decode to exactly one
        // complete object and the independently decoded content must agree.
        Random random=new Random(91273);
        int verified=0;
        String marks="{}[],:\"\\\t\n\r0az中";
        for (int i=0;i<25000;i++) {
            StringBuilder candidate=new StringBuilder(simple);
            int at=random.nextInt(candidate.length());
            char c=marks.charAt(random.nextInt(marks.length()));
            if (i%3==0) candidate.setCharAt(at,c);
            else if (i%3==1) candidate.insert(at,c);
            else candidate.deleteCharAt(at);
            String raw=candidate.toString();
            if (StoredMessage.simple(raw,false)==null) continue;
            JSONArray all=new JSONArray("["+raw+"]");
            check(all.length()==1 && StoredMessage.checked(raw)==raw);
            agree(raw);
            verified++;
        }
        check(verified>=1000);
        System.out.println("PASS simple stored messages, nested/escaped fallback, 25000 mutations, "+verified+" accepted");
    }
}
