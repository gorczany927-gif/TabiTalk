package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class SpeechChunkerTest {
    @Test
    public void splitsSentences() {
        assertEquals(Arrays.asList("いらっしゃいませ。", "ご注文はお決まりですか？"),
                SpeechChunker.split("いらっしゃいませ。ご注文はお決まりですか？"));
    }

    @Test
    public void shortSentenceStaysWhole() {
        assertEquals(Collections.singletonList("すみません、駅はどこですか？"),
                SpeechChunker.split("すみません、駅はどこですか？"));
    }

    @Test
    public void longFirstClauseSplitsAtComma() {
        assertEquals(Arrays.asList("恐れ入りますが少々お待ちください、", "ただいま確認いたします。"),
                SpeechChunker.split("恐れ入りますが少々お待ちください、ただいま確認いたします。"));
    }

    @Test
    public void keepsClosingQuoteAndRepeatedMarks() {
        assertEquals(Arrays.asList("「こんにちは！」", "本当ですか？！"),
                SpeechChunker.split("「こんにちは！」本当ですか？！"));
    }

    @Test
    public void emptyAndPunctuationOnly() {
        assertEquals(Collections.emptyList(), SpeechChunker.split(""));
        assertEquals(Collections.emptyList(), SpeechChunker.split("。。"));
        assertEquals(Collections.singletonList("はい。"), SpeechChunker.split("はい。"));
    }
}
