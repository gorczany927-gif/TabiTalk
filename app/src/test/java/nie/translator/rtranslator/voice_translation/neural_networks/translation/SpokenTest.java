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

/** Everyday speech put into words the model knows; and sentences that only look like it stay as they are. */
public class SpokenTest {
    @Test public void chinese() {
        String[][] t = {{"这个咋卖啊", "这个怎么卖啊"}, {"师傅，靠边停就行", "不好意思，在路边停车就行"}, {"要倒几次车？", "要换乘几次？"},
                {"回头我来拿", "待会儿我来拿"}, {"来三扎啤酒", "来三大杯生啤酒"}, {"能不能过来看一下？", "能请你们过来看一下吗？"}, {"我坐反了，怎么回去", "我坐到相反方向的车了，怎么回去"}, {"房卡忘在屋里了", "房卡忘在房间里了"}, {"不小心坐过站了", "不小心坐过站了"}, {"刚才坐的出租，手机忘了", "刚才坐的出租车，手机忘了"}, {"这趟车到不到浅草？", "这趟车到浅草吗？"}};
        for (String[] x : t) assertEquals(x[1], SpokenChinese.plain(x[0]));
    }

    @Test public void chineseThatOnlyLooksLikeIt() {
        for (String s : new String[]{"走回头路会不会太远", "他是我的回头客", "倒车镜碰坏了", "倒一杯水给我可以吗", "这是我老板让我买的", "快递箱子在哪儿买", "我找不开门的钥匙",
                "有没有便宜一点的", "想要大一点的房间", "把票给我", "扎针疼不疼", "这道菜少放点盐", "前台在哪里", "没上车的时候手机还在", "这个颜色会掉色吗", "我们可以上来看看吗", "这个过山车我们坐过了", "我要坐反方向的车吗", "他昨天晕倒两次", "有没有和服出租？", "自行车出租", "把一千日元换零钱", "我坐过新干线", "这辆车能坐几个人", "我的手机丢在哪里了"})
            assertEquals(s, SpokenChinese.plain(s));
    }

    @Test public void twoNumbersSideBySideAreARange() {
        String[][] t = {{"给七八岁的男孩", "给7到8岁的男孩"}, {"十七八岁", "17到18岁"}, {"二三十个人", "20到30个人"}, {"三五天", "3到5天"}, {"一百二三十米", "一百二三十米"}, {"一二三四五六七个", "一二三四五六七个"}};
        for (String[] x : t) assertEquals(x[1], SpokenChinese.plain(x[0]));
    }

    @Test public void japanese() {
        String[][] t = {{"手ぇ気をつけて", "手に気をつけて"}, {"知らへん", "知らない"}, {"くださーい", "ください"}, {"入ったらあかん", "入ったらだめです"}, {"何しとるんですか", "何しているんですか"}, {"でけへんわ", "できないわ"}, {"気いつけて帰りや。", "気をつけて帰りなさい。"}, {"なんぼですか", "いくらですか"}};
        for (String[] x : t) assertEquals(x[1], SpokenJapanese.plain(x[0]));
        for (String s : new String[]{"お部屋は3階です。", "ええと、少々お待ちください。", "いらっしゃいませ。", "早く出てください。", "天王寺ではるかに乗り換えです。", "遥か遠くに見えます。", "出はる前に", "八百屋で買いました。"}) assertEquals(s, SpokenJapanese.plain(s));
    }
}
