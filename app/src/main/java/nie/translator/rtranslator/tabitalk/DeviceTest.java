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

import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tabitalk.ocr.OcrLayout;

/**
 * 实机测试: runs bundled, licensed fixtures through the real engines on this phone and adds a score table to the
 * self-check report, every line labelled 实机. About 5 minutes; works in airplane mode.
 * OCR (12 images), MT (20 ja→zh + 10 zh→ja with critical facts), ASR (20 FLEURS clips), listen transport with
 * the real models and an injected 5 s translation stall, acoustic loopback per microphone source, memory and heat.
 */
public final class DeviceTest {
    static final String L = "实机·";
    private final Context ctx;
    private final Global g;
    private final SelfCheckReport report;
    private final Consumer<String> progress;
    private final StringBuilder scores = new StringBuilder();
    private final List<float[]> jaClips = new ArrayList<>();
    private final List<String> jaTexts = new ArrayList<>();

    public DeviceTest(Context ctx, Global g, SelfCheckReport report, Consumer<String> progress) {
        this.ctx = ctx; this.g = g; this.report = report; this.progress = progress;
    }

    public void run(boolean micAllowed) throws InterruptedException {
        int thermal0 = thermal();
        long pss0 = pssMb();
        step("拍照识字", this::ocr);
        step("翻译用几个核最快", this::cores);
        step("翻译", this::mt);
        step("一次译几行", this::together);
        step("联系上文", this::withContext);
        step("语音识别", this::asr);
        step("收听排队", this::listenTransport);
        if (micAllowed) step("收音", this::loopback);
        else report.add(L + "收音（喇叭→麦克风）", SelfCheckReport.Status.SKIP, -1, "没有麦克风权限");
        int thermal1 = thermal();
        long pss1 = pssMb();
        report.add(L + "内存和温度", SelfCheckReport.Status.INFO, -1,
                "应用内存 " + pss0 + " → " + pss1 + " MB（峰值约 " + peakPss + " MB），手机空闲内存 " + freeMb() + " MB，温度等级 " + thermal0 + " → " + thermal1);
        scores.append("dt_mem=pss0:").append(pss0).append(",pss1:").append(pss1).append(",peak:").append(peakPss)
                .append(",thermal:").append(thermal0).append('>').append(thermal1).append('\n');
        DeviceTestResult.save(ctx, scores.toString());
    }

    interface Step { void run() throws Exception; }

    private void step(String name, Step s) throws InterruptedException {
        progress.accept("实机测试：正在测" + name + "…");
        try {
            s.run();
        } catch (InterruptedException e) {
            throw e;
        } catch (Throwable t) {
            report.add(L + name, SelfCheckReport.Status.FAIL, -1, "测试程序出错：" + t.getClass().getSimpleName() + ": " + t.getMessage());
            scores.append("dt_err_").append(name.hashCode() & 0xffff).append('=').append(t.getClass().getSimpleName()).append('\n');
        }
        notePss();
    }

    /** The phone itself says how many cores make the translation fastest; the app keeps that number. */
    private void cores() {
        nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator t = g.getTranslator();
        if (t == null || !t.hasFastPath()) return;
        int fast = CpuCores.threads();
        java.util.TreeSet<Integer> tries = new java.util.TreeSet<>(java.util.Arrays.asList(2, fast, Math.min(Runtime.getRuntime().availableProcessors(), fast + 2)));
        String line = t.tuneThreads(tries.stream().mapToInt(i -> i).toArray());
        if (line == null) return;
        report.add(L + "翻译用几个核最快", SelfCheckReport.Status.INFO, -1, line);
        scores.append("dt_mt_cores=").append(HyModel.threads(ctx)).append('\n');
    }

