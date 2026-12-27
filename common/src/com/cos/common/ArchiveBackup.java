package com.cos.common;

import android.content.SharedPreferences;
import java.util.HashSet;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

public final class ArchiveBackup {
    private static final String FORMAT = "cos-archive";
    private static final int VERSION = 1;
    private static final String[] TEXT_FIELDS = {"world", "scene", "me_name", "me_persona", "memories", "timeline", "diaryStyles", "relation", "plots"};

    private ArchiveBackup() {}

    public static JSONObject capture(String app, JSONObject archive, SharedPreferences prefs, String id)
            throws JSONException {
        return capture(app, archive, prefs, id, null);
    }

    public static JSONObject capture(String app, JSONObject archive, SharedPreferences prefs, String id,
                                     ChatStore store) throws JSONException {
        String key = ("coss".equals(app) ? "log_" : "history_") + id;
        return metadata(app, archive, prefs, id)
                .put("messages", store != null ? store.read(id) : storedArray(prefs, key));
    }

    public static JSONObject metadata(String app, JSONObject archive, SharedPreferences prefs, String id)
            throws JSONException {
        boolean group = "coss".equals(app);
        JSONObject file = new JSONObject()
                .put("format", FORMAT).put("version", VERSION).put("app", app)
                .put("name", ChatApi.string(archive, "name"))
                .put("messages", new JSONArray())
                .put("diaries", storedArray(prefs, "diary_" + id));
        for (String field : TEXT_FIELDS) file.put(field, prefs.getString(field + "_" + id, ""));
        if (group) {
            JSONArray roles = storedArray(prefs, "cast_" + id);
            JSONObject anchors = new JSONObject();
            for (int i = 0; i < roles.length(); i++) {
                String role = ChatApi.string(roles.getJSONObject(i), "name");
                anchors.put(role, prefs.getInt("diaryAnchor_" + id + "_" + role, 0));
            }
            file.put("roles", roles).put("anchors", anchors);
        } else {
            file.put("label", ChatApi.string(archive, "label")).put("persona", ChatApi.string(archive, "persona"))
                    .put("firstMes", ChatApi.string(archive, "firstMes"))
                    .put("anchor", prefs.getInt("diaryAnchor_" + id, 0))
                    .put("rounds", prefs.getInt("sinceDiary_" + id, 0));
        }
        return file;
    }

    public static JSONObject parse(String input, String app) throws JSONException {
        JSONTokener parser = new JSONTokener(input);
        JSONObject file = new JSONObject(parser);
        if (parser.nextClean() != 0) throw new JSONException("备份末尾含有多余数据");
        return validate(file, app);
    }

    static JSONObject validate(JSONObject file, String app) throws JSONException {
        if (!FORMAT.equals(file.optString("format")) || file.optInt("version") != VERSION)
            throw new JSONException("存档格式或版本不受支持");
        if (!app.equals(file.optString("app")))
            throw new JSONException("请使用备份所属的应用导入");
        validateEntries(file.getJSONArray("messages"), "聊天记录");
        validateEntries(file.getJSONArray("diaries"), "日记");
        for (String key : new String[]{"memories", "timeline", "diaryStyles", "relation"}) {
            if (!file.has(key)) continue;
            String raw = file.getString(key);
            if (raw.isEmpty()) continue;
            if ("diaryStyles".equals(key) || "relation".equals(key)) new JSONObject(raw);
            else validateEntries(new JSONArray(raw), key);
        }
        String plots = file.optString("plots","");
        if (!plots.isEmpty()) {
            try { new PlotJournal(plots,"coss".equals(app)); }
            catch (IllegalArgumentException problem) { throw new JSONException(problem.getMessage()); }
        }
        if ("coss".equals(app)) {
            JSONArray roles = file.getJSONArray("roles");
            validateEntries(roles, "群成员");
            HashSet<String> ids = new HashSet<>();
            for (int i = 0; i < roles.length(); i++) {
                String uid = ChatApi.string(roles.getJSONObject(i), "uid");
                // Old archives without IDs receive new IDs during loadCast.
                if (!uid.isEmpty() && !ids.add(uid))
                    throw new JSONException("群成员编号重复，无法区分私聊归属");
            }
        }
        return file;
    }

    public static void restore(JSONObject file, String id, SharedPreferences.Editor edit)
            throws JSONException {
        restore(file, id, edit, null);
    }

    public static void restore(JSONObject file, String id, SharedPreferences.Editor edit, String staged)
            throws JSONException {
        boolean group = "coss".equals(file.getString("app"));
        JSONArray messages = file.getJSONArray("messages");
        edit.putString((group ? "log_" : "history_") + id, staged == null ? messages.toString() : staged)
                .putString("diary_" + id, file.getJSONArray("diaries").toString());
        for (String field : TEXT_FIELDS) edit.putString(field + "_" + id, ChatApi.string(file, field));
        if (!ChatApi.string(file,"plots").isEmpty()) edit.putBoolean(PlotStore.off(id),true);
        if (group) {
            JSONArray roles = file.getJSONArray("roles");
            JSONObject anchors = file.optJSONObject("anchors");
            edit.putString("cast_" + id, roles.toString());
            for (int i = 0; i < roles.length(); i++) {
                String role = ChatApi.string(roles.getJSONObject(i), "name");
                int anchor = anchors == null ? 0 : anchors.optInt(role);
                edit.putInt("diaryAnchor_" + id + "_" + role, validAnchor(anchor, messages.length()));
            }
        } else {
            edit.putInt("diaryAnchor_" + id, validAnchor(file.optInt("anchor"), messages.length()));
            edit.putInt("sinceDiary_" + id, Math.max(0, file.optInt("rounds")));
        }
    }

    private static int validAnchor(int anchor, int messageCount) {
        return anchor >= 0 && anchor <= messageCount ? anchor : 0;
    }

    private static JSONArray storedArray(SharedPreferences prefs, String key) throws JSONException {
        String value = prefs.getString(key, "");
        return storedArray(value);
    }

    static JSONArray storedArray(String value) throws JSONException {
        if (value.isEmpty()) return new JSONArray();
        JSONTokener input = new JSONTokener(value);
        JSONArray rows = new JSONArray(input);
        if (input.nextClean() != 0) throw new JSONException("存档记录末尾含有多余数据");
        for (int i = 0; i < rows.length(); i++) rows.getJSONObject(i);
        return rows;
    }

    private static void validateEntries(JSONArray array, String field) throws JSONException {
        for (int i = 0; i < array.length(); i++) {
            if (array.optJSONObject(i) == null) throw new JSONException(field + "包含无效条目");
        }
    }
}
