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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Whole sentences a traveller hears or says, with a fixed translation: shop staff (何名様ですか),
 * station announcements (次は新宿、新宿です), and the phrase book. The translation model gets some of
 * these badly wrong (何名様ですか → 请问您叫什么名字呢？), and they are the sentences heard most often.
 * Speech recognition rarely returns the exact text, so a sentence matches when only a few characters
 * differ (about one in eight), but never when the difference is a number (一位 vs 两位).
 * Pure Java, tested on the JVM.
 */
public final class PhraseTable {
    private final List<String[]> pairs = new ArrayList<>();   // {normalized source, target}

    public PhraseTable() { }

    public PhraseTable(InputStream tsv) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(tsv, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab > 0) add(line.substring(0, tab), line.substring(tab + 1).trim());
            }
        }
    }

    public void add(String source, String target) {
        String n = normalize(source);
        if (n.length() >= 2 && !target.isEmpty()) pairs.add(new String[]{n, target});
    }

    /**
     * A sentence of the owner: only the very words count, because one letter changes what is meant (这里面有芒果吗 / 苹果吗) and
     * the owner could not see from the Japanese that it was changed. Little words around it do not matter.
     */
    public void addExact(String source, String target) {
        String n = core(normalize(source));
        if (n.length() >= 2 && !target.isEmpty()) exact.putIfAbsent(n, target);
    }

    private final java.util.Map<String, String> exact = new java.util.HashMap<>();

    static String core(String n) {
        String s = n.replaceFirst("^(请问一下|请问|那个|麻烦|嗯)(?=..)", "").replaceFirst("(?<=..)[啊呀呢哦]$", "");
        return s.isEmpty() ? n : s;
    }

    public int size() { return pairs.size() + exact.size(); }

    static String normalize(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(c);
        }
        return sb.toString();
    }

    private static final Pattern NEXT_STATION = Pattern.compile("^次は(.{1,8}?)(?:、|,|\\s)?(?:\\1)?です[。.]?$");
    private static final String NUMERALS = "0123456789〇一二三四五六七八九十百千万";

    /** The fixed translation of {@code sentence}, or null. */
    public String lookup(String sentence) {
        if (sentence == null) return null;
        String t = Normalizer.normalize(sentence, Normalizer.Form.NFKC).trim();
        Matcher m = NEXT_STATION.matcher(t.replace(" ", ""));
        if (m.matches()) return "下一站是" + m.group(1);
        String n = normalize(t);
        if (n.length() < 2) return null;
        String same = exact.get(core(n));
        if (same != null) return same;
        String best = null;
        int bestD = Integer.MAX_VALUE;
        for (String[] p : pairs) {
            int allowed = Math.max(p[0].length(), n.length()) / 8;
            if (Math.abs(p[0].length() - n.length()) > allowed) continue;
            int d = allowed == 0 ? (p[0].equals(n) ? 0 : 1) : distance(p[0], n);
            if (d > allowed || d >= bestD) continue;
            if (d > 0 && differsInNumbers(p[0], n)) continue;
            best = p[1];
            bestD = d;
            if (d == 0) break;
        }
        return best;
    }

    /** True if the characters that differ include a number (二人 vs 一人): a near match then means something else. */
    static boolean differsInNumbers(String a, String b) {
        StringBuilder da = new StringBuilder(), db = new StringBuilder();
        for (char c : a.toCharArray()) if (NUMERALS.indexOf(c) >= 0) da.append(c);
        for (char c : b.toCharArray()) if (NUMERALS.indexOf(c) >= 0) db.append(c);
        return !da.toString().equals(db.toString());
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
}