    // ---------- OCR ----------
    private void ocr() throws Exception {
        OcrService ocr = OcrService.get(ctx);
        if (!ocr.isInstalled()) {
            report.add(L + "拍照识字", SelfCheckReport.Status.SKIP, -1, "还没下载拍照识字模型");
            return;
        }
        long tl = System.currentTimeMillis();
        ocr.engine();
        long loadMs = System.currentTimeMillis() - tl;
        String[] files = ctx.getAssets().list("devicetest/ocr");
        int exact = 0, items = 0, paras = 0, parasOk = 0, facts = 0, factsOk = 0, images = 0;
        List<Long> times = new ArrayList<>();
        StringBuilder misses = new StringBuilder();
        for (String f : files) {
            if (!f.endsWith(".tsv")) continue;
            String base = f.substring(0, f.length() - 4);
            String img = Arrays.asList(files).contains(base + ".jpg") ? "devicetest/ocr/" + base + ".jpg" : "selfcheck/" + base + ".jpg";
            Bitmap bmp = OcrService.loadAsset(ctx, img, PhotoTranslateActivity.MAX_SIDE);
            long t0 = System.currentTimeMillis();
            List<OcrLayout.Block> blocks = OcrLayout.group(ocr.recognizePhoto(bmp, null));
            long ms = System.currentTimeMillis() - t0;
            times.add(ms);
            Timings.record("ocr_photo", ms);
            images++;
            List<String> got = new ArrayList<>();
            StringBuilder all = new StringBuilder();
            for (OcrLayout.Block b : blocks) { got.add(DeviceTestScoring.norm(b.text())); all.append(b.text()).append(' '); }
            for (String[] t : readTsv("devicetest/ocr/" + f)) {
                if (t.length < 2) continue;
                String want = DeviceTestScoring.norm(t[1]);
                boolean ok = got.contains(want);
                if (t[0].equals("para")) { paras++; if (ok) parasOk++; }
                else { items++; if (ok) exact++; }
                if (!ok && misses.length() < 200) misses.append(t[1]).append(' ');
                String d = DeviceTestScoring.digitsOf(t[1]);
                if (!d.isEmpty()) {
                    facts++;
                    if (DeviceTestScoring.missingFacts(d.replace(' ', ';'), all.toString()).isEmpty()) factsOk++;
                }
            }
        }
        long p50 = Timings.percentile(times, 50), p95 = Timings.percentile(times, 95);
        boolean pass = items > 0 && exact >= items * 0.85 && parasOk == paras && factsOk == facts;
        report.add(L + "拍照识字（" + images + " 张图）", pass ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, p50,
                "整行认对 " + exact + "/" + items + "，整段合对 " + parasOk + "/" + paras + "，价格数字 " + factsOk + "/" + facts
                        + "，每张 " + p50 + " ms（最慢 " + p95 + " ms），模型加载 " + loadMs + " ms"
                        + (misses.length() > 0 ? "。没认对：" + misses.toString().trim() : ""));
        scores.append("dt_ocr=exact:").append(exact).append('/').append(items).append(",para:").append(parasOk).append('/').append(paras)
                .append(",facts:").append(factsOk).append('/').append(facts).append(",p50:").append(p50).append(",p95:").append(p95)
                .append(",load:").append(loadMs).append('\n');
    }

