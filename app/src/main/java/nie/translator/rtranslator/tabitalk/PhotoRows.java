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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import nie.translator.rtranslator.tabitalk.ocr.PriceLayout;
import nie.translator.rtranslator.tabitalk.ocr.PriceText;

/**
 * The list under a photograph: one row per text, every price at the end of its own dish, small print under the dish it
 * speaks of. Pure Java, so the same rows are scored against real photographs on the computer (ci/PhotoList.java).
 */
final class PhotoRows {
    private PhotoRows() { }

    static final class Row<T> {
        final T main;
        final List<String> prices = new ArrayList<>();
        final List<T> notes = new ArrayList<>();
        /** The price stood at the end of the dish's own line and is shown at the right instead of behind the Chinese. */
        boolean priceInText;
        Row(T main) { this.main = main; }

        /** Small print without the price that is shown at the right already: 「（使用…扇贝）... 420円」. */
        String note(PriceLayout.Item n, String translation) {
            return translation == null || PriceLayout.priceInNote(n.text()) == null ? translation : translation.replaceFirst("[\\s.…‥・·･]*[¥￥]?\\s*\\d[\\d,.]*\\s*(?:円|日元|元)?$", "");
        }

        String chinese(String translation) {
            return priceInText && translation != null ? translation.replaceFirst("\\s*[¥￥]?\\s*\\d[\\d,.]*\\s*(?:円|日元|元)?\\s*(?:[(（](?:税込|含税)[)）])?$", "") : translation;
        }
    }

    /** A price read with less certainty than this is not shown as a number: 一二〇〇 and 二二〇〇 differ by one stroke. */
    static final float SURE_PRICE = 0.80f;
    static final String UNSURE_PRICE = "价格看不清";

    /**
     * Nothing to read in it: lettering too blurred to translate, and bare numbers and Latin letters that belong to no dish
     * (the buttons and labels of a ticket machine). They go to the end of the list, folded away.
     */
    static boolean isLeftover(PriceLayout.Item i, String translation) {
        if ("看不清".equals(translation)) return true;
        String t = i.text().trim();
        return !nie.translator.rtranslator.tabitalk.ocr.OcrLayout.needsTranslation(t) && !t.matches(".*[¥￥円:：時分%％月日].*");
    }

    static String price(PriceLayout.Item p) {
        String price = PriceText.of(p.text());
        // 二 and 一 differ by one stroke, 00円 is the end of a price whose beginning is hidden
        boolean kanji = p.text().matches(".*[一二三四五六七八九].*");
        return p.confidence() < (kanji ? 0.90f : SURE_PRICE) || price != null && !price.matches(".*[1-9].*") ? UNSURE_PRICE : price;
    }

    static <T extends PriceLayout.Item> List<Row<T>> of(List<T> labels) {
        Map<T, T> owner = PriceLayout.owners(labels), noteOf = PriceLayout.notes(labels);
        Map<T, Row<T>> rows = new IdentityHashMap<>();
        List<T> texts = new ArrayList<>();
        for (T l : labels) if (!owner.containsKey(l) && !noteOf.containsKey(l)) { texts.add(l); rows.put(l, new Row<>(l)); }
        for (T l : labels) {
            Row<T> r = rows.get(owner.containsKey(l) ? owner.get(l) : noteOf.get(l));
            if (r == null) continue;
            if (owner.containsKey(l)) { r.prices.add(price(l)); continue; }
            r.notes.add(l);
            String inside = PriceLayout.priceInNote(l.text());
            if (inside != null) r.prices.add(l.confidence() < SURE_PRICE ? UNSURE_PRICE : inside);
        }
        List<Row<T>> out = new ArrayList<>();
        for (T l : byColumn(texts)) {
            Row<T> r = rows.get(l);
            String own = r.prices.isEmpty() ? PriceText.inLine(l.text()) : null;
            if (own != null) { r.prices.add(l.confidence() < SURE_PRICE ? UNSURE_PRICE : own); r.priceInText = true; }
            out.add(r);
        }
        return out;
    }

    /**
     * A menu in two or three columns reads down one column, then the next. Columns are groups of at least four rows
     * whose left edges are clearly apart; anything else keeps the reading order it came in.
     */
    static <T extends PriceLayout.Item> List<T> byColumn(List<T> in) {
        List<T> sorted = new ArrayList<>();
        double left = Double.MAX_VALUE, right = 0;
        for (T l : in) {
            if (l.isVertical()) return in;
            sorted.add(l);
            left = Math.min(left, l.box().minX());
            right = Math.max(right, l.box().maxX());
        }
        if (sorted.size() < 8) return in;
        sorted.sort((a, b) -> Double.compare(a.box().minX(), b.box().minX()));
        List<List<T>> columns = new ArrayList<>();
        double last = -1e9;
        for (T l : sorted) {
            if (columns.isEmpty() || l.box().minX() - last > 0.12 * (right - left)) columns.add(new ArrayList<>());
            columns.get(columns.size() - 1).add(l);
            last = l.box().minX();
        }
        // a title or a lone note between columns belongs to the column on its left
        for (int i = columns.size() - 1; i > 0; i--) if (columns.get(i).size() < 4) columns.get(i - 1).addAll(columns.remove(i));
        if (columns.size() < 2 || columns.size() > 4 || columns.get(0).size() < 4) return in;
        List<T> out = new ArrayList<>();
        double top = Double.MAX_VALUE;                          // where all columns have begun: lines above are headings
        for (List<T> c : columns) {
            double t = Double.MAX_VALUE;
            for (T l : c) t = Math.min(t, l.box().minY());
            top = top == Double.MAX_VALUE ? t : Math.max(top, t);
        }
        double height = columns.get(0).get(0).box().maxY() - columns.get(0).get(0).box().minY();
        for (T l : in) if (l.box().maxY() < top - 0.5 * height) out.add(l);
        for (List<T> c : columns) for (T l : in) if (c.contains(l) && !out.contains(l)) out.add(l);
        return out;
    }
}
