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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** TabiTalk: small audio helpers for the voice self-check. Pure Java, unit-tested. */
public final class AudioUtil {
    private AudioUtil() {}

    /** Linear-interpolation resampling of mono float PCM. */
    public static float[] resample(float[] in, int fromRate, int toRate) {
        if (fromRate == toRate || in.length == 0) return in.clone();
        int outLength = (int) ((long) in.length * toRate / fromRate);
        float[] out = new float[outLength];
        double step = (double) fromRate / toRate;
        for (int i = 0; i < outLength; i++) {
            double pos = i * step;
            int i0 = (int) pos;
            int i1 = Math.min(i0 + 1, in.length - 1);
            double frac = pos - i0;
            out[i] = (float) (in[i0] * (1 - frac) + in[i1] * frac);
        }
        return out;
    }

    /** Decoded WAV: mono float samples in [-1, 1] and the sample rate. */
    public static final class Wav {
        public final float[] samples;
        public final int sampleRate;

        Wav(float[] samples, int sampleRate) {
            this.samples = samples;
            this.sampleRate = sampleRate;
        }
    }

    /** Reads a 16-bit PCM WAV (mono or stereo, mixed down to mono). */
    public static Wav decodeWav(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < 12 || b.getInt(0) != 0x46464952 /* RIFF */ || b.getInt(8) != 0x45564157 /* WAVE */) {
            throw new IOException("not a WAV file");
        }
        int pos = 12;
        int sampleRate = 0, channels = 0, bits = 0, format = 0;
        while (pos + 8 <= data.length) {
            int id = b.getInt(pos);
            int size = b.getInt(pos + 4);
            int body = pos + 8;
            if (id == 0x20746d66 /* "fmt " */) {
                format = b.getShort(body) & 0xffff;
                channels = b.getShort(body + 2) & 0xffff;
                sampleRate = b.getInt(body + 4);
                bits = b.getShort(body + 14) & 0xffff;
            } else if (id == 0x61746164 /* "data" */) {
                if (format != 1 || bits != 16 || channels < 1) throw new IOException("unsupported WAV format " + format + "/" + bits + " bit");
                int length = Math.min(size, data.length - body);
                if (size < 0) length = data.length - body;  // streaming writers may leave size unset
                int frames = length / (2 * channels);
                float[] out = new float[frames];
                for (int i = 0; i < frames; i++) {
                    float sum = 0;
                    for (int c = 0; c < channels; c++) sum += b.getShort(body + (i * channels + c) * 2) / 32768f;
                    out[i] = sum / channels;
                }
                return new Wav(out, sampleRate);
            }
            pos = body + size + (size & 1);
            if (size < 0) break;
        }
        throw new IOException("WAV without data");
    }

    /**
     * Similarity between what was said and what was recognised, 0..1, comparing characters
     * and ignoring punctuation and spaces (good enough for Japanese and Chinese).
     */
    public static double similarity(String expected, String actual) {
        String a = normalize(expected), b = normalize(actual);
        if (a.isEmpty() && b.isEmpty()) return 1;
        if (a.isEmpty() || b.isEmpty()) return 0;
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        int distance = prev[b.length()];
        return Math.max(0, 1.0 - (double) distance / Math.max(a.length(), b.length()));
    }

    static String normalize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }
}
