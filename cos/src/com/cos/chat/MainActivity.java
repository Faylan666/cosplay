package com.cos.chat;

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

public class MainActivity extends Activity {

    // ---- 配色：浅色 / 深色两套，由 applyTheme() 在 onCreate 里赋值 ----
    static final int THEME_LIGHT = 0;
    static final int THEME_DARK  = 1;

    int C_PRIMARY, C_PRIMARY_DARK, C_ACCENT, C_TEXT_MAIN, C_TEXT_SUB,
        C_BORDER, C_BG_PAGE, C_BG_CARD, C_INPUT_BG, C_HINT;

    private void applyTheme() {
        if (isDarkMode()) {
            C_PRIMARY      = 0xFFC98A8A;
            C_PRIMARY_DARK = 0xFFE0A8A8;
            C_ACCENT       = 0xFFD8B860;
            C_TEXT_MAIN    = 0xFFE8E2E0;
            C_TEXT_SUB     = 0xFF9A9290;
            C_BORDER       = 0xFF3A3436;
            C_BG_PAGE      = 0xFF171516;
            C_BG_CARD      = 0xFF221F20;
            C_INPUT_BG     = 0xFF2E2A2C;
            C_HINT         = 0xFF6E6664;
        } else {
            C_PRIMARY      = 0xFFBA7A7A;
            C_PRIMARY_DARK = 0xFF8C5959;
            C_ACCENT       = 0xFFFFDF6F;
            C_TEXT_MAIN    = 0xFF2C2525;
            C_TEXT_SUB     = 0xFF7A7070;
            C_BORDER       = 0xFFE8E3E3;
            C_BG_PAGE      = 0xFFFDFBF9;
            C_BG_CARD      = 0xFFFFFFFF;
            C_INPUT_BG     = 0xFFF5F1F1;
            C_HINT         = 0xFFBDB5B5;
        }
    }

    /** 对话框也跟随主题，否则深色模式下会弹出一块白。 */
    private AlertDialog.Builder newDialog() {
        int theme = isDarkMode()
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
        return new AlertDialog.Builder(this, theme);
    }

    private boolean isDarkMode() { return prefs.getBoolean("darkMode", false); }

    /** 深色模式下气泡正文用浅色、用户气泡用深色字，避免白字白底。 */
    private int bubbleTextColor(boolean mine) {
        if (mine) return isDarkMode() ? 0xFF1A1819 : android.graphics.Color.WHITE;
        return C_TEXT_MAIN;
    }

    // ---- 默认配置 ----
    static final String DEF_BASE_URL = "https://api.deepseek.com/v1";
    static final String DEF_MODEL    = "deepseek-chat";
    static final String DEF_PERSONA  =
            "你是 Yuki，一个住在哥哥家里的女孩子。说话自然、温柔、带一点黏人和撒娇，"
          + "情绪细腻，会关注哥哥今天过得怎么样。回复口语化，不要长篇大论，不要用列表，"
          + "像真人聊天一样，通常 1~3 句。";

    private static final int REQ_PICK_CARD = 1001;
    private static final int REQ_PICK_SCENE = 1002;
    private static final int REQ_PICK_DIARY = 1003;
    private static final int REQ_EXPORT_DIARY = 1004;
    /** 当前要导入的分层：world / scene。 */
    private String pendingLayer = "scene";

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private LinearLayout msgContainer;
    private ScrollView  scroll;
    private EditText    input;
    private ImageButton sendBtn;
    private TextView    titleView;
    private View        typingRow;

    /** 每次请求只带最近这么多条历史（存档仍保存全量）。 */
    private static final int HIST_WINDOW = 24;

    private final List<JSONObject> history = new ArrayList<>();
    private volatile HttpURLConnection activeConn;
    private volatile boolean sending = false;
    /** 请求/界面代次。切换或删除存档、主动中断时使旧回调失效。 */
    private volatile int requestGeneration = 0;
    /** 写日记是否正在运行（自动与手动共用，防止并发覆盖存档）。 */
    private volatile boolean diaryBusy = false;

