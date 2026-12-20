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

    public static final class Block {
        public final List<OcrEngine.Line> lines = new ArrayList<>();
        public final boolean vertical;
        Block(OcrEngine.Line first) { lines.add(first); vertical = first.vertical; }

        public String text() {
            StringBuilder sb = new StringBuilder();
            for (OcrEngine.Line l : lines) {
                if (sb.length() > 0 && needsSpace(sb.charAt(sb.length() - 1), l.text.isEmpty() ? ' ' : l.text.charAt(0))) sb.append(' ');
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

    /** False for text that is only numbers, prices, times or symbols: those are shown unchanged. */
    public static boolean needsTranslation(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty()) return false;
        if (NUMBERS_ONLY.matcher(t).matches()) return false;
        for (int i = 0; i < t.length(); i++) if (Character.isLetter(t.charAt(i))) return true;
        return false;
    }

    static boolean isLatinOrDigit(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    /** Lines in reading order, grouped into blocks. */
    public static List<Block> group(List<OcrEngine.Line> input) {
        input = joinStackedColumns(input);
        List<OcrEngine.Line> horizontal = new ArrayList<>(), vertical = new ArrayList<>();
        for (OcrEngine.Line l : input) (l.vertical ? vertical : horizontal).add(l);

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
            if (target == null) hBlocks.add(new Block(line)); else target.lines.add(line);
        }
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
        blocks.addAll(hBlocks);
        blocks.addAll(vBlocks);
        sortReadingOrder(blocks);
        return blocks;
    }

    /**
     * Next line of the same paragraph: only when the line above is a long line that wrapped (at least
     * 10 characters, no sentence end, not a 【heading】), and this one starts just below at the same left
     * edge with the same letter size. Menus list short items under each other with tight spacing;
     * those must stay separate, or a whole column gets translated as one nonsense sentence.
     */
    static boolean continuesHorizontal(OcrEngine.Line a, OcrEngine.Line b) {
        if (!needsTranslation(a.text) || !needsTranslation(b.text)) return false;
        if (!isWrappingLine(a.text)) return false;
        double ha = a.box.height(), hb = b.box.height();
        double h = Math.min(ha, hb);
        if (hb > ha * 1.25 || hb < ha / 1.25) return false;
        double gap = b.box.minY() - a.box.maxY();
        if (gap < -0.3 * h || gap > 0.45 * h) return false;
        if (b.box.width() > a.box.width() * 1.15) return false;   // a wrapped line is the widest of its paragraph
        return Math.abs(b.box.minX() - a.box.minX()) < 1.0 * h;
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
     * A line that can continue on the next one: long (≥ 10 characters) and not a 【heading】; a line
     * that ends a sentence only counts when it is very long (≥ 16), as in a notice with several sentences.
     * Menu items, labels and names are shorter, so they never merge.
     */
    static boolean isWrappingLine(String text) {
        String t = text.trim();
        int n = letters(t);
        if (n < 10) return false;
        if (t.startsWith("【") || t.startsWith("［") || t.startsWith("[") || t.startsWith("■") || t.startsWith("●") || t.startsWith("・")) return false;
        char last = t.charAt(t.length() - 1);
        boolean endsSentence = "。．.！!？?」』）)】".indexOf(last) >= 0;
        return !endsSentence || n >= 16;
    }

    static int letters(String s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) n++;
        return n;
    }

    /**
     * Next column of the same vertical paragraph: only when the column to its right is a long one that
     * wrapped (same rule as horizontal lines), just to the left, same top, similar width. Vertical menus
     * (one dish per column, columns close together) must stay one block per dish.
     */
    static boolean continuesVertical(OcrEngine.Line a, OcrEngine.Line b) {
        if (!isWrappingLine(a.text)) return false;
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
