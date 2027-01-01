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

    /** A model that takes several texts and finishes the last one first, as the real one may. */
    static abstract class Backwards implements TranslationBatch.Many {
        int calls;
        @Override public void translateAll(java.util.List<String> texts, String from, String to, TranslationBatch.Found each) throws InterruptedException {
            calls++;
            for (int i = texts.size() - 1; i >= 0; i--) if (!each.found(i, translate(texts.get(i), from, to))) return;
        }
    }

    @Test
    public void knownLinesComeBeforeTheModelStarts() throws Exception {
        StringBuilder order = new StringBuilder();
        Backwards model = new Backwards() { @Override public String translate(String t, String f, String to) { order.append("模型 "); return "随心拼"; } };
        String[] out = new String[4];
        new MenuEngine(MenuDictionaryTest.dictOrLoad(), model).translateAll(java.util.Arrays.asList("マスターの気まぐれ盛", "生ビール ¥550", "店主のわがまま盛", "枝豆"), "jpn", "zho", (i, t) -> { out[i] = t; order.append(i).append(' '); return true; });
        assertEquals("1 3 模型 2 模型 0 ", order.toString());
        assertEquals("随心拼", out[0]);
        assertTrue(out[1], out[1].endsWith("¥550"));
        assertEquals(1, model.calls);
    }

    @Test
    public void severalTextsKeepTheirPlaceInThePhotograph() throws Exception {
        Backwards model = new Backwards() { @Override public String translate(String t, String f, String to) { return "译" + t; } };
        TranslationBatch b = new TranslationBatch(model, t -> true);
        String[] out = new String[4];
        b.translateAll(java.util.Arrays.asList("甲", "乙", "甲", "丙"), "jpn", "zho", (i, o, t, c) -> out[i] = t);
        assertEquals("译甲 译乙 译甲 译丙", String.join(" ", out));
        assertEquals(3, b.translatorCalls());
        b.translateAll(java.util.Arrays.asList("丙", "乙"), "jpn", "zho", (i, o, t, c) -> assertTrue(c));
        assertEquals(1, model.calls);
    }

    @Test
    public void checks() {
        assertEquals("西柚沙瓦（含酒精）", MenuEngine.withAlcohol("グレープフルーツサワー", "西柚沙瓦"));
        assertEquals("西柚沙瓦（含酒精） ¥450", MenuEngine.withAlcohol("グレープフルーツサワー ¥450", "西柚沙瓦 ¥450"));
        for (String d : new String[]{"サワークリーム", "ハイキングコース", "ハイオク", "ノンアルコールカクテル"}) assertEquals("x", MenuEngine.withAlcohol(d, "x"));
        assertEquals("高杯酒", MenuEngine.withAlcohol("ハイボール", "高杯酒"));
        assertTrue(MenuEngine.plausible("三種盛り", "3种拼盘"));
        assertTrue(MenuEngine.plausible("全品2割引", "全场8折"));
        assertEquals("营业时间", MenuEngine.clean("營業時間 /营业时间"));
        assertEquals("中东烤肉", MenuEngine.clean("中東烤肉 /中东烤肉"));
        assertEquals("1/2 份", MenuEngine.clean("1/2 份"));
        assertTrue(MenuEngine.plausible("お客様へのお願い", "致顾客的请求"));
        assertFalse(MenuEngine.plausible("ハラミ", "激素相关职务的官员负责管理全部内容"));
        assertFalse(MenuEngine.plausible("ミノ", "81,980个单位"));
    }
}
