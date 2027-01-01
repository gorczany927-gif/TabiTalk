package nie.translator.rtranslator.tabitalk;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OrtEnvironment;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.*;

/**
 * The app's own translation, on a computer: Interpreter, MenuEngine, HyRunner and HyFast are the classes of the app, only the phone is missing.
 * usage: AppEval assets graph.onnx tokenizer.json out-dir new|old set.tsv...   (source \t facts \t reference \t context turns "JA:… || ZH:…")
 * The name of a set says what it is: ja…, notice…: Japanese to Chinese; zh…: Chinese to Japanese; names…: lines of a photograph; dlg_…: the last turn of a dialogue.
 * -Dunrelated=true puts other people's words in front of every single sentence (the result goes to <set>_unrelated): they must do no harm.
 * Writes out-dir/<set>.out: source \t facts \t translation \t milliseconds.
 */
public class AppEval {
    static HyRunner open(String graph, String tokenizer, int threads) throws Exception {
        HuggingFaceTokenizer hf = HuggingFaceTokenizer.newInstance(Paths.get(tokenizer));
        HyRunner.Words w = new HyRunner.Words() {
            @Override public int[] encode(String s) { long[] l = hf.encode(s, false, false).getIds(); int[] r = new int[l.length]; for (int i = 0; i < r.length; i++) r[i] = (int) l[i]; return r; }
            @Override public String decode(int[] ids) { long[] l = new long[ids.length]; for (int i = 0; i < l.length; i++) l[i] = ids[i]; return hf.decode(l).replace("<｜hy_place▁holder▁no▁2｜>", ""); }
        };
        return new HyRunner(new HyFast(OrtEnvironment.getEnvironment(), graph, threads, w.encode("<｜hy_place▁holder▁no▁2｜>")[0]), w);
    }

