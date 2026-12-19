package nie.translator.rtranslator.tabitalk;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SelfCheckReportTest {
    @Test
    public void reportListsStepsWithTimesAndTotals() {
        SelfCheckReport r = new SelfCheckReport("旅日通 自检报告");
        r.add("日→中 1", SelfCheckReport.Status.PASS, 1234, "お会計をお願いします。 → 请结账。");
        r.add("朗读日语", SelfCheckReport.Status.FAIL, -1, "没有开始朗读");
        r.add("OCR", SelfCheckReport.Status.SKIP, -1, "");
        String text = r.toText();
        assertTrue(text.startsWith("旅日通 自检报告\n"));
        assertTrue(text.contains("✅ 日→中 1（1234 ms）：お会計をお願いします。 → 请结账。"));
        assertTrue(text.contains("❌ 朗读日语：没有开始朗读"));
        assertTrue(text.contains("⏭ OCR\n"));
        assertTrue(text.contains("通过 1，失败 1，跳过 1"));
        assertEquals(1, r.count(SelfCheckReport.Status.FAIL));
    }
}
