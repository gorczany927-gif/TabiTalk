package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

/**
 * 20 minutes of talking into 收听 (three sentences and pauses, over and over), fed 10x faster than real time,
 * with a recogniser that takes 150 ms a sentence and a translator that takes 200 ms. Nothing may be lost,
 * every sentence must come out translated, the list stays bounded and memory does not keep growing.
 */
public class ListenEnduranceTest {
    @Test(timeout = 240_000)
    public void twentyMinutes() throws Exception {
        ListenEngineTest.FakeAsr asr = new ListenEngineTest.FakeAsr(150, false);
        ListenEngine e = ListenEngineTest.engine(asr, new ListenEngineTest.FakeMt(200), true);
        e.start(1);
        Runtime rt = Runtime.getRuntime();
        long baseline = -1;
        int rounds = 20 * 60 / 9;   // the script is 9 s long
        for (int i = 0; i < rounds; i++) {
            ListenEngineTest.speakOnce(e, 10);
            if (i == 10) { System.gc(); baseline = rt.totalMemory() - rt.freeMemory(); }
        }
        e.finishInput();
        assertTrue("finished", e.awaitIdle(120_000));
        System.gc();
        long used = rt.totalMemory() - rt.freeMemory();
        assertEquals("nothing lost", 0, e.stats.lostMs.get());
        assertEquals("every sentence recognised", rounds * 3, e.stats.recognised.get());
        assertEquals("every sentence translated", rounds * 3, e.stats.translated.get());
        assertTrue("rows bounded", e.rows.size() <= e.maxRows);
        assertTrue("memory steady: " + (used >> 20) + " MB vs " + (baseline >> 20) + " MB", used < baseline + (64L << 20));
        e.shutdown();
    }
}
