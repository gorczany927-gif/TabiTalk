package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TidyTest {
    @Test public void gapsInsideChineseGo() {
        assertEquals("请于今日内吃。", Interpreter.tidy("请于今日内 吃。", "zho", true));
        assertEquals("开往 JR 京都站", Interpreter.tidy("开往 JR 京都站", "zho", true));
        assertEquals("请在这里等", Interpreter.tidy("请请在这里等", "zho", true));
    }
    @Test public void aFragmentBecomesARequest() {
        assertEquals("もう一杯同じものをお願いします。", Interpreter.tidy("もう一杯同じものを", "jpn", true));
        assertEquals("もう一杯同じものを", Interpreter.tidy("もう一杯同じものを", "jpn", false));
        assertEquals("駅はどこですか？", Interpreter.tidy("駅はどこですか？", "jpn", true));
    }
}
