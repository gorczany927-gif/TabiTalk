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
import com.k2fsa.sherpa.onnx.OfflineStream;
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig;

import java.io.File;

/**
 * Japanese speech recognition with ReazonSpeech k2 v2 (Zipformer transducer, Apache-2.0), run by sherpa-onnx.
 * On the FLEURS Japanese test set it makes about half the character errors of Whisper-small (9% vs 19%),
 * also with background voices, and runs much faster. Used for Japanese when its model is downloaded;
 * Chinese stays on the app's Whisper.
 */
public final class JapaneseAsr {
    private static final String TAG = "JapaneseAsr";
    private static JapaneseAsr instance;

    private final File dir;
    @Nullable private OfflineRecognizer recognizer;

    private JapaneseAsr(Context context) {
        dir = ModelCatalog.installDir(context, ModelCatalog.JAPANESE_ASR);
    }

    public static synchronized JapaneseAsr get(Context context) {
        if (instance == null) instance = new JapaneseAsr(context.getApplicationContext());
        return instance;
    }

    public boolean isInstalled() {
        return ModelCatalog.isInstalled(dir, ModelCatalog.JAPANESE_ASR);
    }

    /** Loads the model if needed (a second or two the first time). Not on the main thread. */
    private synchronized OfflineRecognizer load() {
        if (recognizer == null) {
            long t0 = System.currentTimeMillis();
            String d = dir.getAbsolutePath() + "/";
            OfflineTransducerModelConfig transducer = new OfflineTransducerModelConfig();
            transducer.setEncoder(d + "encoder-epoch-99-avg-1.int8.onnx");
            transducer.setDecoder(d + "decoder-epoch-99-avg-1.int8.onnx");
            transducer.setJoiner(d + "joiner-epoch-99-avg-1.int8.onnx");
            OfflineModelConfig model = new OfflineModelConfig();
            model.setTransducer(transducer);
            model.setTokens(d + "tokens.txt");
            model.setNumThreads(JapaneseVoice.numThreads());
            model.setProvider("cpu");
            OfflineRecognizerConfig config = new OfflineRecognizerConfig();
            config.setFeatConfig(new FeatureConfig());
            config.setModelConfig(model);
            config.setDecodingMethod("greedy_search");
            recognizer = new OfflineRecognizer(null, config);
            Log.i(TAG, "loaded in " + (System.currentTimeMillis() - t0) + " ms");
        }
        return recognizer;
    }

    /** Recognizes 16 kHz mono audio (blocking). Returns null on failure or when the model is missing. */
    @Nullable
    public synchronized String recognize(float[] audio16k) {
        if (!isInstalled()) return null;
        OfflineStream stream = null;
        try {
            OfflineRecognizer r = load();
            stream = r.createStream();
            // The model takes up to about 30 s; longer audio is cut into pieces.
            int max = 16000 * 28;
            StringBuilder out = new StringBuilder();
            for (int start = 0; start < audio16k.length; start += max) {
                int end = Math.min(audio16k.length, start + max);
                float[] piece = new float[end - start];
                System.arraycopy(audio16k, start, piece, 0, piece.length);
                if (start > 0) { stream.release(); stream = r.createStream(); }
                stream.acceptWaveform(piece, 16000);
                r.decode(stream);
                OfflineRecognizerResult res = r.getResult(stream);
                if (res != null && res.getText() != null) out.append(res.getText().trim());
            }
            return out.toString().trim();
        } catch (Throwable t) {
            Log.e(TAG, "recognize failed", t);
            return null;
        } finally {
            if (stream != null) stream.release();
        }
    }

    /** Frees the model when memory is low; it reloads on the next use. */
    public void releaseIfIdle() {
        new Thread(() -> {
            synchronized (JapaneseAsr.this) {
                if (recognizer != null) { recognizer.release(); recognizer = null; }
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
