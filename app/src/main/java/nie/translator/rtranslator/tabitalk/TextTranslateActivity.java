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
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.R;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;
import nie.translator.rtranslator.voice_translation.VoiceTranslationActivity;

/**
 * 文字翻译: type or paste, Chinese or Japanese, the app sees which. Under Japanese the owner reads what the other person
 * will understand, and is warned when a number or a no went missing.
 */
public class TextTranslateActivity extends Activity {
    static final String EXTRA_TEXT = "text";
    private static final String TAG = "TabiTalkText";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-text"));
    private TabiUi ui;
    private EditText input;
    private TextView direction, output, back, warning, state;
    private LinearLayout card, actions;
    private View big;
    private Button go;
    /** null: decided by the letters; otherwise what the owner chose with the arrow button. */
    @Nullable private Boolean toJapaneseChosen;
    private volatile int run;
    private String shown = "", shownSource = "";
    private boolean shownJapanese;
    @Nullable private TTS tts;
    private boolean ttsReady;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        ui.applyWindow(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.addView(ui.titleBar(this, "文字翻译", ui.barIcon(R.drawable.tt_languages, "其他语言", v -> otherLanguages())));

        LinearLayout page = ui.column();
        page.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24));

        LinearLayout box = ui.column();
        box.setBackground(ui.rounded(ui.card, TabiUi.R_CARD));
        box.setPadding(ui.dp(18), ui.dp(10), ui.dp(10), ui.dp(12));
        LinearLayout head = ui.rowLayout();
        direction = ui.text("", 17, true);
        direction.setTextColor(ui.accent);
        head.addView(direction, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(ui.barIcon(R.drawable.tt_refresh_cw, "换方向", v -> { toJapaneseChosen = !toJapanese(); showDirection(); }));
        head.addView(ui.barIcon(R.drawable.tt_x, "清空", v -> { toJapaneseChosen = null; input.setText(""); clearResult(); }));
        box.addView(head);
        input = new EditText(this);
        input.setBackground(null);
        input.setHint("输入中文或日文");
        input.setTextSize(22);
        input.setTextColor(ui.foreground);
        input.setHintTextColor(ui.secondary);
        input.setGravity(Gravity.TOP);
        input.setMinLines(3);
        input.setMaxLines(9);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setPadding(0, 0, ui.dp(8), ui.dp(8));
        box.addView(input);
        LinearLayout row = ui.rowLayout();
        row.addView(ui.mediumButton("粘贴", v -> paste()), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        go = ui.filledButton("翻译", v -> translate());
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.8f);
        gp.setMarginStart(ui.dp(10));
        row.addView(go, gp);
        row.setPadding(0, 0, ui.dp(8), 0);
        box.addView(row);
        page.addView(box);

        state = ui.text("", 16, false);
        state.setPadding(ui.dp(8), ui.dp(12), ui.dp(8), 0);
        page.addView(state);

        card = ui.column();
        card.setBackground(ui.rounded(ui.card, TabiUi.R_CARD));
        card.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
        output = ui.text("", 26, true);
        output.setTextColor(ui.foreground);
        output.setTextIsSelectable(true);
        card.addView(output);
        warning = ui.text("", 17, true);
        warning.setTextColor(ui.alarm());
        warning.setPadding(0, ui.dp(10), 0, 0);
        card.addView(warning);
        back = ui.text("", 17, false);
        back.setPadding(0, ui.dp(10), 0, 0);
        card.addView(back);
        actions = ui.rowLayout();
        actions.setPadding(0, ui.dp(14), 0, 0);
        actions.addView(action(R.drawable.tt_volume_2, "朗读", v -> say()));
        big = action(R.drawable.tt_zoom_in, "给对方看", v -> startActivity(new Intent(this, PhraseBookActivity.PhraseShowActivity.class).putExtra("ja", shown).putExtra("zh", shownSource)));
        actions.addView(big);
        actions.addView(action(R.drawable.tt_copy, "复制", v -> copy()));
        card.addView(actions);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.topMargin = ui.dp(12);
        page.addView(card, cp);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { showDirection(); }
        });
        showDirection();
        clearResult();
        tts = new TTS(this, new TTS.InitListener() {
            @Override public void onInit() { ttsReady = true; }
            @Override public void onError(int reason) { ttsReady = false; }
        });
        ((Global) getApplication()).ensureEngineStarted();
        String given = getIntent().getStringExtra(EXTRA_TEXT);
        if (given != null && savedInstanceState == null) { input.setText(given); translate(); }
    }

    private LinearLayout action(int icon, String label, View.OnClickListener l) {
        LinearLayout b = ui.rowLayout();
        b.setBackground(ui.pressable(ui.accentSoft, 24));
        b.setPadding(ui.dp(13), 0, ui.dp(15), 0);
        b.setMinimumHeight(ui.dp(48));
        b.addView(ui.icon(icon, ui.accent, 20));
        TextView t = ui.text(label, 16, false);
        t.setTextColor(ui.accent);
        t.setPadding(ui.dp(7), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(ui.dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    /** Kana means Japanese. Text in Chinese characters only (出口, 営業中) counts as Chinese unless it has Japanese-only ones. */
    static boolean looksJapanese(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'ぁ' && c <= 'ヺ' || c >= 'ｦ' && c <= 'ﾝ' || "込円駅図売広栄検薬営価気毎満済発駐両払関閉".indexOf(c) >= 0) return true;
        }
        return false;
    }

    private boolean toJapanese() { return toJapaneseChosen != null ? toJapaneseChosen : !looksJapanese(input.getText().toString()); }

    private void showDirection() { direction.setText(toJapanese() ? "中文 → 日语" : "日语 → 中文"); }

    private void clearResult() {
        run++;
        shown = "";
        card.setVisibility(View.GONE);
        state.setText("");
        go.setEnabled(true);
    }

    private void paste() {
        ClipboardManager c = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        ClipData d = c == null ? null : c.getPrimaryClip();
        CharSequence t = d == null || d.getItemCount() == 0 ? null : d.getItemAt(0).coerceToText(this);
        if (t == null || t.toString().trim().isEmpty()) { Toast.makeText(this, "剪贴板里没有文字", Toast.LENGTH_SHORT).show(); return; }
        toJapaneseChosen = null;
        input.setText(t.toString().trim());
        input.setSelection(input.length());
        translate();
    }

    private void translate() {
        final String text = input.getText().toString().trim();
        if (text.isEmpty()) return;
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(input.getWindowToken(), 0);
        if (tts != null) tts.stop();
        final int mine = ++run;
        final boolean ja = toJapanese();
        state.setText("正在翻译…");
        card.setVisibility(View.GONE);
        worker.execute(() -> {
            if (mine != run) return;
            try {
                AppTranslator tr = new AppTranslator((Global) getApplication());
                final String from = ja ? "zho" : "jpn", to = ja ? "jpn" : "zho";
                String out = tr.translate(text, from, to, soFar -> {
                    main.post(() -> { if (mine == run) partial(soFar); });
                    return mine == run;
                });
                if (mine != run) return;
                final String done = out == null ? "" : out.trim();
                final String wrong = ja ? AppTranslator.warningFor(text) : null;
                main.post(() -> { if (mine == run) finish(text, done, ja, wrong); });
                if (done.isEmpty()) return;
                History.add(getApplicationContext(), "文字翻译", text, done);
                if (!ja || done.length() > 200) return;
                String b = tr.backToChinese(done, () -> mine == run);
                if (b == null || b.trim().isEmpty() || b.contains("没把握")) return;
                final String meaning = b.trim();
                main.post(() -> {
                    if (mine != run) return;
                    back.setText("对方看到的意思：" + meaning);
                    back.setTextColor(FactCheck.contradicts(text, meaning) ? ui.alarm() : ui.secondary);
                    back.setVisibility(View.VISIBLE);
                });
            } catch (InterruptedException ignored) {
            } catch (Throwable e) {
                Log.e(TAG, "translate", e);
                main.post(() -> { if (mine == run) state.setText("翻译出错了，请再试一次。"); });
            }
        });
    }

    private void partial(String text) {
        if (text == null || text.trim().isEmpty()) return;
        card.setVisibility(View.VISIBLE);
        actions.setVisibility(View.GONE);
        warning.setVisibility(View.GONE);
        back.setVisibility(View.GONE);
        output.setAlpha(0.7f);
        output.setText(text);
    }

    private void finish(String source, String text, boolean ja, @Nullable String wrong) {
        if (text.isEmpty()) {
            card.setVisibility(View.GONE);
            state.setText("没有译出来：翻译模型可能还没下载好，请到“离线准备”看看。");
            return;
        }
        state.setText("");
        shown = text;
        shownSource = source;
        shownJapanese = ja;
        partial(text);
        output.setAlpha(1f);
        output.setText(text);
        actions.setVisibility(View.VISIBLE);
        big.setVisibility(ja ? View.VISIBLE : View.GONE);
        warning.setText(wrong == null ? "" : "注意：" + wrong);
        warning.setVisibility(wrong == null ? View.GONE : View.VISIBLE);
    }

    private void say() {
        if (tts == null || !ttsReady || shown.isEmpty()) return;
        String lang = shownJapanese ? "jpn" : "zho";
        if (tts.setLanguage(new CustomLocale(this, lang), this) < TextToSpeech.LANG_AVAILABLE) {
            Toast.makeText(this, shownJapanese ? "手机读不了日语：请到“离线准备”下载日语朗读语音" : "手机读不了中文", Toast.LENGTH_LONG).show();
            return;
        }
        tts.speak(shown, TextToSpeech.QUEUE_FLUSH, null, "text");
    }

    private void copy() {
        ClipboardManager c = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (c == null || shown.isEmpty()) return;
        c.setPrimaryClip(ClipData.newPlainText("translation", shown));
        Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
    }

    /** The upstream page still translates between all other languages of the model. */
    private void otherLanguages() {
        startActivity(new Intent(this, VoiceTranslationActivity.class).putExtra("start_mode", "text").putExtra("from_home", true));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        run++;
        worker.shutdownNow();
        if (tts != null) tts.shutdown();
    }
}
