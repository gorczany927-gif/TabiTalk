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
import android.util.Log;

import androidx.annotation.Nullable;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.OfflineModelConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizer;
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig;
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult;
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig;
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;

import java.io.File;

/**
 * Offline speech recognition run by sherpa-onnx, one model per language, used instead of the app's
 * Whisper when downloaded. Measured on FLEURS read speech (60 clips each, character error rate,
 * clean / other voices 10 dB below / station echo 5 dB):
 * <ul>
 *   <li>Japanese, ReazonSpeech k2 v2 (Apache-2.0): 9.4% / 8.8% / 14.0% (Whisper-small 19.3% / 20.7% / 35.5%)</li>
 *   <li>Chinese, SenseVoice Small (FunASR model licence): 11.0% / 23.5% / 32.2% (Whisper-small 41.5% / 45.3% / 55.8%)</li>
 * </ul>
 * Both also run over ten times faster than Whisper-small.
 */
public final class SherpaAsr {
    private static final String TAG = "SherpaAsr";
    private static SherpaAsr japanese, chinese;

    private final File dir;
    private final ModelCatalog.Model model;
    private final boolean senseVoice;
    @Nullable private OfflineRecognizer recognizer;

    private SherpaAsr(Context context, ModelCatalog.Model model, boolean senseVoice) {
        this.model = model;
        this.senseVoice = senseVoice;
        this.dir = ModelCatalog.installDir(context, model);
    }

    public static synchronized SherpaAsr japanese(Context context) {
        if (japanese == null) japanese = new SherpaAsr(context.getApplicationContext(), ModelCatalog.JAPANESE_ASR, false);
        return japanese;
    }

    public static synchronized SherpaAsr chinese(Context context) {
        if (chinese == null) chinese = new SherpaAsr(context.getApplicationContext(), ModelCatalog.CHINESE_ASR, true);
        return chinese;
    }

    /** The model for a language code ("ja"/"jpn", "zh"/"zho"/"cmn"), or null for other languages. */
    @Nullable
    public static SherpaAsr forLanguage(Context context, @Nullable String code) {
        if (code == null) return null;
        if (code.startsWith("ja") || code.startsWith("jpn")) return japanese(context);
        if (code.startsWith("zh") || code.startsWith("cmn")) return chinese(context);
        return null;
    }

    public String engineName() {
        return senseVoice ? "SenseVoice" : "ReazonSpeech";
    }

    public boolean isInstalled() {
        return ModelCatalog.isInstalled(dir, model);
    }

    /** Loads the model if needed (a second or two the first time). Not on the main thread. */
    private synchronized OfflineRecognizer load() {
        if (recognizer == null) {
            long t0 = System.currentTimeMillis();
            String d = dir.getAbsolutePath() + "/";
            OfflineModelConfig mc = new OfflineModelConfig();
            if (senseVoice) {
                OfflineSenseVoiceModelConfig sv = new OfflineSenseVoiceModelConfig();
                sv.setModel(d + "model.int8.onnx");
                sv.setLanguage("zh");
                sv.setUseInverseTextNormalization(true);
                mc.setSenseVoice(sv);
            } else {
                OfflineTransducerModelConfig transducer = new OfflineTransducerModelConfig();
                transducer.setEncoder(d + "encoder-epoch-99-avg-1.int8.onnx");
                transducer.setDecoder(d + "decoder-epoch-99-avg-1.int8.onnx");
                transducer.setJoiner(d + "joiner-epoch-99-avg-1.int8.onnx");
                mc.setTransducer(transducer);
            }
            mc.setTokens(d + "tokens.txt");
            mc.setNumThreads(JapaneseVoice.numThreads());
            mc.setProvider("cpu");
            OfflineRecognizerConfig config = new OfflineRecognizerConfig();
            config.setFeatConfig(new FeatureConfig());
            config.setModelConfig(mc);
            config.setDecodingMethod("greedy_search");
            // Without this ReazonSpeech skips words, most of all the first ones (NOTES, round 7)
            if (!senseVoice) config.setBlankPenalty(1f);
            recognizer = new OfflineRecognizer(null, config);
            Log.i(TAG, engineName() + " loaded in " + (System.currentTimeMillis() - t0) + " ms");
            ModelRegistry.loaded(senseVoice ? "zh_asr" : "ja_asr", ModelRegistry.mb(dir), System.currentTimeMillis() - t0);
        }
        return recognizer;
    }

    /** Recognizes 16 kHz mono audio (blocking). Returns null on failure or when the model is missing. */
    @Nullable
    public synchronized String recognize(float[] audio16k) {
        if (!isInstalled()) return null;
        try {
            OfflineRecognizer r = load();
            // The models take up to about 30 s at a time; longer audio is cut into pieces.
            int max = 16000 * 28;
            StringBuilder out = new StringBuilder();
            for (int start = 0; start < audio16k.length; start += max) {
                int end = Math.min(audio16k.length, start + max);
                float[] piece = padded(audio16k, start, end, senseVoice ? 300 : 500);
                OfflineStream stream = r.createStream();
                try {
                    stream.acceptWaveform(piece, 16000);
                    r.decode(stream);
                    OfflineRecognizerResult res = r.getResult(stream);
                    if (res != null && res.getText() != null) out.append(res.getText().trim());
                } finally {
                    stream.release();
                }
            }
            return out.toString().trim();
        } catch (Throwable t) {
            Log.e(TAG, engineName() + " recognize failed", t);
            return null;
        }
    }

