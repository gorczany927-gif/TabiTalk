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
import java.util.List;

/**
 * DB (Differentiable Binarization) post-processing for the PP-OCR text detector:
 * probability map → text boxes. Ported from RapidOCR4j's DBPostProcess (Apache-2.0),
 * with the OpenCV calls replaced by pure Java:
 * findContours → connected components, minAreaRect → rotating calipers,
 * Clipper polygon offset → exact outward offset of the (convex) rectangle.
 */
public final class DbPostProcess {
    public float thresh = 0.3f;
    public float boxThresh = 0.6f;
    public float unclipRatio = 1.5f;
    public int maxCandidates = 1000;
    private static final int MIN_SIZE = 3;

    /**
     * @param prob   probability map, row-major, size w*h
     * @param scaleX multiply map x by this to get original-image x
     * @param scaleY multiply map y by this to get original-image y
     */
    public List<Quad> boxes(float[] prob, int w, int h, double scaleX, double scaleY, int origW, int origH) {
        boolean[] mask = new boolean[w * h];
        for (int i = 0; i < mask.length; i++) mask[i] = prob[i] > thresh;
        int[] label = new int[w * h];
        int[] stack = new int[w * h];
        List<Quad> out = new ArrayList<>();
        int next = 0;
        for (int start = 0; start < mask.length && out.size() < maxCandidates; start++) {
            if (!mask[start] || label[start] != 0) continue;
            next++;
            // flood fill (8-connected), collecting boundary pixels
            List<double[]> boundary = new ArrayList<>();
            int sp = 0;
            stack[sp++] = start;
            label[start] = next;
            while (sp > 0) {
                int p = stack[--sp];
                int px = p % w, py = p / w;
                boolean edge = false;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;
                        int nx = px + dx, ny = py + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) { edge = true; continue; }
                        int q = ny * w + nx;
                        if (!mask[q]) { edge = true; continue; }
                        if (label[q] == 0) { label[q] = next; stack[sp++] = q; }
                    }
                }
                if (edge) boundary.add(new double[]{px, py});
            }
            if (boundary.size() < 2) continue;
            Geometry.MinRect r = Geometry.minAreaRect(boundary.toArray(new double[0][]));
            if (r.minSide < MIN_SIZE) continue;
            double[][] box = Geometry.orderBox(r.corners);
            float score = scoreFast(prob, w, h, box);
            if (score < boxThresh) continue;
            double[][] expanded = unclip(box);
            Geometry.MinRect r2 = Geometry.minAreaRect(expanded);
            if (r2.minSide < MIN_SIZE + 2) continue;
            double[][] b = Geometry.orderBox(r2.corners);
            double[] xs = new double[4], ys = new double[4];
            for (int i = 0; i < 4; i++) {
                xs[i] = clamp(Math.round(b[i][0] * scaleX), 0, origW);
                ys[i] = clamp(Math.round(b[i][1] * scaleY), 0, origH);
            }
            Quad q = new Quad(xs, ys);
            if (q.width() <= 3 || q.height() <= 3) continue;
            out.add(q);
        }
        return out;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Mean probability inside the box (PaddleOCR's box_score_fast). */
    static float scoreFast(float[] prob, int w, int h, double[][] box) {
        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE, ymin = Double.MAX_VALUE, ymax = -Double.MAX_VALUE;
        for (double[] p : box) {
            xmin = Math.min(xmin, p[0]); xmax = Math.max(xmax, p[0]);
            ymin = Math.min(ymin, p[1]); ymax = Math.max(ymax, p[1]);
        }
        int x0 = (int) clamp(Math.floor(xmin), 0, w - 1), x1 = (int) clamp(Math.ceil(xmax), 0, w - 1);
        int y0 = (int) clamp(Math.floor(ymin), 0, h - 1), y1 = (int) clamp(Math.ceil(ymax), 0, h - 1);
        double sum = 0;
        int n = 0;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                if (Geometry.contains(box, x, y)) { sum += prob[y * w + x]; n++; }
            }
        }
        if (n == 0) {
            // very thin box: fall back to the bounding rectangle
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) { sum += prob[y * w + x]; n++; }
        }
        return n == 0 ? 0 : (float) (sum / n);
    }

    /**
     * PaddleOCR grows each box by distance = area × unclip_ratio / perimeter (Clipper, round joins),
     * then takes the minimum-area rectangle again. For a rectangle that equals pushing every
     * side outwards by that distance, which is what this does.
     */
    double[][] unclip(double[][] box) {
        double d = Geometry.area(box) * unclipRatio / Math.max(1e-6, Geometry.perimeter(box));
        double cx = 0, cy = 0;
        for (double[] p : box) { cx += p[0] / 4; cy += p[1] / 4; }
        double ux = box[1][0] - box[0][0], uy = box[1][1] - box[0][1];
        double ul = Math.hypot(ux, uy);
        double vx = box[3][0] - box[0][0], vy = box[3][1] - box[0][1];
        double vl = Math.hypot(vx, vy);
        if (ul == 0 || vl == 0) return box;
        ux /= ul; uy /= ul; vx /= vl; vy /= vl;
        double hu = ul / 2 + d, hv = vl / 2 + d;
        return new double[][]{
                {cx - ux * hu - vx * hv, cy - uy * hu - vy * hv},
                {cx + ux * hu - vx * hv, cy + uy * hu - vy * hv},
                {cx + ux * hu + vx * hv, cy + uy * hu + vy * hv},
                {cx - ux * hu + vx * hv, cy - uy * hu + vy * hv}};
    }
}
