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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translation of one menu or sign line for the photo and live screens:
 * the menu dictionary first, the translation model only for what it doesn't know, and a check of the
 * model's answer so that a made-up translation is not shown as if it were right.
 */
public final class MenuEngine implements TranslationBatch.Engine {
    /** Shown instead of a translation the check rejected. */
    public static final String UNSURE = "（没把握）";

    private final MenuDictionary dict;
    private final TranslationBatch.Engine model;
    private int modelCalls, dictionaryHits;

    public MenuEngine(MenuDictionary dict, TranslationBatch.Engine model) {
        this.dict = dict;
        this.model = model;
    }

    public synchronized int modelCalls() { return modelCalls; }
    public synchronized int dictionaryHits() { return dictionaryHits; }

    @Override
    public String translate(String text, String from, String to) throws InterruptedException {
        MenuDictionary.Hit hit = dict.lookup(text, false);   // clear text: exact words only, no character fixing
        if (hit != null) {
            synchronized (this) { dictionaryHits++; }
            return hit.chinese;
        }
        MenuDictionary.Parts p = MenuDictionary.split(text);
        if (p.core.isEmpty()) return text.trim();
        MenuDictionary.Hit guess = dict.guessUnreadable(text);   // 縦の開き: a fish name no model can read
        if (guess != null) {
            synchronized (this) { dictionaryHits++; }
            return guess.chinese;
        }
        synchronized (this) { modelCalls++; }
        String out = model.translate(p.core, from, to);
        if (out == null) return null;
        out = clean(out.trim());
        if (!plausible(p.core, out)) return UNSURE + p.core + p.extra;
        return TranslationBatch.tidy(p.core, out) + p.extra;
    }

    /** Dictionary only, for text the camera could not read clearly: no guessing by the model. */
    public String dictionaryOnly(String text) {
        MenuDictionary.Hit hit = dict.lookup(text, true);
        if (hit == null) hit = dict.guessUnreadable(text);
        return hit == null ? null : hit.chinese;
    }

    private static final Pattern ALTERNATIVES = Pattern.compile("^(.{1,30}?)\\s*[/／]\\s*(.{1,30})$");

    /** HY-MT sometimes answers in both scripts: "營業時間 /营业时间". Keep the second (simplified) one. */
    static String clean(String out) {
        Matcher m = ALTERNATIVES.matcher(out);
        if (m.matches()) {
            String a = m.group(1).trim(), b = m.group(2).trim();
            if (Math.abs(a.length() - b.length()) <= 2 && !a.matches(".*\\d.*")) return b;
        }
        return out;
    }

    /**
     * Rejects answers that cannot be a translation of the source: numbers that are not in the source
     * (an invented price like ¥12.00), or an answer far longer than the source (a made-up sentence).
     */
    static boolean plausible(String source, String out) {
        if (out.isEmpty()) return false;
        String srcDigits = source.replaceAll("[^0-9]", "");
        String outDigits = out.replaceAll("[^0-9]", "");
        for (char c : outDigits.toCharArray()) if (srcDigits.indexOf(c) < 0) return false;
        int s = source.codePointCount(0, source.length()), o = out.codePointCount(0, out.length());
        return o <= 2 * s + 4;
    }
}
