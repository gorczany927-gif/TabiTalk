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

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Which price and which small print belong to which dish on a photograph of a menu, a ticket machine or a shelf.
 * A wrong price beside a dish is worse than none, so a price that could belong to two dishes belongs to neither.
 * <ul>
 *   <li>lists: the price stands at the end of the line, seen along the slope of the photograph;</li>
 *   <li>buttons and price tags: the price stands under the name. Whether a page is made of these is decided for the whole
 *       page, because on a ticket machine the name on the next button is often level with a price;</li>
 *   <li>vertical menus: the price stands under its column.</li>
 * </ul>
 * Pure Java, tested on the JVM.
 */
public final class PriceLayout {
    private PriceLayout() { }

    /** A text on the photograph. */
    public interface Item {
        Quad box();
        boolean isVertical();
        String text();
        /** How sure the reader is, 0 to 1. */
        default float confidence() { return 1f; }
    }

    private static final Pattern NOTE = Pattern.compile("^[(（\\[][^)）\\]]{1,14}[)）\\]]$|^\\d+\\s*人前.{0,6}$|^(税込|税抜|税別|税込み|税込価格)$|^[+＋].{1,8}$|^[^\\d]{2,12}付き?$");
    private static final Pattern SIZE = Pattern.compile("^[・·.\\s]*[(（]?(特大|大盛り?|中盛り?|並盛?|小盛?|大|中|小|並|ハーフ|半)[)）]?[\\s・·.…:：]*(?=[¥￥Y\\d])");
    private static final Pattern HEADING = Pattern.compile("^[【\\[［<＜〈].*[】\\]］>＞〉]$");

    /** 「（中）…￥450」: a size of the dish above with its own price. */
    public static boolean isSize(String text) {
        java.util.regex.Matcher m = SIZE.matcher(text.trim());
        return m.find() && PriceText.isPrice(text.trim().substring(m.end()).replaceFirst("\\s*[(（][^¥￥)）]*[)）]?$", ""));
    }

    private static final Pattern PRICED_NOTE = Pattern.compile("^([(（\\[][^)）\\]]{1,16}[)）\\]])[\\s.…‥・·･]*([¥￥]?\\d[\\d,.]*\\s*円?)$");

    /** 「(猿払村産ホタテ使用)…420円」: small print that carries the price of the dish above. The price, or null. */
    public static String priceInNote(String text) {
        java.util.regex.Matcher m = PRICED_NOTE.matcher(text.trim());
        return m.matches() ? PriceText.of(m.group(2)) : null;
    }

    /** Small print that says something about the dish it stands with. */
    public static boolean isNote(String text) {
        String t = text.trim();
        return !HEADING.matcher(t).matches() && (NOTE.matcher(t).matches() || isSize(t) || priceInNote(t) != null);
    }

    /** 「お水はセルフサービスでお願い致します。」: speaks to the guest, has no price. */
    private static final Pattern SENTENCE = Pattern.compile("^.{6,}(ます|です|ません|ください|下さい)[。.!！]*$|^.{12,}。$");

    static boolean isName(Item i) {
        return !SENTENCE.matcher(i.text().trim()).matches() && !PriceText.isPrice(i.text()) && !isNote(i.text()) && !HEADING.matcher(i.text().trim()).matches() && OcrLayout.needsTranslation(i.text());
    }

    /** Position of b seen from a, along a's own line and across it, in pixels. */
    private static double[] from(Item a, Item b) {
        Quad q = a.box(), r = b.box();
        double ux = q.x[1] - q.x[0], uy = q.y[1] - q.y[0], n = Math.hypot(ux, uy);
        if (n < 1e-6) { ux = 1; uy = 0; } else { ux /= n; uy /= n; }
        double dx = r.centerX() - q.centerX(), dy = r.centerY() - q.centerY();
        return new double[]{dx * ux + dy * uy, -dx * uy + dy * ux};
    }

    private static double letter(Item i) { return i.isVertical() ? i.box().width() : i.box().height(); }

