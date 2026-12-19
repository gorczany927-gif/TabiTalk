/*
 * Copyright 2026 TabiTalk contributors.
 * Portions ported from RapidOCR4j-Android (https://github.com/hzkitty/RapidOCR4j-Android),
 * Copyright its authors, and RapidOCR / PaddleOCR, all under the Apache License 2.0.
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

/** A text box: four corners clockwise from top-left, in original image pixels. */
public final class Quad {
    public final double[] x = new double[4];
    public final double[] y = new double[4];

    public Quad(double[] xs, double[] ys) {
        System.arraycopy(xs, 0, x, 0, 4);
        System.arraycopy(ys, 0, y, 0, 4);
    }

    public static Quad rect(double left, double top, double right, double bottom) {
        return new Quad(new double[]{left, right, right, left}, new double[]{top, top, bottom, bottom});
    }

    public double width() { return Math.max(Math.hypot(x[1] - x[0], y[1] - y[0]), Math.hypot(x[2] - x[3], y[2] - y[3])); }
    public double height() { return Math.max(Math.hypot(x[3] - x[0], y[3] - y[0]), Math.hypot(x[2] - x[1], y[2] - y[1])); }
    public double minX() { return Math.min(Math.min(x[0], x[1]), Math.min(x[2], x[3])); }
    public double maxX() { return Math.max(Math.max(x[0], x[1]), Math.max(x[2], x[3])); }
    public double minY() { return Math.min(Math.min(y[0], y[1]), Math.min(y[2], y[3])); }
    public double maxY() { return Math.max(Math.max(y[0], y[1]), Math.max(y[2], y[3])); }
    public double centerX() { return (x[0] + x[1] + x[2] + x[3]) / 4; }
    public double centerY() { return (y[0] + y[1] + y[2] + y[3]) / 4; }

    /** Tall boxes (height &gt; 1.5 × width) hold Japanese vertical text (tategaki). */
    public boolean isVertical() { return height() > 1.5 * width(); }

    @Override public String toString() {
        return String.format(java.util.Locale.ROOT, "[(%.0f,%.0f) (%.0f,%.0f) (%.0f,%.0f) (%.0f,%.0f)]", x[0], y[0], x[1], y[1], x[2], y[2], x[3], y[3]);
    }
}
