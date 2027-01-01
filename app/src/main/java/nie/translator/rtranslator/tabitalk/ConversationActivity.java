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

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;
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

import com.konovalov.vad.silero.VadSilero;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;

/**
 * 对话: one phone lying between two people. The other person's half is upside down and 藍, mine is paper, so both see at
 * once which half is theirs. Tap the microphone, speak, and it stops by itself; the translation appears word by word
 * and is read aloud. Recognition starts at the first pause, before it is certain that the speaker has finished.
 */
public class ConversationActivity extends Activity {
    private static final String TAG = "TabiTalkConv";
    private static final int REQUEST_MIC = 81;
    static final int RATE = 16000, FRAME = 512;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-conv"));
    private TabiUi ui;
    private Side zhSide, jaSide;
    private TextView status;
    private TextView speakToggle;
    private boolean autoSpeak = true;
    @Nullable private TTS tts;
    private boolean ttsReady;
    private volatile boolean recording;
    private volatile boolean stopRequested;
    @Nullable private Side recordingSide;
    private String lastJapaneseSaid = null;   // last translation into Japanese, for 「再说一遍」
    private String lastChineseSaid = null;
    private final Turns said = new Turns(android.os.SystemClock::elapsedRealtime);   // what the next sentence may refer to

    /** One person's half of the screen. */
    final class Side {
        final String lang;          // "zho" or "jpn"
        final boolean blue;         // white on 藍 instead of ink on paper
        final LinearLayout log;
        final ScrollView scroll;
        MicButton mic;
        TextView micText;
        final String micLabel;
        @Nullable private TextView latest;      // the translation in the largest type
        @Nullable private View latestActions;

        Side(String lang, boolean blue, LinearLayout log, ScrollView scroll, String micLabel) {
            this.lang = lang; this.blue = blue; this.log = log; this.scroll = scroll; this.micLabel = micLabel;
        }

        int ink() { return blue ? Color.WHITE : ui.foreground; }
        int soft() { return blue ? Color.argb(205, 255, 255, 255) : ui.secondary; }

        /** What this person said themselves, small: to check that they were heard right. Notes about it can be added below. */
        LinearLayout addOwn(String text) {
            quieten();
            LinearLayout box = ui.column();
            TextView t = ui.text(text, 18, false);
            t.setTextColor(soft());
            t.setPadding(0, ui.dp(8), 0, 0);
            box.addView(t);
            put(box);
            return box;
        }

        void note(LinearLayout own, String text, boolean alarm) {
            TextView t = ui.text(text, 16, alarm);
            t.setTextColor(alarm ? ui.alarm() : soft());
            t.setPadding(0, ui.dp(2), 0, 0);
            own.addView(t);
            down();
        }

        /** Takes a sentence off the screen again: its speaker went on, or corrected it. */
        void remove(@Nullable View v) {
            if (v == null) return;
            log.removeView(v);
            if (v == latest) latest = null;
        }

        void removeActions() { if (latestActions != null) { log.removeView(latestActions); latestActions = null; } }

        /** What the other person said, in this person's language, large. Later calls with the same view update it. */
        TextView addTranslation(String text) {
            quieten();
            TextView t = ui.text(text, 30, true);
            t.setTextColor(ink());
            t.setTextIsSelectable(true);
            t.setPadding(0, ui.dp(8), 0, 0);
            latest = t;
            put(t);
            return t;
        }

        /** The finished translation gets its speaker button. */
        void finish(TextView t, String text) {
            t.setText(text);
            t.setAlpha(1f);
            String spoken = text.startsWith("对方说：") ? text.substring(4) : text;
            LinearLayout row = ui.rowLayout();
            row.setPadding(0, ui.dp(8), 0, ui.dp(4));
            row.addView(chip(nie.translator.rtranslator.R.drawable.tt_volume_2, "jpn".equals(lang) ? "もう一度読む" : "再读一遍", v -> say(spoken, lang)));
            if (!"jpn".equals(lang)) {
                latestActions = row;
                put(row);
                return;
            }
            // the other person can answer with one touch instead of speaking
            for (PhraseBook.Phrase a : PhraseBook.ANSWERS) {
                View b = chip(0, a.japanese, v -> answer(a));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMarginStart(ui.dp(8));
                row.addView(b, lp);
            }
            android.widget.HorizontalScrollView wide = new android.widget.HorizontalScrollView(ConversationActivity.this);
            wide.setHorizontalScrollBarEnabled(false);
            wide.addView(row);
            latestActions = wide;
            put(wide);
        }

