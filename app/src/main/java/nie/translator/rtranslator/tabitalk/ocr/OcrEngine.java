/*
 * Copyright 2026 TabiTalk contributors.
 * Portions ported from RapidOCR4j-Android (https://github.com/hzkitty/RapidOCR4j-Android),
 * Copyright its authors, and RapidOCR / PaddleOCR, all under the Apache License 2.0.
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

package nie.translator.rtranslator.tabitalk.ocr;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * PP-OCRv5 mobile text detection + recognition on ONNX Runtime (the runtime the app already ships).
 * Pipeline as in PaddleOCR / RapidOCR: resize → detect (DB) → crop each box → rotate tall crops
 * (vertical Japanese) → recognise in batches → CTC decode. No Android classes, so JVM tests run it.
 */
public final class OcrEngine implements Closeable {
    public int maxSideLen = 1280;          // detection input limit (longest side)
    public float minConfidence = 0.5f;     // drop lines the recogniser is unsure about
    public final DbPostProcess post = new DbPostProcess();
    public float secondOpinionBelow = 0.85f;  // lines below this confidence get a second recogniser's reading
    public float secondOpinionMargin = 0.0f;  // the second reading wins only if this much more confident
    private OrtSession rec2;
    private CtcDecoder decoder2;
    private ParseqRecognizer parseq;
    /** a NDLOCR-Lite reading replaces the current one when its confidence (a product over characters) reaches this */
    public float parseqMinConfidence = 0.5f;
    /** ...and the current reading is less sure than this */
    public float parseqBelow = 0.85f;
    public int parseqUsed, parseqTried;
    /** also read sure lines, to catch characters missing from PP-OCR's alphabet */
    public boolean parseqOnAllLines = false;
    public boolean parseqEnabled = true;

    /** three readings of a line: the one two of them agree on wins */
    public boolean vote = true;
    /** lines at least this sure are not questioned even when NDLOCR reads something else */
    public float voteBelow = 0.995f;
    public float agreedConfidence = 0.8f;

    /** Same words, whatever the punctuation and the width of the characters. */
    static boolean same(CtcDecoder.Result a, CtcDecoder.Result b) { return !a.text.isEmpty() && key(a.text).equals(key(b.text)); }

