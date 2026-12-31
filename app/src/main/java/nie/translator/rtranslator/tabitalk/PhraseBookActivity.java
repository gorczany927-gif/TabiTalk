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
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import nie.translator.rtranslator.R;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;

/** 常用语: find a phrase by typing or by group, tap it to show it full screen to a Japanese person and hear it. */
public class PhraseBookActivity extends Activity {
    private static final String PREFS = "tabitalk_phrases", KEY_RECENT = "recent";
    private static final int RECENT = 8;

    private TabiUi ui;
    private LinearLayout list;
    /** -1: what was used last. */
    private int group = 0;
    private LinearLayout chips;
    private EditText search;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        ui.applyWindow(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.addView(ui.titleBar(this, "常用语"));

        LinearLayout field = ui.rowLayout();
        field.setBackground(ui.rounded(ui.fill, 16));
        field.setPadding(ui.dp(14), 0, ui.dp(6), 0);
        field.addView(ui.icon(R.drawable.tt_search, ui.secondary, 22));
        search = new EditText(this);
        search.setHint("搜一句，比如：厕所、退税、过敏");
        search.setTextSize(18);
        search.setTextColor(ui.foreground);
        search.setHintTextColor(ui.secondary);
        search.setBackground(null);
        search.setSingleLine(true);
        search.setMinHeight(ui.dp(52));
        search.setPadding(ui.dp(10), 0, 0, 0);
        field.addView(search, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        View clear = ui.barIcon(R.drawable.tt_x, "清空", v -> search.setText(""));
        clear.setVisibility(View.GONE);
        field.addView(clear);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fp.setMargins(ui.dp(16), ui.dp(4), ui.dp(16), 0);
        root.addView(field, fp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                refresh();
            }
        });

        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        for (int i = -1; i < PhraseBook.GROUPS.length; i++) {
            final int gi = i;
            Button b = ui.smallButton(i < 0 ? "最近用过" : PhraseBook.GROUPS[i].name);
            b.setTag(i);
            b.setOnClickListener(v -> { group = gi; if (search.length() > 0) search.setText(""); else refresh(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(ui.dp(8));
            chips.addView(b, lp);
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(chips);
        root.addView(hs);

        list = ui.group();
        LinearLayout pad = ui.column();
        pad.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(24));
        pad.addView(list);
        scroll = new ScrollView(this);
        scroll.addView(pad);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        if (!recent().isEmpty()) group = -1;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private List<PhraseBook.Hit> recent() {
        List<PhraseBook.Hit> out = new ArrayList<>();
        for (String s : getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_RECENT, "").split("\n")) {
            int tab = s.indexOf('\t');
            PhraseBook.Phrase p = tab < 0 ? null : PhraseBook.byKey(s.substring(tab + 1));
            if (p == null) continue;
            int o = p.first;
            try { o = Integer.parseInt(s.substring(0, tab)); } catch (NumberFormatException ignored) { }
            out.add(new PhraseBook.Hit(p, p.slot == null ? 0 : Math.max(0, Math.min(o, p.slot.options.length - 1))));
        }
        return out;
    }

    /** Remembers what was shown to somebody, newest first. */
    static void used(Context c, PhraseBook.Phrase p, int option) {
        android.content.SharedPreferences prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        StringBuilder sb = new StringBuilder(option + "\t" + p.key());
        int n = 1;
        for (String s : prefs.getString(KEY_RECENT, "").split("\n")) if (s.contains("\t") && !s.endsWith("\t" + p.key()) && n++ < RECENT) sb.append('\n').append(s);
        prefs.edit().putString(KEY_RECENT, sb.toString()).apply();
    }

    private void refresh() {
        String q = search.getText().toString().trim();
        for (int i = 0; i < chips.getChildCount(); i++) {   // selected group: filled chip
            Button b = (Button) chips.getChildAt(i);
            boolean on = q.isEmpty() && (int) b.getTag() == group;
            b.setBackground(ui.pressable(on ? ui.accentFill : ui.fill, 20));
            b.setTextColor(on ? ui.onAccent : ui.foreground);
        }
        List<PhraseBook.Hit> hits;
        if (!q.isEmpty()) hits = PhraseBook.search(q);
        else if (group < 0) hits = recent();
        else {
            hits = new ArrayList<>();
            for (PhraseBook.Phrase p : PhraseBook.GROUPS[group].phrases) hits.add(new PhraseBook.Hit(p, -1));
        }
        list.removeAllViews();
        scroll.scrollTo(0, 0);
        if (hits.isEmpty()) {
            TextView t = ui.text(q.isEmpty() ? "还没有用过的句子。选一个分组，或在上面搜。" : "没有找到这一句。", 18, false);
            t.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
            list.addView(t);
            if (!q.isEmpty()) {
                Button b = ui.mediumButton("翻译“" + (q.length() > 12 ? q.substring(0, 12) + "…" : q) + "”", v -> startActivity(new Intent(this, TextTranslateActivity.class).putExtra(TextTranslateActivity.EXTRA_TEXT, q)));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(ui.dp(16), 0, ui.dp(16), ui.dp(16));
                list.addView(b, lp);
            }
        }
        for (PhraseBook.Hit h : hits) {
            if (list.getChildCount() > 0) {
                View line = new View(this);
                line.setBackgroundColor(ui.separator);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2));
                sp.setMarginStart(ui.dp(16));
                list.addView(line, sp);
            }
            final int option = h.option < 0 ? h.phrase.first : h.option;
            LinearLayout card = ui.column();
            card.setBackground(ui.pressable(android.graphics.Color.TRANSPARENT, 0));
            card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            card.addView(ui.text(h.phrase.withBlank(option), 21, true));
            card.addView(ui.text(h.phrase.japanese(option), 18, false));
            card.setClickable(true);
            card.setOnClickListener(v -> {
                Intent i = new Intent(this, PhraseShowActivity.class);
                i.putExtra("key", h.phrase.key());
                i.putExtra("option", option);
                startActivity(i);
            });
            list.addView(card);
        }
    }

