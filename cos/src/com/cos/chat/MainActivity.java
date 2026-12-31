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

    int C_PRIMARY, C_PRIMARY_DARK, C_ACCENT, C_TEXT_MAIN, C_TEXT_SUB,
        C_BORDER, C_BG_PAGE, C_BG_CARD, C_INPUT_BG, C_HINT;

    private void applyTheme() {
        glass = new GlassTheme(this, prefs, false);
        privacy.theme(glass);
        if (glass.active()) {
            C_PRIMARY = C_PRIMARY_DARK = glass.accent;
            C_TEXT_MAIN = glass.ink;
            C_TEXT_SUB = C_HINT = glass.muted;
            C_BG_CARD = glass.card;
            C_INPUT_BG = glass.field;
            C_BG_PAGE = C_BORDER = glass.page;
            C_ACCENT = glass.accent;
            return;
        }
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
        return privacy.dialog(theme);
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
    private static final int REQ_EXPORT_ARCHIVE = 1005;
    private static final int REQ_EXPORT_COMPRESSED = 1007;
    private static final int REQ_IMPORT_ARCHIVE = 1006;
    /** 当前要导入的分层：world / scene。 */
    private String pendingLayer = "scene";
    private String pendingDocumentId;
    private int pendingDocumentRequest;

    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private LinearLayout msgContainer;
    private ScrollView  scroll;
    private EditText    input;
    private ImageButton sendBtn;
    private TextView    titleView;
    private View        typingRow;
    private View        previewRow;
    private View retryRow;

    /** 每次请求只带最近这么多条历史（存档仍保存全量）。 */
    private int historyWindow() { return new ChatTuning(prefs).window(); }

    private final List<JSONObject> history = new PagedChat();
    private ChatApi.Request chatRequest;
    private ChatFlow activeFlow;
    private ChatApi.Request diaryRequest;
    private String diaryTarget;
    private boolean sending = false;
    /** 请求/界面代次。切换或删除存档、主动中断时使旧回调失效。 */
    private int requestGeneration = 0;
    /** 写日记是否正在运行（自动与手动共用，防止并发覆盖存档）。 */

    // ---- 多存档：每个存档 = 一个人设 + 它自己的聊天记录 ----
    private JSONArray saveSlots = new JSONArray();
    private int       activeSlot = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        privacy = new ChatPrivacy(this, b);
        prefs = getSharedPreferences("cos", MODE_PRIVATE);
        recovery = new ArchiveRecovery(this, "cos", this::newDialog);
        chatStore = new ChatStore(this, prefs, "history_",
                (id, raw, task) -> {
                    ArchiveRecovery.Source source = recoverySource(id);
                    recovery.migration(id, () -> raw.equals(prefs.getString("history_" + id, null))
                            ? source.capture() : null, task);
                });
        applyTheme();
        loadSlots();
        migrateLayers();
        migrateMe();
        buildUi(b);
        privacy.attach();
        loadDraft();
        if (b != null) {
            pendingDocumentId = b.getString("documentId");
            pendingDocumentRequest = b.getInt("documentRequest");
            pendingLayer = b.getString("documentLayer", "scene");
            if (input.length() == 0 && slotId(activeSlot).equals(b.getString("draftId"))) {
                input.setText(b.getString("draft", ""));
                input.setSelection(input.length());
            }
        }
        loadHistory();

        renderHistory();
        if (b == null && getKey().isEmpty()) {
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                showSettings();
            });
        } else if (b == null) {
            encrypted().remind(this::showArchiveBackup);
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
            SharedPreferences.Editor edit = prefs.edit()
                    .putString("slots", saveSlots.toString()).putInt("activeSlot", activeSlot);
            String oldHistory = prefs.getString("history", "");
            if (!TextUtils.isEmpty(oldHistory) && !prefs.contains("history_" + DEFAULT_SLOT_ID)) {
                edit.putString("history_" + DEFAULT_SLOT_ID, oldHistory).remove("history");
            }
            edit.apply();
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

    private String slotLabel(int i) {
        JSONObject entry = slot(i);
        return entry == null ? slotName(i) : emptyTo(entry.optString("label", ""), slotName(i));
    }

    private String slotName(int i) {
        JSONObject o = slot(i);
        String n = o == null ? "" : o.optString("name", "");
        return TextUtils.isEmpty(n) ? ("存档 " + (i + 1)) : n;
    }

    private int slotMessageCount(int i) {
        try {
            if (chatStore != null) return chatStore.count(slotId(i));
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

    private void buildUi(Bundle state) {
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
        titleView.setTextSize(glass.active() ? 17 : 19);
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
        FocusBar.attach(root,bar,titleView,prefs,C_PRIMARY);

        storyBar = new StoryBar(root, prefs, history, this::refreshClock, this::editClock, C_TEXT_SUB);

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
        input.setMinLines(1);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(5);
        input.setBackground(makeRound(C_INPUT_BG, dp(18), 0));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMarginEnd(dp(8));
        inputBar.addView(input, ilp);

        sendBtn = new ImageButton(this);
        sendBtn.setBackground(makeRound(C_PRIMARY, dp(20), 0));
        sendBtn.setImageDrawable(new SendIcon(isDarkMode() ? 0xFF1A1819 : 0xFFFFFFFF));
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
            renderHistory();
            if (retry) offerRetry();
        }, bar, divider);
        glass.mount(root, bar, null, divider, divider2, inputBar, input, sendBtn);
        appearance.theme(glass);
        appearance.bubbleDefaults(C_PRIMARY, C_BG_CARD, bubbleTextColor(true), C_TEXT_SUB);
        navigator = new ChatNavigator(this::newDialog, history, this::saveChanged,
                scroll, inputBar, titleView, C_PRIMARY_DARK, msgContainer, this::renderPage, () -> sending);
        review = new ReplyReview(this, this::newDialog, prefs, history, DEF_BASE_URL, DEF_MODEL) {
            protected ReplyQuality.Actor actor(JSONObject line) {
                String main = slotName(activeSlot);
                String name = emptyTo(line.optString("name"), main);
                boolean lead = main.equals(name);
                return new ReplyQuality.Actor(name, lead ? getPersona() : "",
                        lead ? relation(activeSlot).optString("avoid") : "");
            }
            protected String playerName() { return myName(); }
            protected String world() { return getWorld(); }
            protected String scene() { return getScene(); }
            protected boolean blocked(int p) {
                return sending || slotId(activeSlot).equals(diaryTarget) || recorded(p);
            }
            protected void saveAndRender(JSONObject message) throws org.json.JSONException {
                saveChanged(message);
                renderHistory();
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
        navigator.search(myName(), slotName(activeSlot), null, favoritesOnly);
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
        String name = slotLabel(activeSlot);
        glass.title(titleView,"cos",TextUtils.isEmpty(name) || "默认".equals(name) ? "" : name);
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

    // ================= 消息渲染 =================

    private void removePreview() {
        if (previewRow != null) msgContainer.removeView(previewRow);
        previewRow = null;
    }

    private void renderHistory() {
        refreshClock();
        navigator.reset();
        appearance.select(slotId(activeSlot));
        choiceRow = null;
        retryRow = null;
        removePreview();
        removeTyping();
        navigator.showLatestPage();
        if (!sending && !generatingChoice && TurnDraft.pending(prefs,slotId(activeSlot),history)) offerRetry();
    }

    private void renderPage(int from, int end) {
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
        for (JSONObject m : history.subList(from, end)) {
            try {
                String who = m.optString("who", "");
                if (TextUtils.isEmpty(who)) {
                    // 旧数据：只有 role
                    who = "assistant".equals(m.optString("role", "")) ? "char" : "user";
                }
                renderOne(who, m.optString("name", ""), m.optString("content", ""));
                bindMessage(m);
            } catch (Exception ignored) { }
        }
        if (end == history.size()) {
            showChoices();
            if (retryRow != null) msgContainer.addView(retryRow);
        }
    }

    /** 新渲染：user / char / narrator 三类。 */
    private void renderOne(String who, String name, String content) {
        if ("narrator".equals(who)) {
            TextView tv = new TextView(this);
            appearance.narrator(tv, content, -2);
            tv.setGravity(Gravity.CENTER);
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
                && !name.equals(mainName);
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
        appearance.bubble(tv, content, mine, mine ? 0 : (isGuest ? C_PRIMARY_DARK : C_BORDER));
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
        String answer = rawAnswer.trim();
        String mainName = slotName(activeSlot);
        java.util.List<String[]> segs = splitSegments(answer, mainName);

        List<JSONObject> turn = new ArrayList<>();
        if (segs.isEmpty()) turn.add(ReplyChoices.line("char", "", answer));
        for (String[] seg : segs) turn.add(ReplyChoices.line(seg[0], seg[1], seg[2]));
        commitTurn(turn);
    }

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
            if (!inner.trim().isEmpty() && (inner.length() <= 12 || inner.trim().equals(mainName)) && inner.indexOf('\n') < 0) {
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
    private TextView addBubble(String text) {
        renderOne("char", "", text);
        LinearLayout row = (LinearLayout) msgContainer.getChildAt(msgContainer.getChildCount() - 1);
        LinearLayout wrap = (LinearLayout) row.getChildAt(0);
        return (TextView) wrap.getChildAt(wrap.getChildCount() - 1);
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
        navigator.scrollToBottom();
    }

    private void removeTyping() {
        if (typingRow != null && typingRow.getParent() == msgContainer) {
            msgContainer.removeView(typingRow);
        }
        typingRow = null;
    }

    // ================= 配置读取 =================

    // API 配置是全局的：一份 Key 所有存档共用
    private String getKey()   { return ApiVault.read(prefs, getBase()); }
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

    private void offerRetry() {
        if (generatingChoice) {
            generatingChoice = false;
            showChoices();
        }
        if (ChatApi.lastUserMessage(history).isEmpty()) return;
        if (retryRow != null) msgContainer.removeView(retryRow);
        android.widget.Button button = new android.widget.Button(this);
        boolean unfinished=TurnDraft.pending(prefs,slotId(activeSlot),history);
        button.setText(unfinished?"查看未完成回复 · 长按丢弃":"重试回复");
        if (unfinished) button.setOnLongClickListener(v -> {
            String archive=slotId(activeSlot);
            newDialog().setTitle("丢弃未完成的回复？").setMessage("保留已发送的消息。")
                    .setPositiveButton("丢弃",(d,w) -> {
                        if (!sending && archive.equals(slotId(activeSlot))) {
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
        TurnDraft.clear(prefs,slotId(activeSlot));
        cancelChat();
        renderHistory();
        offerRetry();
        toast("已停止，未完成的回复不会保存");
    }

    private void saveChanged(JSONObject message) throws org.json.JSONException {
        chatStore.update(slotId(activeSlot), history, message);
    }

    private void bindMessage(JSONObject message) {
        View row = msgContainer.getChildAt(msgContainer.getChildCount() - 1);
        navigator.bind(row, message, () -> branch(message), value -> {
            if (sending || slotId(activeSlot).equals(diaryTarget)) { toast("请等生成结束再编辑"); return; }
            if (!history.contains(message)) { toast("消息已变化"); return; }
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
                renderHistory();
                offerRetry();
            } catch (org.json.JSONException | RuntimeException e) {
                try { message.put("content", original).put("eventNote", previousNote).put("eventOmit", previousOmit); } catch (org.json.JSONException ignored) {}
                toast("修改失败，已保留原文");
            }
        });
        if (!appearance.avatars()) return;
        String who = message.optString("who");
        if ("narrator".equals(who)) return;
        boolean mine = "user".equals(who) || (who.isEmpty() && !"assistant".equals(message.optString("role")));
        String main = slotName(activeSlot);
        String name = mine ? myName() : emptyTo(message.optString("name"), main);
        appearance.decorate(msgContainer, row, mine, mine ? "player" : main.equals(name) ? "main" : null, name);
    }

    private boolean recorded(int player) {
        String id = slotId(activeSlot);
        return prefs.getInt("diaryAnchor_" + id, 0) > player + 1;
    }

    private void showChoices() {
        if (navigator != null && !navigator.showingLatest()) return;
        if (choiceRow != null) msgContainer.removeView(choiceRow);
        choiceRow = null;
        int p = ReplyChoices.player(history);
        if (sending || p < 0 || p + 1 >= history.size() || recorded(p)) return;
        JSONObject user = history.get(p);
        int count = ReplyChoices.count(user);
        int index = ReplyChoices.index(user);
        choiceRow = ChatControls.choices(this, C_PRIMARY_DARK, index, count,
                () -> changeChoice((index + count - 1) % count),
                () -> changeChoice((index + 1) % count), () -> changeChoice(-1));
        choiceRow = review.withHint(choiceRow, p, C_TEXT_SUB);
        msgContainer.addView(choiceRow);
    }

    private void saveChoice(int player) {
        if (!PlotStore.afterChoice(prefs,slotId(activeSlot),false,player,history.size()))
            toast("候选已切换，请核对剧情簿和时间线");
        saveHistory(true);
    }

    private void changeChoice(int target) {
        if (sending) return;
        int p = ReplyChoices.player(history);
        if (p < 0 || recorded(p)) { toast("这一轮已记入日记"); return; }
        if (slotId(activeSlot).equals(diaryTarget)) { toast("正在写日记，请稍后再试"); return; }
        if (target < 0) {
            sendReply(true, true);
        } else if (ReplyChoices.choose(history, target, null)) {
            saveChoice(p);
            renderHistory();
        } else toast("候选回复无效");
    }

    private void commitTurn(List<JSONObject> turn) {
        if (generatingChoice) {
            int p = ReplyChoices.player(history);
            if (p < 0 || !ReplyChoices.choose(history, ReplyChoices.count(history.get(p)), turn)) {
                toast("未能保存候选回复");
                return;
            }
            saveChoice(p);
            renderHistory();
            return;
        }
        history.addAll(turn);
        saveHistory(true);
        if (recovery != null && recovery.dailyEnabled(slotId(activeSlot)))
            recovery.afterTurn(slotId(activeSlot), recoverySource(slotId(activeSlot)));
        if (navigator.needsRefresh(0)) {
            renderHistory();
            return;
        }
        for (JSONObject line : turn) {
            renderOne(line.optString("who"), line.optString("name"), line.optString("content"));
            bindMessage(line);
            glass.arrive(msgContainer);
        }
        showChoices();
    }

    private void sendReply(boolean retry) {
        sendReply(retry, false);
    }

    private void sendReply(boolean retry, boolean alternate) {
        if (sending) { toast("还在回复中…"); return; }
        if (chatStore != null && chatStore.unreadable(slotId(activeSlot))) {
            toast("聊天读取失败，请重新打开存档或从备份恢复");
            return;
        }
        int player = ReplyChoices.player(history);
        if (alternate && (player < 0 || ReplyChoices.count(history.get(player)) >= ReplyChoices.LIMIT)) return;
        String text = alternate ? history.get(player).optString("content")
                : retry ? ChatApi.lastUserMessage(history) : input.getText().toString().trim();
        if (text.isEmpty()) {
            if (retry) toast("没有可以重试的用户消息");
            return;
        }
        if (getKey().isEmpty()) { showSettings(); return; }

        if (retryRow != null) msgContainer.removeView(retryRow);
        retryRow = null;
        int generation = ++requestGeneration;
        int slotIndex = activeSlot;
        String sid = slotId(slotIndex);
        generatingChoice = alternate;
        if (!retry) TurnDraft.clear(prefs,sid);
        if (retry) {
            setSending(true);
            renderHistory();
        } else {
            if (navigator.needsRefresh(1)) renderHistory();
            else navigator.reset();
            // Sending the next message confirms the currently visible variant.
            if (player >= 0) ReplyChoices.discard(history.get(player));
            input.setText("");
            if (history.isEmpty()) msgContainer.removeAllViews();
            addMessage("user", text);
            ChatDraft.save(prefs, sid, "");
            renderOne("user", "", text);
            bindMessage(history.get(history.size() - 1));
            glass.arrive(msgContainer);
        }
        if (choiceRow != null) msgContainer.removeView(choiceRow);
        choiceRow = null;
        makeTypingRow();
        scrollToBottom();
        if (history instanceof PagedChat && ((PagedChat) history).paged()) {
            JSONObject base = relation(slotIndex);
            String name = slotName(slotIndex);
            setSending(true);
            JSONArray dates=chatStore.story(sid).dateTimeline();
            int cutoff=alternate?ReplyChoices.player(history)+1:history.size();
            ((PagedChat) history).prepareTurn(null, "", dates,
                    alternate, historyWindow(), prefs.getBoolean(StoryRecall.ENABLED, false),
                    prefs.getBoolean(EventMemory.key(sid), false),
                    copy -> {
                        PlotStore.prepare(prefs,sid,false,copy);
                        PlotStore.replay(prefs,sid,copy,null,"",cutoff,dates,-1);
                        RoleState.evaluate(base, copy, name, false, alternate);
                    },
                    () -> {
                        if (isCurrent(generation, sid)) startTurn(slotIndex, generation, sid);
                    }, () -> preparationFailed(generation, sid));
            return;
        }
        startTurn(slotIndex, generation, sid);
    }

    private void startTurn(int slotIndex, int generation, String sid) {
        try {
            JSONObject body = buildChatBody(slotIndex);
            if (chatStore != null && chatStore.unreadable(sid)) throw new IllegalStateException("聊天读取失败");
            ChatApi.Request request = new ChatApi.Request(getBase(), getKey());
            chatRequest = request;
            setSending(true);
            ChatFlow flow = new ChatFlow(body, request, prefs, this::newDialog,
                    () -> isCurrent(generation, sid), () -> {
                        chatRequest = null; activeFlow=null;
                        setSending(false);
                        removeTyping();
                        removePreview();
                        offerRetry();
                    }, true);
            activeFlow=flow;
            if (!generatingChoice) flow.bind(prefs,sid,history,getBase(),"");
            flow.start(() -> streamCompletion(flow, generation, sid));
        } catch (Exception e) {
            setSending(false);
            removeTyping();
            addBubble("⚠️ " + e.getMessage());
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
            saveHistory(true);
        } catch (Exception ignored) { }
    }

    private int sanitizeLevel() {
        int v = prefs.getInt("sanitizeLevel", SANITIZE_SENTENCE);
        return (v < SANITIZE_OFF || v > SANITIZE_AGGRESSIVE) ? SANITIZE_SENTENCE : v;
    }

    private JSONObject buildChatBody(int slotIndex) throws Exception {
        JSONObject body = new JSONObject();
        body.put("model", getModel());
        body.put("stream", true);

        JSONArray msgs = new JSONArray();
        int end = generatingChoice ? ReplyChoices.player(history) + 1 : history.size();
        StoryBook book = chatStore.story(slotId(slotIndex));
        StoryDay.Moment moment = new StoryDay.Clock(history,null,"",book.dateTimeline()).moment(end);
        StoryBook.Turn story=book.turn(history,generatingChoice,"",moment,history,null,end,new ChatTuning(prefs).plotBudget());
        String mainName = slotName(slotIndex);
        JSONObject slot = slot(slotIndex);
        String persona = slot == null ? "" : slot.optString("persona", "");
        if (TextUtils.isEmpty(persona)) persona = DEF_PERSONA;
        if (!persona.isEmpty()) {
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            // 层次：世界观（常量）-> 场景（此刻）-> 人设（角色）-> 记忆
            StringBuilder sysBuf = new StringBuilder();
            String[] settings = PromptBudget.fit(PromptBudget.query(history), getWorld(slotIndex),
                    getScene(slotIndex), myPersona(slotIndex), persona);
            String world = settings[0];
            if (!TextUtils.isEmpty(world)) {
                sysBuf.append("\u3010\u4e16\u754c\u89c2\u3011\n").append(world).append("\n\n");
            }
            String scene = settings[1];
            if (!TextUtils.isEmpty(scene)) {
                sysBuf.append("\u3010\u573a\u666f\u3011\n").append(scene).append("\n\n");
            }
            sysBuf.append(buildMeBlock(slotIndex, settings[2]));
            sysBuf.append("【你扮演的主角：").append(mainName).append("】\n").append(settings[3]);
            String memBlock = buildMemoryBlock(slotIndex);
            // 输出格式约定：旁白 / 主角 / 客串角色
            sysBuf.append("\n\n【输出格式】\n");
            sysBuf.append("你要输出 0~3 段，每段以标签开头，另起一行写内容：\n");
            sysBuf.append("【旁白】—— 环境、时间、动作、氛围的简短描写，不属于任何角色。可选。\n");
            sysBuf.append("【").append(mainName).append("】—— 主角本人的台词与动作。玩家身份里的名字不得作为发言标签。\n");
            if (prefs.getBoolean("guestEnabled", true)) {
                sysBuf.append("【场景中其他人的名字】—— 如果场景里其他人物在场且应该说话，可以让它们出场，但不要抢你的戏。\n");
            }
            sysBuf.append("规则：\n");
            sysBuf.append("1. 不要用 markdown，不要用引号包裹整段。\n");
            sysBuf.append("2. 旁白通常 1~2 句，不必每轮都写。\n");
            sysBuf.append("3. 主角台词占主体，客串角色通常不超过一个。\n");
            sysBuf.append("4. 说话方式跟着当下的情绪走：这一句想安抚、想岔开、想追问，语气自然不一样。\n");
            if (!TextUtils.isEmpty(memBlock)) sysBuf.append("\n\n").append(memBlock);
            sysBuf.append(EventMemory.context(history, history, end, null, "", book.dateTimeline(), historyWindow(),
                    prefs.getBoolean(StoryRecall.ENABLED, false), prefs.getBoolean(EventMemory.key(slotId(slotIndex)), false)));
            sysBuf.append(RoleState.evaluate(relation(slotIndex), history, mainName, false, generatingChoice).prompt(mainName));
            sysBuf.append(ReplyStyle.guidance(history, end, false));
            sysBuf.append(ChatPerspective.ROLE_RULES).append(ChatPerspective.pace(prefs.getInt("pace", 1))).append(ChatPerspective.NARRATION_RULES);
            sysBuf.append(PlotStore.replay(prefs,slotId(slotIndex),history,null,"",end,book.dateTimeline(),historyWindow()));
            sysBuf.append(story.system);
            sys.put("content", sysBuf.toString());
            msgs.put(sys);
        }
        final int sanLevel = sanitizeLevel();
        ReplyStyle style = new ReplyStyle();
        int fromIdx = Math.max(0, end - historyWindow());
        String[] context = PromptBudget.history(history, fromIdx, end);
        for (int hi = fromIdx; hi < end; hi++) {
            JSONObject h = history.get(hi);
            String who = h.optString("who", "");
            if (TextUtils.isEmpty(who)) {
                who = "assistant".equals(h.optString("role", "")) ? "char" : "user";
            }
            String nm = h.optString("name", "");
            // 只净化发给模型的副本：口癖整句剔掉，让模型照着自己写得好句子往下接
            final boolean isUser = "user".equals(who);
            String original = context[hi - fromIdx];
            String body0 = isUser ? original : sanitizeForContext(original, sanLevel);
            if (!isUser) {
                if (sanLevel > 0 && !"narrator".equals(who)) body0 = style.clean(nm.isEmpty() ? mainName : nm, body0);
                if (TextUtils.isEmpty(body0)) continue;
                // 密集档：这条本来就几乎全是口癖，整条不发，别让模型照着学
                if (dropWholeTurn(original, sanLevel)) continue;
            } else if (TextUtils.isEmpty(body0)) {
                // 用户的发言永远不丢：丢了上下文就断了，宁可原样发
                body0 = h.optString("content", "");
            }
            JSONObject m = new JSONObject();
            if ("user".equals(who)) {
                m.put("role", "user");
                m.put("content", ChatPerspective.PLAYER_PREFIX + (hi==end-1 ? StoryDay.forChat(body0) : body0));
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
        if (end>0) msgs = story.focus(msgs,ChatApi.string(history.get(end-1),"content"));
        body.put("messages", msgs);
        return new ChatTuning(prefs).configure(body);
    }

    private void streamCompletion(ChatFlow flow, int generation,
                                  String sid) {
        final TextView[] preview = {null};
        try {
            String answer = flow.execute(text -> ui.post(() -> {
                if (!isCurrent(generation, sid)) return;
                flow.checkpoint(false);
                removeTyping();
                if (previewRow == null) {
                    preview[0] = addBubble(text);
                    previewRow = msgContainer.getChildAt(msgContainer.getChildCount() - 1);
                } else {
                    appearance.stream(preview[0], text);
                }
                scrollToBottom();
            }));
            ui.post(() -> {
                if (!isCurrent(generation, sid)) return;
                chatRequest = null; activeFlow=null;
                setSending(false);
                removeTyping();
                removePreview();
                if (answer.isEmpty()) {
                    addBubble("⚠️ 模型没有返回内容");
                    offerRetry();
                } else {
                    commitAnswer(answer);
                    flow.complete();
                    review.remember(flow.sent());
                    if (!generatingChoice) maybeAutoDiary(activeSlot, sid);
                    generatingChoice = false;
                }
                scrollToBottom();
            });
        } catch (Exception e) {
            ui.post(() -> {
                if (!isCurrent(generation, sid)) return;
                if (flow.recover(e)) {
                    removeTyping();
                    removePreview();
                    return;
                }
                chatRequest = null; activeFlow=null;
                setSending(false);
                removeTyping();
                removePreview();
                addBubble("⚠️ 请求失败：" + e.getMessage());
                offerRetry();
            });
        }
    }

    // ================= 存档 =================

    private void saveHistory() { saveHistory(false); }

    private void saveHistory(boolean tail) {
        refreshClock();
        try {
            if (chatStore != null) chatStore.save(slotId(activeSlot), history, tail);
            else prefs.edit().putString("history_" + slotId(activeSlot), new JSONArray(history).toString()).apply();
        } catch (Exception error) {
            toast("聊天未能保存，请检查可用空间后重试");
        }
    }

    private void loadHistory() {
        if (chatStore != null) {
            try { chatStore.load(slotId(activeSlot), history); }
            catch (Exception error) { toast("聊天读取失败，已阻止覆盖原记录，请从备份恢复"); }
            return;
        }
        history.clear();
        try {
            String s = prefs.getString("history_" + slotId(activeSlot), "");
            if (TextUtils.isEmpty(s)) return;
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject entry = arr.optJSONObject(i);
                if (entry != null) history.add(entry);
            }
        } catch (Exception ignored) { }
    }

    // ---- 日记（跟随存档） ----

    /** 当前请求的回调是否仍属于当前界面/存档。 */
    private boolean isCurrent(int generation, String sid) {
        return generation == requestGeneration && sid.equals(slotId(activeSlot))
                && !isFinishing() && !isDestroyed();
    }

    private void maybeAutoDiary(int slotIndex, String sid) {
        if (!prefs.getBoolean("autoDiary", true)) return;
        String counter = "sinceDiary_" + sid;
        int every = prefs.getInt("diaryEvery", 6);
        int count = prefs.getInt(counter, 0);
        if (count < Integer.MAX_VALUE) count++;
        prefs.edit().putInt(counter, count).apply();
        if (diaryRequest == null && (count >= every || (prefs.getBoolean("diaryOnDayChange",false)
                && DiaryBatch.crossedDay(history,diaryAnchor(sid),null,chatStore.story(sid).dateTimeline()))))
            startDiary(slotIndex,every);
    }

    private int diarySpan() {
        return Math.min(DiaryBatch.MAX_MESSAGES, Math.max(1, prefs.getInt("diarySpan", 20)));
    }

    private int diaryAnchor(String id) {
        return prefs.getInt("diaryAnchor_" + id, 0);
    }

    private List<DiaryBatch> diaryBatches(int slot, int total, int calls) throws Exception {
        return DiaryBatch.plan(history, diaryAnchor(slotId(slot)), total, diarySpan(), slotName(slot), null, calls, chatStore.story(slotId(slot)).dateTimeline());
    }

    private void startDiary(int slotIndex, int interval) {
        String id = slotId(slotIndex);
        List<DiaryWriter.Job> jobs = new ArrayList<>();
        try {
            int rounds = prefs.getInt("sinceDiary_" + id, 0);
            for (DiaryBatch batch : diaryBatches(slotIndex, history.size(), interval == 0 ? DiaryBatch.MAX_CALLS : 1)) {
                jobs.add(new DiaryWriter.Job(slotName(slotIndex), batch, rounds, buildDiaryBody(slotIndex, batch)));
                rounds = 0;
            }
        } catch (Exception e) {
            toast("写日记失败：" + e.getMessage());
            return;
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
        if (diaryRequest != null || !id.equals(slotId(activeSlot))) return;
        ChatApi.Request request = new ChatApi.Request(getBase(), getKey());
        diaryRequest = request;
        diaryTarget = id;
        DiaryTimestamp timestamp = DiaryTimestamp.now();
        if (manual) toast("正在写日记，可在日记菜单停止");
        new DiaryWriter(ui, request, jobs, manual, (job, reply, error, last) -> {
            if (request != diaryRequest || isFinishing() || isDestroyed()) return false;
            finishDiary(request, id, job.batch.end, job.rounds, timestamp, reply, error);
            if (last) {
                diaryRequest = null;
                diaryTarget = null;
            }
            return true;
        }).start();
    }

    private void finishDiary(ChatApi.Request request, String sid, int total, int capturedRounds,
                             DiaryTimestamp timestamp, DiaryReply reply, Exception error) {
        if (diaryRequest != request || isFinishing() || isDestroyed()) return;
        boolean visible = sid.equals(slotId(activeSlot));
        if (error != null) {
            if (visible) toast("写日记失败：" + error.getMessage());
            return;
        }

        Diary d = new Diary();
        d.date = timestamp.date;
        d.time = timestamp.time;
        d.content = reply.content;
        d.mood = reply.mood;
        List<Diary> saved = readDiaries(sid);
        d.sources = reply.sources;
        d.storyDay = reply.storyDay;
        boolean duplicate = false;
        for (Diary prior : saved) {
            if (prior.storyDay.equals(d.storyDay) && prior.date.equals(d.date) && prior.content.trim().equals(d.content.trim())) {
                DiarySource.appendDistinct(prior.sources, reply.sources);
                duplicate = true;
                break;
            }
        }
        if (!duplicate) saved.add(d);
        SharedPreferences.Editor edit = prefs.edit().putInt("diaryAnchor_" + sid, total);
        // A manual write also consumes the previous interval. Do not erase turns arriving in flight.
        if (capturedRounds > 0) {
            String counter = "sinceDiary_" + sid;
            edit.putInt(counter, Math.max(0, prefs.getInt(counter, 0) - capturedRounds));
        }
        writeDiaries(sid, saved, edit);
        if (visible && !sending) showChoices();
        if (duplicate) { if (visible) toast("已跳过当天重复日记"); return; }
        if (visible) toast("写好了日记（共 " + saved.size() + " 篇）");
    }

    private JSONObject buildDiaryBody(int slotIndex, int end) throws Exception {
        List<DiaryBatch> batches = diaryBatches(slotIndex, end, 1);
        return batches.isEmpty() ? null : buildDiaryBody(slotIndex, batches.get(0));
    }

    private JSONObject buildDiaryBody(int slotIndex, DiaryBatch batch) throws Exception {
        return new PlotDiary(prefs,slotId(slotIndex),history,null).include(batch,
                DiaryPrompt.build(getModel(),slotName(slotIndex),myName(slotIndex),batch.transcript,
                        styles(slotId(slotIndex)).optInt("single"),batch.storyDay));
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
        writeDiaries(sid, list, prefs.edit());
    }

    private void writeDiaries(String sid, List<Diary> list, SharedPreferences.Editor edit) {
        JSONArray arr = new JSONArray();
        for (Diary diary : list) arr.put(diary.toJson());
        edit.putString("diary_" + sid, arr.toString()).apply();
    }

    private List<JSONObject> diaryExportEntries(String id) {
        List<JSONObject> entries = new ArrayList<>();
        for (Diary diary : readDiaries(id)) {
            if (!diary.content.trim().isEmpty()) entries.add(diary.toJson());
        }
        return entries;
    }

    private void exportDiaries() {
        String id = slotId(activeSlot);
        if (diaryExportEntries(id).isEmpty()) { toast("本存档还没有日记"); return; }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        String name = slotName(activeSlot).replaceAll("[/\\\\:*?\"<>|]", "_");
        intent.putExtra(Intent.EXTRA_TITLE, name + "_日记.txt");
        launchDocument(intent, REQ_EXPORT_DIARY, id);
    }

    /** 日记面板。 */
    private StoryBar storyBar;
    private void refreshClock() {
        if (storyBar != null) storyBar.update(slotId(activeSlot), null);
    }

    private void showPlots(JSONObject message) {
        String id=slotId(activeSlot);
        new PlotDialogs(this,prefs,id,this::newDialog,history,navigator,glass,null,
                () -> sending || id.equals(diaryTarget) || !id.equals(slotId(activeSlot)),this::editClock).open(message);
    }

    private void editClock() {
        new StoryDialogs(chatStore.story(slotId(activeSlot)), this::newDialog, history).world();
    }

    private void showDiaryMenu() {
        String id = slotId(activeSlot);
        ChatApi.Request running = id.equals(diaryTarget) ? diaryRequest : null;
        String pending = DiaryBatch.pendingLabel(history, diaryAnchor(id), null);
        String write = "现在写一篇 · " + pending + "，每篇最多 " + diarySpan() + " 条";

        StoryDialogs stories = new StoryDialogs(chatStore.story(slotId(activeSlot)), this::newDialog, history).withNavigator(navigator);
        newDialog()
                .setTitle("\u65e5\u8bb0 \u00b7 " + slotName(activeSlot) + "\uff08" + readDiaries(slotId(activeSlot)).size() + " \u7bc7\uff09")
                .setItems(new String[]{
                        "\u67e5\u770b\u65e5\u8bb0",
                        running == null ? write : "停止写日记（保留已完成的篇目）",
                        "\u4ece\u6587\u4ef6\u5bfc\u5165\u65e5\u8bb0",
                        "\u5bfc\u51fa\u65e5\u8bb0\uff08txt\uff09",
                        "预览发送给模型的记忆",
                        stories.memoryTitle(), "剧情时间线", "日记日历", "日记文风", "世界状态",
                        "记忆 2.0 · 事件与章节", "剧情日历", storyBar.option(),
                        "\u6e05\u7a7a\u672c\u5b58\u6863\u65e5\u8bb0", "剧情簿 · 进展与知情范围"
                }, (d, which) -> {
                    if (which == 0) viewDiaries();
                    else if (which == 1) {
                        if (running == null) manualDiary();
                        else if (diaryRequest == running) {
                            cancelDiary(id);
                            toast("已停止写日记");
                        }
                    }
                    else if (which == 2) pickDiaryFile();
                    else if (which == 3) exportDiaries();
                    else if (which == 4) showMemoryPreview();
                    else if (which == 5 || which == 6)
                        stories.open(which == 6);
                    else if (which == 7) diaryCalendar();
                    else if (which == 8) chooseStyle();
                    else if (which == 9) stories.world();
                    else if (which == 10 || which == 11) {
                        EventDialogs events = new EventDialogs(this, prefs, chatStore, id, this::newDialog, history,
                                navigator, this::saveChanged, () -> sending || id.equals(diaryTarget) || !id.equals(slotId(activeSlot)));
                        if (which == 10) events.open(null, null);
                        else events.calendar(null, null, i -> showDiaryDetail(id, i, readDiaries(id).get(i)));
                    }
                    else if (which == 12) storyBar.toggle();
                    else if (which == 13) clearDiaries();
                    else showPlots(null);
                })
                .setNeutralButton("查找聊天", (d, w) -> searchChat(false))
                .setPositiveButton("收藏", (d, w) -> searchChat(true))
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
        if (!d.storyDay.isEmpty()) sb.append("剧情 ").append(d.storyDay).append(" · ");
        if (!TextUtils.isEmpty(d.date)) sb.append(d.date);
        if (!TextUtils.isEmpty(d.time) && !TextUtils.isEmpty(d.date)) sb.append(' ').append(d.time);
        if (!TextUtils.isEmpty(d.mood)) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(DiaryMood.summary(d.mood));
        }
        if (sb.length() == 0) {
            String body = d.content == null ? "" : d.content.trim().replace("\n", " ");
            if (body.length() > 24) body = body.substring(0, 24) + "…";
            sb.append(body.isEmpty() ? "（无内容）" : body);
        }
        if (PlotDiary.linked(d.sources)) sb.append(" · 含剧情簿");
        if (d.memoryMode == DiaryMemory.PINNED) sb.append(" · 已固定");
        if (d.memoryMode == DiaryMemory.EXCLUDED) sb.append(" · 已排除");
        return sb.toString();
    }

    private void viewDiaries() { viewDiaries(null); }

    private void viewDiaries(String date) {
        String id = slotId(activeSlot);
        List<Diary> latest = readDiaries(id);
        if (latest.isEmpty()) { toast("本存档还没有日记"); return; }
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
        return TextUtils.equals(a.storyDay,b.storyDay) && TextUtils.equals(a.date, b.date)
                && TextUtils.equals(a.time, b.time)
                && TextUtils.equals(a.fullMood(), b.fullMood())
                && TextUtils.equals(a.content, b.content);
    }

    /** 单篇日记详情。删除按内容匹配定位，不用打开列表时的下标（删过一篇后下标会错位）。 */
    private void showDiaryDetail(String id, int index, Diary entry) {
        String[] options = {"按最近顺序", "固定到记忆", "排除出记忆", "查看原始对话", "重新生成并预览", "合并同日同作者日记", "校正剧情日期"};
        newDialog().setTitle("日记")
                .setMessage((entry.storyDay.isEmpty() ? "" : "剧情日期："+entry.storyDay+"\n")+DiaryText.detail(entry.date, entry.time, entry.fullMood(), entry.content))
                .setPositiveButton("关闭", null)
                .setNeutralButton("更多操作", (dialog, which) -> newDialog()
                        .setTitle("日记操作")
                        .setItems(options, (choice, mode) -> {
                            if (mode < 3) updateDiary(id, index, entry, mode);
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
        setStyle("single");
    }

    private void setStyle(String key) {
        String id = slotId(activeSlot);
        JSONObject styles = styles(id);
        newDialog().setTitle("日记文风").setSingleChoiceItems(DiaryPrompt.STYLES, styles.optInt(key), (d, i) -> {
            try {
                styles.put(key, i);
                prefs.edit().putString("diaryStyles_" + id, styles.toString()).apply();
            } catch (org.json.JSONException ignored) { toast("无法保存文风"); }
            d.dismiss();
        }).show();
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
                        if (!entry.storyDay.equals(item.storyDay) || (entry.storyDay.isEmpty() && !entry.date.equals(item.date)) || entry.memoryMode != item.memoryMode) continue;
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
        if (!id.equals(slotId(activeSlot))) { toast("请回到原存档"); return; }
        try {
            JSONArray lines = DiarySource.resolve(history, entry.sources, slotName(activeSlot), false);
            if (lines.length() == 0) { toast("没有原文关联，或聊天记录已变化"); return; }
            JSONArray evidence=new PlotDiary(prefs,id,history,null).resolve(entry.sources,false);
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
            JSONObject body = DiaryPrompt.build(getModel(), slotName(activeSlot), myName(activeSlot), lines, styles(id).optInt("single"), entry.storyDay);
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
        if (isFinishing() || isDestroyed() || !id.equals(slotId(activeSlot))) return;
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

    private void manualDiary() {
        if (getKey().isEmpty()) { showSettings(); return; }
        if (sending) { toast("还在回复中…"); return; }
        if (diaryRequest != null) { toast("正在写日记…"); return; }
        startDiary(activeSlot, 0);
    }

    private void clearDiaries() {
        String id = slotId(activeSlot);
        newDialog()
                .setTitle("清空本存档的日记？")
                .setMessage("只影响当前存档，其它存档不受影响。清空后角色会失去这些回忆。" + recovery.notice(id))
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    if (!slotIdUsed(id)) { toast("原存档已不存在"); return; }
                    cancelDiary(id);
                    recovery.before(id, recoverySource(id), () -> {
                        writeDiaries(id, new ArrayList<Diary>());
                        toast("已清空");
                    });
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
    private String buildMeBlock(int idx) { return buildMeBlock(idx, myPersona(idx)); }
    private String buildMeBlock(int idx, String identity) {
        if (!hasMe(idx)) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("\u3010\u73a9\u5bb6\uff08\u5bf9\u8bdd\u7684\u4eba\uff09\u3011\n");
        if (!TextUtils.isEmpty(myName(idx))) sb.append("\u540d\u5b57\uff1a").append(myName(idx)).append("\n");
        if (!TextUtils.isEmpty(identity)) sb.append(identity).append("\n");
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
    private List<Diary> selectedMemory(int index) {
        PlotDiary plot=new PlotDiary(prefs,slotId(index),history,null);
        return DiaryMemory.select(readDiaries(slotId(index)),prefs.getInt("memoryCount",5),
                d -> plot.recall(d.sources));
    }

    private String buildMemoryBlock(int idx) {
        List<Diary> entries = selectedMemory(idx);
        if (entries.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("【你的日记摘录（你亲自写下的，也就是你的记忆）】\n");
        for (Diary d : entries) {
            sb.append("— ").append(StoryDay.memory(d.storyDay,d.date)).append(" —\n")
                    .append(DiaryMemory.excerpt(d.content, 600)).append("\n\n");
        }
        sb.append("日记按保存顺序排列，同一件事以后来的明确更正为准。当前情节以最新聊天记录明确的事实为准。")
          .append("若日记里的状态与聊天冲突，以聊天为准。日记里的计划不能当成已经发生。\n");
        return sb.toString();
    }

    private void showMemoryPreview() {
        String block = buildMemoryBlock(activeSlot);
        if (prefs.getBoolean(EventMemory.key(slotId(activeSlot)), false))
            block = "记忆 2.0 已开启。请在「日记 → 记忆 2.0 → 预览召回内容与来源」核对事件。以下只展示原有记忆与回顾。\n" + block;
        if (prefs.getBoolean(StoryRecall.ENABLED, false))
            block += StoryRecall.summary(history, history.size(), historyWindow());
        block += chatStore.story(slotId(activeSlot)).datedContext(history,false,history,history.size(),null,"");
        newDialog().setTitle("发送给模型的记忆预览")
                .setMessage(block.isEmpty() ? "当前设置下没有会发送的记忆" : block)
                .setPositiveButton("关闭", null)
                .show();
    }

    /** 一条日记，字段对齐原版导出（去掉 affection/diaryId）。 */
    static class Diary implements DiaryMemory.Entry {
        String storyDay = "";
        String moodHistory = "";
        String fullMood() { return moodHistory.isEmpty() ? mood : moodHistory; }

        JSONArray sources;
        int memoryMode = DiaryMemory.RECENT;

        @Override public int memoryMode() { return memoryMode; }

        String date = "", time = "", content = "", mood = "";

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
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
            d.date    = o.optString("date", "");
            d.time    = o.optString("time", "");
            d.content = o.optString("content", "");
            d.mood    = o.optString("mood", "");
            d.sources = o.optJSONArray("sources");
            d.memoryMode = DiaryMemory.normalize(o.optInt("memoryMode"));
            return d;
        }
    }

    /** 切换存档：先存当前，再载入目标。 */
    private void switchSlot(int idx) {
        if (idx == activeSlot || idx < 0 || idx >= saveSlots.length()) return;
        saveDraft();
        cancelChat();
        activeSlot = idx;
        persistSlots();
        loadHistory();

        loadDraft();
        refreshTitle();
        renderHistory();
        scrollToBottom();
        toast("已切换到「" + slotLabel(activeSlot) + "」");
    }

    private String newSlotId() {
        return "s" + java.util.UUID.randomUUID().toString();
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
            saveDraft();
            cancelChat();
            saveSlots.put(o);
            activeSlot = saveSlots.length() - 1;
            persistSlots();
            history.clear();
            saveHistory();
            if (!TextUtils.isEmpty(firstMes)) addMessage("assistant", firstMes);
            loadDraft();
            refreshTitle();
            renderHistory();
            scrollToBottom();
        } catch (Exception ignored) { }
    }

    private void deleteSlot(int idx) {
        if (idx < 0 || idx >= saveSlots.length()) return;
        if (saveSlots.length() <= 1) { toast("至少保留一个存档"); return; }
        String sid = slotId(idx);
        if (recovery != null) recovery.forget(sid);
        if (appearance != null) appearance.delete(sid);
        cancelDiary(sid);
        boolean removingCurrent = idx == activeSlot;
        if (removingCurrent) cancelChat();
        saveSlots.remove(idx);
        if (activeSlot >= saveSlots.length()) activeSlot = saveSlots.length() - 1;
        else if (activeSlot > idx) activeSlot--;
        SharedPreferences.Editor removed = PlotStore.clear(prefs.edit(),sid).remove("history_" + sid).remove("diary_" + sid).remove(ChatDraft.key(sid))
                .remove("relation_" + sid).remove(EventMemory.key(sid)).remove("memories_" + sid).remove("timeline_" + sid).remove("diaryStyles_" + sid)
                .remove("world_" + sid).remove("scene_" + sid)
                .remove("sinceDiary_" + sid).remove("diaryAnchor_" + sid)
                .remove("me_name_" + sid).remove("me_persona_" + sid)
                .putString("slots", saveSlots.toString()).putInt("activeSlot", activeSlot);
        if (chatStore != null) chatStore.clear(sid, removed); else removed.apply();
        refreshTitle();
        if (removingCurrent) {
            loadHistory();
            loadDraft();
            renderHistory();
        }
    }

    private void confirmNewChat() {
        newDialog()
                .setTitle("开始新对话")
                .setMessage("清空聊天、消息收藏、剧情簿和剧情时间线。保留当前关系、表达偏好、长期记忆和日记。" + recovery.notice(slotId(activeSlot)))
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (d, w) -> {
                    cancelChat();
                    String sid = slotId(activeSlot);
                    cancelDiary(sid);
                    recovery.before(sid, recoverySource(sid), () -> {
                        JSONObject carry = RoleState.newChat(relation(activeSlot), history, slotName(activeSlot), false);
                        if (!chatStore.startFresh(sid, PlotStore.clear(prefs.edit(),sid).putString("relation_" + sid, carry.toString())
                                .remove("timeline_" + sid).remove("diaryAnchor_" + sid).remove("sinceDiary_" + sid))) {
                            toast("无法读取日记，已保留原聊天");
                            return;
                        }
                        history.clear();
                        String greeting = getFirstMes();
                        if (!TextUtils.isEmpty(greeting)) addMessage("assistant", greeting);
                        renderHistory();
                    });
                })
                .show();
    }

    // ================= 人设 =================

    private JSONObject relation(int slot) {
        JSONObject person = slot(slot);
        return RoleState.profile(RoleState.read(prefs.getString("relation_" + slotId(slot), "{}")),
                person == null ? "" : person.optString("persona"));
    }

    private void showRelation() {
        if (sending) { toast("请等回复结束再调整"); return; }
        String id = slotId(activeSlot);
        String name = slotName(activeSlot);
        RoleState current = RoleState.evaluate(relation(activeSlot), history, name, false, false);
        RoleDialog.show(this::newDialog, name, relation(activeSlot), current, value -> {
            prefs.edit().putString("relation_" + id, value.toString()).apply();
            toast("已保存关系与表达偏好");
        });
    }

    private void showCardMenu() {
        final int n = saveSlots.length();
        // 每个存档 + 三个导入/新建项
        final String[] items = new String[n + 8];
        for (int i = 0; i < n; i++) {
            int cnt = slotMessageCount(i);
            items[i] = (i == activeSlot ? "\u25cf " : "\u25cb ") + slotLabel(i)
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
        items[n + 4] = "备份 / 恢复存档";
        items[n + 5] = "当前角色 · 关系与表达";
        items[n + 6] = "复制当前存档";
        items[n + 7] = "查找存档";
        String[] names = new String[n], avatars = new String[n];
        for (int i = 0; i < n; i++) {
            names[i] = slotLabel(i);
            avatars[i] = i == activeSlot ? "main" : null;
        }
        appearance.profiles(newDialog()
                .setTitle("\u5b58\u6863 / \u4eba\u8bbe / \u8bbe\u5b9a"), items, names, avatars, (d, which) -> {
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
                    } else if (which == n + 7) {
                        ArchiveSearch.show(this::newDialog, java.util.Arrays.asList(items).subList(0, n), i -> {
                            if (i == activeSlot) showSlotActions(i); else switchSlot(i);
                        });
                    } else if (which == n + 6) {
                        branch(null);
                    } else if (which == n + 5) {
                        showRelation();
                    } else {
                        showArchiveBackup();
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
                .setTitle("\u300c" + slotLabel(idx) + "\u300d")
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
                        et.setText(slotLabel(idx));
                        et.setSelection(et.getText().length());
                        newDialog()
                                .setTitle("\u91cd\u547d\u540d\u5b58\u6863")
                                .setView(et)
                                .setNegativeButton("\u53d6\u6d88", null)
                                .setPositiveButton("\u4fdd\u5b58", (dd, ww) -> {
                                    JSONObject o = slot(idx);
                                    if (o != null) {
                                        try { o.put(o.has("label") ? "label" : "name", et.getText().toString().trim()); }
                                        catch (Exception ignored) { }
                                        persistSlots();
                                        refreshTitle();
                                    }
                                })
                                .show();
                    }
                    else {
                        newDialog()
                                .setTitle("\u5220\u9664\u300c" + slotLabel(idx) + "\u300d\uff1f")
                                .setMessage("存档内的资料、图片与本机备份将一并删除。已导出文件不受影响。")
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
        pickDocument(REQ_PICK_DIARY, slotId(activeSlot), "选择日记文件");
    }

    private void confirmDiaryImport(String id, List<Diary> got) {
        if (got.isEmpty()) { toast("\u6ca1\u89e3\u6790\u51fa\u65e5\u8bb0"); return; }

        newDialog()
                .setTitle("\u5bfc\u5165 " + got.size() + " \u7bc7\u65e5\u8bb0\uff1f")
                .setMessage("\u7b2c\u4e00\u7bc7\uff1a\n" + (got.get(0).content.length() > 200
                        ? got.get(0).content.substring(0, 200) + "\u2026" : got.get(0).content))
                .setNegativeButton("\u53d6\u6d88", null)
                .setNeutralButton("\u8ffd\u52a0\u5230\u73b0\u6709", (d, w) -> {
                    if (!slotIdUsed(id)) { toast("原存档已不存在"); return; }
                    List<Diary> cur = readDiaries(id);
                    cur.addAll(got);
                    writeDiaries(id, cur);

                    toast("\u5df2\u8ffd\u52a0 " + got.size() + " \u7bc7\uff0c\u5171 " + cur.size() + " \u7bc7");
                })
                .setPositiveButton("\u66ff\u6362\u5168\u90e8", (d, w) -> {
                    if (!slotIdUsed(id)) { toast("原存档已不存在"); return; }
                    cancelDiary(id);
                    recovery.before(id, recoverySource(id), () -> {
                        writeDiaries(id, got);

                        toast("\u5df2\u66ff\u6362\u4e3a " + got.size() + " \u7bc7\u65e5\u8bb0");
                    });
                })
                .show();
    }

    private void pickCardFile() {
        pickDocument(REQ_PICK_CARD, slotId(activeSlot), "选择角色卡或人设文件");
    }

    private void pickDocument(int request, String id, String label) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        launchDocument(Intent.createChooser(intent, label), request, id);
    }

    private SecureBackup encrypted() {
        return new SecureBackup(this, this::newDialog, "cos", prefs, chatStore, this::loadSlots);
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
                        intent.putExtra(Intent.EXTRA_TITLE, "cos-all.csb");
                        launchDocument(intent,SecureBackup.EXPORT,null);
                    } else if (which == 3) {
                        recovery.show(slotId(activeSlot), this::previewArchiveBackup);
                    } else if (which == 1) {
                        pickDocument(REQ_IMPORT_ARCHIVE, null, "选择 JSON 或 JSON.GZ 存档");
                    } else {
                        boolean gzip = which == 2;
                        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType(gzip ? "application/gzip" : "application/json");
                        String filename = slotLabel(activeSlot).replaceAll("[/\\\\:*?\"<>|]", "_");
                        intent.putExtra(Intent.EXTRA_TITLE, "cos-" + filename + "-backup.json" + (gzip ? ".gz" : ""));
                        launchDocument(intent, gzip ? REQ_EXPORT_COMPRESSED : REQ_EXPORT_ARCHIVE, slotId(activeSlot));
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
        for (int index = 0; index < saveSlots.length(); index++) {
            if (!slotId(index).equals(id)) continue;
            String metadata = saveSlots.optJSONObject(index).toString();
            if (metadataOnly) return () -> ArchiveBackup.metadata("cos", new JSONObject(metadata), prefs, id);
            return () -> ArchiveBackup.capture("cos", new JSONObject(metadata), prefs, id, chatStore);
        }
        return () -> { throw new org.json.JSONException("原存档已不存在"); };
    }

    private void writeArchiveBackup(Uri uri, String id, boolean gzip) {
        if (id == null || !slotIdUsed(id)) { toast("原存档已不存在"); return; }
        new ArchiveTransfer(this, this::newDialog, "导出存档").export(uri, recoverySource(id, true), gzip, chatStore, id);
    }

    private void readArchiveBackup(Uri uri) {
        new ArchiveTransfer(this, this::newDialog, "读取存档").read(uri, "cos", this::previewArchiveBackup);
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
        if (sending || slotId(activeSlot).equals(diaryTarget)) { toast("请等当前生成结束"); return; }
        int end = message == null ? history.size() : history.indexOf(message) + 1;
        if (message != null && end == 0) { toast("消息已变化"); return; }
        String source = slotId(activeSlot);
        boolean full = end == history.size();
        PlotBranch.ask(this::newDialog, slotLabel(activeSlot) + (full ? " · 副本" : " · 分支 " + end), full, title -> {
            if (!source.equals(slotId(activeSlot))) return;
            try {
                JSONObject backup = ArchiveBackup.capture("cos", saveSlots.getJSONObject(activeSlot), prefs, source, chatStore);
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
            String id = newSlotId();
            JSONObject entry = new JSONObject().put("id", id).put("name", ChatApi.string(backup, "name"));
            String label = ChatApi.string(backup, "label");
            entry.put("label", branch || label.isEmpty() ? name : label + "（导入）");
            entry.put("persona", ChatApi.string(backup, "persona"))
                    .put("firstMes", ChatApi.string(backup, "firstMes"));
            SharedPreferences.Editor edit = prefs.edit();
            ArchiveBackup.restore(backup, id, edit, token);
            if (branch) PlotStore.inherit(edit,id,prefs,slotId(activeSlot));
            saveSlots.put(entry);
            edit.putString("slots", saveSlots.toString()).apply();
            switchSlot(saveSlots.length() - 1);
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
        input.setText(prefs.getString(ChatDraft.key(slotId(activeSlot)), ""));
        input.setSelection(input.length());
    }

    private void saveDraft() {
        ChatDraft.save(prefs, slotId(activeSlot), input.getText().toString());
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
            encrypted().begin(data.getData(),request == SecureBackup.EXPORT,saveSlots);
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
        if (id == null || !slotIdUsed(id)) { toast("原存档已不存在"); return; }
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
                if (!slotIdUsed(id)) { toast("原存档已不存在"); return; }
                if (request == REQ_PICK_SCENE) {
                    applyImportedLayer(layer, id, text);
                } else if (!id.equals(slotId(activeSlot))) {
                    toast("存档已切换，请回到原存档重新导入");
                } else if (request == REQ_PICK_CARD) {
                    handleCardJson(text);
                } else if (request == REQ_PICK_DIARY) {
                    confirmDiaryImport(id, diaries);
                }
            });
        }).start();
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
        try {
            for (JSONObject card : CardFiles.read(trimmed)) cards.add(Card.from(card));
        } catch (org.json.JSONException e) {
            toast("角色卡 JSON 格式无效");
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
        pickDocument(REQ_PICK_SCENE, slotId(activeSlot),
                "world".equals(layer) ? "选择世界观文件" : "选择场景文件");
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
                    String sc = ChatApi.string(d, "scenario");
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
                    if (!slotIdUsed(id)) { toast("原存档已不存在"); return; }
                    prefs.edit().putString((isWorld ? "world_" : "scene_") + id, content).apply();
                    toast(title + "已导入");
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
                .setMessage(preview + recovery.notice(slotId(activeSlot)))
                .setNegativeButton("取消", null)
                .setPositiveButton("覆盖", (d, w) -> {
                    cancelChat();
                    cancelDiary(slotId(activeSlot));
                    recovery.before(slotId(activeSlot), recoverySource(slotId(activeSlot)), () -> {
                        setSlotPersona(activeSlot, c.name == null ? "" : c.name,
                                prompt, c.firstMes == null ? "" : c.firstMes);
                        refreshTitle();
                        // 空对话时用角色的开场白起头
                        if (history.isEmpty() && !TextUtils.isEmpty(c.firstMes)) {
                            addMessage("assistant", c.firstMes);
                        }
                        renderHistory();
                        toast("当前存档人设已更新：" + c.name);
                    });
                })
                .show();
    }

    /** chara_card_v2 角色卡。 */

    /** 依次取第一个非空的字段。 */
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
            c.name         = ChatApi.string(d, "name").trim();
            c.description  = CardFiles.description(d);
            c.personality  = ChatApi.string(d, "personality");
            c.scenario     = ChatApi.string(d, "scenario");
            c.firstMes     = ChatApi.string(d, "first_mes");
            c.mesExample   = ChatApi.string(d, "mes_example");
            c.creatorNotes = ChatApi.string(d, "creator_notes");
            return c;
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
            members.put("main", slotName(activeSlot));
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
        backupHint.setText("已关闭系统备份。换机或卸载前，请在「人设 → 备份 / 恢复存档」导出。");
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
            String base = emptyTo(baseEt.getText().toString(), DEF_BASE_URL);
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

        android.widget.CheckBox checks = review.setting(box, C_TEXT_MAIN);
        android.widget.RadioGroup pace = ChatControls.pace(box, C_TEXT_MAIN, prefs.getInt("pace", 1));

        ScrollView wrapper = new ScrollView(this);
        wrapper.addView(page);

        AlertDialog dialog = newDialog()
                .setTitle("设置")
                .setView(wrapper)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String base = emptyTo(baseEt.getText().toString(), DEF_BASE_URL);
            if (!ChatApi.canUseBase(base, android.os.Build.VERSION.SDK_INT)) {
                baseEt.setError(ChatApi.ADDRESS_ERROR);
                baseEt.requestFocus();
                return;
            }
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
                    .putInt("memoryCount", parseInt(memEt.getText().toString(), 5, 0, 30))
                    .putInt("diaryEvery", parseInt(everyEt.getText().toString(), 6, 1, 100))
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