    /** Distance from the end of the name to the price on the same line, in letters; NaN when it is not on that line. */
    private static double beside(Item name, Item price) {
        if (name.isVertical()) return Double.NaN;
        double h = Math.max(letter(name), letter(price));
        double[] d = from(name, price);
        if (Math.abs(d[1]) > 0.55 * h) return Double.NaN;
        double gap = (d[0] - name.box().width() / 2 - price.box().width() / 2) / h;
        // 「……280円」: the dots reach into the name
        boolean dots = price.text().trim().matches("^[…‥・·･.].*");
        return gap < (dots ? -0.9 : -0.5) ? Double.NaN : Math.max(0, gap);
    }

    /** Distance from the name down to the price under it, in letters; NaN when the price is not under it. */
    private static double below(Item name, Item price) {
        double[] d = from(name, price);
        double wn = name.box().width(), wp = price.box().width(), h = Math.min(letter(name), letter(price));
        if (name.isVertical()) return Double.NaN;
        double gap = (d[1] - name.box().height() / 2 - price.box().height() / 2) / h;
        if (gap < -0.6 || gap > 1.2) return Double.NaN;
        double over = Math.min(wn / 2, d[0] + wp / 2) - Math.max(-wn / 2, d[0] - wp / 2);
        // on a button the price stands at the right end, sometimes a little further out than a short name
        if (over < 0.3 * Math.min(wn, wp) && !(d[0] > 0 && d[0] - wp / 2 - wn / 2 < 0.8 * h)) return Double.NaN;
        return Math.max(0, gap);
    }

    /** True when most prices of the page stand under a name and not beside one: buttons, tags. */
    static boolean isButtons(List<? extends Item> items) {
        int only = 0, line = 0;
        for (Item p : items) {
            if (!PriceText.isPrice(p.text()) || p.isVertical()) continue;
            boolean l = false, u = false;
            for (Item t : items) {
                if (t == p || !isName(t)) continue;
                if (!Double.isNaN(beside(t, p))) l = true;
                if (!Double.isNaN(below(t, p))) u = true;
            }
            if (u && !l) only++; else if (l && !u) line++;
        }
        return only >= 2 && only > line;
    }

    /** The dish every price belongs to; prices nobody can be sure about are absent. */
    public static <T extends Item> Map<T, T> owners(List<T> items) {
        Map<T, T> owner = new IdentityHashMap<>(), notes = notes(items);
        Map<T, Double> how = new IdentityHashMap<>();
        boolean buttons = isButtons(items);
        List<T> prices = new ArrayList<>();
        for (T p : items) if (PriceText.isPrice(p.text())) prices.add(p);
        for (T p : prices) {
            if (p.isVertical()) continue;
            T l = null, u = null;
            double gl = Double.MAX_VALUE, gu = Double.MAX_VALUE;
            for (T t : items) {
                // under or beside small print: the price is that of the dish the small print belongs to
                if (t == p || !isName(t) && !notes.containsKey(t)) continue;
                double a = beside(t, p), b = below(t, p);
                if (!Double.isNaN(a) && a < gl) { gl = a; l = t; }
                if (!Double.isNaN(b) && b < gu) { gu = b; u = t; }
            }
            T best = null;
            double gap = 0;
            if (buttons) {
                if (u != null) { best = u; gap = gu; } else if (l != null && gl < 1) { best = l; gap = gl; }
            } else if (l != null && gl < 30 && !(gl > 4 && u != null && gu < 0.8)) { best = l; gap = gl; }
            else if (u != null && gu < 0.8) { best = u; gap = gu + 100; }   // only if the dish has no price on its own line
            if (best == null) continue;
            if (notes.containsKey(best)) best = notes.get(best);
            owner.put(p, best);
            how.put(p, gap);
        }
        if (!buttons) {
            // far to the right of a name: only believed when other lines of the page end in the same column of prices
            for (T p : prices) {
                if (!owner.containsKey(p) || how.get(p) < 5 || how.get(p) >= 100) continue;
                int same = 0;
                for (T q : prices) {
                    if (q == p || !owner.containsKey(q) || how.get(q) >= 100) continue;
                    double h = Math.max(p.box().height(), q.box().height()), lean = 0.12 * Math.abs(p.box().centerY() - q.box().centerY());
                    if (Math.abs(p.box().maxX() - q.box().maxX()) < 2 * h + lean || Math.abs(p.box().minX() - q.box().minX()) < 2 * h + lean) same++;
                }
                if (same < (how.get(p) < 10 ? 1 : 2)) owner.remove(p);
            }
        }
        // one price each: a second one is only believed when it follows the first closely (old price, new price)
        for (T a : prices) {
            for (T b : prices) {
                T o = owner.get(a);
                if (a == b || o == null || owner.get(b) != o || how.get(a) > how.get(b)) continue;
                double after = beside(a, b);
                if (!buttons && after < 2.5) continue;          // NaN: not on the same line
                owner.remove(b);
            }
        }
        underSmallPrint(items, prices, owner);
        pictures(items, prices, owner);
        columns(items, prices, owner);
        return owner;
    }

