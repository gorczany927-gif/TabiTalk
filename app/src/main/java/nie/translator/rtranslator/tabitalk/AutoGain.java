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

import java.util.Arrays;

/**
 * Software volume control for 收听. Sound from a TV, a laptop or a station loudspeaker a metre away reaches
 * the phone's microphone 30-40 dB quieter than a person talking into it, and the VOICE_RECOGNITION source
 * applies no automatic gain, so the voice detector misses it. This raises quiet sound towards a normal
 * speaking level (up to {@link #maxGain}×), based on the loud part of the last few seconds, and never clips.
 * Pure Java, unit-tested.
 */
public final class AutoGain {
    public float target = 0.08f;     // RMS the loud part of the signal is raised to (about -22 dBFS)
    public float maxGain = 24f;      // at most +27.6 dB, so silence is not blown up into hiss
    private final float[] history;
    private final float[] scratch;
    private int count, next;
    private float gain = 1f;

    /** @param windowFrames how many recent frames to look at (3 s of 32 ms frames = 94) */
    public AutoGain(int windowFrames) {
        history = new float[windowFrames];
        scratch = new float[windowFrames];
    }

    public float gain() {
        return gain;
    }

    /** Returns a louder copy of {@code frame} (16-bit PCM). */
    public short[] apply(short[] frame) {
        float r = LoudnessGate.rms(frame) / 32768f;
        history[next] = r;
        next = (next + 1) % history.length;
        if (count < history.length) count++;
        System.arraycopy(history, 0, scratch, 0, count);
        Arrays.sort(scratch, 0, count);
        float loud = Math.max(1e-4f, scratch[(int) (0.9 * (count - 1))]);
        float want = Math.max(1f, Math.min(maxGain, target / loud));
        // turn down quickly when it gets loud, turn up slowly
        gain = want < gain ? want : gain + (want - gain) * 0.05f;
        int peak = 1;
        for (short s : frame) peak = Math.max(peak, Math.abs((int) s));
        float g = Math.min(gain, 32000f / peak);
        short[] out = new short[frame.length];
        for (int i = 0; i < frame.length; i++) out[i] = (short) Math.round(frame[i] * g);
        return out;
    }

    /** Microphone level for the level bar, 0..1 on a dB scale (-65 dBFS = 0, -15 dBFS = 1). */
    public static float levelOf(short[] frame) {
        float r = LoudnessGate.rms(frame) / 32768f;
        if (r <= 0) return 0;
        double db = 20 * Math.log10(r);
        return (float) Math.max(0, Math.min(1, (db + 65) / 50));
    }
}
