/*
 * Copyright 2026 TabiTalk contributors.
 * Portions ported from RapidOCR4j-Android (https://github.com/hzkitty/RapidOCR4j-Android),
 * Copyright its authors, and RapidOCR / PaddleOCR, all under the Apache License 2.0.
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Groups OCR lines into text blocks and puts them in reading order.
 * Horizontal lines: lines of one paragraph (same left edge, similar size, small gap) form a block.
 * Vertical Japanese (tategaki): columns are read right to left; neighbouring columns of one
 * paragraph form a block. Lines that are only numbers or prices (¥980, 12:00) stay untranslated.
 */
public final class OcrLayout {
    private OcrLayout() { }

    public static final class Block implements PriceLayout.Item {
        @Override public Quad box() { return lines.size() == 1 ? lines.get(0).box : bounds(); }
        @Override public boolean isVertical() { return vertical; }
        @Override public float confidence() { return minConfidence(); }

        public final List<OcrEngine.Line> lines = new ArrayList<>();
        public final boolean vertical;
        boolean joinedByCue;   // some line was added only because the line above ended in a connecting form
        Block(OcrEngine.Line first) { lines.add(first); vertical = first.vertical; }

        @Override public String text() {
            StringBuilder sb = new StringBuilder();
            for (OcrEngine.Line l : lines) {
                if (sb.length() > 0 && needsSpace(sb.charAt(sb.length() - 1), l.text.isEmpty() ? ' ' : l.text.charAt(0))) sb.append(' ');
                else if (sb.length() > 0 && endsClause(sb)) sb.append('、');
                sb.append(l.text);
            }
            return sb.toString();
        }

        /** Axis-aligned bounds of all lines. */
        public Quad bounds() {
            double l = Double.MAX_VALUE, t = Double.MAX_VALUE, r = -Double.MAX_VALUE, b = -Double.MAX_VALUE;
            for (OcrEngine.Line line : lines) {
                l = Math.min(l, line.box.minX()); t = Math.min(t, line.box.minY());
                r = Math.max(r, line.box.maxX()); b = Math.max(b, line.box.maxY());
            }
            return Quad.rect(l, t, r, b);
        }

        /** The lowest recognition confidence of its lines: low means the photo was too blurry to be sure. */
        public float minConfidence() {
            float c = 1f;
            for (OcrEngine.Line l : lines) c = Math.min(c, l.confidence);
            return c;
        }

        public boolean needsTranslation() {
            return OcrLayout.needsTranslation(text());
        }

        private static boolean needsSpace(char a, char b) {
            return isLatinOrDigit(a) && isLatinOrDigit(b);
        }
    }

    private static final Pattern NUMBERS_ONLY = Pattern.compile("^[\\s¥￥$€£\\d０-９.,，．・:：/／\\-－~～()（）%％+＋×xX*＊#＃]*(円|円\\)|yen)?$");

    /** Flight, train and exit numbers: JAL1270, A12. */
    private static final Pattern CODE = Pattern.compile("^[A-Z]{1,4}[- ]?\\d{1,4}$");

