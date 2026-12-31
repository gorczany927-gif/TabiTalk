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

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import nie.translator.rtranslator.R;
import nie.translator.rtranslator.tabitalk.ocr.PriceText;

/**
 * The readable half of a photo result: one row per text, Chinese large, Japanese below it, the price at the end of its
 * own dish. Touching a row marks it in the photo; the chosen row also offers reading aloud and the big view.
 */
final class PhotoResultList extends ScrollView {
    interface Listener {
        void onSelect(PhotoOverlayView.Label label);
        void onSpeak(PhotoOverlayView.Label label);
        void onOpen(PhotoOverlayView.Label label);
        /** A dish was put on the order or taken off it. */
        default void onOrder() { }
    }

    private static final class Row {
        View box, actions;
        TextView zh, ja, small;
        PhotoOverlayView.Label main;
        PhotoRows.Row<PhotoOverlayView.Label> row;
        List<PhotoOverlayView.Label> notes;
        /** Name of the dish for 点菜, null when the row is none. */
        @Nullable String dish;
        @Nullable TextView count;
        @Nullable View less;
    }

    private boolean menu;                          // several dishes: rows get a ＋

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

    void show(List<PhotoOverlayView.Label> labels) {
        list.removeAllViews();
        rows.clear();
        selected = null;
        unfold = null;
        scrollTo(0, 0);
        int number = 0;
        for (PhotoOverlayView.Label l : labels) l.number = 0;
        final List<PhotoRows.Row<PhotoOverlayView.Label>> left = new java.util.ArrayList<>(), all = PhotoRows.of(labels);
        int priced = 0, food = 0;
        for (PhotoRows.Row<PhotoOverlayView.Label> l : all) {
            String name = dish(l);
            if (name == null) continue;
            if (!l.prices.isEmpty()) priced++;
            if (Order.looksLikeFood(name)) food++;
        }
        menu = priced >= 2 || food >= 3;
        for (PhotoRows.Row<PhotoOverlayView.Label> l : all) {
            if (l.prices.isEmpty() && PhotoRows.isLeftover(l.main, l.main.translation)) { left.add(l); continue; }
            l.main.number = ++number;
            for (PhotoOverlayView.Label n : l.notes) n.number = number;
            add(l);
        }
        if (left.isEmpty()) return;
        int blurry = 0;
        for (PhotoRows.Row<PhotoOverlayView.Label> l : left) { l.main.number = ++number; if (PhotoTranslateActivity.TOO_BLURRY.equals(l.main.translation)) blurry++; }
        if (list.getChildCount() == 0) { for (PhotoRows.Row<PhotoOverlayView.Label> l : left) add(l); return; }
        final TextView more = ui.text("还有 " + left.size() + " 处" + (blurry == left.size() ? "看不清" : blurry == 0 ? "只有数字或字母" : "看不清，或只有数字、字母") + "，点开看", 16, false);
        more.setTextColor(ui.accent);
        more.setGravity(Gravity.CENTER);
        more.setMinHeight(ui.dp(56));
        unfold = () -> {
            unfold = null;
            list.removeView(more);
            for (PhotoRows.Row<PhotoOverlayView.Label> l : left) add(l);
        };
        more.setOnClickListener(v -> { if (unfold != null) unfold.run(); });
        list.addView(more);
    }

    @Nullable private Runnable unfold;             // shows the rows folded away

