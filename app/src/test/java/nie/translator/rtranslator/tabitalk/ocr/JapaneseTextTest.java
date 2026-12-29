package nie.translator.rtranslator.tabitalk.ocr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Misreadings seen on ci/realset, 2026-12-29. */
public class JapaneseTextTest {
    private static List<String> fix(String... in) {
        List<OcrEngine.Line> l = new ArrayList<>();
        for (String s : in) l.add(new OcrEngine.Line(Quad.rect(0, 0, 10, 10), s, 0.9f, false));
        List<String> out = new ArrayList<>();
        for (OcrEngine.Line x : OcrEngine.fixJapanese(l)) out.add(x.text);
        return out;
    }

    @Test public void chineseFormsBecomeJapanese() {
        assertEquals("【単品】焼酎 塩 黒", JapaneseText.fixCharacters("【单品】烧酎 盐 黑"));
        assertEquals("（税抜¥1,180）", JapaneseText.fixCharacters("（税技¥1,180）"));
        assertEquals("500円（税込）", JapaneseText.fixCharacters("500円（税达）"));
        assertEquals("税込み 税抜き", JapaneseText.fixCharacters("税込み 税抜き"));
    }

    @Test public void kanjiThatIsReallyKatakana() {
        String[][] seen = {{"イ力揚げ", "イカ揚げ"}, {"富山県産とアメリ力産", "富山県産とアメリカ産"}, {"力レーライス", "カレーライス"}, {"工ビフライ", "エビフライ"}, {"マグ口", "マグロ"},
                {"ラ一メン", "ラーメン"}, {"キリンー番搾り", "キリン一番搾り"}, {"チヤーシュー", "チャーシュー"}, {"キヤベツ", "キャベツ"}, {"ビールフエア", "ビールフェア"}, {"チ夕ン", "チタン"}};
        for (String[] p : seen) assertEquals(p[1], JapaneseText.fixCharacters(p[0]));
        for (String s : new String[]{"体力アップ", "協力", "夕食", "夕方", "工事中", "北口", "エレベーター", "東口", "二人", "一番", "ダイヤ", "タイヤ", "カフェ", "工場", "人工", "夕焼け", "一口カツ", "ハイパー", "入口", "協力ください"})
            assertEquals(s, JapaneseText.fixCharacters(s));
    }

    @Test public void japaneseTextIsLeftAlone() {
        for (String s : new String[]{"税務署", "免税", "當店", "稱名寺", "無料送迎バス時刻表", "東海道・山陽新幹線", "広島"}) assertEquals(s, JapaneseText.fixCharacters(s));
    }

    @Test public void yenOnlyOnAPriceList() {
        assertEquals("[490円, 390円, 肉野菜炒 490円, 皮付きポテトフライ 190円]", fix("490円", "390円", "肉野菜炒 490m", "皮付きポテトフライ 190月").toString());
        assertEquals("[駅まで300m, 出口 A1]", fix("駅まで300m", "出口 A1").toString());
        assertEquals("[490円, 390円, 12月, 5月, 3,000m級]", fix("490円", "390円", "12月", "5月", "3,000m級").toString());
    }

    @Test public void agreementIgnoresPunctuation() {
        assertTrue(OcrEngine.same(new CtcDecoder.Result("·並 700円（200g", 0.8f), new CtcDecoder.Result("・並700円(200g)", 0.6f)));
        assertFalse(OcrEngine.same(new CtcDecoder.Result("税技", 0.8f), new CtcDecoder.Result("税抜", 0.6f)));
        assertFalse(OcrEngine.same(new CtcDecoder.Result("ビル", 0.8f), new CtcDecoder.Result("ビール", 0.6f)));
    }
}
