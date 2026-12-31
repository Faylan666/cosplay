package com.cos.common;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.List;
import org.json.JSONObject;
import org.json.JSONException;
import com.cos.common.ReplyQuality.Actor;
import com.cos.common.ReplyQuality.Part;

/** Local review is free. Only the explicit confirmation button starts a request. */
public abstract class ReplyReview {
    public static final String AUTO = "localReplyChecks";
    private final Activity activity;
    private final ChatControls.Dialogs dialogs;
    private final SharedPreferences prefs;
    private final List<JSONObject> log;
    private final String defaultBase, defaultModel;
    private ChatApi.Request active;
    private final java.util.IdentityHashMap<JSONObject,String> lastAnswers=new java.util.IdentityHashMap<>();
    private String context="";

    // Do not persist a second copy of private prompts. Invalidate on edits and archive switches.
    public void remember(JSONObject payload) {
        lastAnswers.clear();
        int player=ReplyChoices.player(log);
        if (payload==null || player<0) { context=""; return; }
        for (int i=player+1;i<log.size();i++) {
            JSONObject row=log.get(i);
            lastAnswers.put(row,PlotJournal.fingerprint(row));
        }
        StringBuilder text=new StringBuilder("仅本次会话中最近一次成功请求。以下为实际发送的对话资料，无法确定模型具体采用了哪一条。请勿公开分享。");
        org.json.JSONArray messages=payload.optJSONArray("messages");
        for (int i=0;messages!=null && i<messages.length();i++) {
            JSONObject m=messages.optJSONObject(i);
            if (m==null) continue;
            String role=m.optString("role");
            text.append("\n\n").append("system".equals(role)?"设定与记忆":"user".equals(role)?"玩家与本轮提示":"历史回复")
                    .append(" · ").append(i+1).append("\n").append(m.optString("content"));
        }
        context=text.toString();
    }
    private AlertDialog progress;

    public ReplyReview(Activity activity, ChatControls.Dialogs dialogs, SharedPreferences prefs,
                       List<JSONObject> log, String defaultBase, String defaultModel) {
        this.activity = activity;
        this.dialogs = dialogs;
        this.prefs = prefs;
        this.log = log;
        this.defaultBase = defaultBase;
        this.defaultModel = defaultModel;
    }

    protected abstract Actor actor(JSONObject line);
    protected abstract String playerName();
    protected abstract String world();
    protected abstract String scene();
    protected abstract boolean blocked(int playerIndex);
    protected abstract void saveAndRender(JSONObject message) throws JSONException;

    public CheckBox setting(LinearLayout parent, int color) {
        CheckBox box = new CheckBox(parent.getContext());
        box.setText("自动提示回复问题（本机检查，不额外调用模型）");
        box.setTextColor(color);
        box.setChecked(prefs.getBoolean(AUTO, false));
        parent.addView(box);
        return box;
    }

    public View withHint(View choices, int playerIndex, int color) {
        if (!prefs.getBoolean(AUTO, false)) return choices;
        for (int i = log.size() - 1; i > Math.max(playerIndex, log.size() - 13); i--) {
            JSONObject message = log.get(i);
            if (!ReplyQuality.character(message)) continue;
            Actor role = actor(message);
            if (role == null) continue;
            List<String> hints = ReplyQuality.check(log, i, role, playerName());
            if (hints.isEmpty()) continue;
            LinearLayout wrapper = new LinearLayout(activity);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.addView(choices);
            TextView tip = new TextView(activity);
            tip.setText("检查 · " + role.name + "   " + hints.get(0));
            tip.setTextSize(13);
            tip.setGravity(Gravity.CENTER);
            tip.setMinHeight((int)(44 * activity.getResources().getDisplayMetrics().density));
            tip.setTextColor(color);
            tip.setOnClickListener(v -> open(message));
            wrapper.addView(tip);
            return wrapper;
        }
        return choices;
    }

    public void open(JSONObject message) {
        int index = log.indexOf(message);
        if (index < 0) return;
        Actor role = actor(message);
        AlertDialog.Builder info = dialogs.create().setTitle("本机检查");
        if (role == null) {
            info.setMessage("原发言人已离场、静音或身份无法核对。请使用「编辑消息」手动修改。")
                    .setPositiveButton("关闭", null).show();
            return;
        }
        List<String> hints = ReplyQuality.check(log, index, role, playerName());
        String report = hints.isEmpty() ? "未发现明显问题。" : TextUtils.join("\n", hints);
        String text = ChatApi.string(message, "content");
        boolean can = editable(message, text);
        info.setMessage(report + "\n\n本机按中文规则检查，可能误判。"
                + (can ? "可选择一个片段重写，预览后再决定是否替换。"
                : "仅可重写最新一轮未记入日记的回复，生成期间请稍候。"));
        if (lastAnswers.containsKey(message) && lastAnswers.get(message).equals(PlotJournal.fingerprint(message)))
            info.setNeutralButton("本轮发送依据",(d,w) -> dialogs.create().setTitle("本轮发送依据")
                    .setMessage(context).setPositiveButton("关闭",null).show());
        if (can) info.setPositiveButton("选择重写片段", (d,w) -> choose(message, text));
        info.setNegativeButton("关闭", null).show();
    }

