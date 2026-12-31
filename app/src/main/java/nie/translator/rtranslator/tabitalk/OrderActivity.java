/*
 * Copyright 2027 TabiTalk contributors.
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
import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import nie.translator.rtranslator.R;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;

/**
 * 点菜单: the picked dishes for the staff, in the menu's own words, large and in black on paper; the Chinese stands small below each
 * so the owner can check. The staff answer by touch. Everything comes from {@link Order}; no model is asked anything here.
 */
public class OrderActivity extends Activity {
    private TabiUi ui;
    private LinearLayout paper, wishes;
    private TextView sum, answer;
    private ScrollView scroll;
    @Nullable private TTS tts;
    private boolean ready;
    private static final int SOLD_OUT = 1, ALLERGEN = 2;
    private int pick;                             // the staff said something is sold out, or holds the allergen: their next touch says what
    private LinearLayout allergy;                 // their answers about it, only while the page asks

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui = new TabiUi(this);
        ui.applyWindow(this);
        restore(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.addView(ui.titleBar(this, "点菜单", ui.barIcon(R.drawable.tt_trash, "清空", v -> ask())));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout all = ui.column();
        all.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(12));
        scroll.addView(all);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // for the staff
        LinearLayout sheet = ui.column();
        sheet.setBackground(ui.rounded(ui.card, TabiUi.R_CARD));
        sheet.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));

        TextView head = ui.text(Order.HEADING, 26, true);
        head.setPadding(0, 0, 0, ui.dp(6));
        sheet.addView(head);
        paper = ui.column();
        sheet.addView(paper);
        sum = ui.text("", 17, false);
        sum.setPadding(0, ui.dp(12), 0, 0);
        sheet.addView(sum);
        all.addView(sheet);

        // the staff answer
        answer = ui.text("こちらを押して答えられます\n店员可以点按钮回答", 16, false);
        answer.setGravity(Gravity.CENTER);
        answer.setPadding(0, ui.dp(16), 0, ui.dp(6));
        all.addView(answer);
        LinearLayout replies = ui.rowLayout();
        reply(replies, "かしこまりました", "好的，收到了", null);
        reply(replies, "売り切れがあります", null, () -> {
            pick = SOLD_OUT;
            answer.setText("売り切れの料理を押してください\n请店员点一下卖完的菜");
            answer.setTextColor(ui.alarm());
            scroll.smoothScrollTo(0, 0);
        });
        all.addView(replies);
        replies = ui.rowLayout();
        reply(replies, "少々お待ちください", "请稍等", null);
        reply(replies, "先にお会計です", "请先付款", null);
        all.addView(replies);

        allergy = ui.rowLayout();
        reply(allergy, "入っている料理があります", null, () -> {
            pick = ALLERGEN;
            answer.setText("アレルギーの食材が入っている料理を押してください\n请店员点一下含有过敏食材的菜");
            answer.setTextColor(ui.alarm());
            scroll.smoothScrollTo(0, 0);
        });
        reply(allergy, "入っていません", "这些菜里没有你过敏的东西", null);
        all.addView(allergy);

        // for the owner
        TextView more = ui.sectionHeader("顺便说一句");
        all.addView(more);
        wishes = ui.column();
        all.addView(wishes);
        paintWishes();

        LinearLayout buttons = ui.rowLayout();
        buttons.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(16));
        Button back = ui.mediumButton("再加菜", v -> finish());
        Button read = ui.filledButton("读给店员听", v -> say(Order.CURRENT.spoken(), "jpn"));
        buttons.addView(back, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f);
        rp.setMarginStart(ui.dp(12));
        buttons.addView(read, rp);
        root.addView(buttons);
        setContentView(root);
        paint();
        tts = new TTS(this, new TTS.InitListener() {
            @Override public void onInit() { ready = true; }
            @Override public void onError(int reason) { }
        });
    }

    // ---------- kept on the phone, since Android may end the app while other photographs are taken ----------

    static void restore(Context c) {
        if (Order.CURRENT.lines.isEmpty() && Order.CURRENT.requests.isEmpty()) Order.CURRENT.unpack(c.getSharedPreferences("tabitalk_order", MODE_PRIVATE).getString("order", ""));
        Order.CURRENT.freshen(System.currentTimeMillis());
    }

    static void keep(Context c) { c.getSharedPreferences("tabitalk_order", MODE_PRIVATE).edit().putString("order", Order.CURRENT.pack()).apply(); }

    private void paint() {
        keep(this);
        paper.removeAllViews();
        for (Order.Line l : Order.CURRENT.lines) {
            if (paper.getChildCount() > 0) line();
            paper.addView(row(l));
        }
        for (String[] r : Order.CURRENT.requests) {
            if (paper.getChildCount() > 0) line();
            LinearLayout box = ui.column();
            box.setPadding(0, ui.dp(10), 0, ui.dp(10));
            box.addView(ui.text(r[1], 22, true));
            box.addView(ui.text(r[0], 16, false));
            paper.addView(box);
        }
        if (paper.getChildCount() == 0) paper.addView(ui.text("还没有点菜。拍一张菜单，在下面的列表里点＋。", 18, false));
        allergy.setVisibility(Order.CURRENT.hasAllergy() ? View.VISIBLE : View.GONE);
        String total = Order.CURRENT.totalInChinese();
        sum.setText(total);
        sum.setVisibility(total.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void line() {
        View v = new View(this);
        v.setBackgroundColor(ui.separator);
        paper.addView(v, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2)));
    }

    private View row(Order.Line l) {
        LinearLayout row = ui.rowLayout();
        row.setPadding(0, ui.dp(10), 0, ui.dp(10));
        LinearLayout words = ui.column();
        TextView ja = ui.text(l.japanese, l.japanese.length() > 12 ? 24 : 28, true);
        ja.setTypeface(Typeface.DEFAULT_BOLD);
        words.addView(ja);
        String zh = l.chinese + (l.price > 0 ? "　" + Order.yen(l.price) : "　价格请看菜单") + (l.unsure ? "　字可能认错，请指着菜单点" : "");
        words.addView(ui.text(l.soldOut ? l.chinese + "　这个卖完了" : zh, 16, false));
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView n = ui.text(l.soldOut ? "売切" : Order.count(l.count), 28, true);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        n.setTextColor(l.soldOut ? ui.secondary : ui.alarm());
        n.setPadding(ui.dp(14), 0, 0, 0);
        row.addView(n);
        if (l.soldOut) { ja.setPaintFlags(ja.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG); ja.setTextColor(ui.secondary); }
        row.setClickable(true);
        row.setContentDescription(l.japanese + "，" + l.chinese + "，" + l.count + " 份");
        row.setOnClickListener(v -> touched(l));
        return row;
    }

    private void touched(Order.Line l) {
        if (pick == ALLERGEN) {
            pick = 0;
            answered(l.japanese + "に入っています", l.chinese + " 里有你过敏的东西，不要点这道");
            answer.setTextColor(ui.alarm());
            return;
        }
        if (pick == SOLD_OUT) {
            pick = 0;
            l.soldOut = true;
            answered(l.japanese + "は売り切れです", l.chinese + " 卖完了");
            paint();
            return;
        }
        ui.choose(this, l.chinese, l.soldOut ? new String[]{"还有，恢复这道菜", "去掉"} : new String[]{"加一份", "减一份", "去掉"}, which -> {
            if (l.soldOut && which == 0) l.soldOut = false;
            else Order.CURRENT.change(l.japanese, l.chinese, l.price, l.unsure, !l.soldOut && which == 0 ? 1 : !l.soldOut && which == 1 ? -1 : -l.count, System.currentTimeMillis());
            paint();
        });
    }

    // ---------- requests ----------

    private void paintWishes() {
        wishes.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i <= Order.REQUESTS.length; i++) {
            if (i % 3 == 0) { row = ui.rowLayout(); wishes.addView(row); }
            Button b;
            if (i == Order.REQUESTS.length) {
                b = ui.smallButton("过敏…");
                b.setOnClickListener(v -> {
                    String[] names = new String[Order.ALLERGIES.length];
                    for (int k = 0; k < names.length; k++) names[k] = Order.ALLERGIES[k][0];
                    ui.choose(this, "对什么过敏？", names, k -> toggle(new String[]{"对" + Order.ALLERGIES[k][0] + "过敏", Order.allergy(Order.ALLERGIES[k][1])}));
                });
            } else {
                final String[] r = Order.REQUESTS[i];
                b = ui.smallButton(r[0]);
                if (Order.CURRENT.has(r)) { b.setBackground(ui.pressable(ui.accentFill, 24)); b.setTextColor(ui.onAccent); }
                b.setOnClickListener(v -> toggle(r));
            }
            b.setPadding(ui.dp(4), ui.dp(6), ui.dp(4), ui.dp(6));
            b.setMaxLines(1);
            b.setMinWidth(0);
            b.setAutoSizeTextTypeUniformWithConfiguration(12, 17, 1, TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(50), 1f);
            lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
            row.addView(b, lp);
        }
        while (row != null && row.getChildCount() < 3) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
    }

    private void toggle(String[] request) {
        Order.CURRENT.toggle(request);
        paint();
        paintWishes();
    }

    // ---------- the staff ----------

    private void reply(LinearLayout row, String japanese, @Nullable String chinese, @Nullable Runnable instead) {
        Button b = ui.smallButton(japanese);
        b.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        b.setMaxLines(1);
        b.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        b.setOnClickListener(v -> { if (instead != null) instead.run(); else { pick = 0; answered(japanese, chinese); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(52), 1f);
        lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        row.addView(b, lp);
    }

    private void answered(String japanese, String chinese) {
        answer.setText("店员回答：" + chinese);
        answer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        answer.setTextColor(ui.accent);
        say(chinese, "zho");
        final String ja = Order.CURRENT.japanese() + "\n→ " + japanese, zh = Order.CURRENT.chinese() + "\n→ " + chinese;
        new Thread(() -> History.add(getApplicationContext(), "点菜", ja, zh), "tabitalk-history").start();
    }

    private void ask() {
        if (Order.CURRENT.lines.isEmpty() && Order.CURRENT.requests.isEmpty()) return;
        ui.ask(this, "清空点菜单？", "已经选的菜和要求都会去掉。", "清空", () -> { Order.CURRENT.clear(); keep(this); finish(); }, "不清空", null);
    }

    private void say(String text, String lang) {
        if (tts == null || !ready || text.isEmpty()) return;
        if (tts.setLanguage(new CustomLocale(this, lang), this) < TextToSpeech.LANG_AVAILABLE) {
            if ("jpn".equals(lang)) Toast.makeText(this, "手机读不了日语：请到“离线准备”下载日语朗读语音", Toast.LENGTH_LONG).show();
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "order");
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tts != null) tts.shutdown();
    }
}
