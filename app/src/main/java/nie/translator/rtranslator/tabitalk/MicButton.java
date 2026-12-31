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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * The round microphone. While it listens it turns 朱 and a ring breathes with the voice, so a speaker sees that they
 * are heard; while the app works on the sentence an arc goes round it.
 */
final class MicButton extends View {
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Drawable mic, stop;
    private final int idle, live, idleIcon;
    private final float discRadius;
    private boolean listening, busy;
    private float level, shown;

    MicButton(Context c, TabiUi ui, int idleColor, int idleIconColor, String description) {
        super(c);
        idle = idleColor;
        idleIcon = idleIconColor;
        live = ui.shu;
        discRadius = ui.dp(42);
        mic = c.getDrawable(nie.translator.rtranslator.R.drawable.tt_mic).mutate();
        stop = c.getDrawable(nie.translator.rtranslator.R.drawable.tt_check).mutate();
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setStrokeWidth(ui.dp(4));
        setContentDescription(description);
        setClickable(true);
        setFocusable(true);
        setMinimumWidth(ui.dp(124));
        setMinimumHeight(ui.dp(124));
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(resolveSize(getSuggestedMinimumWidth(), w), resolveSize(getSuggestedMinimumHeight(), h));
    }

    @Override
    public boolean performClick() {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        return super.performClick();
    }

    /** Other pictures than microphone and tick. */
    void setIcons(int idleIcon, int listeningIcon) {
        mic = getContext().getDrawable(idleIcon).mutate();
        stop = getContext().getDrawable(listeningIcon).mutate();
        invalidate();
    }

    void setListening(boolean on) { listening = on; if (!on) level = 0; invalidate(); }
    void setBusy(boolean on) { busy = on; invalidate(); }

    /** Loudness already as 0..1. */
    void setShare(float share) { level = Math.max(0, Math.min(1, share)); invalidate(); }

    /** Loudness of the last moment as RMS of 16-bit samples. */
    void setLevel(double rms) {
        // speech at arm's length is about -40 to -12 dBFS
        double db = 20 * Math.log10(Math.max(1, rms) / 32768.0);
        level = (float) Math.max(0, Math.min(1, (db + 48) / 34));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, room = Math.min(x, y) - discRadius;
        int color = listening ? live : idle;
        if (listening) {
            shown += (level - shown) * (level > shown ? 0.5f : 0.15f);
            ring.setColor(Color.argb(46, Color.red(color), Color.green(color), Color.blue(color)));
            c.drawCircle(x, y, discRadius + room * (0.35f + 0.65f * shown), ring);
            c.drawCircle(x, y, discRadius + room * (0.2f + 0.4f * shown), ring);
            postInvalidateOnAnimation();
        } else shown = 0;
        disc.setColor(color);
        if (isPressed()) disc.setAlpha(215);
        c.drawCircle(x, y, discRadius, disc);
        if (busy) {
            float r = discRadius + arc.getStrokeWidth() * 1.8f, turn = (android.os.SystemClock.uptimeMillis() % 1100) / 1100f * 360;
            arc.setColor(color);
            c.drawArc(x - r, y - r, x + r, y + r, turn, 90, false, arc);
            postInvalidateOnAnimation();
        }
        Drawable d = listening ? stop : mic;
        int half = Math.round(discRadius * 0.42f);
        d.setTint(listening ? Color.WHITE : idleIcon);
        d.setBounds(Math.round(x) - half, Math.round(y) - half, Math.round(x) + half, Math.round(y) + half);
        d.draw(c);
    }
}
