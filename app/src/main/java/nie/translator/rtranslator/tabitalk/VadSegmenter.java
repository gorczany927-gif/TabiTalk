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

import java.util.ArrayDeque;

/**
 * Cuts a continuous microphone stream into sentence-sized pieces for 收听 (listen mode), from the
 * per-frame speech / no-speech decisions of the Silero VAD.
 * A piece ends after {@link #endSilenceMs} of silence, or is cut at {@link #maxSegmentMs} so a long
 * announcement still gets subtitles within a few seconds. A little audio before the speech
 * started is kept, so the first syllable isn't lost; very short noises are dropped.
 * Pure Java (16-bit PCM in, float PCM out), unit-tested.
 */
public final class VadSegmenter {
    public final int sampleRate;
    public final int frameSamples;
    public int preRollMs = 300;
    public int endSilenceMs = 600;
    public int maxSegmentMs = 7000;
    public int minSpeechMs = 250;
    public int cutSearchMs = 2000;

    private final ArrayDeque<short[]> preRoll = new ArrayDeque<>();
    private final java.util.ArrayList<short[]> current = new java.util.ArrayList<>();
    private boolean inSpeech;
    /** Detected-speech frames in the piece returned last (evidence that it holds real speech). */
    public int lastVoicedFrames;
    private int speechFrames;
    private int silenceFrames;

    public VadSegmenter(int sampleRate, int frameSamples) {
        this.sampleRate = sampleRate;
        this.frameSamples = frameSamples;
    }

    private int frames(int ms) {
        return Math.max(1, (int) Math.round(ms * sampleRate / 1000.0 / frameSamples));
    }

    public boolean isInSpeech() {
        return inSpeech;
    }

    /** Feeds one frame. Returns a finished piece (float samples in [-1,1]) or null. */
    public float[] offer(short[] frame, boolean speech) {
        short[] copy = frame.clone();
        if (!inSpeech) {
            preRoll.addLast(copy);
            while (preRoll.size() > frames(preRollMs)) preRoll.removeFirst();
            if (speech) {
                inSpeech = true;
                current.addAll(preRoll);
                preRoll.clear();
                speechFrames = 1;
                silenceFrames = 0;
            }
            return null;
        }
        current.add(copy);
        if (speech) {
            speechFrames++;
            silenceFrames = 0;
        } else {
            silenceFrames++;
        }
        if (silenceFrames >= frames(endSilenceMs)) {
            return finish(false);
        }
        if (current.size() >= frames(maxSegmentMs)) {
            return cutAtQuietestPoint();
        }
        return null;
    }

    /**
     * The speaker is still talking but the piece is long: cut at the quietest moment of the last
     * {@link #cutSearchMs} (usually a breath between phrases) instead of in the middle of a word, and carry
     * the rest over into the next piece.
     */
    private float[] cutAtQuietestPoint() {
        int n = current.size();
        int from = Math.max(n / 2, n - frames(cutSearchMs));   // never carry over more than half
        int best = n - 1;
        double bestRms = Double.MAX_VALUE;
        for (int i = from; i < n - 1; i++) {
            double r = LoudnessGate.rms(current.get(i));
            if (r <= bestRms) { bestRms = r; best = i; }   // the latest of equally quiet frames
        }
        lastVoicedFrames = speechFrames;
        java.util.List<short[]> head = new java.util.ArrayList<>(current.subList(0, best + 1));
        java.util.List<short[]> tail = new java.util.ArrayList<>(current.subList(best + 1, n));
        float[] out = toFloat(head);
        current.clear();
        current.addAll(tail);
        speechFrames = Math.max(1, tail.size());
        silenceFrames = 0;
        inSpeech = true;
        return out;
    }

    /**
     * The piece so far, once per pause: the first time {@code ms} of silence have passed after enough speech. Lets the
     * caller begin recognising before it is certain that the speaker has finished. Null at any other time.
     */
    public float[] pausedPiece(int ms) {
        return inSpeech && silenceFrames == frames(ms) && speechFrames >= frames(minSpeechMs) ? toFloat(current) : null;
    }

    /** Speech frames heard in the current piece. Unchanged since a pause means that nothing was added. */
    public int voicedFrames() { return speechFrames; }

    /** Samples held back for the next piece (not yet returned). */
    public int bufferedSamples() {
        return (inSpeech ? current.size() : preRoll.size()) * frameSamples;
    }

    /** Ends the current piece now (e.g. when listening stops). */
    public float[] flush() {
        return inSpeech ? finish(false) : null;
    }

    private float[] finish(boolean continuing) {
        lastVoicedFrames = speechFrames;
        boolean enough = speechFrames >= frames(minSpeechMs);
        float[] out = enough ? toFloat(current) : null;
        current.clear();
        speechFrames = 0;
        silenceFrames = 0;
        // when cut because it was too long, the speaker is still talking: stay in speech
        inSpeech = continuing;
        if (continuing) speechFrames = 1;
        return out;
    }

    private static float[] toFloat(java.util.List<short[]> frames) {
        int n = 0;
        for (short[] f : frames) n += f.length;
        float[] out = new float[n];
        int i = 0;
        for (short[] f : frames) for (short s : f) out[i++] = s / 32768f;
        return out;
    }
}
