package com.cos.common;

import org.json.*;
import java.util.*;

public final class PlotBranch {
    private PlotBranch() {}

    /** Input is a detached backup. Historical forks must not retain knowledge from later turns. */
    public static JSONObject fork(JSONObject copy, int end) throws JSONException {
        JSONArray log = copy.getJSONArray("messages");
        if (end < 0 || end > log.length()) throw new JSONException("分支位置无效");
        if (end == log.length()) return copy;
        JSONArray prefix = new JSONArray();
        int turns = 0;
        for (int i = 0; i < end; i++) {
            JSONObject m = log.getJSONObject(i);
            if ("user".equals(m.optString("who", m.optString("role")))) {
                turns++;
                ReplyChoices.discard(m);
                if (i == end - 1) m.remove("replySpeaker");
            }
            prefix.put(m);
        }
        copy.put("messages", prefix).put("diaries", new JSONArray()).put("timeline", "[]")
                .put("memories", "[]").put("rounds", 0).put("anchor", 0).put("anchors", new JSONObject());
        JSONObject relation = RoleState.read(copy.optString("relation", "{}"));
        if (relation.optInt("after") > turns) copy.put("relation", "{}");
        JSONArray roles = copy.optJSONArray("roles");
        if (roles != null) for (int i = 0; i < roles.length(); i++) {
            JSONObject role = roles.getJSONObject(i);
            role.put("sinceDiary", 0);
            JSONObject base = role.optJSONObject("relation");
            if (base != null && base.optInt("after") > turns) role.remove("relation");
        }
        return copy;
    }

    public static void ask(ChatControls.Dialogs dialogs, String proposed, boolean full, Create callback) {
        android.app.AlertDialog.Builder builder = dialogs.create();
        android.widget.EditText field = new android.widget.EditText(builder.getContext());
        field.setSingleLine(true);
        field.setText(proposed);
        field.selectAll();
        builder.setTitle(full ? "复制当前存档" : "从这里创建分支")
                .setMessage(full ? "复制当前进度、记忆和设定，原存档保留。"
                        : "保留截至此处的聊天和当前人设、场景、世界观。为避免剧透，不复制日记、长期记忆和时间线。原存档保留。")
                .setView(field).setNegativeButton("取消", null).setPositiveButton("创建并切换", (d,w) -> {
                    String name = field.getText().toString().trim();
                    callback.create(name.isEmpty() ? proposed : name);
                }).show();
    }

    public interface Create { void create(String title); }
}
