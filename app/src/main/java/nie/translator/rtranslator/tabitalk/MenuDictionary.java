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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Japanese menu and sign words with a fixed Simplified Chinese translation (assets/menu/ja_zh.tsv).
 * A short menu line like 「ミノ」 or 「鯖の味噌煮」 has no context, and the translation model guesses
 * (哈马奇, 鲑鱼…); looked up here it is right, and instant. The lookup also:
 * <ul>
 *   <li>keeps prices and amounts as they are (¥980, 980円, $10, 6個 → 6个);</li>
 *   <li>drops the English part of a bilingual line (枝豆 Edamame $3 → 毛豆 $3);</li>
 *   <li>builds common combinations (唐揚げ定食 → 日式炸鸡套餐, 上ミノ → 上等牛瘤胃);</li>
 *   <li>can correct one misread character (ボテトフライ → ポテトフライ) when asked to.</li>
 * </ul>
 * Pure Java, so it is tested on the JVM.
 */
public final class MenuDictionary {

    /** One menu line taken apart. */
    public static final class Parts {
        /** The Japanese words to translate (no price, no English, no spaces). */
        public final String core;
        /** Kept unchanged after the translation, e.g. " ¥980" or "（6个）". Empty if none. */
        public final String extra;
        Parts(String core, String extra) { this.core = core; this.extra = extra; }
    }

    /** A dictionary answer. */
    public static final class Hit {
        public final String chinese;
        /** The Japanese the answer is for; differs from the photo's text when a misread character was fixed. */
        public final String japanese;
        public final boolean corrected;
        Hit(String chinese, String japanese, boolean corrected) { this.chinese = chinese; this.japanese = japanese; this.corrected = corrected; }
    }

    private final Map<String, String> words = new HashMap<>();
    private final List<String> keys = new ArrayList<>();

