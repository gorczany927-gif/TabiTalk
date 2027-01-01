package nie.translator.rtranslator.tabitalk;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OrtEnvironment;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.*;

/**
 * How long one waits, before (v1.0.59: a sentence at a time, one warm cache) and now, in the same order of work: a conversation in which
 * the speakers take turns and every Chinese sentence is looked back at, then 64 lines of menus, labels and signs not used for tuning.
 * "before" runs in a folder with the files of v1.0.59.
 * Written against what both versions have; "now" goes through AppEval, which only the new version can compile.
 * usage: Speed graph.onnx tokenizer.json before | Speed … now assets
 */
public class Speed {
    static final String[][] TALK = {
        {"zh", "请问，去清水寺要坐哪一路公交车？"}, {"ja", "清水寺なら206番のバスに乗って、五条坂で降りてください。"}, {"zh", "大概要多长时间？"}, {"ja", "道が混んでいなければ15分くらいです。"},
        {"zh", "那我坐下一趟。"}, {"ja", "次のバスは8分後に来ます。"}, {"zh", "可以用交通卡吗？"}, {"ja", "はい、ICカードもそのまま使えますよ。"}};

    public static void main(String[] a) throws Exception {
        List<String> menu = new ArrayList<>();
        for (String l : Files.readAllLines(Paths.get("ci/blind8/sets/names_h.tsv"), StandardCharsets.UTF_8)) if (menu.size() < 64 && !l.startsWith("#") && !l.isEmpty()) menu.add(l.split("\t")[0]);
        HuggingFaceTokenizer hf = HuggingFaceTokenizer.newInstance(Paths.get(a[1]));
        java.util.function.Function<String, int[]> ids = s -> { long[] l = hf.encode(s, false, false).getIds(); int[] r = new int[l.length]; for (int i = 0; i < r.length; i++) r[i] = (int) l[i]; return r; };
        TravelGlossary.modelKnowsPlainWords = true;
        if (a[2].equals("before")) {
            HyFast m = new HyFast(OrtEnvironment.getEnvironment(), a[0], 4, ids.apply("<｜hy_place▁holder▁no▁2｜>")[0]);
            TravelGlossary.extraJaZh = new MenuDictionary(new java.io.FileInputStream("app/src/main/assets/menu/ja_zh.tsv"))::entriesIn;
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
            MenuDictionary d = new MenuDictionary(new java.io.FileInputStream("app/src/main/assets/menu/ja_zh.tsv"));
            MenuEngine engine = new MenuEngine(d, (t, x, y) -> { try { return hf.decode(Arrays.stream(m.generate(ids.apply(prompt(t, false)), 128, null)).asLongStream().toArray()); } catch (Exception e) { throw new RuntimeException(e); } });
            long t0 = System.nanoTime();
            for (String s : menu) engine.translate(s, "jpn", "zho");
            System.out.printf("before: first word after %d ms, sentence after %d ms; %d lines of photographs %.1f s (%d by the model)%n", first / TALK.length, all / TALK.length, menu.size(), (System.nanoTime() - t0) / 1e9, engine.modelCalls());
        } else AppEval.talk(a[0], a[1], a[3], TALK, menu);
    }

    private static String prompt(String s, boolean zh) {
        return "<｜hy_begin▁of▁sentence｜><｜hy_User｜>" + (zh ? TravelGlossary.buildHyUserPrompt(s, "zh", "ja", "日语", "Japanese") : TravelGlossary.buildHyUserPrompt(s, "ja", "zh", "中文", "Chinese")) + "<｜hy_Assistant｜>";
    }
}
