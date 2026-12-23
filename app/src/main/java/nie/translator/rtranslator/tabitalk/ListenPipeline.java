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

/**
 * The listen-mode chain for one microphone frame: volume control, voice detection, background check and
 * sentence cutting. Kept apart from the Android service so it can be tested with recordings on a computer.
 */
public final class ListenPipeline {
    /** Voice detector for one 16 kHz frame (Silero on the phone, the same model through ONNX Runtime in tests). */
    public interface Vad {
        boolean isSpeech(short[] frame);
    }

    public final AutoGain gain;
    public final LoudnessGate gate;
    public final VadSegmenter segmenter;
    public final ContinuousSegmenter continuous;
    /** true: keep every sound and let the recogniser sort out silence (for ReazonSpeech); false: VAD pieces. */
    public boolean keepEverything;
    private float level;
    private long samplesIn;

    public ListenPipeline(int sampleRate, int frameSamples) {
        int perSecond = Math.max(1, sampleRate / frameSamples);
        gain = new AutoGain(3 * perSecond);
        gate = new LoudnessGate(Math.max(8, 4 * perSecond));
        gate.factor = 1.6;
        gain.maxGain = 8f;
        segmenter = new VadSegmenter(sampleRate, frameSamples);
        // Tested on recorded dialogue played from a laptop speaker, with music, with a crowd and up close
        // (ci/ListenSim.java): longer pieces cut at a pause, and a slightly longer end pause, are recognised
        // much better than 7 s hard cuts.
        segmenter.maxSegmentMs = 12000;
        segmenter.endSilenceMs = 800;
        continuous = new ContinuousSegmenter(sampleRate, frameSamples);
    }

    /** Level of the last raw frame for the level bar (0..1, dB scale). */
    public float level() {
        return level;
    }

    /** Feeds one raw frame; returns a finished piece of speech (float samples) or null. */
    public float[] offer(short[] raw, Vad vad) {
        samplesIn += raw.length;
        level = AutoGain.levelOf(raw);
        short[] frame = gain.apply(raw);
        boolean voice = vad.isSpeech(frame);
        // A sentence starts whenever the detector hears a voice, however quiet the source. Inside a sentence a
        // frame only counts as speech while it stands out from the background, so that in a crowd (or over
        // music) the end of a sentence is still found.
        boolean loud = gate.accept(frame, voice);
        if (keepEverything) return continuous.offer(frame, voice, loud);
        boolean speech = segmenter.isInSpeech() ? loud : voice;
        return segmenter.offer(frame, speech);
    }

    public float[] flush() {
        return keepEverything ? continuous.flush() : segmenter.flush();
    }

    /** Sample position (since start) where the piece returned last ends. */
    public long lastPieceEnd() {
        return samplesIn - (keepEverything ? continuous.bufferedSamples() : segmenter.bufferedSamples());
    }

    /** Milliseconds of detected speech in the piece returned last. */
    public int lastPieceVoicedMs(int sampleRate) {
        int f = keepEverything ? continuous.lastVoicedFrames : segmenter.lastVoicedFrames;
        return (int) (f * (long) segmenter.frameSamples * 1000 / sampleRate);
    }

    /** How long the detector heard talking in the piece returned last (ms). */
    public int lastPieceSpeechMs(int sampleRate) {
        int f = keepEverything ? continuous.lastSpeechFrames : segmenter.lastVoicedFrames;
        return (int) (f * (long) segmenter.frameSamples * 1000 / sampleRate);
    }

    public long samplesIn() {
        return samplesIn;
    }

    public boolean inSpeech() {
        return keepEverything ? continuous.hasSpeech() : segmenter.isInSpeech();
    }
}
