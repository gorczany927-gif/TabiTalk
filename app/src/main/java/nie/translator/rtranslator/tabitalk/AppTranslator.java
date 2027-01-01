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

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Ask;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.HyRunner;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.Translator;

/** {@link Interpreter} on this phone: waits for the model to load, and uses the slower upstream way when the quick one does not open. */
final class AppTranslator implements MenuEngine.Sure, TranslationBatch.Many {
    private final Global global;
    private static Interpreter interpreter;
    private static TranslationStore store;

    private final Interpreter own;

    AppTranslator(Global global) { this(global, interpreter(global)); }
    private AppTranslator(Global global, Interpreter own) { this.global = global; this.own = own; }

    /** For the tests in the app: answers kept from before would say nothing about the speed. */
    static AppTranslator fresh(Global g) { return new AppTranslator(g, interpreter(g).fresh()); }

    /** Sentence tables and the menu dictionary, loaded once; the dictionary also gives the model its hints. */
    private static synchronized Interpreter interpreter(Global g) {
        if (interpreter != null) return interpreter;
        PhraseTable jaToZh, zhToJa = new PhraseTable();
        try (java.io.InputStream in = g.getAssets().open("menu/phrases_ja_zh.tsv")) {
            jaToZh = new PhraseTable(in);
        } catch (java.io.IOException e) {
            jaToZh = new PhraseTable();
        }
        for (PhraseBook.Group p : PhraseBook.GROUPS) for (PhraseBook.Phrase x : p.phrases) PhraseBook.addTo(zhToJa, x);
        MenuDictionary menu = null;
        try (java.io.InputStream in = g.getAssets().open("menu/ja_zh.tsv")) {
            menu = new MenuDictionary(in);
            TravelGlossary.extraJaZh = menu::entriesIn;
        } catch (java.io.IOException ignored) { }
        store = new TranslationStore(new java.io.File(ModelCatalog.rootDir(g), "translations.tsv"), Integer.toString(nie.translator.rtranslator.BuildConfig.VERSION_CODE));
        return interpreter = new Interpreter(new Phone(g), jaToZh, zhToJa, menu, store);
    }

    /** Forgets what was translated before; goes with clearing the history. */
    static synchronized void forgetAll(android.content.Context c) {
        if (interpreter != null) interpreter.forget();
        if (store != null) store.clear(); else TranslationStore.delete(new java.io.File(ModelCatalog.rootDir(c), "translations.tsv"));
    }

    /** The translation kept for a common sentence, or null when the model is needed. */
    @Nullable String fixed(String text, String from, String to) { return own.fixed(text, from, to); }

    @Override public float sureOf(String text) { return own.sureOf(text); }

    @Override
    @Nullable
    public String translate(String text, String from, String to) throws InterruptedException {
        return translate(text, from, to, null, null);
    }

    /**
     * Same, with what was said before and with the words handed over while they are being written. {@code partial} runs on the
     * translating thread and returns false when the answer is no longer wanted; the result is null then.
     */
    @Nullable
    String translate(String text, String from, String to, @Nullable Turns before, @Nullable HyRunner.Partial partial) throws InterruptedException {
        long t0 = System.currentTimeMillis();
        String out = own.translate(text, from, to, before, partial);
        if (out != null) Timings.record(Interpreter.isJa(from) ? "mt_ja_zh" : "mt_zh_ja", System.currentTimeMillis() - t0);
        return out;
    }

    @Override
    public void translateAll(List<String> texts, String from, String to, TranslationBatch.Found each) throws InterruptedException {
        own.translateAll(texts, from, to, each::found);
    }

    /** What is wrong with the Japanese given for this Chinese sentence, in Chinese for the owner; null when no rule objects. */
    @Nullable String warningFor(String chinese) { return own.warningFor(chinese); }

