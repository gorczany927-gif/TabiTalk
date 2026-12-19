package nie.translator.rtranslator.tabitalk.ocr;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class RgbImageTest {
    // 3 x 2 image:  1 2 3
    //               4 5 6
    private static RgbImage img() {
        return new RgbImage(3, 2, new int[]{1, 2, 3, 4, 5, 6});
    }

    @Test
    public void rotate90Clockwise() {
        RgbImage r = img().rotate(90);
        assertEquals(2, r.width);
        assertEquals(3, r.height);
        assertArrayEquals(new int[]{4, 1, 5, 2, 6, 3}, r.argb);
    }

    @Test
    public void rotate180And270() {
        assertArrayEquals(new int[]{6, 5, 4, 3, 2, 1}, img().rotate(180).argb);
        assertArrayEquals(new int[]{3, 6, 2, 5, 1, 4}, img().rotate(270).argb);
        assertArrayEquals(img().argb, img().rotate(360).argb);
    }

    @Test
    public void counterClockwiseCropRotationMatchesRotate270() {
        assertArrayEquals(img().rotate(270).argb, OcrEngine.rotateCcw(img()).argb);
    }
}
