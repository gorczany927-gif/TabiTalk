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

import androidx.annotation.Nullable;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;

/** Blocking speech recognition with the app's Whisper (upstream Recognizer). Call off the main thread. */
final class Asr {
    private Asr() { }

    static boolean isReady(Global g) {
        return g.getSpeechRecognizer() != null && g.isSpeechRecognizerInitialized();
    }

    /** Waits up to maxWaitMs for the recogniser to finish loading. */
    static boolean waitReady(Global g, long maxWaitMs) throws InterruptedException {
        g.ensureEngineStarted();
        long end = System.currentTimeMillis() + maxWaitMs;
        while (!isReady(g) && g.getSpeechRecognizerError() == null && System.currentTimeMillis() < end) Thread.sleep(300);
        return isReady(g);
    }

    /** One recognition at a time, so each waiter gets its own result (listen mode and conversation share Whisper). */
    private static final Object LOCK = new Object();

    @Nullable
    static String recognize(Global g, float[] audio16k, String languageCode) throws InterruptedException {
        SherpaAsr better = SherpaAsr.forLanguage(g, languageCode);
        if (better != null && better.isInstalled()) {
            String t = isJapanese(languageCode) ? SherpaAsr.recognizeJapanese(g, audio16k) : better.recognize(audio16k);
            if (t != null) return t;  // on failure fall back to Whisper
        }
        synchronized (LOCK) {
            return recognizeLocked(g, audio16k, languageCode);
        }
    }

    /** Whisper only (the app's own recogniser), for when a better engine is missing or failed. */
    @Nullable
    static String recognizeWhisper(Global g, float[] audio16k, String languageCode) throws InterruptedException {
        synchronized (LOCK) {
            return recognizeLocked(g, audio16k, languageCode);
        }
    }

    /** true when speech in this language goes to Whisper (no better engine downloaded). */
    static boolean usesWhisper(Global g, String languageCode) {
        SherpaAsr better = SherpaAsr.forLanguage(g, languageCode);
        return better == null || !better.isInstalled();
    }

    static boolean isJapanese(@Nullable String code) {
        return code != null && (code.startsWith("ja") || code.startsWith("jpn"));
    }

    @Nullable
    private static String recognizeLocked(Global g, float[] audio16k, String languageCode) throws InterruptedException {
        Recognizer recognizer = g.getSpeechRecognizer();
        if (recognizer == null) return null;
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> heard = new AtomicReference<>(null);
        RecognizerListener l = new RecognizerListener() {
            @Override public void onSpeechRecognizedResult(String text, CustomLocale language, double confidenceScore, boolean isFinal) {
                if (isFinal) { heard.set(text); done.countDown(); }
            }
            @Override public void onError(int[] reasons, long value) { done.countDown(); }
        };
        recognizer.addCallback(l);
        try {
            recognizer.recognize(audio16k, 1, new CustomLocale(g, languageCode));
            done.await(60, TimeUnit.SECONDS);
        } finally {
            recognizer.removeCallback(l);
        }
        String t = heard.get();
        return t == null ? null : t.trim();
    }
}
