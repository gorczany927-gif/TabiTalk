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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import nie.translator.rtranslator.tabitalk.ocr.Quad;

/**
 * Shows a photo with a paper-like label carrying the Chinese translation over each text block.
 * Pinch to zoom, drag to move, tap a label to open it. Labels are drawn in photo coordinates,
 * so they zoom with the photo.
 */
public class PhotoOverlayView extends View {

    public static final class Label implements nie.translator.rtranslator.tabitalk.ocr.PriceLayout.Item {
        public final Quad box;           // in bitmap pixels
        public final boolean vertical;
        public final String original;
        final boolean oneLine;
        float roomLeft, roomRight;       // empty paper beside the box, in bitmap pixels
        @Nullable public volatile String translation;  // null while translating
        /** Its row in the list below, from 1; stands in for a translation too small to read. 0: small print or a price. */
        int number;
        final float confidence;
        @Override public Quad box() { return box; }
        @Override public boolean isVertical() { return vertical; }
        @Override public String text() { return original; }
        @Override public float confidence() { return confidence; }
        public Label(Quad box, boolean vertical, String original) { this(box, vertical, original, 1f); }
        public Label(Quad box, boolean vertical, String original, float confidence) {
            this.box = box; this.vertical = vertical; this.original = original; this.confidence = confidence;
            // n lines of text in one box: width / (height × characters) is about 1/n²
            float chars = 0;
            for (int i = 0; i < original.length(); i++) chars += original.charAt(i) < 0x300 ? 0.5f : 1f;
            oneLine = !vertical && (box.maxX() - box.minX()) > 0.45 * (box.maxY() - box.minY()) * chars;
        }
    }

    public interface OnLabelTap {
        void onTap(Label label);
    }

    @Nullable private Bitmap bitmap;
    private final List<Label> labels = new ArrayList<>();
    private final Matrix matrix = new Matrix();
    private final Matrix inverse = new Matrix();
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint paper = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final ScaleGestureDetector scaler;
    private final GestureDetector gestures;
    private boolean showLabels = true;
    @Nullable private OnLabelTap onLabelTap;
    @Nullable private Label selected;
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float minScale = 1f;