    /**
     * Full screen: big Japanese for the other person, kana and Chinese below, read aloud on open. The blank of a phrase is
     * changed with the row of choices; the other person answers with the buttons at the bottom.
     */
    public static class PhraseShowActivity extends Activity {
        @Nullable private TTS tts;
        private boolean ready;
        private String ja;
        private TabiUi ui;
        private TextView big, kana, zh, answer;
        private LinearLayout choices;
        @Nullable private PhraseBook.Phrase phrase;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            ui = new TabiUi(this);
            ui.applyWindow(this);
            LinearLayout root = ui.column();
            root.setBackgroundColor(ui.background);
            root.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(20));

            LinearLayout middle = ui.column();
            middle.setGravity(Gravity.CENTER);
            big = new TextView(this);
            big.setTypeface(Typeface.DEFAULT_BOLD);
            big.setTextColor(ui.foreground);
            big.setGravity(Gravity.CENTER);
            middle.addView(big);
            kana = ui.text("", 22, false);
            kana.setGravity(Gravity.CENTER);
            kana.setPadding(0, ui.dp(12), 0, 0);
            middle.addView(kana);
            zh = ui.text("", 20, false);
            zh.setGravity(Gravity.CENTER);
            zh.setPadding(0, ui.dp(10), 0, 0);
            middle.addView(zh);
            root.addView(middle, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            phrase = PhraseBook.byKey(getIntent().getStringExtra("key"));
            if (phrase != null && phrase.slot != null) {
                choices = ui.rowLayout();
                for (int i = 0; i < phrase.slot.options.length; i++) {
                    final int k = i;
                    Button b = ui.smallButton(phrase.slot.options[i][0]);
                    b.setOnClickListener(v -> { show(k); speak(); });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.setMarginEnd(ui.dp(8));
                    choices.addView(b, lp);
                }
                HorizontalScrollView hs = new HorizontalScrollView(this);
                hs.setHorizontalScrollBarEnabled(false);
                hs.setPadding(0, ui.dp(16), 0, 0);
                hs.addView(choices);
                root.addView(hs);
                final int at = getIntent().getIntExtra("option", phrase.first);
                hs.post(() -> hs.scrollTo(Math.max(0, choices.getChildAt(Math.min(at, choices.getChildCount() - 1)).getLeft() - ui.dp(60)), 0));
            }

            LinearLayout reply = ui.group();
            reply.setPadding(ui.dp(10), ui.dp(12), ui.dp(10), ui.dp(10));
            answer = ui.text("こちらを押して答えられます（对方可以点按钮回答）", 16, false);
            answer.setGravity(Gravity.CENTER);
            answer.setPadding(0, 0, 0, ui.dp(8));
            reply.addView(answer);
            LinearLayout line = null;
            for (int i = 0; i < PhraseBook.ANSWERS.length; i++) {
                if (i % 2 == 0) { line = ui.rowLayout(); reply.addView(line); }
                final PhraseBook.Phrase a = PhraseBook.ANSWERS[i];
                Button b = ui.smallButton(a.japanese);
                b.setTextSize(17);
                b.setOnClickListener(v -> answered(a));
                b.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
                b.setMaxLines(1);
                b.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(50), 1f);
                lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
                line.addView(b, lp);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.topMargin = ui.dp(14);
            root.addView(reply, rp);

            LinearLayout buttons = ui.rowLayout();
            Button close = ui.mediumButton("关闭", v -> finish());
            Button again = ui.filledButton("再读一遍", v -> speak());
            buttons.addView(close, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.6f);
            ap.setMarginStart(ui.dp(12));
            buttons.addView(again, ap);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bp.topMargin = ui.dp(14);
            root.addView(buttons, bp);

            if (phrase != null) show(getIntent().getIntExtra("option", phrase.first));
            else show(getIntent().getStringExtra("ja"), getIntent().getStringExtra("kana"), getIntent().getStringExtra("zh"));

            ScrollView sv = new ScrollView(this);
            sv.setFillViewport(true);
            sv.setBackgroundColor(ui.background);
            sv.addView(root, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
            setContentView(sv);
            tts = new TTS(this, new TTS.InitListener() {
                @Override public void onInit() { ready = true; runOnUiThread(PhraseShowActivity.this::speak); }
                @Override public void onError(int reason) { }
            });
        }

        private void show(int option) {
            int k = phrase.slot == null ? 0 : Math.max(0, Math.min(option, phrase.slot.options.length - 1));
            show(phrase.japanese(k), phrase.kana(k), phrase.chinese(k));
            used(this, phrase, k);
            if (choices != null) for (int i = 0; i < choices.getChildCount(); i++) {
                Button b = (Button) choices.getChildAt(i);
                b.setBackground(ui.pressable(i == k ? ui.accentFill : ui.fill, 20));
                b.setTextColor(i == k ? ui.onAccent : ui.foreground);
            }
        }

        private void show(@Nullable String japanese, @Nullable String reading, @Nullable String chinese) {
            ja = japanese == null ? "" : japanese;
            big.setText(ja);
            big.setTextSize(TypedValue.COMPLEX_UNIT_SP, ja.length() > 40 ? 28 : ja.length() > 18 ? 36 : 44);
            boolean same = reading == null || reading.isEmpty() || reading.equals(ja);
            kana.setText(same ? "" : reading);
            kana.setVisibility(same ? View.GONE : View.VISIBLE);
            zh.setText(chinese == null || chinese.isEmpty() ? "" : "中文：" + chinese);
        }

        private void answered(PhraseBook.Phrase a) {
            answer.setText("对方回答：" + a.chinese);
            answer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
            answer.setTextColor(ui.accent);
            say(a.chinese, "zho");
            final String asked = zh.getText().toString().replaceFirst("^中文：", "");
            new Thread(() -> History.add(getApplicationContext(), "对方回答", a.japanese, (asked.isEmpty() ? "" : asked + " → ") + a.chinese), "tabitalk-history").start();
        }

        private void speak() { say(ja, "jpn"); }

        private void say(String text, String lang) {
            if (tts == null || !ready || text == null || text.isEmpty()) return;
            if (tts.setLanguage(new CustomLocale(this, lang), this) < TextToSpeech.LANG_AVAILABLE) {
                if ("jpn".equals(lang)) Toast.makeText(this, "手机读不了日语：请到“离线准备”下载日语朗读语音", Toast.LENGTH_LONG).show();
                return;
            }
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "phrase");
        }

        @Override
        protected void onDestroy() {
            super.onDestroy();
            if (tts != null) tts.shutdown();
        }
    }
}
