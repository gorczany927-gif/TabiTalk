import nie.translator.rtranslator.tabitalk.*;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary;

import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/**
 * Reproduces what the app sends to the translation model, without Android: for each test line either the
 * fixed translation the app would use (sentence table, phrase book, menu dictionary — as AppTranslator does)
 * or the exact HY-MT prompt (TravelGlossary.buildHyUserPrompt). ci/bench3/score_mt.py runs the model.
 * usage: java MtPlan <assets dir> <test.tsv> <ja|zh>
 * output: source \t facts \t FIXED|PROMPT \t text (newlines as \n)
 */
public class MtPlan {
    public static void main(String[] a) throws Exception {
        String assets = a[0];
        TravelGlossary.modelKnowsPlainWords = Boolean.getBoolean("mt3");   // the model being tested
        boolean fromZh = a[2].equals("zh");
        PhraseTable jaToZh = new PhraseTable(new FileInputStream(assets + "/menu/phrases_ja_zh.tsv"));
        PhraseTable zhToJa = new PhraseTable();
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) zhToJa.add(p.chinese, p.japanese);
        MenuDictionary menu = new MenuDictionary(new FileInputStream(assets + "/menu/ja_zh.tsv"));
        TravelGlossary.extraJaZh = menu::entriesIn;
        for (String l : Files.readAllLines(Paths.get(a[1]), StandardCharsets.UTF_8)) {
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] t = l.split("\t");
            String src = t[0], facts = t.length > 1 ? t[1] : "";
            String fixed;
            if (fromZh) {
                fixed = zhToJa.lookup(src);
            } else {
                fixed = jaToZh.lookup(src);
                if (fixed == null) {
                    MenuDictionary.Hit h = menu.lookup(src, false);
                    if (h != null && src.trim().length() <= 20) fixed = h.chinese;
                }
            }
            String out;
            if (fixed != null) {
                out = "FIXED\t" + fixed;
            } else if (fromZh) {
                out = "PROMPT\t" + TravelGlossary.buildHyUserPrompt(src, "zh", "ja", "日语", "Japanese");
            } else {
                String withHints = TravelGlossary.buildHyUserPrompt(src, "ja", "zh", "中文", "Chinese");
                TravelGlossary.noHintsFor.add(src);     // the prompt AppTranslator retries with when a number goes missing
                String plain = TravelGlossary.buildHyUserPrompt(src, "ja", "zh", "中文", "Chinese");
                TravelGlossary.noHintsFor.remove(src);
                out = "PROMPT\t" + withHints.replace("\n", "\\n") + "\t" + plain;
            }
            System.out.println(src + "\t" + facts + "\t" + out.replace("\n", "\\n"));
        }
    }
}
