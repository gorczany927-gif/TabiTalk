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

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Small helper for TabiTalk's code-built screens: high-contrast colours that follow the
 * system dark mode, and large text (UX rule: at least 18 sp).
 */
final class TabiUi {
    final Context context;
    final boolean dark;
    final int background;
    final int foreground;
    final int secondary;
    final int accent;
    final int onAccent;
    final int card;

    TabiUi(Context context) {
        this.context = context;
        int mode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? Color.rgb(12, 12, 14) : Color.WHITE;
        foreground = dark ? Color.WHITE : Color.rgb(17, 17, 17);
        secondary = dark ? Color.rgb(200, 200, 205) : Color.rgb(60, 60, 67);
        accent = dark ? Color.rgb(255, 196, 0) : Color.rgb(196, 30, 58);   // high contrast in sunlight
        onAccent = dark ? Color.BLACK : Color.WHITE;
        card = dark ? Color.rgb(36, 36, 40) : Color.rgb(242, 242, 247);
    }

    int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    TextView text(String value, int sp, boolean bold) {
        TextView tv = new TextView(context);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(18, sp));
        tv.setTextColor(bold ? foreground : secondary);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(18));
        return d;
    }

    /** A big two-line button for the home screen. */
    View bigButton(String title, String subtitle, View.OnClickListener listener) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(dp(150));
        box.setPadding(dp(12), dp(16), dp(12), dp(16));
        box.setBackground(rounded(accent));
        TextView t = new TextView(context);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(onAccent);
        t.setGravity(Gravity.CENTER);
        TextView s = new TextView(context);
        s.setText(subtitle);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        s.setTextColor(onAccent);
        s.setGravity(Gravity.CENTER);
        box.addView(t);
        box.addView(s);
        box.setClickable(true);
        box.setFocusable(true);
        box.setContentDescription(title);
        box.setOnClickListener(listener);
        return box;
    }

    Button mediumButton(String title, View.OnClickListener listener) {
        Button b = new Button(context);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        b.setTextColor(foreground);
        b.setBackground(rounded(card));
        b.setMinHeight(dp(72));
        b.setOnClickListener(listener);
        return b;
    }

    Button smallButton(String title) {
        Button b = new Button(context);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        b.setTextColor(foreground);
        b.setBackground(rounded(card));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }
}
