import nie.translator.rtranslator.tabitalk.*;

import javax.sound.sampled.*;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

/**
 * One 对话 turn on a computer: the same capture settings as ConversationActivity (Silero VAD, VadSegmenter with
 * 500 ms pre-roll, 1.2 s end pause, 120 ms minimum speech, 25 s limit, stop after 8 s without speech), over
 * recorded turns. Writes the piece each turn would send to the recogniser.
 * usage: ConvSim silero_vad.onnx turnDir outDir
 */
public class ConvSim {
    public static void main(String[] a) throws Exception {
        ListenSim.Silero vad = new ListenSim.Silero(a[0]);
        Path dir = Paths.get(a[1]), out = Paths.get(a[2]);
        Files.createDirectories(out);
        int R = 16000, F = 512;
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out.resolve("pieces.tsv")))) {
            List<Path> wavs = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.wav")) { for (Path p : ds) wavs.add(p); }
            Collections.sort(wavs);
            for (Path p : wavs) {
                short[] pcm = ListenSim.readWav(p);
                vad.reset();
                VadSegmenter seg = new VadSegmenter(R, F);
                seg.endSilenceMs = 1200; seg.preRollMs = 500; seg.minSpeechMs = 120; seg.maxSegmentMs = 25000;
                float[] result = null;
                int frames = 0;
                for (int off = 0; off + F <= pcm.length; off += F) {
                    short[] f = Arrays.copyOfRange(pcm, off, off + F);
                    result = seg.offer(f, vad.isSpeech(f));
                    frames++;
                    if (result != null) break;
                    if (!seg.isInSpeech() && frames * F > 8 * R) break;
                }
                if (result == null) result = seg.flush();
                String name = p.getFileName().toString().replace(".wav", "");
                if (result == null) { w.println(name + "\t-"); continue; }
                Path f = out.resolve(name + ".f32");
                ByteBuffer bb = ByteBuffer.allocate(result.length * 4).order(ByteOrder.LITTLE_ENDIAN);
                for (float v : result) bb.putFloat(v);
                Files.write(f, bb.array());
                w.println(name + "\t" + f.getFileName());
            }
        }
    }
}
