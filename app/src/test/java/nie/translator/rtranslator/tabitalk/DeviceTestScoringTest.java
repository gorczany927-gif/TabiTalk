package nie.translator.rtranslator.tabitalk;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DeviceTestScoringTest {
    @Test
    public void cerIgnoresPunctuationAndWidth() {
        assertEquals(0.0, DeviceTestScoring.cer("すみません、駅はどこですか？", "すみません駅はどこですか"), 1e-9);
        assertEquals(0.0, DeviceTestScoring.cer("１２３円", "123円"), 1e-9);
        assertEquals(0.5, DeviceTestScoring.cer("はい", "は"), 1e-9);
    }

    @Test
    public void numbersMustMatchExactly() {
        assertTrue(DeviceTestScoring.missingFacts("1050", "价格1,050日元").isEmpty());
        assertEquals(Collections.singletonList("30"), DeviceTestScoring.missingFacts("30", "打烊前三分钟"));
        assertEquals(Collections.singletonList("3"), DeviceTestScoring.missingFacts("3", "第13号站台"));   // 13 is not 3
        assertTrue(DeviceTestScoring.missingFacts("3;站台|月台", "3号站台").isEmpty());
    }

    @Test
    public void textFactsUseAlternatives() {
        assertTrue(DeviceTestScoring.missingFacts("花生|落花生;不", "本品含花生，不可退货").isEmpty());
        assertEquals(Arrays.asList("不|无|禁"), DeviceTestScoring.missingFacts("花生;不|无|禁", "本品含花生，可以退货"));
    }

    @Test
    public void simplifiedLeakIsFound() {
        assertEquals("这们", DeviceTestScoring.simplifiedLeak("这是私们の"));
        assertEquals("", DeviceTestScoring.simplifiedLeak("駅はどこですか？会計をお願いします。"));
    }

    @Test
    public void politeEndings() {
        assertTrue(DeviceTestScoring.isPolite("お会計をお願いします。"));
        assertTrue(DeviceTestScoring.isPolite("これはいくらですか？"));
        assertFalse(DeviceTestScoring.isPolite("これはいくら？"));
    }

    @Test
    public void timingsPercentiles() {
        Timings.clearForTest();
        for (long i = 1; i <= 100; i++) Timings.record("ocr", i);
        assertTrue(Timings.summary().contains("t_ocr=100/50/95ms"));
    }

    @Test
    public void chineseNumbersAndAfternoonTimesCount() {
        assertTrue(DeviceTestScoring.missingFacts("3;2;饭后", "请一日三次，饭后服用两片。").isEmpty());
        assertTrue(DeviceTestScoring.missingFacts("18", "今日下午6点打烊。").isEmpty());
        assertTrue(DeviceTestScoring.missingFacts("30", "打烊前三十分钟").isEmpty());
        assertEquals(Collections.singletonList("3"), DeviceTestScoring.missingFacts("3", "请一日两次"));
        assertEquals("一些", DeviceTestScoring.numbersAsDigits("一些"));
    }
}
