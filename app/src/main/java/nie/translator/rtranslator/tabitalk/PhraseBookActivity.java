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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.setPadding(ui.dp(12), ui.dp(16), ui.dp(12), ui.dp(8));
        root.addView(ui.text("常用语", 30, true));
        root.addView(ui.text("点一句，给日本人看大字，同时读出日语。", 18, false));

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < PhraseBook.GROUPS.length; i++) {
            final int gi = i;
            Button b = ui.smallButton(PhraseBook.GROUPS[i].name);
            b.setOnClickListener(v -> { group = gi; showGroup(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, ui.dp(8), ui.dp(8), ui.dp(8));
            chips.addView(b, lp);
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.addView(chips);
        root.addView(hs);

        list = ui.column();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        showGroup();
    }

    private void showGroup() {
        list.removeAllViews();
        PhraseBook.Group g = PhraseBook.GROUPS[group];
        list.addView(ui.text(g.name, 22, true));
        for (PhraseBook.Phrase p : g.phrases) {
            LinearLayout card = ui.column();
            card.setBackgroundColor(ui.card);
            card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
            card.addView(ui.text(p.chinese, 24, true));
            card.addView(ui.text(p.japanese, 20, false));
            card.setClickable(true);
            card.setOnClickListener(v -> {
                Intent i = new Intent(this, PhraseShowActivity.class);
                i.putExtra("zh", p.chinese);
                i.putExtra("ja", p.japanese);
                i.putExtra("kana", p.kana);
                startActivity(i);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(8);
            list.addView(card, lp);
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
            ja = getIntent().getStringExtra("ja");
            LinearLayout root = ui.column();
            root.setGravity(Gravity.CENTER);
            root.setBackgroundColor(ui.background);
            root.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20));
            TextView big = new TextView(this);
            big.setText(ja);
            big.setTextSize(TypedValue.COMPLEX_UNIT_SP, 46);
            big.setTypeface(Typeface.DEFAULT_BOLD);
            big.setTextColor(ui.foreground);
            big.setGravity(Gravity.CENTER);
            root.addView(big);
            TextView kana = ui.text(getIntent().getStringExtra("kana"), 24, false);
            kana.setGravity(Gravity.CENTER);
            kana.setPadding(0, ui.dp(16), 0, ui.dp(8));
            root.addView(kana);
            TextView zh = ui.text("中文：" + getIntent().getStringExtra("zh"), 22, false);
            zh.setGravity(Gravity.CENTER);
            root.addView(zh);
            Button again = ui.mediumButton("🔊 再读一遍", v -> speak());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(32);
            root.addView(again, lp);
            Button close = ui.mediumButton("关闭", v -> finish());
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(lp);
            cp.topMargin = ui.dp(12);
            root.addView(close, cp);
            setContentView(root);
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
