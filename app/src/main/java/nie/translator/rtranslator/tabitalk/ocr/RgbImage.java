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

/**
 * A plain ARGB image (no Android classes), so the whole OCR pipeline also runs in JVM tests.
 * On Android, build it from a Bitmap with Bitmap.getPixels().
 */
public final class RgbImage {
    public final int width;
    public final int height;
    public final int[] argb;

    public RgbImage(int width, int height, int[] argb) {
        if (argb.length != width * height) throw new IllegalArgumentException("size mismatch");
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    /** Bilinear sample of one channel (0=R,1=G,2=B) at a sub-pixel position, edges clamped. */
    public float sample(double x, double y, int channel) {
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x > width - 1) x = width - 1;
        if (y > height - 1) y = height - 1;
        int x0 = (int) x, y0 = (int) y;
        int x1 = Math.min(x0 + 1, width - 1), y1 = Math.min(y0 + 1, height - 1);
        double fx = x - x0, fy = y - y0;
        int shift = 16 - 8 * channel;
        double a = (argb[y0 * width + x0] >> shift) & 0xff;
        double b = (argb[y0 * width + x1] >> shift) & 0xff;
        double c = (argb[y1 * width + x0] >> shift) & 0xff;
        double d = (argb[y1 * width + x1] >> shift) & 0xff;
        return (float) ((a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy);
    }

    /** Area-averaged downscale / bilinear upscale to the given size. */
    public RgbImage resize(int newW, int newH) {
        int[] out = new int[newW * newH];
        double sx = (double) width / newW, sy = (double) height / newH;
        boolean down = sx > 1.5 || sy > 1.5;
        for (int y = 0; y < newH; y++) {
            for (int x = 0; x < newW; x++) {
                int r, g, b;
                if (down) {
                    int xa = (int) (x * sx), xb = Math.max(xa + 1, (int) ((x + 1) * sx));
                    int ya = (int) (y * sy), yb = Math.max(ya + 1, (int) ((y + 1) * sy));
                    xb = Math.min(xb, width); yb = Math.min(yb, height);
                    long sr = 0, sg = 0, sb = 0; int n = 0;
                    for (int yy = ya; yy < yb; yy++) {
                        for (int xx = xa; xx < xb; xx++) {
                            int p = argb[yy * width + xx];
                            sr += (p >> 16) & 0xff; sg += (p >> 8) & 0xff; sb += p & 0xff; n++;
                        }
                    }
                    r = (int) (sr / n); g = (int) (sg / n); b = (int) (sb / n);
                } else {
                    double px = (x + 0.5) * sx - 0.5, py = (y + 0.5) * sy - 0.5;
                    r = Math.round(sample(px, py, 0));
                    g = Math.round(sample(px, py, 1));
                    b = Math.round(sample(px, py, 2));
                }
                out[y * newW + x] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }
        return new RgbImage(newW, newH, out);
    }

    /** Rotates clockwise by 0, 90, 180 or 270 degrees (camera frames come rotated). */
    public RgbImage rotate(int degrees) {
        int d = ((degrees % 360) + 360) % 360;
        if (d == 0) return this;
        int nw = (d == 180) ? width : height, nh = (d == 180) ? height : width;
        int[] out = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int nx, ny;
                if (d == 90) { nx = height - 1 - y; ny = x; }
                else if (d == 180) { nx = width - 1 - x; ny = height - 1 - y; }
                else { nx = y; ny = width - 1 - x; }
                out[ny * nw + nx] = argb[y * width + x];
            }
        }
        return new RgbImage(nw, nh, out);
    }
}