    /** False for text that is only numbers, prices, times or symbols: those are shown unchanged. */
    public static boolean needsTranslation(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        if (NUMBERS_ONLY.matcher(t).matches() || CODE.matcher(t).matches() || PriceText.isPrice(t)) return false;
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            if (Character.isLetter(cp)) return true;   // code points, so 𩸽 (outside the BMP) counts
            i += Character.charCount(cp);
        }
        return false;
    }

    static boolean isLatinOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    /** Lines in reading order, grouped into blocks. */
    public static List<Block> group(List<OcrEngine.Line> input) {
        input = joinStackedColumns(input);
        List<OcrEngine.Line> horizontal = new ArrayList<>(), vertical = new ArrayList<>();
        for (OcrEngine.Line l : input) {
            String fixed = fixLostDakuten(l.text);
            if (!fixed.equals(l.text)) l = new OcrEngine.Line(l.box, fixed, l.confidence, l.vertical);
            (l.vertical ? vertical : horizontal).add(l);
        }

        List<Block> blocks = new ArrayList<>();
        // horizontal: top to bottom, then left to right
        horizontal.sort(Comparator.comparingDouble((OcrEngine.Line l) -> l.box.minY()).thenComparingDouble(l -> l.box.minX()));
        List<Block> hBlocks = new ArrayList<>();
        for (OcrEngine.Line line : horizontal) {
            Block target = null;
            if (needsTranslation(line.text)) {
                for (Block b : hBlocks) {
                    OcrEngine.Line last = b.lines.get(b.lines.size() - 1);
                    if (continuesHorizontal(last, line)) { target = b; break; }
                }
            }
            if (target == null) {
                hBlocks.add(new Block(line));
            } else {
                if (!isWrappingLine(target.lines.get(target.lines.size() - 1).text)) target.joinedByCue = true;
                target.lines.add(line);
            }
        }
        // Lines joined only by a connecting ending must together make a finished sentence (…ください, …ます,
        // 。); otherwise they were separate labels (a grid of words like 「こだわりの」「熟成した」) and are split again.
        List<Block> checked = new ArrayList<>();
        for (Block b : hBlocks) {
            if (b.joinedByCue && !endsSentence(b.lines.get(b.lines.size() - 1).text)) {
                for (OcrEngine.Line l : b.lines) checked.add(new Block(l));
            } else {
                checked.add(b);
            }
        }
        hBlocks = checked;
        // vertical: right to left
        vertical.sort(Comparator.comparingDouble((OcrEngine.Line l) -> -l.box.maxX()).thenComparingDouble(l -> l.box.minY()));
        List<Block> vBlocks = new ArrayList<>();
        for (OcrEngine.Line line : vertical) {
            Block target = null;
            for (Block b : vBlocks) {
                OcrEngine.Line last = b.lines.get(b.lines.size() - 1);
                if (continuesVertical(last, line)) { target = b; break; }
            }
            if (target == null) vBlocks.add(new Block(line)); else target.lines.add(line);
        }
        hBlocks = joinSentences(hBlocks, false);
        for (List<Block> name : PriceLayout.namesOnButtons(hBlocks)) {
            for (Block b : name.subList(1, name.size())) { name.get(0).lines.addAll(b.lines); hBlocks.remove(b); }
        }
        blocks.addAll(hBlocks);
        blocks.addAll(joinSentences(vBlocks, true));
        sortReadingOrder(blocks);
        return blocks;
    }

    private static final Pattern PRICE = Pattern.compile("[¥￥円]");
    private static final Pattern GRAMMAR = Pattern.compile("を|、|には|では|とは|ので|から|により|による|について|場合|ないで|ように");

    /**
     * Notices are often set with a full empty line between the lines, too far apart for the rules above
     * (「当店の豚肉は、／富山県産とアメリ／カ産を販売してお／りますので、安心／してお召し上がり／いただけます。」), and line by line they
     * translate into nonsense. A run of lines is one sentence when every line stops in the middle (kana at the break),
     * the last one ends it, it has the small words only sentences have, and the lines sit evenly under each other.
     */
    static List<Block> joinSentences(List<Block> in, boolean vertical) {
        List<Block> out = new ArrayList<>(in);
        for (int start = 0; start < out.size(); start++) {
            List<Block> chain = new ArrayList<>();
            chain.add(out.get(start));
            Block last = out.get(start);
            double[] gaps = {Double.MAX_VALUE, -Double.MAX_VALUE};   // smallest and largest distance between lines, in letter heights
            spread(gaps, last, vertical);
            while (chain.size() < 12 && !endsSentence(lastLine(last).text)) {
                Block next = null;
                double nearest = Double.MAX_VALUE;
                for (Block b : out) {
                    if (chain.contains(b)) continue;
                    double gap = sentenceGap(lastLine(last), b.lines.get(0), vertical);
                    if (gap < nearest) { nearest = gap; next = b; }
                }
                if (next == null || !breaksInside(lastLine(last).text, next.lines.get(0).text)
                        || startsWider(lastLine(last), next.lines.get(0), vertical)) break;
                double[] more = gaps.clone();
                note(more, nearest / size(lastLine(last), vertical));
                spread(more, next, vertical);
                if (more[1] - more[0] > (vertical ? 0.8 : 0.5)) break;   // dishes above a notice: other spacing
                gaps = more;
                chain.add(next);
                last = next;
            }
            if (chain.size() < 2 || !endsSentence(lastLine(last).text)) continue;
            StringBuilder all = new StringBuilder();
            for (Block b : chain) all.append(b.text());
            if (!GRAMMAR.matcher(all).find() || PRICE.matcher(all).find()) continue;
            Block whole = chain.get(0);
            for (int i = 1; i < chain.size(); i++) { whole.lines.addAll(chain.get(i).lines); out.remove(chain.get(i)); }
            start = -1;   // positions moved: look again from the first block
        }
        return out;
    }

    private static double size(OcrEngine.Line l, boolean vertical) { return vertical ? l.box.width() : l.box.height(); }

    private static void note(double[] gaps, double gap) {
        gaps[0] = Math.min(gaps[0], gap);
        gaps[1] = Math.max(gaps[1], gap);
    }

    /** Adds the distances between the lines already joined in this block. */
    private static void spread(double[] gaps, Block b, boolean vertical) {
        for (int i = 1; i < b.lines.size(); i++) {
            double gap = sentenceGap(b.lines.get(i - 1), b.lines.get(i), vertical);
            if (gap < Double.MAX_VALUE) note(gaps, gap / size(b.lines.get(i - 1), vertical));
        }
    }

    private static OcrEngine.Line lastLine(Block b) { return b.lines.get(b.lines.size() - 1); }

    /** Distance from a line to the next one of the same paragraph; infinite when b cannot be the next line. */
    private static double sentenceGap(OcrEngine.Line a, OcrEngine.Line b, boolean vertical) {
        double ta = vertical ? a.box.width() : a.box.height(), tb = vertical ? b.box.width() : b.box.height(), t = Math.min(ta, tb);
        double like = vertical ? 1.6 : 1.3;       // the box of a leaning column is wider than its letters
        if (tb > ta * like || tb < ta / like) return Double.MAX_VALUE;
        // measured along the text itself, so that a photo taken at an angle works too
        double ux = a.box.x[1] - a.box.x[0], uy = a.box.y[1] - a.box.y[0], ul = Math.max(1e-6, Math.hypot(ux, uy));
        double vx = a.box.x[3] - a.box.x[0], vy = a.box.y[3] - a.box.y[0], vl = Math.max(1e-6, Math.hypot(vx, vy));
        ux /= ul; uy /= ul; vx /= vl; vy /= vl;
        double dx = b.box.x[0] - a.box.x[0], dy = b.box.y[0] - a.box.y[0];
        double gap = vertical ? -((b.box.x[1] - a.box.x[0]) * ux + (b.box.y[1] - a.box.y[0]) * uy)
                : (b.box.x[0] - a.box.x[3]) * vx + (b.box.y[0] - a.box.y[3]) * vy;
        if (gap < (vertical ? -0.6 : -0.35) * t || gap > 1.3 * t) return Double.MAX_VALUE;
        double from = vertical ? dx * vx + dy * vy : dx * ux + dy * uy;
        double cx = b.box.centerX() - a.box.centerX(), cy = b.box.centerY() - a.box.centerY();
        double middle = vertical ? cx * vx + cy * vy : cx * ux + cy * uy;
        return Math.abs(from) < 1.2 * t || Math.abs(middle) < t ? gap : Double.MAX_VALUE;
    }

    /**
     * A line much longer than the one before it: the line before did not wrap, it is an item of its own
     * (「鰹のたたき／混雑時は相席をお願いする場合がございます」), unless it stops at a particle.
     */
    private static boolean startsWider(OcrEngine.Line a, OcrEngine.Line b, boolean vertical) {
        double la = vertical ? a.box.height() : a.box.width(), lb = vertical ? b.box.height() : b.box.width();
        if (lb <= la * 1.25) return false;
        String t = a.text.trim();
        if (t.endsWith("たり")) return false;
        for (String end : CONTINUING_ENDS) if (t.endsWith(end)) return false;
        return true;
    }

    /** The line break falls inside a sentence: kana on one side of it, and the lower line is no new item. */
    static boolean breaksInside(String above, String below) {
        String a = above.trim(), b = below.trim();
        if (a.isEmpty() || b.isEmpty() || !hasJapanese(a) || !hasJapanese(b)) return false;
        if ("【［[■●・※★☆◆◇-－「『(（〈①②③④⑤⑥⑦⑧⑨".indexOf(b.charAt(0)) >= 0) return false;
        if (endsSentence(a)) return false;
        char x = a.charAt(a.length() - 1), y = b.charAt(0);
        if (x == '、' || x == '，' || x >= 'ぁ' && x <= 'ん' || y >= 'ぁ' && y <= 'ん') return true;
        return katakana(x) && (katakana(y) || "力夕工口二卜".indexOf(y) >= 0);   // アメリ／力産: the lone カ is read as a kanji
    }

    private static boolean katakana(char c) { return c >= 'ァ' && c <= 'ヺ' || c == 'ー'; }

    /**
     * Next line of the same paragraph: only when the line above is a long line that wrapped (at least
     * 10 characters, no sentence end, not a 【heading】), and this one starts just below at the same left
     * edge with the same letter size. Menus list short items under each other with tight spacing;
     * those must stay separate, or a whole column gets translated as one nonsense sentence.
     */
    static boolean continuesHorizontal(OcrEngine.Line a, OcrEngine.Line b) {
        if (!needsTranslation(a.text) || !needsTranslation(b.text)) return false;
        boolean wraps = isWrappingLine(a.text);
        boolean cue = !wraps && continuesJapanese(a.text, b.text);
        if (!wraps && !cue) return false;
        double ha = a.box.height(), hb = b.box.height();
        double h = Math.min(ha, hb);
        if (hb > ha * 1.25 || hb < ha / 1.25) return false;
        double gap = b.box.minY() - a.box.maxY();
        if (gap < -0.3 * h || gap > (cue ? 0.8 : 0.45) * h) return false;
        if (wraps && b.box.width() > a.box.width() * 1.15) return false;   // a wrapped line is the widest of its paragraph
        boolean leftAligned = Math.abs(b.box.minX() - a.box.minX()) < 1.0 * h;
        boolean centred = Math.abs(b.box.centerX() - a.box.centerX()) < 1.0 * h;   // signs are often centred
        return leftAligned || (cue && centred);
    }

    /**
     * A line that ends a clause (「お買い求めの上」「ご利用の際」) was printed with the line break as its
     * comma. Joined without one, 「…の上」+「席で…」 reads as 上席 (seat of honour) and is mistranslated.
     */
    static boolean endsClause(CharSequence soFar) {
        String t = soFar.toString();
        for (String e : new String[]{"の上", "のうえ", "の後", "のあと", "の際", "ため", "ので"}) if (t.endsWith(e)) return true;
        return false;
    }

    private static final Pattern HAS_DIGIT_OR_PRICE = Pattern.compile("[0-9０-９¥￥$円]");
    private static final String[] CONTINUING_ENDS = {
            "は", "が", "を", "に", "へ", "で", "と", "も", "の", "て", "し", "、", "，", "から", "まで", "より", "など",
            "ため", "ので", "けど", "たら", "れば", "ず", "際", "場合", "時",
            // 「お買い求めの上」「ご確認の上」「ご利用の後」: the sentence goes on in the next line
            "の上", "のうえ", "の後", "のあと", "の際", "の前に"};

    /**
     * The recogniser sometimes drops the two dots of で/だ/ざ at the end of a polite sentence
     * (「三十分前てす」「お待ちくたさい」). These endings do not exist in Japanese, so they are put back.
     * Only whole endings at the end of a line are changed, never a single kana in the middle.
     */
    private static final String[][] LOST_DAKUTEN = {
            {"てした", "でした"}, {"てす", "です"}, {"くたさい", "ください"}, {"くたさいませ", "くださいませ"},
            {"ませんてした", "ませんでした"}, {"てございます", "でございます"}};

    static String fixLostDakuten(String text) {
        String t = text;
        String tail = "";
        while (!t.isEmpty() && "。．！!？?".indexOf(t.charAt(t.length() - 1)) >= 0) {
            tail = t.charAt(t.length() - 1) + tail;
            t = t.substring(0, t.length() - 1);
        }
        for (String[] f : LOST_DAKUTEN) {
            if (t.endsWith(f[0]) && t.length() > f[0].length()) return t.substring(0, t.length() - f[0].length()) + f[1] + tail;
        }
        return text;
    }

    /**
     * Short lines of one sentence broken by layout, as on a notice: 「ご利用の際は／こちらで／お待ちください」.
     * The line above ends in a particle or a connecting form (so the sentence is not finished), and neither
     * line has a price or number (menu items like 「ラーメン 850円／カレー 900円」 never merge).
     */
    static boolean continuesJapanese(String above, String below) {
        String a = above.trim(), b = below.trim();
        if (a.isEmpty() || b.isEmpty()) return false;
        if (HAS_DIGIT_OR_PRICE.matcher(a).find() || HAS_DIGIT_OR_PRICE.matcher(b).find()) return false;
        if (!hasJapanese(a) || !hasJapanese(b)) return false;
        char first = b.charAt(0);
        if ("【［[■●・※★☆◆◇-－".indexOf(first) >= 0) return false;
        for (String end : CONTINUING_ENDS) if (a.endsWith(end)) return true;
        return false;
    }

    private static final String[] SENTENCE_ENDS = {"。", "．", "！", "!", "？", "?", "ください", "下さい", "ます", "ません",
            "です", "ました", "でした", "ません。", "お願いします", "願います", "ご遠慮ください", "禁止", "注意"};

    static boolean endsSentence(String text) {
        String t = text.trim();
        for (String e : SENTENCE_ENDS) if (t.endsWith(e)) return true;
        return false;
    }

    /** Has kana or kanji (supplementary-plane kanji like 𩸽 included). */
    public static boolean hasJapanese(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            Character.UnicodeScript sc = Character.UnicodeScript.of(cp);
            if (sc == Character.UnicodeScript.HIRAGANA || sc == Character.UnicodeScript.KATAKANA || sc == Character.UnicodeScript.HAN) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    /**
     * Short vertical labels standing side by side (two-character menu boards like 冷奴 and 枝豆) fool the
     * detector: it reads the top characters as one horizontal word ("枝冷") and the bottom ones as single
     * characters. On a page that is mostly vertical, such a word with one single character under each of its
     * characters is turned back into columns (枝+豆, 冷+奴).
     */
    static List<OcrEngine.Line> joinStackedColumns(List<OcrEngine.Line> in) {
        int vert = 0;
        for (OcrEngine.Line l : in) if (l.vertical) vert++;
        if (vert * 2 < in.size() || vert < 2) return in;
        List<OcrEngine.Line> out = new ArrayList<>(in);
        for (OcrEngine.Line top : in) {
            if (top.vertical) continue;
            String t = top.text.trim();
            int n = t.codePointCount(0, t.length());
            if (n < 2 || n > 4 || !out.contains(top)) continue;
            double cw = top.box.width() / n, h = top.box.height();
            if (cw < 0.6 * h || cw > 1.6 * h) continue;          // characters must be roughly square
            OcrEngine.Line[] below = new OcrEngine.Line[n];
            int found = 0;
            for (OcrEngine.Line b : in) {
                if (b == top || b.vertical || !out.contains(b)) continue;
                String bt = b.text.trim();
                if (bt.codePointCount(0, bt.length()) != 1) continue;
                double gap = b.box.minY() - top.box.maxY();
                if (gap < -0.5 * h || gap > 0.6 * h) continue;
                if (b.box.height() > 1.5 * h || b.box.height() < 0.5 * h) continue;
                int col = (int) Math.floor((b.box.centerX() - top.box.minX()) / cw);
                if (col < 0 || col >= n || below[col] != null) continue;
                below[col] = b;
                found++;
            }
            if (found != n) continue;
            out.remove(top);
            int[] cps = t.codePoints().toArray();
            for (int i = 0; i < n; i++) {
                OcrEngine.Line b = below[i];
                out.remove(b);
                double left = Math.min(top.box.minX() + i * cw, b.box.minX());
                double right = Math.max(top.box.minX() + (i + 1) * cw, b.box.maxX());
                Quad q = Quad.rect(left, top.box.minY(), right, Math.max(b.box.maxY(), top.box.minY() + 1.51 * (right - left)));
                out.add(new OcrEngine.Line(q, new String(Character.toChars(cps[i])) + b.text.trim(),
                        Math.min(top.confidence, b.confidence), true));
            }
        }
        return out;
    }

    /**
     * A line that can continue on the next one: long (≥ 14 characters) and not a 【heading】; a line
     * that ends a sentence only counts when it is very long (≥ 16), as in a notice with several sentences.
     * Menu items, labels and names are shorter, so they never merge.
     */
    static boolean isWrappingLine(String text) {
        return isWrappingLine(text, 14);
    }

    /** @param minLetters 14 for horizontal lines; vertical columns are shorter (10) */
    static boolean isWrappingLine(String text, int minLetters) {
        String t = text.trim();
        int n = letters(t);
        // Dish names reach 10-13 characters (きのこクリームパスタ, 黒毛和牛上カルビ盛り合わせ); a line shorter
        // than 14 only continues when it ends in a connecting form (see continuesJapanese).
        if (n < minLetters) return false;
        if (!PriceText.digitsAtEnd(t).equals(t)) return false;      // 「…定食一二〇〇円」 is complete
        if (t.startsWith("【") || t.startsWith("［") || t.startsWith("[") || t.startsWith("■") || t.startsWith("●") || t.startsWith("・")) return false;
        char last = t.charAt(t.length() - 1);
        boolean endsSentence = "。．.！!？?」』）)】".indexOf(last) >= 0;
        return !endsSentence || n >= 16;
    }

    static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) n++;
            i += Character.charCount(cp);
        }
        return n;
    }

    /**
     * Next column of the same vertical paragraph: only when the column to its right is a long one that
     * wrapped (same rule as horizontal lines), just to the left, same top, similar width. Vertical menus
     * (one dish per column, columns close together) must stay one block per dish.
     */
    static boolean continuesVertical(OcrEngine.Line a, OcrEngine.Line b) {
        if (!isWrappingLine(a.text, 10)) return false;
        double wa = a.box.width(), wb = b.box.width();
        double w = Math.min(wa, wb);
        if (wb > wa * 1.25 || wb < wa / 1.25) return false;
        double gap = a.box.minX() - b.box.maxX();
        if (gap < -0.3 * w || gap > 0.6 * w) return false;
        if (b.box.height() > a.box.height() * 1.15) return false;   // a wrapped column is the longest
        return Math.abs(b.box.minY() - a.box.minY()) < 1.0 * w;
    }

    /**
     * Rows from top to bottom; within a row, horizontal blocks left to right and vertical blocks
     * right to left. Rows are assigned first so the sort key is consistent (no comparator surprises).
     */
    static void sortReadingOrder(List<Block> blocks) {
        final int n = blocks.size();
        final Quad[] b = new Quad[n];
        Integer[] byTop = new Integer[n];
        for (int i = 0; i < n; i++) { b[i] = blocks.get(i).bounds(); byTop[i] = i; }
        java.util.Arrays.sort(byTop, Comparator.comparingDouble(i -> b[i].minY()));
        final int[] row = new int[n];
        int current = -1;
        double rowTop = 0, rowBottom = 0;
        for (int k = 0; k < n; k++) {
            Quad q = b[byTop[k]];
            // a block starts a new row when it begins below the middle of the current row
            if (current < 0 || q.minY() > rowTop + (rowBottom - rowTop) * 0.5) {
                current++;
                rowTop = q.minY();
                rowBottom = q.maxY();
            } else {
                rowBottom = Math.max(rowBottom, q.maxY());
            }
            row[byTop[k]] = current;
        }
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < n; i++) idx.add(i);
        idx.sort(Comparator.<Integer>comparingInt(i -> row[i])
                .thenComparingDouble(i -> blocks.get(i).vertical ? -b[i].maxX() : b[i].minX()));
        List<Block> sorted = new ArrayList<>();
        for (int i : idx) sorted.add(blocks.get(i));
        blocks.clear();
        blocks.addAll(sorted);
    }
}
