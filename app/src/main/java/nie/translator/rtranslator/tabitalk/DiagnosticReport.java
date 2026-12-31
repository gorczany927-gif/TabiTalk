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

import android.app.ActivityManager;
import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import android.os.PowerManager;
import android.os.StatFs;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import nie.translator.rtranslator.BuildConfig;
import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.downloader.DownloadManager;

/**
 * 诊断报告 v2: plain key=value lines, schema on line 1, at most 3,500 characters so it pastes into a chat.
 * No speech or photo content: only device facts, model presence, which engine each mode uses and why,
 * stage timings and the last exit reasons.
 */
public final class DiagnosticReport {
    public static final int MAX_CHARS = 3500;

    private DiagnosticReport() {}

    public static String build(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("schema=tabitalk-diag-2\n");
        sb.append("time=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date())).append('\n');
        sb.append("app=").append(BuildConfig.VERSION_NAME).append(" code=").append(BuildConfig.VERSION_CODE)
                .append(" commit=").append(BuildConfig.GIT_SHA).append('\n');
        sb.append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" hw=").append(Build.HARDWARE);
        if (Build.VERSION.SDK_INT >= 31) sb.append(" soc=").append(Build.SOC_MANUFACTURER).append('/').append(Build.SOC_MODEL);
        sb.append('\n');
        sb.append("android=").append(Build.VERSION.RELEASE).append(" api=").append(Build.VERSION.SDK_INT)
                .append(" rom=").append(sysProp("ro.build.version.emui")).append('/').append(sysProp("hw_sc.build.platform.version"))
                .append(" abi=").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?").append('\n');
        sb.append("cpu=").append(cpuLayout()).append('\n');
        ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        sb.append("ram_total_mb=").append(mi.totalMem >> 20).append(" ram_free_mb=").append(mi.availMem >> 20)
                .append(" low=").append(mi.lowMemory).append(" heap_max_mb=").append(Runtime.getRuntime().maxMemory() >> 20).append('\n');
        android.os.Debug.MemoryInfo dm = new android.os.Debug.MemoryInfo();
        android.os.Debug.getMemoryInfo(dm);
        sb.append("app_pss_mb=").append(dm.getTotalPss() / 1024).append(" native_heap_mb=").append(android.os.Debug.getNativeHeapAllocatedSize() >> 20).append('\n');
        StatFs fs = new StatFs(context.getFilesDir().getPath());
        sb.append("storage_free_mb=").append(fs.getAvailableBytes() >> 20).append(" app_files_mb=").append(folderSize(context.getFilesDir()) >> 20).append('\n');
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        sb.append("battery_opt_off=").append(pm.isIgnoringBatteryOptimizations(context.getPackageName()))
                .append(" power_save=").append(pm.isPowerSaveMode());
        if (Build.VERSION.SDK_INT >= 29) sb.append(" thermal=").append(pm.getCurrentThermalStatus());
        sb.append('\n');
        // models
        Global g = context instanceof Global ? (Global) context : (Global) context.getApplicationContext();
        DownloadManager dl = new DownloadManager(context);
        boolean whisper = safe(() -> dl.checkDownloadCompleted(g.getInitialDownloadInfo()));
        boolean hy = safe(() -> dl.checkDownloadCompleted(g.getHyMtDownloadInfo()));
        sb.append("m_whisper=").append(whisper).append(" low_ram=").append(g.isWhisperReducedRam())
                .append(" m_hymt=").append(hy).append(" mt_mode=").append(g.getTranslationMode())
                .append(" mt_gen=").append(HyModel.usesNew(context) ? "3" : "1.5").append(" mt_threads=").append(HyModel.threads(context))
                .append(" mt_fast=").append(g.getTranslator() != null && g.getTranslator().fastEngine() != null).append('\n');
        StringBuilder models = new StringBuilder();
        for (ModelCatalog.Model m : ModelCatalog.ALL) {
            boolean ok = m == ModelCatalog.HYMT3 ? HyModel.hasNew(context) : ModelCatalog.isInstalled(context, m);
            long size = folderSize(m == ModelCatalog.HYMT3 ? HyModel.newDir(context) : ModelCatalog.installDir(context, m)) >> 20;
            models.append(shortName(m.id)).append('=').append(ok ? "ok" : (size > 0 ? "part" : "no")).append(':').append(size).append("MB ");
        }
        sb.append("m_").append(models.toString().trim().replace(" ", " m_")).append('\n');
        // engines
        boolean jaAsr = ModelCatalog.isInstalled(context, ModelCatalog.JAPANESE_ASR);
        boolean zhAsr = ModelCatalog.isInstalled(context, ModelCatalog.CHINESE_ASR);
        boolean ocr = ModelCatalog.isInstalled(context, ModelCatalog.OCR);
        sb.append("e_listen=").append(jaAsr ? "reazon(keep_all)" : (whisper ? "whisper(vad_only)" : "none"))
                .append(" e_conv_ja=").append(jaAsr ? "reazon" : "whisper").append(" e_conv_zh=").append(zhAsr ? "sensevoice" : "whisper")
                .append(" e_photo=").append(ocr ? "v5" + (ModelCatalog.isInstalled(context, ModelCatalog.OCR_PLUS) ? "+v6m" : "")
                        + (ModelCatalog.isInstalled(context, ModelCatalog.OCR_JA) ? "+ndl" : "") : "none")
                .append(" e_tts_ja=").append(ModelCatalog.isInstalled(context, ModelCatalog.JAPANESE_VOICE) ? "supertonic_or_system" : "system_only").append('\n');
        // microphone
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        sb.append("mic_unprocessed=").append(audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))
                .append(" sr=").append(audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE))
                .append(" aec=").append(AcousticEchoCanceler.isAvailable()).append(" ns=").append(NoiseSuppressor.isAvailable())
                .append(" agc=").append(AutomaticGainControl.isAvailable())
                .append(" mode=").append(audio.getMode()).append(" bt_sco=").append(audio.isBluetoothScoOn())
                .append(" vol_music=").append(audio.getStreamVolume(AudioManager.STREAM_MUSIC)).append('/').append(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).append('\n');
        String mic = MicChoice.summary(context);
        if (!mic.isEmpty()) sb.append(mic).append('\n');
        String rating = PhotoRatings.summary(context);
        if (!rating.isEmpty()) sb.append(rating).append('\n');
        String heard = ListenActivity.ratingSummary(context);
        if (!heard.isEmpty()) sb.append(heard).append('\n');
        String listen = ListenService.state.counters;
        if (listen != null && !listen.isEmpty()) sb.append("listen=").append(listen.replace('\n', ' ')).append('\n');
        sb.append(ModelRegistry.summary()).append('\n');
        sb.append(Timings.summary());
        String devTest = DeviceTestResult.last(context);
        if (!devTest.isEmpty()) sb.append(devTest);
        sb.append(CrashLog.exitReasons(context, 0, 4, false));
        File crash = CrashLog.file(context);
        if (crash.exists()) {
            try {
                String[] lines = new String(Files.readAllBytes(crash.toPath()), StandardCharsets.UTF_8).split("\n");
                sb.append("crash:");
                for (int i = 0; i < Math.min(8, lines.length); i++) sb.append(' ').append(lines[i]);
                sb.append('\n');
            } catch (Throwable ignored) {
            }
        }
        String text = sb.toString();
        return text.length() <= MAX_CHARS ? text : text.substring(0, MAX_CHARS - 12) + "\n[truncated]";
    }

    static String shortName(String id) {
        if (id.contains("ndlocr")) return "ocr_ja";
        if (id.contains("v6")) return "ocr_plus";
        if (id.startsWith("ocr")) return "ocr";
        if (id.contains("voice") || id.contains("tts")) return "ja_voice";
        if (id.contains("sense") || id.contains("chinese") || id.contains("zh")) return "zh_asr";
        if (id.contains("reazon") || id.contains("ja")) return "ja_asr";
        return id;
    }

    interface Check { boolean get() throws Exception; }
    static boolean safe(Check c) { try { return c.get(); } catch (Throwable t) { return false; } }

    static long folderSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long s = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) s += folderSize(k);
        return s;
    }

    static String sysProp(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Object v = c.getMethod("get", String.class).invoke(null, key);
            String s = v == null ? "" : v.toString();
            return s.isEmpty() ? "-" : s;
        } catch (Throwable t) {
            return "-";
        }
    }

    /** "4x1800,3x2400,1x2900" (cores × max MHz), read from sysfs. */
    static String cpuLayout() {
        java.util.TreeMap<Integer, Integer> counts = new java.util.TreeMap<>();
        int n = Runtime.getRuntime().availableProcessors();
        for (int i = 0; i < 16; i++) {
            File f = new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (!f.exists()) continue;
            try {
                int mhz = Integer.parseInt(new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim()) / 1000;
                counts.merge(mhz, 1, Integer::sum);
            } catch (Throwable ignored) {
            }
        }
        if (counts.isEmpty()) return n + " cores";
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<Integer, Integer> e : counts.entrySet()) {
            if (sb.length() > 0) sb.append(',');
            sb.append(e.getValue()).append('x').append(e.getKey());
        }
        return sb.toString();
    }
}
