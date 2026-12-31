package nie.translator.rtranslator.tabitalk;

import nie.translator.rtranslator.tabitalk.ocr.*;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * The list the app shows under every photograph of a folder, scored by ci/realset2/score.py.
 * usage: PhotoList assets linesDir cache.tsv missing.tsv out.txt
 * linesDir holds what OcrDump read; cache.tsv holds the translation model's answers (prompt, tab, answer[, tab, how sure]);
 * prompts without an answer are written to missing.tsv: translate them with ci/hymt3 and run again.
 */
public class PhotoList {
    static final class Item implements PriceLayout.Item {
        Quad box; boolean vertical; String text, chinese; float sure;
        public Quad box() { return box; }
        public boolean isVertical() { return vertical; }
        public String text() { return text; }
        public float confidence() { return sure; }
    }

    static List<OcrEngine.Line> read(Path p) throws IOException {
        List<OcrEngine.Line> r = new ArrayList<>();
        boolean first = true;
        for (String s : Files.readAllLines(p)) {
            if (first) { first = false; continue; }
            String[] t = s.split("\t", -1);
            double[] x = new double[4], y = new double[4];
            for (int i = 0; i < 4; i++) { x[i] = Double.parseDouble(t[2 + 2 * i]); y[i] = Double.parseDouble(t[3 + 2 * i]); }
            r.add(new OcrEngine.Line(new Quad(x, y), t[10], Float.parseFloat(t[0]), Boolean.parseBoolean(t[1])));
        }
        return r;
    }

    public static void main(String[] a) throws Exception {
        String as = a[0] + "/";
        TravelGlossary.modelKnowsPlainWords = true;
        MenuDictionary menu = new MenuDictionary(new FileInputStream(as + "menu/ja_zh.tsv"));
        PhraseTable phrases = new PhraseTable(new FileInputStream(as + "menu/phrases_ja_zh.tsv"));
        TravelGlossary.extraJaZh = menu::entriesIn;
        Map<String, String[]> cache = new HashMap<>();
        if (Files.exists(Paths.get(a[2]))) for (String s : Files.readAllLines(Paths.get(a[2]))) {
            String[] t = s.split("\t", -1);
            if (t.length > 1) cache.put(t[0], t);
        }
        Set<String> missing = new LinkedHashSet<>();
        MenuEngine.Sure model = new MenuEngine.Sure() {
            final Map<String, Float> sure = new HashMap<>();
            @Override public float sureOf(String text) { return sure.getOrDefault(text, 1f); }
            @Override public String translate(String text, String from, String to) {
            String fixed = phrases.lookup(text);
            if (fixed != null) return fixed;
            MenuDictionary.Hit h = menu.lookup(text, false);
            if (h != null && text.trim().length() <= 20) return h.chinese;
            String p = TravelGlossary.buildHyUserPrompt(text, "ja", "zh", "中文", "Chinese").replace("\n", "\\n");
            String[] c = cache.get(p);
            if (c == null) { missing.add(p); return "<?>"; }
            if (c.length > 2 && !c[2].isEmpty()) sure.put(text, Float.parseFloat(c[2]));
            return c[1].replace("\\n", "\n");
            }
        };
        MenuEngine engine = new MenuEngine(menu, model);
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> d = Files.newDirectoryStream(Paths.get(a[1]), "*.lines")) { for (Path p : d) files.add(p); }
        Collections.sort(files);
        PrintStream out = new PrintStream(new FileOutputStream(a[4]), true, "UTF-8");
        for (Path f : files) {
            List<Item> items = new ArrayList<>();
            for (OcrLayout.Block b : OcrLayout.group(read(f))) {
                Item i = new Item();
                i.box = b.box(); i.vertical = b.vertical; i.sure = b.minConfidence(); i.text = MenuDictionary.fixReading(b.text());
                String s = i.text.trim();
                if (s.isEmpty() || s.codePointCount(0, s.length()) == 1 && !Character.isDigit(s.charAt(0)) && engine.dictionaryOnly(s) == null && i.sure < 0.995f) continue;
                if (b.needsTranslation() && i.sure < 0.72f) { String h = engine.dictionaryOnly(i.text); i.chinese = h != null ? h : "看不清"; }
                else if (!OcrLayout.needsTranslation(i.text)) i.chinese = i.text;
                else i.chinese = engine.translate(i.text, "jpn", "zho");
                items.add(i);
            }
            out.println("=== " + f.getFileName().toString().replace(".lines", "") + "  " + items.size() + " texts");
            for (PhotoRows.Row<Item> r : PhotoRows.of(items)) {
                StringBuilder sb = new StringBuilder(r.main.vertical ? "| " : "- ");
                sb.append(PriceText.isPrice(r.main.text) ? PhotoRows.price(r.main) : r.chinese(r.main.chinese));
                for (Item n : r.notes) sb.append("  [[").append(n.chinese).append("]]");
                if (!r.prices.isEmpty()) sb.append("  ==>  ").append(String.join("  ", r.prices));
                out.println(sb.append("      « ").append(r.main.text));
            }
        }
        Files.write(Paths.get(a[3]), missing);
        System.out.println("answers missing: " + missing.size());
    }
}
