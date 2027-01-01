package nie.translator.rtranslator.tabitalk;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OrtEnvironment;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.*;

/**
 * How long one waits, before (v1.0.59: a sentence at a time, one warm cache) and now, in the same order of work: a conversation in which
 * the speakers take turns and every Chinese sentence is looked back at, then 32 lines of a menu.
 * Written against what both versions have; "now" goes through AppEval, which only the new version can compile.
 * usage: Speed graph.onnx tokenizer.json before | Speed … now assets
 */
public class Speed {
    static final String[][] TALK = {
        {"zh", "请问，去清水寺要坐哪一路公交车？"}, {"ja", "清水寺なら206番のバスに乗って、五条坂で降りてください。"}, {"zh", "大概要多长时间？"}, {"ja", "道が混んでいなければ15分くらいです。"},
        {"zh", "那我坐下一趟。"}, {"ja", "次のバスは8分後に来ます。"}, {"zh", "可以用交通卡吗？"}, {"ja", "はい、ICカードもそのまま使えますよ。"}};

    public static void main(String[] a) throws Exception {
        List<String> menu = new ArrayList<>();
        for (String l : Files.readAllLines(Paths.get("ci/blind8/sets/names_t.tsv"), StandardCharsets.UTF_8)) if (menu.size() < 32 && !l.startsWith("#") && !l.isEmpty()) menu.add(l.split("\t")[0]);
        HuggingFaceTokenizer hf = HuggingFaceTokenizer.newInstance(Paths.get(a[1]));
        java.util.function.Function<String, int[]> ids = s -> { long[] l = hf.encode(s, false, false).getIds(); int[] r = new int[l.length]; for (int i = 0; i < r.length; i++) r[i] = (int) l[i]; return r; };
        TravelGlossary.modelKnowsPlainWords = true;
        if (a[2].equals("before")) {
            HyFast m = new HyFast(OrtEnvironment.getEnvironment(), a[0], 4, ids.apply("<｜hy_place▁holder▁no▁2｜>")[0]);
            long first = 0, all = 0;
            for (int round = 0; round < 3; round++) {
                first = all = 0;
                for (String[] t : TALK) {
                    boolean zh = t[0].equals("zh");
                    int[] out = m.generate(ids.apply(prompt(t[1], zh)), 128, null);
                    first += m.firstMs; all += m.totalMs;
                    if (zh) m.generate(ids.apply(prompt(hf.decode(Arrays.stream(out).asLongStream().toArray()), false)), 128, null);
                }
            }
            long t0 = System.nanoTime();
            for (String s : menu) m.generate(ids.apply(prompt(s, false)), 128, null);
            System.out.printf("before: first word after %d ms, sentence after %d ms; %d menu lines %.1f s%n", first / TALK.length, all / TALK.length, menu.size(), (System.nanoTime() - t0) / 1e9);
        } else AppEval.talk(a[0], a[1], a[3], TALK, menu);
    }

    private static String prompt(String s, boolean zh) {
        return "<｜hy_begin▁of▁sentence｜><｜hy_User｜>" + (zh ? TravelGlossary.buildHyUserPrompt(s, "zh", "ja", "日语", "Japanese") : TravelGlossary.buildHyUserPrompt(s, "ja", "zh", "中文", "Chinese")) + "<｜hy_Assistant｜>";
    }
}
