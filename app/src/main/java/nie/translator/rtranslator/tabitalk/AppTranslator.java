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
final class AppTranslator implements MenuEngine.Sure {
    private final Global global;

    AppTranslator(Global global) {
        this.global = global;
    }

    private static final java.util.Map<String, String> recent = new java.util.LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, String> e) { return size() > 300; }
    };

    private static final java.util.Map<String, Float> sureness = new java.util.LinkedHashMap<String, Float>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Float> e) { return size() > 300; }
    };

    @Override public float sureOf(String text) {
        synchronized (sureness) { Float f = sureness.get(text); return f == null ? 1f : f; }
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
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) PhraseBook.addTo(zhToJa, p);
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
        return translate(text, from, to, null);
    }

    /**
     * Same, with the words handed over while they are being written. {@code partial} runs on the translating thread and
     * returns false when the answer is no longer wanted; the result is null then.
     */
    @Nullable
    public String translate(String text, String from, String to, @Nullable Translator.Partial partial) throws InterruptedException {
        String fixed = fixedTranslation(global, text, from, to);
        if (fixed != null) return fixed;
        // announcements and menu lines repeat: the same words get the same answer at once
        // the model chosen, not the one still open: after a switch the old one stays open until the next sentence
        String key = (HyModel.usesNew(global) ? "3" : "1") + from + '>' + to + '\n' + text;
        synchronized (recent) {
            String known = recent.get(key);
            if (known != null) return known;
        }
        long t0 = System.currentTimeMillis();
        String out = model(text, from, to, partial == null ? null : t -> partial.onText(tidy(t, to, false)));
        if (out != null) out = tidy(out, to, true);
        if (out != null && isJa(from)) {
            // Critical facts: every number of the source must be in the Chinese. If one is missing, translate
            // again without dictionary hints; if it is still missing, say so instead of hiding it.
            java.util.List<String> missing = missingNumbers(text, out);
            if (!missing.isEmpty()) {
                nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.noHintsFor.add(text);
                String again;
                try {
                    again = model(text, from, to, null);
                    if (again != null) again = tidy(again, to, true);
                } finally {
                    nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.noHintsFor.remove(text);
                }
                if (again != null && missingNumbers(text, again).size() < missing.size()) out = again;
                missing = missingNumbers(text, out);
                if (!missing.isEmpty()) out = out + "（没把握：原文里的数字 " + String.join("、", missing) + "）";
            }
        }
        if (out != null && from.startsWith("zh") && isJa(to)) out = checkedJapanese(text, out, from, to);
        Timings.record(isJa(from) ? "mt_ja_zh" : "mt_zh_ja", System.currentTimeMillis() - t0);
        if (out != null && !out.endsWith("…（只译了一部分）")) synchronized (recent) { recent.put(key, out); }
        return out;
    }

    private static final java.util.Map<String, String> warnings = new java.util.LinkedHashMap<String, String>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, String> e) { return size() > 100; }
    };

    /** What is wrong with the Japanese given for this Chinese sentence, in Chinese for the owner; null when no rule objects. */
    @Nullable
    static String warningFor(String chinese) {
        synchronized (warnings) { return warnings.get(chinese); }
    }

    /**
     * The owner cannot read the Japanese, so the app looks for them: every number still there, a no still a no, no Chinese
     * characters left in it. If not, the sentence is put more plainly and translated once more; what is still wrong is said.
     */
    private String checkedJapanese(String chinese, String out, String from, String to) throws InterruptedException {
        String wrong = FactCheck.warning(chinese, out);
        if (wrong != null) {
            nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.noHintsFor.add(chinese);
            String again;
            String plainer = FactCheck.plainer(chinese);
            try {
                again = model(plainer, from, to, null);
                if (again != null) again = tidy(again, to, true);
            } finally {
                nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.noHintsFor.remove(chinese);
            }
            String still = again == null ? wrong : FactCheck.warning(chinese, again);
            if (still == null) { out = again; wrong = null; }
        }
        synchronized (warnings) { if (wrong == null) warnings.remove(chinese); else warnings.put(chinese, wrong); }
        return out;
    }

    /**
     * What the other person reads, back in Chinese; null when it could not be done. {@code wanted} is asked while the words
     * come, so a new sentence never waits for this.
     */
    @Nullable
    String backToChinese(String japanese, java.util.function.BooleanSupplier wanted) throws InterruptedException {
        return translate(japanese, "jpn", "zho", t -> wanted.getAsBoolean());
    }

    private static final java.util.regex.Pattern GAP_IN_CHINESE = java.util.regex.Pattern.compile("(?<=[\\p{IsHan}，。、！？（）：；“”])[ \u3000]+(?=[\\p{IsHan}，。、！？（）：；“”])");

    /** Small slips of the model that a rule can mend without touching the meaning. */
    static String tidy(String out, String to, boolean whole) {
        String s = out.trim();
        if (to.startsWith("zh")) {
            s = GAP_IN_CHINESE.matcher(s).replaceAll("");       // 今日内 吃
            s = s.replace("请请", "请");
        } else if (isJa(to) && whole && s.matches("(?s).*[をは]")) {
            s += s.endsWith("を") ? "お願いします。" : "？";      // もう一杯同じものを
        }
        if (isJa(to)) s = s.replace("ご飢", "ご飯");             // one stroke group away in the model's vocabulary
        return s;
    }

    /** Numbers in the Japanese (kanji numbers before counters included) that the Chinese does not contain. */
    static java.util.List<String> missingNumbers(String japanese, String chinese) {
        String src = nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.kanjiNumbersToDigits(japanese);
        String facts = DeviceTestScoring.digitsOf(src).replace(' ', ';');
        java.util.List<String> missing = new java.util.ArrayList<>(DeviceTestScoring.missingFacts(facts, chinese));
        // 一人 / 1人 / 一品 come out as 每人, 每位, 一种: a one in words is not a lost number
        if (missing.contains("1") && chinese.matches("(?s).*[每一单].*")) missing.remove("1");
        return missing;
    }

    @Nullable
    private String model(String text, String from, String to, @Nullable Translator.Partial partial) throws InterruptedException {
        Translator translator = global.getTranslator();
        global.ensureEngineStarted();
        for (int i = 0; translator == null && i < 60 && global.getTranslatorError() == null; i++) {  // loading: wait a little
            Thread.sleep(500);
            translator = global.getTranslator();
        }
        if (translator == null) return null;
        if (translator.hasFastPath()) {
            try {
                float[] sure = isJa(from) && text.length() <= 14 ? new float[]{1f} : null;    // names on menus and signs
                Translator.SURE.set(sure);
                String out = translator.translateNow(text, new CustomLocale(global, from), new CustomLocale(global, to), partial);
                if (sure != null) synchronized (sureness) { sureness.put(text, sure[0]); }
                return out;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                android.util.Log.e("AppTranslator", "fast path", e);   // fall through to the upstream way
            } finally {
                Translator.SURE.remove();
            }
        }
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> result = new AtomicReference<>(null), soFar = new AtomicReference<>(null);
        final java.util.concurrent.atomic.AtomicLong lastWord = new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
        translator.translateQueued(text, new CustomLocale(global, from), new CustomLocale(global, to), 1,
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
    }
}
