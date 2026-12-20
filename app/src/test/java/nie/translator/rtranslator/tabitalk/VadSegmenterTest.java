package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VadSegmenterTest {
    private static final int FRAME = 512;   // 32 ms at 16 kHz

    private static short[] frame(short v) {
        short[] f = new short[FRAME];
        java.util.Arrays.fill(f, v);
        return f;
    }

    /** Feeds n frames; returns the pieces that came out. */
    private static java.util.List<float[]> feed(VadSegmenter s, int n, boolean speech, short value) {
        java.util.List<float[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            float[] p = s.offer(frame(value), speech);
            if (p != null) out.add(p);
        }
        return out;
    }

    @Test
    public void sentenceEndsAfterSilenceAndKeepsPreRoll() {
        VadSegmenter s = new VadSegmenter(16000, FRAME);
        assertTrue(feed(s, 20, false, (short) 1).isEmpty());          // background
        assertTrue(feed(s, 40, true, (short) 1000).isEmpty());        // ~1.3 s of speech
        java.util.List<float[]> out = feed(s, 30, false, (short) 1);  // silence
        assertEquals(1, out.size());
        float[] piece = out.get(0);
        // pre-roll (~9 frames) + 40 speech frames + ~19 silence frames that ended it
        int frames = piece.length / FRAME;
        assertTrue("frames=" + frames, frames >= 40 + 9 && frames <= 40 + 9 + 20);
        assertEquals(1 / 32768f, piece[0], 1e-6);                     // starts with pre-roll audio
    }

    @Test
    public void longSpeechIsCutAndContinues() {
        VadSegmenter s = new VadSegmenter(16000, FRAME);
        s.maxSegmentMs = 2000;   // 63 frames
        java.util.List<float[]> out = feed(s, 150, true, (short) 500);
        assertEquals(2, out.size());
        out.addAll(feed(s, 25, false, (short) 0));
        assertEquals(3, out.size());                                  // the rest after the speaker stops
    }

    @Test
    public void shortNoiseIsDropped() {
        VadSegmenter s = new VadSegmenter(16000, FRAME);
        feed(s, 3, true, (short) 3000);                               // ~100 ms click
        assertTrue(feed(s, 30, false, (short) 0).isEmpty());
        assertNull(s.flush());
    }

    @Test
    public void flushReturnsSpeechInProgress() {
        VadSegmenter s = new VadSegmenter(16000, FRAME);
        feed(s, 20, true, (short) 800);
        assertNotNull(s.flush());
        assertNull(s.flush());
    }

    @Test
    public void longSpeechIsCutAtTheQuietestMoment() {
        VadSegmenter s = new VadSegmenter(16000, FRAME);
        s.maxSegmentMs = 2000;   // 63 frames
        java.util.List<float[]> out = new java.util.ArrayList<>();
        out.addAll(feed(s, 50, true, (short) 4000));
        out.addAll(feed(s, 1, true, (short) 300));     // a breath, still "speech" for the detector
        out.addAll(feed(s, 20, true, (short) 4000));
        assertEquals(1, out.size());
        assertEquals(51 * FRAME, out.get(0).length);    // cut right after the breath, not mid-word
    }
}
