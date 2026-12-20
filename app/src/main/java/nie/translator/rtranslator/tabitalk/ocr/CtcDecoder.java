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

import java.util.List;

/**
 * CTC greedy decoding for PP-OCR recognition output (as in PaddleOCR's CTCLabelDecode):
 * class 0 is the CTC blank, 1..n are the dictionary characters, n+1 is a space.
 */
public final class CtcDecoder {
    private final String[] chars;  // index = class id

    public CtcDecoder(List<String> dictionary) {
        chars = new String[dictionary.size() + 2];
        chars[0] = "";
        for (int i = 0; i < dictionary.size(); i++) chars[i + 1] = dictionary.get(i);
        chars[chars.length - 1] = " ";
    }

    private java.util.Set<Integer> known;

    /** true if this recogniser's alphabet has the character (code point), i.e. it could ever output it. */
    public synchronized boolean knows(int codePoint) {
        if (known == null) {
            known = new java.util.HashSet<>();
            for (String c : chars) if (c != null) c.codePoints().forEach(known::add);
        }
        return known.contains(codePoint);
    }

    public int numClasses() {
        return chars.length;
    }

    public static final class Result {
        public final String text;
        public final float confidence;
        Result(String text, float confidence) { this.text = text; this.confidence = confidence; }
    }

    /** @param logits probabilities for one line, laid out [time][classes] starting at offset. */
    public Result decode(float[] logits, int offset, int steps, int classes) {
        StringBuilder sb = new StringBuilder();
        double confSum = 0;
        int n = 0;
        int prev = -1;
        for (int t = 0; t < steps; t++) {
            int base = offset + t * classes;
            int best = 0;
            float bestP = logits[base];
            for (int c = 1; c < classes; c++) {
                float p = logits[base + c];
                if (p > bestP) { bestP = p; best = c; }
            }
            if (best != 0 && best != prev && best < chars.length) {
                sb.append(chars[best]);
                confSum += bestP;
                n++;
            }
            prev = best;
        }
        return new Result(sb.toString().trim(), n == 0 ? 0f : (float) (confSum / n));
    }
}
