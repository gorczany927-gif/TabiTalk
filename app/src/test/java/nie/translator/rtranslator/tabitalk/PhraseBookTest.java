package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PhraseBookTest {
    @Test
    public void eightGroups() {
        assertEquals(8, PhraseBook.GROUPS.length);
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

    @Test
    public void everyChoiceIsFilledIn() {
        java.util.Set<String> seen = new java.util.HashSet<>(), keys = new java.util.HashSet<>();
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) {
            assertTrue("two phrases share a key: " + p.key(), keys.add(p.key()));
            org.junit.Assert.assertSame(p, PhraseBook.byKey(p.key()));
            for (int i = 0; i < (p.slot == null ? 1 : p.slot.options.length); i++) {
                assertTrue(p.chinese(i), seen.add(p.chinese(i)));
                org.junit.Assert.assertFalse((p.chinese(i) + p.japanese(i) + p.kana(i)).contains("_"));
            }
        }
        assertTrue(PhraseBook.count() >= 150);
    }

    @Test
    public void searchFindsWhatPeopleType() {
        String[][] want = {{"厕所", "洗手间在哪里？"}, {"退税", "可以免税吗？"}, {"头痛", "我头疼"}, {"芒果", "我对芒果过敏"}, {"护照不见了", "我的护照丢了"}, {"打车", "请帮我叫出租车"}, {"wifi", "Wi-Fi 密码是什么？"}};
        for (String[] w : want) {
            boolean found = false;
            for (PhraseBook.Hit h : PhraseBook.search(w[0])) found |= h.phrase.chinese(h.option).equals(w[1]);
            assertTrue(w[0], found);
        }
        assertTrue(PhraseBook.search("WiFi").get(0).phrase.chinese.startsWith("Wi-Fi"));
        assertTrue(PhraseBook.search("量子力学").isEmpty());
    }

    /** One letter changes what is asked for, and the owner cannot see it in the Japanese. */
    @Test
    public void onlyTheVeryWordsAreAnsweredFromTheBook() {
        PhraseTable t = new PhraseTable();
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) PhraseBook.addTo(t, p);
        org.junit.Assert.assertNotNull(t.lookup("请问这个里面有芒果吗"));
        org.junit.Assert.assertNull(t.lookup("这个里面有苹果吗"));
        org.junit.Assert.assertNull(t.lookup("有会说日文的人吗"));
    }
}
