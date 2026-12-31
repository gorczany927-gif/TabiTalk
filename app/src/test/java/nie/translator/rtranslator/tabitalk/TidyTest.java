package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TidyTest {
    @Test public void gapsInsideChineseGo() {
        assertEquals("请于今日内吃。", AppTranslator.tidy("请于今日内 吃。", "zho", true));
        assertEquals("开往 JR 京都站", AppTranslator.tidy("开往 JR 京都站", "zho", true));
        assertEquals("请在这里等", AppTranslator.tidy("请请在这里等", "zho", true));
    }
    @Test public void aFragmentBecomesARequest() {
        assertEquals("もう一杯同じものをお願いします。", AppTranslator.tidy("もう一杯同じものを", "jpn", true));
        assertEquals("もう一杯同じものを", AppTranslator.tidy("もう一杯同じものを", "jpn", false));
        assertEquals("駅はどこですか？", AppTranslator.tidy("駅はどこですか？", "jpn", true));
    }
}
