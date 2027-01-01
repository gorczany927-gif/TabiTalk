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
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.StatFs;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.R;
import nie.translator.rtranslator.downloader.DownloadManager;

/**
 * 出发检查: run once the night before the flight, in airplane mode. Every required model present and intact
 * (SHA-256 for single files), each mode runs once on a bundled sample, permissions, battery optimisation,
 * free storage, Japanese voice. Each red line has a fix button or a one-line instruction.
 */
public class DepartureCheckActivity extends Activity {
    private TabiUi ui;
    private LinearLayout list;
    private Button startButton;
    private TextView summary;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;

    static final class Line {
        final boolean ok, required;
        final String title, detail, fixLabel;
        final Runnable fix;
        Line(boolean ok, boolean required, String title, String detail, String fixLabel, Runnable fix) {
            this.ok = ok; this.required = required; this.title = title; this.detail = detail; this.fixLabel = fixLabel; this.fix = fix;
        }
    }

    private final List<Line> lines = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new TabiUi(this);
        LinearLayout root = ui.screen(this, "出发检查", true);
        TextView intro = ui.text("出发前一晚做一次：先打开手机的飞行模式，再点“开始检查”。大约 2 分钟，会读一句日语，请把音量调到能听见。", 18, false);
        intro.setPadding(ui.dp(4), 0, ui.dp(4), ui.dp(12));
        root.addView(intro);
        startButton = ui.filledButton("开始检查", v -> start());
        root.addView(startButton);
        summary = ui.text("", 20, true);
        summary.setPadding(ui.dp(4), ui.dp(16), ui.dp(4), ui.dp(8));
        root.addView(summary);
        list = ui.group();
        root.addView(list);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (fixPressed && !lines.isEmpty() && !running) { fixPressed = false; start(); }   // back from a fix: check again
    }

    private void start() {
        if (running) return;
        running = true;
        startButton.setEnabled(false);
        summary.setText("正在检查…");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> {
            List<Line> out = new ArrayList<>();
            try {
                check(out);
            } catch (Throwable t) {
                out.add(new Line(false, true, "检查程序出错", t.getClass().getSimpleName() + ": " + t.getMessage(), null, null));
            }
            main.post(() -> show(out));
        }, "tabitalk-departure").start();
    }

    private void show(List<Line> out) {
        lines.clear();
        lines.addAll(out);
        list.removeAllViews();
        int bad = 0;
        for (Line l : out) {
            if (!l.ok && l.required) bad++;
            String mark = l.ok ? "✅ " : (l.required ? "❌ " : "⚠️ ");
            View row = ui.addRow(list, 0, 0, mark + l.title, l.detail, l.fix != null && !l.ok ? l.fixLabel : null,
                    l.fix != null && !l.ok ? v -> { fixPressed = true; try { l.fix.run(); } catch (Throwable ignored) { } } : null);
            row.setContentDescription(mark + l.title);
        }
        summary.setText(bad == 0 ? "全部通过，可以出发了。" : bad + " 项需要处理：点红色那一行去修。");
        startButton.setEnabled(true);
        startButton.setText("再检查一次");
        running = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void progress(String s) { main.post(() -> summary.setText(s)); }

    private void check(List<Line> out) throws Exception {
        Global g = (Global) getApplication();
        Runnable openPrep = () -> startActivity(new Intent(this, OfflinePrepActivity.class));
        // 1. network: the check is meant to run offline
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        boolean online = cm.getActiveNetwork() != null;
        out.add(new Line(!online, false, online ? "现在还连着网" : "已断网（飞行模式）",
                online ? "建议打开飞行模式再检查，这样才能确认在日本不联网也能用" : "下面的检查都是在不联网的情况下做的", null, null));
        // 2. models
        progress("正在检查模型文件（会花一点时间）…");
        DownloadManager dm = new DownloadManager(this);
        boolean whisper = DiagnosticReport.safe(() -> dm.checkDownloadCompleted(g.getInitialDownloadInfo()));
        boolean hy = DiagnosticReport.safe(() -> dm.checkDownloadCompleted(g.getHyMtDownloadInfo()));
        out.add(new Line(hy, true, "翻译模型", hy ? "已下载" : "没有下载完：请连 Wi-Fi，点进去下载", "去下载", () -> {
            Intent i = new Intent(this, nie.translator.rtranslator.settings.SettingsActivity.class);
            i.putExtra("start_mode", nie.translator.rtranslator.settings.SettingsActivity.MODEL_MANAGER);
            startActivity(i);
        }));
        out.add(new Line(whisper, true, "基础语音识别模型", whisper ? "已下载" : "没有下载完：请连 Wi-Fi，点进去下载", "去下载", () -> startActivity(new Intent(this, nie.translator.rtranslator.access.AccessActivity.class))));
        for (ModelCatalog.Model m : ModelCatalog.ALL) {
            if (m == ModelCatalog.HYMT3) continue;   // the line above covers either generation
            boolean required = m == ModelCatalog.OCR || m == ModelCatalog.JAPANESE_ASR || m == ModelCatalog.CHINESE_ASR
                    || (m == ModelCatalog.JAPANESE_VOICE && !systemHasJapaneseVoice());
            String state = modelState(m);
            out.add(new Line(state == null, required, m.displayName,
                    state == null ? "已下载，文件完整" : state, "去下载", openPrep));
        }
        // 3. each mode once
        progress("正在试拍照识字…");
        out.add(tryPhoto());
        progress("正在试翻译…");
        out.add(tryTranslate(g));
        progress("正在试语音识别…");
        out.add(tryAsr(g));
        progress("正在读一句日语…");
        out.add(trySpeak());
        // 4. permissions
        out.add(permission(Manifest.permission.RECORD_AUDIO, "麦克风权限", "对话和收听要用"));
        out.add(permission(Manifest.permission.CAMERA, "相机权限", "拍照翻译和实时取景要用"));
        if (Build.VERSION.SDK_INT >= 33) out.add(permission(Manifest.permission.POST_NOTIFICATIONS, "通知权限", "锁屏收听时显示通知，系统才不会关掉它"));
        // 5. battery
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean free = pm.isIgnoringBatteryOptimizations(getPackageName());
        out.add(new Line(free, true, "省电限制", free ? "已关闭，锁屏后收听不会被停掉"
                : "开着：锁屏后收听可能被系统停掉。点右边去关掉（华为手机还要在“启动管理”里把旅日通改成手动管理，三项都打开）",
                "去关掉", () -> Battery.openSettings(this)));
        // 6. storage
        long freeMb = new StatFs(getFilesDir().getPath()).getAvailableBytes() >> 20;
        out.add(new Line(freeMb >= 1024, true, "剩余空间 " + freeMb + " MB", freeMb >= 1024 ? "够用" : "不到 1 GB：拍照和存历史可能出错，请删掉一些照片或视频",
                "打开存储设置", () -> {
                    try { startActivity(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)); }
                    catch (Throwable t) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Throwable ignored) { } }
                }));
    }

    private Boolean sysJa;
    /** A fix button was pressed: check again when the user comes back. */
    private boolean fixPressed;

    /** Whether the phone's own text-to-speech has a Japanese voice (Huawei phones often have none). */
    private boolean systemHasJapaneseVoice() {
        if (sysJa != null) return sysJa;
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        final int[] status = {-1};
        android.speech.tts.TextToSpeech t = new android.speech.tts.TextToSpeech(getApplicationContext(), st -> { status[0] = st; ready.countDown(); });
        boolean ok = false;
        try {
            ready.await(6, java.util.concurrent.TimeUnit.SECONDS);
            if (status[0] == android.speech.tts.TextToSpeech.SUCCESS)
                ok = t.isLanguageAvailable(java.util.Locale.JAPAN) >= android.speech.tts.TextToSpeech.LANG_AVAILABLE;
        } catch (Throwable ignored) {
        } finally {
            try { t.shutdown(); } catch (Throwable ignored) { }
        }
        sysJa = ok;
        return ok;
    }

    /** null when installed and intact; otherwise what is wrong, in Chinese. */
    private String modelState(ModelCatalog.Model m) {
        File dir = ModelCatalog.installDir(this, m);
        if (!ModelCatalog.isInstalled(dir, m)) return "没有下载";
        if (!m.isArchive()) {
            for (ModelCatalog.Part p : m.parts) {
                if (p.sha256 == null || p.sha256.isEmpty()) continue;
                File f = new File(dir, p.fileName);
                try {
                    if (!p.sha256.equalsIgnoreCase(ResumableDownloader.sha256(f))) return "文件损坏：请删掉重新下载";
                } catch (Throwable t) {
                    return "文件读不出来：请重新下载";
                }
            }
        }
        return null;
    }

    private Line tryPhoto() {
        try {
            OcrService ocr = OcrService.get(this);
            if (!ocr.isInstalled()) return new Line(false, true, "拍照翻译", "还没下载拍照识字模型", "去下载", () -> startActivity(new Intent(this, OfflinePrepActivity.class)));
            android.graphics.Bitmap bmp = OcrService.loadAsset(this, "selfcheck/menu.png", PhotoTranslateActivity.MAX_SIDE);
            long t0 = System.currentTimeMillis();
            StringBuilder all = new StringBuilder();
            for (nie.translator.rtranslator.tabitalk.ocr.OcrLayout.Block b : nie.translator.rtranslator.tabitalk.ocr.OcrLayout.group(ocr.recognizePhoto(bmp, null))) all.append(b.text());
            long ms = System.currentTimeMillis() - t0;
            int found = 0;
            for (String w : new String[]{"醤油ラーメン", "味噌ラーメン", "生ビール", "お会計"}) if (all.indexOf(w) >= 0) found++;
            return new Line(found >= 3, true, "拍照翻译", "认出 " + found + "/4 个菜名，用时 " + seconds(ms), null, null);
        } catch (Throwable t) {
            return new Line(false, true, "拍照翻译", "出错：" + t.getClass().getSimpleName(), null, null);
        }
    }

    private Line tryTranslate(Global g) {
        try {
            AppTranslator tr = AppTranslator.fresh(g);
            long t0 = System.currentTimeMillis();
            String a = tr.translate("トイレはどこですか？", "jpn", "zho");
            String b = tr.translate("这个多少钱？", "zho", "jpn");
            long ms = System.currentTimeMillis() - t0;
            boolean ok = a != null && (a.contains("厕所") || a.contains("洗手间") || a.contains("卫生间")) && b != null && b.contains("いくら");
            return new Line(ok, true, "翻译", ok ? "日→中、中→日都正常，用时 " + seconds(ms) : "翻译结果不对：" + a + " / " + b, null, null);
        } catch (Throwable t) {
            return new Line(false, true, "翻译", "出错：" + t.getClass().getSimpleName(), null, null);
        }
    }

    private Line tryAsr(Global g) {
        try {
            DeviceTest dt = new DeviceTest(this, g, new SelfCheckReport(""), s -> { });
            float[] ja = dt.readWav("devicetest/asr/ja_00_clean.wav");
            float[] zh = dt.readWav("devicetest/asr/zh_00_clean.wav");
            long t0 = System.currentTimeMillis();
            String a = Asr.recognize(g, ja, "jpn");
            String b = Asr.recognize(g, zh, "zho");
            long ms = System.currentTimeMillis() - t0;
            boolean ok = a != null && a.length() > 5 && b != null && b.length() > 3;
            return new Line(ok, true, "语音识别", ok ? "日语、中文都听出来了，用时 " + seconds(ms) : "没听出来：请到“一键自检”看详情", null, null);
        } catch (Throwable t) {
            return new Line(false, true, "语音识别", "出错：" + t.getClass().getSimpleName(), null, null);
        }
    }

    private Line trySpeak() {
        try {
            if (ModelCatalog.isInstalled(this, ModelCatalog.JAPANESE_VOICE)) {
                JapaneseVoice.get(this).speak("いらっしゃいませ。", true, "departure", null);
                return new Line(true, true, "日语朗读", "刚才应该读了一句「いらっしゃいませ」。没听见的话请调大音量再试", null, null);
            }
            return new Line(systemHasJapaneseVoice(), true, "日语朗读", systemHasJapaneseVoice() ? "用手机自带的日语语音" : "没有日语语音：请下载“日语朗读语音”",
                    "去下载", () -> startActivity(new Intent(this, OfflinePrepActivity.class)));
        } catch (Throwable t) {
            return new Line(false, true, "日语朗读", "出错：" + t.getClass().getSimpleName(), null, null);
        }
    }

    private Line permission(String p, String title, String why) {
        boolean ok = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
        return new Line(ok, true, title, ok ? "已允许" : "还没允许：" + why, "去允许", () -> requestPermissions(new String[]{p}, 7));
    }

    private static String seconds(long ms) { return String.format(java.util.Locale.ROOT, "%.1f 秒", ms / 1000.0); }
}
