package com.cos.common;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.IOException;

/** Settings edits stay local until Save. Every asynchronous result belongs to one input revision. */
public final class ServicePanel {
    static final String PROTOCOL="apiProtocol";
    private final ChatControls.Dialogs dialogs;
    private final LinearLayout box;
    private final GlassTheme theme;
    private final Button[] tabs=new Button[3];
    private final TextView hint, status;
    private final Button fetch, test;
    private final EditText base, key, model, headers;
    private ModelProtocol selected;
    private int revision;
    private ChatApi.Request active;
    private AlertDialog picker;

    static ModelProtocol protocol(SharedPreferences prefs) {
        try { return ModelProtocol.valueOf(prefs.getString(PROTOCOL,"OPENAI")); }
        catch (IllegalArgumentException invalid) { return ModelProtocol.OPENAI; }
    }

    public static ChatApi.Request request(SharedPreferences prefs,String base,String key) {
        return new ChatApi.Request(base,key,protocol(prefs),ApiVault.headers(prefs,base));
    }

    private TextView note(String value) {
        TextView v=new TextView(box.getContext());
        v.setText(value);
        v.setTextColor(theme.muted);
        v.setTextSize(13);
        v.setPadding(0,theme.dp(6),0,theme.dp(5));
        box.addView(v);
        return v;
    }

    private static Button action(LinearLayout row,String label) {
        Button button=new Button(row.getContext());
        button.setText(label);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(0,0,0,0);
        row.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        return button;
    }

