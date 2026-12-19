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

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView logView;
    private Button startButton;
    private Button copyButton;
    private volatile SelfCheckReport report;
    private volatile boolean running = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TabiUi ui = new TabiUi(this);
        LinearLayout root = ui.column();
        root.setPadding(ui.dp(20), ui.dp(28), ui.dp(20), ui.dp(20));
        root.addView(ui.text("一键自检", 30, true));
        root.addView(ui.text("不用联网。会检查手机、模型、翻译速度和朗读。大约需要 1～3 分钟，请保持在这个页面。", 18, false));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, ui.dp(16), 0, ui.dp(8));
        startButton = ui.mediumButton("开始自检", v -> start());
        copyButton = ui.mediumButton("复制报告", v -> copyReport());
        copyButton.setEnabled(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(ui.dp(6));
        buttons.addView(startButton, lp);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rp.setMarginStart(ui.dp(6));
        buttons.addView(copyButton, rp);
        root.addView(buttons);

        logView = ui.text("点“开始自检”。", 18, true);
        logView.setTextIsSelectable(true);
        root.addView(logView);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.background);
        scroll.addView(root);
        setContentView(scroll);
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
        report = new SelfCheckReport("旅日通 自检报告 v" + versionName() + "  " + time);
        try {
            checkDevice();
            checkModels();
            checkTranslation();
            report.add("语音识别样本", SelfCheckReport.Status.SKIP, -1, "下一版加入（需要内置日语/中文样本音频）");
            report.add("拍照识字（OCR）", SelfCheckReport.Status.SKIP, -1, "拍照翻译功能还没做");
            checkTts();
        } catch (Throwable t) {
            report.add("自检程序出错", SelfCheckReport.Status.FAIL, -1, t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        show(report.toText() + "\n点“复制报告”，粘贴给开发者。");
        main.post(() -> {
            running = false;
            startButton.setEnabled(true);
            copyButton.setEnabled(true);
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
        report.add("翻译模型 HY-MT", hy ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, -1,
                hy ? "已下载" : "没有下载：设置 → 管理模型 → 选 HY-MT 并下载");
        int mode = global.getTranslationMode();
        String modeName = mode == Translator.HY_MT ? "HY-MT" : mode == Translator.MOZILLA ? "Mozilla"
                : (mode == Translator.MADLAD || mode == Translator.MADLAD_CACHE) ? "Madlad" : ("模式 " + mode);
        report.add("当前翻译模型", mode == Translator.HY_MT ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.INFO, -1, modeName);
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
            translateOne(translator, JA_SENTENCES[i], ja, zh, "日→中 " + (i + 1));
        }
        for (int i = 0; i < ZH_SENTENCES.length; i++) {
            translateOne(translator, ZH_SENTENCES[i], zh, ja, "中→日 " + (i + 1));
        }
    }

    private void translateOne(Translator translator, String text, CustomLocale from, CustomLocale to, String step) {
        progress("正在翻译：" + text);
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> result = new AtomicReference<>(null);
        final AtomicReference<String> error = new AtomicReference<>(null);
        long t0 = System.currentTimeMillis();
        try {
            translator.translateQueued(text, from, to, 1, Global.RTranslatorMode.WALKIE_TALKIE_MODE, new Translator.TranslateListener() {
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
            if (text.contains("お会計") && !out.contains("结账")) detail += "（“お会計”没有译成“结账”）";
            report.add(step, SelfCheckReport.Status.PASS, ms, detail);
        } else {
            report.add(step, SelfCheckReport.Status.FAIL, ms, text + " → " + (error.get() != null ? error.get() : "没有译文"));
        }
    }

    // ---- 5. text to speech ----
    private void checkTts() {
        progress("正在测试朗读…");
        final CountDownLatch ready = new CountDownLatch(1);
        final AtomicReference<TextToSpeech> holder = new AtomicReference<>();
        final int[] initStatus = {TextToSpeech.ERROR};
        main.post(() -> holder.set(new TextToSpeech(this, status -> {
            initStatus[0] = status;
            ready.countDown();
        })));
        try {
            if (!ready.await(15, TimeUnit.SECONDS) || initStatus[0] != TextToSpeech.SUCCESS) {
                report.add("朗读引擎", SelfCheckReport.Status.FAIL, -1, "系统朗读（TTS）启动失败：请在手机设置里安装“Google 文字转语音”");
                return;
            }
            TextToSpeech tts = holder.get();
            speakOne(tts, Locale.JAPAN, "いらっしゃいませ。ご注文はお決まりですか？", "朗读日语");
            speakOne(tts, Locale.SIMPLIFIED_CHINESE, "您好，这是旅日通的朗读测试。", "朗读中文");
            tts.shutdown();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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
