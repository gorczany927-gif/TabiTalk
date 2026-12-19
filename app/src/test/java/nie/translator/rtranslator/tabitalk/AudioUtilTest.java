package nie.translator.rtranslator.tabitalk;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AudioUtilTest {
    @Test
    public void resampleKeepsDurationAndShape() {
        float[] in = new float[44100];
        for (int i = 0; i < in.length; i++) in[i] = (float) Math.sin(2 * Math.PI * 440 * i / 44100.0);
        float[] out = AudioUtil.resample(in, 44100, 16000);
        assertEquals(16000, out.length);
        assertEquals(Math.sin(2 * Math.PI * 440 * 100 / 16000.0), out[100], 0.02);
    }

    private static byte[] wav(short[] samples, int rate, int channels) {
        ByteBuffer b = ByteBuffer.allocate(44 + samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(36 + samples.length * 2).put("WAVE".getBytes());
        b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) channels).putInt(rate)
                .putInt(rate * channels * 2).putShort((short) (channels * 2)).putShort((short) 16);
        b.put("data".getBytes()).putInt(samples.length * 2);
        for (short s : samples) b.putShort(s);
        return b.array();
    }

    @Test
    public void decodesMonoAndStereoWav() throws Exception {
        AudioUtil.Wav mono = AudioUtil.decodeWav(wav(new short[]{0, 16384, -16384}, 22050, 1));
        assertEquals(22050, mono.sampleRate);
        assertEquals(3, mono.samples.length);
        assertEquals(0.5f, mono.samples[1], 1e-4);
        AudioUtil.Wav stereo = AudioUtil.decodeWav(wav(new short[]{16384, 0, -32768, -32768}, 16000, 2));
        assertEquals(2, stereo.samples.length);
        assertEquals(0.25f, stereo.samples[0], 1e-4);
        assertEquals(-1f, stereo.samples[1], 1e-4);
    }

    @Test
    public void similarityIgnoresPunctuation() {
        assertEquals(1.0, AudioUtil.similarity("すみません、駅はどこですか？", "すみません駅はどこですか"), 1e-9);
        assertTrue(AudioUtil.similarity("请问最近的地铁站在哪里？", "请问最近的地铁站在哪里") > 0.99);
        assertTrue(AudioUtil.similarity("请问最近的地铁站在哪里", "请问最近的地铁在哪") > 0.7);
        assertEquals(0.0, AudioUtil.similarity("お会計", ""), 1e-9);
    }
}
