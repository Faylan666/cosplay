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
    private TurnDraft draft;
    private volatile String received="";
    private JSONObject sent;

    public void bind(SharedPreferences prefs,String id,java.util.List<JSONObject> rows,String endpoint,String actor) {
        if (visible) draft=new TurnDraft(prefs,id,rows,request.identity(endpoint),actor,original);
    }

    public void checkpoint(boolean force) {
        if (draft!=null && current.valid()) draft.save(received,force);
    }

    public JSONObject sent() { return sent; }

    public void complete() {
        if (draft!=null) draft.discard();
    }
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
        String saved=draft==null?"":draft.read();
        if (saved.isEmpty()) { launch(); return; }
        boolean same=draft.matches();
        AlertDialog.Builder builder=dialogs.create().setTitle("上次回复未完成")
                .setMessage((same?"可长按复制片段，或接着上次继续。":"模型、上下文或发言人已变化。可长按复制片段，重新生成将使用当前资料。")+"\n\n"+saved)
                .setNegativeButton("稍后", (d,i)->stop()).setOnCancelListener(d->stop())
                .setNeutralButton("重新生成",(d,i)->retry(""));
        if (same) builder.setPositiveButton("继续生成",(d,i)->retry(saved));
        android.widget.TextView text=builder.show().findViewById(android.R.id.message);
        if (text!=null) text.setTextIsSelectable(true);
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
                .setMessage("取消会保留本轮输入，可稍后重试。\n\n"+request.wire(payload()).toString(2))
                .setPositiveButton("发送",(d,i)->send())
                .setNegativeButton("取消",(d,i)->stop())
                .setOnCancelListener(d->stop()).show();
    }

    private void stop() { if (current.valid()) cancel.run(); }
    private void send() { if (current.valid()) new Thread(worker).start(); }

    // When drawing a bubble takes longer than the next stream interval, only
    // queue its newest preview. Completion is still posted after the preview.
    public static ChatApi.Progress previews(android.os.Handler ui,ChatApi.Progress draw) {
        return new ChatApi.Progress() {
            private String latest;
            public synchronized void update(String text) {
                boolean scheduled=latest!=null;
                latest=text;
                if (!scheduled && !ui.post(this::deliver)) latest=null;
            }
            private void deliver() {
                String text;
                synchronized (this) {
                    text=latest;
                    latest=null;
                }
                draw.update(text);
            }
        };
    }

    public String execute(ChatApi.Progress progress) throws Exception {
        long start=System.nanoTime();
        try {
            sent=payload();
            String answer=request.execute(sent,text->{
                String display=merge(prefix,text);
                received=display;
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
        if (draft!=null) draft.save(partial,true);
        AlertDialog.Builder builder=dialogs.create().setTitle("回复未完成")
                .setMessage(failure.getMessage()+"\n片段尚未写入聊天。"+(visible?"\n\n"+partial:""))
                .setCancelable(false)
                .setPositiveButton("继续生成",(d,i)->retry(partial))
                .setNeutralButton("重新生成",(d,i)->retry(""))
                .setNegativeButton("丢弃",(d,i)->{ if (current.valid()) { complete(); stop(); } });
        if (draft!=null && !draft.read().isEmpty()) builder.setCancelable(true).setOnCancelListener(d->stop());
        AlertDialog dialog=builder.show();
        android.widget.TextView message=dialog.findViewById(android.R.id.message);
        if (message!=null) message.setTextIsSelectable(true);
        return true;
    }

    private void retry(String text) {
        received=text;
        prefix=text;
        partial="";
        try { launch(); } catch (JSONException invalid) { stop(); }
    }

    static String merge(String prefix,String next) {
        if (prefix.isEmpty() || next.startsWith(prefix)) return next;
        int n=Math.min(prefix.length(),next.length());
        if (n<3) return prefix+next;
        // A continuation can repeat the end of a long reply. Reuse matched
        // prefixes instead of comparing the same characters at every offset.
        int[] failure=new int[n];
        for (int i=1,matched=0;i<n;i++) {
            char c=next.charAt(i);
            while (matched>0 && next.charAt(matched)!=c) matched=failure[matched-1];
            if (next.charAt(matched)==c) matched++;
            failure[i]=matched;
        }
        int matched=0;
        for (int i=prefix.length()-n;i<prefix.length();i++) {
            char c=prefix.charAt(i);
            while (matched>0 && next.charAt(matched)!=c) matched=failure[matched-1];
            if (next.charAt(matched)==c) matched++;
        }
        return prefix+(matched<3 ? next : next.substring(matched));
    }
}