    /** What the other person reads, back in Chinese; null when it could not be done. {@code wanted} is asked while the words
     * come, so a new sentence never waits for this. */
    @Nullable
    String backToChinese(String japanese, java.util.function.BooleanSupplier wanted) throws InterruptedException {
        return translate(japanese, "jpn", "zho", null, t -> wanted.getAsBoolean());
    }

    /** While someone is still speaking: computes everything the next sentence of this direction will begin with. */
    void warm(String from, String to, @Nullable Turns before) {
        Translator t = global.getTranslator();
        if (t != null && t.hasFastPath()) t.warm(Interpreter.ahead(from, to, before));
    }

    private static final class Phone implements Interpreter.Model {
        private final Global global;
        Phone(Global g) { global = g; }

        // the model chosen, not the one still open: after a switch the old one stays open until the next sentence
        @Override public String name() { return HyModel.usesNew(global) ? "3" : "1"; }

        @Nullable
        private Translator loaded() throws InterruptedException {
            Translator translator = global.getTranslator();
            global.ensureEngineStarted();
            for (int i = 0; translator == null && i < 60 && global.getTranslatorError() == null; i++) {  // loading: wait a little
                Thread.sleep(500);
                translator = global.getTranslator();
            }
            return translator;
        }

        @Override
        public void runAll(List<Ask> asks, HyRunner.Each each) throws InterruptedException {
            Translator translator = loaded();
            boolean[] seen = new boolean[asks.size()], stopped = {false};
            if (translator != null && translator.hasFastPath()) {
                try {
                    translator.translateNow(asks, (i, a) -> { seen[i] = true; return !(stopped[0] = !each.done(i, a)); });
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    android.util.Log.e("AppTranslator", "together", e);      // what is missing is done one by one
                }
            }
            for (int i = 0; i < seen.length && !stopped[0]; i++) {
                if (seen[i]) continue;
                asks.get(i).answer = run(asks.get(i), null);
                stopped[0] = !each.done(i, asks.get(i));
            }
        }

        @Override
        @Nullable
        public String run(Ask ask, @Nullable HyRunner.Partial partial) throws InterruptedException {
            Translator translator = loaded();
            if (translator == null) return null;
            if (translator.hasFastPath()) {
                try {
                    return translator.translateNow(ask, partial);
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    android.util.Log.e("AppTranslator", "fast path", e);   // fall through to the upstream way
                }
            }
            return slowly(translator, ask);
        }

        private String slowly(Translator translator, Ask ask) throws InterruptedException {
            final CountDownLatch done = new CountDownLatch(1);
            final AtomicReference<String> result = new AtomicReference<>(null), soFar = new AtomicReference<>(null);
            final java.util.concurrent.atomic.AtomicLong lastWord = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
            if (ask.noHints) TravelGlossary.noHintsFor.add(ask.text);
            try {
                translator.translateQueued(ask.text, new CustomLocale(global, ask.from), new CustomLocale(global, ask.to), 1,
                        Global.RTranslatorMode.WALKIE_TALKIE_MODE, new Translator.TranslateListener() {
                            @Override
                            public void onTranslatedText(String textToTranslate, String translatedText, @Nullable String[] synonyms, long resultID, boolean isFinal, ResultType resultType, CustomLocale inputLanguage, CustomLocale outputLanguage) {
                                lastWord.set(System.currentTimeMillis());
                                soFar.set(translatedText);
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
                // a long notice on a slow phone takes more than a minute: wait as long as words keep coming, give up after a minute of silence
                long started = System.currentTimeMillis();
                while (!done.await(500, TimeUnit.MILLISECONDS)) {
                    long now = System.currentTimeMillis();
                    if (now - lastWord.get() > 60_000 || now - started > 300_000) {
                        String part = soFar.get();
                        return part == null || part.trim().isEmpty() ? null : part.trim() + "…（只译了一部分）";
                    }
                }
                return result.get();
            } finally {
                if (ask.noHints) TravelGlossary.noHintsFor.remove(ask.text);
            }
        }
    }
}
