package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

public class FactCheckTest {
    @Test public void numbersSurvive() {
        assertNull(FactCheck.warning("我们三个人", "3人です。"));
        assertNull(FactCheck.warning("来两份", "二つください。"));
        assertNull(FactCheck.warning("下午三点", "午後3時です。"));
        assertNull(FactCheck.warning("下午三点", "15時です。"));
        assertNull(FactCheck.warning("一点半", "1時半です。"));
        assertNull(FactCheck.warning("便宜一点", "少し安くしてください。"));
        assertNull(FactCheck.warning("三万五千日元", "35000円です。"));
        assertNull(FactCheck.warning("这个一千二，两个能便宜点吗", "この1200円のもの、2つだと安くなりますか？"));
        assertNull(FactCheck.warning("能便宜两百吗", "二百円安くなりますか？"));
        assertNotNull(FactCheck.warning("能便宜两百吗", "安くなりますか？"));
        assertNotNull(FactCheck.warning("我们三个人", "私たちです。"));
        assertNotNull(FactCheck.warning("这个来三份", "これを二つください。"));
    }

    @Test public void aNoStaysANo() {
        assertNull(FactCheck.warning("不要放葱", "ネギを抜いてください。"));
        assertNull(FactCheck.warning("不要放葱", "ネギは入れないでください。"));
        assertNull(FactCheck.warning("有没有大一号的", "もう少し大きいサイズはありますか？"));
        assertNull(FactCheck.warning("不好意思，借过一下", "すみません、通してください。"));
        assertNull(FactCheck.warning("附近有药店吗", "近くに薬局はありませんか？"));
        assertNull(FactCheck.warning("手机没电了", "携帯の電池が切れました。"));
        assertNotNull(FactCheck.warning("别把价签留着", "値札は取っておいてください。"));
        assertNotNull(FactCheck.warning("我不要辣", "辛くしてください。"));
        assertNotNull(FactCheck.warning("请给我水", "水は要りません。"));
    }

    @Test public void chineseLeftInTheJapanese() { assertNotNull(FactCheck.warning("我要买票", "门票をください。")); }

    @Test public void plainerForASecondTry() {
        assertEquals("我要3份这个", FactCheck.plainer("那个，我要三份这个"));
        assertEquals("好的", FactCheck.plainer("好的"));
    }

    @Test public void theWayBack() {
        assertFalse(FactCheck.contradicts("请不要放葱", "请去掉葱。"));
        assertFalse(FactCheck.contradicts("我们两个人", "是2个人。"));
        assertTrue(FactCheck.contradicts("请不要放葱", "请放葱。"));
        assertTrue(FactCheck.contradicts("我们两个人", "是3个人。"));
    }

    /** The phrase book is the owner's own check: no rule may object to a translation made by hand. */
    @Test public void noFalseAlarmOnThePhraseBook() {
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases)
            for (int i = 0; i < (p.slot == null ? 1 : p.slot.options.length); i++) assertNull(p.chinese(i), FactCheck.warning(p.chinese(i), p.japanese(i)));
    }
}