    // ---------- MT ----------
    private void mt() throws Exception {
        AppTranslator tr = AppTranslator.fresh(g);
        int n = 0, ok = 0;
        List<Long> times = new ArrayList<>();
        StringBuilder wrong = new StringBuilder();
        for (String[] t : readTsv("devicetest/mt_ja.tsv")) {
            if (t.length < 2) continue;
            long t0 = System.currentTimeMillis();
            String out = tr.translate(t[0], "jpn", "zho");
            long ms = System.currentTimeMillis() - t0;
            times.add(ms); Timings.record("mt_ja_zh", ms);
            n++;
            List<String> miss = DeviceTestScoring.missingFacts(t[1], out == null ? "" : out);
            if (out != null && miss.isEmpty()) ok++;
            else if (wrong.length() < 300) wrong.append(t[0]).append("→").append(out).append("（缺 ").append(String.join("、", miss)).append("）；");
        }
        int zn = 0, zok = 0, leaks = 0, polite = 0;
        for (String[] t : readTsv("devicetest/mt_zh.tsv")) {
            if (t.length < 2) continue;
            long t0 = System.currentTimeMillis();
            String out = tr.translate(t[0], "zho", "jpn");
            long ms = System.currentTimeMillis() - t0;
            times.add(ms); Timings.record("mt_zh_ja", ms);
            zn++;
            String o = out == null ? "" : out;
            String leak = DeviceTestScoring.simplifiedLeak(o);
            if (!leak.isEmpty()) leaks++;
            if (DeviceTestScoring.isPolite(o)) polite++;
            List<String> miss = DeviceTestScoring.missingFacts(t[1], o);
            if (out != null && miss.isEmpty() && leak.isEmpty()) zok++;
            else if (wrong.length() < 500) wrong.append(t[0]).append("→").append(out).append(leak.isEmpty() ? "" : "（混进简体字 " + leak + "）").append("；");
        }
        long p50 = Timings.percentile(times, 50), p95 = Timings.percentile(times, 95);
        boolean pass = ok == n && zok == zn;
        report.add(L + "翻译关键信息", pass ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, p50,
                "日→中 " + ok + "/" + n + "，中→日 " + zok + "/" + zn + "（简体字混入 " + leaks + " 句，敬语 " + polite + "/" + zn
                        + "），每句 " + p50 + " ms（最慢 " + p95 + " ms）" + (wrong.length() > 0 ? "。不对：" + wrong : ""));
        scores.append("dt_mt=ja:").append(ok).append('/').append(n).append(",zh:").append(zok).append('/').append(zn)
                .append(",leak:").append(leaks).append(",polite:").append(polite).append(",p50:").append(p50).append(",p95:").append(p95).append('\n');
    }

    private static final List<String> MENU_LINES = java.util.Arrays.asList("桜海老と春野菜のかき揚げ丼", "牛すじ煮込みの土鍋ごはん", "炙りしめ鯖の棒寿司",
            "鶏もも肉の柚子胡椒焼き", "季節の果物のミルクレープ", "明太子と大葉の和風スパゲッティ", "豚バラ肉と白菜の重ね蒸し", "濃厚チーズのバスク風ケーキ");

    /** A menu: line after line, then several lines at once as 拍照翻译 does. */
    private void together() throws Exception {
        AppTranslator a = AppTranslator.fresh(g), b = AppTranslator.fresh(g);
        a.translate("店内でお召し上がりですか", "jpn", "zho");         // both start with the common beginning already read
        long t0 = System.currentTimeMillis();
        List<String> one = new ArrayList<>();
        for (String s : MENU_LINES) one.add(a.translate(s, "jpn", "zho"));
        long t1 = System.currentTimeMillis();
        final String[] many = new String[MENU_LINES.size()];
        b.translateAll(MENU_LINES, "jpn", "zho", (i, t) -> { many[i] = t; return true; });
        long t2 = System.currentTimeMillis();
        int same = 0, done = 0;
        for (int i = 0; i < many.length; i++) { if (many[i] != null) done++; if (many[i] != null && many[i].equals(one.get(i))) same++; }
        report.add(L + "一次译几行", done == many.length ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, t2 - t1,
                many.length + " 行菜名：一行一行译 " + (t1 - t0) + " ms，一起译 " + (t2 - t1) + " ms，译文相同 " + same + "/" + many.length);
        scores.append("dt_together=one:").append(t1 - t0).append(",many:").append(t2 - t1).append(",same:").append(same).append('/').append(many.length).append('\n');
    }

    /** 对话: the sentence before gives the meaning, and everything but the sentence itself is read while the person speaks. */
    private void withContext() throws Exception {
        Turns before = new Turns(android.os.SystemClock::elapsedRealtime);
        before.add("这趟电车去京都吗？", "この電車は京都に行きますか？");
        before.add("这趟不去，请坐下一趟。", "こちらは行きません。次の電車にお乗りください。");
        AppTranslator tr = AppTranslator.fresh(g);
        tr.translate("再来一份薯条。", "zho", "jpn");            // the last sentence was about something else
        long t0 = System.currentTimeMillis();
        tr.warm("zho", "jpn", before);
        long t1 = System.currentTimeMillis();
        final long[] first = {0};
        String out = tr.translate("那我坐下一趟。", "zho", "jpn", before, s -> { if (first[0] == 0) first[0] = System.currentTimeMillis(); return true; });
        long t2 = System.currentTimeMillis();
        boolean ok = out != null && out.contains("次");
        report.add(L + "联系上文", ok ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, t2 - t1,
                "那我坐下一趟。→ " + out + "。说话时提前准备 " + (t1 - t0) + " ms，说完到第一个字 " + (first[0] == 0 ? t2 - t1 : first[0] - t1) + " ms，整句 " + (t2 - t1) + " ms");
        scores.append("dt_context=ahead:").append(t1 - t0).append(",first:").append(first[0] == 0 ? t2 - t1 : first[0] - t1).append(",all:").append(t2 - t1).append('\n');
    }