    static String key(String t) {
        StringBuilder sb = new StringBuilder();
        String n = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFKC);
        for (int i = 0; i < n.length(); i++) if (Character.isLetterOrDigit(n.charAt(i)) || n.charAt(i) == 'ー') sb.append(n.charAt(i));
        return sb.length() == 0 ? n : sb.toString();
    }

    static boolean hasCharacterOutside(String text, CtcDecoder alphabet) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (Character.isLetter(cp) && !alphabet.knows(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }
    static final int REC_H = 48, REC_MIN_W = 320, REC_MAX_W = 3200, REC_BATCH = 6;

    private final OrtEnvironment env;
    private final OrtSession det;
    private final OrtSession rec;
    private final CtcDecoder decoder;
    private final int lanes;
    private final java.util.concurrent.ExecutorService readers;   // null with one lane

    public static final class Line {
        public final Quad box;
        public final String text;
        public final float confidence;
        public final boolean vertical;
        public Line(Quad box, String text, float confidence, boolean vertical) {
            this.box = box; this.text = text; this.confidence = confidence; this.vertical = vertical;
        }
        @Override public String toString() { return (vertical ? "[V] " : "") + text + " (" + Math.round(confidence * 100) + "%) " + box; }
    }

    public static final class Timing {
        public long detMs, recMs;
    }

    public OcrEngine(String detModelPath, String recModelPath, InputStream dictionary, int threads) throws OrtException, IOException {
        env = OrtEnvironment.getEnvironment();
        det = env.createSession(detModelPath, options(threads));
        // one line of text is too little work for several cores together: each core reads its own lines instead
        lanes = Math.max(1, threads);
        rec = env.createSession(recModelPath, options(1));
        readers = lanes == 1 ? null : java.util.concurrent.Executors.newFixedThreadPool(lanes, r -> { Thread t = new Thread(r, "tabitalk-read"); t.setDaemon(true); return t; });
        decoder = new CtcDecoder(readLines(dictionary));
    }

    static List<String> readLines(InputStream in) throws IOException {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) out.add(l);
        }
        return out;
    }

    public List<Line> run(RgbImage img, Timing timing) throws OrtException {
        long t0 = System.currentTimeMillis();
        List<Quad> boxes = detect(img);
        long t1 = System.currentTimeMillis();
        List<Line> lines = recognize(img, boxes);
        long t2 = System.currentTimeMillis();
        if (timing != null) { timing.detMs = t1 - t0; timing.recMs = t2 - t1; }
        return lines;
    }

    /** Photographs whose longest side is below this are enlarged to it: small print is lost at its own size. */
    public int enlargeTo = 1800;
    /** ...if their lines are lower than this many pixels; a cut-out with big letters is read as it is. */
    public double smallPrint = 32;

    /** Photo mode: the thorough reading. */
    public List<Line> runPhoto(RgbImage img, Timing timing) throws OrtException {
        int side = Math.max(img.width, img.height);
        List<Line> lines;
        double lineHeight = side < enlargeTo ? thickness(detect(img)) : 0;
        if (lineHeight > 0 && lineHeight < smallPrint) {
            // the recognisers work on lines 48 pixels high: nothing is won beyond that
            double k = Math.min((double) enlargeTo / side, REC_H / lineHeight);
            RgbImage big = img.resize((int) Math.round(img.width * k), (int) Math.round(img.height * k));
            double kx = (double) img.width / big.width, ky = (double) img.height / big.height;
            lines = new ArrayList<>();
            for (Line l : run(big, timing)) lines.add(new Line(scaled(l.box, kx, ky), l.text, l.confidence, l.vertical));
        } else lines = run(img, timing);
        return fixJapanese(lines);
    }

    /** All lines of one photograph. A page with prices in 円 is a price list, there 290m is 290円; elsewhere 300m is a distance. */
    static List<Line> fixJapanese(List<Line> lines) {
        int yen = 0;
        for (Line l : lines) if (JapaneseText.hasPrice(l.text)) yen++;
        List<Line> out = new ArrayList<>(lines.size());
        for (Line l : lines) {
            String t = JapaneseText.fixCharacters(l.text);
            if (yen >= 2) t = JapaneseText.fixPrice(t);
            out.add(t.equals(l.text) ? l : new Line(l.box, t, l.confidence, l.vertical));
        }
        return out;
    }

    /** Middle value of the line heights (column widths for vertical text), in pixels. */
    public static double thickness(List<Quad> boxes) {
        if (boxes.isEmpty()) return 0;
        double[] t = new double[boxes.size()];
        for (int i = 0; i < t.length; i++) t[i] = Math.min(boxes.get(i).width(), boxes.get(i).height());
        java.util.Arrays.sort(t);
        return t[t.length / 2];
    }

    private static Quad scaled(Quad q, double kx, double ky) {
        double[] x = new double[4], y = new double[4];
        for (int i = 0; i < 4; i++) { x[i] = q.x[i] * kx; y[i] = q.y[i] * ky; }
        return new Quad(x, y);
    }

    // ---------- detection ----------

    public List<Quad> detect(RgbImage img) throws OrtException {
        double ratio = 1.0;
        int maxSide = Math.max(img.width, img.height);
        if (maxSide > maxSideLen) ratio = (double) maxSideLen / maxSide;
        int rw = Math.max(32, (int) Math.round(img.width * ratio / 32) * 32);
        int rh = Math.max(32, (int) Math.round(img.height * ratio / 32) * 32);
        RgbImage small = img.resize(rw, rh);
        float[] input = new float[3 * rw * rh];
        // Paddle decodes images as BGR and normalises channel 0..2 with these means/stds.
        float[] mean = {0.485f, 0.456f, 0.406f}, std = {0.229f, 0.224f, 0.225f};
        int plane = rw * rh;
        for (int i = 0; i < plane; i++) {
            int p = small.argb[i];
            float b = (p & 0xff) / 255f, g = ((p >> 8) & 0xff) / 255f, r = ((p >> 16) & 0xff) / 255f;
            input[i] = (b - mean[0]) / std[0];
            input[plane + i] = (g - mean[1]) / std[1];
            input[2 * plane + i] = (r - mean[2]) / std[2];
        }
        float[] prob;
        int ow, oh;
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{1, 3, rh, rw});
             OrtSession.Result res = det.run(Collections.singletonMap(det.getInputNames().iterator().next(), t))) {
            OnnxTensor out = (OnnxTensor) res.get(0);
            long[] shape = out.getInfo().getShape();
            oh = (int) shape[2];
            ow = (int) shape[3];
            FloatBuffer fb = out.getFloatBuffer();
            prob = new float[fb.remaining()];
            fb.get(prob);
        }
        return post.boxes(prob, ow, oh, (double) img.width / ow, (double) img.height / oh, img.width, img.height);
    }

    // ---------- recognition ----------

    /** Crops a box upright; tall boxes are turned so vertical text reads left to right. */
    static RgbImage crop(RgbImage img, Quad q) {
        int w = Math.max(1, (int) Math.round(q.width()));
        int h = Math.max(1, (int) Math.round(q.height()));
        int[] px = new int[w * h];
        for (int v = 0; v < h; v++) {
            for (int u = 0; u < w; u++) {
                double fu = (u + 0.5) / w, fv = (v + 0.5) / h;
                // bilinear interpolation between the four corners
                double sx = (1 - fv) * ((1 - fu) * q.x[0] + fu * q.x[1]) + fv * ((1 - fu) * q.x[3] + fu * q.x[2]);
                double sy = (1 - fv) * ((1 - fu) * q.y[0] + fu * q.y[1]) + fv * ((1 - fu) * q.y[3] + fu * q.y[2]);
                int r = Math.round(img.sample(sx, sy, 0)), g = Math.round(img.sample(sx, sy, 1)), b = Math.round(img.sample(sx, sy, 2));
                px[v * w + u] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }
        RgbImage out = new RgbImage(w, h, px);
        return q.isVertical() ? rotateCcw(out) : out;
    }

    /** Rotates 90° counter-clockwise (numpy rot90, as PaddleOCR does): the top of a column ends up on the left. */
    static RgbImage rotateCcw(RgbImage s) {
        int[] px = new int[s.width * s.height];
        int nw = s.height, nh = s.width;
        for (int y = 0; y < s.height; y++) {
            for (int x = 0; x < s.width; x++) {
                int nx = y, ny = s.width - 1 - x;
                px[ny * nw + nx] = s.argb[y * s.width + x];
            }
        }
        return new RgbImage(nw, nh, px);
    }

    public List<Line> recognize(RgbImage img, List<Quad> boxes) throws OrtException {
        int n = boxes.size();
        RgbImage[] crops = new RgbImage[n];
        Integer[] all = new Integer[n];
        for (int i = 0; i < n; i++) { crops[i] = crop(img, boxes.get(i)); all[i] = i; }
        CtcDecoder.Result[] results = new CtcDecoder.Result[n];
        recognizeCrops(rec, decoder, crops, all, results);
        boolean third = parseq != null && parseqEnabled;
        CtcDecoder.Result[] second = new CtcDecoder.Result[n], ndl = new CtcDecoder.Result[n];
        if (third) {
            List<Integer> lines = new ArrayList<>();
            for (int i = 0; i < n; i++) if (parseqOnAllLines || results[i] == null || results[i].confidence < parseqBelow) lines.add(i);
            lines.removeIf(i -> isSurePrice(results[i]));
            parseqTried += lines.size();
            together(lines.size(), k -> ndl[lines.get(k)] = parseq.read(crops[lines.get(k)]));
        }
        if (rec2 != null) {
            // Second opinion on unsure lines, and on lines where the other two already disagree.
            List<Integer> unsure = new ArrayList<>();
            for (int i = 0; i < n; i++)
                if (results[i] == null || results[i].confidence < secondOpinionBelow
                        || vote && ndl[i] != null && results[i].confidence < voteBelow && !same(ndl[i], results[i])) unsure.add(i);
            if (!unsure.isEmpty()) recognizeCrops(rec2, decoder2, crops, unsure.toArray(new Integer[0]), second);
        }
        for (int i = 0; i < n; i++) {
            CtcDecoder.Result a = results[i], b = second[i], c = ndl[i];
            boolean rare = c != null && c.confidence >= parseqMinConfidence && hasCharacterOutside(c.text, decoder);   // 鰊: the other two cannot say it
            if (vote && !rare && b != null && c != null && a != null) {
                // Three readings: two that agree are right far more often than the most confident one.
                CtcDecoder.Result w = same(a, b) ? a : same(a, c) ? a : same(b, c) ? b : null;
                if (w != null && !w.text.isEmpty()) {
                    results[i] = new CtcDecoder.Result(w.text, Math.max(w.confidence, agreedConfidence));
                    continue;
                }
            }
            boolean wasUnsure = a == null || a.confidence < secondOpinionBelow;
            if (wasUnsure && b != null && !b.text.isEmpty() && (a == null || a.text.isEmpty() || b.confidence > a.confidence + secondOpinionMargin)) results[i] = a = b;
            if (c == null || c.text.isEmpty() || c.confidence < parseqMinConfidence) continue;
            boolean unsure = a == null || a.confidence < parseqBelow;
            // A sure PP-OCR line is only replaced when NDLOCR read a character PP-OCR cannot output at all
            // (鯵, 鰊, ヱ…): there PP-OCR is confidently wrong by construction (鰊 → 練).
            if (!unsure && !hasCharacterOutside(c.text, decoder)) continue;
            if (a == null || !c.text.equals(a.text)) parseqUsed++;
            // keep it above the line threshold: its confidence is on another scale than CTC's
            results[i] = new CtcDecoder.Result(c.text, Math.max(c.confidence, minConfidence));
        }
        List<Line> lines = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            CtcDecoder.Result r = results[i];
            if (r == null || r.text.isEmpty() || r.confidence < minConfidence) continue;
            lines.add(new Line(boxes.get(i), r.text, r.confidence, boxes.get(i).isVertical()));
        }
        return lines;
    }

    /** Runs one recogniser over the crops listed in {@code which}, batched by similar width. */
    private void recognizeCrops(OrtSession session, CtcDecoder dec, RgbImage[] crops, Integer[] which, CtcDecoder.Result[] results) throws OrtException {
        Integer[] order = which.clone();
        java.util.Arrays.sort(order, (a, b) -> Double.compare(ratio(crops[a]), ratio(crops[b])));
        int n = order.length;
        int size = Math.max(1, Math.min(REC_BATCH, (n + lanes - 1) / lanes)), parts = (n + size - 1) / size;
        together(parts, part -> {
            int start = part * size, end = Math.min(n, start + size);
            double maxRatio = 0;
            for (int k = start; k < end; k++) maxRatio = Math.max(maxRatio, ratio(crops[order[k]]));
            int recW = (int) Math.min(REC_MAX_W, Math.max(REC_MIN_W, Math.ceil(REC_H * maxRatio)));
            int bs = end - start;
            float[] input = new float[bs * 3 * REC_H * recW];
            for (int k = start; k < end; k++) fillRecInput(crops[order[k]], input, (k - start) * 3 * REC_H * recW, recW);
            try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{bs, 3, REC_H, recW});
                 OrtSession.Result res = session.run(Collections.singletonMap(session.getInputNames().iterator().next(), t))) {
                OnnxTensor out = (OnnxTensor) res.get(0);
                long[] shape = out.getInfo().getShape();
                int steps = (int) shape[1], classes = (int) shape[2];
                FloatBuffer fb = out.getFloatBuffer();
                float[] logits = new float[fb.remaining()];
                fb.get(logits);
                for (int k = start; k < end; k++) {
                    results[order[k]] = dec.decode(logits, (k - start) * steps * classes, steps, classes);
                }
            }
        });
    }

    private interface Piece { void run(int index) throws OrtException; }

    /** Runs the pieces on all lanes at once and waits for the last one; the first problem is thrown here. */
    private void together(int pieces, Piece p) throws OrtException {
        if (readers == null || pieces <= 1) {
            for (int i = 0; i < pieces; i++) p.run(i);
            return;
        }
        java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        List<java.util.concurrent.Future<?>> waiting = new ArrayList<>();
        for (int l = 0; l < Math.min(lanes, pieces); l++) waiting.add(readers.submit((java.util.concurrent.Callable<Void>) () -> {
            for (int i; (i = next.getAndIncrement()) < pieces; ) p.run(i);
            return null;
        }));
        Throwable problem = null;
        boolean interrupted = false;
        for (java.util.concurrent.Future<?> f : waiting) {
            while (true) {
                try { f.get(); } catch (InterruptedException e) { interrupted = true; next.set(pieces); continue; }   // the lanes still use the pictures: wait for them
                catch (java.util.concurrent.ExecutionException e) { problem = e.getCause(); next.set(pieces); }
                break;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (problem instanceof OrtException) throw (OrtException) problem;
        if (problem instanceof Error) throw (Error) problem;
        if (problem != null) throw new IllegalStateException(problem);
    }

    private static final java.util.regex.Pattern ONLY_PRICE = java.util.regex.Pattern.compile("[¥￥]?[0-9,，.]{2,7}円?|[0-9]{1,2}:[0-9]{2}");

    /** A price the first reader has no doubt about needs no second reading; on a menu that is half of all lines. */
    static boolean isSurePrice(CtcDecoder.Result r) { return r != null && r.confidence >= 0.98f && ONLY_PRICE.matcher(r.text).matches(); }

    /**
     * Adds a second recogniser (for example PP-OCRv6 small, which reads blurry text better but drops
     * dakuten more often) that re-reads lines the main recogniser is unsure about.
     */
    public void setSecondRecognizer(String recModelPath, InputStream dictionary, int threads) throws OrtException, IOException {
        rec2 = env.createSession(recModelPath, options(1));
        decoder2 = new CtcDecoder(readLines(dictionary));
    }

    /** Adds NDLOCR-Lite's recogniser as a further opinion on unsure lines. */
    public void setParseq(ParseqRecognizer p) {
        parseq = p;
    }

    public boolean hasSecondRecognizer() {
        return rec2 != null;
    }

    private static double ratio(RgbImage c) {
        return (double) c.width / Math.max(1, c.height);
    }

    /** Resizes to height 48 keeping the aspect ratio, normalises to [-1,1] in BGR order, pads with 0. */
    private static void fillRecInput(RgbImage c, float[] dst, int off, int recW) {
        int w = (int) Math.min(recW, Math.ceil(REC_H * ratio(c)));
        w = Math.max(1, w);
        RgbImage r = c.resize(w, REC_H);
        int plane = REC_H * recW;
        for (int y = 0; y < REC_H; y++) {
            for (int x = 0; x < w; x++) {
                int p = r.argb[y * w + x];
                int i = y * recW + x;
                dst[off + i] = ((p & 0xff) / 255f - 0.5f) / 0.5f;
                dst[off + plane + i] = (((p >> 8) & 0xff) / 255f - 0.5f) / 0.5f;
                dst[off + 2 * plane + i] = (((p >> 16) & 0xff) / 255f - 0.5f) / 0.5f;
            }
        }
    }

    /**
     * A photograph needs several hundred MB for a moment. The runtime keeps such memory for the next picture and plans it anew
     * for every size of line, 2.5 GB in the end, and the phone closes the app when the translation model is in memory too.
     * Without its own pool everything goes back at once.
     */
    static OrtSession.SessionOptions options(int threads) throws OrtException {
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(threads);
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        if (!Boolean.getBoolean("ocr.pool")) {
            o.setCPUArenaAllocator(false);
            o.setMemoryPatternOptimization(false);
        }
        return o;
    }

    @Override
    public void close() {
        if (readers != null) readers.shutdownNow();
        try { det.close(); } catch (Exception ignored) { }
        try { rec.close(); } catch (Exception ignored) { }
        if (rec2 != null) try { rec2.close(); } catch (Exception ignored) { }
        if (parseq != null) parseq.close();
    }
}
