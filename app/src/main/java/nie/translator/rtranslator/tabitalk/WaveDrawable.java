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

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** 青海波: overlapping rows of concentric arcs, the traditional wave pattern, very faint on one solid colour. */
final class WaveDrawable extends Drawable {
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius, wave;
    private final Path clip = new Path();

    WaveDrawable(int color, float cornerRadius, float waveRadius, float stroke) {
        base.setColor(color);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(stroke);
        radius = cornerRadius;
        wave = waveRadius;
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        if (b.isEmpty()) return;
        c.save();
        clip.reset();
        clip.addRoundRect(new RectF(b), radius, radius, Path.Direction.CW);
        c.clipPath(clip);
        c.drawRect(b, base);
        // rows from the bottom up, each covering the lower half of the row behind it; strongest in the lower right corner
        int row = 0;
        for (float y = b.bottom - b.height() * 0.62f; y < b.bottom + wave; y += wave / 2, row++) {
            for (float x = b.right + wave - (row % 2 == 0 ? 0 : wave); x > b.left - wave; x -= 2 * wave) {
                float nearness = Math.max(0, (x - b.left) / b.width() * 0.7f + (y - b.top) / b.height() * 0.6f - 0.35f);
                c.drawCircle(x, y, wave, base);
                line.setColor(Color.argb((int) Math.min(64, 74 * nearness), 255, 255, 255));
                for (float r = wave; r > wave * 0.2f; r -= wave * 0.27f) c.drawCircle(x, y, r, line);
            }
        }
        c.restore();
    }

    @Override public void getOutline(Outline o) { o.setRoundRect(getBounds(), radius); }
    @Override public void setAlpha(int alpha) { base.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter f) { base.setColorFilter(f); }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
