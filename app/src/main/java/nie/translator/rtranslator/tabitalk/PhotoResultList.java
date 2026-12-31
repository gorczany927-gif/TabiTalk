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

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import nie.translator.rtranslator.R;
import nie.translator.rtranslator.tabitalk.ocr.OcrLayout;
import nie.translator.rtranslator.tabitalk.ocr.Quad;

/**
 * The readable half of a photo result: one row per text, Chinese large, Japanese below it, the price at the end of its
 * own dish. Touching a row marks it in the photo; the chosen row also offers reading aloud and the big view.
 */
final class PhotoResultList extends ScrollView {
    interface Listener {
        void onSelect(PhotoOverlayView.Label label);
        void onSpeak(PhotoOverlayView.Label label);
        void onOpen(PhotoOverlayView.Label label);
    }

    private static final Pattern PRICE = Pattern.compile("^[\\s(（]*([¥￥]\\s*[\\d０-９][\\d０-９,，.]*|[\\d０-９][\\d０-９,，.]*\\s*円|[\\d０-９]{1,3}[,，][\\d０-９]{3}|[\\d０-９]{3,5})\\s*[)）]?\\s*[-－ー]?$");

    private static final class Row {
        View box, actions;
        TextView zh, ja;
    }

    private final TabiUi ui;
    private final LinearLayout list;
    private final Map<PhotoOverlayView.Label, Row> rows = new IdentityHashMap<>();
    @Nullable private PhotoOverlayView.Label selected;
    private final Listener listener;