    // ---------- ASR ----------
    private void asr() throws Exception {
        double[] errs = new double[2];
        int[] chars = new int[2];
        int n = 0;
        long audioMs = 0, workMs = 0;
        final int addedBefore = SherpaAsr.ADDED.get();
        StringBuilder byCond = new StringBuilder();
        java.util.Map<String, double[]> cond = new java.util.LinkedHashMap<>();
        for (String[] t : readTsv("devicetest/asr/asr.tsv")) {
            if (t.length < 4) continue;
            float[] audio = readWav("devicetest/asr/" + t[0]);
            String lang = t[1].equals("ja") ? "jpn" : "zho";
            long t0 = System.currentTimeMillis();
            String heard = Asr.recognize(g, audio, lang);
            long ms = System.currentTimeMillis() - t0;
            Timings.record("asr_" + t[1], ms);
            workMs += ms; audioMs += audio.length / 16;
            String truth = t[3];
            int len = DeviceTestScoring.norm(truth).codePointCount(0, DeviceTestScoring.norm(truth).length());
            int ed = DeviceTestScoring.editDistance(DeviceTestScoring.norm(truth), DeviceTestScoring.norm(heard == null ? "" : heard));
            int k = t[1].equals("ja") ? 0 : 1;
            errs[k] += ed; chars[k] += len;
            double[] c = cond.computeIfAbsent(t[1] + "_" + t[2], x -> new double[2]);
            c[0] += ed; c[1] += len;
            n++;
            if (t[1].equals("ja") && t[2].equals("clean") && jaClips.size() < 3) { jaClips.add(audio); jaTexts.add(truth); }
        }
        for (java.util.Map.Entry<String, double[]> e : cond.entrySet())
            byCond.append(e.getKey()).append(' ').append(pct(e.getValue()[0], e.getValue()[1])).append("% ");
        double rtf = audioMs == 0 ? 0 : workMs / (double) audioMs;
        double ja = pct(errs[0], chars[0]), zh = pct(errs[1], chars[1]);
        boolean pass = n > 0 && ja <= 20 && zh <= 25;
        report.add(L + "语音识别（" + n + " 段录音）", pass ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, workMs / Math.max(1, n),
                "日语错字 " + ja + "%，中文错字 " + zh + "%，处理速度 " + String.format(Locale.US, "%.2f", rtf) + " 倍实时（越小越快），第二个日语识别补回 " + (SherpaAsr.ADDED.get() - addedBefore) + " 字。分场景：" + byCond.toString().trim());
        scores.append("dt_asr=ja:").append(ja).append(",zh:").append(zh).append(",rtf:").append(String.format(Locale.US, "%.2f", rtf))
                .append(',').append(byCond.toString().trim().replace(' ', ',').replace("%", "")).append('\n');
    }

