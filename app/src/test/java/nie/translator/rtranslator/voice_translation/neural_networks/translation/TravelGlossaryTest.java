package nie.translator.rtranslator.voice_translation.neural_networks.translation;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TravelGlossaryTest {

    @Test
    public void okaikeiBecomesJiezhang() {
        List<String[]> terms = TravelGlossary.termsFor("お会計をお願いします", "ja", "zh");
        assertEquals(1, terms.size());  // 会計 is covered by お会計
        assertEquals("お会計", terms.get(0)[0]);
        assertEquals("结账", terms.get(0)[1]);
    }

    @Test
    public void promptUsesTerminologyTemplate() {
        String prompt = TravelGlossary.buildHyUserPrompt("お会計は税込980円です", "ja", "zh", "中文", "Chinese");
        assertTrue(prompt.startsWith("参考下面的翻译：\n"));
        assertTrue(prompt.contains("お会計 翻译成 结账\n"));
        assertTrue(prompt.contains("税込 翻译成 含税\n"));
        assertTrue(prompt.contains("将以下文本翻译为简体中文，注意只需要输出翻译后的结果，不要额外解释：\nお会計は税込980円です"));
    }

    @Test
    public void noTermsKeepsPlainChineseTemplate() {
        String prompt = TravelGlossary.buildHyUserPrompt("こんにちは", "ja", "zh", "中文", "Chinese");
        assertEquals("将以下文本翻译为简体中文，注意只需要输出翻译后的结果，不要额外解释：\n\nこんにちは", prompt);
    }

    @Test
    public void chineseToJapanese() {
        List<String[]> terms = TravelGlossary.termsFor("我想买单", "zh", "ja");
        assertEquals(1, terms.size());
        assertEquals("お会計", terms.get(0)[1]);
    }

    @Test
    public void iso3CodesWork() {
        assertEquals(1, TravelGlossary.termsFor("お会計をお願いします", "jpn", "zho").size());
        assertEquals(1, TravelGlossary.termsFor("我想买单", "zho", "jpn").size());
        assertTrue(TravelGlossary.termsFor("お会計", "jpn", "zho-TWN").isEmpty());  // traditional: no simplified terms
        assertTrue(TravelGlossary.buildHyUserPrompt("こんにちは", "jpn", "zho-TWN", "繁体中文", "Traditional Chinese").startsWith("将以下文本翻译为"));
    }

    @Test
    public void otherPairsUseEnglishTemplateWithoutTerms() {
        assertTrue(TravelGlossary.termsFor("お会計", "ja", "en").isEmpty());
        String prompt = TravelGlossary.buildHyUserPrompt("お会計", "ja", "en", "英语", "English");
        assertTrue(prompt.startsWith("Translate the following segment into English"));
        assertFalse(prompt.contains("参考"));
    }

    @Test
    public void menuTermsAreHinted() {
        List<String[]> terms = TravelGlossary.termsFor("冷奴と枝豆", "ja", "zh");
        assertEquals(2, terms.size());
        assertEquals("凉拌豆腐", terms.get(0)[1]);
        assertEquals("毛豆", terms.get(1)[1]);
    }

    @Test
    public void kanjiNumbersBeforeCountersBecomeDigits() {
        assertEquals("ラストオーダーは閉店の30分前です", TravelGlossary.kanjiNumbersToDigits("ラストオーダーは閉店の三十分前です"));
        assertEquals("混雑時は2時間制", TravelGlossary.kanjiNumbersToDigits("混雑時は二時間制"));
        assertEquals("お手洗いは2階", TravelGlossary.kanjiNumbersToDigits("お手洗いは二階"));
        assertEquals("1500円", TravelGlossary.kanjiNumbersToDigits("千五百円"));
        assertEquals("10分前", TravelGlossary.kanjiNumbersToDigits("十分前"));
        assertEquals("15時から午前1時まで", TravelGlossary.kanjiNumbersToDigits("午後三時から午前一時まで"));
        assertEquals("お一人様一点限り、3日間", TravelGlossary.kanjiNumbersToDigits("お一人様一点限り、三日間",
                java.util.Collections.singletonList("お一人様一点限り")));
    }

    @Test
    public void wordsThatLookLikeNumbersStay() {
        assertEquals("十分です", TravelGlossary.kanjiNumbersToDigits("十分です"));          // enough
        assertEquals("一時休業", TravelGlossary.kanjiNumbersToDigits("一時休業"));          // temporarily closed
        assertEquals("一緒にどうぞ", TravelGlossary.kanjiNumbersToDigits("一緒にどうぞ"));
        assertEquals("一番人気", TravelGlossary.kanjiNumbersToDigits("一番人気"));
    }

    /** Heard from a loudspeaker as 二番線, the platform lost its number in Chinese; as 2番線 it keeps it (round 7). */
    @Test
    public void platformsAndCarsInDigits() {
        assertEquals("駅は3番線", TravelGlossary.kanjiNumbersToDigits("駅は三番線"));
        assertEquals("歩いて10分くらいです", TravelGlossary.kanjiNumbersToDigits("歩いて十分くらいです"));
    }
}
