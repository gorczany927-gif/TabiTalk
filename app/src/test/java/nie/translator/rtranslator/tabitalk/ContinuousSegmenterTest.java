package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class ContinuousSegmenterTest {
    private static final int FRAME = 512;   // 32 ms at 16 kHz

    private static List<float[]> feed(ContinuousSegmenter s, int frames, boolean voice, short amp) {
        List<float[]> out = new ArrayList<>();
        short[] f = new short[FRAME];
        java.util.Arrays.fill(f, amp);
        for (int i = 0; i < frames; i++) {
            float[] p = s.offer(f, voice);
            if (p != null) out.add(p);
        }
        return out;
    }

    @Test
    public void keepsTheSoundBetweenSentences() {
        ContinuousSegmenter s = new ContinuousSegmenter(16000, FRAME);
        List<float[]> out = new ArrayList<>();
        out.addAll(feed(s, 100, true, (short) 3000));    // 3.2 s sentence
        out.addAll(feed(s, 6, false, (short) 200));      // 0.19 s: too short to be a pause, kept inside
        out.addAll(feed(s, 40, true, (short) 3000));
        out.addAll(feed(s, 15, false, (short) 200));     // 0.48 s pause: cut in its middle
        assertEquals(1, out.size());
        int expected = (100 + 6 + 40 + 11 - 11 / 2) * FRAME;   // the cut comes once the pause reaches 350 ms (11 frames)
        assertEquals(expected, out.get(0).length);
    }

    @Test
    public void silenceAloneProducesNothing() {
        ContinuousSegmenter s = new ContinuousSegmenter(16000, FRAME);
        assertTrue(feed(s, 1000, false, (short) 100).isEmpty());
        assertNull(s.flush());
    }

    @Test
    public void longSpeechIsCutBeforeTheModelLimit() {
        ContinuousSegmenter s = new ContinuousSegmenter(16000, FRAME);
        List<float[]> out = feed(s, 1000, true, (short) 3000);   // 32 s without a pause
        assertEquals(1, out.size());
        assertTrue(out.get(0).length <= 16000 * 28);
        assertNotNull(s.flush());
    }

    @Test
    public void crowdOnlyPiecesAreLeftOut() {
        ContinuousSegmenter s = new ContinuousSegmenter(16000, FRAME);
        List<float[]> out = new ArrayList<>();
        short[] f = new short[FRAME];
        for (int i = 0; i < 100; i++) { float[] p = s.offer(f, true, false); if (p != null) out.add(p); }
        for (int i = 0; i < 15; i++) { float[] p = s.offer(f, false, false); if (p != null) out.add(p); }
        assertTrue(out.isEmpty());
    }
}
