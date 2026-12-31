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

package nie.translator.rtranslator.tabitalk.ocr;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/**
 * Japanese text-line recogniser of NDLOCR-Lite (National Diet Library of Japan, PARSeq-tiny, CC BY 4.0),
 * used as a second opinion on lines PP-OCR is unsure about. Its alphabet (7,141 characters) has kanji and kana
 * that PP-OCR's lacks, such as 鯵, 鰊, 鰺 and ヱ.
 * <p>Two fixed-size models as upstream: 24×256 for up to 30 characters, 24×384 for up to 50. Input: the line
 * resized to the model size (no padding, as upstream), RGB, x/127.5 − 1. Output: [1, L+1, 7142]; class 0 ends
 * the text, class i is the i-th code point of the alphabet (code points, not chars: it holds supplementary
 * characters and a U+FE0E). Confidence: product of the per-character probabilities, like upstream.
 */
public final class ParseqRecognizer implements Closeable {
    private final OrtEnvironment env;
    private final OrtSession short30, long50;
    private final int[] alphabet;

    public ParseqRecognizer(String model30, String model50, InputStream charset, int threads) throws OrtException, IOException {
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(threads);
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        short30 = env.createSession(model30, o);
        long50 = model50 != null ? env.createSession(model50, o) : null;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = charset.read(b)) > 0) buf.write(b, 0, n);
        String s = new String(buf.toByteArray(), StandardCharsets.UTF_8);
        if (s.endsWith("\n")) s = s.substring(0, s.length() - 1);
        alphabet = s.codePoints().toArray();
    }

    public int alphabetSize() {
        return alphabet.length;
    }

    /** Reads one horizontal line crop (vertical lines must already be turned, as OcrEngine.crop does). */
    public CtcDecoder.Result read(RgbImage line) throws OrtException {
        RgbImage img = line.height > line.width * 0.8 ? OcrEngine.rotateCcw(line) : line;
        double ratio = (double) img.width / Math.max(1, img.height);
        boolean useLong = ratio > 27 && long50 != null;   // roughly one character per height unit
        OrtSession s = useLong ? long50 : short30;
        int w = useLong ? 384 : 256, h = 24;
        RgbImage r = img.resize(w, h);
        float[] x = new float[3 * h * w];
        int plane = h * w;
        for (int i = 0; i < plane; i++) {
            int p = r.argb[i];
            x[i] = ((p >> 16) & 0xff) / 127.5f - 1f;
            x[plane + i] = ((p >> 8) & 0xff) / 127.5f - 1f;
            x[2 * plane + i] = (p & 0xff) / 127.5f - 1f;
        }
        try (OnnxTensor t = OnnxTensor.createTensor(env, FloatBuffer.wrap(x), new long[]{1, 3, h, w});
             OrtSession.RunOptions o = OcrEngine.lean();
                 OrtSession.Result res = s.run(Collections.singletonMap(s.getInputNames().iterator().next(), t), o)) {
            OnnxTensor out = (OnnxTensor) res.get(0);
            long[] shape = out.getInfo().getShape();
            int steps = (int) shape[1], classes = (int) shape[2];
            FloatBuffer fb = out.getFloatBuffer();
            float[] logits = new float[fb.remaining()];
            fb.get(logits);
            StringBuilder text = new StringBuilder();
            double conf = 1;
            for (int t2 = 0; t2 < steps; t2++) {
                int off = t2 * classes, best = 0;
                float max = logits[off];
                for (int c = 1; c < classes; c++) if (logits[off + c] > max) { max = logits[off + c]; best = c; }
                if (best == 0) break;
                double sum = 0;
                for (int c = 0; c < classes; c++) sum += Math.exp(logits[off + c] - max);
                conf *= 1.0 / sum;
                if (best - 1 < alphabet.length) text.appendCodePoint(alphabet[best - 1]);
            }
            String txt = text.toString();
            return new CtcDecoder.Result(txt, txt.isEmpty() ? 0f : (float) conf);
        }
    }

    @Override
    public void close() {
        try { short30.close(); } catch (Exception ignored) { }
        if (long50 != null) try { long50.close(); } catch (Exception ignored) { }
    }
}