    // ---------- listen transport with real models ----------
    private void listenTransport() throws Exception {
        if (jaClips.size() < 3) {
            report.add(L + "收听排队", SelfCheckReport.Status.SKIP, -1, "缺少测试录音");
            return;
        }
        final int sr = 16000, frame = 512;
        final boolean better = SherpaAsr.japanese(ctx).isInstalled();
        ListenPipeline pipe = new ListenPipeline(sr, frame);
        pipe.keepEverything = better;
        final long[] stallUntil = {0};
        final java.util.concurrent.atomic.AtomicInteger translatedCount = new java.util.concurrent.atomic.AtomicInteger();
        ListenEngine.Recognizer asr = new ListenEngine.Recognizer() {
            @Override public String recognize(float[] audio) throws Exception {
                String t = better ? SherpaAsr.japanese(ctx).recognize(audio) : null;      // as 收听 does
                return t != null ? t : Asr.recognize(g, audio, "jpn");
            }
            @Override public boolean inventsTextInNoise() { return !better; }
        };
        ListenEngine.Translator mt = ja -> {
            if (translatedCount.getAndIncrement() == 0) Thread.sleep(5000);   // injected stall on the first sentence
            return new AppTranslator(g).translate(ja, "jpn", "zho");
        };
        ListenEngine.Listener ui = new ListenEngine.Listener() {
            @Override public void changed() { }
            @Override public void status(String s) { }
        };
        com.konovalov.vad.silero.VadSilero vad = g.getVad();
        ListenEngine engine = new ListenEngine(sr, frame, pipe, f -> vad != null && vad.isSpeech(f), asr, mt, ui);
        final SherpaAsr multi = SherpaAsr.chinese(ctx);
        if (better && multi.isInstalled() && "SenseVoice".equals(multi.engineName())) engine.setSecondOpinion(multi::recognizeAnyLanguage);
        engine.start(9001);
        long[] starts = new long[3];
        List<short[]> frames = new ArrayList<>();
        long pos = 0;
        pos = addSilence(frames, pos, sr / 2, frame);
        for (int k = 0; k < 3; k++) {
            starts[k] = pos;
            pos = addAudio(frames, pos, jaClips.get(k), frame);
            pos = addSilence(frames, pos, (int) (0.6 * sr), frame);
        }
        pos = addSilence(frames, pos, sr, frame);
        long t0 = System.nanoTime();
        for (int i = 0; i < frames.size(); i++) {      // real-time pace
            long due = t0 + (long) i * frame * 1_000_000_000L / sr;
            long wait = due - System.nanoTime();
            if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
            engine.offerFrame(frames.get(i));
        }
        engine.finishInput();
        engine.awaitIdle(90000);
        List<ListenEngine.Row> rows;
        synchronized (engine.rows) { rows = new ArrayList<>(engine.rows); }
        engine.shutdown();
        // which sentence each row belongs to, by sample position
        int[] hits = new int[3];
        boolean ordered = true;
        long prevStart = -1;
        long aTranslated = Long.MAX_VALUE, bRecognised = Long.MAX_VALUE;
        for (ListenEngine.Row r : rows) {
            if (r.startSample < prevStart) ordered = false;
            prevStart = r.startSample;
            for (int k = 0; k < 3; k++) {
                long s = starts[k], e = s + jaClips.get(k).length;
                long overlap = Math.min(e, r.endSample) - Math.max(s, r.startSample);
                if (overlap > (e - s) / 3) {
                    hits[k]++;
                    if (k == 0 && r.translatedAt > 0) aTranslated = Math.min(aTranslated, r.translatedAt);
                    if (k == 1 && r.recognisedAt > 0) bRecognised = Math.min(bRecognised, r.recognisedAt);
                }
            }
        }
        boolean bSeen = hits[1] > 0, bBeforeA = bRecognised < aTranslated;
        StringBuilder cers = new StringBuilder();
        StringBuilder heard = new StringBuilder();
        for (ListenEngine.Row r : rows) heard.append(r.japanese == null ? "" : r.japanese);
        double cer = DeviceTestScoring.cer(String.join("", jaTexts), heard.toString());
        boolean pass = hits[0] > 0 && bSeen && hits[2] > 0 && ordered && engine.stats.lostMs.get() == 0;
        report.add(L + "收听排队（真模型，第一句翻译卡 5 秒）", pass ? SelfCheckReport.Status.PASS : SelfCheckReport.Status.FAIL, -1,
                "三句话出字 " + hits[0] + "/" + hits[1] + "/" + hits[2] + "，第二句" + (bSeen ? (bBeforeA ? "在第一句翻完之前就认出来了" : "等第一句翻完才认出来") : "没出来")
                        + "，顺序" + (ordered ? "对" : "乱了") + "，丢失 " + engine.stats.lostMs.get() + " ms，错字 " + Math.round(cer * 100) + "%。"
                        + engine.stats.summary());
        scores.append("dt_listen=hits:").append(hits[0]).append('/').append(hits[1]).append('/').append(hits[2])
                .append(",b_before_a:").append(bBeforeA).append(",ordered:").append(ordered).append(",lost:").append(engine.stats.lostMs.get())
                .append(",cer:").append(Math.round(cer * 100)).append(",asr_hw:").append(engine.stats.asrHighWater.get())
                .append(",mt_hw:").append(engine.stats.mtHighWater.get()).append('\n');
    }

