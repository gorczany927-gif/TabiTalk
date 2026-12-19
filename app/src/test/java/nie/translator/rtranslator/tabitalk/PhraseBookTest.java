package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PhraseBookTest {
    @Test
    public void eightGroupsAboutSixtyPhrases() {
        assertEquals(8, PhraseBook.GROUPS.length);
        int n = PhraseBook.count();
        assertTrue("count=" + n, n >= 55 && n <= 70);
    }

    @Test
    public void kanaHasNoKanji() {
        for (PhraseBook.Group g : PhraseBook.GROUPS) {
            for (PhraseBook.Phrase p : g.phrases) {
                assertTrue(!p.chinese.isEmpty() && !p.japanese.isEmpty());
                for (int i = 0; i < p.kana.length(); i++) {
                    char c = p.kana.charAt(i);
                    boolean kanji = Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS;
                    assertTrue(p.kana + " has kanji " + c, !kanji);
                }
            }
        }
    }
}
