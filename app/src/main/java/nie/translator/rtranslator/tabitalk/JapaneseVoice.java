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
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import androidx.annotation.Nullable;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import nie.translator.rtranslator.tools.CustomLocale;

/**
 * TabiTalk: offline Japanese voice for phones whose system TTS has no Japanese
 * (e.g. Huawei phones without Google services). Uses sherpa-onnx with the
 * Supertonic 3 multilingual int8 model ({@link ModelCatalog#JAPANESE_VOICE}).
 */
public final class JapaneseVoice {
    private static final String TAG = "TabiTalkJaVoice";
    private static JapaneseVoice instance;

    private final File dir;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-ja-voice"));
    private final AtomicInteger generation = new AtomicInteger();  // increments on stop(): cancels queued/playing utterances
    @Nullable private OfflineTts tts;
    @Nullable private volatile AudioTrack track;
    private volatile int speakerId = 0;
    private volatile float speed = 1.0f;

    private JapaneseVoice(Context context) {
        this.dir = ModelCatalog.installDir(context, ModelCatalog.JAPANESE_VOICE);
    }

    public static synchronized JapaneseVoice get(Context context) {
        if (instance == null) instance = new JapaneseVoice(context.getApplicationContext());
        return instance;
    }

    public static boolean isJapanese(@Nullable CustomLocale locale) {
        if (locale == null || locale.getLocale() == null) return false;
        String lang = locale.getLocale().getLanguage();
        return "ja".equals(lang) || "jpn".equals(lang);
    }

    public boolean isInstalled() {
        return ModelCatalog.isInstalled(dir, ModelCatalog.JAPANESE_VOICE);
    }

    /** Loads the model if needed (takes about a second the first time). Must not be called on the main thread. */
    public synchronized OfflineTts load() {
        if (tts == null) {
            long t0 = System.currentTimeMillis();
            String d = dir.getAbsolutePath() + "/";
            OfflineTtsSupertonicModelConfig supertonic = new OfflineTtsSupertonicModelConfig(
                    d + "duration_predictor.int8.onnx",
                    d + "text_encoder.int8.onnx",
                    d + "vector_estimator.int8.onnx",
                    d + "vocoder.int8.onnx",
                    d + "tts.json",
                    d + "unicode_indexer.bin",
                    d + "voice.bin");
            OfflineTtsModelConfig model = new OfflineTtsModelConfig();
            model.setSupertonic(supertonic);
            model.setNumThreads(numThreads());
            model.setProvider("cpu");
            OfflineTtsConfig config = new OfflineTtsConfig();
            config.setModel(model);
            tts = new OfflineTts(null, config);
            Log.i(TAG, "loaded in " + (System.currentTimeMillis() - t0) + " ms, speakers " + tts.numSpeakers());
            ModelRegistry.loaded("ja_voice", ModelRegistry.mb(new java.io.File(d)), System.currentTimeMillis() - t0);
        }
        return tts;
    }

    /** Warms the model up in the background so the first sentence starts quickly. */
    public void preload() {
        if (!isInstalled()) return;
        worker.execute(() -> {
            try {
                load();
            } catch (Throwable t) {
                Log.e(TAG, "preload failed", t);
            }
        });
    }

    /** Synthesizes Japanese speech (blocking). Returns null on failure. */
    @Nullable
    public GeneratedAudio synthesize(String text) {
        try {
            Map<String, String> extra = new HashMap<>();
            extra.put("lang", "ja");
            GenerationConfig gc = new GenerationConfig(0.2f, speed, speakerId, null, 0, null, 5, extra);
            synchronized (this) {  // never generate while releaseIfIdle() frees the model
                return load().generateWithConfig(text, gc);
            }
        } catch (Throwable t) {
            Log.e(TAG, "synthesize failed", t);
            return null;
        }
    }

    /** Big cores on a typical 8-core phone; fewer on small phones. */
    static int numThreads() {
        int cpus = Runtime.getRuntime().availableProcessors();
        return cpus >= 8 ? 4 : Math.max(1, Math.min(2, cpus));
    }

    /**
     * Speaks asynchronously and reports through the same callbacks as Android's TextToSpeech,
     * so the rest of the app (TTSEngine) does not need to know which engine spoke.
     * The text is split into short pieces ({@link SpeechChunker}); the first piece starts playing
     * while the next ones are still being generated, so speech starts sooner.
     */
    public void speak(final String text, final boolean flush, final String utteranceId, @Nullable final UtteranceProgressListener listener) {
        if (flush) stop();
        final int myGeneration = generation.get();
        worker.execute(() -> {
            boolean[] started = {false};
            int result = speakNow(text, myGeneration, utteranceId, listener, started);
            if (listener == null) return;
            if (result == RESULT_DONE) listener.onDone(utteranceId);
            else if (result == RESULT_STOPPED) listener.onStop(utteranceId, started[0]);
            else listener.onError(utteranceId);
        });
    }

