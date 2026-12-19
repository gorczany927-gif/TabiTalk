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
            model.setNumThreads(2);
            model.setProvider("cpu");
            OfflineTtsConfig config = new OfflineTtsConfig();
            config.setModel(model);
            tts = new OfflineTts(null, config);
            Log.i(TAG, "loaded in " + (System.currentTimeMillis() - t0) + " ms, speakers " + tts.numSpeakers());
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
            return load().generateWithConfig(text, gc);
        } catch (Throwable t) {
            Log.e(TAG, "synthesize failed", t);
            return null;
        }
    }

    /**
     * Speaks asynchronously and reports through the same callbacks as Android's TextToSpeech,
     * so the rest of the app (TTSEngine) does not need to know which engine spoke.
     */
    public void speak(final String text, final boolean flush, final String utteranceId, @Nullable final UtteranceProgressListener listener) {
        if (flush) stop();
        final int myGeneration = generation.get();
        worker.execute(() -> {
            if (myGeneration != generation.get()) {
                if (listener != null) listener.onStop(utteranceId, false);
                return;
            }
            GeneratedAudio audio = synthesize(text);
            if (audio == null || audio.getSamples() == null || audio.getSamples().length == 0) {
                if (listener != null) listener.onError(utteranceId);
                return;
            }
            if (myGeneration != generation.get()) {
                if (listener != null) listener.onStop(utteranceId, false);
                return;
            }
            if (listener != null) listener.onStart(utteranceId);
            boolean completed = play(audio.getSamples(), audio.getSampleRate(), myGeneration);
            if (listener != null) {
                if (completed) listener.onDone(utteranceId);
                else listener.onStop(utteranceId, true);
            }
        });
    }

    /** Plays float PCM and blocks until it ends or stop() is called. Returns true if it played to the end. */
    private boolean play(float[] samples, int sampleRate, int myGeneration) {
        AudioTrack t = null;
        try {
            t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(samples.length * 4)
                    .build();
            t.write(samples, 0, samples.length, AudioTrack.WRITE_BLOCKING);
            track = t;
            t.play();
            long timeoutAt = System.currentTimeMillis() + (samples.length * 1000L / sampleRate) + 2000;
            while (myGeneration == generation.get() && System.currentTimeMillis() < timeoutAt) {
                if (t.getPlaybackHeadPosition() >= samples.length) return true;
                Thread.sleep(40);
            }
            return myGeneration == generation.get();
        } catch (Throwable e) {
            Log.e(TAG, "playback failed", e);
            return false;
        } finally {
            track = null;
            if (t != null) {
                try { t.stop(); } catch (Throwable ignored) { }
                t.release();
            }
        }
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
