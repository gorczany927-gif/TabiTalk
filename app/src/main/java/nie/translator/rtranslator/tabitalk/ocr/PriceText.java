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

package nie.translator.rtranslator.tabitalk.ocr;

import java.text.Normalizer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prices as they are printed: ¥980, 980円, …280円, 税込￥864, and on vertical menus 一二〇〇円, 九五〇円, 千二百円.
 * A price is shown as digits and never given to the translation model (一二〇〇円 came back as words).
 * Pure Java.
 */
public final class PriceText {
    private PriceText() { }

    private static final String LEADER = "[\\s.…‥・·･:：\\-ー－—_、,]*";
    private static final Pattern PLAIN = Pattern.compile("^[(（]?(税込|税抜|税別|各)?\\s*[:：]?\\s*(?:[¥￥Y]\\s*(\\d[\\d,.]*)|(\\d[\\d,.]*)\\s*円|(\\d{1,3}[,.]\\d{3})|(\\d{3,5}))\\s*(?:円)?\\s*(?:[-－ー~]|[(（]?(税込|税抜|税別|込|別)[)）]?)?[)）]?$");
    private static final String KD = "一二三四五六七八九〇";
    private static final Pattern KANJI = Pattern.compile("^(各)?([" + KD + "OoＯ○◯0]{2,5}|[" + KD + "十百千]{2,7})円$|^(各)?([" + KD + "OoＯ○◯0]{3,4})$");
    /** A price at the end of a line that begins with something else. */
    private static final Pattern KANJI_AT_END = Pattern.compile("(?<![" + KD + "十百千])([" + KD + "][" + KD + "OoＯ○◯0]{1,4}|[" + KD + "]?[百千][" + KD + "百十]{0,5})円$");

    /** The price as digits (980円, ¥980, with 含税 where printed), or null when the text is not only a price. */
    public static String of(String text) {
        if (text == null) return null;
        String t = Normalizer.normalize(text, Normalizer.Form.NFKC).trim().replaceFirst("^" + LEADER, "").trim();
        if (t.isEmpty()) return null;
        Matcher m = PLAIN.matcher(t);
        if (m.matches()) {
            String yen = m.group(2), en = m.group(3), n = yen != null ? yen : en != null ? en : m.group(4) != null ? m.group(4) : m.group(5);
            n = number(n);
            if (n == null) return null;
            String tax = m.group(1) != null && !m.group(1).equals("各") ? m.group(1) : m.group(6);
            return ("各".equals(m.group(1)) ? "每种 " : "") + (yen != null ? "¥" + n : en != null ? n + "円" : n) + (tax == null ? "" : tax.contains("込") ? "（含税）" : "（不含税）");
        }
        m = KANJI.matcher(t);
        if (m.matches()) {
            boolean withYen = m.group(2) != null;
            long v = kanji(withYen ? m.group(2) : m.group(4));
            if (v < 10) return null;
            return (m.group(1) != null || m.group(3) != null ? "每种 " : "") + v + (withYen ? "円" : "");
        }
        return null;
    }

    public static boolean isPrice(String text) { return of(text) != null; }

    /** 1.000 and 1,000 are a thousand; 1.5 is no price. */
    private static String number(String s) {
        while (s.endsWith(".") || s.endsWith(",")) s = s.substring(0, s.length() - 1);
        if (s.matches("\\d{1,3}([.,]\\d{3})+")) return s.replace('.', ',');
        return s.matches("\\d{1,6}") ? s : null;
    }

    /** 一二〇〇 → 1200, 千二百 → 1200; -1 when it is neither. */
    static long kanji(String s) {
        long total = 0, cur = 0;
        for (char c : s.toCharArray()) {
            int d = "OoＯ○◯0〇".indexOf(c) >= 0 ? 0 : "〇一二三四五六七八九".indexOf(c);
            if (d >= 0) { cur = cur * 10 + d; continue; }
            int unit = c == '十' ? 10 : c == '百' ? 100 : c == '千' ? 1000 : 0;
            if (unit == 0) return -1;
            total += (cur == 0 ? 1 : cur) * unit;
            cur = 0;
        }
        return total + cur;
    }

    private static final Pattern AT_END = Pattern.compile("^(.*[ぁ-んァ-ヺー一-龠々)）\\]】])[\\s.…‥・·･:：]*((?:[¥￥]\\s*\\d[\\d,.]*|\\d[\\d,.]*\\s*円)(?:\\s*[(（]?(?:税込|税抜|税別)[)）]?)?)$");

    /** 「味付玉子ラーメン700円」: the price at the end of the dish's own line, or null. */
    public static String inLine(String text) {
        Matcher m = AT_END.matcher(digitsAtEnd(Normalizer.normalize(text, Normalizer.Form.NFKC).trim()));
        return m.matches() ? of(m.group(2)) : null;
    }

    /** 「生姜焼定食一二〇〇円」 → 「生姜焼定食 1200円」; text without a kanji price at its end is unchanged. */
    public static String digitsAtEnd(String text) {
        Matcher m = KANJI_AT_END.matcher(text);
        if (!m.find() || m.start() == 0) return text;
        long v = kanji(m.group(1));
        return v < 10 ? text : text.substring(0, m.start()).trim() + " " + v + "円";
    }
}
