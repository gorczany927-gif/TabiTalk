package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MenuEngineTest {
    @Test
    public void dictionaryFirstModelOnlyForUnknownWords() throws Exception {
        final StringBuilder asked = new StringBuilder();
        MenuEngine e = new MenuEngine(MenuDictionaryTest.dictOrLoad(), (t, f, to) -> { asked.append(t).append('|'); return "店主随心拼。"; });
        assertEquals("味噌炖青花鱼套餐 ¥980", e.translate("鯖の味噌煮定食 ¥980", "jpn", "zho"));
        assertEquals("店主随心拼 $12", e.translate("マスターの気まぐれ盛 Chef Special S12", "jpn", "zho"));
        assertEquals("マスターの気まぐれ盛|", asked.toString());
        assertEquals(1, e.modelCalls());
        assertEquals(1, e.dictionaryHits());
    }

    @Test
    public void inventedNumbersAreRejected() throws Exception {
        MenuEngine e = new MenuEngine(MenuDictionaryTest.dictOrLoad(), (t, f, to) -> "三道菜牛舌拼盘 ¥12.00");
        String out = e.translate("タン三種", "jpn", "zho");
        assertTrue(out, out.startsWith(MenuEngine.UNSURE));
    }

    @Test
    public void checks() {
        assertEquals("营业时间", MenuEngine.clean("營業時間 /营业时间"));
        assertEquals("中东烤肉", MenuEngine.clean("中東烤肉 /中东烤肉"));
        assertEquals("1/2 份", MenuEngine.clean("1/2 份"));
        assertTrue(MenuEngine.plausible("お客様へのお願い", "致顾客的请求"));
        assertFalse(MenuEngine.plausible("ハラミ", "激素相关职务的官员负责管理全部内容"));
        assertFalse(MenuEngine.plausible("ミノ", "81,980个单位"));
    }
}