    private void add(PhotoRows.Row<PhotoOverlayView.Label> l) {
        if (list.getChildCount() > 0) {
            View line = new View(ui.context);
            line.setBackgroundColor(ui.separator);
            list.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, ui.dp(1) / 2)));
        }
        list.addView(row(l));
    }

    private View row(PhotoRows.Row<PhotoOverlayView.Label> row) {
        final PhotoOverlayView.Label l = row.main;
        Row r = new Row();
        r.main = l;
        r.row = row;
        r.notes = row.notes;
        LinearLayout box = ui.column();
        box.setPadding(ui.dp(8), ui.dp(11), ui.dp(8), ui.dp(11));
        LinearLayout top = ui.rowLayout();
        top.setGravity(Gravity.TOP);
        LinearLayout words = ui.column();
        TextView no = ui.text(Integer.toString(l.number), 14, false);
        no.setMinWidth(ui.dp(26));
        no.setPadding(0, ui.dp(5), 0, 0);
        top.addView(no);
        r.zh = ui.text("", 20, true);
        r.zh.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        r.ja = ui.text(l.original, 16, false);
        words.addView(r.zh);
        if (!row.notes.isEmpty()) {
            r.small = ui.text("", 17, false);
            words.addView(r.small);
        }
        words.addView(r.ja);
        top.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout end = ui.rowLayout();      // side by side: a menu shows more dishes at a time
        end.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        top.addView(end);
        if (!row.prices.isEmpty()) {
            boolean unsure = row.prices.contains(PhotoRows.UNSURE_PRICE);
            TextView p = ui.text(String.join("\n", row.prices), unsure ? 16 : 19, !unsure);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setGravity(Gravity.END);
            p.setPadding(ui.dp(12), 0, 0, 0);
            end.addView(p);
        }
        r.dish = menu ? dish(row) : null;
        if (r.dish != null && (!row.prices.isEmpty() || Order.looksLikeFood(r.dish))) end.addView(stepper(r));
        else r.dish = null;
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
        for (PhotoOverlayView.Label n : row.notes) rows.put(n, r);      // a touch on the small print finds its dish
        paint(l, r);
        return box;
    }

    /** What can be ordered: a name with Japanese letters that is no notice and was read. */
    @Nullable
    private static String dish(PhotoRows.Row<PhotoOverlayView.Label> row) {
        if (PhotoTranslateActivity.TOO_BLURRY.equals(row.main.translation) || PriceText.isPrice(row.main.original)) return null;
        String name = Order.dishName(row.main.original, row.priceInText);
        return Order.isDish(name) ? name : null;
    }

    private View stepper(Row r) {
        LinearLayout s = ui.rowLayout();
        s.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        r.less = ui.stepButton("－", false, "少点一份", v -> order(r, -1));
        r.count = ui.text("", 20, true);
        r.count.setGravity(Gravity.CENTER);
        r.count.setMinWidth(ui.dp(28));
        s.addView(r.less);
        s.addView(r.count);
        s.addView(ui.stepButton("＋", false, "点一份" + (r.main.translation == null ? "" : r.main.translation), v -> order(r, 1)));
        count(r);
        return s;
    }

    private void order(Row r, int change) {
        String zh = r.row.chinese(r.main.translation);
        Order.CURRENT.change(r.dish, zh == null ? "" : zh, Order.price(r.row.prices), r.main.confidence < 0.85f, change, System.currentTimeMillis());
        count(r);
        listener.onOrder();
    }

    private void count(Row r) {
        if (r.count == null || r.less == null) return;
        Order.Line l = Order.CURRENT.find(r.dish, Order.price(r.row.prices));
        int n = l == null ? 0 : l.count;
        r.count.setText(n == 0 ? "" : l.soldOut ? "卖完了" : Integer.toString(n));
        r.count.setVisibility(n > 0 ? VISIBLE : GONE);
        r.less.setVisibility(n > 0 ? VISIBLE : GONE);
    }

    /** So the last rows can be scrolled out from under what lies over the end of the list. */
    void roomBelow(int px) {
        if (list.getPaddingBottom() == ui.dp(16) + px) return;
        post(() -> list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), ui.dp(16) + px));
    }

    /** The order was changed on its own page. */
    void recount() { for (Row r : rows.values()) if (r.dish != null) count(r); }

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
        for (Map.Entry<PhotoOverlayView.Label, Row> e : rows.entrySet()) if (e.getKey() == e.getValue().main) paint(e.getKey(), e.getValue());
    }

    private void paint(PhotoOverlayView.Label l, Row r) {
        String price = PriceText.of(l.original), t = l.translation == null || price == null ? r.row.chinese(l.translation) : PhotoRows.price(l);
        String want = t == null ? "…" : t;
        if (!want.contentEquals(r.zh.getText())) r.zh.setText(want);
        r.zh.setTextColor(t == null || PhotoTranslateActivity.TOO_BLURRY.equals(t) ? ui.secondary : ui.foreground);
        if (r.small != null) {
            StringBuilder sb = new StringBuilder();
            for (PhotoOverlayView.Label n : r.notes) if (n.translation != null && !PhotoTranslateActivity.TOO_BLURRY.equals(n.translation)) sb.append(sb.length() > 0 ? "\n" : "").append(r.row.note(n, n.translation));
            r.small.setText(sb);
            r.small.setVisibility(sb.length() > 0 ? VISIBLE : GONE);
        }
        int same = t != null && t.equals(l.original) ? GONE : VISIBLE;   // a number is not shown twice
        if (r.ja.getVisibility() != same) r.ja.setVisibility(same);
    }

    /** Marks one row and scrolls it into view; null clears the mark. */
    void select(@Nullable PhotoOverlayView.Label l, boolean scroll) {
        Row old = selected == null ? null : rows.get(selected);
        if (old != null) { old.box.setBackground(null); old.actions.setVisibility(GONE); }
        selected = l;
        if (l != null && !rows.containsKey(l) && unfold != null) unfold.run();
        Row r = l == null ? null : rows.get(l);
        if (r == null) return;
        r.box.setBackground(ui.rounded(ui.accentSoft, 14));
        r.actions.setVisibility(VISIBLE);
        if (scroll) post(() -> smoothScrollTo(0, Math.max(0, r.box.getTop() - ui.dp(40))));
    }
}
