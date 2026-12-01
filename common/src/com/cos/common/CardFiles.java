package com.cos.common;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class CardFiles {
    private CardFiles() {}

    public static List<JSONObject> read(String text) throws JSONException {
        List<JSONObject> cards = new ArrayList<>();
        if (text.startsWith("[")) {
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) collect(item, cards);
            }
        } else {
            collect(new JSONObject(text), cards);
        }
        return cards;
    }

    public static String description(JSONObject card) {
        for (String key : new String[]{"description", "persona", "system_prompt", "systemPrompt",
                "prompt", "content", "text"}) {
            String text = ChatApi.string(card, key);
            if (!text.trim().isEmpty()) return text;
        }
        return "";
    }

    private static void collect(JSONObject root, List<JSONObject> cards) {
        int first = cards.size();
        JSONObject data = root.optJSONObject("data");
        if (data != null) {
            if (ChatApi.string(root, "spec").startsWith("chara_card")) {
                add(data, cards);
                if (cards.size() > first) return;
            }
            JSONObject prompts = data.optJSONObject("prompts");
            if (prompts != null) {
                for (Iterator<String> keys = prompts.keys(); keys.hasNext(); ) {
                    JSONObject prompt = prompts.optJSONObject(keys.next());
                    if (prompt == null) continue;
                    JSONObject nested = prompt.optJSONObject("data");
                    add(nested == null ? prompt : nested, cards);
                }
                if (cards.size() > first) return;
            }
            add(data, cards);
            if (cards.size() > first) return;
            JSONObject game = data.optJSONObject("gameData");
            JSONObject system = game == null ? null : game.optJSONObject("characterSystemData");
            if (system != null) add(system.optJSONObject("character"), cards);
        }
        if (cards.size() == first) add(root, cards);
    }

    private static void add(JSONObject card, List<JSONObject> cards) {
        if (card == null) return;
        if (!description(card).isEmpty() || !ChatApi.string(card, "personality").trim().isEmpty()
                || !ChatApi.string(card, "scenario").trim().isEmpty()
                || !ChatApi.string(card, "first_mes").trim().isEmpty()
                || !ChatApi.string(card, "name").trim().isEmpty()) {
            cards.add(card);
        }
    }
}