    public ServicePanel(LinearLayout box,GlassTheme theme,ChatControls.Dialogs dialogs,SharedPreferences prefs,
                        EditText base,EditText key,EditText model) {
        this.box=box; this.theme=theme; this.dialogs=dialogs;
        this.base=base; this.key=key; this.model=model;
        int first=box.indexOfChild(base)-1;
        TextView title=note("兼容协议");
        box.removeView(title);
        box.addView(title,first++);
        LinearLayout row=new LinearLayout(box.getContext());
        box.addView(row,first++);
        for (ModelProtocol mode:ModelProtocol.values()) {
            Button tab=action(row,mode.label);
            tab.setTag(mode);
            tab.setTextSize(13);
            tab.setBackgroundTintList(null);
            tab.setMinHeight(theme.dp(48));
            tab.setStateListAnimator(null);
            tab.setElevation(0);
            tab.setOnClickListener(v->{ if (mode!=selected) { invalidate(); select(mode); } });
            tabs[mode.ordinal()]=tab;
        }
        hint=note("");
        box.removeView(hint);
        box.addView(hint,first);
        select(protocol(prefs));
        key.setContentDescription("API Key");
        model.setContentDescription("模型 ID");
        base.setContentDescription("Base URL");
        model.setSingleLine(true);
        model.setHint("输入模型 ID 或从列表选择");
        base.setSingleLine(true); // Configure before the address watcher so opening settings preserves the key.
        ApiVault.bind(prefs,base,key);
        base.setHint("https://api.example.com/v1");
        CheckBox show=new CheckBox(box.getContext());
        show.setText("显示密钥");
        show.setTextSize(13);
        show.setTextColor(theme.muted);
        show.setSaveEnabled(false);
        show.setOnCheckedChangeListener((v,on)->{
            key.setTransformationMethod(on?null:android.text.method.PasswordTransformationMethod.getInstance());
            key.setSelection(key.length());
        });
        box.addView(show,box.indexOfChild(key)+1);
        CheckBox toggle=new CheckBox(box.getContext());
        toggle.setText("附加请求头（可选）");
        toggle.setTextColor(theme.muted);
        headers=new EditText(box.getContext());
        headers.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        headers.setHint("每行一个，例如 X-Client: cos");
        headers.setHintTextColor(theme.muted);
        headers.setTextColor(theme.ink);
        headers.setTextSize(14);
        headers.setMaxLines(6);
        headers.setSaveEnabled(false);
        headers.setText(ApiVault.headers(prefs,base.getText().toString().trim()));
        headers.setVisibility(View.GONE);
        toggle.setOnCheckedChangeListener((b,on)->headers.setVisibility(on?View.VISIBLE:View.GONE));
        if (headers.length()>0) toggle.setText("附加请求头（已配置）");
        int pos=box.indexOfChild(show)+1;
        box.addView(toggle,pos);
        box.addView(headers,pos+1);
        LinearLayout buttons=new LinearLayout(box.getContext());
        box.addView(buttons);
        fetch=action(buttons,"获取模型");
        test=action(buttons,"测试连接");
        status=note(ChatApi.ADDRESS_HINT);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        fetch.setOnClickListener(v->start(true));
        test.setOnClickListener(v->start(false));
        for (EditText field:new EditText[]{base,key,model,headers}) field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable s) {
                invalidate();
                if (field==base) show.setChecked(false);
                if (field==base && headers.length()>0) {
                    headers.setText("");
                    toggle.setText("附加请求头（地址已更改，请重新填写）");
                }
            }
        });
    }

    private void select(ModelProtocol protocol) {
        selected=protocol;
        for (Button tab:tabs) {
            boolean on=tab==tabs[protocol.ordinal()];
            tab.setSelected(on);
            tab.setTextColor(on?theme.accent:theme.muted);
            GradientDrawable bg=new GradientDrawable();
            bg.setCornerRadius(theme.dp(16));
            bg.setColor(on?theme.field:0);
            if (on) bg.setStroke(theme.dp(1),theme.accent);
            tab.setBackground(bg);
        }
        hint.setText("接口 "+protocol.path+" · "+(protocol==ModelProtocol.ANTHROPIC?"x-api-key":"Bearer")
                +"\n请填写服务商提供的 Base URL，通常以 /v1 结尾。");
    }

    public void invalidate() {
        revision++;
        if (active!=null) active.cancel();
        if (picker!=null) picker.dismiss();
        active=null; picker=null;
        fetch.setEnabled(true); test.setEnabled(true);
        status.setText(ChatApi.ADDRESS_HINT);
    }

    private boolean valid() {
        if (!ChatApi.canUseBase(base.getText().toString().trim(),android.os.Build.VERSION.SDK_INT)) {
            base.setError(ChatApi.ADDRESS_ERROR); base.requestFocus(); return false;
        }
        try { ChatApi.extraHeaders(headers.getText().toString()); }
        catch (IOException invalid) { status.setText(invalid.getMessage()); return false; }
        return true;
    }

    public boolean save(SharedPreferences.Editor options) {
        if (!valid()) return false;
        if (model.getText().toString().trim().isEmpty()) {
            model.setError("请填写或选择模型"); model.requestFocus(); return false;
        }
        if (!ApiVault.saveHeaders(options,base.getText().toString().trim(),headers.getText().toString().trim())) {
            status.setText("无法安全保存附加请求头，请解锁后重试"); return false;
        }
        options.putString(PROTOCOL,selected.name());
        return true;
    }

    private void start(boolean list) {
        if (!valid()) return;
        String id=model.getText().toString().trim();
        if (!list && id.isEmpty()) { model.setError("请填写或选择模型"); return; }
        int stamp=++revision;
        ChatApi.Request request=new ChatApi.Request(base.getText().toString().trim(),key.getText().toString().trim(),
                selected,headers.getText().toString().trim());
        active=request;
        fetch.setEnabled(false); test.setEnabled(false);
        status.setText(list?"正在获取模型…":"正在测试…");
        new Thread(()->{
            if (!list) { finish(stamp,ChatApi.testConnection(request,id),null); return; }
            try {
                List<String> choices=request.models();
                finish(stamp,choices.isEmpty()?"没有可用模型，可手动填写":"获取到 "+choices.size()+" 个模型",choices);
            } catch (Exception error) {
                String label=error instanceof ChatApi.HttpError?error.getMessage():"无法获取模型，请检查地址和协议";
                finish(stamp,label+"，也可手动填写模型 ID",null);
            }
        }).start();
    }

    private void finish(int stamp,String label,List<String> choices) {
        // Fold IDs once on the requesting worker. Keep display and selection
        // tied to the original case-sensitive ID from the provider.
        String[] folded=new String[choices==null ? 0 : choices.size()];
        for (int i=0;i<folded.length;i++) folded[i]=choices.get(i).toLowerCase(Locale.ROOT);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
            if (stamp!=revision || !status.isAttachedToWindow()) return;
            active=null;
            fetch.setEnabled(true); test.setEnabled(true);
            status.setText(label);
            if (choices==null || choices.isEmpty()) return;
            LinearLayout group=new LinearLayout(box.getContext());
            group.setOrientation(LinearLayout.VERTICAL);
            EditText search=new EditText(box.getContext());
            search.setSingleLine(true);
            search.setHint("搜索模型 ID");
            group.addView(search);
            ListView list=new ListView(box.getContext());
            List<String> visible=new ArrayList<>(choices);
            ArrayAdapter<String> adapter=new ArrayAdapter<>(box.getContext(),android.R.layout.simple_list_item_1,visible);
            list.setAdapter(adapter);
            group.addView(list,new LinearLayout.LayoutParams(-1,theme.dp(310)));
            search.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
                public void onTextChanged(CharSequence s,int start,int before,int count) {}
                public void afterTextChanged(Editable s) {
                    String query=s.toString().trim().toLowerCase(Locale.ROOT);
                    visible.clear();
                    if (query.isEmpty()) visible.addAll(choices);
                    else for (int i=0;i<folded.length;i++)
                        if (folded[i].contains(query)) visible.add(choices.get(i));
                    adapter.notifyDataSetChanged();
                }
            });
            list.setOnItemClickListener((parent,v,i,rowId)->{
                if (stamp==revision && i>=0 && i<adapter.getCount()) model.setText(adapter.getItem(i));
            });
            picker=dialogs.create().setTitle("选择模型 · "+choices.size()).setView(group)
                    .setNegativeButton("取消",null).show();
            picker.setOnDismissListener(closed->{ if (picker==closed) picker=null; });
        });
    }
}