        /** Mine only: shows my sentence in Japanese full screen and upright, for handing the phone over. */
        void offerBig(String japanese, String chinese) {
            LinearLayout row = ui.rowLayout();
            row.setPadding(0, ui.dp(8), 0, ui.dp(4));
            row.addView(chip(nie.translator.rtranslator.R.drawable.tt_zoom_in, "给对方看大字", v -> {
                Intent i = new Intent(ConversationActivity.this, PhraseBookActivity.PhraseShowActivity.class);
                i.putExtra("ja", japanese);
                i.putExtra("zh", chinese);
                startActivity(i);
            }));
            latestActions = row;
            put(row);
        }

        View chip(int icon, String label, View.OnClickListener l) {
            LinearLayout b = ui.rowLayout();
            b.setBackground(ui.pressable(blue ? Color.argb(40, 255, 255, 255) : ui.accentSoft, 24));
            b.setPadding(ui.dp(14), 0, ui.dp(16), 0);
            b.setMinimumHeight(ui.dp(48));
            int c = blue ? Color.WHITE : ui.accent;
            if (icon != 0) b.addView(ui.icon(icon, c, 20));
            TextView t = ui.text(label, 16, false);
            t.setTextColor(c);
            t.setPadding(icon != 0 ? ui.dp(8) : 0, 0, 0, 0);
            b.addView(t);
            b.setOnClickListener(l);
            return b;
        }

        /** The sentence before steps back when a new one comes. */
        private void quieten() {
            if (latest != null) {
                latest.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
                latest.setTextColor(soft());
                latest.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                latest = null;
            }
            if (latestActions != null) { log.removeView(latestActions); latestActions = null; }
        }

        private void put(View v) {
            log.addView(v);
            while (log.getChildCount() > 40) log.removeViewAt(0);
            down();
        }

