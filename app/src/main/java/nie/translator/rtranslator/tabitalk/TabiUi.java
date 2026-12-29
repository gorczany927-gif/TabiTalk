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

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import nie.translator.rtranslator.R;

/**
 * TabiTalk's design system, in the style of Apple's Human Interface Guidelines, built in code:
 * grouped grey background, white rounded "inset grouped" cards, large bold titles, system blue tint,
 * rounded-square coloured icons, and the iOS system colours for light and dark mode.
 * Fonts are the phone's own; icons are Lucide (ISC licence). Text stays at least 18 sp (UX rule).
 */
final class TabiUi {
    final Context context;
    final boolean dark;
    /** Grouped background (iOS systemGroupedBackground). */
    final int background;
    /** Cards and cells (secondarySystemGroupedBackground). */
    final int card;
    /** Pressed / tertiary fill. */
    final int fill;
    final int foreground;
    final int secondary;
    final int separator;
    /** Tint: iOS system blue. */
    final int accent;
    final int onAccent;
    final int red, green, orange, indigo, purple, teal, pink, yellow, gray;

    TabiUi(Context context) {
        this.context = context;
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? Color.BLACK : Color.rgb(242, 242, 247);
        card = dark ? Color.rgb(28, 28, 30) : Color.WHITE;
        fill = dark ? Color.rgb(44, 44, 46) : Color.rgb(229, 229, 234);
        foreground = dark ? Color.WHITE : Color.BLACK;
        secondary = dark ? Color.rgb(152, 152, 159) : Color.rgb(108, 108, 112);
        separator = dark ? Color.rgb(56, 56, 58) : Color.rgb(198, 198, 200);
        accent = dark ? Color.rgb(10, 132, 255) : Color.rgb(0, 122, 255);
        onAccent = Color.WHITE;
        red = dark ? Color.rgb(255, 69, 58) : Color.rgb(255, 59, 48);
        green = dark ? Color.rgb(48, 209, 88) : Color.rgb(52, 199, 89);
        orange = dark ? Color.rgb(255, 159, 10) : Color.rgb(255, 149, 0);
        indigo = dark ? Color.rgb(94, 92, 230) : Color.rgb(88, 86, 214);
        purple = dark ? Color.rgb(191, 90, 242) : Color.rgb(175, 82, 222);
        teal = dark ? Color.rgb(64, 200, 224) : Color.rgb(48, 176, 199);
        pink = dark ? Color.rgb(255, 55, 95) : Color.rgb(255, 45, 85);
        yellow = dark ? Color.rgb(255, 214, 10) : Color.rgb(255, 204, 0);
        gray = dark ? Color.rgb(142, 142, 147) : Color.rgb(142, 142, 147);
    }

