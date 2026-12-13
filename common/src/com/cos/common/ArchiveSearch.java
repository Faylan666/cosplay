package com.cos.common;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.*;
import java.util.*;

public final class ArchiveSearch {
    private ArchiveSearch() {}
    public interface Pick { void open(int index); }

    public static void show(ChatControls.Dialogs dialogs, List<String> labels, Pick pick) {
        AlertDialog.Builder builder = dialogs.create();
        Context ctx = builder.getContext();
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText query = new EditText(ctx);
        query.setHint("输入存档名称");
        query.setSingleLine(true);
        box.addView(query);
        ListView list = new ListView(ctx);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(ctx, android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(-1, (int)(ctx.getResources().getDisplayMetrics().heightPixels * .42f)));
        List<Integer> ids = new ArrayList<>();
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable edit) {
                String search = edit.toString().trim().toLowerCase(Locale.ROOT);
                ids.clear();
                adapter.setNotifyOnChange(false);
                adapter.clear();
                for (int i = labels.size() - 1; i >= 0; i--) {
                    if (labels.get(i).toLowerCase(Locale.ROOT).contains(search)) {
                        ids.add(i);
                        adapter.add(labels.get(i));
                    }
                }
                adapter.notifyDataSetChanged();
            }
        });
        query.setText("");
        AlertDialog dialog = builder.setTitle("查找存档").setView(box).setNegativeButton("关闭", null).show();
        list.setOnItemClickListener((parent, row, position, id) -> {
            dialog.dismiss();
            pick.open(ids.get(position));
        });
    }
}
