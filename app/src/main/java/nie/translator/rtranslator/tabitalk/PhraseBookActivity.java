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
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;

/** 常用语: pick a group, tap a phrase to show it full screen to a Japanese person and hear it. */
public class PhraseBookActivity extends Activity {
    private TabiUi ui;
    private LinearLayout list;
    private int group = 0;
    private LinearLayout chips;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        ui.applyWindow(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.addView(ui.backBar(this));
        LinearLayout head = ui.column();
        head.setPadding(ui.dp(20), 0, ui.dp(16), 0);
        head.addView(ui.largeTitle("常用语"));
        head.addView(ui.text("点一句，给日本人看大字，同时读出日语。", 18, false));
        root.addView(head);

        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        for (int i = 0; i < PhraseBook.GROUPS.length; i++) {
            final int gi = i;
            Button b = ui.smallButton(PhraseBook.GROUPS[i].name);
            b.setOnClickListener(v -> { group = gi; showGroup(); });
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
        ScrollView scroll = new ScrollView(this);
        scroll.addView(pad);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        showGroup();
    }

    private void showGroup() {
        list.removeAllViews();
        for (int i = 0; i < chips.getChildCount(); i++) {   // selected group: filled chip
            Button b = (Button) chips.getChildAt(i);
            boolean on = i == group;
            b.setBackground(ui.pressable(on ? ui.accentFill : ui.fill, 20));
            b.setTextColor(on ? ui.onAccent : ui.foreground);
        }
        PhraseBook.Group g = PhraseBook.GROUPS[group];
        for (PhraseBook.Phrase p : g.phrases) {
            if (list.getChildCount() > 0) {
                View line = new View(this);
                line.setBackgroundColor(ui.separator);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2));
                sp.setMarginStart(ui.dp(16));
                list.addView(line, sp);
            }
            LinearLayout card = ui.column();
            card.setBackground(ui.pressable(android.graphics.Color.TRANSPARENT, 0));
            card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
            card.addView(ui.text(p.chinese, 22, true));
            card.addView(ui.text(p.japanese, 19, false));
            card.setClickable(true);
            card.setOnClickListener(v -> {
                Intent i = new Intent(this, PhraseShowActivity.class);
                i.putExtra("zh", p.chinese);
                i.putExtra("ja", p.japanese);
                i.putExtra("kana", p.kana);
                startActivity(i);
            });
            list.addView(card);
        }
    }

    /** Full screen: big Japanese for the other person, kana and Chinese below, read aloud on open. */
    public static class PhraseShowActivity extends Activity {
        @Nullable private TTS tts;
        private boolean ready;
        private String ja;

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            TabiUi ui = new TabiUi(this);
            ui.applyWindow(this);
            ja = getIntent().getStringExtra("ja");
            LinearLayout root = ui.column();
            root.setGravity(Gravity.CENTER);
            root.setBackgroundColor(ui.background);
            root.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20));
            TextView big = new TextView(this);
            big.setText(ja);
            big.setTextSize(TypedValue.COMPLEX_UNIT_SP, ja != null && ja.length() > 40 ? 30 : ja != null && ja.length() > 18 ? 38 : 46);
            big.setTypeface(Typeface.DEFAULT_BOLD);
            big.setTextColor(ui.foreground);
            big.setGravity(Gravity.CENTER);
            root.addView(big);
            String k = getIntent().getStringExtra("kana");
            if (k != null && !k.isEmpty()) {
                TextView kana = ui.text(k, 24, false);
                kana.setGravity(Gravity.CENTER);
                kana.setPadding(0, ui.dp(16), 0, ui.dp(8));
                root.addView(kana);
            }
            String z = getIntent().getStringExtra("zh");
            if (z != null && !z.isEmpty()) {
                TextView zh = ui.text("中文：" + z, 22, false);
                zh.setGravity(Gravity.CENTER);
                zh.setPadding(0, ui.dp(12), 0, 0);
                root.addView(zh);
            }
            Button again = ui.filledButton("再读一遍", v -> speak());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(32);
            root.addView(again, lp);
            Button close = ui.mediumButton("关闭", v -> finish());
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(lp);
            cp.topMargin = ui.dp(12);
            root.addView(close, cp);
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.setFillViewport(true);
            sv.setBackgroundColor(ui.background);
            sv.addView(root, new android.widget.ScrollView.LayoutParams(android.widget.ScrollView.LayoutParams.MATCH_PARENT, android.widget.ScrollView.LayoutParams.MATCH_PARENT));
            setContentView(sv);
            tts = new TTS(this, new TTS.InitListener() {
                @Override public void onInit() { ready = true; runOnUiThread(PhraseShowActivity.this::speak); }
                @Override public void onError(int reason) { }
            });
        }

        private void speak() {
            if (tts == null || !ready) return;
            if (tts.setLanguage(new CustomLocale(this, "jpn"), this) < TextToSpeech.LANG_AVAILABLE) {
                Toast.makeText(this, "手机读不了日语：请到“离线准备”下载日语朗读语音", Toast.LENGTH_LONG).show();
                return;
            }
            tts.speak(ja, TextToSpeech.QUEUE_FLUSH, null, "phrase");
        }

        @Override
        protected void onDestroy() {
            super.onDestroy();
            if (tts != null) tts.shutdown();
        }
    }
}
