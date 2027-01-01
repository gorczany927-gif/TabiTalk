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
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.downloader.DownloadManager;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recorder;

import com.k2fsa.sherpa.onnx.GeneratedAudio;

/**
 * TabiTalk 一键自检: checks the phone and the offline models without network, times each step,
 * and produces a plain-text report the owner can copy and send to the developer.
 */
public class SelfCheckActivity extends Activity {
    static final String[] JA_SENTENCES = {
            "すみません、駅はどこですか？",
            "お会計をお願いします。",
            "これはいくらですか？",
            "トイレはどこですか？",
            "このバスは空港に行きますか？",
    };
    static final String[] ZH_SENTENCES = {
            "请问车站在哪里？",
            "我要结账。",
            "这个多少钱？",
            "我对花生过敏。",
            "可以刷卡吗？",
    };
    /** A correct translation contains one of these words (| separates choices), in the order of the sentences above. */
    static final String[] JA_EXPECT = {"车站", "结账|买单", "多少钱", "厕所|洗手间|卫生间", "机场"};
    static final String[] ZH_EXPECT = {"駅", "会計|勘定", "いくら", "ピーナッツ|落花生", "カード"};

    /** True if {@code out} contains one of the choices in {@code expect}. */
    static boolean matches(String out, String expect) {
        if (out == null) return false;
        for (String w : expect.split("\\|")) if (!w.isEmpty() && out.contains(w)) return true;
        return false;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView logView;
    private Button startButton;
    private Button copyButton;
    private volatile SelfCheckReport report;
    private static volatile boolean running = false;  // static: a rotation must not start a second run

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TabiUi ui = new TabiUi(this);
        LinearLayout root = ui.screen(this, "一键自检", true);
        TextView intro = ui.text("不用联网。会检查手机、模型、识字、翻译、语音识别和朗读，大约需要 1～3 分钟，请保持在这个页面。", 18, false);
        intro.setPadding(ui.dp(4), 0, ui.dp(4), 0);
        root.addView(intro);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, ui.dp(16), 0, ui.dp(12));
        startButton = ui.filledButton("开始自检", v -> start());
        copyButton = ui.mediumButton("复制报告", v -> copyReport());
        copyButton.setEnabled(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(ui.dp(6));
        buttons.addView(startButton, lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rp.setMarginStart(ui.dp(6));
        buttons.addView(copyButton, rp);
        root.addView(buttons);

        LinearLayout buttons2 = new LinearLayout(this);
        buttons2.setOrientation(LinearLayout.HORIZONTAL);
        buttons2.setPadding(0, 0, 0, ui.dp(12));
        deviceTestButton = ui.mediumButton("实机测试", v -> startDeviceTest());
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMarginEnd(ui.dp(6));
        buttons2.addView(deviceTestButton, lp2);
        LinearLayout.LayoutParams rp2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rp2.setMarginStart(ui.dp(6));
        buttons2.addView(ui.mediumButton("复制诊断报告", v -> copyDiagnostics()), rp2);
        root.addView(buttons2);
        TextView devIntro = ui.text("实机测试约 5 分钟：用内置的图片、句子和录音测这台手机，期间会用喇叭放几句日语并录音（只在手机里打分，不保存录音）。可以开飞行模式，手机平放在桌上，别动它。", 16, false);
        devIntro.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(8));
        root.addView(devIntro);

        LinearLayout box = ui.group();
        logView = ui.text("点“开始自检”。", 18, true);
        logView.setTextIsSelectable(true);
        logView.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        box.addView(logView);
        root.addView(box);
    }

    private Button deviceTestButton;
    private boolean deviceTestMode;
    private static final int REQUEST_MIC = 41;

