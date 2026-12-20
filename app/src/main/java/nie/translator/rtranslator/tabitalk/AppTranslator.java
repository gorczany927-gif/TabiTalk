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

    private static PhraseTable jaToZh, zhToJa;
    private static MenuDictionary menu;

    /** Sentence tables and the menu dictionary, loaded once; the dictionary also gives the model its hints. */
    static synchronized void loadTables(android.content.Context c) {
        if (jaToZh != null) return;
        try (java.io.InputStream in = c.getAssets().open("menu/phrases_ja_zh.tsv")) {
            jaToZh = new PhraseTable(in);
        } catch (java.io.IOException e) {
            jaToZh = new PhraseTable();
        }
        zhToJa = new PhraseTable();
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) zhToJa.add(p.chinese, p.japanese);
        try (java.io.InputStream in = c.getAssets().open("menu/ja_zh.tsv")) {
            menu = new MenuDictionary(in);
            nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.extraJaZh = menu::entriesIn;
        } catch (java.io.IOException ignored) { }
    }

    /** A fixed translation for a common sentence (shop staff, announcements, phrase book), or null. */
    static String fixedTranslation(android.content.Context c, String text, String from, String to) {
        loadTables(c);
        boolean ja = isJa(from), zh = from.startsWith("zh");
        if (ja && to.startsWith("zh")) {
            String s = jaToZh.lookup(text);
            if (s != null) return s;
            MenuDictionary.Hit h = menu != null ? menu.lookup(text, false) : null;   // a single word or a menu line
            return h != null && text.trim().length() <= 20 ? h.chinese : null;
        }
        if (zh && isJa(to)) return zhToJa.lookup(text);
        return null;
    }

    private static boolean isJa(String code) {
        return code.startsWith("ja") || code.startsWith("jpn");
    }

    @Override
    @Nullable
    public String translate(String text, String from, String to) throws InterruptedException {
        String fixed = fixedTranslation(global, text, from, to);
        if (fixed != null) return fixed;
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
