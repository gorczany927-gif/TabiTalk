package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NoiseMixerTest {
    private static float[] tone(int n, double f, int sr) {
        float[] x = new float[n];
        for (int i = 0; i < n; i++) x[i] = (float) (0.3 * Math.sin(2 * Math.PI * f * i / sr));
        return x;
    }

    @Test
    public void noiseLevelMatchesRequestedSnr() {
        int sr = 16000;
        float[] speech = tone(sr * 2, 440, sr);
        float[][] talkers = {tone(sr, 180, sr), tone(sr + 77, 260, sr)};
        float[] mixed = NoiseMixer.busyPlace(speech, talkers, sr, 6, 0, 1);
        assertEquals(speech.length + sr, mixed.length);
        // first half second is noise only
        float[] lead = java.util.Arrays.copyOfRange(mixed, 0, sr / 2);
        double snr = 20 * Math.log10(NoiseMixer.rms(speech) / NoiseMixer.rms(lead));
        assertEquals(6.0, snr, 1.5);
    }

    @Test
    public void echoKeepsLengthAndAddsEnergy() {
        int sr = 16000;
        float[] x = new float[sr];
        x[100] = 1f;
        float[] y = NoiseMixer.reverb(x, sr, 0.5);
        assertEquals(x.length, y.length);
        assertTrue(NoiseMixer.rms(y) > NoiseMixer.rms(x));
        assertTrue(y[100 + 23 * 16] > 0.4f);
    }

    @Test
    public void neverClips() {
        int sr = 16000;
        float[] speech = tone(sr, 300, sr);
        for (int i = 0; i < speech.length; i++) speech[i] *= 3;
        float[] mixed = NoiseMixer.busyPlace(speech, new float[][]{tone(500, 200, sr)}, sr, 0, 0.5, 2);
        for (float v : mixed) assertTrue(Math.abs(v) <= 0.981f);
    }
}
