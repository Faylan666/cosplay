package com.cos.common;

import android.view.View;
import android.widget.*;
import java.util.List;
import org.json.*;

final class GrowthPanel {
    private final PersonaGrowth draft;
    private final ChatControls.Dialogs dialogs;
    private final TextView summary;
    private final Button propose,history;
    private final CheckBox enabled,locked;

    static void add(LinearLayout box,ChatControls.Dialogs dialogs,PersonaGrowth growth,CheckBox enabled,CheckBox locked) {
        new GrowthPanel(box,dialogs,growth,enabled,locked);
    }

    private GrowthPanel(LinearLayout box,ChatControls.Dialogs dialogs,PersonaGrowth growth,CheckBox enabled,CheckBox locked) {
        this.draft=growth; this.dialogs=dialogs; this.enabled=enabled; this.locked=locked;
        TextView label=new TextView(box.getContext());
        label.setText("人设成长 · 只调整与玩家相处的方式");
        label.setTextSize(16);
        box.addView(label);
        Spinner limit=new Spinner(box.getContext());
        limit.setContentDescription("人设变化范围");
        limit.setAdapter(new ArrayAdapter<>(box.getContext(),android.R.layout.simple_spinner_dropdown_item,PersonaGrowth.LIMITS));
        limit.setSelection(growth.limit);
        box.addView(limit);
        summary=new TextView(box.getContext());
        box.addView(summary);
        propose=new Button(box.getContext());
        propose.setText("查看成长建议");
        propose.setOnClickListener(v->propose());
        box.addView(propose);
        history=new Button(box.getContext());
        history.setOnClickListener(v->review());
        box.addView(history);
        limit.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) {}
            public void onItemSelected(AdapterView<?> parent,View child,int pos,long id) {
                draft.limit=pos;
                refresh();
            }
        });
        enabled.setOnCheckedChangeListener((v,on)->refresh());
        locked.setOnCheckedChangeListener((v,on)->refresh());
        refresh();
    }

    private void refresh() {
        boolean allow=enabled.isChecked() && !locked.isChecked() && draft.limit>0;
        String detail=draft.summary();
        summary.setText("原卡和核心原则始终保留。每次需两段不同的对话，确认后点「保存」生效。"
                +"\n"+(!enabled.isChecked()?"已停用关系与成长":draft.limit==0?"已暂停成长，保留记录":
                detail.isEmpty()?"当前按原人设相处":detail));
        propose.setEnabled(allow && draft.steps.length()<PersonaGrowth.MAX);
        history.setText("成长记录与回退 · "+draft.steps.length()+" / "+PersonaGrowth.MAX);
        history.setEnabled(draft.steps.length()>0);
    }

    private void propose() {
        List<PersonaGrowth.Change> options=draft.proposals();
        if (options.isEmpty()) {
            dialogs.create().setTitle("暂时没有新的成长建议")
                    .setMessage("从最近 240 条消息中寻找两次不同的经历，例如守约得到回应、尊重彼此的选择、商量分工。相同原话、单纯道歉和未回复的消息不计。已用过的经历和达到上限的方向不再推荐。")
                    .setPositiveButton("知道了",null).show();
            return;
        }
        String[] choices=new String[options.size()];
        for (int i=0;i<choices.length;i++) {
            PersonaGrowth.Change c=options.get(i);
            choices[i]=c.a.channel+" · "+PersonaGrowth.axis(c.cue)+"\n"+PersonaGrowth.effect(c.cue);
        }
        dialogs.create().setTitle("选择要核对的变化").setItems(choices,(dialog,i)->{
            PersonaGrowth.Change c=options.get(i);
            draft.steps.put(c.encode());
            String after=draft.summary();
            draft.steps.remove(draft.steps.length()-1);
            dialogs.create().setTitle("预览这一步").setMessage(c.preview()+"\n\n确认后 · "
                    +(after.isEmpty()?"按原人设相处":after)+"\n仅在原话仍可见的对话中使用。")
                    .setNegativeButton("暂不改变",null).setPositiveButton("确认这一步",(d,w)->{
                        JSONObject item=c.encode();
                        if (draft.check(item)!=null) draft.steps.put(item);
                        refresh();
                    }).show();
        }).setNegativeButton("取消",null).show();
    }

    private void review() {
        int n=draft.steps.length();
        String[] choices=new String[n];
        for (int i=0;i<n;i++) {
            PersonaGrowth.Change c=draft.check(draft.steps.optJSONObject(n-1-i));
            choices[i]=c==null?"来源已变 · 已停用":c.a.channel+" · "+PersonaGrowth.effect(c.cue);
        }
        dialogs.create().setTitle("成长记录 · 最近在前").setItems(choices,(dialog,i)->{
            int index=n-1-i;
            PersonaGrowth.Change c=draft.check(draft.steps.optJSONObject(index));
            dialogs.create().setTitle("核对成长依据")
                    .setMessage(c==null?"原话或可见范围已变，这项变化不再生效。":c.preview())
                    .setNegativeButton("返回",null).setPositiveButton("撤销这一步",(d,w)->{
                        draft.steps.remove(index); refresh();
                    }).show();
        }).setNeutralButton("全部回退",(d,w)->dialogs.create().setTitle("回到原设定？")
                .setMessage("移除所有已确认的成长。保留关系数值、聊天、日记和人设文件。")
                .setPositiveButton("全部回退",(a,b)->{
                    while (draft.steps.length()>0) draft.steps.remove(0);
                    refresh();
                }).setNegativeButton("取消",null).show()).setNegativeButton("关闭",null).show();
    }
}