    int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    /** Status and navigation bars in the screen's background colour, with dark or light icons to match. */
    void applyWindow(Activity a) {
        Window w = a.getWindow();
        w.setStatusBarColor(background);
        w.setNavigationBarColor(background);
        View d = w.getDecorView();
        int flags = d.getSystemUiVisibility();
        if (!dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        d.setSystemUiVisibility(flags);
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout rowLayout() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    TextView text(String value, int sp, boolean bold) {
        TextView tv = new TextView(context);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(18, sp));
        tv.setTextColor(bold ? foreground : secondary);
        tv.setLineSpacing(0, 1.12f);
        if (bold) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return tv;
    }

    /** iOS large title (34). */
    TextView largeTitle(String value) {
        TextView tv = text(value, 34, true);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setLetterSpacing(-0.01f);
        return tv;
    }

    /** Small grey section header above a card, like iOS Settings. */
    TextView sectionHeader(String value) {
        TextView tv = new TextView(context);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        tv.setTextColor(secondary);
        tv.setPadding(dp(16), dp(20), dp(16), dp(6));
        return tv;
    }

    GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    /** Background with the system's press ripple, clipped to the rounded shape. */
    Drawable pressable(int color, int radiusDp) {
        GradientDrawable shape = rounded(color, radiusDp);
        int ripple = dark ? Color.argb(60, 255, 255, 255) : Color.argb(36, 0, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(ripple), shape, rounded(Color.WHITE, radiusDp));
    }

    /** A Lucide icon tinted {@code color}. */
    ImageView icon(int drawable, int color, int sizeDp) {
        ImageView iv = new ImageView(context);
        iv.setImageResource(drawable);
        iv.setImageTintList(ColorStateList.valueOf(color));
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    /** White icon on a rounded-square coloured tile, like the icons in iOS Settings. */
    View iconTile(int drawable, int color, int sizeDp) {
        FrameLayout tile = new FrameLayout(context);
        tile.setBackground(rounded(color, Math.max(6, sizeDp / 4)));
        ImageView iv = icon(drawable, Color.WHITE, Math.round(sizeDp * 0.6f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(Math.round(sizeDp * 0.6f)), dp(Math.round(sizeDp * 0.6f)), Gravity.CENTER);
        tile.addView(iv, lp);
        tile.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return tile;
    }

    /** A screen: grouped background, optional back button, large title, scrolling content. Returns the content column. */
    LinearLayout screen(Activity a, String title, boolean back) {
        applyWindow(a);
        LinearLayout outer = column();
        outer.setBackgroundColor(background);
        if (back) outer.addView(backBar(a));
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout content = column();
        content.setPadding(dp(16), back ? 0 : dp(12), dp(16), dp(32));
        TextView t = largeTitle(title);
        t.setPadding(dp(4), dp(4), dp(4), dp(8));
        content.addView(t);
        scroll.addView(content);
        outer.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        a.setContentView(outer);
        return content;
    }

    /** The "‹ 返回" bar at the top of a pushed screen. */
    View backBar(Activity a) {
        LinearLayout bar = rowLayout();
        bar.setPadding(dp(8), dp(8), dp(16), dp(4));
        LinearLayout back = rowLayout();
        back.addView(icon(R.drawable.tt_chevron_left, accent, 28));
        TextView label = new TextView(context);
        label.setText("返回");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        label.setTextColor(accent);
        back.addView(label);
        back.setPadding(dp(4), dp(8), dp(12), dp(8));
        back.setBackground(pressable(Color.TRANSPARENT, 10));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> a.finish());
        bar.addView(back);
        return bar;
    }


    /** What a screen shows instead of its controls while its model is not downloaded: one sentence and one button. */
    LinearLayout missingModel(Activity a, String message, String button) {
        LinearLayout box = column();
        box.setBackground(rounded(card, 16));
        box.setPadding(dp(20), dp(20), dp(20), dp(20));
        TextView t = text(message, 20, true);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setPadding(0, 0, 0, dp(16));
        box.addView(t);
        box.addView(filledButton(button, v -> a.startActivity(new android.content.Intent(a, OfflinePrepActivity.class))));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(12), dp(16), dp(12));
        box.setLayoutParams(lp);
        return box;
    }

    /** An inset grouped card: rows added with {@link #addRow} get hairline separators between them. */
    LinearLayout group() {
        LinearLayout g = column();
        g.setBackground(rounded(card, 12));
        g.setClipToOutline(true);
        return g;
    }

    /** Adds a row to a {@link #group}: optional icon tile, title, optional subtitle, optional value, chevron when tappable. */
    View addRow(LinearLayout group, int iconRes, int iconColor, String title, String subtitle, String value, View.OnClickListener click) {
        if (group.getChildCount() > 0) {
            View line = new View(context);
            line.setBackgroundColor(separator);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            lp.setMarginStart(dp(iconRes != 0 ? 62 : 16));
            group.addView(line, lp);
        }
        LinearLayout row = rowLayout();
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), dp(10), dp(12), dp(10));
        if (iconRes != 0) {
            View tile = iconTile(iconRes, iconColor, 32);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(32), dp(32));
            tp.setMarginEnd(dp(14));
            row.addView(tile, tp);
        }
        LinearLayout texts = column();
        TextView t = text(title, 19, false);
        t.setTextColor(foreground);
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(subtitle, 18, false);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);   // secondary line under a title
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null) {
            TextView v = text(value, 18, false);
            v.setPadding(dp(8), 0, dp(4), 0);
            row.addView(v);
        }
        if (click != null) {
            row.addView(icon(R.drawable.tt_chevron_right, separator, 22));
            row.setBackground(pressable(Color.TRANSPARENT, 0));
            row.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); click.onClick(v); });
        }
        group.addView(row);
        return row;
    }

    /** Home-screen tile: card with a coloured icon, a bold title and a grey line under it. */
    View featureTile(int iconRes, int color, String title, String subtitle, View.OnClickListener listener) {
        LinearLayout box = column();
        box.setMinimumHeight(dp(150));
        box.setPadding(dp(16), dp(16), dp(14), dp(16));
        box.setBackground(pressable(card, 18));
        View tile = iconTile(iconRes, color, 44);
        box.addView(tile);
        View spacer = new View(context);
        box.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1f));
        TextView t = text(title, 24, true);
        t.setPadding(0, dp(14), 0, 0);
        box.addView(t);
        TextView s = text(subtitle, 18, false);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        box.addView(s);
        box.setClickable(true);
        box.setFocusable(true);
        box.setContentDescription(title);
        box.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); listener.onClick(v); });
        box.setElevation(dark ? 0 : dp(1));
        return box;
    }

    /** Kept for older screens: a big coloured tile button. */
    View bigButton(String title, String subtitle, View.OnClickListener listener) {
        return featureTile(R.drawable.tt_messages_square, accent, title, subtitle, listener);
    }

    /** Filled capsule button in the tint colour (iOS "filled" style), for the main action. */
    Button filledButton(String title, View.OnClickListener listener) {
        Button b = baseButton(title, 20);
        b.setTextColor(onAccent);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setBackground(pressable(accent, 14));
        b.setMinHeight(dp(56));
        b.setOnClickListener(listener);
        return b;
    }

    /** Tinted button (iOS "tinted" style): light tint background, tint text. */
    Button mediumButton(String title, View.OnClickListener listener) {
        Button b = baseButton(title, 20);
        b.setTextColor(accent);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int tint = Color.argb(dark ? 56 : 30, Color.red(accent), Color.green(accent), Color.blue(accent));
        b.setBackground(pressable(tint, 14));
        b.setMinHeight(dp(56));
        b.setOnClickListener(listener);
        return b;
    }

    /** Small grey capsule (iOS "gray" button). */
    Button smallButton(String title) {
        Button b = baseButton(title, 18);
        b.setTextColor(accent);
        b.setBackground(pressable(fill, 20));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        return b;
    }

    private Button baseButton(String title, int sp) {
        Button b = new Button(context);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        b.setStateListAnimator(null);
        b.setElevation(0);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    /** A round icon button (e.g. the microphone), filled with {@code color}. */
    View circleButton(int iconRes, int color, int sizeDp, String description, View.OnClickListener listener) {
        FrameLayout f = new FrameLayout(context);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color);
        int ripple = Color.argb(70, 255, 255, 255);
        f.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), circle, null));
        ImageView iv = icon(iconRes, Color.WHITE, Math.round(sizeDp * 0.42f));
        f.addView(iv, new FrameLayout.LayoutParams(dp(Math.round(sizeDp * 0.42f)), dp(Math.round(sizeDp * 0.42f)), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        f.setContentDescription(description);
        f.setClickable(true);
        f.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); listener.onClick(v); });
        f.setElevation(dp(3));
        return f;
    }
}