    /**
     * On a ticket machine a line too small to read (280g) often stands between the name and the price. A price without a dish
     * takes the name above it when that name has no price yet and nothing else that is a name or a price stands between.
     */
    private static <T extends Item> void underSmallPrint(List<T> items, List<T> prices, Map<T, T> owner) {
        Map<T, T> found = new IdentityHashMap<>();
        for (T p : prices) {
            if (p.isVertical() || owner.containsKey(p)) continue;
            T best = null;
            double near = 3.2, next = 99;
            for (T t : items) {
                if (t == p || t.isVertical() || !isName(t)) continue;
                double[] d = from(t, p);
                double h = Math.max(letter(t), letter(p)), gap = (d[1] - t.box().height() / 2 - p.box().height() / 2) / h;
                double over = Math.min(t.box().width() / 2, d[0] + p.box().width() / 2) - Math.max(-t.box().width() / 2, d[0] - p.box().width() / 2);
                if (gap < -0.3 || gap >= 3.2 || letter(t) < 0.6 * letter(p)) continue;
                // the price stands at the right end of the button, sometimes just outside a short name
                if (over < 0.3 * Math.min(p.box().width(), t.box().width()) && !(d[0] > 0 && -over < 0.9 * h)) continue;
                if (gap < near) { next = near; near = gap; best = t; } else next = Math.min(next, gap);
            }
            // another name in between, or two names as near: not sure enough
            if (best != null && !owner.containsValue(best) && (next > 3.1 || next > near + 0.6)) {
                if (found.containsValue(best)) { found.values().remove(best); continue; }
                found.put(p, best);
            }
        }
        // one stray hit proves nothing; a page where several prices stand like this does
        if (found.size() >= 3) owner.putAll(found);
    }

    /**
     * Picture menus: the name, a photograph of the dish, the price, one such card beside the other. The distance from name to
     * price is the same on all cards of a page, so it is looked for on the whole page: at least three cards must share it.
     */
    private static <T extends Item> void pictures(List<T> items, List<T> prices, Map<T, T> owner) {
        List<T> flat = new ArrayList<>();
        for (T p : prices) if (!p.isVertical()) flat.add(p);
        if (flat.size() < 3) return;
        List<Object[]> pairs = new ArrayList<>();             // price, name, distance in letters, distance to the side
        for (T p : flat) {
            double h = letter(p);
            for (T t : items) {
                if (t.isVertical() || !isName(t) || t.text().trim().length() > 16 || letter(t) < 0.6 * h || letter(t) > 2.5 * h) continue;
                double[] d = from(t, p);
                double down = d[1] / h, side = Math.abs(d[0]) - t.box().width() / 2;
                if (down < 2.2 || down > 11 || side > (d[0] > 0 ? 2 : 0.3) * h) continue;
                boolean hidden = false;                       // another price beside the name or between them: that one is nearer
                for (T o : flat) {
                    if (o == p) continue;
                    double[] e = from(t, o);
                    if (e[1] > -0.6 * h && e[1] < d[1] - 0.8 * h && Math.abs(e[0]) - t.box().width() / 2 < (e[0] > 0 ? 2 : 0.3) * h) { hidden = true; break; }
                }
                if (!hidden) pairs.add(new Object[]{p, t, down, Math.abs(d[0]) / h});
            }
        }
        Map<T, T> best = new IdentityHashMap<>();
        double bestAt = 0;
        for (Object[] at : pairs) {
            Map<T, T> m = cards(pairs, (Double) at[2]);
            if (m.size() > best.size()) { best = m; bestAt = (Double) at[2]; }
        }
        if (best.size() < 3) return;
        for (Object[] at : pairs) {
            double v = (Double) at[2];                        // a second distance that fits as well: nobody can tell
            if (Math.abs(v - bestAt) > 0.35 * bestAt && cards(pairs, v).size() > 0.7 * best.size()) return;
        }
        // when most of the page is made of cards, words beside a price are praise for the dish and not its name
        boolean all = best.size() >= (best.size() >= 5 ? 0.6 : 0.95) * flat.size();
        for (Map.Entry<T, T> c : best.entrySet()) {
            T p = c.getKey(), t = c.getValue();
            if (owner.get(p) == t || owner.containsValue(t) || owner.containsKey(p) && !all) continue;
            owner.put(p, t);
        }
    }

