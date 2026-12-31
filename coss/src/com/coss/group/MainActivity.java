package com.coss.group;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import static com.cos.common.ContextFilter.*;
import com.cos.common.ApiVault;
import com.cos.common.SecureBackup;
import com.cos.common.ArchiveBackup;
import com.cos.common.ChatStore;
import com.cos.common.PagedChat;
import com.cos.common.ArchiveTransfer;
import com.cos.common.ArchiveRecovery;
import com.cos.common.ArchiveSearch;
import com.cos.common.CardFiles;
import com.cos.common.ChatApi;
import com.cos.common.ChatTuning;
import com.cos.common.ChatOptions;
import com.cos.common.ChatFlow;
import com.cos.common.FocusBar;
import com.cos.common.TurnDraft;
import com.cos.common.PlotBranch;
import com.cos.common.PlotStore;
import com.cos.common.PlotDialogs;
import com.cos.common.PlotDiary;
import com.cos.common.PromptBudget;
import com.cos.common.SceneAccess;
import com.cos.common.StoryBook;
import com.cos.common.StoryBar;
import com.cos.common.EventMemory;
import com.cos.common.EventDialogs;
import com.cos.common.StoryDay;
import com.cos.common.StoryRecall;
import com.cos.common.StoryDialogs;
import com.cos.common.DiarySource;
import com.cos.common.DiaryBatch;
import com.cos.common.DiaryWriter;
import com.cos.common.ChatControls;
import com.cos.common.ChatNavigator;
import com.cos.common.ChatPrivacy;
import com.cos.common.ChatAppearance;
import com.cos.common.GlassTheme;
import com.cos.common.GlassSettings;
import com.cos.common.ReplyChoices;
import com.cos.common.ReplyStyle;
import com.cos.common.ReplyQuality;
import com.cos.common.ReplyReview;
import com.cos.common.RoleState;
import com.cos.common.RoleDialog;
import com.cos.common.GroupRelations;
import com.cos.common.ChatDraft;
import com.cos.common.ChatPerspective;
import com.cos.common.DiaryMemory;
import com.cos.common.DiaryMood;
import com.cos.common.DiaryBrowser;
import com.cos.common.DiaryPrompt;
import com.cos.common.DiaryReply;
import com.cos.common.DiaryText;
import com.cos.common.DiaryTimestamp;
import com.cos.common.TextFiles;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * coss —— 多角色群聊。
 *
 * 同一份聊天记录里多个角色同时在场：
 *   1. 台前模式：一次请求让模型按「谁最该接话」输出多个角色的发言
 *   2. 逐轮模式：轮流把每个人单独叫起来说一句
 */
public class MainActivity extends Activity {
    private GlassTheme glass;
    private ChatAppearance appearance;
    private ChatNavigator navigator;
    private ReplyReview review;
    private ChatPrivacy privacy;
    private ArchiveRecovery recovery;
    private ChatStore chatStore;

    // ---- 配色：浅色 / 深色两套，由 applyTheme() 在 onCreate 里赋值 ----
    static final int THEME_LIGHT = 0;
    static final int THEME_DARK  = 1;

    /** 角色默认色（与主题无关，用于 Role.from 这种静态解析）。 */
    static final int ROLE_DEFAULT_COLOR = 0xFF6B7FB8;

    int C_PRIMARY, C_PRIM_DARK, C_TEXT_MAIN, C_TEXT_SUB,
        C_BORDER, C_BG_PAGE, C_BG_CARD, C_NARRATOR, C_INPUT_BG, C_HINT;

    private void applyTheme() {
        glass = new GlassTheme(this, prefs, true);
        privacy.theme(glass);
        if (glass.active()) {
            C_PRIMARY = C_PRIM_DARK = glass.accent;
            C_TEXT_MAIN = glass.ink;
            C_TEXT_SUB = C_HINT = glass.muted;
            C_BG_CARD = glass.card;
            C_INPUT_BG = glass.field;
            C_BG_PAGE = C_BORDER = glass.page;
            C_NARRATOR = glass.muted;
            return;
        }
        if (isDarkMode()) {
            C_PRIMARY   = 0xFF8C9FD8;
            C_PRIM_DARK = 0xFFB0C0EA;
            C_TEXT_MAIN = 0xFFE6E8EE;
            C_TEXT_SUB  = 0xFF9298A6;
            C_BORDER    = 0xFF343941;
            C_BG_PAGE   = 0xFF14161B;
            C_BG_CARD   = 0xFF1E2128;
            C_NARRATOR  = 0xFF9AA0AE;
            C_INPUT_BG  = 0xFF2A2E36;
            C_HINT      = 0xFF6A707C;
        } else {
            C_PRIMARY   = 0xFF6B7FB8;
            C_PRIM_DARK = 0xFF48578A;
            C_TEXT_MAIN = 0xFF23262E;
            C_TEXT_SUB  = 0xFF7C8290;
            C_BORDER    = 0xFFE3E6EE;
            C_BG_PAGE   = 0xFFF8F9FC;
            C_BG_CARD   = 0xFFFFFFFF;
            C_NARRATOR  = 0xFF8A8F9C;
            C_INPUT_BG  = 0xFFF1F3F8;
            C_HINT      = 0xFFB9BFCC;
        }
    }

    private boolean isDarkMode() { return prefs.getBoolean("darkMode", false); }

    /** 深色模式下用户气泡用深色字，避免白字浅底。 */
    private int bubbleTextColor(boolean mine) {
        if (mine) return isDarkMode() ? 0xFF14161B : android.graphics.Color.WHITE;
        return C_TEXT_MAIN;
    }

    /** 对话框也跟随主题。 */
    private AlertDialog.Builder newDialog() {
        int theme = isDarkMode()
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
        return privacy.dialog(theme);
    }

    static final String DEF_BASE  = "https://api.deepseek.com/v1";
    static final String DEF_MODEL = "deepseek-chat";

    /** 每个角色一个颜色，按入场顺序取。 */
    static final int[] ROLE_COLORS = {
            0xFF6B7FB8, 0xFFB87A6B, 0xFF6BA88C, 0xFF9B6BB8,
            0xFFB8A56B, 0xFF6B9EB8, 0xFFB86B96, 0xFF7AB86B
    };

    private static final int REQ_PICK_CARD = 2001;
    private static final int REQ_PICK_SCENE = 2002;
    private static final int REQ_PICK_DIARY = 2003;
    private static final int REQ_EXPORT_DIARY = 2004;
    private static final int REQ_EXPORT_ARCHIVE = 2005;
    private static final int REQ_EXPORT_COMPRESSED = 2007;
    private static final int REQ_IMPORT_ARCHIVE = 2006;

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // 群成员
    private final List<Role> cast = new ArrayList<>();
    // 聊天记录：{"role":"user"|"assistant"|"narrator","name":"","content":""}
    /** 每次请求只带最近这么多条历史（存档仍保存全量）。 */
    private int historyWindow() { return new ChatTuning(prefs).window(); }

    private final List<JSONObject> log = new PagedChat();

    private LinearLayout msgContainer;
    private ScrollView scroll;
    private EditText input;
    private ImageButton sendBtn;
    private TextView titleView;
    private TextView castBar;
    private View typingRow;
    private View previewRow;
    private View retryRow;

    private ChatApi.Request chatRequest;
    private ChatFlow activeFlow;
    private ChatApi.Request diaryRequest;
    private String diaryTarget;
    /** 设置框里的场景输入框（导入后回填用） */
    /** 待导入的分层：world / scene。 */
    private String pendingLayer = "scene";
    private String pendingDocumentId;
    private int pendingDocumentRequest;
    /** 导入目标存档；-1 表示当前存档。 */
    /** 导入后要回填的输入框。 */
    private boolean sending = false;
    /** 请求/界面代次。切换、删除存档或中断后，旧回调不再落库或刷新界面。 */
    private int requestGeneration = 0;

    private boolean roundRobin = true;      // true=逐轮模式，false=台前模式
    private int     roundCursor = 0;
    private int     roundOrderRevision;
    private Role queuedSpeaker;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        privacy = new ChatPrivacy(this, b);
        prefs = getSharedPreferences("coss", MODE_PRIVATE);
        recovery = new ArchiveRecovery(this, "coss", this::newDialog);
        chatStore = new ChatStore(this, prefs, "log_",
                (id, raw, task) -> {
                    ArchiveRecovery.Source source = recoverySource(id);
                    recovery.migration(id, () -> raw.equals(prefs.getString("log_" + id, null))
                            ? source.capture() : null, task);
                });
        applyTheme();
        loadArchives();
        migrateLayersScoped();
        migrateMe();
        loadCast();
        loadLog();

