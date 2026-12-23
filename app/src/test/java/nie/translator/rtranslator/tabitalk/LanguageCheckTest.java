package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

public class LanguageCheckTest {
    @Test public void englishAnnouncementsAreFlagged() {
        // what ReazonSpeech wrote for synthetic English announcements (seconds of speech)
        assertTrue(LanguageCheck.suspicious("はい", 2.6));
        assertTrue(LanguageCheck.probablyForeign("はい", 2.6));
        assertTrue(LanguageCheck.suspicious("NEXTの新宿", 4.8));
        assertTrue(LanguageCheck.suspicious("プリーズマインドギャップ", 1.0));
        assertTrue(LanguageCheck.suspicious("はい", 1.5));
        assertTrue(LanguageCheck.probablyForeign("はい", 1.5));
    }

    @Test public void japaneseIsLeftAlone() {
        assertFalse(LanguageCheck.suspicious("黄色い線の内側までお下がりください", 4.0));
        assertFalse(LanguageCheck.suspicious("この電車は東京行きです", 2.6));
        assertFalse(LanguageCheck.probablyForeign("次は新宿です", 4.0));
        // short replies are short speech
        assertFalse(LanguageCheck.suspicious("はい", 0.6));
        assertFalse(LanguageCheck.probablyForeign("はい", 0.6));
        assertFalse(LanguageCheck.probablyForeign("はい", 1.0));
        assertFalse(LanguageCheck.suspicious("ポテトフライ", 0.9));
    }

    @Test public void truncatedJapaneseGetsASecondOpinion() {
        assertTrue(LanguageCheck.suspicious("次は新宿です", 4.0));
    }

    @Test public void labels() {
        assertEquals("（英语广播）", LanguageCheck.label("en"));
        assertTrue(LanguageCheck.label(null).contains("英语"));
    }
}