    /** The cards of a page on which the price stands {@code at} letters under the name; one price for one name. */
    @SuppressWarnings("unchecked")
    private static <T> Map<T, T> cards(List<Object[]> pairs, double at) {
        Map<T, T> m = new IdentityHashMap<>();
        Map<T, Double> off = new IdentityHashMap<>();
        for (Object[] c : pairs) {
            if (Math.abs((Double) c[2] - at) > 0.12 * at + 0.2) continue;
            T p = (T) c[0], t = (T) c[1];
            double side = (Double) c[3];
            if (m.containsKey(p) && off.get(p) <= side) continue;
            boolean taken = false;
            for (T q : new ArrayList<>(m.keySet())) if (q != p && m.get(q) == t) { if (off.get(q) <= side) taken = true; else { m.remove(q); off.remove(q); } }
            if (taken) continue;
            m.put(p, t);
            off.put(p, side);
        }
        return m;
    }

    /**
     * Vertical menus: a row of prices under a row of names, both on a photograph taken at an angle, so a price is not
     * straight under its name. The whole row is laid over the names at once, shifted and stretched a little; the fit that
     * gives most prices a name wins. When a fit one column further on is as good, the row gets no prices at all.
     */
    private static <T extends Item> void columns(List<T> items, List<T> prices, Map<T, T> owner) {
        List<T> left = new ArrayList<>();
        double wide = 0;
        for (T p : prices) if (p.isVertical()) { left.add(p); wide += p.box().width(); }
        if (left.isEmpty()) return;
        final double w = wide / left.size();
        left.sort((a, b) -> Double.compare(b.box().centerX(), a.box().centerX()));
        while (!left.isEmpty()) {
            List<T> row = new ArrayList<>();
            row.add(left.remove(0));
            for (boolean more = true; more; ) {
                more = false;
                for (T p : left) {
                    Quad a = row.get(row.size() - 1).box(), b = p.box();
                    if (Math.abs(a.centerX() - b.centerX()) > 2.6 * w || Math.abs(a.minY() - b.minY()) > 1.2 * w && Math.abs(a.maxY() - b.maxY()) > 1.2 * w) continue;
                    row.add(p);
                    left.remove(p);
                    more = true;
                    break;
                }
            }
            List<T> names = new ArrayList<>();
            double from = Double.MAX_VALUE, to = -Double.MAX_VALUE;
            for (T p : row) { from = Math.min(from, p.box().minX()); to = Math.max(to, p.box().maxX()); }
            for (T t : items) {
                if (!t.isVertical() || !isName(t)) continue;
                Quad q = t.box();
                if (q.centerX() < from - 3 * w || q.centerX() > to + 3 * w || q.maxY() > row.get(0).box().minY() + 0.8 * w) continue;
                boolean hidden = false;
                for (T o : items) {
                    if (o == t || row.contains(o) || !o.isVertical()) continue;
                    Quad r = o.box();
                    // another price or a lower name stands between
                    if (Math.abs(r.centerX() - q.centerX()) < 0.7 * w && r.minY() > q.maxY() - 0.5 * w && r.maxY() < row.get(0).box().minY() + 0.8 * w && (PriceText.isPrice(o.text()) || isName(o))) { hidden = true; break; }
                }
                if (!hidden) names.add(t);
            }
            if (names.isEmpty()) continue;
            double mid = (from + to) / 2, bestShift = 0, bestStretch = 0, bestScore = -1;
            for (double k = -0.12; k <= 0.121; k += 0.02) for (double s = -2.4 * w; s <= 2.4 * w; s += 0.1 * w) {
                double score = fit(row, names, mid, s, k, w, null) - 0.15 * Math.abs(s) / w - 2 * Math.abs(k);
                if (score > bestScore) { bestScore = score; bestShift = s; bestStretch = k; }
            }
            double other = -1;
            for (double k = -0.12; k <= 0.121; k += 0.02) for (double s = -2.4 * w; s <= 2.4 * w; s += 0.1 * w)
                if (Math.abs(s - bestShift) > 0.8 * w) other = Math.max(other, fit(row, names, mid, s, k, w, null) - 0.15 * Math.abs(s) / w - 2 * Math.abs(k));
            boolean sure = row.size() == 1 ? names.size() == 1 && Math.abs(bestShift) < 0.6 * w : bestScore - other > 0.6 && bestScore > 0.6 * row.size();
            if (sure) fit(row, names, mid, bestShift, bestStretch, w, owner);
        }
    }

