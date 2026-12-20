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
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator;

/** Blocking wrapper around the app's translator (HY-MT), for {@link TranslationBatch}. */
final class AppTranslator implements TranslationBatch.Engine {
    private final Global global;

    AppTranslator(Global global) {
        this.global = global;
    }

    @Override
    @Nullable
    public String translate(String text, String from, String to) throws InterruptedException {
        Translator translator = global.getTranslator();
        global.ensureEngineStarted();
        for (int i = 0; translator == null && i < 60 && global.getTranslatorError() == null; i++) {  // loading: wait a little
            Thread.sleep(500);
            translator = global.getTranslator();
        }
        if (translator == null) return null;
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> result = new AtomicReference<>(null);
        translator.translateQueued(text, new CustomLocale(global, from), new CustomLocale(global, to), 1,
                Global.RTranslatorMode.WALKIE_TALKIE_MODE, new Translator.TranslateListener() {
                    @Override
                    public void onTranslatedText(String textToTranslate, String translatedText, @Nullable String[] synonyms, long resultID, boolean isFinal, ResultType resultType, CustomLocale inputLanguage, CustomLocale outputLanguage) {
                        if (isFinal) {
                            result.set(translatedText);
                            done.countDown();
                        }
                    }

                    @Override
                    public void onFailure(int[] reasons, long value) {
                        done.countDown();
                    }
                });
        done.await(60, TimeUnit.SECONDS);
        return result.get();
    }
}