    /** Both models miss words that stand right at the edge of the sound: a little silence on both sides. */
    private static float[] padded(float[] audio, int from, int to, int ms) {
        int p = 16 * ms;
        float[] out = new float[to - from + 2 * p];
        System.arraycopy(audio, from, out, p, to - from);
        return out;
    }

    /** Characters the second recogniser added so far, for 实机测试 and the self-check. */
    static final java.util.concurrent.atomic.AtomicInteger ADDED = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Japanese across the counter, for 对话: ReazonSpeech, and what it left out from the SenseVoice that is open for Chinese
     * anyway, so it takes no more memory. Null when ReazonSpeech is missing or failed.
     */
    @Nullable
    static String recognizeJapanese(Context context, float[] audio16k) {
        String first = japanese(context).recognize(audio16k);
        SherpaAsr other = chinese(context);
        if (first == null || !other.isInstalled()) return first;
        return joined(first, other.recognize(audio16k), false);
    }

    static String joined(String first, @Nullable String second, boolean loudspeaker) {
        if (second == null) return first;
        String s = HeardJapanese.join(first, second, loudspeaker);
        int more = LanguageCheck.length(s) - LanguageCheck.length(first);
        if (more >= HeardJapanese.GAP) ADDED.addAndGet(more);
        return s;
    }

    @Nullable private OfflineRecognizer anyLanguage;

    /**
     * SenseVoice asked for Japanese, for 收听: it hears what ReazonSpeech leaves out, and still tells and writes
     * an English announcement. Returns {language code, text} or null. Loaded the first time it is needed and
     * freed with the other models. Only for the SenseVoice model.
     */
    @Nullable
    public synchronized String[] recognizeAnyLanguage(float[] audio16k) {
        if (!senseVoice || !isInstalled() || audio16k.length > 16000 * 28) return null;
        try {
            if (anyLanguage == null) {
                long t0 = System.currentTimeMillis();
                String d = dir.getAbsolutePath() + "/";
                OfflineSenseVoiceModelConfig sv = new OfflineSenseVoiceModelConfig();
                sv.setModel(d + "model.int8.onnx");
                sv.setLanguage("ja");
                sv.setUseInverseTextNormalization(true);
                OfflineModelConfig mc = new OfflineModelConfig();
                mc.setSenseVoice(sv);
                mc.setTokens(d + "tokens.txt");
                mc.setNumThreads(2);
                mc.setProvider("cpu");
                OfflineRecognizerConfig config = new OfflineRecognizerConfig();
                config.setFeatConfig(new FeatureConfig());
                config.setModelConfig(mc);
                config.setDecodingMethod("greedy_search");
                anyLanguage = new OfflineRecognizer(null, config);
                ModelRegistry.loaded("lang_check", ModelRegistry.mb(dir), System.currentTimeMillis() - t0);
            }
            OfflineStream stream = anyLanguage.createStream();
            try {
                stream.acceptWaveform(padded(audio16k, 0, audio16k.length, 300), 16000);
                anyLanguage.decode(stream);
                OfflineRecognizerResult res = anyLanguage.getResult(stream);
                if (res == null || res.getText() == null) return null;
                String lang = res.getLang() == null ? "" : res.getLang().replace("<|", "").replace("|>", "").trim();
                return new String[]{lang, res.getText().trim()};
            } finally {
                stream.release();
            }
        } catch (Throwable t) {
            Log.e(TAG, "language check failed", t);
            return null;
        }
    }

    /** Frees only the language-check copy (used by 收听) and keeps the main model. */
    public void releaseLanguageCheck() {
        new Thread(() -> {
            synchronized (SherpaAsr.this) {
                if (anyLanguage != null) { anyLanguage.release(); anyLanguage = null; ModelRegistry.unloaded("lang_check"); }
            }
        }, "tabitalk-asr-release").start();
    }

    /** Frees the model when memory is low; it reloads on the next use. */
    public void releaseIfIdle() {
        new Thread(() -> {
            synchronized (SherpaAsr.this) {
                if (recognizer != null) { recognizer.release(); recognizer = null; ModelRegistry.unloaded(senseVoice ? "zh_asr" : "ja_asr"); }
                if (anyLanguage != null) { anyLanguage.release(); anyLanguage = null; ModelRegistry.unloaded("lang_check"); }
            }
        }, "tabitalk-asr-release").start();
    }

    /** Warms the model up in the background so the first sentence is quick. */
    public void preload() {
        if (!isInstalled()) return;
        new Thread(() -> {
            try { load(); } catch (Throwable t) { Log.e(TAG, "preload failed", t); }
        }, "tabitalk-asr-preload").start();
    }
}
