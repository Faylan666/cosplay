package com.cos.common;

import android.content.SharedPreferences;
import java.io.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Publish all restored archives together, under fresh IDs, after the last authentication tag. */
final class ArchiveSet {
    final String app, listKey;
    private final SharedPreferences prefs;
    private final ChatStore store;
    private final boolean group;

    ArchiveSet(String app, SharedPreferences prefs, ChatStore store) {
        this.app = app;
        group = "coss".equals(app);
        listKey = group ? "archives" : "slots";
        this.prefs = prefs;
        this.store = store;
    }

    EncryptedArchive export(OutputStream out, char[] password, JSONArray entries, ArchiveFiles.Progress progress) throws Exception {
        return EncryptedArchive.write(out,app,password,entries.length(),(i,sink) -> {
            progress.update(i);
            JSONObject entry = entries.getJSONObject(i);
            String id = ChatApi.string(entry, "id");
            if (id.isEmpty()) id = (group ? "a" : "slot") + i;
            JSONObject meta = ArchiveBackup.metadata(app,entry,prefs,id);
            ArchiveBackup.validate(meta,app);
            store.export(id,meta,sink,true,n -> progress.update(i));
        });
    }

    static final class Preview {
        int count, roles;
        long messages, diaries, plots;
        byte[] digest;
        private EncryptedArchive opened;
        final StringBuilder names = new StringBuilder();
        void include(JSONObject file) throws JSONException {
            count++;
            int n = file.getJSONArray("messages").length();
            int d = file.getJSONArray("diaries").length();
            int r = file.has("roles") ? file.getJSONArray("roles").length() : 1;
            String raw=ChatApi.string(file,"plots");
            if (!raw.isEmpty()) plots+=new JSONObject(raw).getJSONArray("entries").length();
            roles += r;
            messages += n;
            diaries += d;
            if (count<=10) names.append("\n").append(DiaryMemory.excerpt(file.optString("name"),30))
                    .append(" · ").append(r).append(" 角色 / ").append(n).append(" 消息 / ").append(d).append(" 日记");
        }
        String summary() {
            return "已校验 " + count + " 份存档，共 " + roles + " 个角色、" + messages + " 条消息、"
                    + diaries + " 篇日记" + (plots>0?"、"+plots+" 条剧情记录":"") + "。\n" + names + (count>10 ? "\n…" : "")
                    + "\n\n全部创建为新副本，现有存档不变。副本默认关闭事件自动召回，需要时请在「日记 → 记忆 2.0」重新开启。"
                    + (plots>0?"恢复的剧情簿只在本机可见，核对后可在剧情簿开启带入聊天与日记。":"");
        }
    }

    final class Pending {
        private final SharedPreferences.Editor editor = prefs.edit();
        private final List<String> tokens = new ArrayList<>();
        private final JSONArray added = new JSONArray();
        private boolean complete, published;

        private void add(JSONObject file, ArchiveFiles.Progress progress) throws Exception {
            JSONArray lines = file.getJSONArray("messages");
            String token = null;
            if (lines.length() >= ChatStore.THRESHOLD) {
                token = store.stage(lines,progress);
                tokens.add(token);
            }
            String id = (group ? "a" : "s") + UUID.randomUUID();
            ArchiveBackup.restore(file,id,editor,token);
            String name = ChatApi.string(file,"name");
            JSONObject row = new JSONObject().put("id",id).put("name",group ? name+"（导入）" : name);
            if (!group) {
                String label = ChatApi.string(file,"label");
                row.put("label",(label.isEmpty() ? name : label)+"（导入）")
                        .put("persona",ChatApi.string(file,"persona")).put("firstMes",ChatApi.string(file,"firstMes"));
            }
            added.put(row);
        }

        void discard() {
            if (!published) for (String token : tokens) store.discard(token);
            tokens.clear();
        }

        void publish() throws Exception {
            if (!complete || published) throw new IOException("尚未完成校验或已经恢复");
            JSONArray entries = new JSONArray(prefs.getString(listKey,"[]"));
            for (int i=0;i<added.length();i++) entries.put(added.getJSONObject(i));
            // SharedPreferences updates its in-memory view even on disk failure.
            // Do not delete any referenced SQLite pages after commit is attempted.
            published = true;
            if (!editor.putString(listKey,entries.toString()).commit())
                throw new IOException("存储空间不足，存档副本可能未写入，请检查可用空间");
        }
    }

    Preview inspect(InputStream input, char[] password, ArchiveFiles.Progress progress) throws Exception {
        return scan(input,password,null,null,progress);
    }

    void verify(InputStream input, EncryptedArchive written, int count, ArchiveFiles.Progress progress) throws Exception {
        if (scan(input,null,written,null,progress).count!=count) throw new IOException("校验失败");
    }

    Pending stage(InputStream input, Preview preview, ArchiveFiles.Progress progress) throws Exception {
        Pending pending = new Pending();
        try {
            Preview current = scan(input,null,preview.opened,pending,progress);
            if (!MessageDigest.isEqual(current.digest,preview.digest)) throw new IOException("备份文件已变化，请重新预览");
            pending.complete = true;
            return pending;
        } finally {
            if (!pending.complete) pending.discard();
        }
    }

    private Preview scan(InputStream input, char[] password, EncryptedArchive opened, Pending pending, ArchiveFiles.Progress progress) throws Exception {
        if (input == null) throw new IOException("无法打开备份");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        Preview result = new Preview();
        result.opened = EncryptedArchive.read(new DigestInputStream(new BufferedInputStream(input),digest),app,password,opened,(i,in) -> {
            progress.update(i);
            JSONObject file = ArchiveTransfer.decode(in,app,n -> progress.update(i));
            result.include(file);
            if (pending != null) pending.add(file,n -> progress.update(i));
        });
        result.digest = digest.digest();
        return result;
    }
}
