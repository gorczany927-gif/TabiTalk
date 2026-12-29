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
import nie.translator.rtranslator.voice_translation.VoiceTranslationActivity;

/**
 * 对话: one phone between two people. 「我说中文」 at the bottom, 「日本語で話す」 upside down at the
 * top so the Japanese speaker reads their half. Tap to speak, it stops by itself when you pause.
 * Uses the same engines as upstream's WalkieTalkie mode (Whisper, HY-MT, TTS) with a new layout.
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
    private Button autoSpeakButton;
    private boolean autoSpeak = true;
    @Nullable private TTS tts;
    private boolean ttsReady;
    private volatile boolean recording;
    private volatile boolean stopRequested;
    @Nullable private Side recordingSide;
    private String lastJapaneseSaid = null;   // last translation into Japanese, for 「再说一遍」
    private String lastChineseSaid = null;

    /** One person's half of the screen. */
    final class Side {
        final String lang;          // "zho" or "jpn"
        final LinearLayout log;
        final ScrollView scroll;
        final Button mic;
        final String micLabel;
        Side(String lang, LinearLayout log, ScrollView scroll, Button mic, String micLabel) {
            this.lang = lang; this.log = log; this.scroll = scroll; this.mic = mic; this.micLabel = micLabel;
        }
        void add(String text, boolean big) { add(text, big, null); }

        /** source: the Chinese the Japanese translation came from, so 「给对方看」 can show both. */
        void add(String text, boolean big, @androidx.annotation.Nullable String source) {
            TextView t = new TextView(ConversationActivity.this);
            t.setText(text);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, big ? 28 : 19);
            t.setTextColor(big ? ui.foreground : ui.secondary);
            if (big) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            t.setLineSpacing(0, 1.1f);
            t.setTextIsSelectable(true);
            if (big) {
                // translation: a message bubble with a speaker button to read it again
                LinearLayout bubble = new LinearLayout(ConversationActivity.this);
                bubble.setOrientation(LinearLayout.HORIZONTAL);
                bubble.setGravity(Gravity.CENTER_VERTICAL);
                bubble.setBackground(ui.rounded(ui.card, 18));
                bubble.setPadding(ui.dp(16), ui.dp(12), ui.dp(8), ui.dp(12));
                bubble.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                final String spoken = text.startsWith("对方说：") ? text.substring(4) : text;
                View speaker = ui.circleButton(nie.translator.rtranslator.R.drawable.tt_volume_2, ui.accent, 44,
                        "jpn".equals(lang) ? "もう一度読む" : "再读一遍", v -> say(spoken, lang));
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44));
                sp.setMarginStart(ui.dp(8));
                bubble.addView(speaker, sp);
                if ("jpn".equals(lang)) {
                    // 给对方看: the Japanese full screen and upright, read aloud, for showing the phone to staff
                    View show = ui.circleButton(nie.translator.rtranslator.R.drawable.tt_zoom_in, ui.accent, 44,
                            "给对方看（大字）", v -> {
                                android.content.Intent i = new android.content.Intent(ConversationActivity.this, PhraseBookActivity.PhraseShowActivity.class);
                                i.putExtra("ja", spoken);
                                i.putExtra("zh", source == null ? "" : source);
                                startActivity(i);
                            });
                    LinearLayout.LayoutParams shp = new LinearLayout.LayoutParams(sp);
                    bubble.addView(show, shp);
                }
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                bp.setMargins(0, ui.dp(4), 0, ui.dp(6));
                log.addView(bubble, bp);
            } else {
                t.setPadding(ui.dp(6), ui.dp(10), ui.dp(6), 0);
                log.addView(t);
            }
            while (log.getChildCount() > 30) log.removeViewAt(0);
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ModelRegistry.focus(this, ModelRegistry.Screen.CONVERSATION);
        SherpaAsr.japanese(this).preload();
        SherpaAsr.chinese(this).preload();
        ui = new TabiUi(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui.applyWindow(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);

        // top half, upside down, for the Japanese speaker
        LinearLayout top = half("jpn", "日本語で話す", "もう一度お願いします", v -> askRepeat());
        top.setRotation(180f);
        root.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // middle strip
        LinearLayout middle = new LinearLayout(this);
        middle.setOrientation(LinearLayout.HORIZONTAL);
        middle.setGravity(Gravity.CENTER_VERTICAL);
        middle.setBackground(ui.rounded(ui.card, 14));
        middle.setPadding(ui.dp(12), ui.dp(6), ui.dp(8), ui.dp(6));
        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        status.setTextColor(ui.foreground);
        status.setText(SherpaAsr.japanese(this).isInstalled() && SherpaAsr.chinese(this).isInstalled()
                ? "点下面的按钮说中文，或者请对方点上面的按钮说日语。"
                : "建议先到「离线准备」下载两个“语音识别（高精度）”，听错的字能少一半以上。");
        middle.addView(status, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        autoSpeakButton = ui.smallButton("自动朗读：开");
        autoSpeakButton.setOnClickListener(v -> {
            autoSpeak = !autoSpeak;
            autoSpeakButton.setText(autoSpeak ? "自动朗读：开" : "自动朗读：关");
        });
        middle.addView(autoSpeakButton);
        Button classic = ui.smallButton("原版");
        classic.setContentDescription("打开原版对讲机模式");
        classic.setOnClickListener(v -> {
            Intent i = new Intent(this, VoiceTranslationActivity.class);
            i.putExtra("start_mode", "walkieTalkie");
            i.putExtra("from_home", true);
            startActivity(i);
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cl.setMarginStart(ui.dp(6));
        middle.addView(classic, cl);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(ui.dp(12), ui.dp(2), ui.dp(12), ui.dp(2));
        root.addView(middle, mlp);

        // bottom half for the Chinese speaker (me)
        LinearLayout bottom = half("zho", "我说中文", null, null);
        root.addView(bottom, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        tts = new TTS(this, new TTS.InitListener() {
            @Override public void onInit() { ttsReady = true; }
            @Override public void onError(int reason) { ttsReady = false; }
        });
        ((Global) getApplication()).ensureEngineStarted();
    }

    /** Builds a half: conversation log, quick buttons and a big mic button. */
    private LinearLayout half(String lang, String micLabel, @Nullable String quickLabel, @Nullable View.OnClickListener quick) {
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(10));
        ScrollView scroll = new ScrollView(this);
        LinearLayout log = ui.column();
        scroll.addView(log);
        box.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        if ("zho".equals(lang)) {
            quickRow.addView(quickButton("再说一遍", v -> replayJapanese()));
            quickRow.addView(quickButton("请慢一点说", v -> askSlower()));
        } else if (quickLabel != null) {
            quickRow.addView(quickButton(quickLabel, quick));
            quickRow.addView(quickButton("もう一度再生", v -> replayChinese()));
        }
        box.addView(quickRow);

        Button mic = ui.filledButton(micLabel, null);
        mic.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        mic.setBackground(ui.pressable("zho".equals(lang) ? ui.accent : ui.green, 30));
        android.graphics.drawable.Drawable micIcon = getDrawable(nie.translator.rtranslator.R.drawable.tt_mic).mutate();
        micIcon.setTint(ui.onAccent);
        micIcon.setBounds(0, 0, ui.dp(30), ui.dp(30));
        mic.setCompoundDrawablesRelative(micIcon, null, null, null);
        mic.setCompoundDrawablePadding(ui.dp(10));
        mic.setPadding(ui.dp(24), 0, ui.dp(24), 0);
        mic.setMinHeight(ui.dp(84));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mp.topMargin = ui.dp(6);
        box.addView(mic, mp);
        Side side = new Side(lang, log, scroll, mic, micLabel);
        mic.setOnClickListener(v -> onMic(side));
        if ("zho".equals(lang)) zhSide = side; else jaSide = side;
        return box;
    }

    private Button quickButton(String label, View.OnClickListener l) {
        Button b = ui.smallButton(label);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(ui.dp(3), ui.dp(4), ui.dp(3), 0);
        b.setLayoutParams(lp);
        return b;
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
        jaSide.add(ja, true, "请慢一点说");
        zhSide.add("你说：请慢一点说", false);
        say(ja, "jpn");
    }

    private void askRepeat() {
        String zh = "对方说：请再说一遍。";
        zhSide.add(zh, true);
        jaSide.add("あなた：もう一度お願いします", false);
        say("请再说一遍。", "zho");
    }

    private void say(String text, String lang) {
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
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.setText("需要麦克风权限：用来听你们说话并翻译，声音只在手机里处理。");
            pendingSide = side;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        startRecording(side);
    }

    @Nullable private Side pendingSide;
    private volatile int lastVoicedMs;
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
        recording = true;
        stopRequested = false;
        recordingSide = side;
        side.mic.setText("jpn".equals(side.lang) ? "聞いています…（もう一度押すと終了）" : "正在听…（说完自动停，或再点一下）");
        status.setText("jpn".equals(side.lang) ? "正在听日语…" : "正在听中文…");
        new Thread(() -> {
            float[] audio = capture();
            final int voicedMs = lastVoicedMs;
            main.post(() -> {
                recording = false;
                recordingSide = null;
                side.mic.setText(side.micLabel);
            });
            if (micProblem != null) {
                final String why = micProblem;
                main.post(() -> status.setText(why));
                return;
            }
            if (audio == null) {
                main.post(() -> status.setText("没听到说话。请靠近手机，再点一次按钮说。"));
                return;
            }
            if (isFinishing() || isDestroyed()) return;
            try {
                worker.execute(() -> process(side, audio, voicedMs));
            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                // the screen was closed meanwhile
            }
        }, "tabitalk-conv-mic").start();
    }

    /** Records one utterance: ends after a pause, a second tap, 25 s, or 8 s without any speech. */
    @Nullable
    private float[] capture() {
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
            return null;
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            micProblem = "麦克风被占用：请关掉“收听”或其他录音的应用。";
            return null;
        }
        VadSegmenter seg = new VadSegmenter(RATE, FRAME);
        seg.endSilenceMs = 1200;   // people pause to think mid-sentence; don't cut them off
        seg.preRollMs = 500;
        seg.minSpeechMs = 120;     // a short 「はい」 or 「えっ」 is a real answer here: the user pressed the button
        seg.maxSegmentMs = 25000;
        short[] frame = new short[FRAME];
        long started = System.currentTimeMillis();
        float[] result = null;
        rec.startRecording();
        try {
            while (!stopRequested) {
                int n = 0;
                while (n < FRAME) {
                    int r = rec.read(frame, n, FRAME - n);
                    if (r <= 0) break;
                    n += r;
                }
                if (n < FRAME) break;
                boolean speech = vad != null && vad.isSpeech(frame);
                result = seg.offer(frame, speech);
                if (result != null) break;
                if (!seg.isInSpeech() && System.currentTimeMillis() - started > 8000) break;
            }
            if (result == null) result = seg.flush();
            lastVoicedMs = seg.lastVoicedFrames * FRAME * 1000 / RATE;
        } catch (Throwable t) {
            Log.e(TAG, "capture", t);
        } finally {
            try { rec.stop(); } catch (Throwable ignored) { }
            rec.release();
        }
        return result;
    }

    /** Whisper → HY-MT → show on both halves → read the translation aloud. */
    private void process(Side side, float[] audio, int voicedMs) {
        Global g = (Global) getApplication();
        boolean fromChinese = "zho".equals(side.lang);
        String from = side.lang, to = fromChinese ? "jpn" : "zho";
        try {
            main.post(() -> status.setText("正在识别…"));
            boolean whisper = Asr.usesWhisper(g, from);
            // only Whisper needs the app's engine to be loaded; the downloaded recognisers load themselves
            if (whisper && !Asr.waitReady(g, 30000)) {
                main.post(() -> status.setText("语音识别模型还没加载好：请稍等一会儿再试。"));
                return;
            }
            long t0 = System.currentTimeMillis();
            String heard = Asr.recognize(g, audio, from);
            if (heard == null || heard.isEmpty() || ListenEngine.isNoise(heard, whisper, voicedMs)) {
                main.post(() -> status.setText("没听清，请再说一次。"));
                return;
            }
            main.post(() -> {
                Side me = fromChinese ? zhSide : jaSide;
                me.add((fromChinese ? "你说：" : "あなた：") + heard, false);
                status.setText("正在翻译…");
            });
            String out = new AppTranslator(g).translate(heard, from, to);
            long ms = System.currentTimeMillis() - t0;
            if (out == null || out.trim().isEmpty()) {
                main.post(() -> status.setText("翻译失败了，请再说一次。"));
                return;
            }
            final String translation = out.trim();
            main.post(() -> {
                Side other = fromChinese ? jaSide : zhSide;
                other.add(translation, true, fromChinese ? heard : null);
                status.setText(String.format(java.util.Locale.US, "完成（%.1f 秒）", ms / 1000.0));
                if (fromChinese) lastJapaneseSaid = translation; else lastChineseSaid = translation;
                // don't read it aloud over a turn that has already started: the microphone would hear it
                if (autoSpeak && !recording) say(translation, to);
            });
            History.add(this, "对话", heard, translation);
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            Log.e(TAG, "process", t);
            main.post(() -> status.setText("出错了：" + t.getClass().getSimpleName() + "。请再试一次。"));
        }
    }
}
