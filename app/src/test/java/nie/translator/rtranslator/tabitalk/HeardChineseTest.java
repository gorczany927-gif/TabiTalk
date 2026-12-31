package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HeardChineseTest {
    @Test public void sameSoundOtherCharacter() {
        String[][] want = {{"师傅麻烦快一点干时间。", "师傅麻烦快一点赶时间。"}, {"我发少38度5，有退烧药吗？", "我发烧38.5度，有退烧药吗？"}, {"身高1.2米能做吗？", "身高1.2米能坐吗？"},
                {"两个小时放提示从现在开始算吗？", "两个小时放题是从现在开始算吗？"}, {"去浅草寺做几号线？", "去浅草寺坐几号线？"}, {"不要放从", "不要放葱"}};
        for (String[] w : want) assertEquals(w[1], HeardChinese.fix(w[0]));
    }

    @Test public void whatIsRightStays() {
        for (String s : new String[]{"能做辣一点吗", "这个用什么做的", "饼干多少钱", "干杯", "我少发了一件", "有点干，想要润唇膏", "不要放过这个机会", "买蛋糕", "做指甲要多久", "38度"}) assertEquals(s, HeardChinese.fix(s));
        for (PhraseBook.Group g : PhraseBook.GROUPS) for (PhraseBook.Phrase p : g.phrases) assertEquals(p.chinese, HeardChinese.fix(p.chinese));
    }
}