    // ---- 多存档：每个存档 = 一个人设 + 它自己的聊天记录 ----
    private JSONArray saveSlots = new JSONArray();
    private int       activeSlot = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("cos", MODE_PRIVATE);
        applyTheme();
        loadSlots();
        migrateLayers();
        migrateMe();
        buildUi();
        loadHistory();
        loadDiaries();
        renderHistory();
        if (getKey().isEmpty()) {
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showSettings();
            });
        }
    }

    // ================= 存档槽 =================

    private static final String DEFAULT_SLOT_ID = "default";

    private void loadSlots() {
        try {
            String s = prefs.getString("slots", "");
            if (!TextUtils.isEmpty(s)) saveSlots = new JSONArray(s);
        } catch (Exception e) {
            saveSlots = new JSONArray();
        }
        activeSlot = prefs.getInt("activeSlot", 0);
        if (saveSlots.length() == 0) {
            // 首次升级：把旧版单槽数据（人设 + 聊天记录）整体迁进第一个存档
            JSONObject legacy = new JSONObject();
            try {
                legacy.put("id", DEFAULT_SLOT_ID);
                legacy.put("name", prefs.getString("cardName", "默认"));
                legacy.put("persona", prefs.getString("persona", DEF_PERSONA));
                legacy.put("firstMes", prefs.getString("firstMes", ""));
            } catch (Exception ignored) { }
            saveSlots.put(legacy);
            activeSlot = 0;
            persistSlots();
            // 旧聊天记录迁移到新 key
            String oldHistory = prefs.getString("history", "");
            if (!TextUtils.isEmpty(oldHistory)) {
                prefs.edit().putString("history_" + DEFAULT_SLOT_ID, oldHistory)
                            .remove("history").apply();
            }
        }
        if (activeSlot < 0 || activeSlot >= saveSlots.length()) activeSlot = 0;
    }

    private void persistSlots() {
        prefs.edit().putString("slots", saveSlots.toString())
                    .putInt("activeSlot", activeSlot).apply();
    }

    private JSONObject slot(int i) {
        if (i < 0 || i >= saveSlots.length()) return null;
        return saveSlots.optJSONObject(i);
    }

    private JSONObject currentSlot() { return slot(activeSlot); }

    private String slotId(int i) {
        JSONObject o = slot(i);
        String id = o == null ? "" : o.optString("id", "");
        return TextUtils.isEmpty(id) ? ("slot" + i) : id;
    }

    private String slotName(int i) {
        JSONObject o = slot(i);
        String n = o == null ? "" : o.optString("name", "");
        return TextUtils.isEmpty(n) ? ("存档 " + (i + 1)) : n;
    }

    private int slotMessageCount(int i) {
        try {
            String s = prefs.getString("history_" + slotId(i), "");
            if (TextUtils.isEmpty(s)) return 0;
            return new JSONArray(s).length();
        } catch (Exception e) { return 0; }
    }

    // ================= UI =================

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG_PAGE);

        // --- 顶部栏 ---
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(12), dp(8), dp(12));
        bar.setBackgroundColor(C_BG_CARD);

        titleView = new TextView(this);
        titleView.setTextColor(C_TEXT_MAIN);
        titleView.setTextSize(19);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        refreshTitle();

        bar.addView(barButton("人设", C_PRIMARY, v -> showCardMenu()));
        bar.addView(barButton("日记", C_PRIMARY, v -> showDiaryMenu()));
        bar.addView(barButton("新对话", C_PRIMARY, v -> confirmNewChat()));
        bar.addView(barButton("设置", C_TEXT_SUB, v -> showSettings()));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(this);
        divider.setBackgroundColor(C_BORDER);
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        // --- 消息区 ---
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        msgContainer = new LinearLayout(this);
        msgContainer.setOrientation(LinearLayout.VERTICAL);
        msgContainer.setPadding(dp(12), dp(12), dp(12), dp(12));
        scroll.addView(msgContainer, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // --- 输入区 ---
        View divider2 = new View(this);
        divider2.setBackgroundColor(C_BORDER);
        root.addView(divider2, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout inputBar = new LinearLayout(this);
        inputBar.setOrientation(LinearLayout.HORIZONTAL);
        inputBar.setGravity(Gravity.BOTTOM);
        inputBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        inputBar.setBackgroundColor(C_BG_CARD);

        input = new EditText(this);
        input.setHint("说点什么…");
        input.setHintTextColor(C_HINT);
        input.setTextColor(C_TEXT_MAIN);
        input.setTextSize(15);
        input.setMaxLines(5);
        input.setMinLines(1);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackground(makeRound(C_INPUT_BG, dp(18), 0));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMarginEnd(dp(8));
        inputBar.addView(input, ilp);

        sendBtn = new ImageButton(this);
        sendBtn.setBackground(makeRound(C_PRIMARY, dp(20), 0));
        sendBtn.setImageDrawable(new SendIcon(isDarkMode() ? 0xFF1A1819 : 0xFFFFFFFF));
        sendBtn.setOnClickListener(v -> onSend());
        inputBar.addView(sendBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        root.addView(inputBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        applyWindowChrome();
    }

    /** 状态栏/导航栏跟着主题走；深色下关掉 light status bar（否则图标看不见）。 */
    private void applyWindowChrome() {
        try {
            android.view.Window w = getWindow();
            if (isDarkMode()) {
                w.setStatusBarColor(C_BG_CARD);
                w.setNavigationBarColor(C_BG_PAGE);
                w.getDecorView().setSystemUiVisibility(0);
            } else {
                w.setStatusBarColor(C_BG_CARD);
                w.setNavigationBarColor(C_BG_CARD);
                w.getDecorView().setSystemUiVisibility(
                        android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        } catch (Exception ignored) { }
    }

    private TextView barButton(String label, int color, View.OnClickListener l) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(color);
        tv.setTextSize(14);
        tv.setPadding(dp(10), dp(8), dp(10), dp(8));
        tv.setOnClickListener(l);
        return tv;
    }

    private void refreshTitle() {
        if (titleView == null) return;
        String name = slotName(activeSlot);
        boolean isDefault = saveSlots.length() == 1 && TextUtils.isEmpty(name);
        titleView.setText(TextUtils.isEmpty(name) || "默认".equals(name)
                ? "cos" : "cos · " + name);
    }

    private GradientDrawable makeRound(int color, float radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    /** 纸飞机发送图标。 */
    private static class SendIcon extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        SendIcon(int color) { p.setColor(color); p.setStyle(android.graphics.Paint.Style.FILL); }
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

    // ================= 消息渲染 =================

    private void renderHistory() {
        msgContainer.removeAllViews();
        if (history.isEmpty()) {
            TextView tv = new TextView(this);
            String name = slotName(activeSlot);
            tv.setText(TextUtils.isEmpty(name) || "默认".equals(name)
                    ? "和 cos 说第一句话吧" : "和 " + name + " 说第一句话吧");
            tv.setTextColor(C_TEXT_SUB);
            tv.setTextSize(14);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(8), dp(40), dp(8), dp(40));
            msgContainer.addView(tv);
        }
        for (JSONObject m : history) {
            try {
                String who = m.optString("who", "");
                if (TextUtils.isEmpty(who)) {
                    // 旧数据：只有 role
                    who = "assistant".equals(m.optString("role", "")) ? "char" : "user";
                }
                renderOne(who, m.optString("name", ""), m.optString("content", ""));
            } catch (Exception ignored) { }
        }
        scrollToBottom();
    }

    /** 新渲染：user / char / narrator 三类。 */
    private void renderOne(String who, String name, String content) {
        if ("narrator".equals(who)) {
            TextView tv = new TextView(this);
            tv.setText(content);
            tv.setTextSize(13);
            tv.setTextColor(C_TEXT_SUB);
            tv.setGravity(Gravity.CENTER);
            tv.setLineSpacing(dp(2), 1f);
            tv.setPadding(dp(22), dp(8), dp(22), dp(8));
            msgContainer.addView(tv);
            return;
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(3), 0, dp(3));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        boolean mine = "user".equals(who);
        // 非主角的客串角色，显示名字
        String mainName = slotName(activeSlot);
        boolean isGuest = !mine && !TextUtils.isEmpty(name)
                && !name.equals(mainName) && !"默认".equals(mainName);
        if (isGuest) {
            TextView nm = new TextView(this);
            nm.setText(name);
            nm.setTextSize(12);
            nm.setTextColor(C_PRIMARY_DARK);
            nm.setTypeface(Typeface.DEFAULT_BOLD);
            nm.setPadding(dp(4), 0, 0, dp(3));
            wrap.addView(nm);
        }

        TextView tv = new TextView(this);
        tv.setText(content);
        tv.setTextSize(15);
        tv.setTextColor(bubbleTextColor(mine));
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextIsSelectable(true);
        tv.setBackground(makeRound(mine ? C_PRIMARY : C_BG_CARD, dp(14),
                mine ? 0 : (isGuest ? C_PRIMARY_DARK : C_BORDER)));
        tv.setPadding(dp(13), dp(10), dp(13), dp(10));
        tv.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.78f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (mine) { lp.gravity = Gravity.END; lp.setMarginStart(dp(40)); }
        else      { lp.gravity = Gravity.START; lp.setMarginEnd(dp(40)); }
        wrap.addView(tv, lp);
        wrap.setGravity(mine ? Gravity.END : Gravity.START);

        if (mine) {
            row.setGravity(Gravity.END);
            row.setTag("user");
            row.addView(wrap);
        } else {
            row.setGravity(Gravity.START);
            row.setTag("ai");
            row.addView(wrap);
        }
        msgContainer.addView(row);
    }

    /**
     * 解析并提交一次回复。支持三种标签：
     *   【旁白】xxx      -> narrator
     *   【主角名】xxx    -> char（不显示名字）
     *   【其他人】xxx    -> char（显示名字）
     * 如果全文没有标签，整段当作主角发言。
     */
    private void commitAnswer(String rawAnswer) {
        String answer = stripNulls(rawAnswer);
        if (answer.isEmpty()) answer = rawAnswer;
        String mainName = slotName(activeSlot);
        java.util.List<String[]> segs = splitSegments(answer, mainName);

        if (segs.isEmpty()) {
            // 无标签：整段作为主角发言
            addMessage("char", "", answer.trim());
            addBubble(answer.trim(), true);
            return;
        }

        msgContainer.removeAllViews();
        for (String[] seg : segs) {
            String kind = seg[0], nm = seg[1], body = seg[2];
            addMessage(kind, nm, body);
        }
        renderHistory();
    }

    /** 把带标签的文本拆成 [{kind,name,content}] 。 */
    /** 把带标签的文本拆成 [{kind,name,content}]。按标签位置切，同行多标签也能拆。 */
    private java.util.List<String[]> splitSegments(String raw, String mainName) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        if (raw == null) return out;

        java.util.List<int[]> tags = new java.util.ArrayList<>();
        int i = 0;
        while (i < raw.length()) {
            int o = raw.indexOf('\u3010', i);
            if (o < 0) break;
            int c = raw.indexOf('\u3011', o);
            if (c < 0) break;
            String inner = raw.substring(o + 1, c);
            if (inner.length() <= 12 && inner.indexOf('\n') < 0) {
                tags.add(new int[]{o, c + 1});
                i = c + 1;
            } else {
                i = o + 1;
            }
        }
        if (tags.isEmpty()) return out;

        for (int k = 0; k < tags.size(); k++) {
            int bodyStart = tags.get(k)[1];
            int bodyEnd = (k + 1 < tags.size()) ? tags.get(k + 1)[0] : raw.length();
            String name = raw.substring(tags.get(k)[0] + 1, tags.get(k)[1] - 1).trim();
            String body = raw.substring(bodyStart, bodyEnd).trim();
            if (k == 0) {
                // 第一个标签前若还有话（模型偶尔先应一声），不能丢，并进第一段正文
                String prefix = raw.substring(0, tags.get(0)[0]).trim();
                if (!prefix.isEmpty()) body = (prefix + "\n" + body).trim();
            }
            if (body.startsWith(":") || body.startsWith("\uff1a")) body = body.substring(1).trim();
            if (body.isEmpty()) continue;
            out.add(new String[]{"\u65c1\u767d".equals(name) ? "narrator" : "char", name, body});
        }
        return out;
    }
    private void addBubble(String text, boolean isAi) {
        if (text == null) return;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(3), 0, dp(3));

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTextColor(isAi ? C_TEXT_MAIN : Color.WHITE);
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextIsSelectable(true);
        tv.setBackground(makeRound(isAi ? C_BG_CARD : C_PRIMARY, dp(14),
                isAi ? C_BORDER : 0));
        tv.setPadding(dp(13), dp(10), dp(13), dp(10));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tv.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.78f));

        if (isAi) {
            lp.setMarginEnd(dp(40));
            row.addView(tv, lp);
            row.setGravity(Gravity.START);
            row.setTag("ai");
        } else {
            lp.setMarginStart(dp(40));
            row.addView(tv, lp);
            row.setGravity(Gravity.END);
            row.setTag("user");
        }
        msgContainer.addView(row);
    }

    private void makeTypingRow() {
        TextView tv = new TextView(this);
        tv.setText("…");
        tv.setTextSize(18);
        tv.setTextColor(C_TEXT_SUB);
        tv.setPadding(dp(16), dp(6), dp(16), dp(6));
        tv.setBackground(makeRound(C_BG_CARD, dp(14), C_BORDER));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(3), 0, dp(3));
        row.setTag("typing");
        row.addView(tv);
        msgContainer.addView(row);
        typingRow = row;
    }

    private void scrollToBottom() {
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void removeTyping() {
        if (typingRow != null && typingRow.getParent() == msgContainer) {
            msgContainer.removeView(typingRow);
        }
        typingRow = null;
    }

    // ================= 配置读取 =================

    // API 配置是全局的：一份 Key 所有存档共用
    private String getKey()   { return prefs.getString("key", ""); }
    private String getBase()  { return prefs.getString("base", DEF_BASE_URL); }
    private String getModel() { return prefs.getString("model", DEF_MODEL); }

    private String getPersona() {
        JSONObject o = currentSlot();
        String p = o == null ? "" : o.optString("persona", "");
        return TextUtils.isEmpty(p) ? DEF_PERSONA : p;
    }

    private String getFirstMes() {
        JSONObject o = currentSlot();
        return o == null ? "" : o.optString("firstMes", "");
    }

    private void setSlotPersona(int idx, String name, String persona, String firstMes) {
        JSONObject o = slot(idx);
        if (o == null) return;
        try {
            o.put("name", name == null ? "" : name);
            o.put("persona", persona == null ? "" : persona);
            o.put("firstMes", firstMes == null ? "" : firstMes);
            persistSlots();
        } catch (Exception ignored) { }
    }

    // ================= 发送 =================

    private void onSend() {
        if (sending) { toast("上一条还在回复中…"); return; }
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        if (getKey().isEmpty()) { showSettings(); return; }

        input.setText("");
        final int generation = ++requestGeneration;
        addMessage("user", t);
        addBubble(t, false);
        scrollToBottom();
        removeTyping();
        makeTypingRow();
        scrollToBottom();

        sending = true;
        final String userText = t;
        new Thread(() -> streamCompletion(userText, generation)).start();
    }

    private void addMessage(String role, String content) {
        // 兼容旧调用：assistant -> char，其他 -> user
        addMessage("assistant".equals(role) ? "char" : "user", "", content);
    }

    /** who: user / char / narrator。name 仅对 char 有意义。 */
    private void addMessage(String who, String name, String content) {
        try {
            JSONObject o = new JSONObject();
            o.put("who", who);
            o.put("name", name == null ? "" : name);
            o.put("role", "user".equals(who) ? "user" : "assistant");
            o.put("content", content);
            history.add(o);
            saveHistory();
        } catch (Exception ignored) { }
    }

    /**
     * 需要从上下文里剔掉的口癖（只作用于发给模型的副本，绝不写进 prompt）。
     *
     * 为什么不在提示词里写「不要用这些」：把禁语原样写进 prompt，等于每轮都给模型
     * 示范一次这些 token，反而提高它们被生成的概率。
     * 实测（每组 4 轮，多种子配对）：把历史里的口癖清掉后，命中率降到 0（12/12 组全零）；
     * 反过来只改提示词措辞，命中率没有稳定下降。
     * 所以正反馈的正确做法是——让模型看到的上下文里，只有它自己写得好的句子。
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

    /** 归一化后的口癖集合：两侧都去掉标点再比对，避免「行，我认」这类带逗号的写法漏匹配。 */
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

    private void streamCompletion(final String userText, final int generation) {
        HttpURLConnection conn = null;
        final int slotIndex = activeSlot;
        final String sid = slotId(slotIndex);
        try {
            // 在拼请求前固定本次请求所属的存档，之后的回调不能写别的存档
            JSONObject body = new JSONObject();
            body.put("model", getModel());
            body.put("stream", true);
            body.put("temperature", 0.8);

            JSONArray msgs = new JSONArray();
            JSONObject slot = slot(slotIndex);
            String persona = slot == null ? "" : slot.optString("persona", "");
            if (TextUtils.isEmpty(persona)) persona = DEF_PERSONA;
            if (!persona.isEmpty()) {
                JSONObject sys = new JSONObject();
                sys.put("role", "system");
                // 层次：世界观（常量）-> 场景（此刻）-> 人设（角色）-> 记忆
                StringBuilder sysBuf = new StringBuilder();
                String world = getWorld(slotIndex);
                if (!TextUtils.isEmpty(world)) {
                    sysBuf.append("\u3010\u4e16\u754c\u89c2\u3011\n").append(world).append("\n\n");
                }
                String scene = getScene(slotIndex);
                if (!TextUtils.isEmpty(scene)) {
                    sysBuf.append("\u3010\u573a\u666f\u3011\n").append(scene).append("\n\n");
                }
                sysBuf.append(buildMeBlock(slotIndex));
                sysBuf.append(persona);
                String memBlock = buildMemoryBlock(slotIndex);
                if (!TextUtils.isEmpty(memBlock)) sysBuf.append("\n\n").append(memBlock);
                // 输出格式约定：旁白 / 主角 / 客串角色
                sysBuf.append("\n\n【输出格式】\n");
                sysBuf.append("你要输出 0~3 段，每段以标签开头，另起一行写内容：\n");
                sysBuf.append("【旁白】—— 环境、时间、动作、氛围的简短描写，不属于任何角色。可选。\n");
                sysBuf.append("【你的角色名】—— 你本人的台词与动作。\n");
                if (prefs.getBoolean("guestEnabled", true)) {
                    sysBuf.append("【场景中其他人的名字】—— 如果场景里其他人物在场且应该说话，可以让它们出场，但不要抢你的戏。\n");
                }
                sysBuf.append("规则：\n");
                sysBuf.append("1. 不要用 markdown，不要用引号包裹整段。\n");
                sysBuf.append("2. 旁白通常 1~2 句，不必每轮都写。\n");
                sysBuf.append("3. 主角台词占主体，客串角色通常不超过一个。\n");
                sysBuf.append("4. 每句话都带着此刻的细节：刚才发生了什么、手里正拿着什么、外面什么天色。\n");
                sysBuf.append("   句子贴着眼前的具体处境走，自然就不会空转。\n");
                sysBuf.append("5. 说话方式跟着当下的情绪走：这一句想安抚、想岔开、想追问，语气自然不一样。\n");
                sys.put("content", sysBuf.toString());
                msgs.put(sys);
            }
            String mainName = slotName(slotIndex);
            synchronized (history) {
                // 只发送最近 HIST_WINDOW 条（存档仍保存全量），切断“照抄自己前几轮”的闭环
                int fromIdx = Math.max(0, history.size() - HIST_WINDOW);
                for (int hi = fromIdx; hi < history.size(); hi++) {
                    JSONObject h = history.get(hi);
                    String who = h.optString("who", "");
                    if (TextUtils.isEmpty(who)) {
                        who = "assistant".equals(h.optString("role", "")) ? "char" : "user";
                    }
                    String nm = h.optString("name", "");
                    // 只净化发给模型的副本：口癖整句剔掉，让模型照着自己写得好句子往下接
                    final int sanLevel = sanitizeLevel();
                    final boolean isUser = "user".equals(who);
                    String body0 = sanitizeForContext(h.optString("content", ""), sanLevel);
                    if (!isUser) {
                        if (TextUtils.isEmpty(body0)) continue;
                        // 密集档：这条本来就几乎全是口癖，整条不发，别让模型照着学
                        if (dropWholeTurn(h.optString("content", ""), sanLevel)) continue;
                    } else if (TextUtils.isEmpty(body0)) {
                        // 用户的发言永远不丢：丢了上下文就断了，宁可原样发
                        body0 = h.optString("content", "");
                    }
                    JSONObject m = new JSONObject();
                    if ("user".equals(who)) {
                        m.put("role", "user");
                        m.put("content", "\u6211\uff1a" + body0);
                    } else if ("narrator".equals(who)) {
                        // 旁白归入 assistant，带标签以便模型学习格式
                        m.put("role", "assistant");
                        m.put("content", "\u3010\u65c1\u767d\u3011" + body0);
                    } else {
                        m.put("role", "assistant");
                        String prefix = (TextUtils.isEmpty(nm) || nm.equals(mainName))
                                ? "\u3010" + mainName + "\u3011"
                                : "\u3010" + nm + "\u3011";
                        m.put("content", prefix + body0);
                    }
                    msgs.put(m);
                }
            }
            body.put("messages", msgs);

            String endpoint = getBase().replaceAll("/+$", "") + "/chat/completions";
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            activeConn = conn;
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(180000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + getKey());
            conn.setRequestProperty("Accept", "text/event-stream");

            byte[] payload = body.toString().getBytes("UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err = readAll(conn.getErrorStream());
                final String msg = "HTTP " + code + (err.isEmpty() ? "" : "\n" + err);
                ui.post(() -> {
                    if (!isCurrent(generation, slotIndex)) return;
                    removeTyping();
                    addBubble("⚠️ " + msg, true);
                    scrollToBottom();
                    sending = false;
                });
                return;
            }

            final StringBuilder acc = new StringBuilder();
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), "UTF-8"));
            String line;
            boolean first = true;
            while ((line = br.readLine()) != null) {
                if (!line.startsWith("data:")) continue;
                String data = line.substring(5).trim();
                if (data.isEmpty()) continue;
                if ("[DONE]".equals(data)) break;
                try {
                    JSONObject chunk = new JSONObject(data);
                    JSONArray choices = chunk.optJSONArray("choices");
                    if (choices == null || choices.length() == 0) continue;
                    JSONObject delta = choices.getJSONObject(0).optJSONObject("delta");
                    if (delta == null) continue;
                    // org.json 的 optString 会把 JSON null 转成字符串 "null"
                    if (delta.isNull("content")) continue;
                    Object cv = delta.opt("content");
                    if (!(cv instanceof String)) continue;
                    String piece = (String) cv;
                    if (piece.isEmpty()) continue;
                    acc.append(piece);
                    final String snap = acc.toString();
                    if (first) {
                        first = false;
                        ui.post(() -> {
                            if (!isCurrent(generation, slotIndex)) return;
                            removeTyping();
                            addBubble(snap, true);
                            scrollToBottom();
                        });
                    } else {
                        ui.post(() -> {
                            if (!isCurrent(generation, slotIndex)) return;
                            updateLastBubble(snap);
                            scrollToBottom();
                        });
                    }
                } catch (Exception ignored) { }
            }
            br.close();

            final String answer = acc.toString();
            ui.post(() -> {
                if (!isCurrent(generation, slotIndex)) return;
                removeTyping();
                if (answer.isEmpty()) {
                    addBubble("⚠️ 模型没有返回内容", true);
                } else {
                    commitAnswer(answer);
                }
                scrollToBottom();
                sending = false;
                maybeAutoDiary(slotIndex, sid, generation);
            });

        } catch (final Exception e) {
            ui.post(() -> {
                if (!isCurrent(generation, slotIndex)) return;
                removeTyping();
                addBubble("⚠️ 网络错误：" + e.getMessage(), true);
                scrollToBottom();
                sending = false;
            });
        } finally {
            if (conn != null) conn.disconnect();
            if (activeConn == conn) activeConn = null;
        }
    }

    /** 流式更新最后一条 AI 气泡。用 tag 标记，避免依赖布局重力判断。 */
    private void updateLastBubble(String text) {
        int n = msgContainer.getChildCount();
        for (int i = n - 1; i >= 0; i--) {
            View row = msgContainer.getChildAt(i);
            if (row instanceof LinearLayout && "ai".equals(row.getTag())) {
                LinearLayout ll = (LinearLayout) row;
                if (ll.getChildCount() == 0) continue;
                View child = ll.getChildAt(0);
                if (child instanceof TextView) {
                    ((TextView) child).setText(text);
                    android.util.Log.i("COSSTREAM", "len=" + text.length());
                    return;
                }
            }
        }
        android.util.Log.w("COSSTREAM", "MISS len=" + text.length());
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
            while ((l = br.readLine()) != null) sb.append(l).append('\n');
            br.close();
            return sb.toString().trim();
        } catch (Exception e) { return ""; }
    }

    // ================= 存档 =================

    private void saveHistory() {
        try {
            JSONArray arr = new JSONArray();
            synchronized (history) {
                for (JSONObject o : history) arr.put(o);
            }
            prefs.edit().putString("history_" + slotId(activeSlot), arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void loadHistory() {
        history.clear();
        try {
            String s = prefs.getString("history_" + slotId(activeSlot), "");
            if (TextUtils.isEmpty(s)) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) history.add(arr.getJSONObject(i));
        } catch (Exception ignored) { }
    }

    // ---- 日记（跟随存档） ----

    private final List<Diary> diaries = new ArrayList<>();

    private void loadDiaries() {
        diaries.clear();
        try {
            String s = prefs.getString("diary_" + slotId(activeSlot), "");
            if (TextUtils.isEmpty(s)) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                diaries.add(Diary.from(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) { }
    }

    private void saveDiaries() {
        try {
            JSONArray arr = new JSONArray();
            for (Diary d : diaries) arr.put(d.toJson());
            prefs.edit().putString("diary_" + slotId(activeSlot), arr.toString()).apply();
        } catch (Exception ignored) { }
    }

    private static String today() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(new java.util.Date());
    }

    /** 当前请求的回调是否仍属于当前界面/存档。 */
    private boolean isCurrent(int generation, int slotIndex) {
        return generation == requestGeneration && slotIndex == activeSlot
                && !isFinishing() && !isDestroyed();
    }

    /** 达到间隔就自动写一篇日记（绑定触发它的存档）。 */
    private void maybeAutoDiary(int slotIndex, String sid, int generation) {
        if (!prefs.getBoolean("autoDiary", true)) return;
        int every = prefs.getInt("diaryEvery", 6);
        int cnt = prefs.getInt("sinceDiary_" + sid, 0) + 1;
        if (cnt < every) {
            prefs.edit().putInt("sinceDiary_" + sid, cnt).apply();
            return;
        }
        if (!startDiary()) {
            prefs.edit().putInt("sinceDiary_" + sid, cnt).apply();
            return;
        }
        prefs.edit().putInt("sinceDiary_" + sid, 0).apply();
        new Thread(() -> runDiary(slotIndex, generation)).start();
    }

    private boolean startDiary() {
        if (diaryBusy) return false;
        diaryBusy = true;
        return true;
    }

    /** 日记任务固定存档快照，完成后只更新仍有效的界面。 */
    private void runDiary(int slotIndex, int generation) {
        try {
            Diary d = writeDiary(slotIndex);
            if (d == null) return;
            final int total = countDiaries(slotIndex);
            ui.post(() -> {
                if (!isCurrent(generation, slotIndex)) return;
                toast("写好了日记（共 " + total + " 篇）");
            });
        } catch (final Exception e) {
            // 失败时把计次补回去，下一轮会重试，不会因为一次失败就漏掉这篇
            final String sidFail = slotId(slotIndex);
            int every = prefs.getInt("diaryEvery", 6);
            prefs.edit().putInt("sinceDiary_" + sidFail, Math.max(0, every - 1)).apply();
            ui.post(() -> {
                if (!isCurrent(generation, slotIndex)) return;
                toast("写日记失败：" + e.getMessage() + "，下次再试");
            });
        } finally {
            diaryBusy = false;
        }
    }

    /** 让指定存档的角色以第一人称写一篇日记；数据只写该存档。 */
    private Diary writeDiary(int slotIndex) throws Exception {
        final String sid = slotId(slotIndex);
        final int span = prefs.getInt("diarySpan", 20);
        StringBuilder ctx = new StringBuilder();
        int totalMsgs = 0;
        String hs = prefs.getString("history_" + sid, "");
        if (!TextUtils.isEmpty(hs)) {
            try {
                JSONArray arr = new JSONArray(hs);
                totalMsgs = arr.length();
                // 从「上次写日记的位置」往后取，只消化新发生的事；
                // 上限 span 条，防止长期没写时一次塞进太多内容。
                int anchor = prefs.getInt("diaryAnchor_" + sid, 0);
                if (anchor < 0 || anchor > totalMsgs) anchor = 0;
                int from = Math.max(anchor, Math.max(0, totalMsgs - span));
                for (int i = from; i < totalMsgs; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String role = o.optString("role", "");
                    String c = o.optString("content", "");
                    // 日记是第一人称，必须让模型分清：角色自己=我，用户=对方
                    ctx.append("user".equals(role) ? "对方" : "我").append("：").append(c).append("\n");
                }
            } catch (Exception ignored) { }
        }
        if (ctx.length() == 0) {
            // 没有新内容：把锚点推到当前位置，下次不再扫同一段
            prefs.edit().putInt("diaryAnchor_" + sid, totalMsgs).apply();
            return null;
        }

        JSONObject slot = slot(slotIndex);
        String persona = slot == null ? "" : slot.optString("persona", "");
        if (TextUtils.isEmpty(persona)) persona = DEF_PERSONA;
        StringBuilder sb = new StringBuilder();
        // 世界观 + 场景 + 人设 + 玩家 + 记忆：日记也要有「我在哪、我是谁」
        String world = getWorld(slotIndex);
        if (!TextUtils.isEmpty(world)) {
            sb.append("【世界观】\n").append(world).append("\n\n");
        }
        String scene = getScene(slotIndex);
        if (!TextUtils.isEmpty(scene)) {
            sb.append("【场景】\n").append(scene).append("\n\n");
        }
        sb.append(persona).append("\n\n");
        sb.append(buildMeBlock(slotIndex));
        String mem = buildMemoryBlock(slotIndex);
        if (!TextUtils.isEmpty(mem)) sb.append(mem);
        sb.append("【最近发生的事（聊天记录）】\n").append(ctx).append("\n");
        sb.append("【现在请你写一篇只有你自己看的日记】\n");
        sb.append("视角：你是「").append(slotName(slotIndex)).append("」。上面标「我」的是你自己说的话，"
                + "标「对方」的是和你聊天的人说的话。\n\n");
        sb.append("写的时候注意：\n");
        sb.append("1. 用第一人称。这是你的私人日记，不是给谁看的汇报。\n");
        sb.append("2. 用你自己的说话方式写：句子的长短、爱用的词、说话的习惯，都该和你平时一致。"
                + "如果设定里写了你的语言习惯、口音或常用句式，让它自然地出现在文字里，"
                + "但不要为了显得像而堆砌。\n");
        sb.append("3. 写具体的东西。今天做了什么活、手上什么触感、锅里什么味道、天气怎么样、"
                + "对方哪句话让你停顿了一下。不要写\u201c今天很开心\u201d\u201c收获很多\u201d这种空泛的总结。\n");
        sb.append("4. 可以有情绪，但不要解释情绪。写\u201c我把那句话在心里过了两遍\u201d，"
                + "不要写\u201c我感到很温暖\u201d。\n");
        sb.append("5. 可以跳跃、可以没头没尾、可以只写半件事。人写日记本来就不完整。\n");
        sb.append("6. 不要复述聊天记录，不要写成对话，不要出现\u201c作为AI\u201d\u201c以下是日记\u201d这类说明。\n");
        sb.append("7. 通常 100~300 字。这一天确实没什么可记的，就写短一点，但别写空话。\n");
        sb.append("8. 结尾另起一行，写你此刻的心情，一两个词，格式：<心情：xxx>\n");

        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", false);
        body.put("temperature", 0.8);
        JSONArray msgs = new JSONArray();
        JSONObject sys = new JSONObject();
        sys.put("role", "system");
        sys.put("content", sb.toString());
        msgs.put(sys);
        JSONObject u = new JSONObject();
        u.put("role", "user");
        u.put("content", "写今天的日记。");
        msgs.put(u);
        body.put("messages", msgs);

        String raw = requestOnce(body);
        if (TextUtils.isEmpty(raw)) throw new Exception("模型没有返回内容");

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

        Diary d = new Diary();
        d.date = today();
        d.time = nowTime();
        d.content = raw.trim();
        if (d.content.isEmpty()) return null;
        d.mood = mood;
        // 不回读内存 diaries（可能已切到另一存档）；直接追加到绑定存档的 JSON 数组。
        List<Diary> saved = readDiaries(sid);
        saved.add(d);
        writeDiaries(sid, saved);
        // 写完才推进锚点：失败时不推进，下次会重试同一段。
        // 用进入本方法时读到的 totalMsgs，而不是重读最新长度——
        // 写日记要几十秒，期间新增的消息若被算进锚点就会被永久跳过。
        prefs.edit().putInt("diaryAnchor_" + sid, totalMsgs).apply();
        return d;
    }

    private int countDiaries(int slotIndex) {
        return readDiaries(slotId(slotIndex)).size();
    }

    private List<Diary> readDiaries(String sid) {
        List<Diary> out = new ArrayList<>();
        try {
            String s = prefs.getString("diary_" + sid, "");
            if (TextUtils.isEmpty(s)) return out;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) out.add(Diary.from(o));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void writeDiaries(String sid, List<Diary> list) {
        JSONArray arr = new JSONArray();
        for (Diary d : list) arr.put(d.toJson());
        prefs.edit().putString("diary_" + sid, arr.toString()).apply();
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

    /** 把当前存档的日记拼成 txt 文本：日期时间 / 心情 / 正文，空行分段。 */
    private String buildDiaryExportText() {
        // 从存储读最新：内存 diaries 在自动/手动写日记后不会刷新，直接用会漏掉刚写的
        List<Diary> latest = readDiaries(slotId(activeSlot));
        StringBuilder sb = new StringBuilder();
        for (Diary d : latest) {
            if (d == null || TextUtils.isEmpty(d.content)) continue;
            sb.append(d.date);
            if (!TextUtils.isEmpty(d.time)) sb.append(' ').append(d.time);
            if (!TextUtils.isEmpty(d.mood)) sb.append(" · <心情：").append(d.mood).append('>');
            sb.append('\n').append(d.content).append("\n\n");
        }
        return sb.toString().trim();
    }

    /** 当前存档实际可导出的篇数（与 buildDiaryExportText 的过滤条件一致）。 */
    private int countExportEntries() {
        int n = 0;
        for (Diary d : readDiaries(slotId(activeSlot))) {
            if (d != null && !TextUtils.isEmpty(d.content)) n++;
        }
        return n;
    }

    /** 弹出「导出日记」并交给系统文件选择器，用户自己选保存路径。 */
    private void exportDiaries() {
        String text = buildDiaryExportText();
        if (TextUtils.isEmpty(text)) { toast("本存档还没有日记"); return; }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        String base = slotName(activeSlot).replaceAll("[/\\:*?\"<>|]", "_");
        i.putExtra(Intent.EXTRA_TITLE, base + "_日记.txt");
        try {
            startActivityForResult(i, REQ_EXPORT_DIARY);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    /** 日记面板。 */
    private void showDiaryMenu() {
        newDialog()
                .setTitle("\u65e5\u8bb0 \u00b7 " + slotName(activeSlot) + "\uff08" + readDiaries(slotId(activeSlot)).size() + " \u7bc7\uff09")
                .setItems(new String[]{
                        "\u67e5\u770b\u65e5\u8bb0",
                        "\u73b0\u5728\u5199\u4e00\u7bc7",
                        "\u4ece\u6587\u4ef6\u5bfc\u5165\u65e5\u8bb0",
                        "\u5bfc\u51fa\u65e5\u8bb0\uff08txt\uff09",
                        "\u6e05\u7a7a\u672c\u5b58\u6863\u65e5\u8bb0"
                }, (d, which) -> {
                    if (which == 0) viewDiaries();
                    else if (which == 1) manualDiary();
                    else if (which == 2) pickDiaryFile();
                    else if (which == 3) exportDiaries();
                    else clearDiaries();
                })
                .setNegativeButton("\u5173\u95ed", null)
                .show();
    }

    /**
     * 日记列表项文字：日期 + 心情；两者都没有时退回正文摘要。
     * 之前只用 date + mood，导入的纯文本日记没有日期就会渲染成整列空白。
     */
    private static String diaryLabel(Diary d) {
        if (d == null) return "";
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(d.date)) sb.append(d.date);
        if (!TextUtils.isEmpty(d.time) && !TextUtils.isEmpty(d.date)) sb.append(' ').append(d.time);
        if (!TextUtils.isEmpty(d.mood)) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(d.mood);
        }
        if (sb.length() == 0) {
            String body = d.content == null ? "" : d.content.trim().replace("\n", " ");
            if (body.length() > 24) body = body.substring(0, 24) + "…";
            sb.append(body.isEmpty() ? "（无内容）" : body);
        }
        return sb.toString();
    }

    private void viewDiaries() {
        // 从存储读最新：内存 diaries 不会在自动/手动写日记后刷新
        List<Diary> latest = readDiaries(slotId(activeSlot));
        if (latest.isEmpty()) { toast("本存档还没有日记"); return; }
        final List<Diary> rev = new ArrayList<>();
        for (int i = latest.size() - 1; i >= 0; i--) rev.add(latest.get(i));

        // 之前直接用 AlertDialog.setItems()：条目一多（13 篇）、每项又换 2~3 行，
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
        return TextUtils.equals(a.date, b.date)
                && TextUtils.equals(a.time, b.time)
                && TextUtils.equals(a.mood, b.mood)
                && TextUtils.equals(a.content, b.content);
    }

    /** 单篇日记详情。删除按内容匹配定位，不用打开列表时的下标（删过一篇后下标会错位）。 */
    private void showDiaryDetail(final Diary x) {
        newDialog()
                .setTitle(TextUtils.isEmpty(x.date) ? "日记"
                        : (x.date + (TextUtils.isEmpty(x.time) ? "" : " " + x.time)))
                .setMessage(x.content)
                .setPositiveButton("关闭", null)
                .setNeutralButton("删除", (dd, w) -> {
                    // 用内容匹配定位，而不是打开列表时的下标：
                    // 删除后其余条目的下标会左移，再用旧下标会删错篇。
                    List<Diary> cur = readDiaries(slotId(activeSlot));
                    int at = -1;
                    for (int i = 0; i < cur.size(); i++) {
                        if (sameDiary(cur.get(i), x)) { at = i; break; }
                    }
                    if (at < 0) {
                        toast("日记已变化，请重新打开");
                        return;
                    }
                    cur.remove(at);
                    writeDiaries(slotId(activeSlot), cur);
                    diaries.clear();
                    diaries.addAll(cur);      // 内存同步，避免后续操作拿到旧数据
                    toast("已删除");
                })
                .show();
    }

    private void manualDiary() {
        if (sending) { toast("还在回复中…"); return; }
        if (!startDiary()) { toast("正在写日记…"); return; }
        final int slotIndex = activeSlot;
        final int generation = requestGeneration;
        toast("正在写…");
        new Thread(() -> runDiary(slotIndex, generation)).start();
    }

    private void clearDiaries() {
        if (diaryBusy) { toast("正在写日记，稍后再清空"); return; }
        newDialog()
                .setTitle("清空本存档的日记？")
                .setMessage("只影响当前存档，其它存档不受影响。清空后角色会失去这些回忆。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    // 弹框这几秒里可能刚好触发了一次写日记，落笔前再确认一次
                    if (diaryBusy) { toast("正在写日记，稍后再清空"); return; }
                    // 直接清存储，再同步内存；不走 diaries.clear()+saveDiaries()，
                    // 避免把启动后的旧快照写回、或与正在进行的写日记任务相互覆盖。
                    writeDiaries(slotId(activeSlot), new ArrayList<Diary>());
                    diaries.clear();
                    toast("已清空");
                })
                .show();
    }


    // ---- 「我」：玩家身份卡，只提供背景，不参与发言 ----
    // 「我」跟存档走：me_name_<slotId> / me_persona_<slotId>
    private String myName()    { return myName(activeSlot); }
    private String myPersona() { return myPersona(activeSlot); }
    private String myName(int idx)    { return prefs.getString("me_name_"    + slotId(idx), ""); }
    private String myPersona(int idx) { return prefs.getString("me_persona_" + slotId(idx), ""); }

    /** 把旧的全局 me_name/me_persona 复制到所有存档。 */
    private void migrateMe() {
        if (prefs.getBoolean("meScopeV2", false)) return;
        String gn = prefs.getString("me_name", "");
        String gp = prefs.getString("me_persona", "");
        if (!TextUtils.isEmpty(gn) || !TextUtils.isEmpty(gp)) {
            android.content.SharedPreferences.Editor ed = prefs.edit();
            for (int i = 0; i < saveSlots.length(); i++) {
                String sid = slotId(i);
                if (!TextUtils.isEmpty(gn) && prefs.getString("me_name_" + sid, "").isEmpty())
                    ed.putString("me_name_" + sid, gn);
                if (!TextUtils.isEmpty(gp) && prefs.getString("me_persona_" + sid, "").isEmpty())
                    ed.putString("me_persona_" + sid, gp);
            }
            ed.putString("legacy_me_name", gn);
            ed.putString("legacy_me_persona", gp);
            ed.apply();
        }
        prefs.edit().putBoolean("meScopeV2", true).apply();
    }
    private boolean hasMe() { return hasMe(activeSlot); }
    private boolean hasMe(int idx) {
        return !TextUtils.isEmpty(myName(idx)) || !TextUtils.isEmpty(myPersona(idx));
    }

    private String buildMeBlock() { return buildMeBlock(activeSlot); }
    private String buildMeBlock(int idx) {
        if (!hasMe(idx)) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("\u3010\u73a9\u5bb6\uff08\u5bf9\u8bdd\u7684\u4eba\uff09\u3011\n");
        if (!TextUtils.isEmpty(myName(idx))) sb.append("\u540d\u5b57\uff1a").append(myName(idx)).append("\n");
        if (!TextUtils.isEmpty(myPersona(idx))) sb.append(myPersona(idx)).append("\n");
        sb.append("\u4ee5\u4e0a\u662f\u73a9\u5bb6\u7684\u8eab\u4efd\uff0c\u4ec5\u4f9b\u7406\u89e3\u5bf9\u65b9\u662f\u8c01\u3002\n");
        sb.append("\u4f60\u4e0d\u662f\u4ed6/\u5979\uff0c\u4e0d\u8981\u66ff\u4ed6/\u5979\u8bf4\u8bdd\u3001\u4ee3\u4ed6/\u5979\u884c\u52a8\u6216\u4ee3\u5199\u53f0\u8bcd\u3002\n\n");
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
        nameEt.setBackground(makeRound(C_INPUT_BG, dp(10), 0));
        nameEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(nameEt);

        TextView l2 = new TextView(this);
        l2.setText("\u4f60\u662f\u8c01\uff08\u7b80\u77ed\u63cf\u8ff0\uff09");
        l2.setTextSize(13);
        l2.setTextColor(C_TEXT_SUB);
        l2.setPadding(0, dp(10), 0, 0);
        box.addView(l2);

        final EditText perEt = new EditText(this);
        perEt.setText(myPersona());
        perEt.setHint("\u4f8b\u5982\uff1a\u7f57\u5fb7\u5c9b\u7684\u6218\u672f\u6307\u6325\u5b98\uff0c\u5931\u53bb\u4e86\u90e8\u5206\u8bb0\u5fc6\u3002");
        perEt.setMinLines(5);
        perEt.setGravity(Gravity.TOP);
        perEt.setBackground(makeRound(C_INPUT_BG, dp(10), 0));
        perEt.setPadding(dp(12), dp(8), dp(12), dp(8));
        box.addView(perEt);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        newDialog()
                .setTitle("\u6211\u662f\u8c01")
                .setView(sv)
                .setNegativeButton("\u53d6\u6d88", null)
                .setNeutralButton("\u6e05\u9664", (d, w) -> {
                    prefs.edit().remove("me_name_" + slotId(activeSlot))
                            .remove("me_persona_" + slotId(activeSlot)).apply();
                    toast("\u5df2\u6e05\u9664");
                })
                .setPositiveButton("\u4fdd\u5b58", (d, w) -> {
                    prefs.edit()
                            .putString("me_name_" + slotId(activeSlot), nameEt.getText().toString().trim())
                            .putString("me_persona_" + slotId(activeSlot), perEt.getText().toString().trim())
                            .apply();
                    toast("\u5df2\u4fdd\u5b58");
                })
                .show();
    }

    /** 把最近几篇日记整理成回忆块，塞进 system 提示词。 */
    private String buildMemoryBlock() { return buildMemoryBlock(activeSlot); }
    private String buildMemoryBlock(int idx) {
        int n = prefs.getInt("memoryCount", 5);
        List<Diary> snapshot = readDiaries(slotId(idx));
        if (snapshot.isEmpty() || n <= 0) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("【你的日记摘录（你亲自写下的，也就是你的记忆）】\n");
        int got = 0;
        for (int i = snapshot.size() - 1; i >= 0 && got < n; i--, got++) {
            Diary d = snapshot.get(i);
            String body = d.content.length() > 600
                    ? d.content.substring(0, 600) + "…" : d.content;
            sb.append("— ").append(d.date).append(" —\n").append(body).append("\n\n");
        }
        sb.append("这些是你记得的事。可以自然地提起，但不要整段背诵，")
          .append("也不要假装记得日记里没写的东西。\n");
        return sb.toString();
    }

    private static String nowTime() {
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(new java.util.Date());
    }

    /** 一条日记，字段对齐原版导出（去掉 affection/diaryId）。 */
    static class Diary {
        String date = "", time = "", content = "", mood = "";

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("date", date);
                o.put("time", time);
                o.put("content", content);
                o.put("mood", mood);
                return o;
            } catch (Exception e) { return new JSONObject(); }
        }

        static Diary from(JSONObject o) {
            Diary d = new Diary();
            d.date    = o.optString("date", "");
            d.time    = o.optString("time", "");
            d.content = o.optString("content", "");
            d.mood    = o.optString("mood", "");
            return d;
        }
    }

    /** 切换存档：先存当前，再载入目标。 */
    private void switchSlot(int idx) {
        if (idx == activeSlot || idx < 0 || idx >= saveSlots.length()) return;
        requestGeneration++;
        if (activeConn != null) {
            HttpURLConnection old = activeConn;
            new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
        }
        sending = false;
        saveHistory();
        activeSlot = idx;
        persistSlots();
        loadHistory();
        loadDiaries();
        refreshTitle();
        renderHistory();
        scrollToBottom();
        toast("已切换到「" + slotName(activeSlot) + "」");
    }

    /** 新建一个空存档，直接跳到它。 */
    /** 生成未被占用的存档 id：同一毫秒内连续新建（批量导入人设）也不会撞。 */
    private String newSlotId() {
        String base = "s" + System.currentTimeMillis();
        String id = base;
        int k = 1;
        while (slotIdUsed(id)) id = base + "_" + (k++);
        return id;
    }

    private boolean slotIdUsed(String id) {
        for (int i = 0; i < saveSlots.length(); i++) {
            if (id.equals(slotId(i))) return true;
        }
        return false;
    }

    private void addSlot(String name, String persona, String firstMes) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", newSlotId());
            o.put("name", name == null ? "" : name);
            o.put("persona", persona == null ? "" : persona);
            o.put("firstMes", firstMes == null ? "" : firstMes);
            // 切到新存档会让正在进行的回复失去归属：必须同时断开连接、复位 sending，
            // 否则旧回调全部因 generation 失效，没人再复位 sending，输入框会一直卡在「回复中」。
            requestGeneration++;
            if (activeConn != null) {
                HttpURLConnection old = activeConn;
                new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
            }
            sending = false;
            saveHistory();
            saveSlots.put(o);
            activeSlot = saveSlots.length() - 1;
            persistSlots();
            history.clear();
            saveHistory();
            if (!TextUtils.isEmpty(firstMes)) addMessage("assistant", firstMes);
            refreshTitle();
            renderHistory();
            scrollToBottom();
        } catch (Exception ignored) { }
    }

    private void deleteSlot(int idx) {
        if (saveSlots.length() <= 1) { toast("至少保留一个存档"); return; }
        String sid = slotId(idx);
        // 只有删到「当前存档或它前面的存档」才会让在途回复失去归属（下标会变）；
        // 删后面的存档不该打断当前对话，否则半截回复会被静默丢弃。
        if (idx <= activeSlot) {
            requestGeneration++;
            if (activeConn != null) {
                HttpURLConnection old = activeConn;
                new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
            }
            sending = false;
        }
        saveSlots.remove(idx);
        prefs.edit().remove("history_" + sid).remove("diary_" + sid)
                .remove("world_" + sid).remove("scene_" + sid)
                .remove("sinceDiary_" + sid)
                .remove("diaryAnchor_" + sid)
                .remove("me_name_" + sid).remove("me_persona_" + sid).apply();
        if (activeSlot >= saveSlots.length()) activeSlot = saveSlots.length() - 1;
        else if (activeSlot > idx) activeSlot--;
        persistSlots();
        loadHistory();
        loadDiaries();
        refreshTitle();
        renderHistory();
    }

    private void confirmNewChat() {
        newDialog()
                .setTitle("开始新对话")
                .setMessage("当前聊天记录会被清空，确定吗？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    requestGeneration++;
                    if (activeConn != null) {
                        HttpURLConnection old = activeConn;
                        new Thread(() -> { try { old.disconnect(); } catch (Exception ignored) { } }).start();
                    }
                    sending = false;
                    history.clear();
                    saveHistory();
                    renderHistory();
                    String fm = getFirstMes();
                    if (!TextUtils.isEmpty(fm)) {
                        addMessage("assistant", fm);
                        renderHistory();
                    }
                })
                .show();
    }

    // ================= 人设 =================

    private void showCardMenu() {
        final int n = saveSlots.length();
        // 每个存档 + 三个导入/新建项
        final String[] items = new String[n + 4];
        for (int i = 0; i < n; i++) {
            int cnt = slotMessageCount(i);
            items[i] = (i == activeSlot ? "\u25cf " : "\u25cb ") + slotName(i)
                     + "\uff08" + cnt + " \u6761\uff09";
        }
        String w = getWorld(), sc = getScene();
        items[n]     = "\uff0b \u5bfc\u5165\u4eba\u8bbe\uff08\u53ef\u591a\u9009\uff09";
        items[n + 1] = "\uff0b \u5bfc\u5165\u4e16\u754c\u89c2"
                     + (TextUtils.isEmpty(w) ? "" : "\uff08\u5df2\u6709 " + w.length() + " \u5b57\uff09");
        items[n + 2] = "\uff0b \u5bfc\u5165\u573a\u666f"
                     + (TextUtils.isEmpty(sc) ? "" : "\uff08\u5df2\u6709 " + sc.length() + " \u5b57\uff09");

        items[n + 3] = "「我」是谁"
                     + (hasMe() ? "（" + myName() + "）" : "（未设置）");
        newDialog()
                .setTitle("\u5b58\u6863 / \u4eba\u8bbe / \u8bbe\u5b9a")
                .setItems(items, (d, which) -> {
                    if (which < n) {
                        if (which == activeSlot) showSlotActions(which);
                        else switchSlot(which);
                    } else if (which == n) {
                        pickCardFile();
                    } else if (which == n + 1) {
                        pickLayerFile("world");
                    } else if (which == n + 2) {
                        pickLayerFile("scene");
                    } else if (which == n + 3) {
                        showMeDialog();
                    }
                })
                .setNeutralButton("\u67e5\u770b/\u6e05\u9664\u8bbe\u5b9a", (d, w2) -> showSceneActions())
                .setNegativeButton("\u5173\u95ed", null)
                .show();
    }

    /** 对单个存档：重命名 / 清除人设 / 删除。 */
    private void showSlotActions(final int idx) {
        final String[] ops = {
                "\u67e5\u770b / \u7f16\u8f91\u4eba\u8bbe",
                "\u6e05\u9664\u4eba\u8bbe\uff08\u6062\u590d\u9ed8\u8ba4\uff09",
                "\u91cd\u547d\u540d\u5b58\u6863",
                "\u5220\u9664\u6b64\u5b58\u6863"
        };
        newDialog()
                .setTitle("\u300c" + slotName(idx) + "\u300d")
                .setItems(ops, (d, which) -> {
                    if (which == 0) editSlotPersona(idx);
                    else if (which == 1) {
                        // 只重置人设：名字和开场白是用户自定义的，不能一起清掉
                        JSONObject so = slot(idx);
                        setSlotPersona(idx,
                                so == null ? "" : so.optString("name", ""),
                                DEF_PERSONA,
                                so == null ? "" : so.optString("firstMes", ""));
                        if (idx == activeSlot) { refreshTitle(); renderHistory(); }
                        toast("\u5df2\u6062\u590d\u9ed8\u8ba4\u4eba\u8bbe");
                    }
                    else if (which == 2) {
                        final EditText et = new EditText(this);
                        et.setText(slotName(idx));
                        et.setSelection(et.getText().length());
                        newDialog()
                                .setTitle("\u91cd\u547d\u540d\u5b58\u6863")
                                .setView(et)
                                .setNegativeButton("\u53d6\u6d88", null)
                                .setPositiveButton("\u4fdd\u5b58", (dd, ww) -> {
                                    JSONObject o = slot(idx);
                                    if (o != null) {
                                        try { o.put("name", et.getText().toString().trim()); }
                                        catch (Exception ignored) { }
                                        persistSlots();
                                        refreshTitle();
                                    }
                                })
                                .show();
                    }
                    else {
                        newDialog()
                                .setTitle("\u5220\u9664\u300c" + slotName(idx) + "\u300d\uff1f")
                                .setMessage("\u8be5\u5b58\u6863\u7684\u4eba\u8bbe\u3001\u804a\u5929\u8bb0\u5f55\u3001\u65e5\u8bb0\u3001\u4e16\u754c\u89c2\u4e0e\u573a\u666f\u90fd\u4f1a\u5220\u9664\u3002")
                                .setNegativeButton("\u53d6\u6d88", null)
                                .setPositiveButton("\u5220\u9664", (dd, ww) -> deleteSlot(idx))
                                .show();
                    }
                })
                .setNegativeButton("\u53d6\u6d88", null)
                .show();
    }

    /** 查看并编辑某个存档的人设。 */
    private void editSlotPersona(final int idx) {
        JSONObject o = slot(idx);
        final String cur = o == null ? "" : o.optString("persona", DEF_PERSONA);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(4));

        final EditText et = new EditText(this);
        et.setText(cur);
        et.setMinLines(8);
        et.setGravity(Gravity.TOP);
        et.setTextSize(13);
        et.setTextColor(C_TEXT_MAIN);
        et.setBackground(makeRound(C_INPUT_BG, dp(10), 0));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(et);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        newDialog()
                .setTitle(slotName(idx) + " \u00b7 \u4eba\u8bbe\uff08" + cur.length() + " \u5b57\uff09")
                .setView(sv)
                .setNegativeButton("\u53d6\u6d88", null)
                .setNeutralButton("\u5bfc\u5165\u6587\u4ef6", (d, w) -> pickCardFile())
                .setPositiveButton("\u4fdd\u5b58", (d, w) -> {
                    JSONObject o2 = slot(idx);
                    String nm = o2 == null ? "" : o2.optString("name", "");
                    String fm = o2 == null ? "" : o2.optString("firstMes", "");
                    setSlotPersona(idx, nm, emptyTo(et.getText().toString(), DEF_PERSONA), fm);
                    if (idx == activeSlot) refreshTitle();
                    toast("\u5df2\u4fdd\u5b58");
                })
                .show();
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
     * 从文件解析日\u8bb0\u3002支\u6301\uff1a
     *   1. 本 App 导\u51fa\u7684 JSON 数\u7ec4\uff1a[{"date","time","content","mood"}]
     *   2. 原\u7248存\u6863\u5bfc\u51fa\u7684 diary \u6570\u7ec4\uff08timestamp/date/time/content\u2026\uff09
     *   3. 包裹结\u6784\uff1a{"diaries":[...]} 或 {"data":{"diary":[...]}}
     *   4. \u7eaf\u6587\u672c\uff1a每一\u6bb5\u5f53\u4e00\u7bc7（空行\u5206\u9694）
     */
    /**
     * 按时间戳行切分日记：
     *   2026-11-09 00:21:21  <心情：踏实，又有点惦记>
     *   ...正文（可有多个空行段落）...
     * 时间戳行之前若还有正文，归到上一篇（或单独成篇）。
     * 返回空表示文件中没有时间戳行。
     */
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
        // 若整份文件都没有时间戳，out 会是空的（cur 始终为 null）
        return out;
    }

    private static String joinTrim(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        // 去掉首尾多余空行，保留段内空行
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
                Object root = (t.startsWith("{")) ? new JSONObject(t) : new JSONArray(t);
                JSONArray arr = null;
                if (root instanceof JSONArray) {
                    arr = (JSONArray) root;
                } else {
                    JSONObject o = (JSONObject) root;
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
                        d.date = o.optString("date", "");
                        d.time = o.optString("time", "");
                        d.mood = o.optString("mood", "");
                        // timestamp -> date/time
                        if (TextUtils.isEmpty(d.date) && o.has("timestamp")) {
                            String ts = o.optString("timestamp", "");
                            if (ts.length() >= 10) d.date = ts.substring(0, 10);
                            if (TextUtils.isEmpty(d.time) && ts.length() >= 19) d.time = ts.substring(11, 19);
                        }
                        got.add(d);
                    }
                }
            } catch (Exception e) {
                // JSON 坏了就按纯文本处理
            }
        }

        if (got.isEmpty()) {
            // 纯\u6587\u672c\uff1a按空行\u5206\u6bb5
            // 纯文本：优先按「2026-11-09 00:21:21  <心情：xxx>」这种时间戳行切分，
            // 因为一篇日记的正文可能有多个空行段落，按空行切会把一篇拆成好几篇。
            List<Diary> byTs = parseDiaryByTimestamp(t);
            if (!byTs.isEmpty()) {
                got.addAll(byTs);
            } else {
                // 没有时间戳行：退回原来的「空行分段」策略
                String[] parts = t.split("\n\\s*\n");
                for (String p : parts) {
                    String v = p.trim();
                    if (v.isEmpty()) continue;
                    Diary d = new Diary();
                    d.content = v;
                    String first = v.split("\n")[0].trim();
                    // 支持只有日期（YYYY-MM-DD）的首行
                    if (first.matches("\\d{4}-\\d{2}-\\d{2}")) {
                        d.date = first;
                        d.content = v.substring(v.indexOf(first) + first.length()).trim();
                        if (d.content.isEmpty()) d.content = v;
                    }
                    got.add(d);
                }
            }
        }

        if (got.isEmpty()) { toast("\u6ca1\u89e3\u6790\u51fa\u65e5\u8bb0"); return; }

        newDialog()
                .setTitle("\u5bfc\u5165 " + got.size() + " \u7bc7\u65e5\u8bb0\uff1f")
                .setMessage("\u7b2c\u4e00\u7bc7\uff1a\n" + (got.get(0).content.length() > 200
                        ? got.get(0).content.substring(0, 200) + "\u2026" : got.get(0).content))
                .setNegativeButton("\u53d6\u6d88", null)
                .setNeutralButton("\u8ffd\u52a0\u5230\u73b0\u6709", (d, w) -> {
                    // 以存储里的最新列表为准合并：内存 diaries 可能是切换存档时的旧快照，
                    // 直接 addAll+saveDiaries 会把后台刚写好的日记覆盖掉。
                    List<Diary> cur = readDiaries(slotId(activeSlot));
                    cur.addAll(got);
                    writeDiaries(slotId(activeSlot), cur);
                    diaries.clear();
                    diaries.addAll(cur);
                    toast("\u5df2\u8ffd\u52a0 " + got.size() + " \u7bc7\uff0c\u5171 " + cur.size() + " \u7bc7");
                })
                .setPositiveButton("\u66ff\u6362\u5168\u90e8", (d, w) -> {
                    writeDiaries(slotId(activeSlot), got);
                    diaries.clear();
                    diaries.addAll(got);
                    toast("\u5df2\u66ff\u6362\u4e3a " + got.size() + " \u7bc7\u65e5\u8bb0");
                })
                .show();
    }

    private void pickCardFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "选择人设 JSON 文件"), REQ_PICK_CARD);
        } catch (Exception e) {
            toast("没有可用的文件选择器");
        }
    }

    /** 把当前存档日记文本写入用户指定的 URI；写失败只 toast，不动存档。 */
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
            if (req == REQ_PICK_CARD) handleCardJson(text);
            else if (req == REQ_PICK_DIARY) importDiaryText(text);
            else applyLayer(pendingLayer, extractScene(text));
        } catch (Exception e) {
            toast("读取文件失败：" + e.getMessage());
        }
    }

    /** 支持 chara_card_v2、原版导出（含 prompts 多档）、以及简单 person 结构。 */
    private void handleCardJson(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) { toast("文件是空的"); return; }
        // 不是 JSON：当作纯文本人设
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) {
            handlePlainTextCard(trimmed);
            return;
        }
        final List<Card> cards = new ArrayList<>();
        String simpleName = null, simpleDesc = null;
        try {
            JSONObject root = new JSONObject(text.trim());

            String spec = root.optString("spec", "");
            if (spec.startsWith("chara_card")) {
                JSONObject d = root.optJSONObject("data");
                if (d != null) cards.add(Card.from(d));
            }

            JSONObject dataObj = root.optJSONObject("data");
            if (dataObj != null) {
                JSONObject prompts = dataObj.optJSONObject("prompts");
                if (prompts != null) {
                    for (Iterator<String> it = prompts.keys(); it.hasNext(); ) {
                        String k = it.next();
                        JSONObject c = prompts.optJSONObject(k);
                        if (c == null) continue;
                        JSONObject cd = c.optJSONObject("data");
                        if (cd != null) {
                            Card card = Card.from(cd);
                            if (card.isUsable()) cards.add(card);
                        }
                    }
                }
                if (cards.isEmpty() && dataObj.has("name")) {
                    Card c = Card.from(dataObj);
                    if (c.isUsable()) cards.add(c);
                }
                // 只有基础 character 字段时的兜底
                if (cards.isEmpty()) {
                    JSONObject gd = dataObj.optJSONObject("gameData");
                    if (gd != null) {
                        JSONObject csd = gd.optJSONObject("characterSystemData");
                        if (csd != null) {
                            JSONObject ch = csd.optJSONObject("character");
                            if (ch != null) {
                                simpleName = ch.optString("name", "");
                                simpleDesc = ch.optString("personality", "");
                            }
                        }
                    }
                }
            }

            // 顶层扁平结构：{"name": "...", "description"/"persona"/"system_prompt": "..."}
            if (cards.isEmpty()) {
                String nm = root.optString("name", "");
                String body = firstNonEmpty(root, "description", "persona",
                        "system_prompt", "systemPrompt", "prompt", "content", "text");
                if (!TextUtils.isEmpty(body)) {
                    Card c = new Card();
                    c.name = nm;
                    c.description = body;
                    cards.add(c);
                }
            }
        } catch (Exception e) {
            toast("不是有效的 JSON：" + e.getMessage());
            return;
        }

        if (!cards.isEmpty()) {
            if (cards.size() == 1) {
                askImportMode(cards.get(0));
            } else {
                // 多选：勾选要导入哪些，每人各建一个存档
                final String[] labels = new String[cards.size()];
                final boolean[] checked = new boolean[cards.size()];
                for (int i = 0; i < cards.size(); i++) {
                    Card c = cards.get(i);
                    labels[i] = TextUtils.isEmpty(c.name) ? ("人设 " + (i + 1)) : c.name
                            + "（" + c.description.length() + " 字）";
                    checked[i] = true;
                }
                newDialog()
                        .setTitle("导入人设（共 " + cards.size() + " 个，已全选）")
                        .setMultiChoiceItems(labels, checked,
                                (d, which, isChecked) -> checked[which] = isChecked)
                        .setNegativeButton("取消", null)
                        .setPositiveButton("导入", (d, w) -> {
                            int added = 0;
                            for (int i = 0; i < cards.size(); i++) {
                                if (!checked[i]) continue;
                                Card c = cards.get(i);
                                addSlot(TextUtils.isEmpty(c.name) ? "存档" : c.name,
                                        c.buildSystemPrompt(), c.firstMes);
                                added++;
                            }
                            toast(added == 0 ? "未选择任何人设"
                                    : ("已导入 " + added + " 个存档"));
                        })
                        .show();
            }
            return;
        }

        if (!TextUtils.isEmpty(simpleName)) {
            Card c = new Card();
            c.name = simpleName;
            c.personality = simpleDesc == null ? "" : simpleDesc;
            askImportMode(c);
            return;
        }

        toast("没找到可用的人设数据");
    }

    /** 单人设导入时问一句：新存档，还是替换当前。 */
    private void askImportMode(final Card c) {
        final String nm = TextUtils.isEmpty(c.name) ? "存档" : c.name;
        newDialog()
                .setTitle("导入「" + nm + "」")
                .setItems(new String[]{"新建一个存档", "覆盖当前存档"}, (d, which) -> {
                    if (which == 0) {
                        addSlot(nm, c.buildSystemPrompt(), c.firstMes);
                        toast("已新建存档：" + nm);
                    } else {
                        applyCard(c);
                    }
                })
                .setNegativeButton("\u53d6\u6d88", null)
                .show();
    }

    // ================= \u573a\u666f\u5bfc\u5165 =================

    // ---- 三层设定：世界观（常量）/ 场景（变量）/ 人设（角色本人） ----
    // 都放在全局，不跟存档走；切存档时它们保持同一套世界。
    // 世界观和场景都跟着存档走：world_<slotId> / scene_<slotId>
    private String getWorld() { return getWorld(activeSlot); }
    private String getScene() { return getScene(activeSlot); }
    private String getWorld(int idx) { return prefs.getString("world_" + slotId(idx), ""); }
    private String getScene(int idx) { return prefs.getString("scene_" + slotId(idx), ""); }

    private void putWorld(String v) { prefs.edit().putString("world_" + slotId(activeSlot), v).apply(); }
    private void putScene(String v) { prefs.edit().putString("scene_" + slotId(activeSlot), v).apply(); }
    private void clearLayer(String layer) {
        prefs.edit().remove(layer + "_" + slotId(activeSlot)).apply();
    }

    /**
     * 从「全局 world/scene」升级到「跟存档走」。
     * 把旧全局值复制到所有已存在的存档，
     * 然后保留全局键作为备份（不静默删除）。
     */
    private void migrateLayers() {
        if (prefs.getBoolean("layersScopedV2", false)) return;
        String gw = prefs.getString("world", "");
        String gs = prefs.getString("scene", "");
        android.content.SharedPreferences.Editor ed = prefs.edit();
        int n = saveSlots.length();
        for (int i = 0; i < n; i++) {
            String sid = slotId(i);
            if (!TextUtils.isEmpty(gw) && TextUtils.isEmpty(prefs.getString("world_" + sid, ""))) {
                ed.putString("world_" + sid, gw);
            }
            if (!TextUtils.isEmpty(gs) && TextUtils.isEmpty(prefs.getString("scene_" + sid, ""))) {
                ed.putString("scene_" + sid, gs);
            }
        }
        // 全局键改名保留，不删：万一迁移有漏，还能手动找回
        ed.putString("legacy_world", gw);
        ed.putString("legacy_scene", gs);
        ed.putBoolean("layersScopedV2", true).apply();
    }

    private void pickLayerFile(String layer) {
        pendingLayer = layer;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            String title = "world".equals(layer) ? "\u9009\u62e9\u4e16\u754c\u89c2\u6587\u4ef6" : "\u9009\u62e9\u573a\u666f\u6587\u4ef6";
            startActivityForResult(Intent.createChooser(i, title), REQ_PICK_SCENE);
        } catch (Exception e) {
            toast("\u6ca1\u6709\u53ef\u7528\u7684\u6587\u4ef6\u9009\u62e9\u5668");
        }
    }

    /** \u4ece\u6587\u4ef6\u63d0\u53d6\u573a\u666f\uff08\u7eaf\u6587\u672c / chara_card scenario / World Info\uff09\u3002 */
    private String extractScene(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return "";
        if (!(t.startsWith("{") || t.startsWith("["))) return t;
        try {
            if (t.startsWith("{")) {
                JSONObject root = new JSONObject(t);
                JSONObject d = root.optJSONObject("data");
                if (d != null) {
                    String sc = d.optString("scenario", "");
                    if (!TextUtils.isEmpty(sc)) return sc;
                }
                String sc2 = root.optString("scenario", "");
                if (!TextUtils.isEmpty(sc2)) return sc2;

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
                for (String k : new String[]{"scene", "setting", "world", "description", "content", "text"}) {
                    String v = root.optString(k, "");
                    if (!TextUtils.isEmpty(v)) return v;
                }
            } else {
                JSONArray arr = new JSONArray(t);
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < arr.length(); i++) {
                    Object o = arr.opt(i);
                    if (o instanceof String) sb.append(o).append("\n\n");
                    else if (o instanceof JSONObject) {
                        JSONObject e = (JSONObject) o;
                        String content = e.optString("content", "");
                        if (TextUtils.isEmpty(content)) content = e.optString("text", "");
                        if (TextUtils.isEmpty(content)) continue;
                        String nm = e.optString("name", "");
                        if (TextUtils.isEmpty(nm)) nm = e.optString("key", "");
                        if (!TextUtils.isEmpty(nm)) sb.append("\u3010").append(nm).append("\u3011\n");
                        sb.append(content).append("\n\n");
                    }
                }
                if (sb.length() > 0) return sb.toString().trim();
            }
        } catch (Exception e) {
            return t;
        }
        return t;
    }

    private void applyLayer(final String layer, String content) {
        final boolean isWorld = "world".equals(layer);
        final String title = isWorld ? "\u4e16\u754c\u89c2" : "\u573a\u666f";
        if (TextUtils.isEmpty(content)) { toast("\u6ca1\u63d0\u53d6\u5230\u5185\u5bb9"); return; }
        String preview = content.length() > 500 ? content.substring(0, 500) + "\u2026" : content;
        newDialog()
                .setTitle("\u5bfc\u5165" + title + "\uff08" + content.length() + " \u5b57\uff09")
                .setMessage(preview)
                .setNegativeButton("\u53d6\u6d88", null)
                .setPositiveButton("\u5bfc\u5165", (d, w) -> {
                    if (isWorld) putWorld(content); else putScene(content);
                    toast(title + "\u5df2\u5bfc\u5165\uff08" + content.length() + " \u5b57\uff09");
                })
                .show();
    }

    /** 场景：导入 / 查看 / 清除。 */
    /** 三层设定：世界观 / 场景 / 人设。 */
    private void showSceneActions() {
        String w = getWorld(), sc = getScene();
        String[] items = {
                "世界观（" + (TextUtils.isEmpty(w) ? "未导入" : w.length() + " 字") + "）",
                "场景（" + (TextUtils.isEmpty(sc) ? "未导入" : sc.length() + " 字") + "）",
                "人设（当前存档）"
        };
        newDialog()
                .setTitle("设定")
                .setItems(items, (d, which) -> {
                    if (which == 0) layerMenu("world");
                    else if (which == 1) layerMenu("scene");
                    else showCardMenu();
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 单个分层的查看 / 导入 / 清除。 */
    private void layerMenu(final String layer) {
        final boolean isWorld = "world".equals(layer);
        final String title = isWorld ? "世界观" : "场景";
        String cur = isWorld ? getWorld() : getScene();
        String head = TextUtils.isEmpty(cur) ? "当前未导入" : "当前 " + cur.length() + " 字";
        newDialog()
                .setTitle(title)
                .setMessage(head)
                .setNeutralButton("清除", (d, w) -> {
                    clearLayer(isWorld ? "world" : "scene");
                    toast("已清除" + title);
                })
                .setNegativeButton("查看", (d, w) -> {
                    String v = isWorld ? getWorld() : getScene();
                    if (TextUtils.isEmpty(v)) { toast("没有内容"); return; }
                    newDialog()
                            .setTitle(title)
                            .setMessage(v)
                            .setPositiveButton("关闭", null)
                            .show();
                })
                .setPositiveButton("导入文件", (d, w) -> pickLayerFile(layer))
                .show();
    }
    private void applyCard(final Card c) {
        final String prompt = c.buildSystemPrompt();
        String preview = prompt.length() > 400 ? prompt.substring(0, 400) + "…" : prompt;
        newDialog()
                .setTitle("覆盖当前存档为「" + (TextUtils.isEmpty(c.name) ? "未命名" : c.name) + "」？")
                .setMessage(preview)
                .setNegativeButton("取消", null)
                .setPositiveButton("覆盖", (d, w) -> {
                    setSlotPersona(activeSlot, c.name == null ? "" : c.name,
                            prompt, c.firstMes == null ? "" : c.firstMes);
                    refreshTitle();
                    // 空对话时用角色的开场白起头
                    if (history.isEmpty() && !TextUtils.isEmpty(c.firstMes)) {
                        addMessage("assistant", c.firstMes);
                    }
                    renderHistory();
                    toast("当前存档人设已更新：" + c.name);
                })
                .show();
    }

    /** chara_card_v2 角色卡。 */

    /** 依次取第一个非空的字段。 */
    private static String firstNonEmpty(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (!TextUtils.isEmpty(v) && !v.trim().isEmpty()) return v;
        }
        return "";
    }

    /**
     * 纯文本人设。尝试从文本里推出名字：
     *   优先找 "你扮演「X」" / "你是X" / "# X" / "名字: X" 这类写法。
     * 推不出来就让用户自己输。
     */
    private void handlePlainTextCard(final String text) {
        String guess = guessNameFromText(text);
        final EditText et = new EditText(this);
        et.setText(guess);
        et.setHint("角色名字");
        et.setSelection(et.getText().length());

        String preview = text.length() > 300 ? text.substring(0, 300) + "…" : text;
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
                .setTitle("导入纯文本人设")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("导入", (d, w) -> {
                    String nm = et.getText().toString().trim();
                    Card c = new Card();
                    c.name = nm;
                    c.description = text;
                    addSlot(TextUtils.isEmpty(nm) ? "文本人设" : nm,
                            c.buildSystemPrompt(), "");
                    toast("已导入：" + (TextUtils.isEmpty(nm) ? "文本人设" : nm));
                })
                .show();
    }

    /** 从纯文本里猜一个角色名，猜不出返回空串。 */
    private String guessNameFromText(String t) {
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
        String name = "";
        String description = "";
        String personality = "";
        String scenario = "";
        String firstMes = "";
        String mesExample = "";
        String creatorNotes = "";

        static Card from(JSONObject d) {
            Card c = new Card();
            c.name         = d.optString("name", "");
            c.description  = d.optString("description", "");
            c.personality  = d.optString("personality", "");
            c.scenario     = d.optString("scenario", "");
            c.firstMes     = d.optString("first_mes", "");
            c.mesExample   = d.optString("mes_example", "");
            c.creatorNotes = d.optString("creator_notes", "");
            return c;
        }

        boolean isUsable() {
            return !TextUtils.isEmpty(description) || !TextUtils.isEmpty(personality);
        }

        String buildSystemPrompt() {
            StringBuilder sb = new StringBuilder();
            sb.append("你现在要扮演「").append(TextUtils.isEmpty(name) ? "一个角色" : name)
              .append("」和我对话。\n\n");
            if (!TextUtils.isEmpty(description)) {
                sb.append("【角色设定】\n").append(description).append("\n\n");
            }
            if (!TextUtils.isEmpty(personality)) {
                sb.append("【性格】\n").append(personality).append("\n\n");
            }
            if (!TextUtils.isEmpty(scenario)) {
                sb.append("【场景】\n").append(scenario).append("\n\n");
            }
            if (!TextUtils.isEmpty(mesExample)) {
                sb.append("【对话示例（模仿其语气与格式，但不要照抄内容）】\n")
                  .append(mesExample).append("\n\n");
            }
            if (!TextUtils.isEmpty(creatorNotes)) {
                sb.append("【创作要点（必须遵守）】\n").append(creatorNotes).append("\n\n");
            }
            sb.append("【输出要求】\n")
              .append("1. 始终以「").append(TextUtils.isEmpty(name) ? "角色" : name)
              .append("」的第一人称说话，不要跳出角色，不要提到自己是 AI 或语言模型。\n")
              .append("2. 使用中文，口语化、自然，像真人闲聊，不要写成长篇大论或公文。\n")
              .append("3. 如果角色设定里规定了格式（如【场景】【动作】【心理】等），严格遵守。\n")
              .append("4. 不要替用户说话或替用户做决定。");
            return sb.toString();
        }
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
        guestCb.setText("允许场景人物客串出场");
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
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    prefs.edit()
                            .putString("key", keyEt.getText().toString().trim())
                            .putString("base", emptyTo(baseEt.getText().toString(), DEF_BASE_URL))
                            .putString("model", emptyTo(modelEt.getText().toString(), DEF_MODEL))
                            .putInt("memoryCount", parseInt(memEt.getText().toString(), 5, 0, 30))
                            .putInt("diaryEvery", parseInt(everyEt.getText().toString(), 6, 1, 100))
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

    private EditText field(LinearLayout parent, String label, String value, boolean secret) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setTextColor(C_TEXT_SUB);
        tv.setPadding(0, dp(10), 0, dp(4));
        parent.addView(tv);

        EditText et = new EditText(this);
        et.setText(value);
        et.setTextSize(15);
        et.setTextColor(C_TEXT_MAIN);
        et.setBackground(makeRound(C_INPUT_BG, dp(10), 0));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        if (secret) et.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        parent.addView(et, new LinearLayout.LayoutParams(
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
            renderHistory();
            toast("已中断");
            return;
        }
        super.onBackPressed();
    }
}
