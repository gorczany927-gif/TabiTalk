package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class PhraseTableTest {
    static PhraseTable table;

    @BeforeClass
    public static void load() throws Exception {
        Path p = Paths.get("src/main/assets/menu/phrases_ja_zh.tsv");
        if (!Files.exists(p)) p = Paths.get("app/src/main/assets/menu/phrases_ja_zh.tsv");
        try (FileInputStream in = new FileInputStream(p.toFile())) { table = new PhraseTable(in); }
    }

    @Test
    public void sentencesTheModelGotWrong() {
        assertTrue(table.size() > 100);
        assertEquals("请问几位？", table.lookup("何名様ですか。"));
        assertEquals("吃辣没问题吗？", table.lookup("辛いのは大丈夫ですか？"));
        assertEquals("请问决定好点什么了吗？", table.lookup("ご注文はお決まりですか"));
        assertEquals("现在客满了", table.lookup("ただいま満席です。"));
    }

    @Test
    public void speechRecognitionVariantsStillMatch() {
        // ASR writes 下さい for ください: two characters off in a 16-character sentence
        assertEquals("请退到黄线以内", table.lookup("黄色い線の内側までお下がり下さい"));
        assertEquals("在店里吃还是带走？", table.lookup("店内でお召し上がりですか お持ち帰りですか"));
    }

    @Test
    public void numbersNeverMatchLoosely() {
        assertEquals("请问是一位吗？", table.lookup("お一人様ですか"));
        assertEquals("请问是两位吗？", table.lookup("お二人様ですか"));
        assertNull(table.lookup("お三人様ですか"));
        assertNull(table.lookup("チェックアウトは十二時です"));
    }

    @Test
    public void nextStationPattern() {
        assertEquals("下一站是秋葉原", table.lookup("次は秋葉原、秋葉原です。"));
        assertEquals("下一站是梅田", table.lookup("次は梅田です"));
    }

    @Test
    public void otherSentencesAreLeftToTheModel() {
        assertNull(table.lookup("このラーメンは本当においしいですね"));
        assertNull(table.lookup("はい"));
    }
}