    private void startDeviceTest() {
        if (running) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "测收音要用麦克风：录音只在手机里打分，不会保存", Toast.LENGTH_LONG).show();
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQUEST_MIC);
            return;
        }
        deviceTestMode = true;
        start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_MIC) {   // run either way; without the mic the loopback step is skipped
            deviceTestMode = true;
            start();
        }
    }

    private void copyDiagnostics() {
        new Thread(() -> {
            String text;
            try {
                text = DiagnosticReport.build(this);
            } catch (Throwable t) {
                text = "schema=tabitalk-diag-2\nerror=" + t.getClass().getSimpleName() + ": " + t.getMessage();
            }
            final String report = text;
            main.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("旅日通诊断报告", report));
                Toast.makeText(this, "诊断报告已复制（" + report.length() + " 字），可以粘贴给开发者", Toast.LENGTH_LONG).show();
            });
        }, "tabitalk-diag").start();
    }

    private void start() {
        if (running) return;
        running = true;
        startButton.setEnabled(false);
        copyButton.setEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        logView.setText("正在自检…\n");
        new Thread(this::runChecks, "tabitalk-selfcheck").start();
    }

    private void runChecks() {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        report = new SelfCheckReport((deviceTestMode ? "旅日通 实机测试报告 v" : "旅日通 自检报告 v") + versionName() + "  " + time);
        try {
            checkDevice();
            checkModels();
            checkTranslation();
            checkVoiceRoundTrips();
            checkOcr();
            checkTts();
            if (deviceTestMode) {
                boolean mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
                new DeviceTest(this, (Global) getApplication(), report, this::progress).run(mic);
            }
        } catch (Throwable t) {
            report.add("自检程序出错", SelfCheckReport.Status.FAIL, -1, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        show(report.toText() + "\n点“复制报告”，粘贴给开发者。");
        main.post(() -> {
            running = false;
            startButton.setEnabled(true);
            copyButton.setEnabled(true);
            deviceTestMode = false;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    private void show(String text) {
        main.post(() -> logView.setText(text));
    }

    private void progress(String status) {
        SelfCheckReport r = report;
        show((r != null ? r.toText() : "") + "\n" + status);
    }

    // ---- 1. device ----
    private void checkDevice() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long totalMb = mi.totalMem / 1_000_000L;
        long availMb = mi.availMem / 1_000_000L;
        report.add("手机", SelfCheckReport.Status.INFO, -1,
                Build.MANUFACTURER + " " + Build.MODEL + "，Android " + Build.VERSION.RELEASE + "（API " + Build.VERSION.SDK_INT + "），"
                        + (Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?"));
        report.add("内存", totalMb >= 5500 ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, -1,
                "共 " + totalMb + " MB，可用 " + availMb + " MB" + (mi.lowMemory ? "（内存不足，请关掉其他应用）" : ""));
        StatFs fs = new StatFs(getFilesDir().getAbsolutePath());
        long freeMb = fs.getAvailableBytes() / 1_000_000L;
        long usedMb = folderSize(getFilesDir()) / 1_000_000L;
        report.add("存储", freeMb >= 1000 ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, -1,
                "剩余 " + freeMb + " MB，旅日通已用 " + usedMb + " MB" + (freeMb < 1000 ? "（空间不够，请清理手机）" : ""));
        progress("正在检查模型…");
    }

    private static long folderSize(File file) {
        if (file == null || !file.exists()) return 0;
        if (file.isFile()) return file.length();
        long size = 0;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) size += folderSize(child);
        return size;
    }

    // ---- 2. models ----
    private void checkModels() {
        Global global = (Global) getApplication();
        DownloadManager dm = new DownloadManager(this);
        boolean whisper = dm.checkDownloadCompleted(global.getInitialDownloadInfo());
        report.add("语音识别模型（Whisper）", whisper ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, -1,
                whisper ? "已下载" + (global.isWhisperReducedRam() ? "（省内存模式）" : "") : "没有下载完：请重新打开应用按提示下载");
        boolean hy = dm.checkDownloadCompleted(global.getHyMtDownloadInfo());
        report.add("中日翻译模型", hy ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, -1,
                hy ? HyModel.usesNew(this) ? "已下载（新一代）" : "已下载（旧一代；离线准备里有更准更快的新一代）" : "没有下载：到首页 → 离线准备 下载");
        int mode = global.getTranslationMode();
        String modeName = mode == Translator.HY_MT ? "HY-MT" : mode == Translator.MOZILLA ? "Mozilla"
                : (mode == Translator.MADLAD || mode == Translator.MADLAD_CACHE) ? "Madlad" : ("模式 " + mode);
        report.add("当前翻译模型", mode == Translator.HY_MT ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.INFO, -1, modeName);
        boolean jaVoice = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE);
        report.add("日语朗读语音（离线）", jaVoice ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.INFO, -1,
                jaVoice ? "已安装" : "没有安装：手机自带日语语音时可以不装；否则请到首页 → 离线准备 下载");
        boolean jaAsr = ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_ASR);
        report.add("日语语音识别（高精度）", jaAsr ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.INFO, -1,
                jaAsr ? "已安装，听日语用 ReazonSpeech" : "没有安装：听日语暂时用 Whisper；建议到首页 → 离线准备 下载，错字能少一半");
        String listen = ListenService.state.counters;
        if (listen != null && !listen.isEmpty()) report.add("上次收听的统计（不含说话内容）", SelfCheckReport.Status.INFO, -1, listen);
        boolean zhAsr = ModelCatalog.isInstalled(this, ModelCatalog.CHINESE_ASR);
        report.add("中文语音识别（高精度）", zhAsr ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.INFO, -1,
                zhAsr ? "已安装，听中文用 SenseVoice" : "没有安装：听中文暂时用 Whisper；建议到首页 → 离线准备 下载，错字少很多");
        progress("正在测试翻译…");
    }

    // ---- 3. translation ----
    private void checkTranslation() {
        Global global = (Global) getApplication();
        Translator translator = global.getTranslator();
        if (translator == null) {
            report.add("翻译", SelfCheckReport.Status.FAIL, -1, "翻译模型还没加载：请先从首页打开一次“对话”，再回来自检");
            return;
        }
        CustomLocale ja = new CustomLocale(this, "jpn");
        CustomLocale zh = new CustomLocale(this, "zho");
        for (int i = 0; i < JA_SENTENCES.length; i++) {
            translateOne(translator, JA_SENTENCES[i], ja, zh, "日→中 " + (i + 1), JA_EXPECT[i]);
        }
        for (int i = 0; i < ZH_SENTENCES.length; i++) {
            translateOne(translator, ZH_SENTENCES[i], zh, ja, "中→日 " + (i + 1), ZH_EXPECT[i]);
        }
    }

    private void translateOne(Translator translator, String text, CustomLocale from, CustomLocale to, String step) {
        translateOne(translator, text, from, to, step, null);
    }

    /** @param expect words a right answer contains (see {@link #matches}); null only checks that there is an answer */
    private void translateOne(Translator translator, String text, CustomLocale from, CustomLocale to, String step, @Nullable String expect) {
        progress("正在翻译：" + text);
        String fixed = new AppTranslator((Global) getApplication()).fixed(text, from.getCode(), to.getCode());
        if (fixed != null) {   // the app uses the fixed translation for this sentence, as 对话 and 收听 do
            boolean right = expect == null || matches(fixed, expect);
            report.add(step, right ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, 0,
                    text + " → " + fixed + "（常用句固定译文）" + (right ? "" : "（应该有“" + expect.replace("|", "”或“") + "”）"));
            return;
        }
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> result = new AtomicReference<>(null);
        final AtomicReference<String> error = new AtomicReference<>(null);
        long t0 = System.currentTimeMillis();
        try {
            if (translator.hasFastPath()) {
                String out = AppTranslator.fresh((Global) getApplication()).translate(text, from.getCode(), to.getCode());
                if (out == null) error.set("没有结果"); else result.set(out);
                done.countDown();
            } else translator.translateQueued(text, from, to, 1, Global.RTranslatorMode.WALKIE_TALKIE_MODE, new Translator.TranslateListener() {
                @Override
                public void onTranslatedText(String textToTranslate, String translatedText, @Nullable String[] synonyms, long resultID, boolean isFinal, ResultType resultType, CustomLocale inputLanguage, CustomLocale outputLanguage) {
                    if (isFinal) {
                        result.set(translatedText);
                        done.countDown();
                    }
                }

                @Override
                public void onFailure(int[] reasons, long value) {
                    StringBuilder sb = new StringBuilder("错误码");
                    if (reasons != null) for (int r : reasons) sb.append(' ').append(r);
                    error.set(sb.toString());
                    done.countDown();
                }
            });
            if (!done.await(90, TimeUnit.SECONDS)) {
                error.set("超过 90 秒没有结果");
            }
        } catch (Throwable t) {
            error.set(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        long ms = System.currentTimeMillis() - t0;
        String out = result.get();
        if (out != null && !out.trim().isEmpty()) {
            String detail = text + " → " + out.trim();
            boolean right = expect == null || matches(out, expect);
            if (!right) detail += "（应该有“" + expect.replace("|", "”或“") + "”）";
            report.add(step, right ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, ms, detail);
        } else {
            report.add(step, SelfCheckReport.Status.FAIL, ms, text + " → " + (error.get() != null ? error.get() : "没有译文"));
        }
    }

    // ---- 4. voice: read a sentence aloud → speech recognition → translation ----
    static final String JA_VOICE_TEXT = "すみません、駅はどこですか。";
    /** Background talkers for the noise test (not the sentence being recognised). */
    private static final String[] NOISE_TALK = {
            "いらっしゃいませ、何名様ですか。こちらのお席へどうぞ。",
            "次の電車は快速、東京行きです。黄色い線の内側までお下がりください。"};
    static final String ZH_VOICE_TEXT = "请问最近的地铁站在哪里？";

    @Nullable private TextToSpeech systemTts;

    /** Starts the system TTS once (on the main thread, as Android requires) and waits for it. */
    @Nullable
    private TextToSpeech systemTts() throws InterruptedException {
        if (systemTts != null) return systemTts;
        final CountDownLatch ready = new CountDownLatch(1);
        final int[] status = {TextToSpeech.ERROR};
        final AtomicReference<TextToSpeech> holder = new AtomicReference<>();
        main.post(() -> holder.set(new TextToSpeech(this, s -> {
            status[0] = s;
            ready.countDown();
        })));
        if (!ready.await(15, TimeUnit.SECONDS) || status[0] != TextToSpeech.SUCCESS) return null;
        systemTts = holder.get();
        return systemTts;
    }

    private boolean systemHasVoice(TextToSpeech tts, Locale locale) {
        return tts != null && tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE;
    }

    /** Synthesizes {@code text} with the system TTS into 16 kHz mono float samples, or null. */
    @Nullable
    private float[] systemSample(TextToSpeech tts, Locale locale, String text) throws Exception {
        if (!systemHasVoice(tts, locale)) return null;
        tts.setLanguage(locale);
        final File file = new File(getCacheDir(), "selfcheck_" + locale.getLanguage() + ".wav");
        final CountDownLatch done = new CountDownLatch(1);
        final String id = "sample_" + locale.getLanguage();
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) { }
            @Override public void onDone(String utteranceId) { done.countDown(); }
            @Override public void onError(String utteranceId) { done.countDown(); }
        });
        if (tts.synthesizeToFile(text, null, file, id) != TextToSpeech.SUCCESS) return null;
        done.await(20, TimeUnit.SECONDS);
        if (!file.isFile() || file.length() < 1000) return null;
        AudioUtil.Wav wav = AudioUtil.decodeWav(java.nio.file.Files.readAllBytes(file.toPath()));
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        return AudioUtil.resample(wav.samples, wav.sampleRate, Recorder.SAMPLE_RATE_CANDIDATES[0]);
    }

    private void checkVoiceRoundTrips() {
        progress("正在测试语音识别…");
        Global global = (Global) getApplication();
        Recognizer recognizer = global.getSpeechRecognizer();
        Translator translator = global.getTranslator();
        if (recognizer == null || translator == null) {
            report.add("语音识别", SelfCheckReport.Status.FAIL, -1, "语音模型还没加载：请先从首页打开一次“对话”，再回来自检");
            return;
        }
        CustomLocale ja = new CustomLocale(this, "jpn");
        CustomLocale zh = new CustomLocale(this, "zho");
        try {
            TextToSpeech tts = systemTts();
            // Japanese sample: system voice if the phone has one, otherwise the offline Japanese voice
            float[] jaSample = systemSample(tts, Locale.JAPAN, JA_VOICE_TEXT);
            String jaSource = "系统语音";
            if (jaSample == null && ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE)) {
                GeneratedAudio audio = JapaneseVoice.get(this).synthesize(JA_VOICE_TEXT);
                if (audio != null) {
                    jaSample = AudioUtil.resample(audio.getSamples(), audio.getSampleRate(), Recorder.SAMPLE_RATE_CANDIDATES[0]);
                    jaSource = "离线日语语音";
                }
            }
            if (jaSample == null) {
                report.add("语音 日→中", SelfCheckReport.Status.SKIP, -1, "没有日语语音可以生成测试录音：请先到 离线准备 下载日语朗读语音");
            } else {
                roundTrip(recognizer, translator, "语音 日→中（" + jaSource + "）", JA_VOICE_TEXT, jaSample, ja, zh);
            }
            float[] zhSample = systemSample(tts, Locale.SIMPLIFIED_CHINESE, ZH_VOICE_TEXT);
            if (jaSample != null) checkNoisy(recognizer, translator, tts, jaSample, zhSample, ja, zh);
            if (zhSample == null) {
                report.add("语音 中→日", SelfCheckReport.Status.SKIP, -1, "手机的中文语音不能生成测试录音");
            } else {
                roundTrip(recognizer, translator, "语音 中→日（系统语音）", ZH_VOICE_TEXT, zhSample, zh, ja);
            }
        } catch (Throwable t) {
            report.add("语音识别", SelfCheckReport.Status.FAIL, -1, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /**
     * The same Japanese sentence in a busy place: other people talking (two Japanese voices and, if the phone
     * can make one, a Chinese voice), background hum, and for the harder case a station hall's echo.
     */
    private void checkNoisy(Recognizer recognizer, Translator translator, TextToSpeech tts, float[] jaSample, @Nullable float[] zhSample,
                            CustomLocale ja, CustomLocale zh) throws Exception {
        progress("正在测试嘈杂环境识别…");
        int sr = Recorder.SAMPLE_RATE_CANDIDATES[0];
        java.util.List<float[]> talkers = new java.util.ArrayList<>();
        for (String other : NOISE_TALK) {
            float[] t = systemSample(tts, Locale.JAPAN, other);
            if (t == null && ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE)) {
                GeneratedAudio a = JapaneseVoice.get(this).synthesize(other);
                if (a != null) t = AudioUtil.resample(a.getSamples(), a.getSampleRate(), sr);
            }
            if (t != null) talkers.add(t);
        }
        if (zhSample != null) talkers.add(zhSample);
        if (talkers.isEmpty()) {
            report.add("嘈杂环境识别", SelfCheckReport.Status.SKIP, -1, "没有可用的语音来生成背景人声");
            return;
        }
        float[][] t = talkers.toArray(new float[0][]);
        roundTrip(recognizer, translator, "嘈杂环境：餐厅里有人说话（人声比背景大 8 dB）", JA_VOICE_TEXT,
                NoiseMixer.busyPlace(jaSample, t, sr, 8, 0, 7), ja, zh, false);
        roundTrip(recognizer, translator, "嘈杂环境：车站回声加人声（只大 3 dB，很难）", JA_VOICE_TEXT,
                NoiseMixer.busyPlace(jaSample, t, sr, 3, 0.5, 11), ja, zh, true);
    }

    /** Recognises {@code audio} (16 kHz) as {@code from}, compares with {@code expected}, then translates it. */
    private void roundTrip(Recognizer recognizer, Translator translator, String step, String expected, float[] audio, CustomLocale from, CustomLocale to) throws InterruptedException {
        roundTrip(recognizer, translator, step, expected, audio, from, to, false);
    }

    /** @param infoOnly report the accuracy without pass/fail (for the hardest noise test) */
    private void roundTrip(Recognizer recognizer, Translator translator, String step, String expected, float[] audio, CustomLocale from, CustomLocale to, boolean infoOnly) throws InterruptedException {
        progress("正在识别：" + expected);
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> heard = new AtomicReference<>(null);
        final AtomicReference<String> error = new AtomicReference<>(null);
        RecognizerListener listener = new RecognizerListener() {
            @Override
            public void onSpeechRecognizedResult(String text, CustomLocale language, double confidenceScore, boolean isFinal) {
                if (isFinal) {
                    heard.set(text);
                    done.countDown();
                }
            }

            @Override
            public void onError(int[] reasons, long value) {
                StringBuilder sb = new StringBuilder("错误码");
                if (reasons != null) for (int r : reasons) sb.append(' ').append(r);
                error.set(sb.toString());
                done.countDown();
            }
        };
        long t0 = System.currentTimeMillis();
        String fromCode = from.getLocale() != null ? from.getLocale().getLanguage() : null;
        SherpaAsr better = SherpaAsr.forLanguage(this, fromCode);
        if (better != null && better.isInstalled()) {
            String t = better.recognize(audio);
            if (t != null) heard.set(t); else error.set(better.engineName() + " 识别出错");
            step = step + "【" + better.engineName() + "】";
        } else {
            recognizer.addCallback(listener);
            try {
                recognizer.recognize(audio, 1, from);
                if (!done.await(60, TimeUnit.SECONDS)) error.set("超过 60 秒没有结果");
            } finally {
                recognizer.removeCallback(listener);
            }
            step = step + "【Whisper】";
        }
        long asrMs = System.currentTimeMillis() - t0;
        String text = heard.get();
        if (text == null || text.trim().isEmpty()) {
            report.add(step + " 识别", SelfCheckReport.Status.FAIL, asrMs, "没有听出内容" + (error.get() != null ? "（" + error.get() + "）" : ""));
            return;
        }
        double sim = AudioUtil.similarity(expected, text);
        SelfCheckReport.Status st = infoOnly ? SelfCheckReport.Status.INFO : (sim >= 0.6 ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL);
        report.add(step + " 识别", st, asrMs,
                "听到：" + text.trim() + "（准确度 " + Math.round(sim * 100) + "%）");
        translateOne(translator, text.trim(), from, to, step + " 翻译");
    }

    // ---- 4b. photo translation: OCR + translation on bundled sample images ----
    private void checkOcr() {
        progress("正在测试拍照识字…");
        OcrService ocr = OcrService.get(this);
        if (!ocr.isInstalled()) {
            report.add("拍照识字（OCR）", SelfCheckReport.Status.FAIL, -1, "还没下载拍照识字模型：请到首页 → 离线准备 下载");
            return;
        }
        try {
            long t0 = System.currentTimeMillis();
            ocr.engine();
            report.add("拍照识字模型加载", SelfCheckReport.Status.INFO, System.currentTimeMillis() - t0, "用时 " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Throwable t) {
            report.add("拍照识字模型加载", SelfCheckReport.Status.FAIL, -1, t.getClass().getSimpleName() + ": " + t.getMessage());
            return;
        }
        ocrSample("selfcheck/menu.png", "拍照识字：菜单", new String[]{"醤油ラーメン", "味噌ラーメン", "生ビール", "お会計"}, false);
        ocrSample("selfcheck/sign.png", "拍照识字：竖排招牌", new String[]{"営業時間", "本日休業"}, true);
        denseSample("selfcheck/dense_menu.jpg", "密集菜单（两栏、行距很紧）", new String[][]{
                {"唐揚げ定食", "炸鸡"}, {"生姜焼き定食", "姜汁烧|生姜烧"}, {"鯖の味噌煮定食", "青花鱼|鲭鱼"}, {"とんかつ定食", "猪排"},
                {"刺身定食", "生鱼片|刺身"}, {"かけうどん", "乌冬"}, {"きつねうどん", "油豆腐|豆皮"}, {"天ぷらそば", "天妇罗"},
                {"ざるそば", "荞麦"}, {"枝豆", "毛豆"}, {"冷奴", "豆腐"}, {"だし巻き玉子", "蛋卷|煎蛋"}, {"焼き鳥", "鸡肉串|烤鸡串"},
                {"ポテトフライ", "薯条"}, {"生ビール", "啤酒"}, {"ウーロン茶", "乌龙"}, {"日本酒", "清酒"}, {"ハイボール", "威士忌|嗨棒"}});
        denseSample("selfcheck/wood_boards.jpg", "竖排木牌菜单（一列一道菜）", new String[][]{
                {"まぐろ", "金枪鱼|鲔鱼"}, {"はまち", "鰤|油甘"}, {"たこ酢", "章鱼"}, {"しめ鯖", "青花鱼|鲭鱼"}, {"いか刺し", "鱿鱼|乌贼"},
                {"穴子天", "鳗"}, {"茶碗蒸し", "蒸蛋"}, {"赤だし", "味噌汤"}, {"冷奴", "豆腐"}, {"枝豆", "毛豆"}, {"焼き茄子", "茄子"},
                {"だし巻き", "蛋"}});
    }

    /**
     * A hard menu: every dish must be read, come out as its own block (merged dishes are what made real menus
     * translate badly), and be translated right: each item has the words a right translation contains.
     */
    private void denseSample(String asset, String step, String[][] items) {
        progress("正在测试" + step + "…");
        try {
            android.graphics.Bitmap bmp = OcrService.loadAsset(this, asset, PhotoTranslateActivity.MAX_SIDE);
            long t0 = System.currentTimeMillis();
            java.util.List<nie.translator.rtranslator.tabitalk.ocr.OcrLayout.Block> blocks =
                    nie.translator.rtranslator.tabitalk.ocr.OcrLayout.group(OcrService.get(this).recognizePhoto(bmp, null));
            long ocrMs = System.currentTimeMillis() - t0;
            java.util.List<PhotoOverlayView.Label> labels = new java.util.ArrayList<>();
            for (nie.translator.rtranslator.tabitalk.ocr.OcrLayout.Block b : blocks) labels.add(new PhotoOverlayView.Label(b.bounds(), b.vertical, b.text()));
            int read = 0, own = 0;
            StringBuilder missed = new StringBuilder();
            int[] blockOf = new int[items.length];
            for (int i = 0; i < items.length; i++) {
                String item = items[i][0];
                blockOf[i] = -1;
                for (int j = 0; j < blocks.size(); j++) {
                    String t = blocks.get(j).text().replace(" ", "");
                    if (t.contains(item)) {
                        if (blockOf[i] < 0) blockOf[i] = j;
                        if (t.length() <= item.length() + 3) { blockOf[i] = j; own++; break; }
                    }
                }
                if (blockOf[i] >= 0) read++; else missed.append(item).append(' ');
            }
            boolean ok = read >= items.length * 0.85 && own >= read * 0.9;
            report.add("拍照识字：" + step, ok ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, ocrMs,
                    "认出 " + read + "/" + items.length + "，单独成段 " + own + "/" + read
                            + (missed.length() > 0 ? "，没认出：" + missed.toString().trim() : ""));
            MenuEngine engine = OcrService.get(this).menuEngine((Global) getApplication());
            int calls0 = engine.modelCalls(), hits0 = engine.dictionaryHits();
            long t1 = System.currentTimeMillis();
            int blurry = PhotoTranslateActivity.translateBlocks((Global) getApplication(), blocks, labels, () -> { }, () -> false);
            long trMs = System.currentTimeMillis() - t1;
            int right = 0;
            StringBuilder wrong = new StringBuilder(), all = new StringBuilder();
            for (int i = 0; i < items.length; i++) {
                if (blockOf[i] < 0) continue;
                String tr = labels.get(blockOf[i]).translation;
                all.append(items[i][0]).append("→").append(tr).append("；");
                if (matches(tr, items[i][1])) right++; else wrong.append(items[i][0]).append("→").append(tr).append("；");
            }
            boolean trOk = right >= read * 0.9;
            report.add("拍照识字：" + step + " 翻译", trOk ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, trMs,
                    "译对 " + right + "/" + read + "，共 " + blocks.size() + " 段（查菜单词典 " + (engine.dictionaryHits() - hits0)
                            + " 段，模型翻译 " + (engine.modelCalls() - calls0) + " 段" + (blurry > 0 ? "，看不清 " + blurry + " 段" : "")
                            + "），总用时 " + (ocrMs + trMs) + " ms"
                            + (wrong.length() > 0 ? "。译错：" + wrong : "。") + " 全部：" + all);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            report.add("拍照识字：" + step, SelfCheckReport.Status.FAIL, -1, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private void ocrSample(String asset, String step, String[] expected, boolean verticalOrder) {
        try {
            android.graphics.Bitmap bmp = OcrService.loadAsset(this, asset, PhotoTranslateActivity.MAX_SIDE);
            nie.translator.rtranslator.tabitalk.ocr.OcrEngine.Timing timing = new nie.translator.rtranslator.tabitalk.ocr.OcrEngine.Timing();
            long t0 = System.currentTimeMillis();
            java.util.List<nie.translator.rtranslator.tabitalk.ocr.OcrEngine.Line> lines = OcrService.get(this).recognizePhoto(bmp, timing);
            java.util.List<nie.translator.rtranslator.tabitalk.ocr.OcrLayout.Block> blocks = nie.translator.rtranslator.tabitalk.ocr.OcrLayout.group(lines);
            long ocrMs = System.currentTimeMillis() - t0;
            StringBuilder all = new StringBuilder();
            for (nie.translator.rtranslator.tabitalk.ocr.OcrLayout.Block b : blocks) all.append(b.text()).append(" / ");
            int found = 0;
            for (String e : expected) if (all.indexOf(e) >= 0) found++;
            boolean orderOk = true;
            if (verticalOrder) orderOk = all.indexOf(expected[0]) >= 0 && all.indexOf(expected[0]) < all.indexOf(expected[1]);
            boolean ok = found == expected.length && orderOk;
            report.add(step + " 识字", ok ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, ocrMs,
                    "认出 " + found + "/" + expected.length + (verticalOrder ? (orderOk ? "，从右往左读对了" : "，竖排顺序不对") : "")
                            + "（检测 " + timing.detMs + " ms，识别 " + timing.recMs + " ms）：" + all);
            // translate everything like the photo screen does
            java.util.List<String> texts = new java.util.ArrayList<>();
            for (nie.translator.rtranslator.tabitalk.ocr.OcrLayout.Block b : blocks) texts.add(b.text());
            final StringBuilder out = new StringBuilder();
            final int[] failed = {0};
            long t1 = System.currentTimeMillis();
            PhotoTranslateActivity.batch((Global) getApplication()).translateAll(texts, "jpn", "zho", (index, original, translation, fromCache) -> {
                if (translation == null) failed[0]++;
                out.append(original).append("→").append(translation).append("；");
            });
            long trMs = System.currentTimeMillis() - t1;
            report.add(step + " 翻译", failed[0] == 0 ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, trMs,
                    "共 " + texts.size() + " 段，总用时 " + (ocrMs + trMs) + " ms：" + out);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            report.add(step, SelfCheckReport.Status.FAIL, -1, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    // ---- 5. text to speech ----
    private void checkTts() {
        progress("正在测试朗读…");
        try {
            TextToSpeech tts = systemTts();
            if (tts == null) {
                report.add("朗读引擎", SelfCheckReport.Status.FAIL, -1, "系统朗读（TTS）启动失败");
            }
            if (systemHasVoice(tts, Locale.JAPAN)) {
                speakOne(tts, Locale.JAPAN, "いらっしゃいませ。ご注文はお決まりですか？", "朗读日语（系统语音）");
            } else if (ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE)) {
                speakOffline("いらっしゃいませ。ご注文はお決まりですか？", "朗读日语（离线日语语音）");
            } else {
                report.add("朗读日语", SelfCheckReport.Status.FAIL, -1, "手机没有日语语音：请到首页 → 离线准备，下载“日语朗读语音”");
            }
            if (tts != null) speakOne(tts, Locale.SIMPLIFIED_CHINESE, "您好，这是旅日通的朗读测试。", "朗读中文");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (systemTts != null) {
                systemTts.shutdown();
                systemTts = null;
            }
        }
    }

    private void speakOffline(String text, String step) throws InterruptedException {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);
        final AtomicLong startedAt = new AtomicLong(-1);
        long t0 = System.currentTimeMillis();
        JapaneseVoice.get(this).speak(text, true, step, new UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) {
                startedAt.set(System.currentTimeMillis());
                started.countDown();
            }
            @Override public void onDone(String utteranceId) { finished.countDown(); }
            @Override public void onError(String utteranceId) { started.countDown(); finished.countDown(); }
            @Override public void onStop(String utteranceId, boolean interrupted) { started.countDown(); finished.countDown(); }
        });
        started.await(30, TimeUnit.SECONDS);
        finished.await(30, TimeUnit.SECONDS);
        long latency = startedAt.get() > 0 ? startedAt.get() - t0 : -1;
        if (latency < 0) {
            report.add(step, SelfCheckReport.Status.FAIL, -1, "没有开始朗读");
        } else {
            report.add(step, latency <= 1500 ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, latency,
                    "开始朗读用时 " + latency + " ms，离线可用");
        }
        // Extra numbers for the developer: how fast the voice is generated on this phone.
        long g0 = System.currentTimeMillis();
        com.k2fsa.sherpa.onnx.GeneratedAudio audio = JapaneseVoice.get(this).synthesize(text);
        long genMs = System.currentTimeMillis() - g0;
        if (audio != null && audio.getSamples() != null && audio.getSampleRate() > 0) {
            long audioMs = audio.getSamples().length * 1000L / audio.getSampleRate();
            report.add("日语语音生成速度", SelfCheckReport.Status.INFO, genMs,
                    "生成 " + audioMs + " ms 的语音用了 " + genMs + " ms（" + JapaneseVoice.numThreads() + " 线程）");
        }
    }

    private void speakOne(TextToSpeech tts, Locale locale, String text, String step) throws InterruptedException {
        int available = tts.isLanguageAvailable(locale);
        if (available < TextToSpeech.LANG_AVAILABLE) {
            report.add(step, SelfCheckReport.Status.FAIL, -1, "手机没有这个语言的语音包：设置 → 文字转语音 → 安装语音数据");
            return;
        }
        tts.setLanguage(locale);
        Voice voice = tts.getVoice();
        boolean needsNetwork = voice != null && voice.isNetworkConnectionRequired();
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch finished = new CountDownLatch(1);
        final AtomicLong startedAt = new AtomicLong(-1);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String utteranceId) {
                startedAt.set(System.currentTimeMillis());
                started.countDown();
            }
            @Override public void onDone(String utteranceId) {
                finished.countDown();
            }
            @Override public void onError(String utteranceId) {
                started.countDown();
                finished.countDown();
            }
        });
        long t0 = System.currentTimeMillis();
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, step);
        started.await(10, TimeUnit.SECONDS);
        finished.await(20, TimeUnit.SECONDS);
        long latency = startedAt.get() > 0 ? startedAt.get() - t0 : -1;
        if (latency < 0) {
            report.add(step, SelfCheckReport.Status.FAIL, -1, "没有开始朗读");
        } else {
            String detail = "开始朗读用时 " + latency + " ms" + (needsNetwork ? "（这个语音需要联网，建议下载离线语音包）" : "，离线可用");
            report.add(step, latency <= 1500 ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, latency, detail);
        }
    }

    private void copyReport() {
        SelfCheckReport r = report;
        if (r == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("旅日通自检报告", r.toText()));
        Toast.makeText(this, "报告已复制，可以粘贴发给开发者", Toast.LENGTH_LONG).show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }
}