        roundRobin = prefs.getBoolean("roundRobin", true);
        buildUi(b);
        privacy.attach();
        loadDraft();
        if (b != null) {
            pendingDocumentId = b.getString("documentId");
            pendingDocumentRequest = b.getInt("documentRequest");
            pendingLayer = b.getString("documentLayer", "scene");
            if (input.length() == 0 && archName().equals(b.getString("draftId"))) {
                input.setText(b.getString("draft", ""));
                input.setSelection(input.length());
            }
        }
        renderLog();
        if (b == null && getKey().isEmpty()) {
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showSettings();
            });
        } else if (b == null) {
            encrypted().remind(this::showArchiveBackup);
        }
    }

    // ================= 数据 =================

    static class Role {
        String name = "";
        String persona = "";
        int color;
        /** 未读入回忆前该角色积累的对话条数，用于判断要不要写日记。 */
        int sinceDiary = 0;
        boolean muted, away;
        String uid = java.util.UUID.randomUUID().toString();
        JSONObject relation = new JSONObject();
        JSONObject profile() { return RoleState.profile(relation,persona); }

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("name", name);
                o.put("persona", persona);
                o.put("color", color);
                o.put("sinceDiary", sinceDiary);
                o.put("uid", uid);
                if (away) o.put("away", true);
                if (muted) o.put("muted", true);
                if (relation.length() > 0) o.put("relation", relation);
                return o;
            } catch (Exception e) { return new JSONObject(); }
        }

        static Role from(JSONObject o) {
            Role r = new Role();
            r.name = o.optString("name", "");
            r.persona = o.optString("persona", "");
            r.color = o.optInt("color", ROLE_DEFAULT_COLOR);
            r.sinceDiary = o.optInt("sinceDiary", 0);
            r.muted = o.optBoolean("muted");
            r.away = o.optBoolean("away");
            if (!ChatApi.string(o, "uid").isEmpty()) r.uid = o.optString("uid");
            if (o.optJSONObject("relation") != null) r.relation = o.optJSONObject("relation");
            return r;
        }
    }

    /** 一条日记。字段对齐原版导出格式。 */
    static class Diary implements DiaryMemory.Entry {
        String storyDay = "";
        String moodHistory = "";
        String fullMood() { return moodHistory.isEmpty() ? mood : moodHistory; }

        JSONArray sources;
        int memoryMode = DiaryMemory.RECENT;

        @Override public int memoryMode() { return memoryMode; }

        String ownerId = "";
        String role = "";       // 谁写的
        String date = "";       // yyyy-MM-dd
        String time = "";       // HH:mm:ss
        String content = "";    // 正文
        String mood = "";       // 情绪

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("role", role);
                if (!ownerId.isEmpty()) o.put("ownerId", ownerId);
                o.put("date", date);
                if (!storyDay.isEmpty()) o.put("storyDay",storyDay);
                o.put("time", time);
                o.put("content", content);
                o.put("mood", mood);
                if (!moodHistory.isEmpty()) o.put("moodHistory", moodHistory);
                if (sources != null) o.put("sources", sources);
                if (memoryMode != DiaryMemory.RECENT) o.put("memoryMode", memoryMode);
                return o;
            } catch (Exception e) { return new JSONObject(); }
        }

        static Diary from(JSONObject o) {
            Diary d = new Diary();
            d.moodHistory = ChatApi.string(o, "moodHistory");
            d.storyDay = StoryDay.normalize(ChatApi.string(o,"storyDay"));
            d.role = o.optString("role", "");
            d.ownerId = ChatApi.string(o, "ownerId");
            d.date = o.optString("date", "");
            d.time = o.optString("time", "");
            d.content = o.optString("content", "");
            d.mood = o.optString("mood", "");
            d.sources = o.optJSONArray("sources");
            d.memoryMode = DiaryMemory.normalize(o.optInt("memoryMode"));
            return d;
        }
    }

    // ---- 存档：每个存档有自己的一套成员 / 聊天记录 / 日记 ----

    private JSONArray archives = new JSONArray();
    private int       activeArch = 0;
    private static final String DEF_ARCH = "a0";

    private void loadArchives() {
        try {
            String s = prefs.getString("archives", "");
            if (!TextUtils.isEmpty(s)) archives = new JSONArray(s);
        } catch (Exception e) { archives = new JSONArray(); }
        activeArch = prefs.getInt("activeArch", 0);

        if (archives.length() == 0) {
            JSONObject a = new JSONObject();
            try {
                a.put("id", DEF_ARCH);
                a.put("name", "\u9ed8\u8ba4\u5b58\u6863");
            } catch (Exception ignored) { }
            archives.put(a);
            activeArch = 0;
            SharedPreferences.Editor edit = prefs.edit()
                    .putString("archives", archives.toString()).putInt("activeArch", activeArch);
            for (String k : new String[]{"cast", "log", "diaries"}) {
                String v = prefs.getString(k, "");
                if (TextUtils.isEmpty(v)) continue;
                String nk = k.equals("diaries") ? "diary_" + DEF_ARCH : k + "_" + DEF_ARCH;
                if (!prefs.contains(nk)) edit.putString(nk, v).remove(k);
            }
            edit.apply();
        }
        if (activeArch < 0 || activeArch >= archives.length()) activeArch = 0;
    }

    private void persistArchives() {
        prefs.edit().putString("archives", archives.toString())
                    .putInt("activeArch", activeArch).apply();
    }

    private String archName() { return archId(activeArch); }

    /** 把旧全局 world/scene 复制到所有存档；全局键保留作备份。 */
    private void migrateLayersScoped() {
        if (prefs.getBoolean("layersScopedV2", false)) return;
        String gw = prefs.getString("world", "");
        String gs = prefs.getString("scene", "");
        android.content.SharedPreferences.Editor ed = prefs.edit();
        int n = archives.length();
        for (int i = 0; i < n; i++) {
            String aid = archId(i);
            if (!TextUtils.isEmpty(gw) && TextUtils.isEmpty(prefs.getString("world_" + aid, ""))) {
                ed.putString("world_" + aid, gw);
            }
            if (!TextUtils.isEmpty(gs) && TextUtils.isEmpty(prefs.getString("scene_" + aid, ""))) {
                ed.putString("scene_" + aid, gs);
            }
        }
        // 保留备份，不静默删除
        ed.putString("legacy_world", gw);
        ed.putString("legacy_scene", gs);
        ed.putBoolean("layersScopedV2", true).apply();
    }

    private String archId(int i) {
        if (i < 0 || i >= archives.length()) return DEF_ARCH;
        JSONObject o = archives.optJSONObject(i);
        String id = o == null ? "" : o.optString("id", "");
        return TextUtils.isEmpty(id) ? ("a" + i) : id;
    }

    private String archTitle(int i) {
        JSONObject o = (i < 0 || i >= archives.length()) ? null : archives.optJSONObject(i);
        String n = o == null ? "" : o.optString("name", "");
        return TextUtils.isEmpty(n) ? ("\u5b58\u6863 " + (i + 1)) : n;
    }

    private int archCount(int i) {
        try {
            if (chatStore != null) return chatStore.count(archId(i));
            String s = prefs.getString("log_" + archId(i), "");
            if (TextUtils.isEmpty(s)) return 0;
            return new JSONArray(s).length();
        } catch (Exception e) { return 0; }
    }

    private void switchArchive(int idx) {
        if (idx == activeArch || idx < 0 || idx >= archives.length()) return;
        saveDraft();
        cancelChat();
        saveCast();
        activeArch = idx;
        persistArchives();
        roundCursor = 0;
        loadCast(); loadLog();
        loadDraft();
        refreshCastBar();
        renderLog();
        toast("\u5df2\u5207\u6362\u5230\u300c" + archTitle(activeArch) + "\u300d");
    }

    private String newArchiveId() {
        return "a" + java.util.UUID.randomUUID().toString();
    }

    private boolean archiveIdUsed(String id) {
        for (int i = 0; i < archives.length(); i++) {
            if (id.equals(archId(i))) return true;
        }
        return false;
    }

    private void addArchive(String name) {
        // 新建存档会切走 activeArch：在途回复若不在这里失效，回调会通过
        // generation 校验并把内容写进新存档（串档）。这里必须和 switchArchive 一样收口。
        saveDraft();
        cancelChat();
        queuedSpeaker = null;
        saveCast();
        JSONObject a = new JSONObject();
        try {
            a.put("id", newArchiveId());
            a.put("name", name == null ? "" : name);
        } catch (Exception ignored) { }
        archives.put(a);
        activeArch = archives.length() - 1;
        persistArchives();
        cast.clear(); log.clear();
        roundCursor = 0;
        saveCast(); saveLog();
        loadDraft();
        refreshCastBar();
        renderLog();
        toast("\u5df2\u65b0\u5efa\u5b58\u6863");
    }

    private void deleteArchive(int idx) {
        if (idx < 0 || idx >= archives.length()) return;
        if (archives.length() <= 1) { toast("\u81f3\u5c11\u4fdd\u7559\u4e00\u4e2a\u5b58\u6863"); return; }
        String id = archId(idx);
        if (recovery != null) recovery.forget(id);
        if (appearance != null) appearance.delete(id);
        cancelDiary(id);
        boolean removingCurrent = idx == activeArch;
        if (removingCurrent) cancelChat();
        android.content.SharedPreferences.Editor ed = prefs.edit()
                .remove("cast_" + id).remove("log_" + id).remove("diary_" + id)
                .remove(EventMemory.key(id)).remove("memories_" + id).remove("timeline_" + id).remove("diaryStyles_" + id)
                .remove("world_" + id).remove("scene_" + id)
                .remove("me_name_" + id).remove("me_persona_" + id)
                .remove(ChatDraft.key(id));
        PlotStore.clear(ed,id);
        removeDiaryAnchors(id, ed);
        archives.remove(idx);
        if (activeArch >= archives.length()) activeArch = archives.length() - 1;
        else if (activeArch > idx) activeArch--;
        ed.putString("archives", archives.toString()).putInt("activeArch", activeArch);
        if (chatStore != null) chatStore.clear(id, ed); else ed.apply();
        if (removingCurrent) {
            roundCursor = 0;
            loadCast(); loadLog();
            loadDraft();
            renderLog();
        }
        refreshCastBar();
    }

    private void removeDiaryAnchors(String id, SharedPreferences.Editor edit) {
        String prefix = "diaryAnchor_" + id + "_";
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(prefix)) continue;
            boolean otherArchive = false;
            for (int i = 0; i < archives.length(); i++) {
                String other = archId(i);
                if (!id.equals(other) && other.startsWith(id + "_")
                        && key.startsWith("diaryAnchor_" + other + "_")) {
                    otherArchive = true;
                    break;
                }
            }
            if (!otherArchive) edit.remove(key);
        }
    }

    private void showArchiveMenu() {
        final int n = archives.length();
        final String[] items = new String[n + 3];
        for (int i = 0; i < n; i++) {
            items[i] = (i == activeArch ? "\u25cf " : "\u25cb ") + archTitle(i)
                     + "\uff08" + archCount(i) + " \u6761\uff09";
        }
        items[n] = "\uff0b \u65b0\u5efa\u5b58\u6863";
        items[n + 1] = "备份 / 恢复存档";
        items[n + 2] = "复制当前存档";
        newDialog()
                .setNeutralButton("查找存档", (d,w) -> ArchiveSearch.show(this::newDialog,
                        java.util.Arrays.asList(items).subList(0, n), i -> {
                            if (i == activeArch) archiveActions(i); else switchArchive(i);
                        }))
                .setTitle("\u5b58\u6863")
                .setItems(items, (d, which) -> {
                    if (which == n) addArchive("\u5b58\u6863 " + (archives.length() + 1));
                    else if (which == n + 1) showArchiveBackup();
                    else if (which == n + 2) branch(null);
                    else if (which == activeArch) archiveActions(which);
                    else switchArchive(which);
                })
                .setNegativeButton("\u5173\u95ed", null)
                .show();
    }

    private void archiveActions(final int idx) {
        final String[] ops = {
                "\u4e16\u754c\u89c2",
                "\u573a\u666f",
                "\u6210\u5458",
                "\u65e5\u8bb0",
                "\u91cd\u547d\u540d\u5b58\u6863",
                "\u5220\u9664\u6b64\u5b58\u6863"
        };
        newDialog()
                .setTitle(archTitle(idx))
                .setItems(ops, (d, which) -> {
                    if (which == 0)      layerDialog(idx, "world");
                    else if (which == 1) layerDialog(idx, "scene");
                    else if (which == 2) { switchArchive(idx); showCastMenu(); }
                    else if (which == 3) { switchArchive(idx); showDiaryMenu(); }
                    else if (which == 4) renameArchive(idx);
                    else confirmDeleteArchive(idx);
                })
                .setNegativeButton("\u53d6\u6d88", null)
                .show();
    }

    private void renameArchive(final int idx) {
        final EditText et = new EditText(this);
        et.setText(archTitle(idx));
        et.setSelection(et.getText().length());
        newDialog()
                .setTitle("\u91cd\u547d\u540d\u5b58\u6863")
                .setView(et)
                .setNegativeButton("\u53d6\u6d88", null)
                .setPositiveButton("\u4fdd\u5b58", (dd, ww) -> {
                    JSONObject o = archives.optJSONObject(idx);
                    if (o != null) {
                        try { o.put("name", et.getText().toString().trim()); }
                        catch (Exception ignored) { }
                        persistArchives();
                        refreshCastBar();
                    }
                })
                .show();
    }

    private void confirmDeleteArchive(final int idx) {
        newDialog()
                .setTitle("\u5220\u9664\u300c" + archTitle(idx) + "\u300d\uff1f")
                .setMessage("存档内的资料、图片与本机备份将一并删除。已导出文件不受影响。")
                .setNegativeButton("\u53d6\u6d88", null)
                .setPositiveButton("\u5220\u9664", (dd, ww) -> deleteArchive(idx))
                .show();
    }

    /** 对某个存档的某一层做\u67e5\u770b / \u5bfc\u5165 / \u6e05\u9664。 */
    private void layerDialog(final int idx, final String layer) {
        final boolean isWorld = "world".equals(layer);
        final String title = isWorld ? "\u4e16\u754c\u89c2" : "\u573a\u666f";
        final String aid = archId(idx);
        String cur = prefs.getString((isWorld ? "world_" : "scene_") + aid, "");
        String head = TextUtils.isEmpty(cur) ? "\u5f53\u524d\u672a\u5bfc\u5165" : "\u5f53\u524d " + cur.length() + " \u5b57";
        newDialog()
                .setTitle(archTitle(idx) + " \u00b7 " + title)
                .setMessage(head)
                .setNeutralButton("\u6e05\u9664", (d, w) -> {
                    prefs.edit().remove((isWorld ? "world_" : "scene_") + aid).apply();
                    if (idx == activeArch) { }
                    toast("\u5df2\u6e05\u9664" + title);
                })
                .setNegativeButton("\u67e5\u770b", (d, w) -> {
                    String v = prefs.getString((isWorld ? "world_" : "scene_") + aid, "");
                    if (TextUtils.isEmpty(v)) { toast("\u6ca1\u6709\u5185\u5bb9"); return; }
                    newDialog()
                            .setTitle(title)
                            .setMessage(v)
                            .setPositiveButton("\u5173\u95ed", null)
                            .show();
                })
                .setPositiveButton("\u5bfc\u5165\u6587\u4ef6", (d, w) -> {
                    pickLayerFile(layer, aid);
                })
                .show();
    }

    // ---- 「我」：玩家身份卡，只提供背景，永不发言 ----
    // 「我」跟存档走：me_name_<archId> / me_persona_<archId>
    private String myName()    { return myName(activeArch); }
    private String myPersona() { return myPersona(activeArch); }
    private String myName(int idx)    { return prefs.getString("me_name_"    + archId(idx), ""); }
    private String myPersona(int idx) { return prefs.getString("me_persona_" + archId(idx), ""); }

    /** 把旧全局 me_name/me_persona 复制到所有存档。 */
    private void migrateMe() {
        if (prefs.getBoolean("meScopeV2", false)) return;
        String gn = prefs.getString("me_name", "");
        String gp = prefs.getString("me_persona", "");
        if (!TextUtils.isEmpty(gn) || !TextUtils.isEmpty(gp)) {
            android.content.SharedPreferences.Editor ed = prefs.edit();
            for (int i = 0; i < archives.length(); i++) {
                String aid = archId(i);
                if (!TextUtils.isEmpty(gn) && prefs.getString("me_name_" + aid, "").isEmpty())
                    ed.putString("me_name_" + aid, gn);
                if (!TextUtils.isEmpty(gp) && prefs.getString("me_persona_" + aid, "").isEmpty())
                    ed.putString("me_persona_" + aid, gp);
            }
            ed.putString("legacy_me_name", gn);
            ed.putString("legacy_me_persona", gp);
            ed.apply();
        }
        prefs.edit().putBoolean("meScopeV2", true).apply();
    }

    /** 是否已设置过「我」。 */
    private boolean hasMe() { return hasMe(activeArch); }
    private boolean hasMe(int idx) {
        return !TextUtils.isEmpty(myName(idx)) || !TextUtils.isEmpty(myPersona(idx));
    }

    /**
     * 「我」的背景块，塞进每次请求的 system。
     * 强调对方不要替「我」说话。
     */
    private String buildMeBlock() { return buildMeBlock(activeArch); }
    private String buildMeBlock(int idx) { return buildMeBlock(idx, myPersona(idx)); }
    private String buildMeBlock(int idx, String identity) {
        if (!hasMe(idx)) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("\u3010\u73a9\u5bb6\uff08\u804a\u5929\u5bf9\u9762\u7684\u4eba\uff09\u3011\n");
        if (!TextUtils.isEmpty(myName(idx))) sb.append("\u540d\u5b57\uff1a").append(myName(idx)).append("\n");
        if (!TextUtils.isEmpty(identity)) sb.append(identity).append("\n");
        sb.append("\u4ee5\u4e0a\u662f\u73a9\u5bb6\u7684\u8eab\u4efd\uff0c\u4ec5\u4f9b\u4f60\u7406\u89e3\u5bf9\u65b9\u662f\u8c01\u3002\n");
        sb.append("\u4f60\u4e0d\u662f\u4ed6/\u5979\uff0c\u4e0d\u8981\u66ff\u4ed6/\u5979\u8bf4\u8bdd\u3001\u4e0d\u8981\u4ee3\u4ed6/\u5979\u884c\u52a8\u3001\u4e0d\u8981\u4ee3\u5199\u4ed6/\u5979\u7684\u53f0\u8bcd\u3002\n\n");
        return sb.toString();
    }

    private void showMeDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        TextView l1 = new TextView(this);
        l1.setText("\u4f60\u7684\u540d\u5b57");
        l1.setTextSize(13);
        l1.setTextColor(C_TEXT_SUB);
        box.addView(l1);

        final EditText nameEt = new EditText(this);
        nameEt.setText(myName());
        nameEt.setHint("\u4f8b\u5982\uff1a\u535a\u58eb");
        nameEt.setBackground(round(C_INPUT_BG, dp(10), 0));
        nameEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(nameEt);

        TextView l2 = new TextView(this);
        l2.setText("\u4f60\u662f\u8c01\uff08\u7b80\u77ed\u63cf\u8ff0\uff0c\u7ed9\u89d2\u8272\u770b\u7684\uff09");
        l2.setTextSize(13);
        l2.setTextColor(C_TEXT_SUB);
        l2.setPadding(0, dp(10), 0, 0);
        box.addView(l2);

        final EditText perEt = new EditText(this);
        perEt.setText(myPersona());
        perEt.setHint("\u4f8b\u5982\uff1a\u7f57\u5fb7\u5c9b\u7684\u6218\u672f\u6307\u6325\u5b98\uff0c\u5931\u53bb\u4e86\u90e8\u5206\u8bb0\u5fc6\u3002\u8239\u4e0a\u7684\u4eba\u90fd\u53eb\u4f60\u535a\u58eb\u3002");
        perEt.setMinLines(5);
        perEt.setGravity(Gravity.TOP);
        perEt.setBackground(round(C_INPUT_BG, dp(10), 0));
        perEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(perEt);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        newDialog()
                .setTitle("\u6211\u662f\u8c01")
                .setView(sv)
                .setNegativeButton("\u53d6\u6d88", null)
                .setNeutralButton("\u6e05\u9664", (d, w) -> {
                    prefs.edit().remove("me_name_" + archName())
                            .remove("me_persona_" + archName()).apply();
                    refreshCastBar();
                    toast("\u5df2\u6e05\u9664\u300c\u6211\u300d");
                })
                .setPositiveButton("\u4fdd\u5b58", (d, w) -> {
                    prefs.edit()
                            .putString("me_name_" + archName(), nameEt.getText().toString().trim())
                            .putString("me_persona_" + archName(), perEt.getText().toString().trim())
                            .apply();
                    refreshCastBar();
                    toast("\u5df2\u4fdd\u5b58\uff08\u300c\u6211\u300d\u4e0d\u4f1a\u81ea\u5df1\u53d1\u8a00\uff09");
                })
                .show();
    }

    private void loadCast() {
        queuedSpeaker = null;
        cast.clear();
        cast.addAll(readCast(archName()));
        // Persist generated IDs for old members before any audience is recorded.
        if (!cast.isEmpty()) saveCast();
    }

    private List<Role> readCast(String aid) {
        List<Role> roles = new ArrayList<>();
        try {
            JSONArray entries = new JSONArray(prefs.getString("cast_" + aid, "[]"));
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.optJSONObject(i);
                if (entry != null) roles.add(Role.from(entry));
            }
        } catch (Exception ignored) { }
        return roles;
    }

    private void saveCast() {
        try {
            JSONArray arr = new JSONArray();
            for (Role r : cast) arr.put(r.toJson());
            prefs.edit().putString("cast_" + archName(), arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void loadLog() {
        if (chatStore != null) {
            try { chatStore.load(archName(), log); }
            catch (Exception error) { toast("聊天读取失败，已阻止覆盖原记录，请从备份恢复"); }
            return;
        }
        log.clear();
        try {
            String s = prefs.getString("log_" + archName(), "");
            if (TextUtils.isEmpty(s)) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject entry = arr.optJSONObject(i);
                if (entry != null) log.add(entry);
            }
        } catch (Exception ignored) { }
    }

    private void saveLog() { saveLog(false); }

    private void saveLog(boolean tail) {
        refreshClock();
        try {
            if (chatStore != null) chatStore.save(archName(), log, tail);
            else prefs.edit().putString("log_" + archName(), new JSONArray(log).toString()).apply();
        } catch (Exception error) {
            toast("聊天未能保存，请检查可用空间后重试");
        }
    }

    // ---- 日记（记忆） ----

    private List<Diary> selectedDiaries(Role author, int archive, boolean shared) {
        int limit = prefs.getInt("memoryCount", 5);
        if (limit <= 0) return new ArrayList<>();
        List<Diary> entries = readDiaries(archId(archive));
        if (entries.isEmpty()) return entries;
        List<JSONObject> publicLog = shared ? SceneAccess.view(log, presentIds(), "", true) : null;
        StoryDay.Clock publicClock = shared ? new StoryDay.Clock(log,presentIds(),"",
                chatStore.story(archId(archive)).dateTimeline()) : null;
        PlotDiary plot = new PlotDiary(prefs,archId(archive),log,author.uid);
        return DiaryMemory.select(entries, limit, diary -> {
            // An old name alone cannot establish ownership after deletion and re-use.
            if (diary.ownerId.isEmpty() || !author.uid.equals(diary.ownerId)) return false;
            if (!shared) return plot.recall(diary.sources);
            if (PlotDiary.linked(diary.sources)) return false;
            try {
                if (DiarySource.resolve(publicLog, diary.sources, author.name, true, author.uid).length()==0) return false;
                // A public passage may inherit its day from an older, restricted conversation.
                if (!diary.storyDay.isEmpty()) for (int i=0;i<diary.sources.length();i++) {
                    int from=diary.sources.getJSONObject(i).getInt("from");
                    if (!diary.storyDay.equals(publicClock.row(from))) return false;
                }
                return true;
            } catch (org.json.JSONException invalid) { return false; }
        });
    }

    private void showMemoryPreview() {
        if (cast.isEmpty()) { toast("先添加角色"); return; }
        String[] names = new String[cast.size()];
        for (int i = 0; i < names.length; i++) names[i] = cast.get(i).name;
        newDialog().setTitle("查看谁的记忆？")
                .setItems(names, (dialog, which) -> {
                    List<Diary> selected = selectedDiaries(cast.get(which), activeArch, false);
                    List<JSONObject> shared = SceneAccess.recent(log, presentIds(), "", log.size(), promptWindow());
                    StringBuilder preview = new StringBuilder(chatStore.story(archName()).datedContext(shared,false,log,log.size(),presentIds(),""));
                    if (prefs.getBoolean(EventMemory.key(archName()), false))
                        preview.append("记忆 2.0 已开启。请在「日记 → 记忆 2.0」按群聊或私聊范围预览事件。\n");
                    if (prefs.getBoolean(StoryRecall.ENABLED, false)) {
                        preview.append("以下剧情摘录按当前在场成员的共同可见范围预览，发言后会重新选取。\n")
                                .append(StoryRecall.summary(shared, shared.size(), historyWindow()));
                    }
                    preview.append("以下为个人私聊可用日记。群内逐轮只引用来源对在场成员都可见的日记，台前模式不发送个人日记。\n");
                    for (Diary d : selected) {
                        preview.append(diaryLabel(d)).append('\n')
                                .append(DiaryMemory.excerpt(d.content, 600)).append("\n\n");
                    }
                    newDialog().setTitle("「" + names[which] + "」的记忆预览")
                            .setMessage(preview.toString().trim())
                            .setPositiveButton("关闭", null)
                            .show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 把日记整理成可塞进 prompt 的回忆块。 */
    private String buildMemoryBlock(Role r) { return buildMemoryBlock(r, activeArch); }
    private String buildMemoryBlock(Role r, int archive) {
        List<Diary> ds = selectedDiaries(r, archive, privateTarget().isEmpty());
        if (ds.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append("【你的日记摘录（你亲自写下的，也就是你的记忆）】\n");
        for (Diary d : ds) {
            String body = DiaryMemory.excerpt(d.content, 600);
            sb.append("— ").append(StoryDay.memory(d.storyDay,d.date)).append(" —\n").append(body).append("\n\n");
        }
        sb.append("日记按保存顺序排列，同一件事以后来的明确更正为准。当前情节以最新聊天记录明确的事实为准。")
          .append("若日记里的状态与聊天冲突，以聊天为准。日记里的计划不能当成已经发生。\n\n");
        return sb.toString();
    }

    private List<Diary> readDiaries(String aid) {
        List<Diary> out = new ArrayList<>();
        try {
            String s = prefs.getString("diary_" + aid, "");
            if (TextUtils.isEmpty(s)) return out;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(Diary.from(o));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void writeDiaries(String aid, List<Diary> list) {
        writeDiaries(aid, list, prefs.edit());
    }

    private void writeDiaries(String aid, List<Diary> list, SharedPreferences.Editor edit) {
        JSONArray arr = new JSONArray();
        for (Diary diary : list) arr.put(diary.toJson());
        edit.putString("diary_" + aid, arr.toString()).apply();
    }

    private void append(String who, String name, String content, Role direct) {
        try {
            JSONObject o = new JSONObject();
            o.put("who", who);        // user / assistant / narrator
            o.put("name", name);
            o.put("content", content);
            JSONArray audience = new JSONArray();
            for (Role r : cast) if (direct == null ? !r.away : r == direct) audience.put(r.uid);
            SceneAccess.stamp(o, audience, direct == null ? "" : direct.uid);
            if (direct == null && audience.length() < cast.size()) o.put("limitedAudience", true);
            if (direct != null) o.put("privateName", direct.name);
            log.add(o);
            saveLog(true);
        } catch (Exception ignored) { }
    }

    private int roleColor(String name) {
        for (Role r : cast) if (r.name.equals(name)) return r.color;
        return C_PRIMARY;
    }

    // ================= UI =================

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private GradientDrawable round(int color, float radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private void buildUi(Bundle state) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG_PAGE);

        // 顶栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(10), dp(8), dp(10));
        bar.setBackgroundColor(C_BG_CARD);

        titleView = new TextView(this);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setTextColor(C_TEXT_MAIN);
        titleView.setTextSize(glass.active() ? 17 : 19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(barBtn("成员", C_PRIMARY, v -> showCastMenu()));
        bar.addView(barBtn("日记", C_PRIMARY, v -> showDiaryMenu()));
        bar.addView(barBtn("存档", C_PRIMARY, v -> showArchiveMenu()));
        bar.addView(barBtn("设置", C_TEXT_SUB, v -> showSettings()));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FocusBar.attach(root,bar,titleView,prefs,C_PRIMARY);

        // 在场角色条
        castBar = new TextView(this);
        castBar.setTextSize(12);
        castBar.setTextColor(C_TEXT_SUB);
        castBar.setPadding(dp(16), dp(4), dp(16), dp(8));
        castBar.setBackgroundColor(C_BG_CARD);
        castBar.setSingleLine(true);
        castBar.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(castBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refreshCastBar();

        storyBar = new StoryBar(root, prefs, log, this::refreshClock, this::editClock, C_TEXT_SUB);

        View divider = new View(this);
        divider.setBackgroundColor(C_BORDER);
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // 消息区
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        msgContainer = new LinearLayout(this);
        msgContainer.setOrientation(LinearLayout.VERTICAL);
        msgContainer.setPadding(dp(12), dp(12), dp(12), dp(12));
        scroll.addView(msgContainer);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 输入区
        View d2 = new View(this);
        d2.setBackgroundColor(C_BORDER);
        root.addView(d2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout inputBar = new LinearLayout(this);
        inputBar.setOrientation(LinearLayout.HORIZONTAL);
        inputBar.setGravity(Gravity.BOTTOM);
        inputBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        inputBar.setBackgroundColor(C_BG_CARD);

        input = new EditText(this);
        input.setHint("对大家说点什么…（@名字 可点名）");
        input.setHintTextColor(C_HINT);
        input.setTextColor(C_TEXT_MAIN);
        input.setTextSize(15);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(5);
        input.setBackground(round(C_INPUT_BG, dp(18), 0));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMarginEnd(dp(8));
        inputBar.addView(input, ilp);

        sendBtn = new ImageButton(this);
        sendBtn.setBackground(round(C_PRIMARY, dp(20), 0));
        sendBtn.setImageDrawable(new SendIcon(isDarkMode() ? 0xFF14161B : 0xFFFFFFFF));
        sendBtn.setContentDescription("发送消息，长按重试最后一条回复");
        sendBtn.setOnClickListener(v -> {
            if (sending) stopReply();
            else sendReply(false);
        });
        sendBtn.setOnLongClickListener(v -> {
            if (sending) stopReply();
            else sendReply(true);
            return true;
        });
        inputBar.addView(sendBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        root.addView(inputBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        applyWindowChrome();
        appearance = new ChatAppearance(this, state, scroll, inputBar, C_TEXT_MAIN, C_INPUT_BG, () -> {
            if (sending) return;
            boolean retry = retryRow != null;
            renderLog();
            if (retry) offerRetry();
        }, bar, castBar, divider);
        glass.mount(root, bar, castBar, divider, d2, inputBar, input, sendBtn);
        appearance.theme(glass);
        appearance.bubbleDefaults(C_PRIMARY, C_BG_CARD, bubbleTextColor(true), C_NARRATOR);
        navigator = new ChatNavigator(this::newDialog, log, this::saveChanged,
                scroll, inputBar, titleView, C_PRIM_DARK, msgContainer, this::renderPage, () -> sending);
        review = new ReplyReview(this, this::newDialog, prefs, log, DEF_BASE, DEF_MODEL) {
            protected ReplyQuality.Actor actor(JSONObject line) {
                for (Role r : cast) {
                    if (r.away || r.muted) continue;
                    ReplyQuality.Actor match = ReplyQuality.Actor.group(line, r.uid, r.name, r.persona, r.relation.optString("avoid"));
                    if (match != null) return match;
                }
                return null;
            }
            protected String playerName() { return myName(); }
            protected String world() { return getWorld(); }
            protected String scene() { return getScene(); }
            protected boolean blocked(int p) {
                return sending || archName().equals(diaryTarget) || recorded(p);
            }
            protected void saveAndRender(JSONObject message) throws org.json.JSONException {
                saveChanged(message);
                renderLog();
            }
        };
        navigator.setReview(review);
        navigator.setRecord(this::showPlots);
        storyBar.journal(glass,() -> showPlots(null));
        titleView.setOnClickListener(v -> searchChat(false));
        if (glass.active()) titleView.setMinHeight(dp(48));
        titleView.setOnLongClickListener(v -> { searchChat(true); return true; });
    }

    private void searchChat(boolean favoritesOnly) {
        if (sending) { toast("请等回复结束再查找"); return; }
        navigator.search(myName(), "", memberNames(), favoritesOnly);
    }

    /** 状态栏/导航栏跟着主题走。 */
    private void applyWindowChrome() {
        try {
            android.view.Window w = getWindow();
            w.setStatusBarColor(C_BG_CARD);
            w.setNavigationBarColor(isDarkMode() ? C_BG_PAGE : C_BG_CARD);
            w.getDecorView().setSystemUiVisibility(isDarkMode()
                    ? 0 : android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        } catch (Exception ignored) { }
    }

    private TextView barBtn(String label, int color, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(14);
        tv.setPadding(dp(10), dp(8), dp(10), dp(8));
        tv.setOnClickListener(l);
        return tv;
    }

    private void refreshCastBar() {
        refreshClock();
        if (castBar == null) return;
        glass.title(titleView,"coss",archTitle(activeArch));
        if (cast.isEmpty()) {
            castBar.setText("还没有角色 —— 点「成员」添加");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(roundRobin ? "逐轮" : "台前").append(" · 成员：");
        for (int i = 0; i < cast.size(); i++) {
            if (i > 0) sb.append("、");
            Role role = cast.get(i);
            sb.append(role.name);
            if (role.away) sb.append("（离场）");
            else if (role.muted) sb.append("（静音）");
        }
        if (queuedSpeaker != null && cast.contains(queuedSpeaker)) {
            sb.append(" · 下一位：").append(queuedSpeaker.name);
        }
        castBar.setText(sb.toString());
    }

    /** 纸飞机图标。 */
    private static class SendIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        SendIcon(int c) { p.setColor(c); p.setStyle(android.graphics.Paint.Style.FILL); }
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float w = b.width(), h = b.height();
            if (getLevel() == 1) {
                c.drawRect(w * .32f, h * .32f, w * .68f, h * .68f, p);
                return;
            }
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(w * 0.50f, h * 0.22f);
            path.lineTo(w * 0.80f, h * 0.50f);
            path.lineTo(w * 0.50f, h * 0.78f);
            path.lineTo(w * 0.50f, h * 0.55f);
            path.lineTo(w * 0.28f, h * 0.50f);
            path.close();
            c.drawPath(path, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // ================= 渲染 =================

    private String messageWho(JSONObject message) {
        String who = ChatApi.string(message, "who");
        if (!who.isEmpty()) return who;
        return "user".equals(ChatApi.string(message, "role")) ? "user" : "assistant";
    }

    private void removePreview() {
        if (previewRow != null) msgContainer.removeView(previewRow);
        previewRow = null;
    }

    private void renderLog() {
        refreshClock();
        navigator.reset();
        appearance.select(archName());
        choiceRow = null;
        retryRow = null;
        removePreview();
        removeTyping();
        navigator.showLatestPage();
        if (!sending && !generatingChoice && TurnDraft.pending(prefs,archName(),log)) offerRetry();
    }

    private void renderPage(int from, int end) {
        if (log.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText(cast.isEmpty()
                    ? "先点「成员」添加角色，再开始聊天"
                    : "群里有 " + cast.size() + " 个人，说点什么吧");
            tv.setTextColor(C_TEXT_SUB);
            tv.setTextSize(14);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(8), dp(40), dp(8), dp(40));
            msgContainer.addView(tv);
            return;
        }
        java.util.Map<String,String> members=memberNames();
        for (JSONObject o : log.subList(from, end)) {
            bubble(messageWho(o), SceneAccess.label(o,members),
                    o.optString("content", ""), true);
            bindMessage(o);
        }
        if (end == log.size()) {
            showChoices();
            if (retryRow != null) msgContainer.addView(retryRow);
        }
    }

    /** 一条消息。narrator 居中灰字，其余按角色配色。 */
    private View bubble(String who, String name, String content, boolean attach) {
        if ("narrator".equals(who)) {
            TextView tv = new TextView(this);
            appearance.narrator(tv, content, -3);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(20), dp(8), dp(20), dp(8));
            msgContainer.addView(tv);
            if (!attach) scrollToBottom();
            return tv;
        }

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(4), 0, dp(4));

        boolean mine = "user".equals(who);
        if (!TextUtils.isEmpty(name) && (!mine || name.startsWith("私聊 · "))) {
            TextView nm = new TextView(this);
            nm.setText(name);
            nm.setTextSize(12);
            nm.setTextColor(glass.active() ? GlassTheme.blend(roleColor(name),glass.ink,.55f) : roleColor(name));
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            nm.setPadding(dp(4), 0, 0, dp(3));
            wrap.addView(nm);
        }

        TextView body = new TextView(this);
        appearance.bubble(body, content, mine, mine ? 0 : C_BORDER);
        body.setPadding(dp(13), dp(10), dp(13), dp(10));
        body.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.78f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (mine) { lp.gravity = Gravity.END; lp.setMarginStart(dp(40)); }
        else      { lp.gravity = Gravity.START; lp.setMarginEnd(dp(40)); }
        wrap.addView(body, lp);
        wrap.setGravity(mine ? Gravity.END : Gravity.START);

        msgContainer.addView(wrap);
        if (!attach) scrollToBottom();
        return wrap;
    }

    private void scrollToBottom() {
        navigator.scrollToBottom();
    }

    private void showTyping(String who) {
        TextView tv = new TextView(this);
        tv.setText(TextUtils.isEmpty(who) ? "…" : who + " 正在输入…");
        tv.setTextSize(12);
        tv.setTextColor(C_TEXT_SUB);
        tv.setPadding(dp(4), dp(6), dp(4), dp(6));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(2), 0, dp(2));
        row.setTag("typing");
        row.addView(tv);
        msgContainer.addView(row);
        typingRow = row;
        scrollToBottom();
    }

    private void removeTyping() {
        if (typingRow != null && typingRow.getParent() == msgContainer) {
            msgContainer.removeView(typingRow);
        }
        typingRow = null;
    }

    // ================= 配置 =================

    // API 配置是全局的：一份 Key 所有存档共用
    private String getKey()   { return ApiVault.read(prefs, getBase()); }
    private String getBase()  { return prefs.getString("base", DEF_BASE); }
    private String getModel() { return prefs.getString("model", DEF_MODEL); }
    // 世界观和场景都跟着存档走：world_<archId> / scene_<archId>
    private String getWorld() { return getWorld(activeArch); }
    private String getScene() { return getScene(activeArch); }
    private String getWorld(int idx) { return prefs.getString("world_" + archId(idx), ""); }
    private String getScene(int idx) { return prefs.getString("scene_" + archId(idx), ""); }

    // ================= 发送 =================

    private void offerRetry() {
        if (generatingChoice) {
            generatingChoice = false;
            showChoices();
        }
        if (ChatApi.lastUserMessage(log).isEmpty()) return;
        if (retryRow != null) msgContainer.removeView(retryRow);
        android.widget.Button button = new android.widget.Button(this);
        boolean unfinished=TurnDraft.pending(prefs,archName(),log);
        button.setText(unfinished?"查看未完成回复 · 长按丢弃":"重试回复");
        if (unfinished) button.setOnLongClickListener(v -> {
            String archive=archName();
            newDialog().setTitle("丢弃未完成的回复？").setMessage("保留已发送的消息。")
                    .setPositiveButton("丢弃",(d,w) -> {
                        if (!sending && archive.equals(archName())) {
                            TurnDraft.clear(prefs,archive);
                            offerRetry();
                        }
                    }).setNegativeButton("返回",null).show();
            return true;
        });
        button.setOnClickListener(v -> sendReply(true));
        retryRow = button;
        msgContainer.addView(button);
        scrollToBottom();
    }

    private View choiceRow;
    private boolean generatingChoice;

    private void setSending(boolean active) {
        sending = active;
        if (sendBtn != null) {
            sendBtn.setContentDescription(active ? "停止生成" : "发送消息，长按重试最后一条回复");
            sendBtn.setImageLevel(active ? 1 : 0);
            sendBtn.invalidate();
        }
    }

    private void stopReply() {
        TurnDraft.clear(prefs,archName());
        cancelChat();
        renderLog();
        offerRetry();
        toast("已停止，未完成的回复不会保存");
    }

    private void saveChanged(JSONObject message) throws org.json.JSONException {
        chatStore.update(archName(), log, message);
    }

    private void bindMessage(JSONObject message) {
        View row = msgContainer.getChildAt(msgContainer.getChildCount() - 1);
        navigator.bind(row, message, () -> branch(message), value -> {
            if (sending || archName().equals(diaryTarget)) { toast("请等生成结束再编辑"); return; }
            if (!log.contains(message)) { toast("消息已变化"); return; }
            String original = message.optString("content");
            Object previousNote = message.opt("eventNote");
            Object previousOmit = message.opt("eventOmit");
            try {
                if (!original.equals(value)) {
                    message.remove("eventNote");
                    message.remove("eventOmit");
                }
                message.put("content", value);
                saveChanged(message);
                renderLog();
                offerRetry();
            } catch (org.json.JSONException | RuntimeException e) {
                try { message.put("content", original).put("eventNote", previousNote).put("eventOmit", previousOmit); } catch (org.json.JSONException ignored) {}
                toast("修改失败，已保留原文");
            }
        });
        if (!appearance.avatars()) return;
        String who = messageWho(message);
        if ("narrator".equals(who)) return;
        boolean mine = "user".equals(who);
        String name = mine ? myName() : message.optString("name");
        String key = mine ? "player" : null;
        if (!mine) {
            for (Role member : cast) {
                if (ChatAppearance.matches(message, member.uid, member.name)) {
                    key = "member-" + member.uid;
                    name = member.name;
                    break;
                }
            }
        }
        appearance.decorate(msgContainer, row, mine, key, name);
    }

    private boolean recorded(int player) {
        String id = archName();
        for (Role role : cast) {
            if (prefs.getInt("diaryAnchor_" + id + "_" + role.name, 0) > player + 1) return true;
        }
        return false;
    }

    private void showChoices() {
        if (navigator != null && !navigator.showingLatest()) return;
        if (choiceRow != null) msgContainer.removeView(choiceRow);
        choiceRow = null;
        int p = ReplyChoices.player(log);
        if (sending || p < 0 || p + 1 >= log.size() || recorded(p)) return;
        JSONObject user = log.get(p);
        int count = ReplyChoices.count(user);
        int index = ReplyChoices.index(user);
        choiceRow = ChatControls.choices(this, C_PRIMARY, index, count,
                () -> changeChoice((index + count - 1) % count),
                () -> changeChoice((index + 1) % count), () -> changeChoice(-1));
        choiceRow = review.withHint(choiceRow, p, C_TEXT_SUB);
        msgContainer.addView(choiceRow);
    }

    private void saveChoice(int player) {
        if (!PlotStore.afterChoice(prefs,archName(),true,player,log.size()))
            toast("候选已切换，请核对剧情簿和时间线");
        saveLog(true);
    }

    private void changeChoice(int target) {
        if (sending) return;
        int p = ReplyChoices.player(log);
        if (p < 0 || recorded(p)) { toast("这一轮已记入日记"); return; }
        if (archName().equals(diaryTarget)) { toast("正在写日记，请稍后再试"); return; }
        if (target < 0) {
            sendReply(true, true);
        } else if (ReplyChoices.choose(log, target, null)) {
            saveChoice(p);
            renderLog();
        } else toast("候选回复无效");
    }

    private void commitTurn(List<JSONObject> turn) {
        JSONObject source = log.get(ReplyChoices.player(log));
        JSONArray audience = new JSONArray();
        String direct = ChatApi.string(source, "privateTo");
        for (Role member : cast) if (!member.away && (direct.isEmpty() || member.uid.equals(direct))
                && SceneAccess.visible(source, java.util.Collections.singleton(member.uid), direct)) audience.put(member.uid);
        for (JSONObject line : turn) {
            SceneAccess.stamp(line, audience, direct);
            try {
                if (direct.isEmpty() && (source.optBoolean("limitedAudience") || audience.length() < cast.size()))
                    line.put("limitedAudience", true);
                if (source.has("privateName")) line.put("privateName", source.optString("privateName"));
                for (Role member : cast) {
                    if (member.name.equals(line.optString("name"))) {
                        line.put("speakerId", member.uid);
                        break;
                    }
                }
            } catch (org.json.JSONException ignored) { }
        }
        if (generatingChoice) {
            int p = ReplyChoices.player(log);
            if (p < 0 || !ReplyChoices.choose(log, ReplyChoices.count(log.get(p)), turn)) {
                toast("未能保存候选回复");
                return;
            }
            saveChoice(p);
            renderLog();
            return;
        }
        log.addAll(turn);
        saveLog(true);
        if (recovery != null && recovery.dailyEnabled(archName()))
            recovery.afterTurn(archName(), recoverySource(archName()));
        if (navigator.needsRefresh(0)) {
            renderLog();
            return;
        }
        java.util.Map<String,String> members=memberNames();
        for (JSONObject line : turn) {
            bubble(line.optString("who"), SceneAccess.label(line,members), line.optString("content"), true);
            bindMessage(line);
            glass.arrive(msgContainer);
        }
        showChoices();
    }

    private void sendReply(boolean retry) {
        sendReply(retry, false);
    }

    private void privateMessage(Role role) {
        if (sending || role.away || role.muted) { toast("请在回复结束后选择在场且未静音的成员"); return; }
        if (getKey().isEmpty()) { showSettings(); return; }
        EditText field = new EditText(this);
        field.setHint("仅本轮私聊，下一条仍在群里发送");
        newDialog().setTitle("私聊 · " + role.name)
                .setMessage("私聊保存在当前存档，只有该成员的私聊和个人日记能引用。模型服务仍会收到内容。")
                .setView(field).setNegativeButton("取消", null)
                .setPositiveButton("私聊发送", (d, w) -> sendReply(false, false, role, field.getText().toString().trim())).show();
    }

    private void sendReply(boolean retry, boolean alternate) {
        sendReply(retry, alternate, null, null);
    }

    private void sendReply(boolean retry, boolean alternate, Role direct, String privateText) {
        if (sending) { toast("还在回复中…"); return; }
        if (chatStore != null && chatStore.unreadable(archName())) {
            toast("聊天读取失败，请重新打开存档或从备份恢复");
            return;
        }
        int player = ReplyChoices.player(log);
        if (alternate && (player < 0 || ReplyChoices.count(log.get(player)) >= ReplyChoices.LIMIT)) return;
        String text = alternate ? log.get(player).optString("content")
                : retry ? ChatApi.lastUserMessage(log) : direct == null ? input.getText().toString().trim() : privateText;
        if (text.isEmpty()) {
            if (retry) toast("没有可以重试的用户消息");
            return;
        }
        if (getKey().isEmpty()) { showSettings(); return; }
        if (cast.isEmpty()) { toast("先添加角色"); showCastMenu(); return; }

        if (retry && player >= 0 && log.get(player).has("privateTo")) {
            direct = roleById(ChatApi.string(log.get(player), "privateTo"));
            if (direct == null) { toast("原私聊成员已移除"); return; }
        }
        List<Role> turnCast = new ArrayList<>();
        for (Role role : cast) {
            if (role.muted || role.away || (direct != null && role != direct)) continue;
            if (retry && player >= 0 && !SceneAccess.visible(log.get(player), java.util.Collections.singleton(role.uid),
                    direct == null ? "" : direct.uid)) continue;
            turnCast.add(role);
        }
        if (turnCast.isEmpty()) { toast("没有可参与这一轮的在场成员"); return; }

        Role requestedSpeaker = direct == null && turnCast.contains(queuedSpeaker) ? queuedSpeaker : null;
        Role speaker = direct != null ? direct : requestedSpeaker == null ? findMention(text, cast) : requestedSpeaker;
        if (alternate && direct == null) {
            JSONObject source = log.get(player);
            String original = source.optString("replySpeaker", "");
            if (!source.has("replySpeaker") && roundRobin && log.size() == player + 2) {
                original = log.get(player + 1).optString("name", "");
            }
            speaker = null;
            if (!original.isEmpty()) {
                // The member may have been renamed since the selected reply.
                String speakerId = log.size() == player + 2
                        ? ChatApi.string(log.get(player + 1), "speakerId") : "";
                for (Role role : turnCast) {
                    if (speakerId.isEmpty() ? original.equals(role.name) : speakerId.equals(role.uid)) speaker = role;
                }
                if (speaker == null) { toast("原发言成员已移除或静音"); return; }
            }
        }
        if (speaker != null && !speaker.muted && !turnCast.contains(speaker)) {
            toast("该成员未参与这一轮或已经离场"); return;
        }
        if (speaker != null && speaker.muted) {
            toast("「" + speaker.name + "」已静音，请先取消静音或改点其他成员");
            return;
        }
        int nextCursor = roundCursor;
        if (!alternate && speaker == null && roundRobin) {
            int index = nextRoundRobinIndex();
            for (int n = 0; n < cast.size() && !turnCast.contains(cast.get(index)); n++)
                index = (index + 1) % cast.size();
            speaker = cast.get(index);
            nextCursor = (index + 1) % cast.size();
        }

        String who = speaker == null ? null : speaker.name;
        String aid = archName();
        int generation = ++requestGeneration;
        if (retryRow != null) msgContainer.removeView(retryRow);
        retryRow = null;
        generatingChoice = alternate;
        if (!retry) TurnDraft.clear(prefs,aid);
        if (retry) {
            setSending(true);
            renderLog();
        } else {
            if (navigator.needsRefresh(1)) renderLog();
            else navigator.reset();
            // Sending the next message confirms the currently visible variant.
            if (player >= 0) ReplyChoices.discard(log.get(player));
            if (direct == null) {
                input.setText("");
                ChatDraft.save(prefs, aid, "");
            }
            if (log.isEmpty()) msgContainer.removeAllViews();
            append("user", "", text, direct);
            bubble("user", SceneAccess.label(log.get(log.size() - 1),memberNames()), text, false);
            bindMessage(log.get(log.size() - 1));
            glass.arrive(msgContainer);
        }
        if (choiceRow != null) msgContainer.removeView(choiceRow);
        choiceRow = null;
        showTyping(who == null ? "" : who);
        if (log instanceof PagedChat && ((PagedChat) log).paged()) {
            List<String> viewers = chatViewers();
            String target = privateTarget();
            List<Role> speakers = speaker == null ? turnCast : java.util.Collections.singletonList(speaker);
            List<JSONObject> bases = new ArrayList<>();
            List<String> names = new ArrayList<>(), ids = new ArrayList<>();
            for (Role role : speakers) {
                bases.add(RoleState.read(role.profile().toString()));
                names.add(role.name);
                ids.add(role.uid);
            }
            final Role chosen = speaker;
            final int cursor = nextCursor;
            setSending(true);
            JSONArray dates=chatStore.story(aid).dateTimeline();
            int cutoff=alternate?ReplyChoices.player(log)+1:log.size();
            ((PagedChat) log).prepareTurn(viewers, target, dates,
                    alternate, historyWindow(), prefs.getBoolean(StoryRecall.ENABLED, false),
                    prefs.getBoolean(EventMemory.key(aid), false), copy -> {
                PlotStore.prepare(prefs,aid,true,copy);
                PlotStore.replay(prefs,aid,copy,viewers,target,cutoff,dates,-1);
                List<JSONObject> view = SceneAccess.relationshipView(copy, viewers, target);
                for (int i = 0; i < names.size(); i++)
                    GroupRelations.promptState(bases.get(i), view, names.get(i), ids.get(i), viewers, target, alternate);
            }, () -> {
                if (isCurrent(generation, aid))
                    startTurn(chosen, turnCast, who, generation, aid, cursor, requestedSpeaker);
            }, () -> preparationFailed(generation, aid));
            return;
        }
        startTurn(speaker, turnCast, who, generation, aid, nextCursor, requestedSpeaker);
    }

    private void startTurn(Role speaker, List<Role> turnCast, String who, int generation, String aid,
                           int nextCursor, Role requestedSpeaker) {
        try {
            JSONObject body = speaker == null ? buildStageBody(turnCast) : buildSpeakerBody(speaker, turnCast);
            if (chatStore != null && chatStore.unreadable(aid)) throw new IllegalStateException("聊天读取失败");
            ChatApi.Request request = new ChatApi.Request(getBase(), getKey());
            chatRequest = request;
            setSending(true);
            final int cursor = nextCursor;
            int orderRevision = roundOrderRevision;
            String fallbackSpeaker = turnCast.get(0).name;
            boolean streamPreview = who != null || turnCast.size() == cast.size();
            ChatFlow flow = new ChatFlow(body, request, prefs, this::newDialog,
                    () -> isCurrent(generation, aid), () -> {
                        chatRequest = null; activeFlow=null;
                        setSending(false);
                        removeTyping();
                        removePreview();
                        offerRetry();
                    }, streamPreview);
            activeFlow=flow;
            if (!generatingChoice) flow.bind(prefs,aid,log,getBase(),who==null?"":who);
            flow.start(() -> runTurn(flow, who, generation, aid, cursor,
                    orderRevision, requestedSpeaker, fallbackSpeaker, streamPreview));
        } catch (Exception e) {
            setSending(false);
            removeTyping();
            bubble("narrator", "", "⚠️ " + e.getMessage(), false);
            offerRetry();
        }
    }

    private void preparationFailed(int generation, String id) {
        if (!isCurrent(generation, id)) return;
        setSending(false);
        removeTyping();
        toast("聊天记录已变化或无法读取，请重试");
        offerRetry();
    }

    private Role findMention(String text, List<Role> candidates) {
        Role speaker = null;
        int firstMention = -1;
        for (Role role : candidates) {
            if (role.name.isEmpty()) continue;
            int at = text.indexOf("@" + role.name);
            if (at < 0) continue;
            if (speaker == null || at < firstMention
                    || (at == firstMention && role.name.length() > speaker.name.length())) {
                firstMention = at;
                speaker = role;
            }
        }
        return speaker;
    }

    private int nextRoundRobinIndex() {
        for (int offset = 0; offset < cast.size(); offset++) {
            int index = (roundCursor + offset) % cast.size();
            if (!cast.get(index).muted && !cast.get(index).away) return index;
        }
        throw new IllegalStateException("没有可发言的成员");
    }

    private boolean isCurrent(int generation, String aid) {
        return generation == requestGeneration && aid.equals(archName())
                && !isFinishing() && !isDestroyed();
    }

    private void runTurn(ChatFlow flow, String who, int generation,
                         String aid, int nextCursor, int orderRevision, Role requestedSpeaker, String fallbackSpeaker,
                         boolean streamPreview) {
        final TextView[] preview = {null};
        try {
            String rawAnswer = flow.execute(text -> ui.post(() -> {
                if (!streamPreview || !isCurrent(generation, aid)) return;
                flow.checkpoint(false);
                removeTyping();
                if (previewRow == null) {
                    previewRow = bubble("assistant", who == null ? "" : who, text, true);
                    preview[0] = findBody(previewRow);
                } else {
                    appearance.stream(preview[0], text);
                }
                scrollToBottom();
            }));
            ui.post(() -> {
                if (!isCurrent(generation, aid)) return;
                chatRequest = null; activeFlow=null;
                setSending(false);
                removeTyping();
                removePreview();
                int player = ReplyChoices.player(log);
                String answer = ChatPerspective.groupReply(rawAnswer,
                        player < 0 ? "" : ChatApi.string(log.get(player),"content"));
                if (answer.isEmpty()) {
                    bubble("narrator", "", "⚠️ 模型没有返回内容", false);
                    offerRetry();
                    return;
                }
                List<JSONObject> turn = new ArrayList<>();
                if (who != null) {
                    if (wrongSpeaker(answer, who)) {
                        bubble("narrator", "", "⚠️ 回复署名与当前发言人不符，未保存，请重试。", false);
                        offerRetry();
                        return;
                    }
                    String text = answer.trim();
                    StageHeader header = stageHeader(text);
                    if (header != null && who.equals(header.name)) text = text.substring(header.end).trim();
                    if (text.isEmpty()) {
                        bubble("narrator", "", "⚠️ 模型只返回了发言人名称", false);
                        offerRetry();
                        return;
                    }
                    turn.add(ReplyChoices.line("assistant", who, text));
                } else {
                    List<String[]> lines = parseStage(answer);
                    boolean posted = lines.isEmpty();
                    if (posted) turn.add(ReplyChoices.line("assistant", fallbackSpeaker, answer));
                    for (String[] line : lines) {
                        if ("__narrator__".equals(line[0])) turn.add(ReplyChoices.line("narrator", "", line[1]));
                        else if (isMuted(line[0]) || outsideAudience(line[0])) continue;
                        else turn.add(ReplyChoices.line("assistant", line[0], line[1]));
                        posted = true;
                    }
                    if (!posted) {
                        bubble("narrator", "", "⚠️ 模型只返回了静音成员的发言", false);
                        offerRetry();
                        return;
                    }
                }
                if (!generatingChoice) {
                    try { log.get(log.size() - 1).put("replySpeaker", who == null ? "" : who); }
                    catch (org.json.JSONException ignored) { }
                }
                commitTurn(turn);
                flow.complete();
                review.remember(flow.sent());
                if (generatingChoice) {
                    generatingChoice = false;
                    return;
                }
                advanceRoundCursor(orderRevision, nextCursor);
                if (requestedSpeaker != null && requestedSpeaker == queuedSpeaker) {
                    queuedSpeaker = null;
                    refreshCastBar();
                }
                scrollToBottom();
                maybeAutoDiary();
            });
        } catch (Exception e) {
            ui.post(() -> {
                if (!isCurrent(generation, aid)) return;
                if (flow.recover(e)) {
                    removeTyping();
                    removePreview();
                    return;
                }
                chatRequest = null; activeFlow=null;
                setSending(false);
                removeTyping();
                removePreview();
                bubble("narrator", "", "⚠️ 请求失败：" + e.getMessage(), false);
                offerRetry();
            });
        }
    }

    private void advanceRoundCursor(int revision, int nextCursor) {
        if (revision == roundOrderRevision && !cast.isEmpty()) roundCursor = nextCursor % cast.size();
    }

    private void maybeAutoDiary() {
        if (!prefs.getBoolean("autoDiary", true)) return;
        int every = prefs.getInt("diaryEvery", 6);
        List<Role> due = new ArrayList<>();
        JSONArray timeline = prefs.getBoolean("diaryOnDayChange",false) && diaryRequest==null
                ? chatStore.story(archName()).dateTimeline() : null;
        for (Role role : cast) {
            JSONObject source = log.get(ReplyChoices.player(log));
            if (role.muted || role.away || !SceneAccess.visible(source, java.util.Collections.singleton(role.uid), role.uid)) continue;
            if (role.sinceDiary < Integer.MAX_VALUE) role.sinceDiary++;
            if (role.sinceDiary >= every || (timeline!=null && DiaryBatch.crossedDay(log,
                    diaryAnchor(archName(),role.name),role.uid,timeline))) due.add(role);
        }
        saveCast();
        if (!due.isEmpty() && diaryRequest == null) startDiary(due, every);
    }

    private int diarySpan() {
        return Math.min(DiaryBatch.MAX_MESSAGES, Math.max(1, prefs.getInt("diarySpan", 20)));
    }

    private int diaryAnchor(String aid, String name) {
        return prefs.getInt("diaryAnchor_" + aid + "_" + name, 0);
    }

    private List<DiaryBatch> diaryBatches(Role role, String aid, int total, int calls) throws Exception {
        return DiaryBatch.plan(log, diaryAnchor(aid, role.name), total, diarySpan(), role.name, role.uid, calls, chatStore.story(aid).dateTimeline());
    }

    private void startDiary(List<Role> roles, int interval) {
        String id = archName();
        List<DiaryWriter.Job> jobs = new ArrayList<>();
        for (Role role : roles) {
            try {
                int rounds = role.sinceDiary;
                for (DiaryBatch batch : diaryBatches(role, id, log.size(), interval == 0 ? DiaryBatch.MAX_CALLS : 1)) {
                    jobs.add(new DiaryWriter.Job(role.name, batch, rounds, buildDiaryBody(role, activeArch, batch)));
                    rounds = 0;
                }
            } catch (Exception e) {
                toast(role.name + " 写日记失败：" + e.getMessage());
            }
        }
        if (jobs.isEmpty()) {
            if (interval == 0) toast("没有新的聊天内容可写");
            return;
        }
        if (interval == 0) {
            DiaryWriter.confirm(this::newDialog, jobs,
                    () -> runDiaries(id, java.util.Collections.singletonList(jobs.get(0)), true),
                    () -> runDiaries(id, jobs, true));
        } else runDiaries(id, jobs, false);
    }

    private void runDiaries(String id, List<DiaryWriter.Job> jobs, boolean manual) {
        if (diaryRequest != null || !id.equals(archName())) return;
        ChatApi.Request request = new ChatApi.Request(getBase(), getKey());
        diaryRequest = request;
        diaryTarget = id;
        DiaryTimestamp timestamp = DiaryTimestamp.now();
        if (manual) toast("正在写日记，可在日记菜单停止");
        new DiaryWriter(ui, request, jobs, manual, (job, reply, error, last) -> {
            if (request != diaryRequest || isFinishing() || isDestroyed()) return false;
            finishDiary(request, id, job.batch.uid, job.batch.end, job.rounds, timestamp, reply, error);
            if (last) {
                diaryRequest = null;
                diaryTarget = null;
            }
            return true;
        }).start();
    }

    private void finishDiary(ChatApi.Request request, String aid, String uid, int total,
                             int capturedRounds, DiaryTimestamp timestamp, DiaryReply reply, Exception error) {
        if (diaryRequest != request || isFinishing() || isDestroyed()) return;
        boolean visible = aid.equals(archName());
        List<Role> authors = visible ? cast : readCast(aid);
        // A name can change or be reused while a batch is being generated.
        // A removed author's private text must never be filed under a replacement.
        Role author = null;
        for (Role member : authors) if (member.uid.equals(uid)) {
            if (author != null) return;
            author = member;
        }
        if (author == null) return;
        String name = author.name;
        if (error != null) {
            if (visible) toast(name + " 写日记失败：" + error.getMessage());
            return;
        }
        Diary diary = new Diary();
        diary.role = name;
        diary.ownerId = author.uid;
        diary.date = timestamp.date;
        diary.time = timestamp.time;
        diary.content = reply.content;
        diary.mood = reply.mood;
        List<Diary> saved = readDiaries(aid);
        diary.sources = reply.sources;
        diary.storyDay = reply.storyDay;
        boolean duplicate = false;
        for (Diary prior : saved) {
            if (prior.storyDay.equals(diary.storyDay) && prior.date.equals(diary.date) && prior.role.equals(diary.role)
                    && prior.ownerId.equals(diary.ownerId) && prior.content.trim().equals(diary.content.trim())) {
                DiarySource.appendDistinct(prior.sources, reply.sources);
                duplicate = true;
                break;
            }
        }
        if (!duplicate) saved.add(diary);
        SharedPreferences.Editor edit = prefs.edit().putInt("diaryAnchor_" + aid + "_" + name, total);
        // A manual write also consumes the previous interval. Do not erase turns arriving in flight.
        if (capturedRounds > 0) {
            JSONArray entries = new JSONArray();
            for (Role member : authors) {
                if (member == author) member.sinceDiary = Math.max(0, member.sinceDiary - capturedRounds);
                entries.put(member.toJson());
            }
            edit.putString("cast_" + aid, entries.toString());
        }
        writeDiaries(aid, saved, edit);
        if (visible && !sending) showChoices();
        if (duplicate) { if (visible) toast("已跳过当天重复日记"); return; }
        if (visible) toast(name + " 写了一篇日记");
    }

    private JSONObject buildDiaryBody(Role role, int archive, int end) throws Exception {
        List<DiaryBatch> batches = diaryBatches(role, archId(archive), end, 1);
        return batches.isEmpty() ? null : buildDiaryBody(role, archive, batches.get(0));
    }

    private JSONObject buildDiaryBody(Role role, int archive, DiaryBatch batch) throws Exception {
        return new PlotDiary(prefs,archId(archive),log,role.uid).include(batch,
                DiaryPrompt.build(getModel(),role.name,myName(archive),batch.transcript,
                        styles(archId(archive)).optInt(role.name),batch.storyDay));
    }

    /** 构造共享的对话历史（转成 OpenAI messages）。 */
    private List<String> presentIds() {
        List<String> ids = new ArrayList<>();
        for (Role r : cast) if (!r.away) ids.add(r.uid);
        return ids;
    }

    private Role roleById(String id) {
        for (Role r : cast) if (r.uid.equals(id)) return r;
        return null;
    }

    private List<JSONObject> personalLog(Role role) {
        return SceneAccess.view(log, java.util.Collections.singleton(role.uid), role.uid, true);
    }

    private String privateTarget() {
        int player = ReplyChoices.player(log);
        return player < 0 ? "" : ChatApi.string(log.get(player), "privateTo");
    }

    private List<String> chatViewers() {
        String direct = privateTarget();
        List<String> viewers = new ArrayList<>();
        if (!direct.isEmpty()) viewers.add(direct);
        else {
            int player = ReplyChoices.player(log);
            for (Role r : cast) if (!r.away && (player < 0 || SceneAccess.visible(log.get(player),
                    java.util.Collections.singleton(r.uid), ""))) viewers.add(r.uid);
        }
        return viewers;
    }

    private int promptWindow() {
        return historyWindow() + (prefs.getBoolean(StoryRecall.ENABLED, false) ? StoryRecall.LOOKBACK : 0);
    }

    private JSONArray buildMessages(String extraSystem) throws Exception {
        int until = generatingChoice ? ReplyChoices.player(log) + 1 : log.size();
        String direct = privateTarget();
        List<JSONObject> visible = SceneAccess.recent(log, chatViewers(), direct, until, promptWindow());
        JSONArray msgs = new JSONArray();

        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        int end = visible.size();
        StoryBook book = chatStore.story(archName());
        StoryDay.Moment moment = new StoryDay.Clock(log,chatViewers(),direct,book.dateTimeline()).moment(until);
        StoryBook.Turn story=book.turn(visible,generatingChoice,direct,moment,log,chatViewers(),until,new ChatTuning(prefs).plotBudget());
        sys.put("content", extraSystem + ReplyStyle.guidance(visible, end, true)
                + EventMemory.context(log, visible, until, chatViewers(), direct, book.dateTimeline(), historyWindow(),
                    prefs.getBoolean(StoryRecall.ENABLED, false), prefs.getBoolean(EventMemory.key(archName()), false))
                + PlotStore.replay(prefs,archName(),log,chatViewers(),direct,until,book.dateTimeline(),historyWindow())
                + story.system
                + ChatPerspective.groupKnowledge(!direct.isEmpty()));
        msgs.put(sys);
        final int sanLevel = sanitizeLevel();
        ReplyStyle style = new ReplyStyle();
        int from = Math.max(0, end - historyWindow());
        String[] context = PromptBudget.history(visible, from, end);
        for (int i = from; i < end; i++) {
            JSONObject o = visible.get(i);
            String who = messageWho(o);
            if ("narrator".equals(who)) continue;
            String nm = o.optString("name", "");
            // 只净化发给模型的副本，让角色照着自己写得好的句子往下接
            final boolean isUser = "user".equals(who);
            String original = context[i - from];
            String body = isUser ? original : sanitizeForContext(original, sanLevel);
            if (!isUser && sanLevel > 0) body = style.clean(nm, body);
            if (TextUtils.isEmpty(body)) {
                // 用户的发言永远不丢：丢了上下文就断了，宁可原样发
                if (!isUser) continue;
                body = o.optString("content", "");
            }
            // 密集档：这条本来就几乎全是口癖，整条不发，别让模型照着学。
            // 只作用于角色/旁白，用户自己说的话一律保留。
            if (!isUser && dropWholeTurn(original, sanLevel)) continue;
            JSONObject m = new JSONObject();
            // Mark only earlier visible lines. Never save prompt labels to the transcript.
            String channel = i == end - 1 && isUser ? "" : SceneAccess.channel(o);
            if (isUser) {
                m.put("role", "user");
                if (i == end - 1) body = StoryDay.forChat(body);
                String reminder = i == end - 1 && !story.hasFacts()
                        ? ChatPerspective.knowledgeReminder(body, !direct.isEmpty()) : "";
                m.put("content", channel + ChatPerspective.PLAYER_PREFIX + body + reminder);
            } else {
                m.put("role", "assistant");
                String label=TextUtils.isEmpty(nm)?"未署名成员":nm;
                String uid=ChatApi.string(o,"speakerId");
                if (!uid.isEmpty()) {
                    Role known=roleById(uid);
                    String signature=nm.isEmpty()?"":"（当时署名"+nm+"）";
                    if (known==null) label="已移出的成员"+signature;
                    else if (!known.name.equals(nm)) label=known.name+signature;
                }
                m.put("content", channel + label + "：" + body);
            }
            msgs.put(m);
        }
        return end==0 ? msgs : story.focus(msgs,ChatApi.string(visible.get(end-1),"content"));
    }

    private int sanitizeLevel() {
        int v = prefs.getInt("sanitizeLevel", SANITIZE_SENTENCE);
        return (v < SANITIZE_OFF || v > SANITIZE_AGGRESSIVE) ? SANITIZE_SENTENCE : v;
    }

    /** 逐轮模式：叫某一个人说话。 */
    private String[] settingsFor(List<Role> speakers) {
        String[] fields = new String[3 + speakers.size()];
        fields[0] = getWorld(activeArch);
        fields[1] = getScene(activeArch);
        fields[2] = myPersona(activeArch);
        for (int i = 0; i < speakers.size(); i++) fields[i + 3] = speakers.get(i).persona;
        return PromptBudget.fit(PromptBudget.query(log), fields);
    }

    private JSONObject buildSpeakerBody(Role r, List<Role> turnCast) throws Exception {
        if (!chatViewers().contains(r.uid))
            throw new IllegalStateException("私聊对象与发言人不一致");
        StringBuilder sb = new StringBuilder();
        boolean direct = !privateTarget().isEmpty();
        if (direct) {
            sb.append("你是").append(r.name).append("，正在和玩家单独私聊，只有你能回复。\n\n");
        } else {
            sb.append("你正在一个多人聊天的群里，现在轮到你说话。\n群里的人：");
            for (int i = 0; i < turnCast.size(); i++) {
                if (i > 0) sb.append("、");
                sb.append(turnCast.get(i).name);
            }
            sb.append("\n\n");
        }
        final int archive = activeArch;
        List<JSONObject> interaction = SceneAccess.relationshipView(log, chatViewers(), privateTarget());
        String[] settings = settingsFor(java.util.Collections.singletonList(r));
        String world = settings[0];
        if (!TextUtils.isEmpty(world)) sb.append("\u3010\u4e16\u754c\u89c2\u3011\n").append(world).append("\n\n");
        sb.append(buildMeBlock(archive, settings[2]));
        String scene = settings[1];
        if (!TextUtils.isEmpty(scene)) sb.append("【场景】").append(scene).append("\n\n");
        sb.append("【你扮演的角色：").append(r.name).append("】\n");
        sb.append(settings[3]).append("\n\n");
        sb.append(GroupRelations.promptState(r.profile(), interaction, r.name, r.uid,
                chatViewers(), privateTarget(), generatingChoice).prompt(r.name));
        String mem = buildMemoryBlock(r, archive);
        if (!TextUtils.isEmpty(mem)) sb.append(mem);
        sb.append("【对话记录的格式说明】\n");
        sb.append("旧消息按「【渠道】说话人：内容」记录，无渠道标签的消息同样以开头署名为准。\n\n");
        sb.append("要求：\n");
        sb.append("1. 只以「").append(r.name).append("」的身份说话，不要扮演其他人。\n");
        sb.append("2. 只输出你这一句的内容本身，不要再加「").append(r.name).append("：」前缀（系统会自动加上）。\n");
        sb.append("3. 口语化、简短自然。\n");
        if (!direct) sb.append("4. 如果用户点名找了其他人，你可以不接话，或只说一句插话。\n");
        sb.append(ChatPerspective.ROLE_RULES).append(ChatPerspective.pace(prefs.getInt("pace", 1)));

        if (direct) sb.append("\n历史里的其他人不是本轮发言者。当前只有你（").append(r.name)
                .append("）在私聊，请直接回复，不加任何署名或频道标签。\n");
        JSONArray msgs = buildMessages(sb.toString());
        if (!direct && msgs.length()>1) {
            JSONObject last = msgs.getJSONObject(msgs.length()-1);
            if ("user".equals(last.optString("role"))) {
                String content=last.getString("content");
                String identity="\n【本轮发言人】你是"+r.name+"。只写你自己的正文，不写署名或频道标签。历史中其他成员说的“我”指他们自己。";
                if (content.contains("持有") || content.contains("谁拿") || content.contains("在谁"))
                    identity+="物品在别人手里时，用对方名字或第三人称回答，不替持有人说“在我这”。";
                last.put("content",content+identity);
            }
        }
        if (direct && msgs.length()>1) {
            JSONObject last = msgs.getJSONObject(msgs.length()-1);
            if ("user".equals(last.optString("role")))
                last.put("content", last.getString("content")+"\n【私聊对象】现在由"+r.name+"本人单独回复，不要代替其他成员发言。");
        }
        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", true);
        body.put("messages", msgs);
        return new ChatTuning(prefs).configure(body);
    }

    private JSONObject buildStageBody(List<Role> turnCast) throws Exception {
        StringBuilder sb = new StringBuilder();
        if (!privateTarget().isEmpty()) throw new IllegalStateException("私聊消息不能用于台前模式");
        List<String> eligible = chatViewers();
        for (Role member : turnCast) if (!eligible.contains(member.uid)) throw new IllegalStateException("成员未参加本轮对话");
        sb.append("这是一个多人聊天群，你是群聊的旁白调度者。\n");
        sb.append("只根据在场成员共同可见的记录接话，不猜测离场期间或私下发生的事。\n");
        sb.append("群里的角色：\n");
        final int archive = activeArch;
        List<JSONObject> interaction = SceneAccess.relationshipView(log, chatViewers(), "");
        String[] settings = settingsFor(turnCast);
        int field = 3;
        StringBuilder attitudes = new StringBuilder();
        for (Role r : turnCast) {
            sb.append("\n【").append(r.name).append("】\n").append(settings[field++]).append("\n");
            attitudes.append(GroupRelations.promptState(r.profile(), interaction, r.name, r.uid,
                    eligible, "", generatingChoice).prompt(r.name));
            // A shared stage request never includes individual diary text.
        }
        String world = settings[0];
        if (!TextUtils.isEmpty(world)) sb.append("\u3010\u4e16\u754c\u89c2\u3011\n").append(world).append("\n\n");
        sb.append(buildMeBlock(archive, settings[2]));
        String scene = settings[1];
        if (!TextUtils.isEmpty(scene)) sb.append("\n【场景】\n").append(scene).append("\n");

        if (prefs.getBoolean("guestEnabled", true)) {
            sb.append("\n【可临时出场的场景人物】\n");
            sb.append("场景文本里提到的其他人物（例如阿米娅、凯尔希、煌、华法琳等）")
              .append("也可以出场说话。你可以直接用他们的名字作为发言人，")
              .append("但他们的性格必须符合场景里的描述，且每次最多一个。\n");
        }
        sb.append("\n【旁白】\n");
        sb.append("你可以以「旁白」作为发言人，写一句环境、时间、氛围的短描写。")
          .append("不属于任何角色，不要每轮都写。\n");

        sb.append("\n【你的任务】\n");
        sb.append("根据最后一条用户消息和聊天记录，决定这次由哪个（或哪几个）角色接话，")
          .append("然后写出他们的发言。\n");
        sb.append("规则：\n");
        sb.append("1. 通常 1~3 个角色发言，谁最该接话谁先说。\n");
        sb.append("2. 严格按下面的格式，每行一个发言人，名字后跟全角冒号，再写内容：\n");
        sb.append("   名字：内容\n");
        sb.append("   例如：凯尔希：你醒了。\n");
        sb.append("   旁白：走廊的灯闪了一下。\n");
        sb.append("3. 内容里可以直接包含动作与心理描写，口语化，简短。\n");
        sb.append("4. 不要输出任何解释、标题或额外文字，只输出这些行。\n");
        sb.append("5. 发言人必须是上面列出的角色、场景中出现的人物、或者「旁白」。\n");
        sb.append("6. 历史记录里的发言者写在内容前，可能带有群聊标签。\n");
        sb.append("7. 如果用户点名了某个角色，优先让他接话。\n");
        for (Role role : cast) {
            if (!turnCast.contains(role)) sb.append("角色「").append(role.name).append("」暂不发言。\n");
        }
        sb.append("8. 每个人说话的句式和节奏都不一样，别让几个人听起来像同一个人。\n");
        sb.append(ChatPerspective.ROLE_RULES).append(ChatPerspective.pace(prefs.getInt("pace", 1))).append(ChatPerspective.NARRATION_RULES);

        sb.append(attitudes);
        JSONArray msgs = buildMessages(sb.toString());
        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", true);
        body.put("messages", msgs);
        return new ChatTuning(prefs).configure(body);
    }

    private TextView findBody(View wrap) {
        if (wrap instanceof LinearLayout) {
            LinearLayout ll = (LinearLayout) wrap;
            for (int i = ll.getChildCount() - 1; i >= 0; i--) {
                View c = ll.getChildAt(i);
                if (c instanceof TextView) return (TextView) c;
            }
        }
        return null;
    }

    /**
     * 解析发言。兼容两种写法：
     *   名字：内容      （推荐，与历史一致）
     *   [名字] 内容    （旧格式）
     * 旁白返回特殊标记 __narrator__。
     * 多行内容会合并到上一个发言人。
     */
    private List<String[]> parseStage(String raw) {
        List<String[]> out = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) return out;

        // 保留模型偶尔放在第一个发言人标签之前的文字。
        String[] lines = raw.split("\n");
        List<String> names = new ArrayList<>();
        List<StringBuilder> bodies = new ArrayList<>();
        StringBuilder leading = new StringBuilder();

        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (!bodies.isEmpty()) appendLine(bodies.get(bodies.size() - 1), "");
                continue;
            }
            StageHeader header = stageHeader(t);
            if (header != null) {
                names.add(header.name);
                String rest = t.substring(header.end).trim();
                StringBuilder body = new StringBuilder();
                if (bodies.isEmpty() && leading.length() > 0) body.append(leading);
                appendLine(body, rest);
                bodies.add(body);
            } else if (!bodies.isEmpty()) {
                appendLine(bodies.get(bodies.size() - 1), t);
            } else {
                appendLine(leading, t);
            }
        }

        for (int i = 0; i < names.size(); i++) {
            String body = bodies.get(i).toString().trim();
            if (body.isEmpty()) continue;
            String nm = names.get(i);
            if ("旁白".equals(nm)) out.add(new String[]{"__narrator__", body});
            else out.add(new String[]{nm, body});
        }
        return out;
    }

    private void appendLine(StringBuilder sb, String line) {
        if (sb.length() > 0) sb.append('\n');
        sb.append(line);
    }

    private static final class StageHeader {
        final String name;
        final int end;

        StageHeader(String name, int end) {
            this.name = name;
            this.end = end;
        }
    }

    private boolean wrongSpeaker(String answer, String expected) {
        for (String line : answer.split("\n")) {
            StageHeader header = stageHeader(line.trim());
            if (header == null || expected.equals(header.name)) continue;
            for (Role member : cast) if (member.name.equals(header.name)) return true;
        }
        return false;
    }

    private StageHeader stageHeader(String text) {
        if (text.startsWith("[")) {
            int right = text.indexOf(']');
            if (right > 1) {
                String name = text.substring(1, right).trim();
                if (isSpeakerName(name)) {
                    int colon = speakerColon(text, right + 1);
                    return new StageHeader(name, colon < 0 ? right + 1 : colon + 1);
                }
            }
        }
        // 已有角色名可以包含冒号。先匹配完整名字，再按第一个冒号识别客串。
        StageHeader known = null;
        for (Role role : cast) {
            if (role.name.isEmpty() || !text.startsWith(role.name)) continue;
            int colon = speakerColon(text, role.name.length());
            if (colon >= 0 && (known == null || role.name.length() > known.name.length())) {
                known = new StageHeader(role.name, colon + 1);
            }
        }
        if (known != null) return known;

        int full = text.indexOf('：');
        int half = text.indexOf(':');
        int end = full < 0 ? half : (half < 0 ? full : Math.min(full, half));
        if (end <= 0) return null;
        String name = text.substring(0, end).trim();
        return isSpeakerName(name) ? new StageHeader(name, end + 1) : null;
    }

    private static int speakerColon(String text, int from) {
        int index = from;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) index++;
        return index < text.length() && (text.charAt(index) == ':' || text.charAt(index) == '：')
                ? index : -1;
    }

    private boolean isSpeakerName(String name) {
        if ("旁白".equals(name) || hasRole(name)) return true;
        return prefs.getBoolean("guestEnabled", true)
                && !name.isEmpty() && name.length() <= 12 && !"我".equals(name)
                && !name.matches(".*[。！？！，；：“”\\[\\]].*");
    }
    private List<JSONObject> diaryExportEntries(String id) {
        List<JSONObject> entries = new ArrayList<>();
        for (Diary diary : readDiaries(id)) {
            if (!diary.content.trim().isEmpty()) entries.add(diary.toJson());
        }
        return entries;
    }

    private void exportDiaries() {
        String id = archName();
        if (diaryExportEntries(id).isEmpty()) { toast("本存档还没有日记"); return; }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        String name = archTitle(activeArch).replaceAll("[/\\\\:*?\"<>|]", "_");
        intent.putExtra(Intent.EXTRA_TITLE, name + "_日记.txt");
        launchDocument(intent, REQ_EXPORT_DIARY, id);
    }

    /** 日记面板：看别人的回忆、手动让他写、切发言模式。 */
    private StoryBar storyBar;
    private void refreshClock() {
        if (storyBar != null) storyBar.update(archName(), presentIds());
    }

    private void showPlots(JSONObject message) {
        String id=archName();
        new PlotDialogs(this,prefs,id,this::newDialog,log,navigator,glass,presentIds(),
                () -> sending || id.equals(diaryTarget) || !id.equals(archName()),this::editClock).open(message);
    }

    private void editClock() {
        List<String> everyone = new ArrayList<>();
        for (Role role : cast) everyone.add(role.uid);
        new StoryDialogs(chatStore.story(archName()), this::newDialog, log, everyone).world();
    }

    private void showDiaryMenu() {
        String id = archName();
        ChatApi.Request running = id.equals(diaryTarget) ? diaryRequest : null;
        String write = "让某人现在写一篇 · 每篇最多 " + diarySpan() + " 条";

        List<String> everyone = new ArrayList<>();
        for (Role role : cast) everyone.add(role.uid);
        StoryDialogs stories = new StoryDialogs(chatStore.story(archName()), this::newDialog, log, everyone).withNavigator(navigator);
        int total = readDiaries(archId(activeArch)).size();
        String[] ops = {
                "\u67e5\u770b\u65e5\u8bb0\uff08\u5171 " + total + " \u7bc7\uff09",
                running == null ? write : "停止写日记（保留已完成的篇目）",
                "\u4ece\u6587\u4ef6\u5bfc\u5165\u65e5\u8bb0",
                "\u5bfc\u51fa\u65e5\u8bb0\uff08txt\uff09",
                "\u53d1\u8a00\u6a21\u5f0f\uff1a" + (roundRobin ? "\u9010\u8f6e" : "\u53f0\u524d") + "\uff08\u70b9\u6b64\u5207\u6362\uff09",
                "预览发送给模型的记忆",
                stories.memoryTitle(), "剧情时间线", "日记日历", "日记文风", "世界状态",
                "记忆 2.0 · 事件与章节", "剧情日历", storyBar.option(),
                "\u6e05\u7a7a\u5168\u90e8\u65e5\u8bb0", "剧情簿 · 进展与知情范围"
        };
        newDialog()
                .setTitle("\u65e5\u8bb0 / \u8bb0\u5fc6")
                .setItems(ops, (d, which) -> {
                    if (which == 0) viewDiaries();
                    else if (which == 1) {
                        if (running == null) pickWriter();
                        else if (diaryRequest == running) {
                            cancelDiary(id);
                            toast("已停止写日记");
                        }
                    }
                    else if (which == 2) pickDiaryFile();
                    else if (which == 3) exportDiaries();
                    else if (which == 4) showModeMenu();
                    else if (which == 5) showMemoryPreview();
                    else if (which == 6 || which == 7)
                        stories.open(which == 7);
                    else if (which == 8) diaryCalendar();
                    else if (which == 9) chooseStyle();
                    else if (which == 10) stories.world();
                    else if (which == 11 || which == 12) {
                        java.util.Map<String,String> names = memberNames();
                        EventDialogs events = new EventDialogs(this, prefs, chatStore, id, this::newDialog, log,
                                navigator, this::saveChanged, () -> sending || id.equals(diaryTarget) || !id.equals(archName()));
                        if (which == 11) events.open(presentIds(), names);
                        else events.calendar(presentIds(), names, i -> showDiaryDetail(id, i, readDiaries(id).get(i)));
                    }
                    else if (which == 13) storyBar.toggle();
                    else if (which == 14) confirmClearDiaries();
                    else showPlots(null);
                })
                .setNeutralButton("查找聊天", (d, w) -> searchChat(false))
                .setPositiveButton("收藏", (d, w) -> searchChat(true))
                .setNegativeButton("\u5173\u95ed", null)
                .show();
    }

    /**
     * 日记列表项文字：作者 + 日期 + 心情；日期缺失时退回正文摘要。
     * 之前拼 role + date，date 为空时会渲染成「黍 · 」这样的残项。
     */
    private static String diaryLabel(Diary d) {
        if (d == null) return "";
        StringBuilder sb = new StringBuilder();
        String who = TextUtils.isEmpty(d.role) ? "有人" : d.role;
        sb.append(who);
        if (d.ownerId.isEmpty()) sb.append(" · 作者待确认");
        if (!d.storyDay.isEmpty()) sb.append(" · 剧情 ").append(d.storyDay);
        if (!TextUtils.isEmpty(d.date)) {
            sb.append(" · ").append(d.date);
            if (!TextUtils.isEmpty(d.time)) sb.append(' ').append(d.time);
        }
        if (!TextUtils.isEmpty(d.mood)) sb.append(" · ").append(DiaryMood.summary(d.mood));
        if (TextUtils.isEmpty(d.date)) {
            String body = d.content == null ? "" : d.content.trim().replace("\n", " ");
            if (body.length() > 20) body = body.substring(0, 20) + "…";
            sb.append(" · ").append(body.isEmpty() ? "（无内容）" : body);
        }
        if (PlotDiary.linked(d.sources)) sb.append(" · 含剧情簿");
        if (d.memoryMode == DiaryMemory.PINNED) sb.append(" · 已固定");
        if (d.memoryMode == DiaryMemory.EXCLUDED) sb.append(" · 已排除");
        return sb.toString();
    }

    private void viewDiaries() { viewDiaries(null); }

    private void viewDiaries(String date) {
        String id = archName();
        List<Diary> latest = readDiaries(id);
        if (latest.isEmpty()) { toast("还没有日记"); return; }
        List<DiaryBrowser.Entry> entries = new ArrayList<>();
        for (int i = latest.size() - 1; i >= 0; i--) {
            Diary entry = latest.get(i);
            if (date != null && !date.equals(entry.date)) continue;
            entries.add(new DiaryBrowser.Entry(i, diaryLabel(entry), entry.content, entry.fullMood()));
        }
        if (entries.isEmpty()) { toast("这一天没有日记"); return; }
        DiaryBrowser.show(glass, this::newDialog, date == null ? "日记" : date, entries,
                index -> showDiaryDetail(id, index, latest.get(index)));
    }

    /** 两条日记是否同一篇（删除定位用）。Diary 没重写 equals，只能逐字段比。 */
    private static boolean sameDiary(Diary a, Diary b) {
        if (a == null || b == null) return false;
        return TextUtils.equals(a.ownerId, b.ownerId)
                && TextUtils.equals(a.role, b.role)
                && TextUtils.equals(a.storyDay,b.storyDay) && TextUtils.equals(a.date, b.date)
                && TextUtils.equals(a.time, b.time)
                && TextUtils.equals(a.fullMood(), b.fullMood())
                && TextUtils.equals(a.content, b.content);
    }

    /** 单篇日记详情。删除按内容匹配定位，不用打开列表时的下标（删过一篇后下标会错位）。 */
    private void showDiaryDetail(String id, int index, Diary entry) {
        String[] actions = {"按最近顺序", "固定到记忆", "排除出记忆", "查看原始对话", "重新生成并预览", "合并同日同作者日记", "校正剧情日期"};
        final String[] options = entry.ownerId.isEmpty() ? java.util.Arrays.copyOf(actions,8) : actions;
        if (entry.ownerId.isEmpty()) options[7] = "核对并指定原作者";
        newDialog().setTitle(entry.role.isEmpty() ? "日记" : entry.role + "的日记")
                .setMessage((entry.storyDay.isEmpty() ? "" : "剧情日期："+entry.storyDay+"\n")+DiaryText.detail(entry.date, entry.time, entry.fullMood(), entry.content))
                .setPositiveButton("关闭", null)
                .setNeutralButton("更多操作", (dialog, which) -> newDialog()
                        .setTitle("日记操作")
                        .setItems(options, (choice, mode) -> {
                            if (mode < 3) updateDiary(id, index, entry, mode);
                            else if (mode == 7) assignAuthor(id,index,entry);
                            else if (mode == 6) editStoryDay(id,index,entry);
                            else if (mode == 5) mergeDay(id, index, entry);
                            else diarySource(id, index, entry, mode == 4);
                        })
                        .setNegativeButton("取消", null)
                        .show())
                .setNegativeButton("删除", (dialog, which) -> updateDiary(id, index, entry, -1))
                .show();
    }

    private void diaryCalendar() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        privacy.protect(new android.app.DatePickerDialog(this, (v, y, m, d) ->
                viewDiaries(String.format(java.util.Locale.US, "%04d-%02d-%02d", y, m + 1, d)),
                now.get(java.util.Calendar.YEAR), now.get(java.util.Calendar.MONTH),
                now.get(java.util.Calendar.DAY_OF_MONTH))).show();
    }

    private JSONObject styles(String id) {
        try { return new JSONObject(prefs.getString("diaryStyles_" + id, "{}")); }
        catch (org.json.JSONException ignored) { return new JSONObject(); }
    }

    private void chooseStyle() {
        if (cast.isEmpty()) { toast("请先添加角色"); return; }
        String[] names = new String[cast.size()];
        for (int i = 0; i < names.length; i++) names[i] = cast.get(i).name;
        newDialog().setTitle("选择日记作者").setItems(names, (d, i) -> setStyle(names[i])).show();
    }

    private void setStyle(String key) {
        String id = archName();
        JSONObject styles = styles(id);
        newDialog().setTitle("日记文风").setSingleChoiceItems(DiaryPrompt.STYLES, styles.optInt(key), (d, i) -> {
            try {
                styles.put(key, i);
                prefs.edit().putString("diaryStyles_" + id, styles.toString()).apply();
            } catch (org.json.JSONException ignored) { toast("无法保存文风"); }
            d.dismiss();
        }).show();
    }

    private void assignAuthor(String id, int index, Diary entry) {
        if (!entry.ownerId.isEmpty() || !id.equals(archName()) || cast.isEmpty()) {
            toast("当前无法匹配作者"); return;
        }
        List<Role> people = new ArrayList<>(cast);
        String[] choices = new String[people.size()];
        for (int i=0;i<choices.length;i++) choices[i] = people.get(i).name;
        newDialog().setTitle("原作者是谁？").setItems(choices,(d,which) -> {
            Role author = people.get(which);
            newDialog().setTitle("将这篇日记交给"+author.name+"？")
                    .setMessage("确认后，该角色可以在私聊中使用此日记。只有通过公开原文核验的日记才参与群聊。")
                    .setNegativeButton("取消",null).setPositiveButton("确认作者",(x,w) -> {
                        List<Diary> latest = readDiaries(id);
                        if (index>=latest.size() || !sameDiary(entry,latest.get(index))
                                || !id.equals(archName()) || !cast.contains(author)) {
                            toast("存档已变化，请重新打开"); return;
                        }
                        latest.get(index).ownerId = author.uid;
                        latest.get(index).role = author.name;
                        writeDiaries(id,latest);
                        toast("已确认日记作者");
                    }).show();
        }).setNegativeButton("取消",null).show();
    }

    private void editStoryDay(String id, int index, Diary entry) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(entry.storyDay);
        input.setHint("例如 第3天 或 2028-02-29");
        AlertDialog dialog = newDialog().setTitle("校正剧情日期")
                .setMessage("仅修改这篇日记的日期标记，留空可清除。当前聊天日期请在世界状态中设置。")
                .setView(input).setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        dialog.getButton(-1).setOnClickListener(v -> {
            String raw = input.getText().toString().trim();
            String day = StoryDay.normalize(raw);
            if (raw.length()>60 || (!raw.isEmpty() && day.isEmpty())) { input.setError("请检查日期，最多 60 字"); return; }
            List<Diary> latest = readDiaries(id);
            if (index>=latest.size() || !sameDiary(entry,latest.get(index))) { toast("日记已变化，请重新打开"); return; }
            latest.get(index).storyDay=day;
            writeDiaries(id,latest);
            dialog.dismiss();
            toast("已保存剧情日期");
        });
    }

    private void mergeDay(String id, int index, Diary entry) {
        String day = entry.storyDay.isEmpty() ? entry.date : entry.storyDay;
        if (day.isEmpty()) { toast("这篇日记没有日期"); return; }
        newDialog().setTitle("合并 " + (entry.storyDay.isEmpty() ? "记录日 " : "剧情日 ") + day + " 的日记？")
                .setMessage("有剧情日期时按剧情日合并，未标注的只按记录日合并。仅限同作者和相同记忆设置，保留首篇时间。若有旧日记缺少原文，合并后将无法重新生成。合并后无法拆分。")
                .setNegativeButton("取消", null).setPositiveButton("合并", (dialog, which) -> {
                    List<Diary> latest = readDiaries(id);
                    if (index >= latest.size() || !sameDiary(entry, latest.get(index))) {
                        toast("日记已变化，请重新打开"); return;
                    }
                    Diary first = null;
                    StringBuilder moods = new StringBuilder();
                    int count = 0;
                    Iterator<Diary> it = latest.iterator();
                    while (it.hasNext()) {
                        Diary item = it.next();
                        if (!entry.ownerId.equals(item.ownerId) || !entry.role.equals(item.role) || !entry.storyDay.equals(item.storyDay) || (entry.storyDay.isEmpty() && !entry.date.equals(item.date)) || entry.memoryMode != item.memoryMode) continue;
                        if (PlotDiary.linked(entry.sources)!=PlotDiary.linked(item.sources)) continue;
                        if (!item.fullMood().isEmpty()) {
                            if (moods.length() > 0) moods.append("、");
                            moods.append(item.fullMood());
                        }
                        count++;
                        if (first == null) { first = item; continue; }
                        first.content += "\n\n" + item.content;
                        if (first.sources == null || item.sources == null) first.sources = null;
                        else for (int i = 0; i < item.sources.length(); i++) first.sources.put(item.sources.opt(i));
                        it.remove();
                    }
                    if (count < 2) { toast("没有可合并的其他日记"); return; }
                    first.moodHistory = moods.toString();
                    first.mood = DiaryMood.summary(first.moodHistory);
                    writeDiaries(id, latest);
                    toast("已合并 " + count + " 篇日记");
                }).show();
    }

    private void diarySource(String id, int index, Diary entry, boolean rewrite) {
        if (!id.equals(archName())) { toast("请回到原存档"); return; }
        try {
            Role author = null;
            for (Role r : cast) if (!entry.ownerId.isEmpty() && r.uid.equals(entry.ownerId)) author = r;
            if (author == null || (!entry.ownerId.isEmpty() && !entry.ownerId.equals(author.uid))) { toast("原日记作者已移出群聊"); return; }
            JSONArray lines = DiarySource.resolve(personalLog(author), entry.sources, entry.role, true, author.uid);
            if (lines.length() == 0) { toast("没有原文关联，或聊天记录已变化"); return; }
            JSONArray evidence=new PlotDiary(prefs,id,log,author.uid).resolve(entry.sources,false);
            if (!rewrite) {
                StringBuilder text = new StringBuilder();
                for (int i=0;i<evidence.length();i++)
                    text.append("剧情簿 · ").append(evidence.getString(i)).append("\n\n");
                for (int i = 0; i < lines.length(); i++) {
                    JSONObject line = lines.getJSONObject(i);
                    text.append(line.getString("发言者")).append("：").append(line.getString("内容")).append("\n\n");
                }
                newDialog().setTitle("写作时的对话").setMessage(text.toString()).setPositiveButton("关闭", null).show();
                return;
            }
            if (sending || diaryRequest != null) { toast("请等生成结束"); return; }
            if (getKey().isEmpty()) { showSettings(); return; }
            JSONObject body = DiaryPrompt.build(getModel(), entry.role, myName(activeArch), lines, styles(id).optInt(entry.role), entry.storyDay);
            PlotDiary.attach(body,evidence);
            ChatApi.Request request = new ChatApi.Request(getBase(), getKey());
            diaryRequest = request;
            diaryTarget = id;
            toast("正在重新生成日记…");
            new Thread(() -> {
                try {
                    DiaryReply reply = DiaryReply.parse(request.execute(body, null));
                    ui.post(() -> previewRewrite(request, id, index, entry, reply));
                } catch (Exception error) {
                    ui.post(() -> previewRewrite(request, id, index, entry, null));
                }
            }).start();
        } catch (Exception e) { toast("无法读取原始对话"); }
    }

    private void previewRewrite(ChatApi.Request request, String id, int index, Diary entry, DiaryReply reply) {
        if (request != diaryRequest) return;
        diaryRequest = null;
        diaryTarget = null;
        if (isFinishing() || isDestroyed() || !id.equals(archName())) return;
        if (reply == null) { toast("重新生成失败，已保留原日记"); return; }
        newDialog().setTitle("重新生成预览").setMessage((entry.storyDay.isEmpty() ? "" : "剧情日期："+entry.storyDay+"\n")+DiaryText.detail(entry.date, entry.time, reply.mood, reply.content))
                .setNegativeButton("保留原文", null).setPositiveButton("替换", (d, w) -> {
                    List<Diary> latest = readDiaries(id);
                    if (index >= latest.size() || !sameDiary(entry, latest.get(index))) {
                        toast("日记已变化，请重新打开"); return;
                    }
                    latest.get(index).content = reply.content;
                    latest.get(index).mood = reply.mood;
                    latest.get(index).moodHistory = "";
                    writeDiaries(id, latest);
                    toast("已替换日记");
                }).show();
    }

    private void updateDiary(String id, int index, Diary entry, int mode) {
        List<Diary> latest = readDiaries(id);
        if (index < 0 || index >= latest.size() || !sameDiary(latest.get(index), entry)) {
            toast("日记已变化，请重新打开");
            return;
        }
        if (mode < 0) latest.remove(index);
        else latest.get(index).memoryMode = mode;
        writeDiaries(id, latest);
        toast(mode < 0 ? "已删除" : "已更新记忆设置");
    }

    private void pickWriter() {
        if (cast.isEmpty()) { toast("先添加角色"); return; }
        final String[] names = new String[cast.size()];
        for (int i = 0; i < cast.size(); i++) {
            Role role = cast.get(i);
            String pending = DiaryBatch.pendingLabel(log, diaryAnchor(archName(), role.name), role.uid);
            names[i] = role.name + " · " + pending;
        }
        newDialog()
                .setTitle("谁写日记？")
                .setItems(names, (d, which) -> {
                    if (getKey().isEmpty()) { showSettings(); return; }
                    if (sending) { toast("还在回复中…"); return; }
                    if (diaryRequest != null) { toast("正在写日记…"); return; }
                    startDiary(java.util.Collections.singletonList(cast.get(which)), 0);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClearDiaries() {
        String id = archName();
        newDialog()
                .setTitle("清空全部日记？")
                .setMessage("清空后角色会失去这些回忆。" + recovery.notice(id))
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    if (!archiveIdUsed(id)) { toast("原存档已不存在"); return; }
                    cancelDiary(id);
                    recovery.before(id, recoverySource(id), () -> {
                        writeDiaries(id, new ArrayList<Diary>());
                        toast("已清空日记");
                    });
                })
                .show();
    }

    private List<String> memberIds() {
        List<String> ids = new ArrayList<>();
        for (Role member : cast) ids.add(member.uid);
        return ids;
    }

    private java.util.Map<String,String> memberNames() {
        java.util.Map<String,String> names = new java.util.LinkedHashMap<>();
        for (Role member : cast) names.put(member.uid, member.name);
        return names;
    }

    private void showExchanges() {
        newDialog().setTitle("成员互动")
                .setMessage("仅显示当前成员共同可见、同轮相邻且明确称呼彼此的对话，最多 12 组。\n\n"
                        + GroupRelations.exchanges(log, memberNames())).setPositiveButton("关闭", null).show();
    }

    private void showCastMenu() {
        final int n = cast.size();
        final String[] items = new String[n + 4];
        for (int i = 0; i < n; i++) {
            Role r = cast.get(i);
            items[i] = (r.away ? "离场 · " : "● ") + r.name + "（" + r.persona.length() + " 字）";
        }
        items[n]     = "「我」" + (hasMe() ? "（" + myName() + "）" : "（未设置）");
        items[n + 1] = "＋ 手动添加角色";
        items[n + 2] = "＋ 从文件导入";
        items[n + 3] = "成员互动";
        String[] names = new String[n], avatars = new String[n];
        for (int i = 0; i < n; i++) {
            names[i] = cast.get(i).name;
            avatars[i] = "member-" + cast.get(i).uid;
        }
        appearance.profiles(newDialog()
                .setTitle("群成员（" + n + "）"), items, names, avatars, (d, which) -> {
                    if (which < n) showRoleActions(which);
                    else if (which == n) showMeDialog();
                    else if (which == n + 1) addRoleManually();
                    else if (which == n + 2) pickCastFile();
                    else showExchanges();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showRelation(Role role) {
        if (sending) { toast("请等回复结束再调整"); return; }
        RoleDialog.showGroup(this::newDialog, role.name, role.uid, role.profile(), log, memberIds(), value -> {
            if (!cast.contains(role)) return;
            role.relation = value;
            saveCast();
            toast("已保存关系与表达偏好");
        });
    }

    private void addMember(Role role) {
        RoleState initial = RoleState.readDefault();
        initial.turns = RoleState.turnCount(log);
        role.relation = initial.snapshot();
        cast.add(role);
    }

    private void showRoleActions(final int idx) {
        final Role r = cast.get(idx);
        newDialog()
                .setTitle(r.name)
                .setItems(new String[]{"查看 / 编辑人设", r.muted ? "取消静音" : "静音",
                        queuedSpeaker == r ? "取消指定下一位" : "指定为下一位发言", "关系与表达", r.away ? "回到现场" : "暂时离场", "发一条私聊", "移出群聊"}, (d, which) -> {
                    if (!cast.contains(r)) return;
                    if (which == 0) {
                        editRole(cast.indexOf(r));
                    } else if (which == 1) {
                        boolean wasSending = sending;
                        cancelChat();
                        r.muted = !r.muted;
                        if (r.muted && queuedSpeaker == r) queuedSpeaker = null;
                        saveCast();
                        refreshCastBar();
                        renderLog();
                        if (wasSending) offerRetry();
                    } else if (which == 2) {
                        if (sending) { toast("当前回复结束后再指定"); return; }
                        if (r.muted || r.away) { toast("请先回到现场并取消静音"); return; }
                        queuedSpeaker = queuedSpeaker == r ? null : r;
                        refreshCastBar();
                    } else if (which == 3) {
                        showRelation(r);
                    } else if (which == 4) {
                        if (sending) { toast("请等回复结束"); return; }
                        r.away = !r.away;
                        if (queuedSpeaker == r) queuedSpeaker = null;
                        saveCast();
                        refreshCastBar();
                        toast(r.away ? "离场期间的消息不会进入该成员的上下文" : "已回到现场");
                    } else if (which == 5) {
                        privateMessage(r);
                    } else {
                        cancelChat();
                        cancelDiary(archName());
                        if (!retireMember(r)) { toast("无法读取日记，已保留原成员"); return; }
                        cast.remove(r);
                        appearance.removeMember(r.uid);
                        if (queuedSpeaker == r) queuedSpeaker = null;
                        if (!cast.isEmpty()) roundCursor %= cast.size();
                        else roundCursor = 0;
                        saveCast();
                        refreshCastBar();
                        renderLog();
                        toast("已移出：" + r.name);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // Bind old diaries before freeing a name. Keep other members' progress and unknown fields.
    private boolean retireMember(Role role) {
        String id = archName();
        String raw = prefs.getString("diary_" + id, "");
        SharedPreferences.Editor edit = prefs.edit().remove("diaryAnchor_" + id + "_" + role.name);
        try {
            if (!raw.isEmpty()) {
                JSONArray diaries = new JSONArray(raw);
                boolean changed = false;
                for (int i = 0; i < diaries.length(); i++) {
                    JSONObject item = diaries.getJSONObject(i);
                    if (role.name.equals(item.optString("role")) && ChatApi.string(item, "ownerId").isEmpty()) {
                        item.put("ownerId", role.uid);
                        changed = true;
                    }
                }
                if (changed) edit.putString("diary_" + id, diaries.toString());
            }
        } catch (org.json.JSONException invalid) { return false; }
        JSONObject styles = styles(id);
        if (styles.remove(role.name) != null) edit.putString("diaryStyles_" + id, styles.toString());
        edit.apply();
        return true;
    }

    private void editRole(final int idx) {
        final Role r = cast.get(idx);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        TextView l1 = new TextView(this); l1.setText("名字"); l1.setTextSize(13); l1.setTextColor(C_TEXT_SUB);
        box.addView(l1);
        final EditText nameEt = new EditText(this);
        nameEt.setText(r.name);
        nameEt.setBackground(round(C_INPUT_BG, dp(10), 0));
        nameEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(nameEt);

        TextView l2 = new TextView(this); l2.setText("人设"); l2.setTextSize(13); l2.setTextColor(C_TEXT_SUB);
        l2.setPadding(0, dp(10), 0, 0);
        box.addView(l2);
        final EditText pEt = new EditText(this);
        pEt.setText(r.persona);
        pEt.setMinLines(6);
        pEt.setGravity(Gravity.TOP);
        pEt.setBackground(round(C_INPUT_BG, dp(10), 0));
        pEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(pEt);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        newDialog()
                .setTitle("编辑角色")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    final String oldName = r.name == null ? "" : r.name;
                    String nm = nameEt.getText().toString().trim();
                    if (!nm.isEmpty() && !nm.equals(oldName) && hasRole(nm)) {
                        toast("已有同名角色");
                        return;
                    }
                    cancelChat();
                    cancelDiary(archName());
                    if (!nm.isEmpty() && !oldName.equals(nm)) {
                        r.relation = GroupRelations.carry(r.profile(), log, oldName, r.uid, memberIds(), false);
                    }
                    r.name = nm.isEmpty() ? oldName : nm;
                    r.persona = pEt.getText().toString().trim();
                    // 改名必须连带迁移日记归属与写日记锚点，
                    // 否则 recentDiaries 按名字精确匹配会找不到旧日记，角色像突然失忆。
                    if (!oldName.equals(r.name)) migrateRoleName(oldName, r.name, r.uid);
                    saveCast();
                    refreshCastBar();
                    renderLog();
                })
                .show();
    }

    /** 角色改名：本存档里旧名字的日记改挂到新名字，并迁移写日记锚点。 */
    private void migrateRoleName(String oldName, String newName, String uid) {
        if (TextUtils.isEmpty(oldName) || TextUtils.isEmpty(newName) || oldName.equals(newName)) return;
        String aid = archId(activeArch);
        List<Diary> all = readDiaries(aid);
        boolean changed = false;
        for (Diary d : all) {
            if (oldName.equals(d.role) && uid.equals(d.ownerId)) {
                d.role = newName;
                d.ownerId = uid;
                changed = true;
            }
        }
        if (changed) {
            writeDiaries(aid, all);

        }
        JSONObject styles = styles(aid);
        if (styles.has(oldName)) {
            try { styles.put(newName, styles.remove(oldName)); }
            catch (org.json.JSONException ignored) { }
            prefs.edit().putString("diaryStyles_" + aid, styles.toString()).apply();
        }
        String fromKey = "diaryAnchor_" + aid + "_" + oldName;
        if (prefs.contains(fromKey)) {
            int v = prefs.getInt(fromKey, 0);
            prefs.edit().remove(fromKey)
                    .putInt("diaryAnchor_" + aid + "_" + newName, v).apply();
        }
    }

    private boolean outsideAudience(String name) {
        for (Role role : cast) if (name.equals(role.name)) return !chatViewers().contains(role.uid);
        return false;
    }

    private boolean isMuted(String name) {
        for (Role role : cast) if ((role.muted || role.away) && role.name.equals(name)) return true;
        return false;
    }

    private boolean hasRole(String name) {
        for (Role role : cast) if (role.name.equals(name)) return true;
        return false;
    }

    private String availableName(String name) {
        String base = name.isEmpty() ? "角色" + (cast.size() + 1) : name;
        String candidate = base;
        int suffix = 2;
        while (hasRole(candidate)) candidate = base + "（" + suffix++ + "）";
        return candidate;
    }

    private void addRoleManually() {
        int idx = cast.size();
        Role r = new Role();
        r.name = availableName("");
        r.persona = "";
        r.color = ROLE_COLORS[idx % ROLE_COLORS.length];
        addMember(r);
        saveCast();
        refreshCastBar();
        renderLog();
        editRole(cast.size() - 1);
    }

    private void pickCastFile() {
        pickDocument(REQ_PICK_CARD, archName(), "选择角色卡或人设文件");
    }

    private void pickDocument(int request, String id, String label) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        launchDocument(Intent.createChooser(intent, label), request, id);
    }

    private SecureBackup encrypted() {
        return new SecureBackup(this, this::newDialog, "coss", prefs, chatStore, this::loadArchives);
    }

    private void showArchiveBackup() {
        newDialog()
                .setTitle("备份 / 恢复存档")
                .setItems(new String[]{"导出当前存档（JSON）", "从备份恢复为新存档", "导出压缩存档（JSON.GZ）", "本机自动备份与恢复",
                        "加密备份全部存档", "恢复加密备份（创建副本）", "定期备份提醒"}, (dialog, which) -> {
                    if (which == 6) {
                        encrypted().schedule();
                    } else if (which == 5) {
                        pickDocument(SecureBackup.IMPORT,null,"选择加密备份");
                    } else if (which == 4) {
                        if (sending || diaryRequest != null) { toast("请等回复和日记写完再备份"); return; }
                        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/octet-stream");
                        intent.putExtra(Intent.EXTRA_TITLE, "coss-all.csb");
                        launchDocument(intent,SecureBackup.EXPORT,null);
                    } else if (which == 3) {
                        recovery.show(archName(), this::previewArchiveBackup);
                    } else if (which == 1) {
                        pickDocument(REQ_IMPORT_ARCHIVE, null, "选择 JSON 或 JSON.GZ 存档");
                    } else {
                        boolean gzip = which == 2;
                        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType(gzip ? "application/gzip" : "application/json");
                        String filename = archTitle(activeArch).replaceAll("[/\\\\:*?\"<>|]", "_");
                        intent.putExtra(Intent.EXTRA_TITLE, "coss-" + filename + "-backup.json" + (gzip ? ".gz" : ""));
                        launchDocument(intent, gzip ? REQ_EXPORT_COMPRESSED : REQ_EXPORT_ARCHIVE, archName());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private ArchiveRecovery.Source recoverySource(String id) {
        return recoverySource(id, false);
    }

    private ArchiveRecovery.Source recoverySource(String id, boolean metadataOnly) {
        // Only touch the live archive list on the UI thread.
        for (int index = 0; index < archives.length(); index++) {
            if (!archId(index).equals(id)) continue;
            String metadata = archives.optJSONObject(index).toString();
            if (metadataOnly) return () -> ArchiveBackup.metadata("coss", new JSONObject(metadata), prefs, id);
            return () -> ArchiveBackup.capture("coss", new JSONObject(metadata), prefs, id, chatStore);
        }
        return () -> { throw new org.json.JSONException("原存档已不存在"); };
    }

    private void writeArchiveBackup(Uri uri, String id, boolean gzip) {
        if (id == null || !archiveIdUsed(id)) { toast("原存档已不存在"); return; }
        new ArchiveTransfer(this, this::newDialog, "导出存档").export(uri, recoverySource(id, true), gzip, chatStore, id);
    }

    private void readArchiveBackup(Uri uri) {
        new ArchiveTransfer(this, this::newDialog, "读取存档").read(uri, "coss", this::previewArchiveBackup);
    }

    private void previewArchiveBackup(JSONObject backup) {
        if (isFinishing() || isDestroyed()) return;
        String name = emptyTo(ChatApi.string(backup, "name"), "存档");
        int messages = backup.optJSONArray("messages").length();
        int diaries = backup.optJSONArray("diaries").length();
        JSONArray roles = backup.optJSONArray("roles");
        String summary = "「" + name + "」\n聊天 " + messages + " 条 · 日记 " + diaries + " 篇"
                + (roles == null ? "" : " · 成员 " + roles.length() + " 位");
        newDialog().setTitle("恢复存档")
                .setMessage(summary)
                .setNegativeButton("取消", null)
                .setPositiveButton("创建副本", (dialog, which) -> restoreArchiveBackup(backup, name))
                .show();
    }

    private void branch(JSONObject message) {
        if (sending || archName().equals(diaryTarget)) { toast("请等当前生成结束"); return; }
        int end = message == null ? log.size() : log.indexOf(message) + 1;
        if (message != null && end == 0) { toast("消息已变化"); return; }
        String source = archName();
        boolean full = end == log.size();
        PlotBranch.ask(this::newDialog, archTitle(activeArch) + (full ? " · 副本" : " · 分支 " + end), full, title -> {
            if (!source.equals(archName())) return;
            try {
                JSONObject backup = ArchiveBackup.capture("coss", archives.getJSONObject(activeArch), prefs, source, chatStore);
                restoreArchiveBackup(PlotBranch.fork(backup, end), title, true);
                offerRetry();
            } catch (Exception e) { toast("创建分支失败：" + e.getMessage()); }
        });
    }

    private void restoreArchiveBackup(JSONObject backup, String name) {
        JSONArray messages = backup.optJSONArray("messages");
        if (messages.length() >= ChatStore.THRESHOLD) {
            new ArchiveTransfer(this, this::newDialog, "创建存档副本").stage(chatStore, messages,
                    token -> restoreArchiveBackup(backup, name + "（导入）", false, token));
        } else restoreArchiveBackup(backup, name + "（导入）", false);
    }

    private void restoreArchiveBackup(JSONObject backup, String name, boolean branch) {
        restoreArchiveBackup(backup, name, branch, null);
    }

    private void restoreArchiveBackup(JSONObject backup, String name, boolean branch, String token) {
        try {
            String id = newArchiveId();
            JSONObject entry = new JSONObject().put("id", id).put("name", name);

            SharedPreferences.Editor edit = prefs.edit();
            ArchiveBackup.restore(backup, id, edit, token);
            if (branch) PlotStore.inherit(edit,id,prefs,archName());
            archives.put(entry);
            edit.putString("archives", archives.toString()).apply();
            switchArchive(archives.length() - 1);
            toast(PlotStore.enabled(prefs,id) ? "已创建存档副本" : "已创建副本，剧情簿暂不带入对话，请先核对");
        } catch (org.json.JSONException e) {
            toast("无法恢复存档：" + e.getMessage());
        }
    }

    private void launchDocument(Intent intent, int request, String id) {
        pendingDocumentId = id;
        pendingDocumentRequest = request;
        try {
            startActivityForResult(intent, request);
        } catch (Exception e) {
            pendingDocumentId = null;
            pendingDocumentRequest = 0;
            toast("没有可用的文件选择器");
        }
    }

    private void loadDraft() {
        input.setText(prefs.getString(ChatDraft.key(archName()), ""));
        input.setSelection(input.length());
    }

    private void saveDraft() {
        ChatDraft.save(prefs, archName(), input.getText().toString());
    }

    @Override
    protected void onPause() {
        if (sending && activeFlow!=null) activeFlow.checkpoint(true);
        saveDraft();
        privacy.pause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        privacy.save(state);
        appearance.save(state);
        state.putString("documentId", pendingDocumentId);
        state.putInt("documentRequest", pendingDocumentRequest);
        state.putString("documentLayer", pendingLayer);
        saveDraft();
    }

    private void writeDiaryExport(Uri uri, String id) {
        List<JSONObject> entries = diaryExportEntries(id);
        if (entries.isEmpty()) { toast("没有可导出的内容"); return; }
        new Thread(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new java.io.IOException("无法打开文件");
                out.write(DiaryText.export(entries).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (Exception e) {
                ui.post(() -> { if (!isDestroyed()) toast("导出失败：" + e.getMessage()); });
                return;
            }
            ui.post(() -> { if (!isDestroyed()) toast("已导出 " + entries.size() + " 篇日记"); });
        }).start();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (privacy.result(request, result)) return;
        if (appearance.result(request, result, data)) return;
        if (request != pendingDocumentRequest) return;
        String id = pendingDocumentId;
        String layer = pendingLayer;
        pendingDocumentId = null;
        pendingDocumentRequest = 0;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request == SecureBackup.EXPORT || request == SecureBackup.IMPORT) {
            encrypted().begin(data.getData(),request == SecureBackup.EXPORT,archives);
            return;
        }
        if (request == REQ_IMPORT_ARCHIVE) {
            readArchiveBackup(data.getData());
            return;
        }
        if (request == REQ_EXPORT_ARCHIVE || request == REQ_EXPORT_COMPRESSED) {
            writeArchiveBackup(data.getData(), id, request == REQ_EXPORT_COMPRESSED);
            return;
        }
        if (id == null || !archiveIdUsed(id)) { toast("原存档已不存在"); return; }
        Uri uri = data.getData();
        if (request == REQ_EXPORT_DIARY) {
            writeDiaryExport(uri, id);
            return;
        }
        new Thread(() -> {
            final String text;
            final List<Diary> diaries = new ArrayList<>();
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                String raw = TextFiles.read(in);
                text = request == REQ_PICK_SCENE ? extractScene(raw) : raw;
                if (request == REQ_PICK_DIARY) {
                    for (JSONObject entry : DiaryText.parse(raw)) diaries.add(Diary.from(entry));
                }
            } catch (Exception e) {
                ui.post(() -> { if (!isDestroyed()) toast("读取文件失败：" + e.getMessage()); });
                return;
            }
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!archiveIdUsed(id)) { toast("原存档已不存在"); return; }
                if (request == REQ_PICK_SCENE) {
                    applyImportedLayer(layer, id, text);
                } else if (!id.equals(archName())) {
                    toast("存档已切换，请回到原存档重新导入");
                } else if (request == REQ_PICK_CARD) {
                    importCards(text);
                } else if (request == REQ_PICK_DIARY) {
                    confirmDiaryImport(id, diaries);
                }
            });
        }).start();
    }

    /** 支持 chara_card_v2、原版导出多档、简单结构。 */
    private void importCards(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) { toast("文件是空的"); return; }
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            importPlainText(trimmed);
            return;
        }
        final List<Card> cards = new ArrayList<>();
        try {
            for (JSONObject card : CardFiles.read(trimmed)) cards.add(Card.from(card));
        } catch (org.json.JSONException e) {
            toast("角色卡 JSON 格式无效");
            return;
        }
        if (cards.isEmpty()) { toast("没找到可用角色卡"); return; }

        final String[] labels = new String[cards.size()];
        final boolean[] checked = new boolean[cards.size()];
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i);
            labels[i] = (TextUtils.isEmpty(c.name) ? ("角色" + (i + 1)) : c.name)
                      + "（" + c.description.length() + " 字）";
            checked[i] = true;
        }
        newDialog()
                .setTitle("加入群聊（共 " + cards.size() + " 个）")
                .setMultiChoiceItems(labels, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton("取消", null)
                .setPositiveButton("加入", (d, w) -> {
                    int added = 0;
                    for (int i = 0; i < cards.size(); i++) {
                        if (!checked[i]) continue;
                        Card c = cards.get(i);
                        Role r = new Role();
                        r.name = availableName(c.name);
                        r.persona = c.buildPersona();
                        r.color = ROLE_COLORS[cast.size() % ROLE_COLORS.length];
                        addMember(r);
                        added++;
                    }
                    saveCast();
                    refreshCastBar();
                    renderLog();
                    toast("已加入 " + added + " 个角色");
                })
                .show();
    }

    /** 导入纯文本作为群成员。行首「名字：」形式会被当成分隔符。 */
    private void importPlainText(final String text) {
        String guess = guessName(text);
        final EditText et = new EditText(this);
        et.setText(guess);
        et.setHint("角色名字");
        et.setSelection(et.getText().length());

        String preview = text.length() > 300 ? text.substring(0, 300) + "\u2026" : text;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));
        TextView label = new TextView(this);
        label.setText("角色名字");
        label.setTextSize(13);
        label.setTextColor(C_TEXT_SUB);
        box.addView(label);
        box.addView(et);
        TextView pv = new TextView(this);
        pv.setText("共 " + text.length() + " 字\n\n" + preview);
        pv.setTextSize(12);
        pv.setTextColor(C_TEXT_SUB);
        pv.setPadding(0, dp(12), 0, 0);
        box.addView(pv);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        newDialog()
                .setTitle("以纯文本加入群聊")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("加入", (d, w) -> {
                    String nm = et.getText().toString().trim();
                    Role r = new Role();
                    r.name = availableName(nm);
                    r.persona = text;
                    r.color = ROLE_COLORS[cast.size() % ROLE_COLORS.length];
                    addMember(r);
                    saveCast();
                    refreshCastBar();
                    renderLog();
                    toast("已加入：" + r.name);
                })
                .show();
    }

    /** 从文本里猜角色名。 */
    private String guessName(String t) {
        String head = t.length() > 800 ? t.substring(0, 800) : t;
        String q = "\"";
        String[] pats = {
                "你扮演「([^」]{1,20})」",
                "你扮演" + q + "([^" + q + "]{1,20})" + q,
                "你是「([^」]{1,20})」",
                "^#\\s*([^\\n]{1,20})$",
                "角色名[\\uff1a:]\\s*([^\\n]{1,20})",
                "姓名[\\uff1a:]\\s*([^\\n]{1,20})",
        };
        for (String p : pats) {
            try {
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile(p, java.util.regex.Pattern.MULTILINE).matcher(head);
                if (m.find()) {
                    String v = m.group(1).trim();
                    if (!v.isEmpty() && v.length() <= 20) return v;
                }
            } catch (Exception ignored) { }
        }
        return "";
    }

    static class Card {
        String name = "", description = "", personality = "", scenario = "";
        String firstMes = "", mesExample = "", notes = "";

        static Card from(JSONObject d) {
            Card c = new Card();
            c.name        = ChatApi.string(d, "name").trim();
            c.description = CardFiles.description(d);
            c.personality = ChatApi.string(d, "personality");
            c.scenario    = ChatApi.string(d, "scenario");
            c.firstMes    = ChatApi.string(d, "first_mes");
            c.mesExample  = ChatApi.string(d, "mes_example");
            c.notes       = ChatApi.string(d, "creator_notes");
            return c;
        }

        String buildPersona() {
            StringBuilder sb = new StringBuilder();
            if (!TextUtils.isEmpty(description)) sb.append(description).append("\n\n");
            if (!TextUtils.isEmpty(personality)) sb.append("【性格】").append(personality).append("\n\n");
            if (!TextUtils.isEmpty(scenario))    sb.append("【场景】").append(scenario).append("\n\n");
            if (!TextUtils.isEmpty(notes))       sb.append("【创作要点】").append(notes);
            return sb.toString().trim();
        }
    }

    // ================= 日记导入 =================

    private void pickDiaryFile() {
        pickDocument(REQ_PICK_DIARY, archName(), "选择日记文件");
    }

    private void confirmDiaryImport(String id, List<Diary> got) {
        if (got.isEmpty()) { toast("\u6ca1\u89e3\u6790\u51fa\u65e5\u8bb0"); return; }
        chooseDiaryOwner(id, got);
    }

    private void chooseDiaryOwner(String id, List<Diary> entries) {
        boolean missingOwner = false;
        for (Diary diary : entries) missingOwner |= diary.role.isEmpty();
        if (!missingOwner) {
            newDialog().setTitle("导入 " + entries.size() + " 篇日记？").setMessage("按署名关联当前同名角色，日记可能用于该角色的私聊。请先核对作者。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("导入", (d, w) -> appendDiaries(id, entries, ""))
                    .show();
            return;
        }
        if (cast.isEmpty()) { toast("请先添加成员，再分配未署名的日记"); return; }
        String[] names = new String[cast.size()];
        for (int i = 0; i < cast.size(); i++) names[i] = cast.get(i).name;
        newDialog()
                .setTitle("未署名的日记归谁？")
                .setItems(names, (d, which) -> appendDiaries(id, entries, names[which]))
                .setNegativeButton("取消", null)
                .show();
    }

    private void appendDiaries(String id, List<Diary> entries, String owner) {
        if (!archiveIdUsed(id)) { toast("原存档已不存在"); return; }
        if (!owner.isEmpty() && (!id.equals(archName()) || !hasRole(owner))) {
            toast("原存档或角色已变化，请重新导入");
            return;
        }
        List<Diary> saved = readDiaries(id);
        List<Role> recipients = readCast(id);
        for (Diary diary : entries) {
            if (diary.role.isEmpty()) diary.role = owner;
            for (Role member : recipients) {
                if (member.name.equals(diary.role)) { diary.ownerId = member.uid; break; }
            }
            saved.add(diary);
        }
        writeDiaries(id, saved);
        toast("已导入 " + entries.size() + " 篇日记");
    }

    private void pickLayerFile(String layer, String aid) {
        pendingLayer = layer;
        pickDocument(REQ_PICK_SCENE, aid, "world".equals(layer) ? "选择世界观文件" : "选择场景文件");
    }

    /**
     * 从文件提取场景文本。支持：
     *   1. 纯文本（.txt / .md）—— 原样当作场景
     *   2. chara_card_v2 的 scenario 字段
     *   3. World Info / lorebook：{"entries":[{...key,content...}]}
     *   4. 数组形式的条目列表
     */
    private String extractScene(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return "";

        // 不像 JSON 就当纯文本
        if (!(t.startsWith("{") || t.startsWith("["))) return t;

        try {
            if (t.startsWith("{")) {
                JSONObject root = new JSONObject(t);

                // chara_card_v2
                JSONObject d = root.optJSONObject("data");
                if (d != null) {
                    String sc = ChatApi.string(d, "scenario");
                    if (!TextUtils.isEmpty(sc)) return sc;
                }
                String sc2 = root.optString("scenario", "");
                if (!TextUtils.isEmpty(sc2)) return sc2;

                // World Info / lorebook
                JSONObject entries = root.optJSONObject("entries");
                if (entries != null) {
                    StringBuilder sb = new StringBuilder();
                    Iterator<String> it = entries.keys();
                    while (it.hasNext()) {
                        JSONObject e = entries.optJSONObject(it.next());
                        if (e == null) continue;
                        String content = e.optString("content", "");
                        if (TextUtils.isEmpty(content)) content = e.optString("text", "");
                        if (TextUtils.isEmpty(content)) continue;
                        String keys = "";
                        JSONArray ka = e.optJSONArray("key");
                        if (ka != null) {
                            StringBuilder kb = new StringBuilder();
                            for (int i = 0; i < ka.length(); i++) {
                                if (kb.length() > 0) kb.append("\u3001");
                                kb.append(ka.optString(i, ""));
                            }
                            keys = kb.toString();
                        }
                        if (!keys.isEmpty()) sb.append("\u3010").append(keys).append("\u3011\n");
                        sb.append(content).append("\n\n");
                    }
                    if (sb.length() > 0) return sb.toString().trim();
                }

                // 通用：找常见字段名
                for (String k : new String[]{"scene", "setting", "world", "description", "content", "text"}) {
                    String v = root.optString(k, "");
                    if (!TextUtils.isEmpty(v)) return v;
                }
            } else {
                JSONArray arr = new JSONArray(t);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    Object o = arr.opt(i);
                    if (o instanceof String) {
                        sb.append(o).append("\n\n");
                    } else if (o instanceof JSONObject) {
                        JSONObject e = (JSONObject) o;
                        String content = e.optString("content", "");
                        if (TextUtils.isEmpty(content)) content = e.optString("text", "");
                        if (TextUtils.isEmpty(content)) continue;
                        String names = e.optString("name", "");
                        if (TextUtils.isEmpty(names)) names = e.optString("key", "");
                        if (!TextUtils.isEmpty(names)) sb.append("\u3010").append(names).append("\u3011\n");
                        sb.append(content).append("\n\n");
                    }
                }
                if (sb.length() > 0) return sb.toString().trim();
            }
        } catch (Exception e) {
            // 解析失败就回退为纯文本
            return t;
        }
        return t;
    }

    /** 导入场景后让用户确认。 */
    private void applyImportedLayer(String layer, String id, String content) {
        boolean isWorld = "world".equals(layer);
        String title = isWorld ? "世界观" : "场景";
        if (TextUtils.isEmpty(content)) { toast("没有提取到内容"); return; }
        String preview = content.length() > 500 ? content.substring(0, 500) + "…" : content;
        newDialog()
                .setTitle("导入" + title + "（" + content.length() + " 字）")
                .setMessage(preview)
                .setNegativeButton("取消", null)
                .setPositiveButton("导入", (d, w) -> {
                    if (!archiveIdUsed(id)) { toast("原存档已不存在"); return; }
                    prefs.edit().putString((isWorld ? "world_" : "scene_") + id, content).apply();
                    toast(title + "已导入");
                })
                .show();
    }

    // ================= 模式 =================

    private void showModeMenu() {
        final String[] items = {
                (roundRobin ? "● " : "○ ") + "逐轮：每次只叫一个人接话",
                (roundRobin ? "○ " : "● ") + "台前：模型自己决定谁接、可多人"
        };
        newDialog()
                .setTitle("发言模式")
                .setItems(items, (d, which) -> {
                    roundRobin = (which == 0);
                    roundCursor = 0;
                    roundOrderRevision++;
                    prefs.edit().putBoolean("roundRobin", roundRobin).apply();
                    refreshCastBar();
                    toast(roundRobin ? "已切换：逐轮" : "已切换：台前");
                })
                .setNeutralButton("新一轮", (d, w) -> {
                    roundCursor = 0;
                    roundOrderRevision++;
                    toast("已重置发言人顺序");
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    // ================= 设置 =================

    private void showSettings() {
        final boolean wasDark = isDarkMode();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int inset = dp(glass.active() ? 12 : 20);
        page.setPadding(inset, dp(12), inset, dp(4));
        LinearLayout box = GlassSettings.section(glass, page, "外观与隐私");
        GlassSettings design = new GlassSettings(glass, box, this::newDialog);

        android.widget.Button style = new android.widget.Button(this);
        style.setText("聊天外观");
        box.addView(style);
        style.setOnClickListener(v -> {
            if (sending) { toast("请等回复结束再调整外观"); return; }
            java.util.Map<String, String> members = new java.util.LinkedHashMap<>();
            for (Role member : cast) members.put("member-" + member.uid, member.name);
            appearance.show(this::newDialog, members);
        });

        android.widget.CheckBox darkCb = new android.widget.CheckBox(this);
        darkCb.setText("深色模式");
        darkCb.setTextSize(14);
        darkCb.setTextColor(C_TEXT_MAIN);
        darkCb.setChecked(isDarkMode());
        darkCb.setPadding(0, dp(12), 0, dp(4));
        box.addView(darkCb);

        android.widget.CheckBox compact=FocusBar.setting(box,prefs,C_TEXT_MAIN);
        privacy.addSettings(box, this::newDialog);
        TextView backupHint = new TextView(this);
        backupHint.setText("已关闭系统备份。换机或卸载前，请在「存档 → 备份 / 恢复存档」导出。");
        backupHint.setTextColor(C_TEXT_SUB);
        backupHint.setTextSize(13);
        box.addView(backupHint);
        box = GlassSettings.section(glass, page, "模型服务");
        final EditText keyEt   = field(box, "API Key", getKey(), true);
        final EditText baseEt  = field(box, "Base URL", getBase(), false);
        ApiVault.bind(prefs, baseEt, keyEt);
        final EditText modelEt = field(box, "模型", getModel(), false);
        ChatOptions tuning = new ChatOptions(box, prefs);
        android.widget.Button testButton = new android.widget.Button(this);
        testButton.setText("测试连接");
        box.addView(testButton);
        TextView connectionStatus = new TextView(this);
        connectionStatus.setTextColor(C_TEXT_SUB);
        connectionStatus.setText(ChatApi.ADDRESS_HINT);
        connectionStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(connectionStatus);
        testButton.setOnClickListener(v -> {
            String base = emptyTo(baseEt.getText().toString(), DEF_BASE);
            String key = keyEt.getText().toString().trim();
            String model = emptyTo(modelEt.getText().toString(), DEF_MODEL);
            if (!ChatApi.canUseBase(base, android.os.Build.VERSION.SDK_INT)) {
                connectionStatus.setText(ChatApi.ADDRESS_ERROR);
                return;
            }
            testButton.setEnabled(false);
            connectionStatus.setText("正在测试…");
            new Thread(() -> {
                String result = ChatApi.testConnection(base, key, model);
                ui.post(() -> {
                    if (isFinishing() || isDestroyed() || !testButton.isAttachedToWindow()) return;
                    connectionStatus.setText(result);
                    testButton.setEnabled(true);
                });
            }).start();
        });
        box = GlassSettings.section(glass, page, "记忆与日记");
        final EditText memEt   = field(box, "回忆条数（每次带几篇日记，默认 5）",
                String.valueOf(prefs.getInt("memoryCount", 5)), false);
        final EditText everyEt = field(box, "自动写日记间隔（每几轮，默认 6）",
                String.valueOf(prefs.getInt("diaryEvery", 6)), false);

        android.widget.CheckBox autoCb = new android.widget.CheckBox(this);
        autoCb.setText("自动写日记");
        autoCb.setTextSize(14);
        autoCb.setTextColor(C_TEXT_MAIN);
        autoCb.setChecked(prefs.getBoolean("autoDiary", true));
        autoCb.setPadding(0, dp(12), 0, dp(4));
        box.addView(autoCb);
        android.widget.CheckBox splitCb = new android.widget.CheckBox(this);
        splitCb.setText("自动日记遇到剧情换日时提前写上一篇（可能增加 API 调用）");
        splitCb.setTextSize(14);
        splitCb.setTextColor(C_TEXT_MAIN);
        splitCb.setChecked(prefs.getBoolean("diaryOnDayChange",false));
        box.addView(splitCb);
        android.widget.CheckBox recap = new android.widget.CheckBox(this);
        recap.setText("动态剧情回顾（从旧消息中选出最多 5 条原话，随聊天发送）");
        recap.setTextSize(14);
        recap.setTextColor(C_TEXT_MAIN);
        recap.setChecked(prefs.getBoolean(StoryRecall.ENABLED, false));
        box.addView(recap);
        box = GlassSettings.section(glass, page, "聊天与回复");
        android.widget.CheckBox guestCb = new android.widget.CheckBox(this);
        guestCb.setText("允许场景人物临时出场");
        guestCb.setTextSize(14);
        guestCb.setTextColor(C_TEXT_MAIN);
        guestCb.setChecked(prefs.getBoolean("guestEnabled", true));
        guestCb.setPadding(0, dp(12), 0, dp(4));
        box.addView(guestCb);

        TextView sanLabel = new TextView(this);
        sanLabel.setText("上下文净化（只在发给模型的历史里剔掉口头禅，存档不受影响）");
        sanLabel.setTextSize(13);
        sanLabel.setTextColor(C_TEXT_SUB);
        sanLabel.setPadding(0, dp(14), 0, dp(4));
        box.addView(sanLabel);

        final String[] sanNames = {"关闭", "整句（推荐）", "密集（整条丢弃）"};
        final int[] sanValues = {SANITIZE_OFF, SANITIZE_SENTENCE, SANITIZE_AGGRESSIVE};
        int curSan = sanitizeLevel();
        int curIdx = 1;
        for (int i = 0; i < sanValues.length; i++) if (sanValues[i] == curSan) curIdx = i;
        final int[] chosenSan = {curIdx};
        android.widget.RadioGroup sanGroup = new android.widget.RadioGroup(this);
        sanGroup.setOrientation(android.widget.RadioGroup.VERTICAL);
        for (int i = 0; i < sanNames.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(sanNames[i]);
            rb.setTextSize(14);
            rb.setId(i);
            rb.setChecked(i == curIdx);
            sanGroup.addView(rb);
        }
        sanGroup.setOnCheckedChangeListener((g, id) -> chosenSan[0] = id);
        box.addView(sanGroup);

        android.widget.CheckBox checks = review.setting(box, C_TEXT_MAIN);
        android.widget.RadioGroup pace = ChatControls.pace(box, C_TEXT_MAIN, prefs.getInt("pace", 1));

        ScrollView wrapper = new ScrollView(this);
        wrapper.addView(page);

        AlertDialog dialog = newDialog()
                .setTitle("设置")
                .setView(wrapper)
                .setNeutralButton("清空记录", (d, w) -> {
                    confirmClearLog();
                })
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String base = emptyTo(baseEt.getText().toString(), DEF_BASE);
            if (!ChatApi.canUseBase(base, android.os.Build.VERSION.SDK_INT)) {
                baseEt.setError(ChatApi.ADDRESS_ERROR);
                baseEt.requestFocus();
                return;
            }
            int mem = parseInt(memEt.getText().toString(), 5, 0, 30);
            int every = parseInt(everyEt.getText().toString(), 6, 1, 100);
            boolean themeChanged = compact.isChecked()!=prefs.getBoolean(FocusBar.KEY,false) || design.changed() || darkCb.isChecked() != wasDark;
            if (themeChanged && sending) {
                toast("请等回复结束再切换界面风格");
                return;
            }
            SharedPreferences.Editor options = prefs.edit();
            if (!tuning.save(options)) return;
            String entered = keyEt.getText().toString().trim();
            if (!ApiVault.save(options, base, entered)
                    && !(base.equals(getBase()) && entered.equals(prefs.getString("key","")))) {
                keyEt.setError("无法安全保存密钥，请解锁设备后重试");
                keyEt.requestFocus();
                return;
            }
            design.save(options)
                    .putString("base", base)
                    .putString("model", emptyTo(modelEt.getText().toString(), DEF_MODEL))
                    .putInt("memoryCount", mem)
                    .putInt("diaryEvery", every)
                    .putBoolean("autoDiary", autoCb.isChecked())
                    .putBoolean("diaryOnDayChange",splitCb.isChecked())
                    .putBoolean(StoryRecall.ENABLED, recap.isChecked())
                    .putBoolean(ReplyReview.AUTO, checks.isChecked())
                    .putBoolean(FocusBar.KEY, compact.isChecked())
                    .putInt("pace", pace.getCheckedRadioButtonId() - 100)
                    .putBoolean("guestEnabled", guestCb.isChecked())
                    .putInt("sanitizeLevel", sanValues[chosenSan[0]])
                    .putBoolean("darkMode", darkCb.isChecked())
                    .apply();
            toast("已保存");
            if (themeChanged) recreate();
            else if (!sending) showChoices();
            dialog.dismiss();
        });
    }

    private void confirmClearLog() {
        newDialog().setTitle("清空聊天、消息收藏、剧情簿和时间线，保留关系、表达偏好、长期记忆和日记？")
                .setMessage(recovery.notice(archName()).trim())
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    cancelChat();
                    String aid = archName();
                    cancelDiary(aid);
                    recovery.before(aid, recoverySource(aid), () -> {
                        SharedPreferences.Editor edit = prefs.edit();
                        PlotStore.clear(edit,aid).remove("timeline_" + aid);
                        removeDiaryAnchors(aid, edit);
                        JSONArray members = new JSONArray();
                        for (Role role : cast) {
                            Role copy = Role.from(role.toJson());
                            copy.sinceDiary = 0;
                            copy.relation = GroupRelations.carry(role.profile(), log, role.name, role.uid, memberIds(), true);
                            members.put(copy.toJson());
                        }
                        edit.putString("cast_" + aid, members.toString());
                        if (!chatStore.startFresh(aid, edit)) {
                            toast("无法读取日记，已保留原聊天");
                            return;
                        }
                        loadCast();
                        roundCursor = 0;
                        log.clear();
                        renderLog();
                        toast("已清空聊天记录");
                    });
                })
                .show();
    }

    private EditText field(LinearLayout p, String label, String val, boolean secret) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setTextColor(C_TEXT_SUB);
        tv.setPadding(0, dp(10), 0, dp(4));
        p.addView(tv);

        EditText et = new EditText(this);
        et.setText(val);
        et.setTextSize(15);
        et.setTextColor(C_TEXT_MAIN);
        et.setBackground(round(C_INPUT_BG, dp(10), 0));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (secret) et.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        p.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private static String emptyTo(String v, String def) {
        v = v == null ? "" : v.trim();
        return v.isEmpty() ? def : v;
    }

    /** 解析整数并夹到 [min,max]，失败返回 def。 */
    private static int parseInt(String s, int def, int min, int max) {
        try {
            int v = Integer.parseInt(s.trim());
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) { return def; }
    }

    private void toast(String s) {
        if (privacy == null || !privacy.locked()) Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void cancelChat() {
        if (review != null) review.cancel();
        requestGeneration++;
        generatingChoice = false;
        removePreview();
        if (chatRequest != null) chatRequest.cancel();
        chatRequest = null; activeFlow=null;
        setSending(false);
        removeTyping();
    }

    private void cancelDiary(String id) {
        if (diaryRequest != null && (id == null || id.equals(diaryTarget))) {
            diaryRequest.cancel();
            diaryRequest = null;
            diaryTarget = null;
        }
    }

    @Override
    protected void onDestroy() {
        navigator.reset();
        cancelChat();
        cancelDiary(null);
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (privacy.back()) return;
        if (navigator.active()) {
            navigator.latest();
            return;
        }
        if (sending) {
            stopReply();
            return;
        }
        if (appearance.leave()) return;
        super.onBackPressed();
    }
}
