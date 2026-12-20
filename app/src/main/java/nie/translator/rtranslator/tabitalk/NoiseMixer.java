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

import java.util.Random;

/**
 * Makes a speech sample sound like a busy place, for the self-check and the noise tests:
 * other people talking (babble), a hall's echo (like a station or a big restaurant) and background hum,
 * mixed so that the speech is {@code snrDb} louder than everything else.
 * Pure Java so it runs in JVM unit tests.
 */
public final class NoiseMixer {
    private NoiseMixer() { }

    /** Root mean square of {@code x}. */
    static double rms(float[] x) {
        double s = 0;
        for (float v : x) s += v * v;
        return x.length == 0 ? 0 : Math.sqrt(s / x.length);
    }

    /**
     * Station-like hall: a few early reflections plus a decaying tail (~0.6 s), so words smear into each other.
     * Keeps the length of the input.
     */
    static float[] reverb(float[] x, int sampleRate, double wet) {
        float[] y = x.clone();
        int[] delaysMs = {23, 41, 67, 97, 131, 173, 229, 293, 367, 449};
        for (int k = 0; k < delaysMs.length; k++) {
            int d = delaysMs[k] * sampleRate / 1000;
            double g = wet * Math.pow(0.72, k);
            for (int i = d; i < x.length; i++) y[i] += (float) (g * x[i - d]);
        }
        return y;
    }

    /** Pink-ish noise (one-pole filtered white noise), like air conditioning or traffic. */
    static float[] hum(int n, long seed) {
        Random r = new Random(seed);
        float[] y = new float[n];
        double b = 0;
        for (int i = 0; i < n; i++) {
            b = 0.97 * b + 0.03 * r.nextGaussian();
            y[i] = (float) (b + 0.15 * r.nextGaussian());
        }
        return y;
    }

    /**
     * Speech in a busy place.
     *
     * @param speech     the sentence to recognise
     * @param talkers    other voices (any length; each is looped and started at a different place)
     * @param sampleRate sample rate of all inputs
     * @param snrDb      how much louder the speech is than babble + hum (lower = harder)
     * @param echo       0 for no echo, about 0.5 for a station hall
     */
    public static float[] busyPlace(float[] speech, float[][] talkers, int sampleRate, double snrDb, double echo, long seed) {
        int pad = sampleRate / 2;                       // half a second of noise before and after
        int n = speech.length + 2 * pad;
        float[] noise = new float[n];
        Random r = new Random(seed);
        if (talkers != null) {
            for (float[] t : talkers) {
                if (t == null || t.length == 0) continue;
                int off = r.nextInt(t.length);
                double g = 0.6 + 0.4 * r.nextDouble();
                for (int i = 0; i < n; i++) noise[i] += (float) (g * t[(i + off) % t.length]);
            }
        }
        float[] h = hum(n, seed + 1);
        double hr = rms(h), nr = rms(noise);
        double humGain = nr > 0 ? 0.35 * nr / hr : 1.0;   // hum stays below the talkers
        for (int i = 0; i < n; i++) noise[i] += (float) (humGain * h[i]);

        float[] clean = new float[n];
        System.arraycopy(speech, 0, clean, pad, speech.length);
        if (echo > 0) clean = reverb(clean, sampleRate, echo);
        double sr = rms(speech), nz = rms(noise);
        double noiseGain = nz > 0 ? sr / (nz * Math.pow(10, snrDb / 20.0)) : 0;
        float[] out = new float[n];
        double peak = 0;
        for (int i = 0; i < n; i++) {
            out[i] = (float) (clean[i] + noiseGain * noise[i]);
            peak = Math.max(peak, Math.abs(out[i]));
        }
        if (peak > 0.98) for (int i = 0; i < n; i++) out[i] = (float) (out[i] * 0.98 / peak);
        return out;
    }
}