    public MenuDictionary(InputStream tsv) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(tsv, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String ja = normalize(line.substring(0, tab)), zh = line.substring(tab + 1).trim();
                if (ja.isEmpty() || zh.isEmpty()) continue;
                if (words.put(ja, zh) == null) keys.add(ja);
            }
        }
    }

    public int size() { return words.size(); }

    /** Entries as {japanese, chinese}, longest first: hints for the translation model. */
    public List<String[]> entriesIn(String text) {
        String t = normalize(text);
        List<String[]> out = new ArrayList<>();
        for (String k : keys) if (k.length() >= 2 && t.contains(k)) out.add(new String[]{k, words.get(k)});
        out.sort((a, b) -> b[0].length() - a[0].length());
        List<String[]> kept = new ArrayList<>();
        for (String[] e : out) {
            boolean inside = false;
            for (String[] k : kept) if (k[0].contains(e[0])) { inside = true; break; }
            if (!inside) kept.add(e);
            if (kept.size() >= 6) break;
        }
        return kept;
    }

    static String normalize(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.isWhitespace(c) || c == '・' || c == '･') continue;
            sb.append(c);
        }
        return sb.toString();
    }

    // ---------- taking a line apart ----------

    private static final Pattern PRICE = Pattern.compile(
            "(?:[¥$€£]\\s*\\d[\\d,]*(?:\\.\\d+)?|\\d[\\d,]*(?:\\.\\d+)?\\s*(?:円|yen)(?:\\s*[(（]?税込[)）]?)?|S\\s?\\d{1,3}(?:\\.\\d{2})?(?![\\d,]))\\s*$");
    private static final Pattern AMOUNT = Pattern.compile("[(（]?\\s*(\\d+)\\s*(個|本|枚|貫|人前|皿|杯|g|グラム|ml|切れ|ピース|P)\\s*[)）]?");
    private static final Pattern LATIN_WORDS = Pattern.compile("(?:\\b[A-Za-z][A-Za-z'&./-]*\\b[\\s,]*)+");
    private static final Pattern LEADING_MARK = Pattern.compile("^[\\s●○■□◆◇★☆※・\\-－—*＊#＃>＞]+|^\\d{1,2}[.．、)）]\\s*");

    static boolean hasJapanese(String s) {
        for (int i = 0; i < s.length(); i++) {
            Character.UnicodeBlock b = Character.UnicodeBlock.of(s.charAt(i));
            if (b == Character.UnicodeBlock.HIRAGANA || b == Character.UnicodeBlock.KATAKANA
                    || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) return true;
        }
        return false;
    }

    static String unit(String u) {
        switch (u) {
            case "個": return "个";
            case "本": return "串";
            case "枚": return "片";
            case "貫": return "贯";
            case "人前": return "人份";
            case "皿": return "盘";
            case "切れ": return "块";
            case "ピース": case "P": return "块";
            case "グラム": return "g";
            default: return u;
        }
    }

    /** Splits a menu line into the words to translate and the price/amount to keep. */
    public static Parts split(String line) {
        String t = Normalizer.normalize(line, Normalizer.Form.NFKC).trim();
        t = LEADING_MARK.matcher(t).replaceFirst("");
        StringBuilder extra = new StringBuilder();
        Matcher m = PRICE.matcher(t);
        if (m.find() && m.start() > 0) {
            String p = m.group().trim();
            if (p.startsWith("S")) p = "$" + p.substring(1).trim();   // OCR reads $ as S on English menus
            extra.append(' ').append(p);
            t = t.substring(0, m.start()).trim();
        }
        Matcher a = AMOUNT.matcher(t);
        if (a.find() && hasJapanese(t)) {
            extra.insert(0, "（" + a.group(1) + unit(a.group(2)) + "）");
            t = (t.substring(0, a.start()) + t.substring(a.end())).trim();
        }
        if (hasJapanese(t)) t = LATIN_WORDS.matcher(t).replaceAll(" ").trim();
        return new Parts(normalize(t), extra.toString());
    }

    // ---------- lookup ----------

    private static final String[][] SUFFIXES = {
            {"盛り合わせ", "拼盘"}, {"盛合せ", "拼盘"}, {"盛り", "拼盘"}, {"定食", "套餐"}, {"セット", "套餐"}, {"御膳", "套餐"},
            {"丼", "盖饭"}, {"ラーメン", "拉面"}, {"うどん", "乌冬面"}, {"そば", "荞麦面"}, {"サラダ", "沙拉"},
            {"焼き", "（烤）"}, {"焼", "（烤）"}, {"揚げ", "（炸）"}, {"フライ", "（炸）"}, {"天", "天妇罗"}, {"刺し", "刺身"},
            {"寿司", "寿司"}, {"巻", "卷"}, {"汁", "汤"}, {"鍋", "锅"}, {"アイス", "冰淇淋"}, {"ジュース", "汁"}, {"茶", "茶"}};
    private static final String[][] PREFIXES = {{"特上", "特级"}, {"上", "上等"}, {"大盛り", "大份"}, {"厚切り", "厚切"}, {"国産", "日本产"}, {"和牛", "和牛"}};

    /** Exact or composed answer for a core (see {@link #split}); null if unknown. */
    public String exact(String core) {
        if (core.isEmpty()) return null;
        String w = words.get(core);
        if (w != null) return w;
        for (String[] s : SUFFIXES) {
            if (core.length() > s[0].length() && core.endsWith(s[0])) {
                String stem = core.substring(0, core.length() - s[0].length());
                if (stem.endsWith("の")) stem = stem.substring(0, stem.length() - 1);
                String z = words.get(stem);
                if (z != null) return z + s[1];
            }
        }
        for (String[] p : PREFIXES) {
            if (core.length() > p[0].length() && core.startsWith(p[0])) {
                String z = exact(core.substring(p[0].length()));
                if (z != null) return p[1] + z;
            }
        }
        return null;
    }

    /**
     * Looks a whole menu line up. With {@code allowFix}, a line of 4+ characters may differ from a dictionary
     * word by one character (OCR misreads), and only when exactly one word is that close.
     */
    public Hit lookup(String line, boolean allowFix) {
        Parts p = split(line);
        if (p.core.isEmpty()) return null;
        String z = exact(p.core);
        if (z != null) return new Hit(z + p.extra, p.core, false);
        if (!allowFix || p.core.length() < 4) return null;
        String best = null;
        for (String k : keys) {
            if (k.length() < 4 || Math.abs(k.length() - p.core.length()) > 1 || distance(k, p.core) > 1) continue;
            if (best != null && !words.get(best).equals(words.get(k))) return null;   // two different words fit
            best = k;
        }
        if (best == null) return null;
        return new Hit(words.get(best) + p.extra, best, true);
    }

    static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
}
