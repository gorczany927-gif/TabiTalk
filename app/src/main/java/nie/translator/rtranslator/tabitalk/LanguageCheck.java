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

/**
 * Does the Japanese recogniser's text fit the speech it heard? ReazonSpeech only knows Japanese: an English
 * station announcement of 2–5 s comes out as 「はい」 or 「NEXTの新宿」, and it sometimes stops halfway through a
 * long Japanese sentence. Both show as too few characters for the speech, or Latin letters.
 * Measured with ci/bench3/score_langcheck.py (local replay, synthetic English voice, 2026-12-24):
 * - 540 Japanese FLEURS turns in café/street/station noise: 34 get a second opinion, SenseVoice calls none of
 *   them English; taking its longer reading 5 times moves CER 14.17% → 14.09%. Without SenseVoice 3 of 540
 *   (garbled 0 dB turns) would be labelled as not Japanese.
 * - 12 English announcements: labelled and translated 11/12 clean and 11/12 in station noise with SenseVoice;
 *   labelled 10/12 and 10/12 without it.
 */
public final class LanguageCheck {
    private LanguageCheck() { }

    /** Characters a Japanese speaker says per second of speech is about 6–9; below this the text is short. */
    static final double SHORT_RATE = 2.0;
    /** Below this it is very unlikely to be Japanese at all. */
    static final double FOREIGN_RATE = 1.25;
    static final double MIN_SECONDS = 1.2;
    static final double MIN_SECONDS_FOREIGN = 1.8;

    /** Text worth a second opinion from a multilingual recogniser. */
    public static boolean suspicious(String text, double speechSeconds) {
        if (latinLetters(text) >= 3) return true;
        // English read as katakana: 「プリーズマインドギャップ」
        if (length(text) >= 8 && katakana(text) * 10 >= length(text) * 9) return true;
        if (speechSeconds < MIN_SECONDS) return false;
        return length(text) / speechSeconds < SHORT_RATE;
    }

    /** With no second opinion: probably not Japanese, so don't translate 「はい」 for an English sentence. */
    public static boolean probablyForeign(String text, double speechSeconds) {
        int latin = latinLetters(text);
        if (latin >= 3 && latin * 2 >= length(text)) return true;
        if (length(text) <= 2 && speechSeconds >= 1.5) return true;          // 「はい」 for a whole sentence
        if (speechSeconds < MIN_SECONDS_FOREIGN) return false;
        return length(text) / speechSeconds < FOREIGN_RATE;
    }

    /** Characters that carry speech (no spaces or punctuation). */
    static int length(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            if (Character.isLetterOrDigit(c)) n++;
            i += Character.charCount(c);
        }
        return n;
    }

    static int katakana(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c >= '\u30A0' && c <= '\u30FF') n++; }
        return n;
    }

    static int latinLetters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= 'Ａ' && c <= 'Ｚ') || (c >= 'ａ' && c <= 'ｚ')) n++;
        }
        return n;
    }

    /** Label for the Chinese line, by language code from the multilingual recogniser. */
    public static String label(String lang) {
        if (lang == null) return "（听到一段话，但不像日语，可能是英语广播）";
        switch (lang) {
            case "en": return "（英语广播）";
            case "zh": return "（中文）";
            case "yue": return "（粤语）";
            case "ko": return "（韩语）";
            default: return "（听到一段话，但不像日语，可能是英语广播）";
        }
    }
}