    public PhotoOverlayView(Context context) {
        super(context);
        paper.setColor(Color.argb(236, 255, 253, 240));
        edge.setColor(Color.argb(210, 201, 58, 37));
        mark.setColor(0xFFC93A25);
        mark.setStyle(Paint.Style.STROKE);
        edge.setStyle(Paint.Style.STROKE);
        textPaint.setColor(Color.rgb(17, 17, 17));
        textPaint.setFakeBoldText(true);
        scaler = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                float f = d.getScaleFactor();
                float current = currentScale();
                float target = Math.max(minScale * 0.9f, Math.min(minScale * 8f, current * f));
                f = target / current;
                matrix.postScale(f, f, d.getFocusX(), d.getFocusY());
                keepInView();
                invalidate();
                return true;
            }
        });
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                matrix.postTranslate(-dx, -dy);
                keepInView();
                invalidate();
                return true;
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                Label l = labelAt(e.getX(), e.getY());
                if (l != null && onLabelTap != null) onLabelTap.onTap(l);
                return l != null;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                fit();
                return true;
            }
        });
    }

    public void setOnLabelTap(@Nullable OnLabelTap listener) {
        onLabelTap = listener;
    }

    public void setPhoto(@Nullable Bitmap bitmap) {
        this.bitmap = bitmap;
        labels.clear();
        selected = null;
        fit();
    }

    @Nullable public Bitmap getPhoto() {
        return bitmap;
    }

    public void setLabels(List<Label> newLabels) {
        labels.clear();
        labels.addAll(newLabels);
        selected = null;
        measureRoom();
        invalidate();
    }

    /** Frames one label and, when the photo is zoomed in, brings it into view. */
    public void select(@Nullable Label l) {
        selected = l;
        if (l != null && getWidth() > 0 && currentScale() > minScale * 1.05f) {
            RectF r = rectOf(l);
            matrix.mapRect(r);
            float dx = r.left < 0 || r.right > getWidth() ? getWidth() / 2f - r.centerX() : 0;
            float dy = r.top < 0 || r.bottom > getHeight() ? getHeight() / 2f - r.centerY() : 0;
            matrix.postTranslate(dx, dy);
            keepInView();
        }
        invalidate();
    }

    /** Someone who wipes over the photo to scroll the page pushed it out of sight and was left with a white field. */
    private void keepInView() {
        if (bitmap == null || getWidth() == 0) return;
        RectF r = new RectF(0, 0, bitmap.getWidth(), bitmap.getHeight());
        matrix.mapRect(r);
        matrix.postTranslate(inside(r.left, r.right, getWidth()), inside(r.top, r.bottom, getHeight()));
    }

    /** How far to move what reaches from a to b: to the middle when it is smaller than the view, else until no side is empty. */
    static float inside(float a, float b, float view) {
        if (b - a <= view) return (view - (b - a)) / 2f - a;
        return a > 0 ? -a : b < view ? view - b : 0;
    }

    public List<Label> getLabels() {
        return labels;
    }

    public void setShowLabels(boolean show) {
        showLabels = show;
        invalidate();
    }

    public boolean isShowingLabels() {
        return showLabels;
    }

    private float currentScale() {
        float[] v = new float[9];
        matrix.getValues(v);
        return v[Matrix.MSCALE_X];
    }

    /** Fits the whole photo in the view. */
    public void fit() {
        matrix.reset();
        if (bitmap != null && getWidth() > 0 && getHeight() > 0) {
            float s = Math.min((float) getWidth() / bitmap.getWidth(), (float) getHeight() / bitmap.getHeight());
            minScale = s;
            matrix.postScale(s, s);
            matrix.postTranslate((getWidth() - bitmap.getWidth() * s) / 2f, (getHeight() - bitmap.getHeight() * s) / 2f);
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fit();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaler.onTouchEvent(event);
        if (!scaler.isInProgress()) gestures.onTouchEvent(event);
        return true;
    }

    @Nullable
    private Label labelAt(float vx, float vy) {
        matrix.invert(inverse);
        float[] p = {vx, vy};
        inverse.mapPoints(p);
        Label best = null;
        double bestArea = Double.MAX_VALUE;
        for (Label l : labels) {
            RectF r = rectOf(l);
            float pad = 12 / Math.max(0.01f, currentScale());
            if (p[0] >= r.left - pad && p[0] <= r.right + pad && p[1] >= r.top - pad && p[1] <= r.bottom + pad) {
                double area = r.width() * r.height();
                if (area < bestArea) { bestArea = area; best = l; }
            }
        }
        return best;
    }

    /** Free width left and right of every label, up to the next text or the edge of the photo. */
    private void measureRoom() {
        if (bitmap == null) return;
        for (Label l : labels) {
            RectF r = rectOf(l);
            float left = r.left, right = bitmap.getWidth() - r.right;
            boolean leftTaken = false, rightTaken = false;
            for (Label o : labels) {
                if (o == l) continue;
                RectF q = rectOf(o);
                if (Math.min(r.bottom, q.bottom) - Math.max(r.top, q.top) < 0.15f * Math.min(r.height(), q.height())) continue;
                if (q.centerX() > r.centerX()) { right = Math.min(right, q.left - r.right); rightTaken = true; }
                else { left = Math.min(left, r.left - q.right); leftTaken = true; }
            }
            float gap = r.height() * 0.2f;
            // two neighbours share what is between them
            l.roomRight = Math.max(0, (rightTaken ? right * 0.7f : right) - gap / 2);
            l.roomLeft = Math.max(0, (leftTaken ? left * 0.3f : left) - gap / 2);
        }
    }

    private static RectF rectOf(Label l) {
        return new RectF((float) l.box.minX(), (float) l.box.minY(), (float) l.box.maxX(), (float) l.box.maxY());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bitmap == null) return;
        canvas.save();
        canvas.concat(matrix);
        canvas.drawBitmap(bitmap, 0, 0, bitmapPaint);
        if (showLabels) {
            edge.setStrokeWidth(2f / Math.max(0.01f, currentScale()));
            badges.clear();
            for (Label l : labels) drawLabel(canvas, l);
        }
        if (selected != null) {
            RectF r = rectOf(selected);
            float w = 3.5f * getResources().getDisplayMetrics().density / Math.max(0.01f, currentScale());
            mark.setStrokeWidth(w);
            r.inset(-w, -w);
            canvas.drawRoundRect(r, 2 * w, 2 * w, mark);
        }
        canvas.restore();
    }

    /** Lean of a printed line in degrees: a photograph is rarely straight, and level labels on slanting lines lie over each other. */
    private static float lean(Label l) {
        if (l.vertical || !l.oneLine) return 0;
        double a = Math.toDegrees(Math.atan2(l.box.y[1] - l.box.y[0], l.box.x[1] - l.box.x[0]));
        return Math.abs(a) < 1 || Math.abs(a) > 40 ? 0 : (float) a;
    }

    /** Numbers drawn so far: on a dense menu they would lie on top of each other and none could be read. */
    private final List<RectF> badges = new java.util.ArrayList<>();

    /** Beside its line, or one or two widths along it where the neighbour's number already stands; null when all are taken. */
    @androidx.annotation.Nullable
    static RectF freePlace(List<RectF> taken, float cx, float cy, float w, float h) {
        for (int step : new int[]{0, 1, -1, 2, -2, 3}) {
            RectF b = new RectF(cx - w / 2 + step * w * 1.12f, cy - h / 2, cx + w / 2 + step * w * 1.12f, cy + h / 2);
            boolean free = true;
            for (RectF o : taken) if (b.left < o.right && o.left < b.right && b.top < o.bottom && o.top < b.bottom) { free = false; break; }
            if (free) return b;
        }
        return null;
    }

    private void drawLabel(Canvas canvas, Label l) {
        RectF r = rectOf(l);
        String text = l.translation;
        if (text == null) {
            // still translating: only outline the box
            canvas.drawRect(r, edge);
            return;
        }
        text = text.replace(MenuEngine.GUESS, "？");
        canvas.save();
        float lean = lean(l);
        if (lean != 0) {
            float w = (float) l.box.width(), h = (float) l.box.height(), cx = r.centerX(), cy = r.centerY();
            r.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            canvas.rotate(lean, cx, cy);
        }
        float pad = Math.max(1f, Math.min(r.width(), r.height()) * 0.06f);
        if (l.oneLine) {
            // 冷奴 → 凉拌豆腐: a longer translation uses the empty paper beside it instead of shrinking
            textPaint.setTextSize(Math.max(6f, r.height() * 0.8f));
            float more = textPaint.measureText(text) + 2 * pad + 2 - r.width();
            if (more > 0) {
                float right = Math.min(more, l.roomRight);
                r.right += right;
                r.left -= Math.min(more - right, l.roomLeft);
            }
        }
        int innerW = Math.max(1, (int) (r.width() - 2 * pad));
        float innerH = r.height() - 2 * pad;
        StaticLayout layout = fitText(text, innerW, innerH, l.vertical ? r.width() * 0.8f : r.height() * 0.8f);
        float dp = getResources().getDisplayMetrics().density;
        if (l.number > 0 && textPaint.getTextSize() * currentScale() < 7.5f * dp) {
            // nobody can read this: the number leads to the row below; zooming in brings the words back
            float size = 11f * dp / Math.max(0.01f, currentScale());
            textPaint.setTextSize(size);
            String n = Integer.toString(l.number);
            float w = Math.max(size * 1.35f, textPaint.measureText(n) + size * 0.6f), cx = Math.min(r.left + w / 2, r.centerX()), cy = r.centerY();
            canvas.rotate(-lean, cx, cy);
            RectF badge = freePlace(badges, cx, cy, w, size * 1.36f);
            if (badge != null) {
                badges.add(badge);
                canvas.drawRoundRect(badge, size * 0.4f, size * 0.4f, paper);
                canvas.drawText(n, badge.centerX() - textPaint.measureText(n) / 2, cy + size * 0.36f, textPaint);
            }
            canvas.restore();
            return;
        }
        canvas.drawRoundRect(r, 4, 4, paper);
        float dy = Math.max(0, (innerH - layout.getHeight()) / 2f);
        canvas.translate(r.left + pad, r.top + pad + dy);
        canvas.clipRect(0, -dy, innerW, innerH);
        layout.draw(canvas);
        canvas.restore();
    }

    /** Largest font size (up to maxSize) at which the text fits the box. */
    private StaticLayout fitText(String text, int width, float height, float maxSize) {
        float size = Math.max(6f, maxSize);
        StaticLayout layout = null;
        for (int i = 0; i < 24; i++) {
            textPaint.setTextSize(size);
            layout = StaticLayout.Builder.obtain(text, 0, text.length(), textPaint, width)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .build();
            if (layout.getHeight() <= height || size <= 6f) break;
            size *= 0.88f;
        }
        return layout;
    }
}
