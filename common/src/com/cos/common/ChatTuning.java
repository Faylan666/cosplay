package com.cos.common;

import android.content.SharedPreferences;
import org.json.*;


/** Chat-only controls. Budgets estimate input tokens without contacting a tokenizer. */
public final class ChatTuning {
    static final String[] MODES={"省流 · 4,096","均衡 · 12,288","沉浸 · 32,768","自定义"};
    final int mode, budget, output;
    final double temperature;


    public ChatTuning(SharedPreferences prefs) {
        mode=Math.max(0,Math.min(3,prefs.getInt("chatMode",1)));
        budget=new int[]{4096,12288,32768,Math.max(1024,Math.min(128000,prefs.getInt("chatBudget",12288)))}[mode];
        output=Math.max(64,Math.min(8192,prefs.getInt("chatOutput",1024)));
        temperature=Math.max(0,Math.min(200,prefs.getInt("chatTemp",80)))/100.0;
    }

    public int plotBudget() { return Math.max(320,Math.min(1600,budget/8)); }

    public int window() {
        return new int[]{12,24,96,Math.min(192,Math.max(12,budget/128))}[mode];
    }

    static int cost(String text) {
        int units=0;
        for (int i=0;i<text.length();i++) units+=text.charAt(i)<128 ? 1 : 4;
        return 6+(units+3)/4;
    }

    public JSONObject configure(JSONObject body) throws JSONException {
        body.put("temperature",temperature).put("max_tokens",output);
        JSONArray all=body.getJSONArray("messages");
        if (all.length()<3) return body;
        int last=all.length()-1;
        int remaining=budget-cost(all.getJSONObject(0).getString("content"))
                -cost(all.getJSONObject(last).getString("content"));
        // Retain complete recent exchanges first. Never sever a reply from its player turn.
        int available=remaining, start=last;
        for (int i=last-1;i>0;i--) {
            JSONObject row=all.getJSONObject(i);
            remaining-=cost(row.getString("content"));
            if (remaining<0) break;
            if ("user".equals(row.optString("role"))) start=i;
        }
        JSONArray selected=new JSONArray().put(all.getJSONObject(0));
        // When even the last exchange is too long, excerpt its visible copies together.
        if (start==last && available>0) {
            int first=last-1;
            while (first>0 && !"user".equals(all.getJSONObject(first).optString("role"))) first--;
            int count=last-first;
            if (first>0 && available>=count*80) {
                String[] fields=new String[count];
                for (int i=0;i<count;i++) fields[i]=all.getJSONObject(first+i).getString("content");
                String[] parts=PromptBudget.fitWithin(available-count*6,
                        all.getJSONObject(last).getString("content"),fields);
                for (int i=0;i<count;i++)
                    selected.put(new JSONObject(all.getJSONObject(first+i).toString()).put("content",parts[i]));
            }
        }
        for (int i=start;i<=last;i++) selected.put(all.getJSONObject(i));
        return body.put("messages",selected);
    }
}
