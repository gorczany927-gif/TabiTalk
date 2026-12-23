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

import java.util.ArrayList;
import java.util.List;

/**
 * Scoring used by 实机测试 on the phone and by the CI gates on the desktop, so both measure the same thing.
 * Plain Java, no content leaves the phone.
 */
public final class DeviceTestScoring {
    private DeviceTestScoring() {}

    /** Removes spaces and punctuation and folds full-width digits and letters, for comparing readings. */
    public static String norm(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c >= 0xFF01 && c <= 0xFF5E) c -= 0xFEE0;           // full width → ASCII
            if (Character.isWhitespace(c) || c == 0x3000) continue;
            if ("、。，,.!?！？「」『』・-（）()…：:；;“”\"'~〜".indexOf(c) >= 0) continue;
            sb.appendCodePoint(c);
        }
        return sb.toString();
    }

    /** Edit distance over code points. */
    public static int editDistance(String a, String b) {
        int[] x = a.codePoints().toArray(), y = b.codePoints().toArray();
        int[] prev = new int[y.length + 1], cur = new int[y.length + 1];
        for (int j = 0; j <= y.length; j++) prev[j] = j;
        for (int i = 1; i <= x.length; i++) {
            cur[0] = i;
            for (int j = 1; j <= y.length; j++)
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + (x[i - 1] == y[j - 1] ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[y.length];
    }

    /** Character error rate of a recognition against its truth, after {@link #norm}. */
    public static double cer(String truth, String heard) {
        String t = norm(truth), h = norm(heard);
        if (t.isEmpty()) return h.isEmpty() ? 0 : 1;
        return editDistance(t, h) / (double) t.codePointCount(0, t.length());
    }

    /** Digits only, for comparing numbers: "1,050円" and "1050日元" both give "1050". */
    static String digitsOf(String s) {
        StringBuilder sb = new StringBuilder();
        String n = norm(s);
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
            else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') sb.append(' ');
        }
        return sb.toString().trim();
    }

    /**
     * Critical facts: "fact1;fact2" where each fact is "alt1|alt2". A fact made of digits must appear as that
     * number in the output (commas and widths ignored); any other fact must appear as text. Returns the facts
     * that are missing (empty = all kept).
     */
    public static List<String> missingFacts(String facts, String output) {
        List<String> missing = new ArrayList<>();
        if (facts == null || facts.trim().isEmpty()) return missing;
        String out = norm(output).replace(",", "");
        List<String> outNumbers = new ArrayList<>();
        for (String d : digitsOf(output.replace(",", "").replace("，", "")).split(" ")) if (!d.isEmpty()) outNumbers.add(d);
        for (String fact : facts.split(";")) {
            fact = fact.trim();
            if (fact.isEmpty()) continue;
            boolean found = false;
            for (String alt : fact.split("\\|")) {
                String a = norm(alt).replace(",", "");
                if (a.isEmpty()) continue;
                if (a.matches("[0-9]+")) { if (outNumbers.contains(a)) { found = true; break; } }
                else if (out.contains(a)) { found = true; break; }
            }
            if (!found) missing.add(fact);
        }
        return missing;
    }

    /** Simplified-Chinese-only characters that never appear in Japanese text. */
    static final String SIMPLIFIED_ONLY = "们这吗说话请问为东车门见语银钱对过还让给买卖饭馆厅时间场气关开线进头发么吧该谢您钟边离远队两样个";

    /** Characters in Japanese output that are Simplified-only hanzi (a sign the model answered in Chinese). */
    public static String simplifiedLeak(String japanese) {
        StringBuilder sb = new StringBuilder();
        if (japanese == null) return "";
        for (int i = 0; i < japanese.length(); i++) {
            char c = japanese.charAt(i);
            if (SIMPLIFIED_ONLY.indexOf(c) >= 0 && sb.indexOf(String.valueOf(c)) < 0) sb.append(c);
        }
        return sb.toString();
    }

    /** True when the Japanese reads as polite (です/ます family) — what staff expect from a customer. */
    public static boolean isPolite(String japanese) {
        String t = norm(japanese);
        String[] ends = {"です", "ます", "ません", "ください", "でした", "ました", "ませんか", "ですか", "ますか", "でしょうか", "お願いします"};
        for (String e : ends) if (t.endsWith(e)) return true;
        return t.contains("ます") || t.contains("です") || t.contains("ください");
    }
}