    private static final int RESULT_DONE = 0, RESULT_STOPPED = 1, RESULT_ERROR = 2;

    /**
     * Blocking: generates the pieces one after another and plays them through one streaming
     * AudioTrack on a separate thread. Returns RESULT_*.
     */
    private int speakNow(String text, int myGeneration, String utteranceId,
                         @Nullable UtteranceProgressListener listener, boolean[] started) {
        java.util.List<String> pieces = SpeechChunker.split(text);
        if (pieces.isEmpty()) return RESULT_DONE;
        final java.util.concurrent.LinkedBlockingQueue<float[]> queue = new java.util.concurrent.LinkedBlockingQueue<>();
        final float[] END = new float[0];
        Thread player = null;
        final int[] playResult = {RESULT_DONE};
        AudioTrack t = null;
        try {
            for (int i = 0; i < pieces.size(); i++) {
                if (myGeneration != generation.get()) { queue.add(END); return finish(player, RESULT_STOPPED); }
                GeneratedAudio audio = synthesize(pieces.get(i));
                if (audio == null || audio.getSamples() == null) { queue.add(END); return finish(player, RESULT_ERROR); }
                if (myGeneration != generation.get()) { queue.add(END); return finish(player, RESULT_STOPPED); }
                if (t == null) {
                    final int rate = audio.getSampleRate();
                    int minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
                    t = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                    .build())
                            .setAudioFormat(new AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                    .setSampleRate(rate)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                    .build())
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .setBufferSizeInBytes(Math.max(minBuf, rate * 4 / 2))
                            .build();
                    track = t;
                    t.play();
                    started[0] = true;
                    if (listener != null) listener.onStart(utteranceId);
                    final AudioTrack playing = t;
                    player = new Thread(() -> playResult[0] = playQueue(playing, rate, queue, END, myGeneration), "tabitalk-ja-player");
                    player.start();
                }
                queue.add(audio.getSamples());
            }
            queue.add(END);
            return finish(player, RESULT_DONE) == RESULT_DONE ? playResult[0] : RESULT_STOPPED;
        } catch (Throwable e) {
            Log.e(TAG, "speak failed", e);
            queue.add(END);
            finish(player, RESULT_ERROR);
            return RESULT_ERROR;
        } finally {
            track = null;
            if (t != null) {
                try { t.stop(); } catch (Throwable ignored) { }
                t.release();
            }
        }
    }

    private int finish(@Nullable Thread player, int result) {
        if (player != null) {
            try { player.join(60_000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        return result;
    }

    /** Runs on the player thread: writes pieces as they arrive, then waits until the audio has been heard. */
    private int playQueue(AudioTrack t, int rate, java.util.concurrent.BlockingQueue<float[]> queue, float[] end, int myGeneration) {
        long written = 0;
        try {
            while (true) {
                float[] samples = queue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS);
                if (myGeneration != generation.get()) return RESULT_STOPPED;
                if (samples == null) continue;
                if (samples == end) break;
                int off = 0;
                while (off < samples.length) {
                    if (myGeneration != generation.get()) return RESULT_STOPPED;
                    int n = t.write(samples, off, Math.min(4096, samples.length - off), AudioTrack.WRITE_BLOCKING);
                    if (n <= 0) return RESULT_ERROR;
                    off += n;
                }
                written += samples.length;
            }
            // playback head counts frames; wait until everything written has been heard
            long left = written - (t.getPlaybackHeadPosition() & 0xffffffffL);
            long timeoutAt = System.currentTimeMillis() + Math.max(0, left) * 1000L / rate + 1500;
            while (myGeneration == generation.get() && System.currentTimeMillis() < timeoutAt
                    && (t.getPlaybackHeadPosition() & 0xffffffffL) < written) {
                Thread.sleep(30);
            }
            return myGeneration == generation.get() ? RESULT_DONE : RESULT_STOPPED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return RESULT_STOPPED;
        } catch (Throwable e) {
            Log.e(TAG, "playback failed", e);
            return RESULT_ERROR;
        }
    }

    /** Frees the model's memory when nothing is being spoken (it reloads on the next sentence). */
    public void releaseIfIdle() {
        worker.execute(() -> {
            synchronized (JapaneseVoice.this) {
                if (tts != null && track == null) {
                    tts.release();
                    tts = null;
                    ModelRegistry.unloaded("ja_voice");
                }
            }
        });
    }

    /** Stops the current sentence and drops queued ones. */
    public void stop() {
        generation.incrementAndGet();
        AudioTrack t = track;
        if (t != null) {
            try { t.pause(); t.flush(); } catch (Throwable ignored) { }
        }
    }

    public void setSpeakerId(int id) {
        speakerId = Math.max(0, id);
    }

    public void setSpeed(float s) {
        speed = Math.max(0.5f, Math.min(2f, s));
    }
}
