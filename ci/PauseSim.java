
import nie.translator.rtranslator.tabitalk.*;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * 对话: a speaker who stops to think in the middle of a sentence (ci/pause_turns.py). Does the app take both halves as one turn?
 * Follows ConversationActivity.listen with the real TurnTaker, the real voice detector and the real recognisers.
 * usage: PauseSim silero_vad.onnx turnsDir out.tsv spokenAfterMs asr_server command...
 * spokenAfterMs: how long after the end of a turn its translation is ready and read aloud (then nothing is added any more).
 */
public class PauseSim {
    static BufferedReader in;
    static Writer to;

    static String hear(String lang, float[] x) throws IOException {
        File f = File.createTempFile("turn", ".f32");
        ByteBuffer b = ByteBuffer.allocate(4 * x.length).order(ByteOrder.LITTLE_ENDIAN);
        for (float v : x) b.putFloat(v);
        Files.write(f.toPath(), b.array());
        to.write(lang + "\t" + f + "\n");
        to.flush();
        String s = in.readLine();
        f.delete();
        return s;
    }

    public static void main(String[] a) throws Exception {
        final boolean OLD = Boolean.getBoolean("old");   // as v1.0.45: every Chinese text counted as finished, nothing joined afterwards
        final int R = 16000, F = 512, SPOKEN = Integer.parseInt(a[3]), DELAY = 300;
        ListenSim.Silero vad = new ListenSim.Silero(a[0]);
        Process p = new ProcessBuilder(Arrays.asList(a).subList(4, a.length)).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        in = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
        to = new OutputStreamWriter(p.getOutputStream(), "UTF-8");
        while (!"ready".equals(in.readLine())) { }
        int whole = 0, before = 0, n = 0;
        PrintWriter w = new PrintWriter(a[2], "UTF-8");
        for (String l : Files.readAllLines(Paths.get(a[1], "truth.tsv"))) {
            String[] t = l.split("\t");
            byte[] raw = Files.readAllBytes(Paths.get(a[1], t[0] + ".wav"));
            short[] pcm = new short[(raw.length - 44) / 2];
            ByteBuffer.wrap(raw, 44, raw.length - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            vad.reset();
            String lang = t[1], code = lang.equals("ja") ? "jpn" : "zho";
            float[] so = null;                     // the turn so far
            TurnTaker taker = null;
            int off = 0, turns = 0;
            List<String> heard = new ArrayList<>();
            while (off + F <= pcm.length) {
                boolean goingOn = so != null;
                String[] early = {null};
                int[] at = {-1, 0};
                TurnTaker.Early e = new TurnTaker.Early() {
                    @Override public void onPause(float[] piece, int voiced) { try { early[0] = hear(lang, piece); } catch (IOException x) { throw new RuntimeException(x); } at[0] = voiced; at[1] = -1; }
                    @Override public void onResume() { at[0] = -1; }
                };
                taker = goingOn ? taker.after(e) : new TurnTaker(R, F, e);
                float[] piece = null;
                boolean taken = !goingOn, over = false;
                int waited = 0;
                int spoken = OLD ? -1 : !goingOn || TurnTaker.finished(hear(lang, so), code) ? SPOKEN : Math.max(SPOKEN, TurnTaker.GOES_ON_MS);
                for (int k = 0; off + F <= pcm.length && piece == null; off += F, k++) {
                    waited = k * 32;
                    if (!taken && (waited > spoken || waited > TurnTaker.GOES_ON_MS && !taker.segmenter.isInSpeech())) { over = true; break; }
                    short[] f = Arrays.copyOfRange(pcm, off, off + F);
                    piece = taker.offer(f, vad.isSpeech(f));
                    if (at[0] >= 0 && at[1] == -1) at[1] = k + DELAY / 32;
                    if (at[0] >= 0 && k == at[1]) taker.heardAtPause(at[0], OLD && lang.equals("zh") ? early[0].replaceFirst("。$", "？") : early[0], code);
                    if (!taken && taker.goesOn()) taken = true;
                }
                if (over || !taken) { heard.add(hear(lang, so)); so = null; if (turns == 1) { } continue; }
                if (piece == null) piece = taker.segmenter.flush();
                if (piece == null) { if (so != null) heard.add(hear(lang, so)); so = null; continue; }
                if (!goingOn) turns++;
                so = goingOn ? TurnTaker.join(so, piece) : piece;
            }
            if (so != null) heard.add(hear(lang, so));
            n++;
            boolean one = heard.size() == 1 || DeviceTestScoring.cer(t[4], heard.get(0)) < 0.35;
            if (one) whole++;
            w.println(String.join("\t", t[0], lang, t[2], t[3], one ? "one" : "SPLIT", t[4], String.join(" / ", heard)));
            w.flush();
        }
        w.close();
        to.close();
        System.out.println("one turn: " + whole + "/" + n + ", split " + (n - whole) + " (read aloud after " + SPOKEN + " ms)");
        System.exit(0);
    }
}
