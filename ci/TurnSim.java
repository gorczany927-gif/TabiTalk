import com.k2fsa.sherpa.onnx.*;
import nie.translator.rtranslator.tabitalk.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * 对话 turns with the real recognisers on a computer: how long the app waits after the last word, how often the text
 * recognised at the pause is already the final one, and what the end rule costs in lost words.
 * usage: TurnSim silero_vad.onnx asrDir turnsDir out.tsv [recogniser delay in ms] [old]
 */
public class TurnSim {
    public static void main(String[] a) throws Exception {
        ListenSim.Silero vad = new ListenSim.Silero(a[0]);
        OfflineRecognizer ja = recogniser(a[1], false), zh = recogniser(a[1], true);
        for (String[] k : new String[][]{{"share", "TurnTaker$SpeakerLevel", "SHARE"}, {"smooth", "TurnTaker$SpeakerLevel", "SMOOTH_MS"}, {"drowned", "TurnTaker", "DROWNED_MS"}}) {
            String v = System.getProperty(k[0]);
            if (v == null) continue;
            java.lang.reflect.Field f = Class.forName("nie.translator.rtranslator.tabitalk." + k[1]).getDeclaredField(k[2]);
            f.setAccessible(true);
            if (f.getType() == double.class) f.setDouble(null, Double.parseDouble(v)); else f.setInt(null, Integer.parseInt(v));
        }
        int delay = a.length > 4 ? Integer.parseInt(a[4]) : 300, R = 16000, F = 512;
        boolean old = a.length > 5;
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(Paths.get(a[3])))) {
            List<String> truth = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(Paths.get(a[2]), "truth*.tsv")) { for (Path p : ds) truth.addAll(Files.readAllLines(p)); }
            Collections.sort(truth);
            for (String l : truth) {
                String[] t = l.split("\t");
                if (!t[3].matches(System.getProperty("noise", ".*"))) continue;
                OfflineRecognizer rec = t[1].equals("ja") ? ja : zh;
                short[] pcm = ListenSim.readWav(Paths.get(a[2], t[0] + ".wav"));
                vad.reset();
                String[] early = {null, null};      // text, language done
                int[] at = {-1, 0, 0};              // voiced frames, frame when known, pauses
                TurnTaker taker = new TurnTaker(R, F, new TurnTaker.Early() {
                    @Override public void onPause(float[] piece, int voiced) { early[0] = text(rec, piece); at[0] = voiced; at[1] = -1; at[2]++; }
                    @Override public void onResume() { at[0] = -1; early[0] = null; }
                });
                float[] whole = null;
                int frame = 0;
                for (int off = 0; off + F <= pcm.length && whole == null; off += F, frame++) {
                    short[] f = Arrays.copyOfRange(pcm, off, off + F);
                    whole = taker.offer(f, vad.isSpeech(f));
                    if (at[0] >= 0 && at[1] == -1) at[1] = frame + delay / 32;
                    if (!old && at[0] >= 0 && frame == at[1]) taker.heardAtPause(at[0], early[0], t[1].equals("ja") ? "jpn" : "zho");
                }
                if (whole == null) whole = taker.segmenter.flush();
                double end = frame * F / (double) R;
                String fin = whole == null ? "" : text(rec, whole);
                w.println(String.join("\t", t[0], t[1], t[3], t[4], t[5], String.format("%.2f", end), "" + at[2], "" + (fin.equals(early[0]) ? 1 : 0), t[2], fin, early[0] == null ? "" : early[0]));
                w.flush();
            }
        }
    }

    static String text(OfflineRecognizer r, float[] x) {
        OfflineStream s = r.createStream();
        s.acceptWaveform(x, 16000);
        r.decode(s);
        String t = r.getResult(s).getText().trim();
        s.release();
        return t;
    }

    static OfflineRecognizer recogniser(String d, boolean sense) {
        OfflineModelConfig m = new OfflineModelConfig();
        m.setNumThreads(2);
        if (sense) {
            OfflineSenseVoiceModelConfig v = new OfflineSenseVoiceModelConfig();
            v.setModel(d + "/sensevoice-model.int8.onnx");
            v.setLanguage("zh");
            v.setUseInverseTextNormalization(true);
            m.setSenseVoice(v);
            m.setTokens(d + "/sensevoice-tokens.txt");
        } else {
            OfflineTransducerModelConfig t = new OfflineTransducerModelConfig();
            t.setEncoder(d + "/reazon-encoder-epoch-99-avg-1.int8.onnx");
            t.setDecoder(d + "/reazon-decoder-epoch-99-avg-1.int8.onnx");
            t.setJoiner(d + "/reazon-joiner-epoch-99-avg-1.int8.onnx");
            m.setTransducer(t);
            m.setTokens(d + "/reazon-tokens.txt");
        }
        OfflineRecognizerConfig c = new OfflineRecognizerConfig();
        c.setFeatConfig(new FeatureConfig());
        c.setModelConfig(m);
        c.setDecodingMethod("greedy_search");
        return new OfflineRecognizer(null, c);
    }
}
