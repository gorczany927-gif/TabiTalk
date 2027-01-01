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
        /** The same words as they stand on the paper, for the translation model: a space or a ・ parts two things. */
        public final String written;
        Parts(String core, String extra, String written) { this.core = core; this.extra = extra; this.written = written; }
    }

    /** A dictionary answer. */
    public static final class Hit {
        public final String chinese;
        /** The Japanese the answer is for; differs from the photo's text when a misread character was fixed. */
        public final String japanese;
        public final boolean corrected;
        Hit(String chinese, String japanese, boolean corrected) { this.chinese = chinese; this.japanese = japanese; this.corrected = corrected; }
    }

    /** Translation when the word stands alone. */
    private final Map<String, String> words = new HashMap<>();
    /** For 做法 (m): template with {} for the food before it. */
    private final Map<String, String> templates = new HashMap<>();
    /** Modifiers (p) like 炙り, 季節の: their Chinese goes where they stand. */
    private final Map<String, String> modifiers = new HashMap<>();
    private final List<String> keys = new ArrayList<>();
    private int maxKeyLength = 1;

    public MenuDictionary(InputStream tsv) throws IOException {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(tsv, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String[] cols = line.split("\t");
                String ja = normalize(cols[0]), zh = cols.length > 1 ? cols[1].trim() : "";
                if (ja.isEmpty() || zh.isEmpty()) continue;
                String kind = cols.length > 2 ? cols[2].trim() : "";
                String alone = cols.length > 3 && !cols[3].trim().isEmpty() ? cols[3].trim() : zh.replace("{}", "");
                if ("m".equals(kind) && zh.contains("{}")) {
                    templates.put(ja, zh);
                } else if ("p".equals(kind)) {
                    modifiers.put(ja, zh);
                } else {
                    alone = zh;
                }
                if (words.put(ja, alone) == null) keys.add(ja);
                maxKeyLength = Math.max(maxKeyLength, ja.length());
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
    private static final Pattern LATIN_WORDS = Pattern.compile("(?:\\b[A-Za-z][A-Za-z'&./-]{2,}\\b[\\s,]*)+");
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

    /** Edamame behind 枝豆 says it again in English; SIM, Type-C, VAIO and a word grown into the Japanese do not. */
    private static boolean isEnglish(String t, Matcher l) {
        String w = l.group().trim();
        boolean apart = (l.start() == 0 || !isJapaneseLetter(t.charAt(l.start() - 1))) && (l.end() >= t.length() || l.group().endsWith(" ") || !isJapaneseLetter(t.charAt(l.end())));
        boolean spelled = w.matches(".*[a-z]{2}.*") && !w.matches("[A-Za-z]+-[A-Z0-9]+") || w.matches("[A-Z]{3,}( [A-Z&]{2,})+") || w.length() >= 5 && w.matches("[A-Z]+");
        return apart && spelled;
    }

    private static boolean isJapaneseLetter(char c) { return c >= '\u3040' && c <= '\u30ff' || c >= '\u4e00' && c <= '\u9fff'; }

    /** Splits a menu line into the words to translate and the price/amount to keep. */
    public static Parts split(String line) {
        String t = Normalizer.normalize(line, Normalizer.Form.NFKC).trim();
        t = LEADING_MARK.matcher(t).replaceFirst("");
        t = nie.translator.rtranslator.tabitalk.ocr.PriceText.digitsAtEnd(t);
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
        if (hasJapanese(t)) {
            Matcher l = LATIN_WORDS.matcher(t);
            StringBuffer sb = new StringBuffer();
            while (l.find()) l.appendReplacement(sb, isEnglish(t, l) ? " " : Matcher.quoteReplacement(l.group()));
            t = l.appendTail(sb).toString().trim();
        }
        return new Parts(normalize(t), extra.toString(), t.replaceAll("[\\s\u3000]+", " ").replaceAll("(?<=[ぁ-んァ-ヺー一-龥]) (?=[ぁ-んァ-ヺー一-龥] )", ""));
    }

    // ---------- lookup ----------


    /** Exact or composed answer for a core (see {@link #split}); null if unknown. */
    public String exact(String core) {
        if (core.isEmpty()) return null;
        String w = words.get(core);
        if (w != null) return w;
        return compose(core);
    }

    private static final String PARTICLES = "のと&";

    /** 竹轮（鱼糕卷） → 竹轮: explanations in brackets only make sense when a word stands alone. */
    static String plain(String zh) {
        String t = zh.replaceAll("（[^）]*）", "").trim();
        return t.isEmpty() ? zh : t;
    }

    /**
     * Builds a translation from dictionary words when every character of the line is a known word,
     * a cooking method or a particle: 金目鯛の煮付け → 金目鯛 + の + 煮付け → 红烧金目鲷,
     * 季節の野菜天ぷら → 季节 + 蔬菜 + 天ぷら → 季节蔬菜天妇罗. Fewest pieces win, and one-character
     * pieces cost extra, so 焼き鳥 is read as one word, not 焼き + 鳥. Null if any part is unknown.
     */
    String compose(String core) {
        int n = core.length();
        double[] cost = new double[n + 1];
        int[] from = new int[n + 1];
        java.util.Arrays.fill(cost, Double.MAX_VALUE);
        cost[0] = 0;
        for (int i = 0; i < n; i++) {
            if (cost[i] == Double.MAX_VALUE) continue;
            if (PARTICLES.indexOf(core.charAt(i)) >= 0 && i > 0 && cost[i] + 0.2 < cost[i + 1]) {
                cost[i + 1] = cost[i] + 0.2;
                from[i + 1] = -(i + 1);   // particle
            }
            for (int len = Math.min(maxKeyLength, n - i); len >= 1; len--) {
                String piece = core.substring(i, i + len);
                if (!words.containsKey(piece)) continue;
                double c = cost[i] + 1 + (len == 1 ? 0.6 : 0);
                if (c < cost[i + len]) {
                    cost[i + len] = c;
                    from[i + len] = i;
                }
            }
        }
        if (cost[n] == Double.MAX_VALUE) return null;
        List<String> pieces = new ArrayList<>();
        for (int j = n; j > 0; ) {
            int f = from[j];
            if (f < 0) { j = -f - 1; continue; }   // skip particle
            pieces.add(0, core.substring(f, j));
            j = f;
        }
        if (pieces.size() < 2) return null;
        StringBuilder cur = new StringBuilder();
        for (int k = 0; k < pieces.size(); k++) {
            String piece = pieces.get(k);
            boolean last = k == pieces.size() - 1;
            String t = templates.get(piece);
            if (t != null && cur.length() > 0) {
                String made = t.replace("{}", cur);
                cur.setLength(0);
                cur.append(made);
            } else if (modifiers.containsKey(piece) && !last) {
                cur.append(modifiers.get(piece));   // at the end it stands for itself: 黒ごまアイス → 黑芝麻冰淇淋
            } else {
                append(cur, plain(words.get(piece)));
            }
        }
        return cur.toString();
    }

    /** まぐろ + 中とろ: 金枪鱼 + 金枪鱼中腹 is 金枪鱼中腹; …汤 + 汤 is one 汤. */
    private static void append(StringBuilder cur, String next) {
        String have = cur.toString();
        for (int k = Math.min(have.length(), next.length()); k >= 1; k--) {
            if (k < 2 && next.length() > 1) break;
            if (have.endsWith(next.substring(0, k))) { cur.append(next, k, next.length()); return; }
        }
        cur.append(next);
    }

    private static final Pattern DRINK = Pattern.compile("酒|茶|咖啡|可乐|汁|牛奶|拿铁|水|苏打|柠檬|可可|奶昔|冰沙");

    /** （大） after a drink is a large glass, after a dish a large helping. */
    private static String size(String main, String note) {
        String n = note.trim();
        if (n.length() != 1 || "大中小".indexOf(n.charAt(0)) < 0) return null;
        return n + (main.contains("瓶") ? "瓶" : DRINK.matcher(main).find() ? "杯" : "份");
    }

    /**
     * Looks a whole menu line up. With {@code allowFix}, a line of 4+ characters may differ from a dictionary
     * word by one character (OCR misreads), and only when exactly one word is that close.
     */
    private static final Pattern BRACKETED = Pattern.compile("^(.+?)\\s*[(（]([^)）]{1,8})[)）]\\s*$");
    private static final Pattern CLOCK = Pattern.compile("^(\\d{1,2})(?:時|:00)$|^(\\d{1,2}):(\\d{2})$|^(\\d{1,2})時(\\d{1,2})分$");

    private static final Pattern COUNTED = Pattern.compile("^(地下|B|)([0-9]{1,2})(?:階|F)$|^全([0-9]{1,3})種(?:類)?$|^([0-9,]{2,6})円引き?$|^[+＋]([0-9,]{2,6})円$|^1回([0-9,]{2,6})円$");

    public Hit lookup(String line, boolean allowFix) {
        String t = Normalizer.normalize(line, Normalizer.Form.NFKC).trim();
        // "生ビール（中）", "皮（塩）": the word and its note, each from the dictionary
        Matcher b = BRACKETED.matcher(t);
        if (b.matches() && hasJapanese(b.group(2))) {
            Hit main = lookupOne(b.group(1), allowFix), note = lookupOne(b.group(2), false);
            String size = main == null ? null : size(main.chinese, b.group(2));
            if (size != null) return new Hit(main.chinese + "（" + size + "）", main.japanese, main.corrected);
            if (main != null && note != null) return new Hit(main.chinese + "（" + note.chinese + "）", main.japanese, main.corrected);
        }
        // "ラストオーダー 22時", "定休日 毎週水曜日": parts separated by spaces, each from the dictionary
        String[] parts = t.split("[\\s\u3000]+");
        if (parts.length >= 2 && parts.length <= 4) {
            StringBuilder zh = new StringBuilder();
            for (String part : parts) {
                String z = clock(part);
                if (z == null) {
                    Hit h = lookupOne(part, false);
                    if (h == null) { zh = null; break; }
                    z = h.chinese;
                }
                if (zh.length() > 0) zh.append(' ');
                zh.append(z);
            }
            if (zh != null) return new Hit(zh.toString(), normalize(t), false);
        }
        // "そば・うどん": a choice of two; both words stay apart
        if (t.indexOf('・') > 0 || t.indexOf('･') > 0) {
            Parts whole = split(t);
            String[] choice = t.split("[・･]");
            if (words.get(whole.core) == null && choice.length >= 2 && choice.length <= 5) {
                StringBuilder zh = new StringBuilder();
                for (String c : choice) {
                    Hit h = c.trim().length() >= 2 ? lookupOne(c, false) : null;
                    if (h == null) { zh = null; break; }
                    if (zh.length() > 0) zh.append('／');
                    zh.append(plain(h.chinese));
                }
                if (zh != null) return new Hit(zh.toString(), normalize(t), false);
            }
        }
        return lookupOne(line, allowFix);
    }

    /** 22時 → 22点, 15:00 → 15:00 (kept), 11時30分 → 11点30分; null if not a time. */
    static String clock(String s) {
        Matcher f = COUNTED.matcher(s);
        if (f.matches()) {
            if (f.group(1) != null) return ("B".equals(f.group(1)) || "地下".equals(f.group(1)) ? "地下" : "") + f.group(2) + "楼";
            if (f.group(3) != null) return "共" + f.group(3) + "款";
            if (f.group(4) != null) return "减" + f.group(4) + "日元";
            if (f.group(5) != null) return "加" + f.group(5) + "日元";
            return "每次" + f.group(6) + "日元";
        }
        Matcher m = CLOCK.matcher(s);
        if (!m.matches()) return null;
        if (m.group(1) != null) return s.endsWith("時") ? m.group(1) + "点" : s;
        if (m.group(2) != null) return s;
        return m.group(4) + "点" + m.group(5) + "分";
    }

    /** 全品2割引, レジにて10%OFF: counted, never translated. */
    private String discount(String core) {
        java.util.Map<String, String> d = nie.translator.rtranslator.voice_translation.neural_networks.translation.Discounts.inJapanese(core);
        if (d.size() != 1) return null;
        String ja = d.keySet().iterator().next(), zh = d.values().iterator().next();
        String before = core.substring(0, core.indexOf(ja)), after = core.substring(core.indexOf(ja) + ja.length());
        if (!after.isEmpty() && !after.matches("(セール|券|クーポン|中|実施中|開催中|[!！。]+)")) return null;
        String a = before.isEmpty() ? "" : before.matches("(店内|全店)?(全品|全商品)") ? "全场" : before.matches("(表示|タグ)価格(より|から)(さらに|更に)?") ? "标价再打" : before.matches("レジにて(さらに|更に)?") ? "收银台再打" : before.matches("(さらに|更に)") ? "再打" : exact(before);
        if (a == null) return null;
        String b = after.startsWith("セール") ? "促销" : after.contains("券") || after.contains("クーポン") ? "优惠券" : "";
        return a + zh + b;
    }

    private Hit lookupOne(String line, boolean allowFix) {
        Parts p = split(line);
        if (p.core.isEmpty()) return null;
        String z = exact(p.core);
        if (z == null) z = nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.wordOf(p.core);   // テスター alone on a shelf
        if (z == null) z = discount(p.core);
        if (z != null) return new Hit(z + p.extra, p.core, false);
        String whole = cutShort(p.core);
        if (whole != null) return new Hit(exact(whole) + p.extra, whole, true);
        String same = lookalike(p.core);
        if (same != null) return new Hit(exact(same) + p.extra, same, true);
        if (!allowFix || p.core.length() < 4) return null;
        String best = null;
        for (String k : keys) {
            // same length only: a misread character, never a dropped one (辛味噌ラーメン is not 味噌ラーメン)
            if (k.length() < 4 || k.length() != p.core.length() || distance(k, p.core) > 1) continue;
            if (best != null && !words.get(best).equals(words.get(k))) return null;   // two different words fit
            best = k;
        }
        if (best == null) return null;
        return new Hit(words.get(best) + p.extra, best, true);
    }

    /**
     * Characters that real photos show being taken for each other because they look alike at small sizes:
     * 丼 read as 井 (ticket machines), a lost or added dakuten (そば → そは), kanji for katakana (力レー, 夕レ, ー as 一).
     */
    private static final String[] LOOKALIKE = {"井丼", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺヘベペ", "ほぼぽ", "ハバパ八", "ヒビピ", "フブプ", "ホボポ",
            "かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ", "ただ", "てで", "とど",
            "カガ力", "キギ", "クグ", "ケゲ", "コゴ", "サザ", "シジツ", "スズ", "セゼ", "ソゾン", "タダ夕", "テデ", "トド卜", "ニ二", "ロ口", "エ工", "ー一-",
            "ュユコ", "ョヨコ", "ャヤ", "ッツ", "ネホ", "ミシ三", "ギ半", "リり", "へヘ", "ン-ソ", "バパ八"};

    /** The thin last stroke of a katakana word is lost at the edge of a button: チャーシュ, ラーメ, ほうれん. The word with it, or null. */
    private String cutShort(String core) {
        if (core.length() < 3) return null;
        char last = core.charAt(core.length() - 1);
        if (!(last >= 'ァ' && last <= 'ヺ')) return null;
        for (String end : new String[]{"ー", "ン"}) if (last != 'ン' && known(core + end) != null) return core + end;
        return null;
    }

    /**
     * The one dictionary reading of a line whose characters look like the ones that were read, or null. The line as
     * read must be unknown, the changed line must be known as a whole, and no second meaning may fit.
     */
    String lookalike(String core) {
        int n = core.length();
        if (n < 2 || n > 20) return null;
        List<Integer> at = new ArrayList<>();
        List<String> choices = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            StringBuilder all = new StringBuilder();
            for (String set : LOOKALIKE) if (set.indexOf(core.charAt(i)) >= 0) all.append(set);
            if (all.length() > 0) { at.add(i); choices.add(all.toString()); }
        }
        for (int changes = 1; changes <= 2; changes++) {           // one character changed; only then two
            String found = null, meaning = null;
            for (int a = 0; a < at.size(); a++) {
                for (int b = changes == 1 ? a : a + 1; b < (changes == 1 ? a + 1 : at.size()); b++) {
                    for (char x : choices.get(a).toCharArray()) for (char y : changes == 1 ? new char[]{0} : choices.get(b).toCharArray()) {
                        char[] c = core.toCharArray();
                        if (x == c[at.get(a)] || changes == 2 && y == c[at.get(b)]) continue;
                        c[at.get(a)] = x;
                        if (changes == 2) c[at.get(b)] = y;
                        String cand = new String(c), z = known(cand);
                        if (z == null) continue;
                        if (meaning != null && !meaning.equals(z)) return null;
                        found = cand;
                        meaning = z;
                    }
                }
            }
            if (found != null) return found;
        }
        return null;
    }

    /** A dictionary word, or a line made only of dictionary words of two or more characters (one-letter pieces fit anything). */
    private String known(String core) {
        String w = words.get(core);
        if (w != null) return w;
        if (core.length() < 4) return null;
        String z = compose(core);
        return z != null && !composedOfShortPieces(core) ? z : null;
    }

    private boolean composedOfShortPieces(String core) {
        // true when no split into dictionary words of 2+ characters (particles allowed) exists
        int n = core.length();
        boolean[] ok = new boolean[n + 1];
        ok[0] = true;
        for (int i = 0; i < n; i++) {
            if (!ok[i]) continue;
            if (i > 0 && PARTICLES.indexOf(core.charAt(i)) >= 0) ok[i + 1] = true;
            if (core.charAt(i) == '丼') ok[i + 1] = i > 0;
            for (int len = 2; len <= Math.min(maxKeyLength, n - i); len++) if (words.containsKey(core.substring(i, i + len))) ok[i + len] = true;
        }
        return !ok[n];
    }

    /** ら～趣, ら~麹: the last character of ら～麺 is small and dense. */
    private static final Pattern NOODLE = Pattern.compile("((?:ら|らぁ|らあ)[~～〜ーー-])[\\s]*(?:[趣麹麺麵麪麩]|$)");

    private static final Pattern WELL_FOR_BOWL = Pattern.compile("(?<=[ぁ-んァ-ヶー牛豚鶏親子玉卵肉鮮火鰻鯛鮪])井(?=$|[^ぁ-ん一-龠]|セット|定食|大盛|並|特|弁当)|(?<=天)井(?=セット|定食|そば|うどん|・|\\d)");

    /** Puts 丼 back where the camera read 井: 井 (a well) never follows a dish, 丼 (a rice bowl) does. 天井 (ceiling) stays. */
    public static String fixReading(String text) {
        text = nie.translator.rtranslator.tabitalk.ocr.JapaneseText.fixCharacters(text);   // again for words put together from two lines
        if (text.indexOf("燕麦") >= 0) text = text.replaceAll("(?<=[ぁ-んァ-ヶー干鴨肉鶏玉])燕麦", "蕎麦");        // noodles, never oats
        text = NOODLE.matcher(text).replaceAll("$1麺");
        return text.indexOf('井') < 0 ? text : WELL_FOR_BOWL.matcher(text).replaceAll("丼");
    }

    /**
     * Characters no recognition model we ship can read, with what they come out as instead. 𩸽 (hokke) is in
     * none of the PP-OCR or NDLOCR alphabets and reads as 縦 (measured on ci/testset2 r-images, 2026-12-20).
     * Add a pair only with such evidence.
     */
    static final String[][] UNREADABLE = {{"𩸽", "縦"}};

    /**
     * A menu line that only makes sense with an unreadable character put back: 縦の開き → 𩸽の開き → 远东多线鱼干.
     * The whole line must then be a dictionary word or built from dictionary words (that is the menu context),
     * so 縦書き stays 縦書き. The answer says it is a guess.
     */
    public Hit guessUnreadable(String line) {
        Parts p = split(line);
        if (p.core.isEmpty() || words.containsKey(p.core)) return null;
        for (String[] u : UNREADABLE) {
            for (int i = 0; i < p.core.length(); i++) {
                if (u[1].indexOf(p.core.charAt(i)) < 0) continue;
                String cand = p.core.substring(0, i) + u[0] + p.core.substring(i + 1);
                String z = exact(cand);
                if (z != null) return new Hit(z + p.extra + "（推测：有个字看不清，可能是「" + cand + "」）", cand, true);
            }
        }
        return null;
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