        void down() { scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ModelRegistry.focus(this, ModelRegistry.Screen.CONVERSATION);
        SherpaAsr.japanese(this).preload();
        SherpaAsr.chinese(this).preload();
        new Thread(() -> {
            try { HeardChinese.load(getAssets().open("heard/pinyin.tsv"), getAssets().open("heard/words_zh.tsv")); }
            catch (java.io.IOException e) { Log.e(TAG, "word sounds", e); }
        }, "tabitalk-words").start();
        ui = new TabiUi(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui.applyWindow(this);
        getWindow().setStatusBarColor(ui.accentFill);
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);

        // top half, upside down, for the Japanese speaker
        LinearLayout top = half("jpn", true, "日本語で話す", "もう一度\nお願いします", v -> askRepeat(), "もう一度\n再生", v -> replayChinese());
        top.setRotation(180f);
        root.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // between them one line: leave, what is happening, read aloud or not
        LinearLayout middle = ui.rowLayout();
        middle.setBackgroundColor(ui.card);
        middle.setPadding(ui.dp(6), ui.dp(4), ui.dp(12), ui.dp(4));
        middle.addView(ui.barIcon(nie.translator.rtranslator.R.drawable.tt_chevron_left, "返回", v -> finish()));
        status = ui.text("", 16, false);
        status.setTextColor(ui.foreground);
        status.setGravity(Gravity.CENTER);
        status.setMinHeight(ui.dp(48));
        boolean better = SherpaAsr.japanese(this).isInstalled() && SherpaAsr.chinese(this).isInstalled();
        status.setText(better ? "点自己这边的麦克风，说完会自动停" : "下载“语音识别（高精度）”后听得更准，点这里");
        if (!better) status.setOnClickListener(v -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        middle.addView(status, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        speakToggle = ui.text("朗读开", 16, false);
        speakToggle.setTextColor(ui.accent);
        speakToggle.setGravity(Gravity.CENTER);
        speakToggle.setMinHeight(ui.dp(48));
        speakToggle.setPadding(ui.dp(12), 0, ui.dp(8), 0);
        speakToggle.setOnClickListener(v -> {
            autoSpeak = !autoSpeak;
            speakToggle.setText(autoSpeak ? "朗读开" : "朗读关");
            speakToggle.setTextColor(autoSpeak ? ui.accent : ui.secondary);
            if (!autoSpeak && tts != null) tts.stop();
        });
        middle.addView(speakToggle);
        root.addView(middle);

        // bottom half for the Chinese speaker (me)
        LinearLayout bottom = half("zho", false, "我说中文", "再说一遍", v -> replayJapanese(), "请慢一点说", v -> askSlower());
        root.addView(bottom, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        tts = new TTS(this, new TTS.InitListener() {
            @Override public void onInit() { ttsReady = true; }
            @Override public void onError(int reason) { ttsReady = false; }
        });
        ((Global) getApplication()).ensureEngineStarted();
    }

    /** Builds a half: the conversation, then the microphone between two quick phrases. */
    private LinearLayout half(String lang, boolean blue, String micLabel, String left, View.OnClickListener onLeft, String right, View.OnClickListener onRight) {
        LinearLayout box = ui.column();
        if (blue) box.setBackgroundColor(ui.accentFill);
        box.setPadding(0, ui.dp(8), 0, ui.dp(6));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        LinearLayout log = ui.column();
        log.setGravity(Gravity.BOTTOM);
        log.setPadding(ui.dp(24), 0, ui.dp(24), ui.dp(4));
        scroll.addView(log);
        box.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        Side side = new Side(lang, blue, log, scroll, micLabel);

        LinearLayout row = ui.rowLayout();
        row.setPadding(ui.dp(16), 0, ui.dp(16), 0);
        row.addView(quick(side, left, onLeft), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout mid = ui.column();
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        side.mic = new MicButton(this, ui, blue ? Color.WHITE : ui.accentFill, blue ? ui.accentFill : Color.WHITE, micLabel);
        side.mic.setOnClickListener(v -> onMic(side));
        mid.addView(side.mic);
        side.micText = ui.text(micLabel, 18, true);
        side.micText.setTextColor(side.ink());
        side.micText.setGravity(Gravity.CENTER);
        side.micText.setOnClickListener(v -> onMic(side));
        side.micText.setTranslationY(-ui.dp(8));
        mid.addView(side.micText);
        row.addView(mid, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(quick(side, right, onRight), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(row);
        if ("zho".equals(lang)) zhSide = side; else jaSide = side;
        return box;
    }

    private View quick(Side side, String label, View.OnClickListener l) {
        TextView t = ui.text(label, 16, false);
        t.setTextColor(side.blue ? Color.WHITE : ui.accent);
        t.setGravity(Gravity.CENTER);
        t.setHeight(ui.dp(60));
        t.setMaxLines(2);
        t.setAutoSizeTextTypeUniformWithConfiguration(12, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        t.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
        t.setBackground(ui.pressable(side.blue ? Color.argb(34, 255, 255, 255) : ui.accentSoft, 18));
        t.setOnClickListener(l);
        return t;
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopRequested = true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopRequested = true;
        ttsReady = false;
        worker.shutdownNow();
        if (tts != null) tts.shutdown();
    }

    // ---------- quick buttons ----------

    private void replayJapanese() {
        if (lastJapaneseSaid == null) { Toast.makeText(this, "还没有可以重读的日语", Toast.LENGTH_SHORT).show(); return; }
        say(lastJapaneseSaid, "jpn");
    }

    private void replayChinese() {
        if (lastChineseSaid == null) return;
        say(lastChineseSaid, "zho");
    }

    private void askSlower() {
        String ja = "すみません、ゆっくり話してください。";
        jaSide.finish(jaSide.addTranslation(ja), ja);
        zhSide.addOwn("你说：请慢一点说");
        zhSide.offerBig(ja, "请慢一点说");
        said.add("请慢一点说。", ja);
        say(ja, "jpn");
    }

    private void askRepeat() {
        String zh = "对方说：请再说一遍。";
        zhSide.finish(zhSide.addTranslation(zh), zh);
        jaSide.addOwn("あなた：もう一度お願いします");
        say("请再说一遍。", "zho");
    }

    /** The other person touched an answer: my side shows and says it in Chinese. */
    private void answer(PhraseBook.Phrase a) {
        jaSide.addOwn("あなた：" + a.japanese);
        String zh = "对方说：" + a.chinese;
        zhSide.finish(zhSide.addTranslation(zh), zh);
        lastChineseSaid = a.chinese;
        said.add(a.chinese, a.japanese);
        say(a.chinese, "zho");
        new Thread(() -> History.add(this, "对话", a.japanese, a.chinese), "tabitalk-history").start();
    }

    private void say(String text, String lang) {
        stopTail = true;                           // the microphone must not hear the phone itself
        if (tts == null || !ttsReady) return;
        if (tts.setLanguage(new CustomLocale(this, lang), this) < TextToSpeech.LANG_AVAILABLE) {
            status.setText("jpn".equals(lang) ? "手机读不了日语：请到“离线准备”下载日语朗读语音。" : "手机读不了中文。");
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "conv" + System.nanoTime());
    }

    // ---------- speaking ----------

    private void onMic(Side side) {
        if (recording) {
            // second tap: finish now
            if (recordingSide == side) stopRequested = true;
            return;
        }
        if (microphoneOpen) {                      // still listening whether the last sentence goes on: that is over now
            nextSide = side;
            stopTail = true;
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.setText("需要麦克风权限：用来听你们说话并翻译，声音只在手机里处理。");
            pendingSide = side;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        startRecording(side);
    }

    private volatile boolean microphoneOpen, stopTail;
    @Nullable private Side nextSide;               // tapped while the microphone was still open
    @Nullable private Side pendingSide;
    @Nullable private volatile String micProblem;   // why the last recording could not start, in Chinese

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_MIC) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED && pendingSide != null) startRecording(pendingSide);
        else status.setText("没有麦克风权限，对话用不了。可以在手机“设置 → 应用 → 旅日通 → 权限”里打开麦克风。");
    }

    private void startRecording(final Side side) {
        if (tts != null) tts.stop();
        microphoneOpen = true;
        stopRequested = false;
        stopTail = false;
        nextSide = null;
        listening(side);
        getReady(side);
        new Thread(() -> {
            boolean heard = capture(side);
            main.post(() -> {
                microphoneOpen = false;
                if (!heard) {
                    rest(side);
                    status.setText(micProblem != null ? micProblem : "没听到说话。请靠近手机，再点一次按钮说。");
                } else if (recordingSide == side) rest(side);
                Side next = nextSide;
                nextSide = null;
                if (next != null && !isFinishing()) startRecording(next);
            });
        }, "tabitalk-conv-mic").start();
    }

    /** While the person speaks the model already reads everything their sentence will be preceded by. */
    private void getReady(Side side) {
        final String from = side.lang, to = "zho".equals(from) ? "jpn" : "zho";
        try {
            worker.execute(() -> {
                try {
                    if (waiting.get() == 0) new AppTranslator((Global) getApplication()).warm(from, to, said);
                } catch (Throwable t) {
                    Log.w(TAG, "warm", t);         // only the head start is lost
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException closed) { /* the screen was closed */ }
    }

    /** The microphone of one side shows that it is listening. */
    private void listening(Side side) {
        recording = true;
        recordingSide = side;
        side.mic.setBusy(false);
        side.mic.setListening(true);
        side.micText.setText("jpn".equals(side.lang) ? "聞いています" : "正在听");
        status.setText("jpn".equals(side.lang) ? "正在听日语，说完自动停" : "正在听，说完自动停");
    }

    private void rest(Side side) {
        recording = false;
        recordingSide = null;
        side.mic.setListening(false);
        side.micText.setText(side.micLabel);
    }

    /** The turn is over as far as anyone can tell: shows it. */
    private void confirm(Turn t) {
        rest(t.side);
        t.side.mic.setBusy(true);
        t.confirmed = true;
        t.confirmedAt = android.os.SystemClock.uptimeMillis();
        t.show();
    }

    /**
     * One utterance on its way to a translation. It may be started at a pause, before the speaker has certainly
     * finished; nothing of it is shown until it is {@link #confirmed}.
     */
    private final class Turn {
        final Side side;
        final float[] audio;                      // null when the sentence was typed
        final int voicedFrames;
        int voicedBefore;                         // in the part this turn goes on from
        final java.util.concurrent.atomic.AtomicInteger fate = new java.util.concurrent.atomic.AtomicInteger(OPEN);
        volatile boolean dropped;                 // the speaker went on: forget it
        // written by the worker, read on the main thread
        volatile String heard, soFar, result, problem, warning;
        // main thread only
        boolean confirmed, heardShown, finished;
        @Nullable TextView view;
        @Nullable LinearLayout own;
        long confirmedAt;
        final long stoppedAt = android.os.SystemClock.uptimeMillis();

        Turn(Side side, float[] audio, int voicedFrames) { this.side = side; this.audio = audio; this.voicedFrames = voicedFrames; }

        void later() { main.post(this::show); }

        /** Off the screen: its speaker went on, or corrected it. */
        void withdraw() {
            dropped = true;
            Side other = side == zhSide ? jaSide : zhSide;
            if (finished) { side.removeActions(); other.removeActions(); }
            if (finished && result != null) said.forget("zho".equals(side.lang) ? heard : result, "zho".equals(side.lang) ? result : heard);
            side.remove(own);
            other.remove(view);
        }

        private void readAloud() {
            if (dropped || isFinishing() || isDestroyed()) return;
            if (autoSpeak && !recording && fate.compareAndSet(OPEN, SPOKEN)) say(result, "zho".equals(side.lang) ? "jpn" : "zho");
        }

        /** Brings the screen up to date with what is known. */
        void show() {
            if (!confirmed || dropped || finished || isFinishing() || isDestroyed()) return;
            boolean fromChinese = "zho".equals(side.lang);
            if (problem != null) {
                finished = true;
                side.mic.setBusy(false);
                status.setText(problem);
                return;
            }
            if (heard == null) { status.setText("正在识别…"); return; }
            if (!heardShown) {
                heardShown = true;
                own = side.addOwn((fromChinese ? "你说：" : "あなた：") + heard + (fromChinese ? "  ✎" : ""));
                if (fromChinese) {
                    own.setContentDescription("你说：" + heard + "。点一下可以改字");
                    own.setOnClickListener(v -> correct(this));
                }
                status.setText("正在翻译…");
            }
            Side other = fromChinese ? jaSide : zhSide;
            String text = result != null ? result : soFar;
            if (text == null || text.isEmpty()) return;
            if (view == null) { view = other.addTranslation(text); view.setAlpha(0.72f); }
            else if (!text.contentEquals(view.getText())) { view.setText(text); other.down(); }
            if (result == null) return;
            finished = true;
            said.add(fromChinese ? heard : result, fromChinese ? result : heard);
            other.finish(view, result);
            if (warning != null && own != null) side.note(own, "注意：" + warning, true);
            side.mic.setBusy(false);
            long ms = android.os.SystemClock.uptimeMillis() - stoppedAt;
            status.setText(String.format(java.util.Locale.US, "完成（%.1f 秒）", ms / 1000.0));
            Timings.record("turn", ms);
            if (fromChinese) { lastJapaneseSaid = result; zhSide.offerBig(result, heard); } else lastChineseSaid = result;
            // don't read it aloud over a turn that has already started: the microphone would hear it
            // a sentence that does not sound finished is shown at once but read aloud only when nothing more has come
            long wait = audio == null || TurnTaker.finished(heard, side.lang) ? 0 : TurnTaker.GOES_ON_MS - (android.os.SystemClock.uptimeMillis() - confirmedAt);
            if (wait > 0) main.postDelayed(this::readAloud, wait); else readAloud();
            if (fromChinese) main.postDelayed(() -> lookBack(this), autoSpeak ? 900 : 0);
            final String h = heard, r = result;
            // not before it is certain that this was the whole sentence
            main.postDelayed(() -> { if (!dropped) new Thread(() -> History.add(getApplicationContext(), "对话", h, r), "tabitalk-history").start(); }, TurnTaker.GOES_ON_MS + 500);
        }
    }

    private static final int OPEN = 0, SPOKEN = 1, WITHDRAWN = 2;
    private final java.util.concurrent.atomic.AtomicInteger waiting = new java.util.concurrent.atomic.AtomicInteger();

    /** 「对方看到的意思」: the Japanese, back in Chinese, under my own sentence. Gives way to anything that is being said. */
    private void lookBack(final Turn t) {
        if (t.dropped || isFinishing() || isDestroyed()) return;
        try {
            worker.execute(() -> {
                try {
                    String back = new AppTranslator((Global) getApplication()).backToChinese(t.result, () -> !t.dropped && !recording && waiting.get() == 0);
                    if (back == null || back.trim().isEmpty() || back.contains("没把握")) return;
                    final String b = back.trim();
                    main.post(() -> {
                        if (t.dropped || t.own == null || isDestroyed()) return;
                        zhSide.note(t.own, "对方看到的意思：" + b, FactCheck.contradicts(t.heard, b));
                    });
                } catch (InterruptedException ignored) {
                } catch (Throwable e) {
                    Log.e(TAG, "back", e);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException closed) { /* the screen was closed */ }
    }

    /** My sentence was heard wrong: change the words and have it translated again, in place of the old one. */
    private void correct(final Turn old) {
        if (recording || old.heard == null) return;
        if (tts != null) tts.stop();
        ui.edit(this, "改成你要说的话", old.heard, "重新翻译", text -> {
            if (text.isEmpty() || text.equals(old.heard)) return;
            stopTail = true;
            old.withdraw();
            Turn t = new Turn(zhSide, null, 0);
            t.heard = text;
            t.fate.set(OPEN);
            if (submit(t, null)) confirm(t);
        });
    }

    private boolean submit(Turn t, @Nullable TurnTaker taker) {
        try {
            waiting.incrementAndGet();
            worker.execute(() -> { waiting.decrementAndGet(); process(t, taker); });
            return true;
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            return false;                          // the screen was closed meanwhile
        }
    }

    /**
     * Records one utterance: ends after a pause, a second tap, 25 s, or 8 s without any speech. Then listens on for a
     * moment: people think in the middle of a sentence, and what they add belongs to it. False when nothing was said.
     */
    private boolean capture(Side side) {
        micProblem = null;
        Global g = (Global) getApplication();
        VadSilero vad = g.getVad();
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 2 * 8));
        } catch (SecurityException e) {
            micProblem = "没有麦克风权限：请在手机“设置 → 应用 → 旅日通 → 权限”里打开麦克风。";
            return false;
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            micProblem = "麦克风被占用：请关掉“收听”或其他录音的应用。";
            return false;
        }
        boolean any = false;
        rec.startRecording();
        try {
            Turn before = null;
            TurnTaker[] taker = {null};
            while (true) {
                Turn t = listen(rec, vad, g, side, before, taker);
                if (t == null) break;
                any = true;
                final Turn done = t;
                main.post(() -> confirm(done));
                if (stopRequested) break;          // the owner ended it with a tap: nothing more comes
                if (t.audio.length > RATE * TurnTaker.LONGEST_MS / 1000 - 5 * RATE) break;   // steady noise never pauses: it must not keep the turn open for ever
                before = t;
            }
        } catch (Throwable t) {
            Log.e(TAG, "capture", t);
        } finally {
            try { rec.stop(); } catch (Throwable ignored) { }
            rec.release();
        }
        return any;
    }

    /**
     * One turn from the open microphone. With {@code before} it waits only {@link TurnTaker#GOES_ON_MS}, and only until
     * that turn is read aloud; the turn returned then holds both parts and takes the place of {@code before}.
     */
    @Nullable
    private Turn listen(AudioRecord rec, @Nullable VadSilero vad, Global g, Side side, @Nullable Turn before, TurnTaker[] last) {
        final Turn[] started = {null};             // begun at the last pause
        final TurnTaker[] self = {null};
        final boolean[] taken = {before == null};
        // Whisper is shared with other screens and slow: only the downloaded recognisers begin early
        final boolean early = !Asr.usesWhisper(g, side.lang);
        TurnTaker.Early e = new TurnTaker.Early() {
            @Override public void onPause(float[] piece, int voiced) {
                if (!early || !taken[0]) return;
                Turn t = turn(side, before, piece, voiced);
                if (submit(t, self[0])) started[0] = t;
            }
            @Override public void onResume() {
                if (started[0] != null) started[0].dropped = true;
                started[0] = null;
            }
        };
        TurnTaker taker = self[0] = before == null ? new TurnTaker(RATE, FRAME, e) : last[0].after(e);
        last[0] = taker;
        if (before != null) taker.segmenter.maxSegmentMs = TurnTaker.LONGEST_MS - before.audio.length / (RATE / 1000);
        short[] frame = new short[FRAME];
        long began = System.currentTimeMillis();
        float[] result = null;
        int k = 0;
        while (!stopRequested) {
            if (!taken[0] && (stopTail || k * FRAME * 1000 / RATE > TurnTaker.GOES_ON_MS && !taker.segmenter.isInSpeech())) return null;
            int n = 0;
            while (n < FRAME) {
                int r = rec.read(frame, n, FRAME - n);
                if (r <= 0) break;
                n += r;
            }
            if (n < FRAME) break;
            if (k++ % 2 == 0 && taken[0]) {
                final double loud = LoudnessGate.rms(frame);
                main.post(() -> side.mic.setLevel(loud));
            }
            boolean speech = vad != null && vad.isSpeech(frame);
            result = taker.offer(frame, speech);
            if (!taken[0] && taker.goesOn()) {
                if (!before.fate.compareAndSet(OPEN, WITHDRAWN)) return null;   // it is being read aloud already
                taken[0] = true;
                before.dropped = true;
                main.post(() -> { before.withdraw(); listening(side); });
            }
            if (result != null) break;
            if (before == null && !taker.segmenter.isInSpeech() && System.currentTimeMillis() - began > 8000) break;
        }
        if (!taken[0]) return null;
        if (result == null) result = taker.segmenter.flush();
        if (result == null && before != null) result = new float[0];             // taken over already: at least the first part
        if (result == null) { if (started[0] != null) started[0].dropped = true; return null; }
        int voiced = taker.segmenter.lastVoicedFrames;
        if (started[0] != null && !started[0].dropped && started[0].voicedFrames == voiced) return started[0];
        if (started[0] != null) started[0].dropped = true;
        Turn t = turn(side, before, result, voiced);
        return submit(t, null) ? t : null;
    }

    private Turn turn(Side side, @Nullable Turn before, float[] piece, int voiced) {
        Turn t = new Turn(side, before == null ? piece : TurnTaker.join(before.audio, piece), voiced);
        if (before != null) t.voicedBefore = before.voicedFrames + before.voicedBefore;
        return t;
    }

    /** Speech → text → translation, reported to the turn step by step. Runs on the worker. */
    private void process(Turn turn, @Nullable TurnTaker taker) {
        if (turn.dropped) return;
        Global g = (Global) getApplication();
        boolean fromChinese = "zho".equals(turn.side.lang);
        String from = turn.side.lang, to = fromChinese ? "jpn" : "zho";
        try {
            boolean typed = turn.audio == null;
            boolean whisper = !typed && Asr.usesWhisper(g, from);
            // only Whisper needs the app's engine to be loaded; the downloaded recognisers load themselves
            if (whisper && !Asr.waitReady(g, 30000)) {
                turn.problem = "语音识别模型还没加载好：请稍等一会儿再试。";
                turn.later();
                return;
            }
            turn.later();
            String heard = typed ? turn.heard : Asr.recognize(g, turn.audio, from);
            boolean noise = !typed && (heard == null || heard.isEmpty() || ListenEngine.isNoise(heard, whisper, (turn.voicedFrames + turn.voicedBefore) * FRAME * 1000 / RATE));
            if (fromChinese && !typed && !noise) heard = HeardChinese.fix(heard);
            if (taker != null) taker.heardAtPause(turn.voicedFrames, noise ? "" : heard, from);
            if (turn.dropped) return;
            if (noise) {
                turn.problem = "没听清，请再说一次。";
                turn.later();
                return;
            }
            turn.heard = heard;
            turn.later();
            AppTranslator tr = new AppTranslator(g);
            String out = tr.translate(heard, from, to, said, soFar -> {
                turn.soFar = soFar;
                turn.later();
                return !turn.dropped;
            });
            if (turn.dropped) return;
            if (out == null || out.trim().isEmpty()) turn.problem = "翻译失败了，请再说一次。";
            else {
                turn.warning = fromChinese ? tr.warningFor(heard) : null;
                turn.result = out.trim();
            }
            turn.later();
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            Log.e(TAG, "process", t);
            turn.problem = "出错了：" + t.getClass().getSimpleName() + "。请再试一次。";
            turn.later();
        }
    }
}
