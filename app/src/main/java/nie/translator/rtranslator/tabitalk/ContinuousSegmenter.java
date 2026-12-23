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

import java.util.ArrayList;
import java.util.List;

/**
 * Cuts the microphone stream for 收听 without throwing any sound away: every frame ends up in a piece, and the
 * voice detector only decides where to cut (in a pause between sentences) and which pieces are pure silence.
 * A missed detection therefore can no longer drop half a sentence; the recogniser (ReazonSpeech, which does
 * not invent words in silence the way Whisper does) gets everything around the speech.
 * Pure Java, unit-tested.
 */
public final class ContinuousSegmenter {
    public final int sampleRate, frameSamples;
    public int minPieceMs = 2500;   // don't cut shorter than this (short pieces lose context)
    public int pauseMs = 350;       // a pause at least this long is a place to cut
    public int maxPieceMs = 28000;  // cut at the quietest moment once a piece gets this long (models take up to ~30 s)
    public int cutSearchMs = 2000;
    public int minSpeechMs = 120;
   // pieces with less detected speech than this are silence

    private final List<short[]> current = new ArrayList<>();
    private int silenceRun, speechFrames, loudFrames;
    /** Detected-speech frames in the piece returned last (evidence that it holds real speech). */
    public int lastVoicedFrames;
    /** Frames the detector heard a voice in, in the piece returned last (how long the talking was). */
    public int lastSpeechFrames;

    public ContinuousSegmenter(int sampleRate, int frameSamples) {
        this.sampleRate = sampleRate;
        this.frameSamples = frameSamples;
    }

    private int frames(int ms) {
        return Math.max(1, (int) Math.round(ms * sampleRate / 1000.0 / frameSamples));
    }

    public boolean hasSpeech() {
        return speechFrames > 0;
    }

    /** Same as {@link #offer(short[], boolean, boolean)} with every voice frame standing out from the background. */
    public float[] offer(short[] frame, boolean voice) {
        return offer(frame, voice, voice);
    }

    /**
     * Feeds one frame; returns a finished piece (float samples) or null.
     * @param voice the detector hears a voice
     * @param standsOut the voice is clearly louder than the background; a piece with hardly any such frames
     *                  is the crowd around you, not the speaker you follow, and is left out
     */
    public float[] offer(short[] frame, boolean voice, boolean standsOut) {
        current.add(frame.clone());
        if (voice) { speechFrames++; silenceRun = 0; } else silenceRun++;
        if (voice && standsOut) loudFrames++;
        int n = current.size();
        if (speechFrames == 0 && n >= frames(1000)) {          // only silence so far: keep just the last bit
            current.subList(0, n - frames(300)).clear();
            return null;
        }
        if (n >= frames(minPieceMs) && silenceRun >= frames(pauseMs)) {
            return cut(n - silenceRun / 2);                     // in the middle of the pause
        }
        if (n >= frames(maxPieceMs)) {
            int from = Math.max(n / 2, n - frames(cutSearchMs));
            int best = n - 1;
            double bestRms = Double.MAX_VALUE;
            for (int i = from; i < n - 1; i++) {
                double r = LoudnessGate.rms(current.get(i));
                if (r <= bestRms) { bestRms = r; best = i; }
            }
            return cut(best + 1);
        }
        return null;
    }

    /** Samples held back for the next piece (not yet returned). */
    public int bufferedSamples() {
        return current.size() * frameSamples;
    }

    /** Ends the current piece now (e.g. when listening stops). */
    public float[] flush() {
        return current.isEmpty() ? null : cut(current.size());
    }

    /** Sound collected so far but not yet cut, for showing words while the sentence is still going. */
    public float[] pending() {
        return loudFrames >= frames(minSpeechMs) ? toFloat(current) : null;
    }

    private float[] cut(int at) {
        List<short[]> head = new ArrayList<>(current.subList(0, at));
        int headLoud = loudFrames;   // approximate: the carried-over tail is mostly the pause
        lastVoicedFrames = headLoud;
        lastSpeechFrames = speechFrames;
        current.subList(0, at).clear();
        speechFrames = 0;
        loudFrames = 0;
        silenceRun = Math.min(silenceRun, current.size());
        return headLoud >= frames(minSpeechMs) ? toFloat(head) : null;
    }

    private static float[] toFloat(List<short[]> frames) {
        int n = 0;
        for (short[] f : frames) n += f.length;
        float[] out = new float[n];
        int i = 0;
        for (short[] f : frames) for (short s : f) out[i++] = s / 32768f;
        return out;
    }
}
