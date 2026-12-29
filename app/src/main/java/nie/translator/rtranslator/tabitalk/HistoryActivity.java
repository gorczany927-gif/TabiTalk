/*
 * Copyright 2026 TabiTalk contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package nie.translator.rtranslator.tabitalk;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 历史: search, copy and delete the last 200 translations. Stored only on this phone. */
public class HistoryActivity extends Activity {
    private TabiUi ui;
    private LinearLayout list;
    private EditText search;
    private LinearLayout danger;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        LinearLayout root = ui.screen(this, "历史", true);
        TextView intro = ui.text("最近 200 条翻译，只存在这部手机里。点一条可以复制或删除。", 18, false);
        intro.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(10));
        root.addView(intro);
        search = new EditText(this);
        search.setHint("搜索（中文或日文）");
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        search.setTextColor(ui.foreground);
        search.setHintTextColor(ui.secondary);
        search.setBackground(ui.rounded(ui.fill, 12));
        search.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refresh(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        root.addView(search);
        list = ui.group();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(14);
        root.addView(list, lp);
        danger = ui.group();
        View clear = ui.addRow(danger, 0, 0, "清空全部历史", null, null, null);
        clear.setBackground(ui.pressable(android.graphics.Color.TRANSPARENT, 0));
        ((TextView) ((LinearLayout) ((LinearLayout) clear).getChildAt(0)).getChildAt(0)).setTextColor(ui.red);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setMessage("确定清空全部历史吗？清空后不能恢复。")
                .setPositiveButton("清空", (d, w) -> { History.clear(this); refresh(); })
                .setNegativeButton("取消", null).show());
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dp.topMargin = ui.dp(24);
        root.addView(danger, dp);
        refresh();
    }

    private void refresh() {
        list.removeAllViews();
        List<History.Item> items = History.search(this, search.getText().toString());
        boolean searching = search.getText().length() > 0;
        danger.setVisibility(items.isEmpty() && !searching ? View.GONE : View.VISIBLE);
        if (items.isEmpty()) {
            TextView none = ui.text(searching ? "没找到，换个词试试。" : "还没有记录。翻译过的内容会自动存在这里。", 18, false);
            none.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
            list.addView(none);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA);
        for (History.Item item : items) {
            if (list.getChildCount() > 0) {
                View line = new View(this);
                line.setBackgroundColor(ui.separator);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2));
                sp.setMarginStart(ui.dp(16));
                list.addView(line, sp);
            }
            LinearLayout card = ui.column();
            card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            card.setBackground(ui.pressable(android.graphics.Color.TRANSPARENT, 0));
            TextView when = ui.text(fmt.format(new Date(item.time)) + " · " + item.mode, 18, false);
            when.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            card.addView(when);
            TextView t = ui.text(item.translation, 22, true);
            card.addView(t);
            card.addView(ui.text(item.original, 18, false));
            card.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setMessage(item.translation + "\n\n" + item.original)
                    .setPositiveButton("复制", (d, w) -> {
                        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("旅日通", item.original + "\n" + item.translation));
                        Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("删除", (d, w) -> { History.delete(this, item); refresh(); })
                    .setNeutralButton("关闭", null).show());
            list.addView(card);
        }
    }
}