    private boolean editable(JSONObject message, String original) {
        int p = ReplyChoices.player(log);
        return active == null && p >= 0 && log.indexOf(message) > p && !blocked(p)
                && actor(message) != null && original.equals(ChatApi.string(message, "content"));
    }

    private void choose(JSONObject message, String text) {
        List<Part> parts = ReplyQuality.parts(text);
        String[] labels = new String[parts.size()];
        labels[0] = "整条回复";
        for (int i = 1; i < labels.length; i++) labels[i] = i + " · " + parts.get(i).label();
        dialogs.create().setTitle("选择重写片段").setItems(labels, (d,i) -> confirm(message, parts.get(i)))
                .setNegativeButton("取消", null).show();
    }

    private void confirm(JSONObject message, Part part) {
        String key = ApiVault.read(prefs, prefs.getString("base", defaultBase));
        if (key.isEmpty()) { notice("请先在设置填写 API Key"); return; }
        AlertDialog.Builder builder = dialogs.create();
        EditText direction = new EditText(builder.getContext());
        direction.setHint("改写要求（可选，如少用动作）");
        direction.setMaxLines(3);
        direction.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(400)});
        builder.setTitle("局部重写")
                .setMessage("仅调用一次模型，可能产生费用。会发送角色设定、表达偏好、世界观、场景、玩家名、近期可见对话、所选原文、前后各最多 500 字和改写要求。\n\n原文\n" + part.source())
                .setView(direction).setNegativeButton("取消", null)
                .setPositiveButton("请求预览", (d,w) -> start(message, part, direction.getText().toString())).show();
    }

    private void start(JSONObject message, Part part, String direction) {
        String base = prefs.getString("base", defaultBase);
        String key = ApiVault.read(prefs, base);
        if (key.isEmpty()) { notice("请先在设置填写 API Key"); return; }
        if (!editable(message, part.original)) { notice("消息状态已变化，请重新选择"); return; }
        Actor role = actor(message);
        JSONObject body;
        try {
            body = ReplyQuality.request(prefs.getString("model", defaultModel), role, log, log.indexOf(message),
                    part, playerName(), world(), scene(), direction);
        } catch (JSONException invalid) { notice("无法核对原对话，已保留原文"); return; }
        ChatApi.Request request = ServicePanel.request(prefs,base,key);
        active = request;
        progress = dialogs.create().setMessage("正在生成预览…").setNegativeButton("停止", (d,w) -> cancel())
                .setOnCancelListener(d -> cancel()).show();
        new Thread(() -> {
            try {
                String value = part.replace(execute(request, body), role.name);
                activity.runOnUiThread(() -> finish(request, message, part, value));
            } catch (Exception failure) {
                activity.runOnUiThread(() -> finish(request, message, part, null));
            }
        }).start();
    }

    String execute(ChatApi.Request request, JSONObject body) throws Exception {
        return request.execute(body, null);
    }

    public void cancel() {
        lastAnswers.clear(); context="";
        if (active != null) active.cancel();
        active = null;
        if (progress != null) progress.dismiss();
        progress = null;
    }

    private void finish(ChatApi.Request request, JSONObject message, Part part, String value) {
        if (active != request || activity.isFinishing() || activity.isDestroyed()) return;
        active = null;
        progress.dismiss();
        progress = null;
        if (value == null || value.equals(part.original)) { notice("未获得可替换的回复，已保留原文"); return; }
        if (!editable(message, part.original)) { notice("消息已变化，未替换"); return; }
        dialogs.create().setTitle("预览整条回复")
                .setMessage("原文\n" + part.original + "\n\n替换后\n" + value)
                .setNegativeButton("保留原文", null).setPositiveButton("确认替换", (d,w) -> {
                    if (!editable(message, part.original)) { notice("消息已变化，未替换"); return; }
                    try {
                        message.put("content", value);
                        saveAndRender(message);
                    } catch (JSONException | RuntimeException invalid) {
                        try { message.put("content", part.original); } catch (JSONException ignored) {}
                        notice("保存失败，已保留原文");
                    }
                }).show();
    }

    private void notice(String message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
