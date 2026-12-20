package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class LoudnessGateTest {
    private static short[] frame(Random r, double level) {
        short[] f = new short[512];
        for (int i = 0; i < f.length; i++) f[i] = (short) Math.max(-32768, Math.min(32767, r.nextGaussian() * level));
        return f;
    }

    @Test
    public void quietRoomChangesNothing() {
        LoudnessGate g = new LoudnessGate(125);
        Random r = new Random(1);
        for (int i = 0; i < 100; i++) assertFalse(g.accept(frame(r, 30), false));
        assertTrue(g.accept(frame(r, 3000), true));
    }

    /** Crowd at level 1000 that the detector calls speech; the announcer at 3000 with pauses. */
    @Test
    public void pausesInACrowdCountAsSilence() {
        LoudnessGate g = new LoudnessGate(125);
        Random r = new Random(2);
        int crowdAccepted = 0, voiceAccepted = 0;
        for (int round = 0; round < 5; round++) {
            for (int i = 0; i < 40; i++) if (g.accept(frame(r, 1000), true)) crowdAccepted++;   // pause: crowd only
            for (int i = 0; i < 60; i++) if (g.accept(frame(r, 3200), true)) voiceAccepted++;   // sentence
        }
        assertTrue("crowd frames let through: " + crowdAccepted, crowdAccepted < 15);
        assertTrue("voice frames let through: " + voiceAccepted, voiceAccepted > 280);
    }

    @Test
    public void detectorSilenceIsAlwaysSilence() {
        LoudnessGate g = new LoudnessGate(125);
        assertFalse(g.accept(frame(new Random(3), 5000), false));
        assertEquals(0f, LoudnessGate.rms(new short[0]), 0f);
    }
}
