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
                h("当店では混雑時のご利用時間を十分とさせていただい", 95, 152, 893, 187),
                h("ております。また、店内でのお電話はご遠慮ください。", 93, 194, 874, 228),
                h("ご理解とご協力をお願いいたします。", 95, 237, 608, 271),
                h("営業時間 11:00-22:00", 95, 330, 420, 362));
        assertEquals(Arrays.asList(
                "当店では混雑時のご利用時間を十分とさせていただいております。また、店内でのお電話はご遠慮ください。ご理解とご協力をお願いいたします。",
                "営業時間 11:00-22:00"), texts(OcrLayout.group(lines)));
    }

    /** A tightly packed menu column (ci/testset 01): every dish keeps its own block. */
    @Test
    public void denseMenuColumnStaysOneBlockPerDish() {
        List<OcrEngine.Line> lines = Arrays.asList(
                h("唐揚げ定食", 60, 100, 230, 130),
                h("生姜焼き定食", 60, 136, 262, 166),
                h("鯖の味噌煮定食", 60, 172, 300, 202),
                h("冷やしたぬきうどん", 60, 208, 340, 238),
                h("￥980", 420, 100, 500, 130),
                h("￥1,050", 420, 136, 520, 166));
        List<String> t = texts(OcrLayout.group(lines));
        assertTrue(t.contains("唐揚げ定食"));
        assertTrue(t.contains("生姜焼き定食"));
        assertTrue(t.contains("鯖の味噌煮定食"));
        assertTrue(t.contains("冷やしたぬきうどん"));
        assertEquals(6, t.size());
    }

    /** Wooden menu boards, one dish per column, columns almost touching (ci/testset 06). */
    @Test
    public void verticalMenuBoardsStayOneBlockPerDish() {
        List<OcrEngine.Line> lines = Arrays.asList(
                v("まぐろ", 1016, 51, 1073, 227),
                v("はまち", 919, 48, 995, 232),
                v("たこ酢", 838, 48, 911, 232),
                v("しめ鯖", 753, 48, 827, 235),
                v("いか刺し", 668, 46, 744, 293));
        assertEquals(Arrays.asList("まぐろ", "はまち", "たこ酢", "しめ鯖", "いか刺し"), texts(OcrLayout.group(lines)));
    }

    @Test
    public void wrappingLineRule() {
        assertFalse(OcrLayout.isWrappingLine("生姜焼き定食"));          // short item
        assertTrue(OcrLayout.isWrappingLine("当店では混雑時のご利用時間を十分とさせていただい"));
        assertFalse(OcrLayout.isWrappingLine("お会計はレジでお願いします。"));        // a short sentence ends here
        assertTrue(OcrLayout.isWrappingLine("ております。また、店内でのお電話はご遠慮ください。"));  // long line of a notice
        assertFalse(OcrLayout.isWrappingLine("【本日のおすすめメニューのご案内です】"));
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
    public void wrappedVerticalColumnsFormOneBlock() {
        // a long vertical notice: the right column is full height and does not end a sentence
        List<OcrEngine.Line> lines = Arrays.asList(
                v("お待ちください。", 100, 40, 150, 380),
                v("順番にご案内しますので少々", 160, 40, 210, 600));
        List<OcrLayout.Block> blocks = OcrLayout.group(lines);
        assertEquals(1, blocks.size());
        assertEquals("順番にご案内しますので少々お待ちください。", blocks.get(0).text());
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
        assertFalse("shown as 980円（含税）", OcrLayout.needsTranslation("税込980円"));
        assertFalse(OcrLayout.needsTranslation("一二〇〇円"));
        assertTrue(OcrLayout.needsTranslation("ラーメン"));
    }

    /** Real detector output on ci/testset 06: 冷奴 and 枝豆 side by side came back as 枝冷 + 豆 + 奴. */
    @Test
    public void sideBySideShortColumnsAreRebuilt() {
        List<OcrEngine.Line> lines = Arrays.asList(
                h("枝冷", 241, 45, 404, 116),
                v("茶碗蒸し", 502, 45, 570, 293),
                v("赤だし", 416, 47, 484, 232),
                v("焼き茄子", 160, 48, 234, 292),
                v("だし巻き", 77, 51, 144, 292),
                h("豆", 251, 101, 314, 168),
                h("奴", 333, 108, 395, 166));
        assertEquals(Arrays.asList("茶碗蒸し", "赤だし", "冷奴", "枝豆", "焼き茄子", "だし巻き"), texts(OcrLayout.group(lines)));
    }

    @Test
    public void horizontalPageIsLeftAlone() {
        List<OcrEngine.Line> lines = Arrays.asList(
                h("和食", 100, 100, 200, 150),
                h("一", 100, 160, 140, 200),
                h("品", 160, 160, 200, 200));
        assertEquals(3, OcrLayout.group(lines).size());
    }

    @Test
    public void shortNoticeLinesOfOneSentenceAreOneParagraph() {
        // 「ご利用の際は／こちらで／お待ちください」 on three centred lines of a sign
        List<OcrLayout.Block> b = OcrLayout.group(java.util.Arrays.asList(
                h("ご利用の際は", 100, 100, 340, 140),
                h("こちらで", 140, 150, 300, 190),
                h("お待ちください", 110, 200, 330, 240)));
        assertEquals(java.util.Collections.singletonList("ご利用の際はこちらでお待ちください"), texts(b));
    }

    @Test
    public void noticeWithNoUeAndLostDakutenIsOneParagraph() {
        // real failures from the held-out set: 「食券を／お買い求めの上／席でお待ちください」 and
        // 「ラストオーダーは／閉店の／三十分前てす」 (the recogniser lost the dots of で)
        List<OcrLayout.Block> a = OcrLayout.group(java.util.Arrays.asList(
                h("食券を", 55, 236, 161, 279),
                h("お買い求めの上", 57, 280, 294, 319),
                h("席でお待ちください", 57, 323, 356, 362)));
        assertEquals(java.util.Collections.singletonList("食券をお買い求めの上、席でお待ちください"), texts(a));
        List<OcrLayout.Block> b = OcrLayout.group(java.util.Arrays.asList(
                h("ラストオーダーは", 59, 237, 320, 278),
                h("閉店の", 58, 281, 162, 320),
                h("三十分前てす", 56, 321, 259, 365)));
        assertEquals(java.util.Collections.singletonList("ラストオーダーは閉店の三十分前です"), texts(b));
    }

    @Test
    public void lostDakutenIsOnlyFixedAtTheEnd() {
        assertEquals("お待ちください。", OcrLayout.fixLostDakuten("お待ちくたさい。"));
        assertEquals("営業中です", OcrLayout.fixLostDakuten("営業中てす"));
        assertEquals("てすり", OcrLayout.fixLostDakuten("てすり"));        // handrail: not an ending
        assertEquals("てす", OcrLayout.fixLostDakuten("てす"));            // nothing before it: leave alone
        assertEquals("ケーキ", OcrLayout.fixLostDakuten("ケーキ"));
    }

    @Test
    public void menuItemsWithPricesStaySeparate() {
        List<OcrLayout.Block> b = OcrLayout.group(java.util.Arrays.asList(
                h("ラーメン 850円", 100, 100, 340, 140),
                h("カレー 900円", 100, 150, 320, 190)));
        assertEquals(2, b.size());
    }

    @Test
    public void shortItemsWithoutConnectingEndStaySeparate() {
        List<OcrLayout.Block> b = OcrLayout.group(java.util.Arrays.asList(
                h("きのこクリームパスタ", 100, 100, 400, 140),
                h("アイスコーヒー", 100, 150, 320, 190)));
        assertEquals(2, b.size());
    }

    @Test
    public void supplementaryKanjiCountsAsText() {
        assertTrue(OcrLayout.needsTranslation("𩸽"));
        assertTrue(OcrLayout.hasJapanese("𩸽の開き"));
        assertEquals(4, OcrLayout.letters("𩸽の開き"));
    }

    /** ci/realset/imgs/pork_notice.jpg and vertical_sink.jpg: wide line spacing, broken inside words. */
    @Test
    public void widelySpacedNoticeIsOneSentence() {
        List<OcrEngine.Line> lines = new ArrayList<>();
        String[] t = {"当店の豚肉は、", "富山県産とアメリ", "力産を販売してお", "りますので、安心", "してお召し上がり", "いただけます。"};
        for (int i = 0; i < t.length; i++) lines.add(h(t[i], 100, 100 + 40 * i, 300, 122 + 40 * i));
        assertEquals(Arrays.asList(String.join("", t)), texts(OcrLayout.group(lines)));
        lines.clear();
        String[] c = {"ここで", "魚をさばいたり", "釣り道具を", "洗ったり", "しないで下さい。"};
        int[] len = {150, 300, 250, 200, 320};
        for (int i = 0; i < c.length; i++) lines.add(v(c[i], 400 - 72 * i, 100, 442 - 72 * i, 100 + len[i]));
        assertEquals(Arrays.asList(String.join("", c)), texts(OcrLayout.group(lines)));
    }

    /** Lists stay lists, whatever the spacing: no sentence, or a price in it. */
    @Test
    public void listsAreNotSentences() {
        for (String[] t : new String[][]{{"もりそば", "ざるそば", "きつねうどん", "おにぎり"}, {"こだわりの", "とろける", "やわらかい", "お肉です"},
                {"たこ焼き", "お好み焼き", "焼きそば", "ご注文をどうぞ"}, {"ラーメンに", "替え玉を 100円で", "追加できます"},
                {"わらび餅ドリンク", "ペットを連れてのご入店はご遠慮ください"}, {"鰹のたたき", "アイスコーヒー", "ちくわの磯辺揚げ", "混雑時は相席をお願いする場合がございます"}}) {
            List<OcrEngine.Line> lines = new ArrayList<>();
            for (int i = 0; i < t.length; i++) lines.add(h(t[i], 100, 100 + 44 * i, 100 + 22 * t[i].length(), 122 + 44 * i));
            assertEquals(Arrays.asList(t), texts(OcrLayout.group(lines)));
        }
    }

    /** ci/testset2 z04: dishes, then a notice under them with narrower line spacing. */
    @Test
    public void noticeUnderDishesStaysApart() {
        List<OcrEngine.Line> lines = new ArrayList<>();
        String[] t = {"アイスコーヒー", "ちくわの磯辺揚げ", "混雑時は", "相席を", "お願いする場合がございます"};
        int[] y = {74, 110, 167, 194, 221};
        for (int i = 0; i < t.length; i++) lines.add(h(t[i], 20, y[i], 20 + 22 * t[i].length(), y[i] + 22));
        assertEquals(Arrays.asList(t[0], t[1], t[2] + t[3] + t[4]), texts(OcrLayout.group(lines)));
    }
}
