import ai.onnxruntime.*;
import nie.translator.rtranslator.tabitalk.*;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * Runs the 收听 (listen mode) chain over recorded scenes on a computer, with the same Silero VAD model the
 * phone uses (through ONNX Runtime), and writes out the speech pieces it would send to the recogniser.
 * usage: ListenSim silero_vad.onnx sceneDir outDir old|new
 */
public class ListenSim {
    static final int SR = 16000, FRAME = 512;

    /** Silero v5 with the official 64-sample context and android-vad-like smoothing (NORMAL: p > 0.5). */
    static final class Silero implements ListenPipeline.Vad {
        final OrtEnvironment env = OrtEnvironment.getEnvironment();
        final OrtSession s;
        float[][][] state = new float[2][1][128];
        float[] ctx = new float[64];
        int speechRun, silenceRun; boolean speaking;
        Silero(String model) throws OrtException { s = env.createSession(model, new OrtSession.SessionOptions()); }
        void reset() { state = new float[2][1][128]; ctx = new float[64]; speechRun = silenceRun = 0; speaking = false; }
        public boolean isSpeech(short[] frame) {
            try {
                float[] in = new float[64 + frame.length];
                System.arraycopy(ctx, 0, in, 0, 64);
                for (int i = 0; i < frame.length; i++) in[64 + i] = frame[i] / 32768f;
                System.arraycopy(in, in.length - 64, ctx, 0, 64);
                Map<String, OnnxTensor> m = new HashMap<>();
                m.put("input", OnnxTensor.createTensor(env, new float[][]{in}));
                m.put("state", OnnxTensor.createTensor(env, state));
                m.put("sr", OnnxTensor.createTensor(env, new long[]{SR}[0]));
                try (OrtSession.Result r = s.run(m)) {
                    float p = ((float[][]) r.get(0).getValue())[0][0];
                    state = (float[][][]) r.get(1).getValue();
                    boolean v = p > 0.5f;
                    if (v) { speechRun++; silenceRun = 0; if (speechRun >= 2) speaking = true; }
                    else { silenceRun++; speechRun = 0; if (silenceRun >= 10) speaking = false; }
                    return speaking;
                } finally { for (OnnxTensor t : m.values()) t.close(); }
            } catch (OrtException e) { throw new RuntimeException(e); }
        }
    }

    public static void main(String[] a) throws Exception {
        String model = a[0]; Path dir = Paths.get(a[1]), out = Paths.get(a[2]); boolean old = a[3].equals("old"); boolean cont = a[3].equals("cont");
        Files.createDirectories(out);
        List<Path> scenes = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.wav")) { for (Path p : ds) scenes.add(p); }
        Collections.sort(scenes);
        for (Path wav : scenes) {
            String name = wav.getFileName().toString().replace(".wav", "");
            short[] pcm = readWav(wav);
            Silero vad = new Silero(model);
            ListenPipeline pipe = new ListenPipeline(SR, FRAME);
            pipe.keepEverything = cont;
            pipe.continuous.pauseMs = Integer.getInteger("pauseMs", pipe.continuous.pauseMs);
            pipe.continuous.maxPieceMs = Integer.getInteger("cmaxMs", pipe.continuous.maxPieceMs);
            pipe.continuous.minPieceMs = Integer.getInteger("cminMs", pipe.continuous.minPieceMs);
            pipe.continuous.cutSearchMs = Integer.getInteger("searchMs", pipe.continuous.cutSearchMs);
            pipe.segmenter.maxSegmentMs = Integer.getInteger("maxMs", pipe.segmenter.maxSegmentMs);
            pipe.segmenter.endSilenceMs = Integer.getInteger("endMs", pipe.segmenter.endSilenceMs);
            if (System.getProperty("factor") != null) pipe.gate.factor = Double.parseDouble(System.getProperty("factor"));
            if (System.getProperty("maxGain") != null) pipe.gain.maxGain = Float.parseFloat(System.getProperty("maxGain"));
            LoudnessGate oldGate = new LoudnessGate(Math.max(8, 4 * SR / FRAME));   // v1.0.1..v1.0.10 behaviour
            VadSegmenter oldSeg = new VadSegmenter(SR, FRAME);
            List<float[]> pieces = new ArrayList<>(); List<Double> starts = new ArrayList<>(), spans = new ArrayList<>();
            long prevEnd = 0;   // continuous mode: pieces follow each other (silence inside them is trimmed)
            double levelSum = 0; int levelN = 0;
            long samplesIn = 0;
            for (int off = 0; off + FRAME <= pcm.length; off += FRAME) {
                short[] f = Arrays.copyOfRange(pcm, off, off + FRAME);
                samplesIn += FRAME;
                float[] piece;
                float level;
                if (old) {
                    double sum = 0; for (short s : f) sum += (double) s * s;
                    level = Math.min(1f, (float) Math.sqrt(sum / FRAME) / 32768f * 6f);
                    piece = oldSeg.offer(f, oldGate.accept(f, vad.isSpeech(f)));
                } else {
                    piece = pipe.offer(f, vad);
                    level = pipe.level();
                }
                levelSum += level; levelN++;
                if (piece != null) {
                    pieces.add(piece);
                    if (!old && pipe.keepEverything) {
                        long end = pipe.lastPieceEnd();
                        starts.add(prevEnd / (double) SR); spans.add((end - prevEnd) / (double) SR); prevEnd = end;
                    } else {
                        starts.add(samplesIn / (double) SR - piece.length / (double) SR); spans.add(piece.length / (double) SR);
                    }
                }
            }
            float[] last = old ? oldSeg.flush() : pipe.flush();
            if (last != null) {
                pieces.add(last);
                if (!old && pipe.keepEverything) { starts.add(prevEnd / (double) SR); spans.add((samplesIn - prevEnd) / (double) SR); }
                else { starts.add(samplesIn / (double) SR - last.length / (double) SR); spans.add(last.length / (double) SR); }
            }
            try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out.resolve(name + ".pieces.tsv")))) {
                for (int i = 0; i < pieces.size(); i++) {
                    Path f = out.resolve(name + "_" + i + ".f32");
                    ByteBuffer bb = ByteBuffer.allocate(pieces.get(i).length * 4).order(ByteOrder.LITTLE_ENDIAN);
                    for (float v : pieces.get(i)) bb.putFloat(v);
                    Files.write(f, bb.array());
                    w.printf(Locale.ROOT, "%s\t%.2f\t%.2f%n", f.getFileName(), starts.get(i), spans.get(i));
                }
            }
            System.out.printf(Locale.ROOT, "%s %s: %d pieces, average level bar %.0f%%%n", a[3], name, pieces.size(), 100 * levelSum / levelN);
        }
    }

    static short[] readWav(Path p) throws Exception {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(p.toFile())) {
            byte[] b = in.readAllBytes();
            short[] s = new short[b.length / 2];
            ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
            return s;
        }
    }
}
