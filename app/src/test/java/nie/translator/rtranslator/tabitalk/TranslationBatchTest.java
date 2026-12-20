package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import nie.translator.rtranslator.tabitalk.ocr.OcrLayout;

public class TranslationBatchTest {
    @Test
    public void dedupesCachesAndSkipsPrices() throws Exception {
        final int[] calls = {0};
        TranslationBatch batch = new TranslationBatch((text, from, to) -> {
            calls[0]++;
            return "中文:" + text;
        }, OcrLayout::needsTranslation);
        Map<Integer, String> got = new HashMap<>();
        TranslationBatch.Listener l = (i, original, translation, fromCache) -> got.put(i, translation);
        batch.translateAll(Arrays.asList("ラーメン", "¥850", "ラーメン", "餃子"), "jpn", "zho", l);
        assertEquals(2, calls[0]);
        assertEquals("中文:ラーメン", got.get(0));
        assertEquals("¥850", got.get(1));
        assertEquals("中文:ラーメン", got.get(2));
        assertEquals("中文:餃子", got.get(3));

        got.clear();
        batch.translateAll(Arrays.asList("餃子", "ビール"), "jpn", "zho", l);
        assertEquals(3, calls[0]);  // 餃子 came from the cache
        assertEquals("中文:餃子", got.get(0));
        assertEquals(3, batch.translatorCalls());
    }

    @Test
    public void failedTranslationIsNotCached() throws Exception {
        final int[] calls = {0};
        TranslationBatch batch = new TranslationBatch((text, from, to) -> { calls[0]++; return null; }, t -> true);
        batch.translateAll(Arrays.asList("駅"), "jpn", "zho", (i, o, t, c) -> { });
        batch.translateAll(Arrays.asList("駅"), "jpn", "zho", (i, o, t, c) -> { });
        assertEquals(2, calls[0]);
    }

    @Test(expected = InterruptedException.class)
    public void stopsWhenCancelled() throws Exception {
        TranslationBatch batch = new TranslationBatch((text, from, to) -> text, t -> true);
        batch.translateAll(Arrays.asList("a", "b"), "jpn", "zho", new TranslationBatch.Listener() {
            @Override public void onResult(int index, String original, String translation, boolean fromCache) { }
            @Override public boolean isCancelled() { return true; }
        });
    }

    @Test
    public void tidyDropsFullStopTheSourceDidNotHave() {
        assertEquals("酱油拉面", TranslationBatch.tidy("醤油ラーメン", "酱油拉面。"));
        assertEquals("含税价格", TranslationBatch.tidy("税込価格", "含税价格．"));
        assertEquals("结账请到收银台办理。", TranslationBatch.tidy("お会計はレジでお願いします。", "结账请到收银台办理。"));
        assertEquals("¥980", TranslationBatch.tidy("¥980", "¥980"));
        assertEquals("。", TranslationBatch.tidy("x", "。"));
    }
}
