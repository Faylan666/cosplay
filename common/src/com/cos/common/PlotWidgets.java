package com.cos.common;

import android.app.*;
import android.graphics.*;
import android.text.*;
import android.view.*;
import android.widget.*;

/** Compact native controls for the journal, using the host's theme and protected dialogs. */
final class PlotWidgets {
    final Activity owner;
    final GlassTheme theme;
    final ChatControls.Dialogs dialogs;

    PlotWidgets(Activity owner,GlassTheme theme,ChatControls.Dialogs dialogs) {
        this.owner=owner;
        this.theme=theme;
        this.dialogs=dialogs;
    }

    int dp(float n) { return theme.dp(n); }
    void toast(String text) { Toast.makeText(owner,text,Toast.LENGTH_SHORT).show(); }

    void closeKeyboard() {
        View v=owner.getCurrentFocus();
        if (v!=null) {
            android.view.inputmethod.InputMethodManager manager=(android.view.inputmethod.InputMethodManager)
                    owner.getSystemService(Activity.INPUT_METHOD_SERVICE);
            if (manager!=null) manager.hideSoftInputFromWindow(v.getWindowToken(),0);
        }
    }

    LinearLayout column() {
        LinearLayout box=new LinearLayout(owner);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    LinearLayout row(LinearLayout box) {
        LinearLayout line=new LinearLayout(owner);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBaselineAligned(false);
        box.addView(line,-1,-2);
        return line;
    }

    LinearLayout card(LinearLayout box,boolean highlight) {
        LinearLayout card=column();
        card.setPadding(dp(14),dp(11),dp(14),dp(11));
        card.setBackground(highlight?theme.pill(theme.field,17):theme.pill(theme.card,17));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.topMargin=dp(9);
        box.addView(card,params);
        return card;
    }

    TextView text(LinearLayout box,String label,int size,int color,boolean bold) {
        TextView v=new TextView(owner);
        v.setText(label);
        v.setTextColor(color);
        v.setTextSize(size);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLineSpacing(dp(1),1.06f);
        v.setPadding(0,dp(2),0,dp(2));
        box.addView(v);
        return v;
    }

    TextView note(LinearLayout box,String text) {
        return text(box,text,13,theme.muted,false);
    }

    TextView button(LinearLayout box,String label,boolean strong,Runnable action) {
        TextView v=text(box,label,14,strong?(theme.dark?0xff191b2a:Color.WHITE):theme.accent,true);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(10),dp(7),dp(10),dp(7));
        v.setMinHeight(dp(44));
        v.setFocusable(true);
        v.setBackground(theme.tap(theme.pill(strong?theme.accent:theme.field,14),14));
        v.setOnClickListener(t -> action.run());
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(
                box.getOrientation()==LinearLayout.VERTICAL?-1:-2,-2);
        if (box.getOrientation()==LinearLayout.HORIZONTAL && box.getChildCount()>1) layout.leftMargin=dp(6);
        layout.topMargin=dp(4);
        if (box.getOrientation()==LinearLayout.HORIZONTAL) layout.bottomMargin=layout.topMargin;
        v.setLayoutParams(layout);
        return v;
    }