    PhotoResultList(TabiUi ui, Listener listener) {
        super(ui.context);
        this.ui = ui;
        this.listener = listener;
        setVerticalScrollBarEnabled(false);
        list = ui.column();
        list.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(16));
        addView(list);
    }

    static boolean isPrice(String text) { return PRICE.matcher(text).matches(); }

    /**
     * Which text every price belongs to: the nearest text on its left at the same height, or for vertical menus the
     * column above it. Prices that belong to nothing are absent and stay rows of their own.
     */
    static Map<PhotoOverlayView.Label, PhotoOverlayView.Label> prices(List<PhotoOverlayView.Label> labels) {
        Map<PhotoOverlayView.Label, PhotoOverlayView.Label> owner = new IdentityHashMap<>();
        for (PhotoOverlayView.Label p : labels) {
            if (!isPrice(p.original)) continue;
            Quad b = p.box;
            PhotoOverlayView.Label best = null;
            double bestGap = Double.MAX_VALUE;
            for (PhotoOverlayView.Label t : labels) {
                if (t == p || !OcrLayout.needsTranslation(t.original)) continue;
                Quad q = t.box;
                double gap;
                if (t.vertical) {
                    double over = Math.min(b.maxX(), q.maxX()) - Math.max(b.minX(), q.minX());
                    if (over < 0.4 * Math.min(b.maxX() - b.minX(), q.maxX() - q.minX())) continue;
                    gap = b.minY() - q.maxY();
                    if (gap < -0.3 * (b.maxY() - b.minY())) continue;
                } else {
                    double over = Math.min(b.maxY(), q.maxY()) - Math.max(b.minY(), q.minY());
                    if (over < 0.5 * Math.min(b.maxY() - b.minY(), q.maxY() - q.minY())) continue;
                    gap = b.minX() - q.maxX();
                    if (gap < -0.3 * (b.maxX() - b.minX())) continue;
                }
                if (gap < bestGap) { bestGap = gap; best = t; }
            }
            if (best != null) owner.put(p, best);
        }
        return owner;
    }

    /**
     * A menu in two or three columns reads down one column, then the next. Columns are groups of at least four rows
     * whose left edges are clearly apart; anything else keeps the reading order it came in.
     */
    static List<PhotoOverlayView.Label> byColumn(List<PhotoOverlayView.Label> in) {
        List<PhotoOverlayView.Label> sorted = new ArrayList<>();
        double left = Double.MAX_VALUE, right = 0;
        for (PhotoOverlayView.Label l : in) {
            if (l.vertical) return in;
            sorted.add(l);
            left = Math.min(left, l.box.minX());
            right = Math.max(right, l.box.maxX());
        }
        if (sorted.size() < 8) return in;
        sorted.sort((a, b) -> Double.compare(a.box.minX(), b.box.minX()));
        List<List<PhotoOverlayView.Label>> columns = new ArrayList<>();
        double last = -1e9;
        for (PhotoOverlayView.Label l : sorted) {
            if (columns.isEmpty() || l.box.minX() - last > 0.12 * (right - left)) columns.add(new ArrayList<>());
            columns.get(columns.size() - 1).add(l);
            last = l.box.minX();
        }
        // a title or a lone note between columns belongs to the column on its left
        for (int i = columns.size() - 1; i > 0; i--) if (columns.get(i).size() < 4) columns.get(i - 1).addAll(columns.remove(i));
        if (columns.size() < 2 || columns.size() > 4 || columns.get(0).size() < 4) return in;
        List<PhotoOverlayView.Label> out = new ArrayList<>();
        double top = Double.MAX_VALUE;                          // where all columns have begun: lines above are headings
        for (List<PhotoOverlayView.Label> c : columns) {
            double t = Double.MAX_VALUE;
            for (PhotoOverlayView.Label l : c) t = Math.min(t, l.box.minY());
            top = top == Double.MAX_VALUE ? t : Math.max(top, t);
        }
        double height = columns.get(0).get(0).box.maxY() - columns.get(0).get(0).box.minY();
        for (PhotoOverlayView.Label l : in) if (l.box.maxY() < top - 0.5 * height) out.add(l);
        for (List<PhotoOverlayView.Label> c : columns) for (PhotoOverlayView.Label l : in) if (c.contains(l) && !out.contains(l)) out.add(l);
        return out;
    }

    void show(List<PhotoOverlayView.Label> labels) {
        list.removeAllViews();
        rows.clear();
        selected = null;
        scrollTo(0, 0);
        Map<PhotoOverlayView.Label, PhotoOverlayView.Label> owner = prices(labels);
        Map<PhotoOverlayView.Label, List<String>> priceOf = new IdentityHashMap<>();
        for (PhotoOverlayView.Label p : labels) {
            PhotoOverlayView.Label t = owner.get(p);
            if (t != null) priceOf.computeIfAbsent(t, k -> new ArrayList<>()).add(p.original.trim());
        }
        List<PhotoOverlayView.Label> texts = new ArrayList<>();
        for (PhotoOverlayView.Label l : labels) if (!owner.containsKey(l)) texts.add(l);
        for (PhotoOverlayView.Label l : byColumn(texts)) {
            if (list.getChildCount() > 0) {
                View line = new View(ui.context);
                line.setBackgroundColor(ui.separator);
                list.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2)));
            }
            list.addView(row(l, priceOf.get(l)));
        }
    }

    private View row(PhotoOverlayView.Label l, @Nullable List<String> price) {
        Row r = new Row();
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(8), ui.dp(11), ui.dp(8), ui.dp(11));
        LinearLayout top = ui.rowLayout();
        top.setGravity(Gravity.TOP);
        LinearLayout words = ui.column();
        r.zh = ui.text("", 20, true);
        r.zh.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        r.ja = ui.text(l.original, 16, false);
        words.addView(r.zh);
        words.addView(r.ja);
        top.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (price != null) {
            TextView p = ui.text(String.join("\n", price), 19, true);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setGravity(Gravity.END);
            p.setPadding(ui.dp(12), 0, 0, 0);
            top.addView(p);
        }
        box.addView(top);
        LinearLayout actions = ui.rowLayout();
        actions.setPadding(0, ui.dp(10), 0, ui.dp(2));
        actions.addView(action(R.drawable.tt_volume_2, "读日语", v -> listener.onSpeak(l)));
        actions.addView(action(R.drawable.tt_zoom_in, "放大", v -> listener.onOpen(l)));
        actions.setVisibility(GONE);
        box.addView(actions);
        box.setOnClickListener(v -> listener.onSelect(l));
        r.box = box;
        r.actions = actions;
        rows.put(l, r);
        paint(l, r);
        return box;
    }

    private View action(int icon, String title, OnClickListener click) {
        LinearLayout b = ui.rowLayout();
        b.setBackground(ui.pressable(ui.card, 24));
        b.setPadding(ui.dp(14), 0, ui.dp(16), 0);
        b.setMinimumHeight(ui.dp(48));
        b.addView(ui.icon(icon, ui.accent, 20));
        TextView t = ui.text(title, 17, false);
        t.setTextColor(ui.accent);
        t.setPadding(ui.dp(8), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(ui.dp(10));
        b.setLayoutParams(lp);
        return b;
    }

    /** Puts newly arrived translations into their rows. */
    void refresh() {
        for (Map.Entry<PhotoOverlayView.Label, Row> e : rows.entrySet()) paint(e.getKey(), e.getValue());
    }

    private void paint(PhotoOverlayView.Label l, Row r) {
        String t = l.translation;
        String want = t == null ? "…" : t;
        if (!want.contentEquals(r.zh.getText())) r.zh.setText(want);
        r.zh.setTextColor(t == null || PhotoTranslateActivity.TOO_BLURRY.equals(t) ? ui.secondary : ui.foreground);
        int same = t != null && t.equals(l.original) ? GONE : VISIBLE;   // a number is not shown twice
        if (r.ja.getVisibility() != same) r.ja.setVisibility(same);
    }

    /** Marks one row and scrolls it into view; null clears the mark. */
    void select(@Nullable PhotoOverlayView.Label l, boolean scroll) {
        Row old = selected == null ? null : rows.get(selected);
        if (old != null) { old.box.setBackground(null); old.actions.setVisibility(GONE); }
        selected = l;
        Row r = l == null ? null : rows.get(l);
        if (r == null) return;
        r.box.setBackground(ui.rounded(ui.accentSoft, 14));
        r.actions.setVisibility(VISIBLE);
        if (scroll) post(() -> smoothScrollTo(0, Math.max(0, r.box.getTop() - ui.dp(40))));
    }
}
