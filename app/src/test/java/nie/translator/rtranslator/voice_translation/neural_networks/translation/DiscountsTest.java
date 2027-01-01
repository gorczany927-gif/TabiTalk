/*
 * Copyright 2026 TabiTalk contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package nie.translator.rtranslator.voice_translation.neural_networks.translation;

import static org.junit.Assert.*;
import org.junit.Test;

/** 2割引 is 8折, never 2折: the mistake costs money. */
public class DiscountsTest {
    private static String one(String ja) { return Discounts.inJapanese(ja).values().iterator().next(); }

    @Test public void everyTenth() {
        String kanji = "一二三四五六七八九";
        for (int n = 1; n <= 9; n++) {
            assertEquals(10 - n + "折", one(n + "割引"));
            assertEquals(10 - n + "折", one("全品" + kanji.charAt(n - 1) + "割引き！"));
            assertEquals(10 - n + "折", one("表示価格より" + n + "割引"));
            assertEquals(10 - n + "割引", Discounts.inChinese("打" + n + "折").values().iterator().next());
            assertEquals(10 - n + "割引", Discounts.inChinese(kanji.charAt(n - 1) + "折").values().iterator().next());
        }
    }

    @Test public void everyPercent() {
        for (int p = 5; p <= 95; p += 5) {
            int left = 100 - p;
            String z = left % 10 == 0 ? left / 10 + "折" : left / 10 + ".5折";
            for (String s : new String[]{p + "%OFF", p + "％引き", p + "パーセント引き"}) assertEquals(s, z, one(s));
        }
        assertEquals("15%引き", Discounts.inChinese("八五折").values().iterator().next());
    }

    @Test public void whatIsNoDiscount() {
        for (String s : new String[]{"割り勘にしますか", "割引券をお持ちですか", "役割", "降水確率は50%です", "消費税10%", "20%増量中", "糖質50%オフ", "カロリー30%オフ", "3割増量"}) assertTrue(s, Discounts.inJapanese(s).isEmpty());
        for (String s : new String[]{"折叠伞", "骨折了", "打折吗", "曲折"}) assertTrue(s, Discounts.inChinese(s).isEmpty());
        assertEquals("返10%积分", one("10%ポイント還元"));
        assertEquals("加价25%", one("深夜は25%増し"));
    }

    @Test public void theAnswerIsPutRight() {
        assertEquals("今天全场8折。", Discounts.mend("本日全品2割引です。", "今天全场2折。"));
        assertEquals("现在打7折。", Discounts.mend("ただいま30%OFFです。", "现在打3折。"));
        assertEquals("五折到七折。", Discounts.mend("3〜5割引です。", "五折到七折。"));
        assertEquals("优惠20%。", Discounts.mend("2割引です。", "优惠20%。"));
        assertTrue(Discounts.lost("2割引です。", "今天很便宜。"));
        assertFalse(Discounts.lost("5割引です。", "半价。"));
    }
}