    void stretch(View v) {
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)v.getLayoutParams();
        p.width=0;
        p.weight=1;
        v.setLayoutParams(p);
    }

    void filter(LinearLayout box,String label,boolean selected,Runnable click) {
        TextView v=button(box,label,selected,click);
        v.setTextSize(13);
        v.setPadding(dp(1),dp(4),dp(1),dp(4));
        v.setMinHeight(dp(40));
        if (!selected) {
            v.setTextColor(theme.muted);
            v.setBackground(theme.tap(theme.pill(theme.card,12),12));
        }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,label.length());
        lp.topMargin=lp.bottomMargin=dp(3);
        lp.leftMargin=box.getChildCount()==1?0:dp(3);
        v.setLayoutParams(lp);
    }

    TextView single(TextView v) {
        v.setMaxLines(1);
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }

    EditText field(LinearLayout box,String label,String hint,String value,int length,boolean multiline) {
        TextView title=text(box,label,14,theme.ink,true);
        title.setPadding(0,dp(11),0,dp(4));
        EditText input=new EditText(owner);
        input.setTextSize(15);
        input.setTextColor(theme.ink);
        input.setHintTextColor(theme.muted);
        input.setContentDescription(label);
        input.setHint(hint);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        input.setSingleLine(!multiline);
        if (multiline) {
            input.setMinLines(3);
            input.setMaxLines(7);
            input.setGravity(Gravity.TOP|Gravity.START);
        }
        input.setText(value);
        box.addView(input,-1,-2);
        return input;
    }

    ScrollView scroll(LinearLayout box) {
        ScrollView scroll=new ScrollView(owner);
        scroll.addView(box,-1,-2);
        return scroll;
    }

    LinearLayout form() {
        LinearLayout box=column();
        box.setPadding(dp(18),dp(6),dp(18),dp(12));
        return box;
    }

    // The host Activity handles rotation itself. Keep the footer reachable
    // and move the controls into the scroller when height is scarce.
    void fitSheet(AlertDialog dialog,LinearLayout root,LinearLayout controls,LinearLayout content,boolean board) {
        View screen=owner.getWindow().getDecorView();
        int slot=root.indexOfChild(controls);
        Runnable layout=() -> {
            if (!dialog.isShowing()) return;
            android.util.DisplayMetrics dm=owner.getResources().getDisplayMetrics();
            int width=Math.min(dp(620),dm.widthPixels);
            int height=Math.min(dp(850),Math.round(dm.heightPixels*.92f));
            // The themed dialog has 12dp insets on each side. Android's
            // wrapping custom panel otherwise moves the footer with each filter.
            root.setMinimumHeight(Math.max(0,height-dp(24)));
            boolean compact=height<dp(495) || dm.scaledDensity>dm.density*1.35f;
            boolean wide=board && width>=dp(550) && dm.scaledDensity<=dm.density*1.15f;
            if (compact && controls.getParent()==root) {
                root.removeView(controls);
                content.addView(controls,0,new LinearLayout.LayoutParams(-1,-2));
            } else if (!compact && controls.getParent()==content) {
                content.removeView(controls);
                root.addView(controls,slot,new LinearLayout.LayoutParams(-1,-2));
            }
            int orientation=wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL;
            if (board && controls.getOrientation()!=orientation) {
                controls.setOrientation(orientation);
                for (int i=0;i<controls.getChildCount();i++) {
                    LinearLayout.LayoutParams params=wide?new LinearLayout.LayoutParams(0,-2,i==0?43:57)
                            :new LinearLayout.LayoutParams(-1,-2);
                    if (wide && i==1) params.leftMargin=dp(6);
                    controls.getChildAt(i).setLayoutParams(params);
                }
            }
            android.view.Window window=dialog.getWindow();
            if (window!=null && (window.getAttributes().width!=width || window.getAttributes().height!=height))
                window.setLayout(width,height);
        };
        View.OnLayoutChangeListener listener=(v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l!=or-ol || b-t!=ob-ot) root.post(layout);
        };
        screen.addOnLayoutChangeListener(listener);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) {}
            public void onViewDetachedFromWindow(View v) {
                screen.removeOnLayoutChangeListener(listener);
                root.removeCallbacks(layout);
            }
        });
        layout.run();
    }

    void confirm(String title,String explanation,String yes,Runnable action) {
        dialogs.create().setTitle(title).setMessage(explanation).setNegativeButton("取消",null)
                .setPositiveButton(yes,(d,w) -> action.run()).show();
    }

    interface Pick { void select(int index); }
    void pick(String title,String[] labels,Pick callback) {
        dialogs.create().setTitle(title).setItems(labels,(d,i) -> callback.select(i))
                .setNegativeButton("取消",null).show();
    }
}
