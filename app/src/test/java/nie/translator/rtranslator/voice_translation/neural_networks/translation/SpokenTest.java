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
                {"回头我来拿", "待会儿我来拿"}, {"来三扎啤酒", "来三大杯生啤酒"}, {"能不能过来看一下？", "能请你们过来看一下吗？"}, {"我坐反了，怎么回去", "我坐到相反方向的车了，怎么回去"}, {"房卡忘在屋里了", "房卡忘在房间里了"}, {"下午五点来拿", "下午五点我来拿"}, {"帮我包一下，送人的", "请包一下，送人的"}, {"请帮我加热一下", "请加热一下"}, {"请帮我把这个包起来", "请把这个包起来"}, {"三点再来办入住", "三点我再来办入住"},
                {"我想从七点改到八点", "我想把七点的改成八点"}, {"行李超了两公斤", "行李超过限重两公斤"}, {"两大一小", "两个大人一个小孩"}, {"三点半之前必须走", "三点半之前必须出发"}, {"我只会一点点日语", "我只会说一点点日语"}, {"不小心坐过站了", "不小心坐过站了"}, {"刚才坐的出租，手机忘了", "刚才坐的出租车，手机忘了"}, {"这趟车到不到浅草？", "这趟车去浅草吗？"}};
        for (String[] x : t) assertEquals(x[1], SpokenChinese.plain(x[0]));
    }

    @Test public void chineseThatOnlyLooksLikeIt() {
        for (String s : new String[]{"走回头路会不会太远", "他是我的回头客", "倒车镜碰坏了", "倒一杯水给我可以吗", "这是我老板让我买的", "快递箱子在哪儿买", "我找不开门的钥匙",
                "有没有便宜一点的", "想要大一点的房间", "把票给我", "扎针疼不疼", "这道菜少放点盐", "前台在哪里", "没上车的时候手机还在", "这个颜色会掉色吗", "我们可以上来看看吗", "这个过山车我们坐过了", "我要坐反方向的车吗", "他昨天晕倒两次", "有没有和服出租？", "自行车出租", "把一千日元换零钱", "我坐过新干线", "能帮我拍张照吗", "可以帮我叫辆车吗", "你什么时候来拿", "有人来拿吗", "从八点开到几点", "一大碗一小碗", "要走多远", "走路要多久", "需要提前几天预约", "背包里有什么", "这辆车能坐几个人", "我的手机丢在哪里了"})
            assertEquals(s, SpokenChinese.plain(s));
    }

    @Test public void whatTheModelDroppedOrTookLiterally() {
        String[][] t = {{"请帮我报警，我包没了", "请叫警察，我包没了"}, {"能不能帮我报警", "能不能叫警察"}, {"奶茶我要三分糖", "奶茶我要甜度三成"}, {"牛排要七分熟的", "牛排要ミディアムウェル的"},
                {"去清水寺是坐1路公交吗", "去清水寺是坐1号公交车吗"}, {"应该坐几路车", "应该坐几号公交车"}, {"您这车是打表的吧", "您这车是按计价器收费的吧"}, {"可以加微信吗", "可以交换WeChat吗"},
                {"后备箱麻烦开一下", "后备箱请开一下"}, {"麻烦您快一点", "请快一点"}, {"冰拿铁大杯，少冰", "冰拿铁Lサイズ，少冰"}, {"孩子发烧三十九度", "我的孩子发烧三十九度"}, {"回国报保险要用", "回国申请保险理赔要用"}};
        for (String[] x : t) assertEquals(x[1], SpokenChinese.plain(x[0]));
        for (String s : new String[]{"不用帮我报警", "你帮我报警了吗", "我已经报警了", "一路平安", "这条路很窄", "十分感谢", "三分之一", "互相加过微信群", "太麻烦了", "不想给您添麻烦", "麻烦了", "不麻烦的话", "一大杯啤酒", "这个孩子不吃辣"}) assertEquals(s, SpokenChinese.plain(s));
    }

    @Test public void twoNumbersSideBySideAreARange() {
        String[][] t = {{"给七八岁的男孩", "给7、8岁的男孩"}, {"十七八岁", "17、18岁"}, {"二三十个人", "20、30个人"}, {"三五天", "3、5天"}, {"我们两三个人", "我们2、3个人"}, {"一百二三十米", "一百二三十米"}, {"一二三四五六七个", "一二三四五六七个"}};
        for (String[] x : t) assertEquals(x[1], SpokenChinese.plain(x[0]));
    }

    @Test public void japanese() {
        String[][] t = {{"もうちょっと負けたいけど", "もうちょっと値引きしたいけど"}, {"手にやけどをしました", "手に火傷をしました"}, {"そうやけど、", "そうだけど、"}, {"手ぇ気をつけて", "手に気をつけて"}, {"知らへん", "知らない"}, {"くださーい", "ください"}, {"入ったらあかん", "入ったらだめです"}, {"何しとるんですか", "何しているんですか"}, {"でけへんわ", "できないわ"}, {"気いつけて帰りや。", "気をつけて帰りなさい。"}, {"なんぼですか", "いくらですか"}};
        for (String[] x : t) assertEquals(x[1], SpokenJapanese.plain(x[0]));
        for (String s : new String[]{"お部屋は3階です。", "ええと、少々お待ちください。", "いらっしゃいませ。", "早く出てください。", "天王寺ではるかに乗り換えです。", "遥か遠くに見えます。", "出はる前に", "八百屋で買いました。"}) assertEquals(s, SpokenJapanese.plain(s));
    }

    private static String hints(String ja) {
        StringBuilder b = new StringBuilder();
        for (String[] h : JapanesePatterns.hints(ja)) b.append(h[0]).append('=').append(h[1]).append(' ');
        return b.toString().trim();
    }

    @Test public void japanesePatterns() {
        String[][] t = {{"お薬は5日分お出しします。", "5日分=5天的量"}, {"15歳未満は服用しないでください。", "15歳未満=未满15岁"}, {"そばが含まれます。", "そば=荞麦"}, {"始発は5時ちょっと前です。", "5時ちょっと前=快到5点的时候（还没到）"},
                {"2個買うと1個無料", "2個買うと1個無料=买2送1"}, {"2点以上で10%引き", "2点=2件"}, {"見つかりましたら、こちらの番号にお電話します。", "お電話します=我们会打电话联系您"}, {"裏面までご記入ください。", "裏面まで=正反两面"},
                {"5日に出発します。", ""}, {"焼きそばには卵が含まれます。", ""}, {"駅のそばに薬局があります。", ""}, {"よろしくお願いします。", ""}, {"前半は2点で同点です。", ""}, {"こちらの席でお待ちください。", ""}, {"そばを二人前ください。", ""}};
        for (String[] x : t) assertEquals(x[0], x[1], hints(x[0]));
    }
}
