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
 * TabiTalk's design system, built in code. Calm like Apple's apps, with its own identity: warm paper, 藍 (indigo) as
 * the one brand colour, and 朱 (vermilion) once per screen for the most important or live thing. The wave pattern
 * (青海波, see {@link WaveDrawable}) appears only on large indigo or vermilion surfaces.
 * Fonts are the phone's own; icons are Lucide (ISC licence). Body text is at least 16 sp, touch targets 48 dp.
 */
final class TabiUi {
    final Context context;
    final boolean dark;
    /** The page: warm paper. */
    final int background;
    /** Cards and cells. */
    final int card;
    /** Quiet buttons, fields, the empty part of a bar. */
    final int fill;
    final int foreground;
    final int secondary;
    final int separator;
    /** 藍 for text and icons on paper or cards. */
    final int accent;
    /** 藍 as a surface under white text. */
    final int accentFill;
    /** 藍, very light: selected rows, tinted buttons. */
    final int accentSoft;
    /** 朱 as a surface under white text: the microphone while listening, the camera button. */
    final int shu;
    final int onAccent;
    final int red, green, orange;

    static final int R_CARD = 20, R_BUTTON = 16;

    TabiUi(Context context) {
        this.context = context;
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xFF11141B : 0xFFF5F2EB;
        card = dark ? 0xFF1B202B : 0xFFFFFFFF;
        fill = dark ? 0xFF2A3040 : 0xFFE9E4D8;
        foreground = dark ? 0xFFF2EFE8 : 0xFF1C2230;
        secondary = dark ? 0xFFA9A8A1 : 0xFF625F58;
        separator = dark ? 0xFF2E3442 : 0xFFE4DECF;
        accent = dark ? 0xFFA3BCF0 : 0xFF25457F;
        accentFill = dark ? 0xFF3B5DA3 : 0xFF25457F;
        accentSoft = dark ? 0xFF222D45 : 0xFFE3E9F4;
        shu = dark ? 0xFFCF4A35 : 0xFFC93A25;
        onAccent = Color.WHITE;
        red = dark ? 0xFFFF8A78 : 0xFFB8301D;
        green = dark ? 0xFF7CC79A : 0xFF2C7A4B;
        orange = dark ? 0xFFE9B264 : 0xFF9A5B00;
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
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(16, sp));
        tv.setTextColor(bold ? foreground : secondary);
        tv.setLineSpacing(0, 1.12f);
        if (bold) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return tv;
    }

    /** The page title. */
    TextView largeTitle(String value) {
        TextView tv = text(value, 32, true);
        tv.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        tv.setLetterSpacing(0.02f);
        return tv;
    }

    /** Small grey section header above a card, like iOS Settings. */
    TextView sectionHeader(String value) {
        TextView tv = new TextView(context);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tv.setTextColor(secondary);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(4), dp(24), dp(4), dp(8));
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

    /** An icon in its own colour on a light tile of the same colour. */
    View iconTile(int drawable, int color, int sizeDp) {
        FrameLayout tile = new FrameLayout(context);
        int soft = color == accent || color == accentFill ? accentSoft
                : Color.argb(dark ? 44 : 30, Color.red(color), Color.green(color), Color.blue(color));
        tile.setBackground(rounded(soft, Math.round(sizeDp * 0.3f)));
        ImageView iv = icon(drawable, color == accentFill ? accent : color, Math.round(sizeDp * 0.56f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(Math.round(sizeDp * 0.56f)), dp(Math.round(sizeDp * 0.56f)), Gravity.CENTER);
        tile.addView(iv, lp);
        tile.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return tile;
    }

    /** A large coloured surface with the wave pattern, for the two main actions. */
    Drawable waves(int color, int radiusDp) {
        Drawable w = new WaveDrawable(color, dp(radiusDp), dp(26), dp(1));
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(60, 255, 255, 255)), w, rounded(Color.WHITE, radiusDp));
    }

    /** A screen: grouped background, optional back button, large title, scrolling content. Returns the content column. */
    LinearLayout screen(Activity a, String title, boolean back) {
        applyWindow(a);
        LinearLayout outer = column();
        outer.setBackgroundColor(background);
        if (back) outer.addView(backBar(a));
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = column();
        content.setPadding(dp(20), back ? 0 : dp(12), dp(20), dp(40));
        TextView t = largeTitle(title);
        t.setPadding(0, dp(4), 0, dp(8));
        content.addView(t);
        scroll.addView(content);
        outer.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        a.setContentView(outer);
        return content;
    }

    /** The "‹ 返回" bar at the top of a pushed screen. */
    View backBar(Activity a) {
        LinearLayout bar = rowLayout();
        bar.setPadding(dp(10), dp(8), dp(16), dp(4));
        LinearLayout back = rowLayout();
        back.addView(icon(R.drawable.tt_chevron_left, accent, 26));
        TextView label = new TextView(context);
        label.setText("返回");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        label.setTextColor(accent);
        back.addView(label);
        back.setMinimumHeight(dp(48));
        back.setPadding(dp(4), dp(4), dp(14), dp(4));
        back.setBackground(pressable(Color.TRANSPARENT, 24));
        back.setContentDescription("返回");
        back.setOnClickListener(v -> a.finish());
        bar.addView(back);
        return bar;
    }

    /** Back on the left, the page's name in the middle, room for one or two icon buttons on the right. */
    LinearLayout titleBar(Activity a, String title, View... right) {
        FrameLayout bar = new FrameLayout(context);
        TextView t = text(title, 19, true);
        t.setGravity(Gravity.CENTER);
        bar.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        bar.addView(backBar(a), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout r = rowLayout();
        r.setPadding(0, 0, dp(10), 0);
        for (View v : right) r.addView(v);
        bar.addView(r, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout holder = column();
        holder.addView(bar);
        return holder;
    }

    /** A bare icon with a 48 dp touch area, for bars. */
    View barIcon(int iconRes, String description, View.OnClickListener listener) {
        FrameLayout f = new FrameLayout(context);
        f.addView(icon(iconRes, accent, 24), new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        f.setBackground(pressable(Color.TRANSPARENT, 24));
        f.setContentDescription(description);
        f.setOnClickListener(listener);
        return f;
    }

    /** What a screen shows instead of its controls while its model is not downloaded: one sentence and one button. */
    LinearLayout missingModel(Activity a, String message, String button) {
        LinearLayout box = column();
        box.setBackground(rounded(card, R_CARD));
        box.setPadding(dp(20), dp(20), dp(20), dp(20));
        box.addView(iconTile(R.drawable.tt_download, accent, 44));
        TextView t = text(message, 19, true);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setPadding(0, dp(14), 0, dp(18));
        box.addView(t);
        box.addView(filledButton(button, v -> a.startActivity(new android.content.Intent(a, OfflinePrepActivity.class))));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(20), dp(12), dp(20), dp(12));
        box.setLayoutParams(lp);
        return box;
    }

    /** An inset grouped card: rows added with {@link #addRow} get hairline separators between them. */
    LinearLayout group() {
        LinearLayout g = column();
        g.setBackground(rounded(card, R_CARD));
        g.setClipToOutline(true);
        return g;
    }

    /** Adds a row to a {@link #group}: optional icon tile, title, optional subtitle, optional value, chevron when tappable. */
    View addRow(LinearLayout group, int iconRes, int iconColor, String title, String subtitle, String value, View.OnClickListener click) {
        if (group.getChildCount() > 0) {
            View line = new View(context);
            line.setBackgroundColor(separator);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
            lp.setMarginStart(dp(iconRes != 0 ? 70 : 18));
            lp.setMarginEnd(dp(18));
            group.addView(line, lp);
        }
        LinearLayout row = rowLayout();
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(18), dp(12), dp(14), dp(12));
        if (iconRes != 0) {
            View tile = iconTile(iconRes, iconColor, 38);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(38), dp(38));
            tp.setMarginEnd(dp(14));
            row.addView(tile, tp);
        }
        LinearLayout texts = column();
        TextView t = text(title, 18, false);
        t.setTextColor(foreground);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(subtitle, 16, false);   // secondary line under a title
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null) {
            TextView v = text(value, 16, false);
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

    /** One of the two main actions on the home screen: a big coloured card, icon on top, name and one line below. */
    View heroCard(int iconRes, int color, String title, String subtitle, View.OnClickListener listener) {
        LinearLayout box = column();
        box.setMinimumHeight(dp(196));
        box.setPadding(dp(20), dp(20), dp(16), dp(20));
        box.setBackground(waves(color, 26));
        FrameLayout disc = new FrameLayout(context);
        disc.setBackground(rounded(Color.argb(46, 255, 255, 255), 28));
        disc.addView(icon(iconRes, Color.WHITE, 30), new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        box.addView(disc, new LinearLayout.LayoutParams(dp(56), dp(56)));
        box.addView(new View(context), new LinearLayout.LayoutParams(1, 0, 1f));
        TextView t = text(title, 26, true);
        t.setTextColor(Color.WHITE);
        t.setPadding(0, dp(18), 0, dp(2));
        box.addView(t);
        TextView s = text(subtitle, 16, false);
        s.setTextColor(Color.argb(230, 255, 255, 255));
        box.addView(s);
        tappable(box, title, listener);
        return box;
    }

    /** The two quieter actions: icon beside the name. */
    View featureTile(int iconRes, String title, String subtitle, View.OnClickListener listener) {
        LinearLayout box = column();
        box.setPadding(dp(18), dp(16), dp(12), dp(16));
        box.setBackground(pressable(card, R_CARD));
        box.addView(iconTile(iconRes, accent, 40));
        TextView t = text(title, 20, true);
        t.setPadding(0, dp(12), 0, 0);
        box.addView(t);
        box.addView(text(subtitle, 16, false));
        tappable(box, title, listener);
        return box;
    }

    private void tappable(View box, String description, View.OnClickListener listener) {
        box.setClickable(true);
        box.setFocusable(true);
        box.setContentDescription(description);
        box.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); listener.onClick(v); });
        box.setOnTouchListener((v, e) -> {   // the card gives a little under the finger
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) v.animate().scaleX(0.975f).scaleY(0.975f).setDuration(90).start();
            else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
            return false;
        });
    }

    /** Filled button in 藍, for the main action. */
    Button filledButton(String title, View.OnClickListener listener) {
        Button b = baseButton(title, 20);
        b.setTextColor(onAccent);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setBackground(pressable(accentFill, R_BUTTON));
        b.setMinHeight(dp(56));
        b.setOnClickListener(listener);
        return b;
    }

    /** Light 藍 button for the second action. */
    Button mediumButton(String title, View.OnClickListener listener) {
        Button b = baseButton(title, 20);
        b.setTextColor(accent);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(pressable(accentSoft, R_BUTTON));
        b.setMinHeight(dp(56));
        b.setOnClickListener(listener);
        return b;
    }

    /** Small quiet capsule. */
    Button smallButton(String title) {
        Button b = baseButton(title, 17);
        b.setTextColor(accent);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setBackground(pressable(fill, 24));
        b.setPadding(dp(16), dp(6), dp(16), dp(6));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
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

    /** A round quiet icon button on a card. */
    View softCircle(int iconRes, int sizeDp, String description, View.OnClickListener listener) {
        FrameLayout f = new FrameLayout(context);
        f.setBackground(pressable(accentSoft, sizeDp / 2));
        int inner = Math.round(sizeDp * 0.46f);
        f.addView(icon(iconRes, accent, inner), new FrameLayout.LayoutParams(dp(inner), dp(inner), Gravity.CENTER));
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        f.setContentDescription(description);
        f.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); listener.onClick(v); });
        return f;
    }

    /** ＋ and － of a number: a round button with one character, 44 dp to look at and 48 to touch. */
    TextView stepButton(String sign, boolean filled, String description, View.OnClickListener listener) {
        TextView t = new TextView(context);
        t.setText(sign);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        t.setTextColor(filled ? onAccent : accent);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setBackground(new android.graphics.drawable.InsetDrawable(pressable(filled ? accentFill : accentSoft, 22), dp(4)));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        t.setContentDescription(description);
        t.setOnClickListener(v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); listener.onClick(v); });
        return t;
    }

    /** A panel that slides up from the bottom edge, within reach of the thumb. */
    android.app.Dialog sheet(Activity a, View content) {
        android.app.Dialog d = new android.app.Dialog(a, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout panel = column();
        GradientDrawable g = new GradientDrawable();
        g.setColor(dark ? card : background);
        float r = dp(28);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        panel.setBackground(g);
        View grip = new View(context);
        grip.setBackground(rounded(separator, 3));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(40), dp(5));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        gp.topMargin = dp(10);
        gp.bottomMargin = dp(6);
        panel.addView(grip, gp);
        ScrollView sc = new ScrollView(context);
        sc.setVerticalScrollBarEnabled(false);
        content.setPadding(dp(20), dp(8), dp(20), dp(24));
        sc.addView(content);
        panel.addView(sc);
        d.setContentView(panel);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.38f);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
            w.setNavigationBarColor(dark ? card : background);
        }
        d.setCanceledOnTouchOutside(true);
        return d;
    }

    /** A sheet with a title, one short text and up to three buttons, the safest one filled. */
    void ask(Activity a, String title, String message, String main, Runnable onMain, String second, Runnable onSecond) {
        LinearLayout box = column();
        final android.app.Dialog[] d = new android.app.Dialog[1];
        TextView t = text(title, 22, true);
        t.setPadding(0, dp(4), 0, dp(8));
        box.addView(t);
        if (message != null) {
            TextView m = text(message, 17, false);
            m.setTextColor(foreground);
            m.setTextIsSelectable(false);
            box.addView(m);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(20);
        box.addView(filledButton(main, v -> { d[0].dismiss(); if (onMain != null) onMain.run(); }), lp);
        if (second != null) {
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(lp);
            sp.topMargin = dp(10);
            box.addView(mediumButton(second, v -> { d[0].dismiss(); if (onSecond != null) onSecond.run(); }), sp);
        }
        d[0] = sheet(a, box);
        d[0].show();
    }

    /** Red for something that needs a second look, readable on paper and in the dark. */
    int alarm() { return dark ? 0xFFFF8A75 : 0xFFB3261E; }

    /** One text to change, with the keyboard up. */
    void edit(Activity a, String title, String text, String main, java.util.function.Consumer<String> done) {
        LinearLayout box = column();
        final android.app.Dialog[] d = new android.app.Dialog[1];
        TextView t = text(title, 20, true);
        t.setPadding(0, dp(4), 0, dp(12));
        box.addView(t);
        final android.widget.EditText e = new android.widget.EditText(a);
        e.setText(text);
        e.setTextSize(22);
        e.setTextColor(foreground);
        e.setBackground(rounded(dark ? fill : card, 16));
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        e.setMinLines(2);
        e.setMaxLines(6);
        e.setGravity(Gravity.TOP);
        e.setSelection(e.getText().length());
        box.addView(e);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        box.addView(filledButton(main, v -> { String s = e.getText().toString().trim(); d[0].dismiss(); done.accept(s); }), lp);
        d[0] = sheet(a, box);
        if (d[0].getWindow() != null) d[0].getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d[0].show();
        e.requestFocus();
    }

    /** A sheet with a list of choices. */
    void choose(Activity a, String title, String[] items, java.util.function.IntConsumer picked) {
        LinearLayout box = column();
        final android.app.Dialog[] d = new android.app.Dialog[1];
        if (title != null) {
            TextView t = text(title, 20, true);
            t.setPadding(0, dp(4), 0, dp(12));
            box.addView(t);
        }
        LinearLayout g = group();
        g.setBackground(rounded(dark ? fill : card, R_CARD));
        for (int i = 0; i < items.length; i++) {
            final int k = i;
            addRow(g, 0, 0, items[i], null, null, v -> { d[0].dismiss(); picked.accept(k); });
        }
        box.addView(g);
        d[0] = sheet(a, box);
        d[0].show();
    }
}
