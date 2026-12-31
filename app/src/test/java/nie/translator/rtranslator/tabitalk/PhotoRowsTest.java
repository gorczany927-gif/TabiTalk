package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import nie.translator.rtranslator.tabitalk.ocr.PriceLayout;
import nie.translator.rtranslator.tabitalk.ocr.PriceText;
import nie.translator.rtranslator.tabitalk.ocr.Quad;

public class PhotoRowsTest {
    private static PhotoOverlayView.Label l(String t, int x, int y, int w, int h) { return new PhotoOverlayView.Label(Quad.rect(x, y, x + w, y + h), false, t); }

    @Test public void pricesAreRecognised() {
        for (String s : new String[]{"980円", "¥1,280", "1,280", "450", "(550円)", "￥ 300"}) assertTrue(s, PriceText.isPrice(s));
        for (String s : new String[]{"12:00", "2名様", "500ml", "0120-123-456", "A5", "11:00~14:00", "10%"}) assertFalse(s, PriceText.isPrice(s));
    }

    @Test public void aPriceGoesToTheDishOnItsLeft() {
        PhotoOverlayView.Label a = l("唐揚げ定食", 0, 0, 200, 30), pa = l("980円", 300, 2, 60, 28), b = l("枝豆", 500, 0, 80, 30), pb = l("380円", 700, 0, 60, 30), c = l("冷奴", 0, 60, 80, 30), pc = l("350円", 300, 60, 60, 30);
        Map<PhotoOverlayView.Label, PhotoOverlayView.Label> m = PriceLayout.owners(Arrays.asList(a, pa, b, pb, c, pc));
        assertSame(a, m.get(pa));
        assertSame(b, m.get(pb));
        assertSame(c, m.get(pc));
    }

    @Test public void aLonePriceStaysARow() {
        PhotoOverlayView.Label p = l("980円", 300, 200, 60, 28), a = l("唐揚げ定食", 0, 0, 200, 30);
        assertTrue(PriceLayout.owners(Arrays.asList(a, p)).isEmpty());
    }

    @Test public void twoColumnsReadDownwards() {
        List<PhotoOverlayView.Label> in = new ArrayList<>();
        in.add(l("お品書き", 300, 0, 200, 40));
        for (int i = 0; i < 5; i++) { in.add(l("左" + i, 0, 80 + 50 * i, 150, 30)); in.add(l("右" + i, 500, 80 + 50 * i, 150, 30)); }
        StringBuilder sb = new StringBuilder();
        for (PhotoOverlayView.Label x : PhotoRows.byColumn(in)) sb.append(x.original).append(' ');
        assertEquals("お品書き 左0 左1 左2 左3 左4 右0 右1 右2 右3 右4 ", sb.toString());
    }

    @Test public void aNoticeKeepsItsOrder() {
        List<PhotoOverlayView.Label> in = new ArrayList<>();
        for (int i = 0; i < 9; i++) in.add(l("行" + i, 10 + i, 50 * i, 400, 30));
        assertEquals(in, PhotoRows.byColumn(in));
    }

    @Test public void strayLetters() {
        assertTrue(PhotoTranslateActivity.isStray("尿", 0.8f, s -> null));
        assertFalse(PhotoTranslateActivity.isStray("押", 0.8f, s -> "推"));
        assertFalse(PhotoTranslateActivity.isStray("7", 0.8f, s -> null));
        assertFalse(PhotoTranslateActivity.isStray("止まれ", 0.8f, s -> null));
    }

    @Test
    public void thePhotoCannotBePushedOutOfSight() {
        assertEquals(50, PhotoOverlayView.inside(0, 100, 200), 1e-3);         // small: in the middle
        assertEquals(-150, PhotoOverlayView.inside(200, 300, 200), 1e-3);
        assertEquals(-30, PhotoOverlayView.inside(30, 430, 200), 1e-3);       // zoomed in: no empty edge
        assertEquals(20, PhotoOverlayView.inside(-220, 180, 200), 1e-3);
        assertEquals(0, PhotoOverlayView.inside(-100, 300, 200), 1e-3);
    }
}
