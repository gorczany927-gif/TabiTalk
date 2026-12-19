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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Pure-Java replacements for the few OpenCV calls the PP-OCR post-processing needs. */
final class Geometry {
    private Geometry() { }

    /** Andrew's monotone chain. Input as interleaved x,y pairs; output hull points counter-clockwise. */
    static double[][] convexHull(double[][] pts) {
        int n = pts.length;
        if (n < 3) return pts.clone();
        double[][] p = pts.clone();
        Arrays.sort(p, Comparator.<double[]>comparingDouble(a -> a[0]).thenComparingDouble(a -> a[1]));
        double[][] h = new double[2 * n][];
        int k = 0;
        for (int i = 0; i < n; i++) {
            while (k >= 2 && cross(h[k - 2], h[k - 1], p[i]) <= 0) k--;
            h[k++] = p[i];
        }
        for (int i = n - 2, t = k + 1; i >= 0; i--) {
            while (k >= t && cross(h[k - 2], h[k - 1], p[i]) <= 0) k--;
            h[k++] = p[i];
        }
        return Arrays.copyOf(h, Math.max(1, k - 1));
    }

    private static double cross(double[] o, double[] a, double[] b) {
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0]);
    }

    /** Result of minAreaRect: 4 corners and the shorter side. */
    static final class MinRect {
        final double[][] corners;  // 4 points
        final double minSide;
        MinRect(double[][] corners, double minSide) { this.corners = corners; this.minSide = minSide; }
    }

    /** Minimum-area enclosing rectangle by rotating calipers over the convex hull. */
    static MinRect minAreaRect(double[][] pts) {
        double[][] hull = convexHull(pts);
        if (hull.length == 1) {
            double[] q = hull[0];
            return new MinRect(new double[][]{q, q, q, q}, 0);
        }
        double bestArea = Double.MAX_VALUE;
        double[][] best = null;
        double bestMin = 0;
        int m = hull.length;
        for (int i = 0; i < m; i++) {
            double[] a = hull[i], b = hull[(i + 1) % m];
            double ex = b[0] - a[0], ey = b[1] - a[1];
            double len = Math.hypot(ex, ey);
            if (len == 0) continue;
            ex /= len; ey /= len;
            double nx = -ey, ny = ex;
            double minU = Double.MAX_VALUE, maxU = -Double.MAX_VALUE, minV = Double.MAX_VALUE, maxV = -Double.MAX_VALUE;
            for (double[] q : hull) {
                double u = q[0] * ex + q[1] * ey, v = q[0] * nx + q[1] * ny;
                minU = Math.min(minU, u); maxU = Math.max(maxU, u);
                minV = Math.min(minV, v); maxV = Math.max(maxV, v);
            }
            double area = (maxU - minU) * (maxV - minV);
            if (area < bestArea) {
                bestArea = area;
                best = new double[][]{
                        {minU * ex + minV * nx, minU * ey + minV * ny},
                        {maxU * ex + minV * nx, maxU * ey + minV * ny},
                        {maxU * ex + maxV * nx, maxU * ey + maxV * ny},
                        {minU * ex + maxV * nx, minU * ey + maxV * ny}};
                bestMin = Math.min(maxU - minU, maxV - minV);
            }
        }
        if (best == null) {
            double[] q = hull[0];
            return new MinRect(new double[][]{q, q, q, q}, 0);
        }
        return new MinRect(best, bestMin);
    }

    /** Orders 4 corners as PaddleOCR's get_mini_boxes does: top-left, top-right, bottom-right, bottom-left. */
    static double[][] orderBox(double[][] c) {
        double[][] p = c.clone();
        Arrays.sort(p, Comparator.comparingDouble(a -> a[0]));
        double[] tl, bl, tr, br;
        if (p[1][1] > p[0][1]) { tl = p[0]; bl = p[1]; } else { tl = p[1]; bl = p[0]; }
        if (p[3][1] > p[2][1]) { tr = p[2]; br = p[3]; } else { tr = p[3]; br = p[2]; }
        return new double[][]{tl, tr, br, bl};
    }

    static double area(double[][] poly) {
        double s = 0;
        for (int i = 0; i < poly.length; i++) {
            double[] a = poly[i], b = poly[(i + 1) % poly.length];
            s += a[0] * b[1] - b[0] * a[1];
        }
        return Math.abs(s / 2);
    }

    static double perimeter(double[][] poly) {
        double s = 0;
        for (int i = 0; i < poly.length; i++) {
            double[] a = poly[i], b = poly[(i + 1) % poly.length];
            s += Math.hypot(a[0] - b[0], a[1] - b[1]);
        }
        return s;
    }

    /** Even-odd point-in-polygon test. */
    static boolean contains(double[][] poly, double x, double y) {
        boolean in = false;
        for (int i = 0, j = poly.length - 1; i < poly.length; j = i++) {
            double xi = poly[i][0], yi = poly[i][1], xj = poly[j][0], yj = poly[j][1];
            if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi)) in = !in;
        }
        return in;
    }

    static List<double[]> toList(double[][] a) {
        return new ArrayList<>(Arrays.asList(a));
    }
}
