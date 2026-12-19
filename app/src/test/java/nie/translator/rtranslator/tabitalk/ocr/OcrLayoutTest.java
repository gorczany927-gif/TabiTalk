package nie.translator.rtranslator.tabitalk.ocr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class OcrLayoutTest {
    private static OcrEngine.Line h(String text, double l, double t, double r, double b) {
        return new OcrEngine.Line(Quad.rect(l, t, r, b), text, 0.99f, false);
    }

    private static OcrEngine.Line v(String text, double l, double t, double r, double b) {
        Quad q = Quad.rect(l, t, r, b);
        assertTrue(q.isVertical());
        return new OcrEngine.Line(q, text, 0.99f, true);
    }

    private static List<String> texts(List<OcrLayout.Block> blocks) {
        List<String> out = new ArrayList<>();
        for (OcrLayout.Block b : blocks) out.add(b.text());
        return out;
    }

    /** Boxes as the real PP-OCRv5 run on assets/selfcheck/menu.png returned them (shuffled). */
    @Test
    public void menuRowsStaySeparateAndReadLeftToRight() {
        List<OcrEngine.Line> lines = new ArrayList<>(Arrays.asList(
                h("￥950", 560, 181, 644, 217),
                h("お品書き", 40, 30, 212, 75),
                h("醤油ラーメン", 48, 119, 242, 156),
                h("￥850", 560, 119, 644, 155),
                h("味噌ラーメン", 48, 180, 241, 218),
                h("お会計はレジでお願いします", 49, 449, 385, 475),
                h("税込価格", 47, 489, 147, 518)));
        List<OcrLayout.Block> blocks = OcrLayout.group(lines);
        assertEquals(Arrays.asList("お品書き", "醤油ラーメン", "￥850", "味噌ラーメン", "￥950",
                "お会計はレジでお願いします", "税込価格"), texts(blocks));
        assertFalse(blocks.get(2).needsTranslation());
        assertTrue(blocks.get(1).needsTranslation());
    }

    @Test
    public void paragraphLinesJoinIntoOneBlock() {
        List<OcrEngine.Line> lines = Arrays.asList(
                h("当店では現金のみ", 20, 100, 300, 130),
                h("ご利用いただけます", 20, 136, 320, 166),
                h("営業時間 11:00-22:00", 20, 260, 360, 290));
        assertEquals(Arrays.asList("当店では現金のみご利用いただけます", "営業時間 11:00-22:00"), texts(OcrLayout.group(lines)));
    }

    @Test
    public void verticalColumnsReadRightToLeft() {
        // assets/selfcheck/sign.png: 営業時間 is the right column, 本日休業 the left one
        List<OcrEngine.Line> lines = Arrays.asList(
                v("本日休業", 126, 39, 189, 291),
                v("営業時間", 245, 39, 307, 290));
        assertEquals(Arrays.asList("営業時間", "本日休業"), texts(OcrLayout.group(lines)));
    }

    @Test
    public void closeVerticalColumnsFormOneBlock() {
        List<OcrEngine.Line> lines = Arrays.asList(
                v("お待ちください", 100, 40, 150, 400),
                v("しばらく", 160, 40, 210, 260));
        List<OcrLayout.Block> blocks = OcrLayout.group(lines);
        assertEquals(1, blocks.size());
        assertEquals("しばらくお待ちください", blocks.get(0).text());
        assertTrue(blocks.get(0).vertical);
    }

    @Test
    public void tallBoxIsVertical() {
        assertTrue(Quad.rect(0, 0, 40, 61).isVertical());
        assertFalse(Quad.rect(0, 0, 40, 60).isVertical());
    }

    @Test
    public void pricesAndTimesAreNotTranslated() {
        assertFalse(OcrLayout.needsTranslation("¥980"));
        assertFalse(OcrLayout.needsTranslation("￥1,200"));
        assertFalse(OcrLayout.needsTranslation("980円"));
        assertFalse(OcrLayout.needsTranslation("11:00〜22:00".replace('〜', '~')));
        assertFalse(OcrLayout.needsTranslation("  "));
        assertTrue(OcrLayout.needsTranslation("税込980円"));
        assertTrue(OcrLayout.needsTranslation("ラーメン"));
    }
}