    private static long addSilence(List<short[]> frames, long pos, int samples, int frame) {
        for (int i = 0; i < samples; i += frame) frames.add(new short[frame]);
        return pos + ((samples + frame - 1) / frame) * (long) frame;
    }

    private static long addAudio(List<short[]> frames, long pos, float[] a, int frame) {
        for (int i = 0; i < a.length; i += frame) {
            short[] f = new short[frame];
            for (int j = 0; j < frame && i + j < a.length; j++) f[j] = (short) Math.max(-32768, Math.min(32767, Math.round(a[i + j] * 32767)));
            frames.add(f);
        }
        return pos + ((a.length + frame - 1) / frame) * (long) frame;
    }

    // ---------- acoustic loopback ----------
    private void loopback() throws Exception {
        if (jaClips.isEmpty()) return;
        float[] clip = jaClips.get(0);
        String truth = jaTexts.get(0);
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        int vol = am.getStreamVolume(AudioManager.STREAM_MUSIC), max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        List<Integer> sources = new ArrayList<>(Arrays.asList(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.CAMCORDER));
        if ("true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))) sources.add(MediaRecorder.AudioSource.UNPROCESSED);
        int best = -1;
        double bestCer = 2;
        StringBuilder sb = new StringBuilder(), line = new StringBuilder();
        for (int src : sources) {
            short[] rec = playAndRecord(src, clip);
            if (rec == null) { sb.append(MicChoice.name(src)).append(" 打不开；"); continue; }
            int lead = Math.min(rec.length, 6400);                                   // 0.4 s before the sound starts
            double floor = dbfs(rec, 0, lead), speech = dbfs(rec, lead, rec.length);
            int clipped = 0;
            for (short s : rec) if (s >= 32700 || s <= -32700) clipped++;
            String rawText = Asr.recognize(g, toFloat(rec), "jpn");
            AutoGain ag = new AutoGain(3 * 16000 / 512);
            short[] boosted = new short[rec.length];
            for (int i = 0; i + 512 <= rec.length; i += 512) System.arraycopy(ag.apply(Arrays.copyOfRange(rec, i, i + 512)), 0, boosted, i, 512);
            String agText = Asr.recognize(g, toFloat(boosted), "jpn");
            double c1 = DeviceTestScoring.cer(truth, rawText == null ? "" : rawText), c2 = DeviceTestScoring.cer(truth, agText == null ? "" : agText);
            sb.append(MicChoice.name(src)).append("：声音 ").append(Math.round(speech)).append(" dB，底噪 ").append(Math.round(floor))
                    .append(" dB，削顶 ").append(clipped).append("，错字 ").append(Math.round(c1 * 100)).append("%（放大后 ").append(Math.round(c2 * 100)).append("%）；");
            line.append(MicChoice.name(src)).append(':').append(Math.round(speech)).append('/').append(Math.round(floor)).append('/')
                    .append(clipped).append('/').append(Math.round(c1 * 100)).append('/').append(Math.round(c2 * 100)).append(' ');
            // the default (VOICE_RECOGNITION, tried first) is kept unless another source is clearly better
            double c = Math.min(c1, c2);
            if (best < 0 || c < bestCer - 0.03) { best = src; bestCer = c; }
        }
        if (best >= 0) MicChoice.save(ctx, best, line.toString().trim());
        report.add(L + "收音（喇叭→麦克风，音量 " + vol + "/" + max + "）", SelfCheckReport.Status.INFO, -1,
                sb + (best >= 0 ? " 收听以后用 " + MicChoice.name(best) + "。" : "") + "这只测手机自己的喇叭和麦克风，不代表远处的效果。");
        scores.append("dt_mic=vol:").append(vol).append('/').append(max).append(' ').append(line.toString().trim()).append('\n');
    }

    private short[] playAndRecord(int source, float[] clip) throws InterruptedException {
        final int sr = 16000;
        int minRec = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(source, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minRec, sr * 2));
        } catch (Throwable t) {
            return null;
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) { rec.release(); return null; }
        short[] pcm = new short[clip.length];
        for (int i = 0; i < clip.length; i++) pcm[i] = (short) Math.round(Math.max(-1, Math.min(1, clip[i])) * 32000);
        AudioTrack track;
        try {
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(sr).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.length * 2).build();
            track.write(pcm, 0, pcm.length);
        } catch (Throwable t) {
            rec.release();   // don't keep the microphone
            return null;
        }
        int total = (int) (sr * 0.4) + clip.length + sr / 2;
        short[] out = new short[total];
        int got = 0;
        try {
            rec.startRecording();
            short[] buf = new short[1024];
            boolean started = false;
            while (got < total) {
                int n = rec.read(buf, 0, Math.min(buf.length, total - got));
                if (n <= 0) break;
                System.arraycopy(buf, 0, out, got, n);
                got += n;
                if (!started && got >= sr * 0.4) { track.play(); started = true; }
            }
        } finally {
            try { rec.stop(); } catch (Throwable ignored) { }
            rec.release();
            try { track.stop(); } catch (Throwable ignored) { }
            track.release();
        }
        return got < total ? Arrays.copyOf(out, got) : out;
    }

    // ---------- helpers ----------
    private long peakPss;

    private void notePss() { peakPss = Math.max(peakPss, pssMb()); }

    static long pssMb() {
        android.os.Debug.MemoryInfo mi = new android.os.Debug.MemoryInfo();
        android.os.Debug.getMemoryInfo(mi);
        return mi.getTotalPss() / 1024;
    }

    private long freeMb() {
        android.app.ActivityManager am = (android.app.ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem >> 20;
    }

    private int thermal() {
        if (Build.VERSION.SDK_INT < 29) return -1;
        return ((PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus();
    }

    private static long pct(double e, double n) { return n == 0 ? 0 : Math.round(100 * e / n); }

    private static double dbfs(short[] a, int from, int to) {
        if (to <= from) return -120;
        double s = 0;
        for (int i = from; i < to; i++) s += (double) a[i] * a[i];
        double rms = Math.sqrt(s / (to - from)) / 32768.0;
        return 20 * Math.log10(rms + 1e-9);
    }

    private static float[] toFloat(short[] a) {
        float[] f = new float[a.length];
        for (int i = 0; i < a.length; i++) f[i] = a[i] / 32768f;
        return f;
    }

    private List<String[]> readTsv(String asset) throws IOException {
        List<String[]> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(ctx.getAssets().open(asset), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.isEmpty() || l.startsWith("#")) continue;
                out.add(l.split("\t"));
            }
        }
        return out;
    }

    /** 16-bit mono 16 kHz WAV from assets (the bundle is written by ci/bench3/make_devicetest_assets.py). */
    float[] readWav(String asset) throws IOException {
        byte[] all;
        try (InputStream in = ctx.getAssets().open(asset)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            all = bo.toByteArray();
        }
        return wavToFloat(all);
    }

    static float[] wavToFloat(byte[] all) {
        ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12, dataStart = -1, dataLen = 0;
        while (pos + 8 <= all.length) {
            String id = new String(all, pos, 4, StandardCharsets.US_ASCII);
            int len = bb.getInt(pos + 4);
            if (id.equals("data")) { dataStart = pos + 8; dataLen = Math.min(len, all.length - dataStart); break; }
            pos += 8 + len + (len & 1);
        }
        if (dataStart < 0) return new float[0];
        float[] out = new float[dataLen / 2];
        for (int i = 0; i < out.length; i++) out[i] = bb.getShort(dataStart + 2 * i) / 32768f;
        return out;
    }
}