    static Interpreter interpreter(String assets, HyRunner r, String name) throws Exception {
        PhraseTable ja = new PhraseTable(new FileInputStream(assets + "/menu/phrases_ja_zh.tsv")), zh = new PhraseTable();
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) PhraseBook.addTo(zh, p);
        MenuDictionary menu = new MenuDictionary(new FileInputStream(assets + "/menu/ja_zh.tsv"));
        TravelGlossary.extraJaZh = menu::entriesIn;
        TravelGlossary.modelKnowsPlainWords = name.equals("new");
        return new Interpreter(new Interpreter.Model() {
            @Override public String run(Ask a, HyRunner.Partial p) throws InterruptedException { if (BARE) a.noHints = true; try { return r.translate(a, p); } catch (InterruptedException e) { throw e; } catch (Exception e) { throw new RuntimeException(e); } }
            @Override public void runAll(List<Ask> a, HyRunner.Each e) throws InterruptedException { if (BARE) for (Ask x : a) x.noHints = true; try { r.translateAll(a, e); } catch (InterruptedException x) { throw x; } catch (Exception x) { throw new RuntimeException(x); } }
            @Override public String name() { return name; }
        }, ja, zh, menu, null);
    }

    /** -Dbare=true: no word hints at all, to see which ones the model needs (ci/blind8/words/keep.py). */
    private static final boolean BARE = Boolean.getBoolean("bare");

    private static final String[][] UNRELATED = {
        {"请给我两个人的座位。", "二人の席をお願いします。"}, {"这个可以免税吗？", "これは免税になりますか？"}, {"现在在下雨，请小心脚下。", "雨が降っていますので、足元にご注意ください。"},
        {"我们的末班车是23点40分。", "終電は23時40分です。"}, {"这道菜里有花生吗？", "この料理にピーナッツは入っていますか？"}, {"行李可以寄存到晚上8点。", "お荷物は夜8時までお預かりできます。"},
    };

    /** What AppTranslator is for the photo screen. */
    private static final class Lines implements TranslationBatch.Many, MenuEngine.Sure {
        final Interpreter it;
        Lines(Interpreter it) { this.it = it; }
        @Override public String translate(String t, String x, String y) throws InterruptedException { return it.translate(t, x, y, null, null); }
        @Override public void translateAll(List<String> t, String x, String y, TranslationBatch.Found e) throws InterruptedException { it.translateAll(t, x, y, e::found); }
        @Override public float sureOf(String t) { return it.sureOf(t); }
    }

    /** The conversation of Speed as the app holds it: the beginning is read while the person speaks, earlier turns go along. */
    static void talk(String graph, String tokenizer, String assets, String[][] talk, List<String> menu) throws Exception {
        HyRunner r = open(graph, tokenizer, 4);
        long first = 0, all = 0, ahead = 0;
        for (int round = 0; round < 3; round++) {
            Interpreter it = interpreter(assets, r, "new");        // nothing remembered
            Turns turns = new Turns(() -> 0);
            first = all = ahead = 0;
            for (String[] t : talk) {
                boolean zh = t[0].equals("zh");
                String from = zh ? "zho" : "jpn", to = zh ? "jpn" : "zho";
                long t0 = System.nanoTime();
                r.warm(Interpreter.ahead(from, to, turns));
                long t1 = System.nanoTime();
                long[] seen = {0};
                String out = it.translate(t[1], from, to, turns, x -> { if (seen[0] == 0) seen[0] = System.nanoTime(); return true; });
                long t2 = System.nanoTime();
                ahead += t1 - t0; first += (seen[0] == 0 ? t2 : seen[0]) - t1; all += t2 - t1;
                if (round == 2) System.out.println("   " + t[1] + " → " + out);
                if (zh) it.translate(out, "jpn", "zho", null, null);
                turns.add(zh ? t[1] : out, zh ? out : t[1]);
            }
        }
        Interpreter it = interpreter(assets, r, "new");
        MenuEngine engine = new MenuEngine(new MenuDictionary(new FileInputStream(assets + "/menu/ja_zh.tsv")), new Lines(it));
        long t0 = System.nanoTime();
        engine.translateAll(menu, "jpn", "zho", (i, x) -> true);
        long n = talk.length * 1_000_000L;
        System.out.printf("now: first word after %d ms, sentence after %d ms, done while the person speaks %d ms; %d lines of photographs %.1f s (%d by the model)%n", first / n, all / n, ahead / n, menu.size(), (System.nanoTime() - t0) / 1e9, engine.modelCalls());
        r.close();
    }

    public static void main(String[] a) throws Exception {
        HyRunner r = open(a[1], a[2], Integer.getInteger("threads", 4));
        Interpreter it = interpreter(a[0], r, a[4]);
        MenuDictionary menu = new MenuDictionary(new FileInputStream(a[0] + "/menu/ja_zh.tsv"));
        boolean together = !Boolean.getBoolean("single"), unrelated = Boolean.getBoolean("unrelated");
        for (String f : Arrays.copyOfRange(a, 5, a.length)) {
            String set = Paths.get(f).getFileName().toString().replace(".tsv", "");
            List<String[]> rows = new ArrayList<>();
            for (String l : Files.readAllLines(Paths.get(f), StandardCharsets.UTF_8)) if (!l.isEmpty() && !l.startsWith("#")) rows.add(l.split("\t", -1));
            boolean zh = set.startsWith("zh") || set.startsWith("dlg_zh") || set.contains("zh_ja"), names = set.startsWith("names");
            String from = zh ? "zho" : "jpn", to = zh ? "jpn" : "zho";
            String[] out = new String[rows.size()];
            long[] ms = new long[out.length];
            long t0 = System.nanoTime();
            if (names) {
                List<String> texts = new ArrayList<>();
                for (String[] x : rows) texts.add(x[0]);
                new MenuEngine(menu, new Lines(it)).translateAll(texts, from, to, (i, t) -> { out[i] = t; ms[i] = (System.nanoTime() - t0) / 1_000_000; return true; });
            } else if (set.startsWith("dlg")) {
                for (int i = 0; i < out.length; i++) {
                    String[] x = rows.get(i);
                    Turns turns = new Turns(() -> 0);
                    for (String t : x[3].split("\\|\\|")) {       // the app has translated the earlier turns itself
                        t = t.trim();
                        boolean z = t.startsWith("ZH:");
                        String said = t.substring(3), other = it.translate(said, z ? "zho" : "jpn", z ? "jpn" : "zho", turns, null);
                        turns.add(z ? said : other, z ? other : said);
                    }
                    long s = System.nanoTime();
                    out[i] = it.translate(x[0], from, to, turns, null);
                    ms[i] = (System.nanoTime() - s) / 1_000_000;
                }
            } else if (unrelated) {
                for (int i = 0; i < out.length; i++) {
                    Turns turns = new Turns(() -> 0);
                    turns.add(UNRELATED[i % UNRELATED.length][0], UNRELATED[i % UNRELATED.length][1]);
                    turns.add(UNRELATED[(i + 1) % UNRELATED.length][0], UNRELATED[(i + 1) % UNRELATED.length][1]);
                    long s = System.nanoTime();
                    out[i] = it.translate(rows.get(i)[0], from, to, turns, null);
                    ms[i] = (System.nanoTime() - s) / 1_000_000;
                }
            } else if (together) {
                List<String> texts = new ArrayList<>();
                for (String[] x : rows) texts.add(x[0]);
                it.translateAll(texts, from, to, (i, t) -> { out[i] = t; ms[i] = (System.nanoTime() - t0) / 1_000_000; return true; });
            } else {
                for (int i = 0; i < out.length; i++) { long s = System.nanoTime(); out[i] = it.translate(rows.get(i)[0], from, to, null, null); ms[i] = (System.nanoTime() - s) / 1_000_000; }
            }
            try (PrintWriter w = new PrintWriter(a[3] + "/" + set + (unrelated ? "_unrelated" : "") + ".out", "UTF-8")) {
                for (int i = 0; i < out.length; i++) w.println(rows.get(i)[0] + "\t" + (rows.get(i).length > 1 ? rows.get(i)[1] : "") + "\t" + String.valueOf(out[i]).replace("\n", " ") + "\t" + ms[i]);
            }
            System.out.println(set + ": " + out.length + " texts in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        }
        r.close();
    }
}
