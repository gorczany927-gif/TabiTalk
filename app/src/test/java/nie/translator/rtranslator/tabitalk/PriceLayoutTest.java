package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import nie.translator.rtranslator.tabitalk.ocr.PriceLayout;
import nie.translator.rtranslator.tabitalk.ocr.PriceText;
import nie.translator.rtranslator.tabitalk.ocr.Quad;

public class PriceLayoutTest {
    private static PhotoOverlayView.Label l(String t, int x, int y, int w, int h) { return new PhotoOverlayView.Label(Quad.rect(x, y, x + w, y + h), h > 1.5 * w, t); }

    @Test public void prices() {
        assertEquals("¥980", PriceText.of("￥980"));
        assertEquals("280円", PriceText.of("……280円"));
        assertEquals("1200円", PriceText.of("一二〇〇円"));
        assertEquals("1,000円", PriceText.of("1.000円"));
        assertEquals("¥864（含税）", PriceText.of("税込￥864"));
        assertNull(PriceText.of("二人前"));
        assertEquals("700円", PriceText.inLine("味付玉子ラーメン700円"));
        assertEquals("880円", PriceText.inLine("ミソチャーシュー八八〇円"));
        assertNull(PriceText.inLine("100円ショップ"));
    }

    /** Buttons: the name above, the price under it; the neighbour's name is level with the price. */
    @Test public void ticketMachine() {
        PhotoOverlayView.Label a = l("ラーメン", 0, 0, 100, 24), pa = l("700円", 50, 30, 50, 22), b = l("チャーシューメン", 130, 24, 130, 24), pb = l("850円", 205, 54, 50, 22),
                c = l("味玉", 0, 100, 60, 24), pc = l("100円", 40, 130, 50, 22);
        Map<PhotoOverlayView.Label, PhotoOverlayView.Label> m = PriceLayout.owners(Arrays.asList(a, pa, b, pb, c, pc));
        assertSame(a, m.get(pa));
        assertSame(b, m.get(pb));
        assertSame(c, m.get(pc));
    }

    @Test public void smallPrintBelongsToItsDish() {
        PhotoOverlayView.Label a = l("もつ煮込み", 0, 0, 160, 30), n = l("（ご飯付き）", 0, 34, 120, 22), p = l("780円", 300, 2, 70, 28), b = l("冷奴", 0, 90, 70, 30), q = l("350円", 300, 92, 70, 28);
        List<PhotoRows.Row<PhotoOverlayView.Label>> r = PhotoRows.of(Arrays.asList(a, n, p, b, q));
        assertEquals(2, r.size());
        assertSame(n, r.get(0).notes.get(0));
        assertEquals("780円", r.get(0).prices.get(0));
        assertEquals("350円", r.get(1).prices.get(0));
    }

    /** Name, photograph, words of praise, price: the price is that of the name. */
    @Test public void pictureMenu() {
        PhotoOverlayView.Label a = l("甘ネギ", 184, 75, 80, 28), b = l("チャーシュー", 582, 86, 134, 26), c = l("冷奴", 894, 87, 52, 27), n = l("自家製", 589, 235, 51, 22),
                pa = l("100円", 240, 224, 82, 26), pb = l("200円", 670, 230, 79, 24), pc = l("150円", 890, 230, 78, 23);
        Map<PhotoOverlayView.Label, PhotoOverlayView.Label> m = PriceLayout.owners(Arrays.asList(a, b, c, n, pa, pb, pc));
        assertSame(a, m.get(pa));
        assertSame(c, m.get(pc));
        assertSame(b, m.get(pb));
    }

    @Test public void aSentenceHasNoPrice() {
        PhotoOverlayView.Label s = l("安心してお召し上がり下さい", 0, 0, 200, 20), p = l("398円", 100, 24, 60, 24);
        assertTrue(PriceLayout.owners(Arrays.asList(s, p)).isEmpty());
    }

    @Test public void anUnsurePriceIsNotShownAsANumber() {
        PhotoOverlayView.Label a = l("天ざるそば", 0, 0, 160, 30), p = new PhotoOverlayView.Label(Quad.rect(300, 2, 370, 30), false, "2300円", 0.6f);
        assertEquals(PhotoRows.UNSURE_PRICE, PhotoRows.of(Arrays.asList(a, p)).get(0).prices.get(0));
    }

    @Test public void inventedNamesAreMarked() {
        assertTrue(MenuEngine.isGuess("サワラ", "鲱鱼", 0.43f));
        assertFalse(MenuEngine.isGuess("サワラ", "鲅鱼", 0.9f));
        assertFalse(MenuEngine.isGuess("本日は終了しました", "今天已结束", 0.4f));
    }
}
