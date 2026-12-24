package com.cos.common;

import android.content.*;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.util.Locale;

/** Edits stay local to the enclosing settings dialog until its Save action. */
public final class ChatOptions {
    private final EditText temp, output, budget;
    private final Spinner mode;
    private final CheckBox preview, speed;
    private final LinearLayout panel;

    public ChatOptions(LinearLayout box, SharedPreferences prefs) {
        ChatTuning current=new ChatTuning(prefs);
        Context ctx=box.getContext();
        Button expand=new Button(ctx);
        box.addView(expand);
        panel=new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        box.addView(panel);
        panel.setVisibility(View.GONE);
        expand.setText("聊天参数与上下文 ▾");
        expand.setOnClickListener(v -> {
            boolean open=panel.getVisibility()!=View.VISIBLE;
            panel.setVisibility(open?View.VISIBLE:View.GONE);
            expand.setText(open?"聊天参数与上下文 ▴":"聊天参数与上下文 ▾");
        });
        label("仅影响聊天。温度越高表达越多变。回复详略可在「关系与表达」中设置。");
        temp=input("温度 0–2",String.format(Locale.US,"%.2f",current.temperature),true);
        output=input("最大输出 Token（64–8192）",String.valueOf(current.output),false);
        label("上下文模式 · 估算输入 Token，优先保留系统设定和本轮输入，两者较长时可能超出预算。");
        mode=new Spinner(ctx);
        mode.setContentDescription("上下文模式");
        mode.setAdapter(new ArrayAdapter<>(ctx,android.R.layout.simple_spinner_dropdown_item,ChatTuning.MODES));
        panel.addView(mode);
        budget=input("自定义输入预算（1024–128000）",String.valueOf(prefs.getInt("chatBudget",12288)),false);
        mode.setSelection(current.mode);
        budget.setEnabled(current.mode==3);
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent,View v,int i,long id) { budget.setEnabled(i==3); }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        preview=check("发送前预览请求（含聊天与记忆）",prefs.getBoolean("chatPreview",false));
        speed=check("显示流式输出速度（字/秒）",prefs.getBoolean("chatSpeed",false));
        Button reset=new Button(ctx);
        reset.setText("恢复 DeepSeek 推荐参数");
        reset.setOnClickListener(v -> {
            temp.setText("0.80");
            output.setText("1024");
            budget.setText("12288");
            mode.setSelection(1);
        });
        panel.addView(reset);
    }

    private void label(String text) {
        TextView view=new TextView(panel.getContext());
        view.setText(text);
        panel.addView(view);
    }

    private EditText input(String title,String value,boolean decimal) {
        label(title);
        EditText field=new EditText(panel.getContext());
        field.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        field.setContentDescription(title);
        field.setText(value);
        panel.addView(field);
        return field;
    }

    private CheckBox check(String text,boolean checked) {
        CheckBox field=new CheckBox(panel.getContext());
        field.setText(text);
        field.setChecked(checked);
        panel.addView(field);
        return field;
    }

    private int number(EditText field,int min,int max) {
        try {
            double n=field==temp?Double.parseDouble(field.getText().toString())*100:Integer.parseInt(field.getText().toString());
            if (n>=min && n<=max) return (int)Math.round(n);
        } catch (NumberFormatException ignored) {}
        panel.setVisibility(View.VISIBLE);
        field.requestFocus();
        field.setError("请检查输入范围");
        return -1;
    }

    public boolean save(SharedPreferences.Editor edit) {
        int t=number(temp,0,200), n=number(output,64,8192);
        int m=mode.getSelectedItemPosition();
        int b=m==3?number(budget,1024,128000):0;
        if (t<0 || n<0 || b<0) return false;
        if (m==3) edit.putInt("chatBudget",b);
        edit.putInt("chatMode",m).putInt("chatTemp",t).putInt("chatOutput",n)
                .putBoolean("chatPreview",preview.isChecked()).putBoolean("chatSpeed",speed.isChecked());
        return true;
    }
}
