package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class HeardJapaneseTest {
    @Test public void missingWordsComeFromTheSecondOne() {
        assertEquals("この切符では、特急にはお乗りいただけません", HeardJapanese.join("これ", "この切符では、特急にはお乗りいただけません。", false));
        assertEquals("お待たせいたしました。まもなく、2番線に電車がまいります", HeardJapanese.join("まもなく二番線に電車がまいります", "お待たせいたしました。まもなく、2番線に電車がまいります。", false));
    }

    @Test public void theFirstOnesWordsStayWhereTheyAgree() {
        assertEquals("天ぷら定食はいかがですか", HeardJapanese.join("天ぷら定食はいかがですか", "天ぷら定職はいかがですか", false));
        assertEquals("", HeardJapanese.join("", "", false));
        assertEquals("ポイントカードはお持ちですか", HeardJapanese.join("ポイントカードはお持ちですか", null, false));
    }

    @Test public void numbersComeFromTheSecondOne() {
        assertEquals("のぞみ215号は14番線です", HeardJapanese.join("のぞみ二十五号は十四番線です", "のぞみ215号は14番線です。", false));
    }

    @Test public void noiseIsNoSentence() {
        assertEquals("", HeardJapanese.join("えっ", "", true));
        assertEquals("", HeardJapanese.join("", "し", true));
        assertEquals("はい", HeardJapanese.join("はい", "", false));
        assertEquals("左です", HeardJapanese.join("", "左です。", false));
    }

    @Test public void anotherLanguageIsNoHelp() {
        assertEquals("少々お待ちください", HeardJapanese.join("少々お待ちください", "請稍等一下我馬上回來", false));
        assertEquals("少々お待ちください", HeardJapanese.join("少々お待ちください", "잠시만 기다려 주세요", false));
    }

    @Test public void sameSoundOtherWord() {
        assertEquals("車内での携帯電話の使用はご遠慮ください", HeardJapanese.join("社内での携帯電話の使用はご遠慮ください", null, true));
        assertEquals("次は日本橋です", HeardJapanese.join("次は二本橋です", null, true));
        assertEquals("社内の会議です", HeardJapanese.join("社内の会議です", null, true));
    }

    @Test public void aPauseInsideASentence() {
        assertEquals("およそ20分、遅れて運転しております", HeardJapanese.goingOn("およそ20分、", 600, "遅れて運転しております"));
        assertNull(HeardJapanese.goingOn("電車がまいります。", 600, "危ないですから"));
        assertNull(HeardJapanese.goingOn("およそ20分、", 1500, "遅れて運転しております"));
    }
}
