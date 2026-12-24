package com.cos.common;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import org.json.*;

/** One frozen turn. Only a completed result reaches the archive. */
public final class ChatFlow {
    public interface Current { boolean valid(); }
    private final JSONObject original;
    private final ChatApi.Request request;
    private final ChatControls.Dialogs dialogs;
    private final Current current;
    private final Runnable cancel;
    private final boolean preview, speed, visible;
    private Runnable worker;
    private String prefix="", partial="";

    public ChatFlow(JSONObject body, ChatApi.Request request, SharedPreferences prefs,
                    ChatControls.Dialogs dialogs, Current current, Runnable cancel, boolean visible) {
        this.original=body;
        this.request=request;
        this.dialogs=dialogs;
        this.current=current;
        this.cancel=cancel;
        this.visible=visible;
        preview=prefs.getBoolean("chatPreview",false);
        speed=prefs.getBoolean("chatSpeed",false);
    }

    public void start(Runnable worker) throws JSONException {
        this.worker=worker;
        launch();
    }

    private JSONObject payload() throws JSONException {
        if (prefix.isEmpty()) return original;
        JSONObject next=new JSONObject(original.toString());
        next.getJSONArray("messages")
                .put(new JSONObject().put("role","assistant").put("content",prefix))
                .put(new JSONObject().put("role","user").put("content",
                        "【断线续写】从上一条回复末尾继续，只输出新增部分，不重述已有段落，不重复当前发言人的标签。"));
        return next;
    }

    private void launch() throws JSONException {
        if (!current.valid()) return;
        if (!preview) { send(); return; }
        dialogs.create().setTitle("发送前预览")
                .setMessage("取消会保留本轮输入，可稍后重试。\n\n"+payload().toString(2))
                .setPositiveButton("发送",(d,i)->send())
                .setNegativeButton("取消",(d,i)->stop())
                .setOnCancelListener(d->stop()).show();
    }

    private void stop() { if (current.valid()) cancel.run(); }
    private void send() { if (current.valid()) new Thread(worker).start(); }

    public String execute(ChatApi.Progress progress) throws Exception {
        long start=System.nanoTime();
        try {
            String answer=request.execute(payload(),text->{
                String display=merge(prefix,text);
                if (speed) {
                    long elapsed=Math.max(1,(System.nanoTime()-start)/1000000);
                    display+="\n"+text.codePointCount(0,text.length())*1000L/elapsed+" 字/秒";
                }
                progress.update(display);
            });
            String complete=merge(prefix,answer);
            if (!prefix.isEmpty() && complete.equals(prefix))
                throw new java.io.IOException("未收到新的续写内容");
            return complete;
        } catch (Exception e) {
            partial=merge(prefix,request.partial());
            throw e;
        }
    }

    public boolean recover(Exception failure) {
        if (partial.trim().isEmpty() || !current.valid()) return false;
        AlertDialog dialog=dialogs.create().setTitle("回复未完成")
                .setMessage(failure.getMessage()+"\n片段尚未写入存档，取消将丢弃。"+(visible?"\n\n"+partial:""))
                .setCancelable(false)
                .setPositiveButton("继续生成",(d,i)->retry(partial))
                .setNeutralButton("重新生成",(d,i)->retry(""))
                .setNegativeButton("取消",(d,i)->stop()).show();
        android.widget.TextView message=dialog.findViewById(android.R.id.message);
        if (message!=null) message.setTextIsSelectable(true);
        return true;
    }

    private void retry(String text) {
        prefix=text;
        partial="";
        try { launch(); } catch (JSONException invalid) { stop(); }
    }

    static String merge(String prefix,String next) {
        if (prefix.isEmpty() || next.startsWith(prefix)) return next;
        for (int n=Math.min(prefix.length(),next.length());n>=3;n--)
            if (prefix.regionMatches(prefix.length()-n,next,0,n)) return prefix+next.substring(n);
        return prefix+next;
    }
}