    /** How many prices meet a name of their own under this shift and stretch (each counts less the further off it is). */
    private static <T extends Item> double fit(List<T> row, List<T> names, double mid, double shift, double stretch, double w, Map<T, T> into) {
        double score = 0;
        for (T p : row) {
            double x = p.box().centerX() + shift + stretch * (p.box().centerX() - mid);
            T best = null;
            double off = 0.5 * w;
            for (T t : names) {
                double top = Math.abs(x - t.box().centerX());
                if (top < off) { off = top; best = t; }
            }
            if (best == null) continue;
            score += 1 - 0.8 * off / w;
            if (into != null && !into.containsValue(best)) into.put(p, best);
        }
        return score;
    }

    /** The dish every piece of small print belongs to: on the same line to its left, or right above it. */
    public static <T extends Item> Map<T, T> notes(List<T> items) {
        Map<T, T> owner = new IdentityHashMap<>();
        for (T n : items) {
            if (n.isVertical() || !isNote(n.text()) || PriceText.isPrice(n.text())) continue;
            T best = null;
            double near = Double.MAX_VALUE;
            for (T t : items) {
                if (t == n || t.isVertical() || !isName(t)) continue;
                double[] d = from(t, n);
                double h = Math.max(letter(t), letter(n)), a = beside(t, n);
                double gap = (d[1] - t.box().height() / 2 - n.box().height() / 2) / h;
                double over = Math.min(t.box().width() / 2, d[0] + n.box().width() / 2) - Math.max(-t.box().width() / 2, d[0] - n.box().width() / 2);
                boolean under = gap > -0.6 && gap < (isSize(n.text()) ? 3.2 : 0.9) && (over > 0.3 * n.box().width() || isSize(n.text()) && Math.abs(d[0]) < t.box().width());
                double g = !Double.isNaN(a) && a < 3 ? a : under ? Math.max(0, gap) + 0.2 : Double.NaN;
                if (!Double.isNaN(g) && g < near) { near = g; best = t; }
            }
            if (best != null) owner.put(n, best);
        }
        return owner;
    }

    /**
     * On a button a long name is set in two lines (スープカレー／ラーメン 700円). Lines standing closely over each other above one
     * price are one name. Returns the lines of every such name from top to bottom.
     */
    static <T extends Item> List<List<T>> namesOnButtons(List<T> items) {
        List<List<T>> out = new ArrayList<>();
        if (!isButtons(items)) return out;
        Map<T, T> owner = owners(items);
        java.util.Set<T> used = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        used.addAll(owner.values());
        for (T first : new ArrayList<>(new java.util.LinkedHashSet<>(owner.values()))) {
            List<T> lines = new ArrayList<>();
            lines.add(first);
            for (T low = first; lines.size() < 4; ) {
                T up = null;
                double near = 0.45;
                for (T t : items) {
                    if (used.contains(t) || !isName(t) || t.isVertical()) continue;
                    double[] d = from(t, low);
                    double ht = t.box().height(), hl = low.box().height(), h = Math.min(ht, hl);
                    if (Math.max(ht, hl) > 1.6 * h) continue;
                    double gap = (d[1] - ht / 2 - hl / 2) / h;
                    double over = Math.min(t.box().width() / 2, d[0] + low.box().width() / 2) - Math.max(-t.box().width() / 2, d[0] - low.box().width() / 2);
                    if (gap < -0.5 || gap > near || over < 0.5 * Math.min(t.box().width(), low.box().width())) continue;
                    near = gap;
                    up = t;
                }
                if (up == null) break;
                used.add(up);
                lines.add(0, up);
                low = up;
            }
            if (lines.size() > 1) out.add(lines);
        }
        return out;
    }
}
