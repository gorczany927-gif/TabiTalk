package nie.translator.rtranslator.tabitalk.ocr;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class GeometryTest {
    @Test
    public void minAreaRectOfRotatedRectangle() {
        // rectangle 100 x 20 rotated by 30 degrees, plus interior points
        double a = Math.toRadians(30), c = Math.cos(a), s = Math.sin(a);
        double[][] pts = new double[200][];
        for (int i = 0; i < 200; i++) {
            double u = (i % 20) * 5, v = (i / 20) * 2;
            pts[i] = new double[]{u * c - v * s + 50, u * s + v * c + 50};
        }
        Geometry.MinRect r = Geometry.minAreaRect(pts);
        assertEquals(18, r.minSide, 0.01);
        double[][] box = Geometry.orderBox(r.corners);
        assertEquals(95 * 18, Geometry.area(box), 1);
    }

    @Test
    public void unclipGrowsEachSideByAreaTimesRatioOverPerimeter() {
        DbPostProcess p = new DbPostProcess();
        double[][] box = {{0, 0}, {100, 0}, {100, 20}, {0, 20}};
        double d = 100 * 20 * 1.5 / 240.0;
        double[][] out = p.unclip(box);
        assertEquals(-d, out[0][0], 1e-9);
        assertEquals(-d, out[0][1], 1e-9);
        assertEquals(100 + d, out[2][0], 1e-9);
        assertEquals(20 + d, out[2][1], 1e-9);
    }

    @Test
    public void dbFindsTwoTextBlobs() {
        int w = 64, h = 32;
        float[] prob = new float[w * h];
        for (int y = 4; y < 10; y++) for (int x = 4; x < 40; x++) prob[y * w + x] = 0.9f;
        for (int y = 18; y < 26; y++) for (int x = 10; x < 30; x++) prob[y * w + x] = 0.95f;
        DbPostProcess p = new DbPostProcess();
        java.util.List<Quad> boxes = p.boxes(prob, w, h, 2.0, 2.0, 128, 64);
        assertEquals(2, boxes.size());
        Quad[] q = boxes.toArray(new Quad[0]);
        Arrays.sort(q, (x, y) -> Double.compare(x.minY(), y.minY()));
        // first blob spans map x 4..39 → image x ≈ 8..78 before unclip, wider after
        assertEquals(true, q[0].minX() < 8 && q[0].maxX() > 78);
    }

    @Test
    public void ctcDropsBlanksAndRepeats() {
        CtcDecoder d = new CtcDecoder(Arrays.asList("ラ", "ー", "メ", "ン"));
        int classes = d.numClasses();  // blank + 4 + space
        int[] best = {0, 1, 1, 0, 2, 2, 3, 0, 3, 4, 0};
        float[] logits = new float[best.length * classes];
        for (int t = 0; t < best.length; t++) logits[t * classes + best[t]] = 0.9f;
        CtcDecoder.Result r = d.decode(logits, 0, best.length, classes);
        assertEquals("ラーメメン", r.text);
        assertEquals(0.9f, r.confidence, 1e-6);
    }
}
