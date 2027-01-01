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
public final class MenuEngine implements TranslationBatch.Many {
    /** Shown instead of a translation the check rejected. */
    public static final String UNSURE = "（没把握）";

    /** Added to a dish name the model was not sure of: it may be an invention, the Japanese decides. */
    public static final String GUESS = "（推测）";

    /** A translation model that can say how sure it was of an answer it gave a moment ago (0 to 1). */
    public interface Sure extends TranslationBatch.Engine {
        float sureOf(String text);
    }

    private final MenuDictionary dict;
    private final TranslationBatch.Engine model;
    private int modelCalls, dictionaryHits;

    public MenuEngine(MenuDictionary dict, TranslationBatch.Engine model) {
        this.dict = dict;
        this.model = model;
    }

    public synchronized int modelCalls() { return modelCalls; }
    public synchronized int dictionaryHits() { return dictionaryHits; }

    /** The answer that needs no model, or null. */
    private String known(String text) {
        MenuDictionary.Hit hit = dict.lookup(text, false);   // clear text: exact words only, no character fixing
        if (hit == null && !MenuDictionary.split(text).core.isEmpty()) hit = dict.guessUnreadable(text);   // 縦の開き: a fish name no model can read
        if (hit == null) return MenuDictionary.split(text).core.isEmpty() ? text.trim() : null;
        synchronized (this) { dictionaryHits++; }
        return withAlcohol(text, hit.chinese);
    }

    private static final Pattern ALCOHOL = Pattern.compile("サワー(?!クリーム|ドウ|種|ブレッド)|酎?ハイ(?![ぁ-んァ-ヺー一-龥])|ハイボール|カクテル(?!ソース|グラス)|モヒート|サングリア");

    /** 西柚沙瓦 does not say that there is alcohol in it; for children, drivers and people on medicine it has to. */
    static String withAlcohol(String source, String out) {
        return ALCOHOL.matcher(source).find() && !Pattern.compile("酒|威士忌|ノンアル|无醇").matcher(out + source).find() ? out.replaceFirst("(?s)(?=(\\s+[¥$0-9].*)?$)", "（含酒精）") : out;
    }

    @Override
    public String translate(String text, String from, String to) throws InterruptedException {
        String known = known(text);
        if (known != null) return known;
        MenuDictionary.Parts p = MenuDictionary.split(text);
        synchronized (this) { modelCalls++; }
        return judged(p, model.translate(p.written, from, to));
    }

    /** What the dictionary knows is reported before the model is asked for the rest. */
    @Override
    public void translateAll(java.util.List<String> texts, String from, String to, TranslationBatch.Found each) throws InterruptedException {
        java.util.List<Integer> which = new java.util.ArrayList<>();
        java.util.List<MenuDictionary.Parts> parts = new java.util.ArrayList<>();
        java.util.List<String> cores = new java.util.ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            String known = known(texts.get(i));
            if (known != null) { if (!each.found(i, known)) return; continue; }
            MenuDictionary.Parts p = MenuDictionary.split(texts.get(i));
            which.add(i);
            parts.add(p);
            cores.add(p.written);
        }
        synchronized (this) { modelCalls += cores.size(); }
        if (model instanceof TranslationBatch.Many) {
            ((TranslationBatch.Many) model).translateAll(cores, from, to, (k, out) -> each.found(which.get(k), judged(parts.get(k), out)));
        } else {
            for (int k = 0; k < cores.size(); k++) if (!each.found(which.get(k), judged(parts.get(k), model.translate(cores.get(k), from, to)))) return;
        }
    }

    private String judged(MenuDictionary.Parts p, String out) {
        if (out == null) return null;
        out = clean(out.trim());
        if (!plausible(p.core, out)) return UNSURE + p.core + p.extra;
        if (leftJapanese(out)) return UNSURE + out + p.extra;     // 星ン stays 星ン: that is no Chinese name
        boolean invented = model instanceof Sure && isGuess(p.core, out, ((Sure) model).sureOf(p.written));
        return withAlcohol(p.core, TranslationBatch.tidy(p.core, out)) + (invented ? GUESS : "") + p.extra;
    }

    /** How sure the model has to be of a short name before it is shown without a mark (measured on dictionary words, see NOTES). */
    static final float SURE_NAME = 0.62f;
    /** Names in kana only give the model no meaning to hold on to (ニラキムチ → 尼拉基姆奇): it has to be surer. */
    static final float SURE_KANA = 0.80f;
    private static final Pattern GRAMMAR = Pattern.compile("[はがをへ]|です|ます|した|して|する|から|まで|ない|ください|下さい|中$|[。！!？?、]");

    /**
     * Short names without grammar are where the model invents: チャーシューメン came out as 辣炒牛肉面. Sentences it is unsure
     * of are usually only sentences with several good translations, so they are not judged.
     */
    static boolean isGuess(String source, String out, float sure) {
        int n = source.codePointCount(0, source.length());
        return sure < (source.matches("[ぁ-んァ-ヺー・\\s]+") ? SURE_KANA : SURE_NAME) && n >= 2 && n <= 14 && !out.equals(source) && !GRAMMAR.matcher(source).find();
    }

    /** At least a third of the answer is still kana. */
    static boolean leftJapanese(String out) {
        int kana = 0, all = 0;
        for (int i = 0; i < out.length(); i++) {
            char c = out.charAt(i);
            if (c >= 'ぁ' && c <= 'ゖ' || c >= 'ァ' && c <= 'ヺ') { kana++; all++; } else if (Character.isLetter(c)) all++;
        }
        return kana > 0 && kana * 3 >= all;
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
        StringBuilder more = new StringBuilder(source);             // 2割引 may say 8折
        for (String d : nie.translator.rtranslator.voice_translation.neural_networks.translation.Discounts.inJapanese(source).values()) more.append(d);
        for (char c : source.toCharArray()) { int d = "〇一二三四五六七八九十".indexOf(c); if (d >= 0) more.append(d); }   // 三種 may say 3种
        String srcDigits = more.toString().replaceAll("[^0-9]", "");
        String outDigits = out.replaceAll("[^0-9]", "");
        for (char c : outDigits.toCharArray()) if (srcDigits.indexOf(c) < 0) return false;
        int s = source.codePointCount(0, source.length()), o = out.codePointCount(0, out.length());
        return o <= 2 * s + 4;
    }
}
