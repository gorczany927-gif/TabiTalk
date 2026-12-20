package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

public class AutoGainTest {
    private static short[] tone(double amp, int n) {
        short[] f = new short[n];
        for (int i = 0; i < n; i++) f[i] = (short) Math.round(amp * 32767 * Math.sin(i * 0.3));
        return f;
    }

    @Test
    public void raisesQuietSoundButNotPastMaximum() {
        AutoGain g = new AutoGain(30);
        short[] out = null;
        for (int i = 0; i < 200; i++) out = g.apply(tone(0.002, 512));   // about -57 dBFS
        assertEquals(g.maxGain, g.gain(), 0.5f);
        assertTrue(LoudnessGate.rms(out) > 4 * LoudnessGate.rms(tone(0.002, 512)));
    }

    @Test
    public void leavesNormalSpeechAloneAndNeverClips() {
        AutoGain g = new AutoGain(30);
        short[] loud = tone(0.9, 512);
        short[] out = null;
        for (int i = 0; i < 50; i++) out = g.apply(loud);
        assertEquals(1f, g.gain(), 0.01f);
        for (int i = 0; i < loud.length; i++) assertEquals(loud[i], out[i]);
    }

    @Test
    public void levelBarUsesDecibels() {
        assertEquals(0f, AutoGain.levelOf(new short[512]), 0f);
        float quiet = AutoGain.levelOf(tone(0.01, 512));    // about -43 dBFS: a laptop a metre away
        assertTrue("quiet sound still moves the bar: " + quiet, quiet > 0.3f);
        assertTrue(AutoGain.levelOf(tone(0.5, 512)) > 0.95f);
    }
}
