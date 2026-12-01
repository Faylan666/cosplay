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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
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

    // ---- 配色：浅色 / 深色两套，由 applyTheme() 在 onCreate 里赋值 ----
    static final int THEME_LIGHT = 0;
    static final int THEME_DARK  = 1;

    /** 角色默认色（与主题无关，用于 Role.from 这种静态解析）。 */
    static final int ROLE_DEFAULT_COLOR = 0xFF6B7FB8;

    int C_PRIMARY, C_PRIM_DARK, C_TEXT_MAIN, C_TEXT_SUB,
        C_BORDER, C_BG_PAGE, C_BG_CARD, C_NARRATOR, C_INPUT_BG, C_HINT;

    private void applyTheme() {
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
        return new AlertDialog.Builder(this, theme);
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

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // 群成员
    private final List<Role> cast = new ArrayList<>();
    // 聊天记录：{"role":"user"|"assistant"|"narrator","name":"","content":""}
    /** 每次请求只带最近这么多条历史（存档仍保存全量）。 */
    private static final int HIST_WINDOW = 24;

    private final List<JSONObject> log = new ArrayList<>();

    private LinearLayout msgContainer;
    private ScrollView scroll;
    private EditText input;
    private ImageButton sendBtn;
    private TextView titleView;
    private TextView castBar;
    private View typingRow;

    private volatile HttpURLConnection activeConn;
    /** 设置框里的场景输入框（导入后回填用） */
    private EditText sceneFieldRef;
    /** 待导入的分层：world / scene。 */
    private String pendingLayer = "scene";
    /** 导入目标存档；-1 表示当前存档。 */
    private int pendingArchForImport = -1;
    /** 导入后要回填的输入框。 */
    private EditText pendingTargetField;
    private volatile boolean sending = false;
    /** 请求/界面代次。切换、删除存档或中断后，旧回调不再落库或刷新界面。 */
    private volatile int requestGeneration = 0;
    /** 写日记任务锁与目标存档，避免自动、手动、切存档时相互覆盖。 */
    private volatile boolean diaryBusy = false;
    private volatile int diaryArchive = -1;
    /** 与当前发言请求绑定的成员快照，移除成员不会使轮次计算越界。 */
    private List<Role> requestCast = new ArrayList<>();

    private boolean roundRobin = true;      // true=逐轮模式，false=台前模式
    private int     roundCursor = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("coss", MODE_PRIVATE);
        applyTheme();
        loadArchives();
        migrateLayersScoped();
        migrateMe();
        loadCast();
        loadLog();
        loadDiaries();
        roundRobin = prefs.getBoolean("roundRobin", true);
        buildUi();
        renderLog();
        if (getKey().isEmpty()) {
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showSettings();
            });
        }
    }

    // ================= 数据 =================

    static class Role {
        String name = "";
        String persona = "";
        int color;
        /** 未读入回忆前该角色积累的对话条数，用于判断要不要写日记。 */
        int sinceDiary = 0;

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("name", name);
                o.put("persona", persona);
                o.put("color", color);
                o.put("sinceDiary", sinceDiary);
                return o;
            } catch (Exception e) { return new JSONObject(); }
        }

        static Role from(JSONObject o) {
            Role r = new Role();
            r.name = o.optString("name", "");
            r.persona = o.optString("persona", "");
            r.color = o.optInt("color", ROLE_DEFAULT_COLOR);
            r.sinceDiary = o.optInt("sinceDiary", 0);
            return r;
        }
    }

    /** 一条日记。字段对齐原版导出格式。 */
    static class Diary {
        String role = "";       // 谁写的
        String date = "";       // yyyy-MM-dd
        String time = "";       // HH:mm:ss
        String content = "";    // 正文
        String mood = "";       // 情绪

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("role", role);
                o.put("date", date);
                o.put("time", time);
                o.put("content", content);
                o.put("mood", mood);
                return o;
            } catch (Exception e) { return new JSONObject(); }
        }

        static Diary from(JSONObject o) {
            Diary d = new Diary();
            d.role = o.optString("role", "");
            d.date = o.optString("date", "");
            d.time = o.optString("time", "");
            d.content = o.optString("content", "");
            d.mood = o.optString("mood", "");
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
            persistArchives();
            for (String k : new String[]{"cast", "log", "diaries"}) {
                String v = prefs.getString(k, "");
                if (TextUtils.isEmpty(v)) continue;
                String nk = k.equals("diaries") ? "diary_" + DEF_ARCH : k + "_" + DEF_ARCH;
                prefs.edit().putString(nk, v).remove(k).apply();
            }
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
            String s = prefs.getString("log_" + archId(i), "");
            if (TextUtils.isEmpty(s)) return 0;
            return new JSONArray(s).length();
        } catch (Exception e) { return 0; }
    }

    private void switchArchive(int idx) {
        if (idx == activeArch || idx < 0 || idx >= archives.length()) return;
        requestGeneration++;
        if (activeConn != null) {
            HttpURLConnection old = activeConn;
            new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
        }
        sending = false;
        // 不要在这里 saveDiaries()：日记是 writeDiary 直接写存储的，内存 diaries 是旧快照，
        // 写回会把刚写好的那篇整篇抹掉（且日记锚点已推进，重写不回来）。
        saveCast(); saveLog();
        activeArch = idx;
        persistArchives();
        roundCursor = 0;
        loadCast(); loadLog(); loadDiaries();
        refreshCastBar();
        renderLog();
        toast("\u5df2\u5207\u6362\u5230\u300c" + archTitle(activeArch) + "\u300d");
    }

    /** 生成未被占用的存档 id：同一毫秒内连续新建也不会撞。 */
    private String newArchiveId() {
        String base = "a" + System.currentTimeMillis();
        String id = base;
        int k = 1;
        while (archiveIdUsed(id)) id = base + "_" + (k++);
        return id;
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
        requestGeneration++;
        if (activeConn != null) {
            HttpURLConnection old = activeConn;
            new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
        }
        sending = false;
        saveCast(); saveLog();
        JSONObject a = new JSONObject();
        try {
            a.put("id", newArchiveId());
            a.put("name", name == null ? "" : name);
        } catch (Exception ignored) { }
        archives.put(a);
        activeArch = archives.length() - 1;
        persistArchives();
        cast.clear(); log.clear(); diaries.clear();
        roundCursor = 0;
        saveCast(); saveLog();
        refreshCastBar();
        renderLog();
        toast("\u5df2\u65b0\u5efa\u5b58\u6863");
    }

    private void deleteArchive(int idx) {
        if (archives.length() <= 1) { toast("\u81f3\u5c11\u4fdd\u7559\u4e00\u4e2a\u5b58\u6863"); return; }
        String id = archId(idx);
        requestGeneration++;
        if (activeConn != null) {
            HttpURLConnection old = activeConn;
            new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
        }
        sending = false;
        archives.remove(idx);
        android.content.SharedPreferences.Editor ed = prefs.edit()
                .remove("cast_" + id).remove("log_" + id).remove("diary_" + id)
                .remove("world_" + id).remove("scene_" + id)
                .remove("me_name_" + id).remove("me_persona_" + id);
        // 清掉该存档下所有角色的日记锚点
        for (java.util.Map.Entry<String, ?> e2 : prefs.getAll().entrySet()) {
            if (e2.getKey().startsWith("diaryAnchor_" + id + "_")) ed.remove(e2.getKey());
        }
        ed.apply();
        if (activeArch >= archives.length()) activeArch = archives.length() - 1;
        else if (activeArch > idx) activeArch--;
        persistArchives();
        loadCast(); loadLog(); loadDiaries();
        refreshCastBar();
        renderLog();
    }

    private void showArchiveMenu() {
        final int n = archives.length();
        final String[] items = new String[n + 1];
        for (int i = 0; i < n; i++) {
            items[i] = (i == activeArch ? "\u25cf " : "\u25cb ") + archTitle(i)
                     + "\uff08" + archCount(i) + " \u6761\uff09";
        }
        items[n] = "\uff0b \u65b0\u5efa\u5b58\u6863";
        newDialog()
                .setTitle("\u5b58\u6863")
                .setItems(items, (d, which) -> {
                    if (which == n) addArchive("\u5b58\u6863 " + (archives.length() + 1));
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
                .setMessage("\u8be5\u5b58\u6863\u7684\u6210\u5458\u3001\u804a\u5929\u8bb0\u5f55\u3001\u65e5\u8bb0\u3001\u4e16\u754c\u89c2\u4e0e\u573a\u666f\u90fd\u4f1a\u5220\u9664\u3002")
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
                    pendingArchForImport = idx;
                    pickLayerFile(layer, null, null);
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
    private String buildMeBlock(int idx) {
        if (!hasMe(idx)) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("\u3010\u73a9\u5bb6\uff08\u804a\u5929\u5bf9\u9762\u7684\u4eba\uff09\u3011\n");
        if (!TextUtils.isEmpty(myName(idx))) sb.append("\u540d\u5b57\uff1a").append(myName(idx)).append("\n");
        if (!TextUtils.isEmpty(myPersona(idx))) sb.append(myPersona(idx)).append("\n");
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
        cast.clear();
        try {
            String s = prefs.getString("cast_" + archName(), "");
            if (!TextUtils.isEmpty(s)) {
                JSONArray arr = new JSONArray(s);
                for (int i = 0; i < arr.length(); i++) {
                    cast.add(Role.from(arr.getJSONObject(i)));
                }
            }
        } catch (Exception ignored) { }
    }

    private void saveCast() {
        try {
            JSONArray arr = new JSONArray();
            for (Role r : cast) arr.put(r.toJson());
            prefs.edit().putString("cast_" + archName(), arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void loadLog() {
        log.clear();
        try {
            String s = prefs.getString("log_" + archName(), "");
            if (TextUtils.isEmpty(s)) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) log.add(arr.getJSONObject(i));
        } catch (Exception ignored) { }
    }

    private void saveLog() {
        try {
            JSONArray arr = new JSONArray();
            synchronized (log) { for (JSONObject o : log) arr.put(o); }
            prefs.edit().putString("log_" + archName(), arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    // ---- 日记（记忆） ----

    private final List<Diary> diaries = new ArrayList<>();

    private void loadDiaries() {
        diaries.clear();
        try {
            String s = prefs.getString("diary_" + archName(), "");
            if (TextUtils.isEmpty(s)) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) diaries.add(Diary.from(arr.getJSONObject(i)));
        } catch (Exception ignored) { }
    }

    private void saveDiaries() {
        try {
            JSONArray arr = new JSONArray();
            for (Diary d : diaries) arr.put(d.toJson());
            prefs.edit().putString("diary_" + archName(), arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** 某人最近 n 条日记，按时间正序。 */
    private List<Diary> recentDiaries(String role, int n) {
        return recentDiaries(role, n, activeArch);
    }
    private List<Diary> recentDiaries(String role, int n, int archive) {
        List<Diary> hit = new ArrayList<>();
        List<Diary> snapshot = readDiaries(archId(archive));
        for (int i = snapshot.size() - 1; i >= 0 && hit.size() < n; i--) {
            Diary d = snapshot.get(i);
            if (role.equals(d.role)) hit.add(0, d);
        }
        return hit;
    }

    /** 把日记整理成可塞进 prompt 的回忆块。 */
    private String buildMemoryBlock(Role r) { return buildMemoryBlock(r, activeArch); }
    private String buildMemoryBlock(Role r, int archive) {
        int n = prefs.getInt("memoryCount", 5);
        List<Diary> ds = recentDiaries(r.name, n, archive);
        if (ds.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        sb.append("【你的日记摘录（你亲自写下的，也就是你的记忆）】\n");
        for (Diary d : ds) {
            String body = d.content.length() > 600
                    ? d.content.substring(0, 600) + "…" : d.content;
            sb.append("— ").append(d.date).append(" —\n").append(body).append("\n\n");
        }
        sb.append("这些是你记得的事。可以自然地提起，但不要整段背诵，")
          .append("也不要假装记得日记里没写的东西。\n\n");
        return sb.toString();
    }

    private static String today() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(new java.util.Date());
    }

    private static String nowTime() {
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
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
        JSONArray arr = new JSONArray();
        for (Diary d : list) arr.put(d.toJson());
        prefs.edit().putString("diary_" + aid, arr.toString()).apply();
    }

    private int countDiaries(String role, String aid) {
        int n = 0;
        for (Diary d : readDiaries(aid)) if (role.equals(d.role)) n++;
        return n;
    }

    private void append(String who, String name, String content) {
        try {
            JSONObject o = new JSONObject();
            o.put("who", who);        // user / assistant / narrator
            o.put("name", name);
            o.put("content", content);
            log.add(o);
            saveLog();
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

    private void buildUi() {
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
        titleView.setText("coss");
        titleView.setTextColor(C_TEXT_MAIN);
        titleView.setTextSize(19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(barBtn("成员", C_PRIMARY, v -> showCastMenu()));
        bar.addView(barBtn("日记", C_PRIMARY, v -> showDiaryMenu()));
        bar.addView(barBtn("存档", C_PRIMARY, v -> showArchiveMenu()));
        bar.addView(barBtn("设置", C_TEXT_SUB, v -> showSettings()));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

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
        input.setMaxLines(5);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setBackground(round(C_INPUT_BG, dp(18), 0));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMarginEnd(dp(8));
        inputBar.addView(input, ilp);

        sendBtn = new ImageButton(this);
        sendBtn.setBackground(round(C_PRIMARY, dp(20), 0));
        sendBtn.setImageDrawable(new SendIcon(isDarkMode() ? 0xFF14161B : 0xFFFFFFFF));
        sendBtn.setOnClickListener(v -> onSend());
        inputBar.addView(sendBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        root.addView(inputBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        applyWindowChrome();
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
        if (castBar == null) return;
        if (cast.isEmpty()) {
            castBar.setText("还没有角色 —— 点「成员」添加");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(roundRobin ? "逐轮" : "台前").append(" · 在场：");
        for (int i = 0; i < cast.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(cast.get(i).name);
        }
        castBar.setText(sb.toString());
        titleView.setText("coss · " + archTitle(activeArch));
    }

    /** 纸飞机图标。 */
    private static class SendIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        SendIcon(int c) { p.setColor(c); p.setStyle(android.graphics.Paint.Style.FILL); }
        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float w = b.width(), h = b.height();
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

    private void renderLog() {
        msgContainer.removeAllViews();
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
        for (JSONObject o : log) {
            bubble(o.optString("who", "assistant"), o.optString("name", ""),
                    o.optString("content", ""), false);
        }
        scrollToBottom();
    }

    /** 一条消息。narrator 居中灰字，其余按角色配色。 */
    private View bubble(String who, String name, String content, boolean attach) {
        if ("narrator".equals(who)) {
            TextView tv = new TextView(this);
            tv.setText(content);
            tv.setTextSize(12);
            tv.setTextColor(C_NARRATOR);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(20), dp(8), dp(20), dp(8));
            msgContainer.addView(tv);
            scrollToBottom();
            return tv;
        }

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(4), 0, dp(4));

        boolean mine = "user".equals(who);
        if (!mine && !TextUtils.isEmpty(name)) {
            TextView nm = new TextView(this);
            nm.setText(name);
            nm.setTextSize(12);
            nm.setTextColor(roleColor(name));
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            nm.setPadding(dp(4), 0, 0, dp(3));
            wrap.addView(nm);
        }

        TextView body = new TextView(this);
        body.setText(content);
        body.setTextSize(15);
        body.setTextColor(bubbleTextColor(mine));
        body.setLineSpacing(dp(2), 1f);
        body.setTextIsSelectable(true);
        body.setBackground(round(mine ? C_PRIMARY : C_BG_CARD, dp(14),
                mine ? 0 : C_BORDER));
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
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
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
    private String getKey()   { return prefs.getString("key", ""); }
    private String getBase()  { return prefs.getString("base", DEF_BASE); }
    private String getModel() { return prefs.getString("model", DEF_MODEL); }
    // 世界观和场景都跟着存档走：world_<archId> / scene_<archId>
    private String getWorld() { return getWorld(activeArch); }
    private String getScene() { return getScene(activeArch); }
    private String getWorld(int idx) { return prefs.getString("world_" + archId(idx), ""); }
    private String getScene(int idx) { return prefs.getString("scene_" + archId(idx), ""); }

    // ================= 发送 =================

    /** 用户上一次点名的对象（null = 对全群）。 */
    private String pendingTarget = null;

    private void onSend() {
        if (sending) { toast("还在回复中…"); return; }
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        if (getKey().isEmpty()) { showSettings(); return; }
        if (cast.isEmpty()) { toast("先添加角色"); showCastMenu(); return; }

        // 支持 @名字 点名
        for (Role r : cast) {
            if (t.startsWith("@" + r.name) || t.contains("@" + r.name)) {
                pendingTarget = r.name;
                break;
            }
        }

        final int generation = ++requestGeneration;
        requestCast = new ArrayList<>(cast);
        input.setText("");
        append("user", "", t);
        bubble("user", "", t, false);

        sending = true;
        removeTyping();
        new Thread(() -> runTurn(generation)).start();
    }

    /** 一次发言轮次。按模式决定谁来接话。 */
    private void runTurn(int generation) {
        // 本轮使用固定的成员列表，不允许 UI 上的增删影响轮次游标。
        final List<Role> turnCast = new ArrayList<>(requestCast);
        final int turnArchive = activeArch;
        if (turnCast.isEmpty()) {
            ui.post(() -> { removeTyping(); sending = false; });
            return;
        }
        // 点名优先：不管什么模式，先让被点的人说
        Role target = null;
        if (pendingTarget != null) {
            for (Role r : turnCast) {
                if (r.name.equals(pendingTarget)) { target = r; break; }
            }
        }
        try {
            if (pendingTarget != null) {
                boolean known = false;
                for (Role r : turnCast) if (r.name.equals(pendingTarget)) { known = true; break; }
                pendingTarget = null;
            }
            if (target != null) {
                speakOne(target, turnCast, generation);
            } else if (roundRobin) {
                // 逐轮：只叫下一个人
                int idx = roundCursor % turnCast.size();
                roundCursor = (idx + 1) % turnCast.size();
                speakOne(turnCast.get(idx), turnCast, generation);
            } else {
                // 台前：让模型自己决定谁接、可以多人
                speakStage(turnCast, generation);
            }
        } catch (final Exception e) {
            ui.post(() -> {
                if (generation != requestGeneration) return;
                removeTyping();
                bubble("narrator", "", "⚠️ " + e.getMessage(), false);
                sending = false;
            });
            return;
        } finally {

        }

        // 只有完成发言且仍处于同一存档，才累计日记。
        // 不能用 sending 判断：它由主线程 post 复位，此处可能尚未执行。
        if (generation != requestGeneration || turnArchive != activeArch) return;
        if (prefs.getBoolean("autoDiary", true)) {
            int every = prefs.getInt("diaryEvery", 6);
            List<Role> due = new ArrayList<>();
            for (Role r : turnCast) r.sinceDiary++;
            for (Role r : turnCast) {
                if (r.sinceDiary >= every) { r.sinceDiary = 0; due.add(r); }
            }
            if (!due.isEmpty()) {
                // 只有当前存档仍显示这些成员时才保存到它，避免跨存档写入
                boolean same = activeArch < archives.length() && cast.size() == turnCast.size();
                if (same) {
                    for (int i = 0; i < cast.size(); i++) if (cast.get(i) != turnCast.get(i)) { same = false; break; }
                }
                if (same) saveCast();
                if (!diaryBusy) {
                    diaryBusy = true;
                    diaryArchive = turnArchive;
                    final List<Role> dueFinal = due;
                    final int aid = turnArchive;
                    new Thread(() -> runDiaryBatch(dueFinal, aid, generation)).start();
                }
            }
        }
    }

    private void runDiaryBatch(List<Role> due, int archive, int generation) {
        try {
            // 逐个角色写：一个失败不影响其它人；失败的把计次补回，下轮重试
            for (Role r : due) {
                try {
                    writeDiary(r, archive);
                } catch (final Exception e) {
                    int every = prefs.getInt("diaryEvery", 6);
                    r.sinceDiary = Math.max(0, every - 1);
                    if (archive == activeArch) saveCast();
                    final String msg = e.getMessage();
                    ui.post(() -> {
                        if (generation == requestGeneration && archive == activeArch)
                            bubble("narrator", "", "⚠️ " + r.name + " 写日记失败：" + msg, false);
                    });
                }
            }
        } finally {
            // 任何 Throwable（例如拼 prompt 时 OOM）都不能把 diaryBusy 永远留在 true
            diaryBusy = false;
            diaryArchive = -1;
        }
    }

    /**
     * 让角色自己写一篇日记。不是让模型总结，是用角色口吻自由写，
     * 只取最近若干条对话作为素材。
     */
    private void writeDiary(Role r, int archive) throws Exception {
        final int span = prefs.getInt("diarySpan", 20);
        final String aid = archId(archive);
        StringBuilder ctx = new StringBuilder();
        java.util.List<JSONObject> tail = new java.util.ArrayList<>();
        int totalMsgs = 0;
        // 每个角色各自的锚点：只消化「自己上次写完之后」新发生的对话
        final String anchorKey = "diaryAnchor_" + aid + "_" + r.name;
        try {
            String stored = prefs.getString("log_" + aid, "");
            if (!TextUtils.isEmpty(stored)) {
                JSONArray a = new JSONArray(stored);
                totalMsgs = a.length();
                int anchor = prefs.getInt(anchorKey, 0);
                if (anchor < 0 || anchor > totalMsgs) anchor = 0;
                int from = Math.max(anchor, Math.max(0, totalMsgs - span));
                for (int i = from; i < totalMsgs; i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) tail.add(o);
                }
                if (from >= totalMsgs) {
                    // 没有新内容：推进锚点直接返回
                    prefs.edit().putInt(anchorKey, totalMsgs).apply();
                    return;
                }
            }
        } catch (Exception ignored) { }
        for (JSONObject o : tail) {
            String who = o.optString("who", "");
            if ("narrator".equals(who)) continue;
            String nm = o.optString("name", "");
            String c  = o.optString("content", "");
            // 第一人称日记：自己的发言标「我」，别人才用名字
            boolean isSelf = !"user".equals(who) && !TextUtils.isEmpty(nm) && nm.equals(r.name);
            ctx.append("user".equals(who) ? "对方" : (isSelf ? "我" : (TextUtils.isEmpty(nm) ? "某人" : nm)))
               .append("：").append(c).append("\n");
        }
        if (ctx.length() == 0) return;

        StringBuilder sb = new StringBuilder();
        sb.append("你要以「").append(r.name).append("」的身份，写一篇只有你自己看的日记。\n\n");
        // 世界观 + 场景：日记里也要有「我在哪」
        String worldD = getWorld(archive);
        if (!TextUtils.isEmpty(worldD)) sb.append("【世界观】\n").append(worldD).append("\n\n");
        String sceneD = getScene(archive);
        if (!TextUtils.isEmpty(sceneD)) sb.append("【场景】\n").append(sceneD).append("\n\n");
        sb.append("【你的人物设定】\n").append(r.persona).append("\n\n");
        sb.append(buildMeBlock(archive));
        String mem = buildMemoryBlock(r, archive);
        if (!TextUtils.isEmpty(mem)) sb.append(mem);
        sb.append("【最近发生的事（聊天记录）】\n").append(ctx).append("\n");
        sb.append("【写作要求】\n");
        sb.append("视角：你是「").append(r.name).append("」。上面标「我」的是你自己说的话，"
                + "标「对方」的是和你聊天的人，标其他人名的是群里的其他角色。\n\n");
        sb.append("1. 第一人称。这是你的私人日记，不是给谁看的汇报。\n");
        sb.append("2. 用你自己的说话方式写：句子的长短、爱用的词、说话的习惯，都该和你平时一致。"
                + "如果设定里写了你的语言习惯或常用句式，让它自然出现，但不要堆砌。\n");
        sb.append("3. 写具体的东西。今天做了什么、手上什么触感、周围什么声音、"
                + "谁说的哪句话让你停顿了一下。不要写\u201c今天很开心\u201d\u201c收获很多\u201d这种空泛总结。\n");
        sb.append("4. 可以有情绪，但不要解释情绪。写\u201c我把那句话在心里过了两遍\u201d，"
                + "不要写\u201c我感到很温暖\u201d。\n");
        sb.append("5. 可以跳跃、可以没头没尾。人写日记本来就不完整。\n");
        sb.append("6. 不要复述聊天记录，不要写成对话，不要出现\u201c作为AI\u201d\u201c以下是日记\u201d这类说明。\n");
        sb.append("7. 通常 100~300 字。这一天确实没什么可记的，就写短一点，但别写空话。\n");
        sb.append("8. 结尾另起一行，写你此刻的心情，一两个词，格式：<心情：xxx>\n");

        JSONArray msgs = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", sb.toString());
        msgs.put(sys);
        JSONObject u = new JSONObject();
        u.put("role", "user");
        u.put("content", "写今天的日记。");
        msgs.put(u);

        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", false);
        body.put("temperature", 0.8);
        body.put("messages", msgs);

        String raw = stripNulls(requestOnce(body));
        if (TextUtils.isEmpty(raw)) throw new Exception("模型没有返回内容");

        // 抽出 <心情：...>
        String mood = "";
        int mi = raw.lastIndexOf("<心情：");
        if (mi < 0) mi = raw.lastIndexOf("<心情:");
        if (mi >= 0) {
            int me = raw.indexOf(">", mi);
            if (me > mi) {
                mood = raw.substring(mi + 4, me).replace("：", "").replace(":", "").trim();
                raw = raw.substring(0, mi).trim();
            }
        }

        raw = raw == null ? "" : raw.trim();
        // 只回了心情、没有正文时不落库；锚点也不推进，下一轮会重试
        if (raw.isEmpty()) return;
        Diary d = new Diary();
        d.role = r.name;
        d.date = today();
        d.time = nowTime();
        d.content = raw;
        d.mood = mood;
        // 只更新指定存档的日记 JSON，不碰切换后的内存列表
        List<Diary> saved = readDiaries(aid);
        saved.add(d);
        writeDiaries(aid, saved);
        // 写的是指定存档；若它还是当前存档，顺手刷新内存快照，别留下过期数据
        if (archive == activeArch) {
            diaries.clear();
            diaries.addAll(saved);
        }
        // 写完才推进锚点，失败时不推进
        prefs.edit().putInt(anchorKey, totalMsgs).apply();

        final String who = r.name;
        final int cnt = countDiaries(who, aid);
        ui.post(() -> {
            if (archive == activeArch) bubble("narrator", "", "✎ " + who + " 写了一篇日记（" + cnt + "）", false);
        });
    }

    /** 非流式单次请求。 */
    private String requestOnce(JSONObject body) throws Exception {
        String endpoint = getBase().replaceAll("/+$", "") + "/chat/completions";
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        // 不要写进 activeConn：那是「聊天流」的中断句柄，
        // 写日记的请求覆盖它会让返回键断错连接、聊天流反而继续跑。
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(120000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Authorization", "Bearer " + getKey());
        byte[] payload = body.toString().getBytes("UTF-8");
        try (OutputStream os = conn.getOutputStream()) { os.write(payload); }
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            String err = readAll(conn.getErrorStream());
            conn.disconnect();
            if (err.length() > 120) err = err.substring(0, 120) + "…";
            // 抛出去让调用方走「失败提示 + 计次补偿」；返回空串会让 401/429 完全静默
            throw new Exception("HTTP " + code + (err.isEmpty() ? "" : " " + err));
        }
        String all = readAll(conn.getInputStream());
        conn.disconnect();
        try {
            JSONObject o = new JSONObject(all);
            JSONArray ch = o.optJSONArray("choices");
            if (ch == null || ch.length() == 0) return "";
            JSONObject msg = ch.getJSONObject(0).optJSONObject("message");
            if (msg == null || msg.isNull("content")) return "";
            Object mv = msg.opt("content");
            return (mv instanceof String) ? ((String) mv).trim() : "";
        } catch (Exception e) { return ""; }
    }

    /** 构造共享的对话历史（转成 OpenAI messages）。 */
    private JSONArray buildMessages(String extraSystem) throws Exception {
        return buildMessages(extraSystem, activeArch);
    }
    private JSONArray buildMessages(String extraSystem, int archive) throws Exception {
        JSONArray msgs = new JSONArray();

        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", extraSystem);
        msgs.put(sys);

        List<JSONObject> snapshot = new ArrayList<>();
        try {
            String stored = prefs.getString("log_" + archId(archive), "");
            if (!TextUtils.isEmpty(stored)) {
                JSONArray a = new JSONArray(stored);
                int from = Math.max(0, a.length() - HIST_WINDOW);
                for (int i = from; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) snapshot.add(o);
                }
            }
        } catch (Exception ignored) { }
        for (JSONObject o : snapshot) {
            String who = o.optString("who", "assistant");
            if ("narrator".equals(who)) continue;
            String nm = o.optString("name", "");
            // 只净化发给模型的副本，让角色照着自己写得好的句子往下接
            final int sanLevel = sanitizeLevel();
            final boolean isUser = "user".equals(who);
            String body = sanitizeForContext(o.optString("content", ""), sanLevel);
            if (TextUtils.isEmpty(body)) {
                // 用户的发言永远不丢：丢了上下文就断了，宁可原样发
                if (!isUser) continue;
                body = o.optString("content", "");
            }
            // 密集档：这条本来就几乎全是口癖，整条不发，别让模型照着学。
            // 只作用于角色/旁白，用户自己说的话一律保留。
            if (!isUser && dropWholeTurn(o.optString("content", ""), sanLevel)) continue;
            JSONObject m = new JSONObject();
            if ("user".equals(who)) {
                // 用户发言也带名字，否则群聊里分不清对谁说的
                m.put("role", "user");
                m.put("content", "“我”：" + body);
            } else {
                m.put("role", "assistant");
                m.put("content", (TextUtils.isEmpty(nm) ? "旁白" : nm) + "：" + body);
            }
            msgs.put(m);
        }
        return msgs;
    }

    /**
     * 净化强度（设置里可调，用于真机 A/B 与回滚）：
     *   0 = 关闭：原样发送
     *   1 = 整句：剔掉「整句/整小句就是口癖」的内容（默认，最保守）
     *   2 = 密集：整句剔除后，若这条回复里口癖字数占比仍 >= 60%，整条不发
     */
    static final int SANITIZE_OFF = 0;
    static final int SANITIZE_SENTENCE = 1;
    static final int SANITIZE_AGGRESSIVE = 2;

    private int sanitizeLevel() {
        int v = prefs.getInt("sanitizeLevel", SANITIZE_SENTENCE);
        return (v < SANITIZE_OFF || v > SANITIZE_AGGRESSIVE) ? SANITIZE_SENTENCE : v;
    }

    /**
     * 需要从上下文里剔掉的口癖（只作用于发给模型的副本，绝不写进 prompt）。
     *
     * 不做「不许说这些」的提醒：把禁语写进提示词会提高模型生成它们的概率。
     * 实测（每组 4 轮）：历史里有口癖时命中率明显更高，历史干净时全零，
     * 说明决定因素是被模仿的历史样本，而不是提示词措辞。
     */
    private static final String[] TIC_PHRASES = {
            "这句话稳", "比之前的都重", "比之前的都轻", "比之前的都强",
            "我记下了", "我记得了", "我记住了", "这个账我记住了",
            "睡吧，我守着", "你去，我跟", "问别人还是问自己",
            "什么心思都写着", "这句话接的漂亮", "这句话我不接",
            "行，我认", "他记得这事", "这话我留着", "回去睡",
            "你这句话我记着", "认你", "我不催你", "认下来",
            "这话我记下了", "这话我收下了", "说的比谁都响",
            "认这个", "收不回去", "认得实", "你自己掂量",
            "不催", "你掂量", "我不拦", "很平", "稳",
            "比刚才重", "比刚才轻", "比刚才平", "很直", "声音没抖，但比刚才稳",
    };

    private static final java.util.Set<String> TIC_NORMALIZED = buildTicSet();

    /** 去掉标点与空白，用于口癖比对。 */
    private static String normalizeForTic(String s) {
        return s == null ? ""
                : s.replaceAll("[\\uff0c\\u3001\\u3002\\uff01\\uff1f\\uff1b\\uff1a\\u2026\\.\\s\\u201c\\u201d\\u2018\\u2019\\u300c\\u300d\\u300e\\u300f\\u300a\\u300b\\u3010\\u3011\\-\\u2014]+", "");
    }

    private static java.util.Set<String> buildTicSet() {
        java.util.Set<String> set = new java.util.HashSet<>();
        for (String t : TIC_PHRASES) {
            String n = normalizeForTic(t);
            if (!n.isEmpty()) set.add(n);
        }
        return set;
    }

    /** 整个小句就是一句口癖时才算命中，避免误伤正常的句子。 */
    private static boolean isTicClause(String bare) {
        String n = normalizeForTic(bare);
        return !n.isEmpty() && TIC_NORMALIZED.contains(n);
    }

    /**
     * 上下文净化：把历史文本里「整句/整小句就是口癖」的内容剔掉。
     *
     * 只作用于发给模型的副本，存档原文一点不动，随时可以回看。
     * 判定顺序：先整句 → 再逐小句。归一化会去掉省略号、引号、括号等包裹字符，
     * 所以「“你去，我跟。”」「你去，我跟……」也能命中。
     */
    private static String sanitizeForContext(String text, int level) {
        if (TextUtils.isEmpty(text) || level <= SANITIZE_OFF) return text;
        // 原文本身没有实质文字（例如「……」这种语气停顿）→ 原样保留，不当口癖处理
        if (normalizeForTic(text).isEmpty()) return text;
        StringBuilder out = new StringBuilder();
        for (String sentence : text.split("(?<=[\\u3002\\uff01\\uff1f\\uff1b\\n])")) {
            String trimmed = sentence.trim();
            if (trimmed.isEmpty()) continue;
            // 整句命中：直接丢掉
            if (isTicClause(trimmed)) continue;
            StringBuilder keep = new StringBuilder();
            for (String clause : trimmed.split("(?<=[\\uff0c\\u3001])")) {
                if (isTicClause(clause)) continue;
                keep.append(clause);
            }
            String r = cleanupResidual(keep.toString());
            if (!r.isEmpty()) out.append(r);
        }
        String result = cleanupResidual(out.toString());
        return result.isEmpty() ? "" : result;
    }

    /** 清掉剔除后残留的孤立标点/引号。 */
    private static String cleanupResidual(String s) {
        if (s == null) return "";
        String r = s.replaceAll("[\\u201c\\u201d\\u2018\\u2019\\u300c\\u300d\\u300e\\u300f]+", "");
        r = r.replaceAll("^[\\uff0c\\u3001\\u3002\\uff01\\uff1f\\uff1b\\uff1a\\s]+", "");
        r = r.replaceAll("[\\uff0c\\u3001\\uff1b\\uff1a\\s]+$", "");
        r = r.trim();
        // 只剩标点/引号的内容等于没内容
        if (r.replaceAll("[\\uff0c\\u3001\\u3002\\uff01\\uff1f\\uff1b\\uff1a\\u2026\\.\\s\\u201c\\u201d]", "").isEmpty()) return "";
        return r;
    }

    /**
     * 口癖字数占正文的比例，用于「密集」档判断。
     *
     * 用区间覆盖而不是简单累加，避免「我不催你」把「不催」重复计一次导致高估。
     */
    private static double ticDensity(String text) {
        String n = normalizeForTic(text);
        if (n.isEmpty()) return 0.0;
        boolean[] marked = new boolean[n.length()];
        for (String t : TIC_NORMALIZED) {
            if (t.isEmpty()) continue;
            int from = 0;
            while (true) {
                int idx = n.indexOf(t, from);
                if (idx < 0) break;
                for (int k = idx; k < idx + t.length(); k++) marked[k] = true;
                from = idx + 1;
            }
        }
        int hit = 0;
        for (boolean b : marked) if (b) hit++;
        return hit / (double) n.length();
    }

    /** 这一条历史回复是否该整条丢弃（只在「密集」档生效）。 */
    private static boolean dropWholeTurn(String original, int level) {
        return level == SANITIZE_AGGRESSIVE && ticDensity(original) >= 0.6;
    }

    /** 逐轮模式：叫某一个人说话。 */
    private void speakOne(Role r, List<Role> turnCast, int generation) throws Exception {
        final String who = r.name;
        ui.post(() -> showTyping(who));

        StringBuilder sb = new StringBuilder();
        sb.append("你正在一个多人聊天的群里，现在轮到你说话。\n");
        sb.append("群里的人：");
        for (int i = 0; i < turnCast.size(); i++) {
            if (i > 0) sb.append("、");
            sb.append(turnCast.get(i).name);
        }
        sb.append("\n\n");
        final int archive = activeArch;
        String world = getWorld(archive);
        if (!TextUtils.isEmpty(world)) sb.append("\u3010\u4e16\u754c\u89c2\u3011\n").append(world).append("\n\n");
        sb.append(buildMeBlock(archive));
        String scene = getScene(archive);
        if (!TextUtils.isEmpty(scene)) sb.append("【场景】").append(scene).append("\n\n");
        sb.append("【你扮演的角色：").append(r.name).append("】\n");
        sb.append(r.persona).append("\n\n");
        String mem = buildMemoryBlock(r, archive);
        if (!TextUtils.isEmpty(mem)) sb.append(mem);
        sb.append("【对话记录的格式说明】\n");
        sb.append("下面的历史里，每一句都是「说话人：内容」的格式，例如 ");
        sb.append(!turnCast.isEmpty() ? turnCast.get(0).name : "角色").append("：你好啊。\n");
        sb.append("用户的发言标为「我：……」。\n\n");
        sb.append("要求：\n");
        sb.append("1. 只以「").append(r.name).append("」的身份说话，不要扮演其他人。\n");
        sb.append("2. 只输出你这一句的内容本身，不要再加「").append(r.name).append("：」前缀（系统会自动加上）。\n");
        sb.append("3. 如果用户点名找了其他人，你可以不接话，或只说一句插话。\n");
        sb.append("4. 口语化、简短自然，像群里真人聊天。\n");
        sb.append("5. 让这句话贴着此刻的具体处境走：刚才发生了什么、手里在做什么。\n");


        JSONArray msgs = buildMessages(sb.toString(), archive);
        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", true);
        body.put("temperature", 0.8);
        body.put("messages", msgs);

        final StringBuilder acc = new StringBuilder();
        final TextView[] holder = new TextView[1];
        streamRequest(body, piece -> {
            acc.append(piece);
            final String snap = acc.toString();
            ui.post(() -> {
                if (generation != requestGeneration) return;
                removeTyping();
                if (holder[0] == null) {
                    View v = bubble("assistant", who, snap, true);
                    holder[0] = findBody(v);
                } else {
                    holder[0].setText(snap);
                }
                scrollToBottom();
            });
        });

        final String answer = stripNulls(acc.toString().trim());
        ui.post(() -> {
            if (generation != requestGeneration) return;
            removeTyping();
            if (answer.isEmpty()) {
                bubble("narrator", "", "⚠️ " + who + " 没有返回内容", false);
            } else {
                append("assistant", who, answer);
                if (holder[0] != null) holder[0].setText(answer);
            }
            sending = false;
        });
    }

    /**
     * 台前模式：一次请求，让模型决定本次谁接话，可多人先后发言。
     * 约定输出格式：
     *   [名字] 内容
     * 每行一个角色发言，按顺序。
     */
    private void speakStage(List<Role> turnCast, int generation) throws Exception {
        ui.post(() -> showTyping(""));

        StringBuilder sb = new StringBuilder();
        sb.append("这是一个多人聊天群，你是群聊的旁白调度者。\n");
        sb.append("群里的角色：\n");
        final int archive = activeArch;
        for (Role r : turnCast) {
            sb.append("\n【").append(r.name).append("】\n").append(r.persona).append("\n");
            // 每个角色只记得自己的日记，别人不知道他写了什么
            int n = prefs.getInt("memoryCount", 5);
            List<Diary> ds = recentDiaries(r.name, n, archive);
            if (!ds.isEmpty()) {
                sb.append("（").append(r.name).append("记得的事：\n");
                for (Diary d : ds) {
                    String body = d.content.length() > 400
                            ? d.content.substring(0, 400) + "…" : d.content;
                    sb.append("  · ").append(d.date).append("：")
                      .append(body.replace("\n", " ")).append("\n");
                }
                sb.append("）\n");
            }
        }
        String world = getWorld(archive);
        if (!TextUtils.isEmpty(world)) sb.append("\u3010\u4e16\u754c\u89c2\u3011\n").append(world).append("\n\n");
        sb.append(buildMeBlock(archive));
        String scene = getScene(archive);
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
        sb.append("6. 历史记录里每句都是「名字：内容」，用户的发言标为「我：……」。\n");
        sb.append("7. 如果用户点名了某个角色，优先让他接话。\n");
        sb.append("8. 每个人说话的句式和节奏都不一样，别让几个人听起来像同一个人。\n");
        sb.append("9. 让发言贴着此刻的具体处境走：刚才发生了什么、谁手里在做什么。\n");


        JSONArray msgs = buildMessages(sb.toString(), archive);
        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", true);
        body.put("temperature", 0.8);
        body.put("messages", msgs);

        final StringBuilder acc = new StringBuilder();
        final TextView[] holder = new TextView[1];
        streamRequest(body, piece -> {
            acc.append(piece);
            final String snap = acc.toString();
            ui.post(() -> {
                if (generation != requestGeneration) return;
                removeTyping();
                if (holder[0] == null) {
                    View v = bubble("assistant", "", snap, true);
                    holder[0] = findBody(v);
                } else {
                    holder[0].setText(snap);
                }
                scrollToBottom();
            });
        });

        final String raw = stripNulls(acc.toString().trim());
        ui.post(() -> {
            if (generation != requestGeneration) return;
            removeTyping();
            if (raw.isEmpty()) {
                bubble("narrator", "", "⚠️ 没有返回内容", false);
                sending = false;
                return;
            }
            // 拆成多条各自的发言，落库
            List<String[]> lines = parseStage(raw);
            if (lines.isEmpty()) {
                append("assistant", turnCast.get(0).name, raw);
            } else {
                for (String[] pair : lines) {
                    if ("__narrator__".equals(pair[0])) {
                        append("narrator", "", pair[1]);
                    } else {
                        append("assistant", pair[0], pair[1]);
                    }
                }
            }
            renderLog();
            sending = false;
        });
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

    /** 解析 [名字] 内容 形式的输出。 */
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

        // 先把整段按“发言人标题”切开
        // 标题形式：行首的  若干字 + 全角/半角冒号
        String[] lines = raw.split("\n");
        List<String> names = new ArrayList<>();
        List<StringBuilder> bodies = new ArrayList<>();

        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                if (!bodies.isEmpty()) appendLine(bodies.get(bodies.size() - 1), "");
                continue;
            }
            String nm = headerName(t);
            if (nm != null) {
                names.add(nm);
                String rest;
                if (t.startsWith("[")) {
                    // [名字] 内容：名字后面还跟着一个 ]，不能只按名字长度截
                    int rb = t.indexOf(']');
                    rest = t.substring(rb + 1);
                } else {
                    rest = t.substring(t.indexOf(nm) + nm.length());
                }
                rest = rest.replaceFirst("^[\uff1a:]", "").trim();
                StringBuilder sb = new StringBuilder(rest);
                bodies.add(sb);
            } else if (!bodies.isEmpty()) {
                appendLine(bodies.get(bodies.size() - 1), t);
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

    /**
     * 判断这一行是不是“发言人：……”的开头。
     * 是则返回名字，否则返回 null。
     */
    private String headerName(String t) {
        // [名字] 形式
        if (t.startsWith("[")) {
            int r = t.indexOf(']');
            if (r > 1 && r <= 14) {
                String nm = t.substring(1, r).trim();
                if (!nm.isEmpty()) return nm;
            }
        }
        // 名字： 形式（名字不超过 12 字，且不能含句号）
        int c = t.indexOf('\uff1a');
        int c2 = t.indexOf(':');
        int idx = (c >= 0) ? c : c2;
        if (idx > 0 && idx <= 12) {
            String nm = t.substring(0, idx).trim();
            if (nm.isEmpty() || nm.length() > 12) return null;
            // 排除“你好：”这种不是人名的情况：名字里不应含标点
            if (nm.contains("。") || nm.contains("，") || nm.contains("！")
                    || nm.contains("？") || nm.contains("“") || nm.contains("”")) return null;
            return nm;
        }
        return null;
    }
    // ================= 流式请求 =================

    interface Piece {
        void on(String piece);
    }

    private void streamRequest(JSONObject body, Piece cb) throws Exception {
        String endpoint = getBase().replaceAll("/+$", "") + "/chat/completions";
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        activeConn = conn;
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(180000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Authorization", "Bearer " + getKey());
        conn.setRequestProperty("Accept", "text/event-stream");

        byte[] payload = body.toString().getBytes("UTF-8");
        try (OutputStream os = conn.getOutputStream()) { os.write(payload); }

        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            String err = readAll(conn.getErrorStream());
            throw new RuntimeException("HTTP " + code + (err.isEmpty() ? "" : " " + err));
        }

        BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) {
            if (!line.startsWith("data:")) continue;
            String data = line.substring(5).trim();
            if (data.isEmpty() || "[DONE]".equals(data)) continue;
            try {
                JSONObject chunk = new JSONObject(data);
                JSONArray ch = chunk.optJSONArray("choices");
                if (ch == null || ch.length() == 0) continue;
                JSONObject delta = ch.getJSONObject(0).optJSONObject("delta");
                if (delta == null) continue;
                // org.json 的 optString 会把 JSON null 转成字符串 "null"，
                // 必须先用 isNull 排除，否则会拼出 nullnullnull
                if (delta.isNull("content")) continue;
                Object cv = delta.opt("content");
                if (!(cv instanceof String)) continue;
                String piece = (String) cv;
                if (piece.isEmpty()) continue;
                cb.on(piece);
            } catch (Exception ignored) { }
        }
        br.close();
        conn.disconnect();
    }


    /** 清理残留的 "null" 字面量（旧版 optString 隐患保底）。 */
    private static String stripNulls(String s) {
        if (s == null || s.isEmpty()) return "";
        String t = s;
        while (t.startsWith("null")) t = t.substring(4).trim();
        while (t.endsWith("null")) t = t.substring(0, t.length() - 4).trim();
        return t.replace("nullnull", "");
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            // 必须保留换行：日记 txt 靠时间戳行切分，world/scene/人设也靠段落结构。
            // 之前用空格拼接，导入的整份文件会变成一行，日记只能切出一篇。
            while ((l = br.readLine()) != null) sb.append(l).append('\n');
            br.close();
            return sb.toString().trim();
        } catch (Exception e) { return ""; }
    }

    /** 把当前存档的日记拼成 txt：日期时间 + 作者 + 心情 + 正文，空行分段。 */
    private String buildDiaryExportText() {
        // 从存储读最新：内存 diaries 在自动写日记后不会刷新
        List<Diary> latest = readDiaries(archId(activeArch));
        StringBuilder sb = new StringBuilder();
        for (Diary d : latest) {
            if (d == null || TextUtils.isEmpty(d.content)) continue;
            sb.append(d.date);
            if (!TextUtils.isEmpty(d.time)) sb.append(' ').append(d.time);
            if (!TextUtils.isEmpty(d.role)) sb.append(" · ").append(d.role);
            if (!TextUtils.isEmpty(d.mood)) sb.append(" · <心情：").append(d.mood).append('>');
            sb.append('\n').append(d.content).append("\n\n");
        }
        return sb.toString().trim();
    }

    /** 当前存档实际可导出的篇数。 */
    private int countExportEntries() {
        int n = 0;
        for (Diary d : readDiaries(archId(activeArch))) {
            if (d != null && !TextUtils.isEmpty(d.content)) n++;
        }
        return n;
    }

    /** 用系统文件选择器让用户自己选保存路径。 */
    private void exportDiaries() {
        String text = buildDiaryExportText();
        if (TextUtils.isEmpty(text)) { toast("还没有日记"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TITLE, archTitle(activeArch) + "_日记.txt");
        try {
            startActivityForResult(i, REQ_EXPORT_DIARY);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    // ================= 成员管理 =================

    /** 日记面板：看别人的回忆、手动让他写、切发言模式。 */
    private void showDiaryMenu() {
        // 以存储为准统计：内存 diaries 只在切换存档时刷新，后台写完日记后会不准
        int total = readDiaries(archId(activeArch)).size();
        String[] ops = {
                "\u67e5\u770b\u65e5\u8bb0\uff08\u5171 " + total + " \u7bc7\uff09",
                "\u8ba9\u67d0\u4eba\u73b0\u5728\u5199\u4e00\u7bc7",
                "\u4ece\u6587\u4ef6\u5bfc\u5165\u65e5\u8bb0",
                "\u5bfc\u51fa\u65e5\u8bb0\uff08txt\uff09",
                "\u53d1\u8a00\u6a21\u5f0f\uff1a" + (roundRobin ? "\u9010\u8f6e" : "\u53f0\u524d") + "\uff08\u70b9\u6b64\u5207\u6362\uff09",
                "\u6e05\u7a7a\u5168\u90e8\u65e5\u8bb0"
        };
        newDialog()
                .setTitle("\u65e5\u8bb0 / \u8bb0\u5fc6")
                .setItems(ops, (d, which) -> {
                    if (which == 0) viewDiaries();
                    else if (which == 1) pickWriter();
                    else if (which == 2) pickDiaryFile();
                    else if (which == 3) exportDiaries();
                    else if (which == 4) showModeMenu();
                    else confirmClearDiaries();
                })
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
        if (!TextUtils.isEmpty(d.date)) {
            sb.append(" · ").append(d.date);
            if (!TextUtils.isEmpty(d.time)) sb.append(' ').append(d.time);
        }
        if (!TextUtils.isEmpty(d.mood)) sb.append(" · ").append(d.mood);
        if (TextUtils.isEmpty(d.date)) {
            String body = d.content == null ? "" : d.content.trim().replace("\n", " ");
            if (body.length() > 20) body = body.substring(0, 20) + "…";
            sb.append(" · ").append(body.isEmpty() ? "（无内容）" : body);
        }
        return sb.toString();
    }

    private void viewDiaries() {
        // 从存储读最新：内存 diaries 不会在自动写日记后刷新
        List<Diary> latest = readDiaries(archId(activeArch));
        if (latest.isEmpty()) { toast("还没有日记"); return; }
        final List<Diary> rev = new ArrayList<>();
        for (int i = latest.size() - 1; i >= 0; i--) rev.add(latest.get(i));

        // 之前直接用 AlertDialog.setItems()：条目一多、每项又换 2~3 行，
        // 对话框整体高过屏幕被裁切，顶部标题和大半条目点不到、也滚不动。
        // 改成「固定行高的单行列表 + ScrollView 限高」，条目再多也能完整滚动。
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TypedValue ripple = new TypedValue();
        boolean hasRipple = getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, ripple, true);
        for (int i = 0; i < rev.size(); i++) {
            final int which = i;
            TextView row = new TextView(this);
            row.setText(diaryLabel(rev.get(i)));
            row.setTextSize(16);
            row.setTextColor(C_TEXT_MAIN);
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(18), 0, dp(18), 0);
            row.setClickable(true);
            if (hasRipple && ripple.resourceId != 0) row.setBackgroundResource(ripple.resourceId);
            row.setOnClickListener(v -> showDiaryDetail(rev.get(which)));
            col.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
            if (i < rev.size() - 1) {
                View line = new View(this);
                line.setBackgroundColor(C_BORDER);
                col.addView(line, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
            }
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.55f);
        int wantH = Math.min(maxH, rev.size() * dp(52) + rev.size() + dp(4));
        sv.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, wantH));

        newDialog()
                .setTitle("日记（" + rev.size() + " 篇）")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .show();
        // 不同 ROM 的 AlertDialog 对自定义 view 的测量方式不一样，有的会把
        // LayoutParams 改成 WRAP_CONTENT；显示后再补一次限高，确保条目多时
        // 是列表内部滚动，而不是把整个对话框撑出屏幕。
        sv.post(() -> {
            ViewGroup.LayoutParams lp = sv.getLayoutParams();
            if (lp != null && lp.height != wantH) {
                lp.height = wantH;
                sv.requestLayout();
            }
        });
    }

    /** 两条日记是否同一篇（删除定位用）。Diary 没重写 equals，只能逐字段比。 */
    private static boolean sameDiary(Diary a, Diary b) {
        if (a == null || b == null) return false;
        return TextUtils.equals(a.role, b.role)
                && TextUtils.equals(a.date, b.date)
                && TextUtils.equals(a.time, b.time)
                && TextUtils.equals(a.mood, b.mood)
                && TextUtils.equals(a.content, b.content);
    }

    /** 单篇日记详情。删除按内容匹配定位，不用打开列表时的下标（删过一篇后下标会错位）。 */
    private void showDiaryDetail(final Diary x) {
        newDialog()
                .setTitle(diaryLabel(x))
                .setMessage(x.content)
                .setPositiveButton("关闭", null)
                .setNeutralButton("删除", (dd, w) -> {
                    // 用内容匹配定位，而不是打开列表时的下标：
                    // 删除后其余条目的下标会左移，再用旧下标会删错篇。
                    List<Diary> cur = readDiaries(archId(activeArch));
                    int at = -1;
                    for (int i = 0; i < cur.size(); i++) {
                        if (sameDiary(cur.get(i), x)) { at = i; break; }
                    }
                    if (at < 0) {
                        toast("日记已变化，请重新打开");
                        return;
                    }
                    cur.remove(at);
                    writeDiaries(archId(activeArch), cur);
                    diaries.clear();
                    diaries.addAll(cur);
                    toast("已删除");
                })
                .show();
    }

    private void pickWriter() {
        if (cast.isEmpty()) { toast("先添加角色"); return; }
        final String[] names = new String[cast.size()];
        for (int i = 0; i < cast.size(); i++) names[i] = cast.get(i).name;
        newDialog()
                .setTitle("谁写日记？")
                .setItems(names, (d, which) -> {
                    final Role r = cast.get(which);
                    if (sending) { toast("还在回复中…"); return; }
                    if (diaryBusy) { toast("正在写日记…"); return; }
                    diaryBusy = true;
                    diaryArchive = activeArch;
                    final int aid = activeArch;
                    final int generation = requestGeneration;
                    final String who = r.name;
                    ui.post(() -> showTyping(who + " 正在写日记"));
                    new Thread(() -> {
                        try {
                            writeDiary(r, aid);
                        } catch (final Exception e) {
                            ui.post(() -> {
                                if (generation == requestGeneration && aid == activeArch)
                                    bubble("narrator", "", "⚠️ 写日记失败：" + e.getMessage(), false);
                            });
                        } finally {
                            ui.post(() -> {
                                // 只清自己那行「正在写日记」；若期间用户发了消息
                                // generation 已变，那行已被新请求接管，不能碰。
                                if (generation == requestGeneration) removeTyping();
                            });
                            diaryBusy = false;
                            diaryArchive = -1;
                        }
                    }).start();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClearDiaries() {
        if (diaryBusy) { toast("正在写日记，稍后再清空"); return; }
        newDialog()
                .setTitle("清空全部日记？")
                .setMessage("清空后角色就失去这些回忆，不可恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    // 直接清存储，再同步内存，避免写回旧快照
                    writeDiaries(archId(activeArch), new ArrayList<Diary>());
                    diaries.clear();
                    toast("已清空日记");
                })
                .show();
    }

    private void showCastMenu() {
        final int n = cast.size();
        final String[] items = new String[n + 3];
        for (int i = 0; i < n; i++) {
            Role r = cast.get(i);
            items[i] = "● " + r.name + "（" + r.persona.length() + " 字）";
        }
        items[n]     = "「我」" + (hasMe() ? "（" + myName() + "）" : "（未设置）");
        items[n + 1] = "＋ 手动添加角色";
        items[n + 2] = "＋ 从文件导入";
        newDialog()
                .setTitle("群成员（" + n + "）")
                .setItems(items, (d, which) -> {
                    if (which < n) showRoleActions(which);
                    else if (which == n) showMeDialog();
                    else if (which == n + 1) addRoleManually();
                    else pickCastFile();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showRoleActions(final int idx) {
        final Role r = cast.get(idx);
        newDialog()
                .setTitle(r.name)
                .setItems(new String[]{"查看 / 编辑人设", "移出群聊"}, (d, which) -> {
                    if (which == 0) editRole(idx);
                    else {
                        cast.remove(idx);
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
                    r.name = nm.isEmpty() ? oldName : nm;
                    r.persona = pEt.getText().toString().trim();
                    // 改名必须连带迁移日记归属与写日记锚点，
                    // 否则 recentDiaries 按名字精确匹配会找不到旧日记，角色像突然失忆。
                    if (!oldName.equals(r.name)) migrateRoleName(oldName, r.name);
                    saveCast();
                    refreshCastBar();
                    renderLog();
                })
                .show();
    }

    /** 角色改名：本存档里旧名字的日记改挂到新名字，并迁移写日记锚点。 */
    private void migrateRoleName(String oldName, String newName) {
        if (TextUtils.isEmpty(oldName) || TextUtils.isEmpty(newName) || oldName.equals(newName)) return;
        String aid = archId(activeArch);
        List<Diary> all = readDiaries(aid);
        boolean changed = false;
        for (Diary d : all) {
            if (oldName.equals(d.role)) {
                d.role = newName;
                changed = true;
            }
        }
        if (changed) {
            writeDiaries(aid, all);
            diaries.clear();
            diaries.addAll(all);
        }
        String fromKey = "diaryAnchor_" + aid + "_" + oldName;
        if (prefs.contains(fromKey)) {
            int v = prefs.getInt(fromKey, 0);
            prefs.edit().remove(fromKey)
                    .putInt("diaryAnchor_" + aid + "_" + newName, v).apply();
        }
    }

    private void addRoleManually() {
        int idx = cast.size();
        Role r = new Role();
        r.name = "角色" + (idx + 1);
        r.persona = "";
        r.color = ROLE_COLORS[idx % ROLE_COLORS.length];
        cast.add(r);
        saveCast();
        refreshCastBar();
        editRole(cast.size() - 1);
    }

    private void pickCastFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "选择角色卡 JSON"), REQ_PICK_CARD);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    /** 写入导出文件；只动用户选择的目标，不动存档。 */
    private void writeDiaryExport(Uri uri) {
        if (uri == null) return;
        String text = buildDiaryExportText();
        if (TextUtils.isEmpty(text)) { toast("没有可导出的内容"); return; }
        // try-with-resources：即使 write/flush 抛异常也会关闭流
        try (java.io.OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null) { toast("无法打开文件"); return; }
            os.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            os.flush();
            toast("已导出 " + countExportEntries() + " 篇日记");
        } catch (Exception e) {
            toast("导出失败：" + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == REQ_EXPORT_DIARY) {
            writeDiaryExport(data.getData());
            return;
        }
        if (req != REQ_PICK_CARD && req != REQ_PICK_SCENE && req != REQ_PICK_DIARY) return;
        Uri uri = data.getData();
        try {
            String text;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) { toast("无法打开文件"); return; }
                text = readAll(in);
            }
            // Windows 记事本等工具会写 UTF-8 BOM，trim() 去不掉 U+FEFF，
            // 会让 JSON 判断失败、整份文件被当成纯文本
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            if (req == REQ_PICK_CARD) importCards(text);
            else if (req == REQ_PICK_DIARY) importDiaryText(text);
            else applyScene(extractScene(text));
        } catch (Exception e) {
            toast("读取失败：" + e.getMessage());
        }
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
            JSONObject root = new JSONObject(text.trim());
            if (root.optString("spec", "").startsWith("chara_card")) {
                JSONObject d = root.optJSONObject("data");
                if (d != null) cards.add(Card.from(d));
            }
            JSONObject dataObj = root.optJSONObject("data");
            if (dataObj != null) {
                JSONObject prompts = dataObj.optJSONObject("prompts");
                if (prompts != null) {
                    for (Iterator<String> it = prompts.keys(); it.hasNext(); ) {
                        JSONObject c = prompts.optJSONObject(it.next());
                        if (c == null) continue;
                        JSONObject cd = c.optJSONObject("data");
                        if (cd != null) {
                            Card card = Card.from(cd);
                            if (card.usable()) cards.add(card);
                        }
                    }
                }
                if (cards.isEmpty() && dataObj.has("name")) {
                    Card c = Card.from(dataObj);
                    if (c.usable()) cards.add(c);
                }
            }

            // 顶层扁平结构：{"name": "...", "description"/"persona": "..."}
            if (cards.isEmpty()) {
                String nm = root.optString("name", "");
                String body2 = "";
                for (String k : new String[]{"description", "persona", "system_prompt",
                        "systemPrompt", "prompt", "content", "text"}) {
                    String v = root.optString(k, "");
                    if (!TextUtils.isEmpty(v) && !v.trim().isEmpty()) { body2 = v; break; }
                }
                if (!TextUtils.isEmpty(body2)) {
                    Card c = new Card();
                    c.name = nm;
                    c.description = body2;
                    cards.add(c);
                }
            }
        } catch (Exception e) {
            toast("不是有效 JSON：" + e.getMessage());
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
                        r.name = TextUtils.isEmpty(c.name) ? ("角色" + (cast.size() + 1)) : c.name;
                        r.persona = c.buildPersona();
                        r.color = ROLE_COLORS[cast.size() % ROLE_COLORS.length];
                        cast.add(r);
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
                    r.name = TextUtils.isEmpty(nm) ? ("角色" + (cast.size() + 1)) : nm;
                    r.persona = text;
                    r.color = ROLE_COLORS[cast.size() % ROLE_COLORS.length];
                    cast.add(r);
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
            c.name        = d.optString("name", "");
            c.description = d.optString("description", "");
            c.personality = d.optString("personality", "");
            c.scenario    = d.optString("scenario", "");
            c.firstMes    = d.optString("first_mes", "");
            c.mesExample  = d.optString("mes_example", "");
            c.notes       = d.optString("creator_notes", "");
            return c;
        }

        boolean usable() {
            return !TextUtils.isEmpty(description) || !TextUtils.isEmpty(personality);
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


    // ================= 场景导入 =================


    /** 在设置框里给某个分层加一行「从文件导入」。 */
    private void addImportRow(LinearLayout box, final String layer,
                              final EditText target, String label) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setTextColor(C_PRIMARY);
        tv.setPadding(0, dp(6), 0, dp(8));
        tv.setOnClickListener(v -> pickLayerFile(layer, target, box));
        box.addView(tv);
    }


    // ================= 日记导入 =================

    private void pickDiaryFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "\u9009\u62e9\u65e5\u8bb0\u6587\u4ef6"), REQ_PICK_DIARY);
        } catch (Exception e) {
            toast("\u6ca1\u6709\u53ef\u7528\u7684\u6587\u4ef6\u9009\u62e9\u5668");
        }
    }

    /**
     * 解析日记文件。支持\uff1a
     *   1. 本 App 格式：[{"role","date","time","content","mood"}]
     *   2. 原\u7248导出：{"data":{"diary":[...]}}
     *   3. \u7eaf\u6587\u672c：空行分段
     * coss 的日记必\u987b\u5f52\u5c5e\u67d0\u4e2a成\u5458\uff1b\u6ca1写 role \u7684\u4f1a\u8ba9\u7528\u6237\u6307\u5b9a。
     */
    /** 按「日期 时间  <心情：xxx>」时间戳行切分日记，支持正文含多个空行段落。 */
    private static List<Diary> parseDiaryByTimestamp(String text) {
        List<Diary> out = new ArrayList<>();
        if (TextUtils.isEmpty(text)) return out;
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                "^(\\d{4}-\\d{2}-\\d{2})[ T](\\d{2}:\\d{2}:\\d{2})\\s*(.*)$");
        String[] lines = text.split("\n", -1);
        Diary cur = null;
        List<String> body = new ArrayList<>();
        // 第一个时间戳行之前的内容（文件标题、或一篇没写时间的日记）不能丢
        List<String> leading = new ArrayList<>();
        for (String raw : lines) {
            String ln = raw != null ? raw : "";
            java.util.regex.Matcher m = p.matcher(ln.trim());
            if (m.matches()) {
                if (cur != null) {
                    cur.content = joinTrim(body);
                    if (!TextUtils.isEmpty(cur.content)) out.add(cur);
                } else if (!leading.isEmpty()) {
                    // 只在确认这份文件是「时间戳格式」时才把开头那段单独成篇；
                    // 整份都没有时间戳时 out 保持为空，让调用方回退空行分段。
                    String head = joinTrim(leading);
                    if (!TextUtils.isEmpty(head)) {
                        Diary h = new Diary();
                        h.content = head;
                        out.add(h);
                    }
                    leading.clear();
                }
                cur = new Diary();
                cur.date = m.group(1);
                cur.time = m.group(2);
                // 时间戳后可能跟着 · / - / | 等分隔，再是 <心情：xxx>；直接从剩余部分抠
                String restLine = m.group(3) == null ? "" : m.group(3);
                java.util.regex.Matcher mm = java.util.regex.Pattern
                        .compile("<\\s*\\u5fc3\\u60c5\\s*[:\\uff1a]\\s*(.*?)\\s*>")
                        .matcher(restLine);
                cur.mood = mm.find() ? mm.group(1).trim() : "";
                body = new ArrayList<>();
            } else if (cur != null) {
                body.add(ln);
            } else {
                leading.add(ln);
            }
        }
        if (cur != null) {
            cur.content = joinTrim(body);
            if (!TextUtils.isEmpty(cur.content)) out.add(cur);
        }
        return out;
    }

    private static String joinTrim(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        String s = sb.toString();
        s = s.replaceAll("^\\s*\n", "");
        s = s.replaceAll("\n\\s*$", "");
        return s.trim();
    }

    private void importDiaryText(String text) {
        final List<Diary> got = new ArrayList<>();
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) { toast("\u6587\u4ef6\u662f\u7a7a\u7684"); return; }

        if (t.startsWith("{") || t.startsWith("[")) {
            try {
                JSONArray arr = null;
                if (t.startsWith("[")) {
                    arr = new JSONArray(t);
                } else {
                    JSONObject o = new JSONObject(t);
                    arr = o.optJSONArray("diaries");
                    if (arr == null) arr = o.optJSONArray("diary");
                    if (arr == null) {
                        JSONObject data = o.optJSONObject("data");
                        if (data != null) {
                            arr = data.optJSONArray("diary");
                            if (arr == null) arr = data.optJSONArray("diaries");
                        }
                    }
                }
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        Object it = arr.opt(i);
                        if (!(it instanceof JSONObject)) continue;
                        JSONObject o = (JSONObject) it;
                        String content = o.optString("content", "");
                        if (TextUtils.isEmpty(content)) content = o.optString("text", "");
                        if (TextUtils.isEmpty(content)) continue;
                        Diary d = new Diary();
                        d.content = content.trim();
                        d.role = o.optString("role", "");
                        d.date = o.optString("date", "");
                        d.time = o.optString("time", "");
                        d.mood = o.optString("mood", "");
                        if (TextUtils.isEmpty(d.date) && o.has("timestamp")) {
                            String ts = o.optString("timestamp", "");
                            if (ts.length() >= 10) d.date = ts.substring(0, 10);
                            if (TextUtils.isEmpty(d.time) && ts.length() >= 19) d.time = ts.substring(11, 19);
                        }
                        got.add(d);
                    }
                }
            } catch (Exception ignored) { }
        }

        if (got.isEmpty()) {
            // 优先按时间戳行切分：一篇日记的正文可能含多个空行段落
            List<Diary> byTs = parseDiaryByTimestamp(t);
            if (!byTs.isEmpty()) {
                got.addAll(byTs);
            } else {
                // 没有时间戳：退回空行分段
                String[] parts = t.split("\n\\s*\n");
                for (String p : parts) {
                    String v = p.trim();
                    if (v.isEmpty()) continue;
                    Diary d = new Diary();
                    d.content = v;
                    String first = v.split("\n")[0].trim();
                    if (first.matches("\\d{4}-\\d{2}-\\d{2}")) {
                        d.date = first;
                        String rest = v.substring(v.indexOf(first) + first.length()).trim();
                        if (!rest.isEmpty()) d.content = rest;
                    }
                    got.add(d);
                }
            }
        }

        if (got.isEmpty()) { toast("\u6ca1\u89e3\u6790\u51fa\u65e5\u8bb0"); return; }
        chooseDiaryOwner(got);
    }

    /** \u9009\u62e9\u8fd9\u6279\u65e5\u8bb0\u5f52\u8c01\u3002 */
    private void chooseDiaryOwner(final List<Diary> got) {
        if (cast.isEmpty()) { toast("\u5148\u6dfb\u52a0\u6210\u5458"); showCastMenu(); return; }
        final String[] names = new String[cast.size()];
        for (int i = 0; i < cast.size(); i++) names[i] = cast.get(i).name;
        newDialog()
                .setTitle("\u8fd9 " + got.size() + " \u7bc7\u65e5\u8bb0\u662f\u8c01\u5199\u7684\uff1f")
                .setItems(names, (d, which) -> {
                    String owner = names[which];
                    int kept = 0;
                    // 以存储里的最新列表为准合并：内存 diaries 可能是旧快照，
                    // 直接 add+saveDiaries 会把后台刚写好的日记覆盖掉。
                    List<Diary> cur = readDiaries(archId(activeArch));
                    for (Diary x : got) {
                        if (TextUtils.isEmpty(x.role)) x.role = owner;
                        cur.add(x);
                        kept++;
                    }
                    writeDiaries(archId(activeArch), cur);
                    diaries.clear();
                    diaries.addAll(cur);
                    toast("\u5df2\u5bfc\u5165 " + kept + " \u7bc7\uff08\u5f52 " + owner + "\uff09");
                })
                .setNegativeButton("\u53d6\u6d88", null)
                .show();
    }

    private void pickLayerFile(String layer, EditText target, LinearLayout box) {
        pendingLayer = layer;
        pendingTargetField = target;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            String t = "world".equals(layer) ? "\u9009\u62e9\u4e16\u754c\u89c2\u6587\u4ef6" : "\u9009\u62e9\u573a\u666f\u6587\u4ef6";
            startActivityForResult(Intent.createChooser(i, t), REQ_PICK_SCENE);
        } catch (Exception e) {
            toast("\u6ca1\u6709\u53ef\u7528\u7684\u6587\u4ef6\u9009\u62e9\u5668");
        }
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
                    String sc = d.optString("scenario", "");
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
    private void applyScene(String content) {
        final boolean isWorld = "world".equals(pendingLayer);
        final String title = isWorld ? "\u4e16\u754c\u89c2" : "\u573a\u666f";
        if (TextUtils.isEmpty(content)) { toast("\u6ca1\u63d0\u53d6\u5230\u5185\u5bb9"); return; }
        String preview = content.length() > 500 ? content.substring(0, 500) + "\u2026" : content;
        newDialog()
                .setTitle("\u5bfc\u5165" + title + "\uff08" + content.length() + " \u5b57\uff09")
                .setMessage(preview)
                .setNegativeButton("\u53d6\u6d88", null)
                .setPositiveButton("\u5bfc\u5165", (d, w) -> {
                    int target = pendingArchForImport >= 0 ? pendingArchForImport : activeArch;
                    String aid = archId(target);
                    prefs.edit().putString((isWorld ? "world_" : "scene_") + aid, content).apply();
                    pendingArchForImport = -1;
                    if (pendingTargetField != null) {
                        pendingTargetField.setText(content);
                        pendingTargetField.setSelection(content.length());
                    }
                    toast(title + "\u5df2\u5bfc\u5165\uff08" + content.length() + " \u5b57\uff09");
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
                    prefs.edit().putBoolean("roundRobin", roundRobin).apply();
                    refreshCastBar();
                    toast(roundRobin ? "已切换：逐轮" : "已切换：台前");
                })
                .setNeutralButton("新一轮", (d, w) -> { roundCursor = 0; toast("已重置发言人顺序"); })
                .setNegativeButton("关闭", null)
                .show();
    }

    // ================= 设置 =================

    private void showSettings() {
        final boolean wasDark = isDarkMode();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));

        final EditText keyEt   = field(box, "API Key", getKey(), true);
        final EditText baseEt  = field(box, "Base URL", getBase(), false);
        final EditText modelEt = field(box, "模型", getModel(), false);
        final EditText memEt   = field(box, "回忆条数（每次带几篇日记，默认 5）",
                String.valueOf(prefs.getInt("memoryCount", 5)), false);
        final EditText everyEt = field(box, "自动写日记间隔（每几轮，默认 6）",
                String.valueOf(prefs.getInt("diaryEvery", 6)), false);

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

        android.widget.CheckBox darkCb = new android.widget.CheckBox(this);
        darkCb.setText("深色模式");
        darkCb.setTextSize(14);
        darkCb.setTextColor(C_TEXT_MAIN);
        darkCb.setChecked(isDarkMode());
        darkCb.setPadding(0, dp(12), 0, dp(4));
        box.addView(darkCb);

        android.widget.CheckBox autoCb = new android.widget.CheckBox(this);
        autoCb.setText("自动写日记");
        autoCb.setTextSize(14);
        autoCb.setTextColor(C_TEXT_MAIN);
        autoCb.setChecked(prefs.getBoolean("autoDiary", true));
        autoCb.setPadding(0, dp(12), 0, dp(4));
        box.addView(autoCb);

        ScrollView wrapper = new ScrollView(this);
        wrapper.addView(box);

        newDialog()
                .setTitle("设置")
                .setView(wrapper)
                .setNeutralButton("清空记录", (d, w) -> {
                    requestGeneration++;
                    if (activeConn != null) {
                        HttpURLConnection old = activeConn;
                        new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
                    }
                    sending = false;
                    log.clear();
                    saveLog();
                    renderLog();
                    toast("已清空聊天记录");
                })
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    int mem = parseInt(memEt.getText().toString(), 5, 1, 30);
                    int every = parseInt(everyEt.getText().toString(), 6, 1, 100);
                    prefs.edit()
                            .putString("key", keyEt.getText().toString().trim())
                            .putString("base", emptyTo(baseEt.getText().toString(), DEF_BASE))
                            .putString("model", emptyTo(modelEt.getText().toString(), DEF_MODEL))
                            .putInt("memoryCount", mem)
                            .putInt("diaryEvery", every)
                            .putBoolean("autoDiary", autoCb.isChecked())
                            .putBoolean("guestEnabled", guestCb.isChecked())
                            .putInt("sanitizeLevel", sanValues[chosenSan[0]])
                            .putBoolean("darkMode", darkCb.isChecked())
                            .apply();
                    boolean themeChanged = darkCb.isChecked() != wasDark;
                    toast("已保存");
                    if (themeChanged) recreate();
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

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 实例销毁后，在途线程的 ui.post 回调和 responseGeneration 都属于这个旧实例：
        // 必须先失效，否则 recreate() 后旧实例还会把回复写回存储，覆盖新实例的数据。
        requestGeneration++;
        ui.removeCallbacksAndMessages(null);
        if (activeConn != null) {
            try { activeConn.disconnect(); } catch (Exception ignored) { }
            activeConn = null;
        }
        sending = false;
    }

    @Override
    public void onBackPressed() {
        if (sending && activeConn != null) {
            requestGeneration++;
            HttpURLConnection old = activeConn;
            new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
            sending = false;
            // 回调会因 generation 变化全部作废，没人再收尾：必须自己清掉「正在输入」
            // 和未提交的半截回复，否则它会一直挂在列表底部。
            removeTyping();
            renderLog();
            toast("已中断");
            return;
        }
        super.onBackPressed();
    }
}
