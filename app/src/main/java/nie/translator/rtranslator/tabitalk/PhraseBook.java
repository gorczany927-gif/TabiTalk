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

package nie.translator.rtranslator.tabitalk;

/**
 * 常用语: about 60 travel phrases in 8 groups, pre-translated and stored as text
 * (Chinese, Japanese, kana reading). Played with text-to-speech, so there are no audio files.
 */
public final class PhraseBook {
    private PhraseBook() { }

    public static final class Phrase {
        public final String chinese, japanese, kana;
        Phrase(String chinese, String japanese, String kana) {
            this.chinese = chinese; this.japanese = japanese; this.kana = kana;
        }
    }

    public static final class Group {
        public final String name;
        public final Phrase[] phrases;
        Group(String name, Phrase... phrases) { this.name = name; this.phrases = phrases; }
    }

    private static Phrase p(String zh, String ja, String kana) {
        return new Phrase(zh, ja, kana);
    }

    public static final Group[] GROUPS = {
            new Group("问候",
                    p("你好", "こんにちは", "こんにちは"),
                    p("早上好", "おはようございます", "おはようございます"),
                    p("谢谢", "ありがとうございます", "ありがとうございます"),
                    p("不好意思，打扰一下", "すみません", "すみません"),
                    p("对不起", "ごめんなさい", "ごめんなさい"),
                    p("我不会说日语", "日本語が話せません", "にほんごがはなせません"),
                    p("请再说一遍", "もう一度お願いします", "もういちどおねがいします"),
                    p("请说慢一点", "ゆっくり話してください", "ゆっくりはなしてください")),
            new Group("餐厅",
                    p("两个人", "二人です", "ふたりです"),
                    p("有中文菜单吗？", "中国語のメニューはありますか？", "ちゅうごくごのメニューはありますか？"),
                    p("请给我这个", "これをください", "これをください"),
                    p("推荐什么菜？", "おすすめは何ですか？", "おすすめはなんですか？"),
                    p("请给我一杯水", "お水をください", "おみずをください"),
                    p("请不要放葱", "ネギを抜いてください", "ネギをぬいてください"),
                    p("买单，结账", "お会計をお願いします", "おかいけいをおねがいします"),
                    p("可以刷卡吗？", "カードで払えますか？", "カードではらえますか？"),
                    p("很好吃", "とても美味しいです", "とてもおいしいです")),
            new Group("购物",
                    p("这个多少钱？", "これはいくらですか？", "これはいくらですか？"),
                    p("可以免税吗？", "免税できますか？", "めんぜいできますか？"),
                    p("可以试穿吗？", "試着してもいいですか？", "しちゃくしてもいいですか？"),
                    p("有大一号的吗？", "もう少し大きいサイズはありますか？", "もうすこしおおきいサイズはありますか？"),
                    p("我只是看看", "見ているだけです", "みているだけです"),
                    p("不需要袋子", "袋はいりません", "ふくろはいりません"),
                    p("可以用支付宝吗？", "アリペイは使えますか？", "アリペイはつかえますか？"),
                    p("请给我收据", "レシートをください", "レシートをください")),
            new Group("交通",
                    p("售票处在哪里？", "切符売り場はどこですか？", "きっぷうりばはどこですか？"),
                    p("这趟车去东京站吗？", "この電車は東京駅に行きますか？", "このでんしゃはとうきょうえきにいきますか？"),
                    p("在哪里换乘？", "どこで乗り換えですか？", "どこでのりかえですか？"),
                    p("下一站是哪里？", "次の駅はどこですか？", "つぎのえきはどこですか？"),
                    p("请去这个地址（给出租车司机看）", "この住所までお願いします", "このじゅうしょまでおねがいします"),
                    p("请在这里停车", "ここで止めてください", "ここでとめてください"),
                    p("末班车是几点？", "終電は何時ですか？", "しゅうでんはなんじですか？"),
                    p("我坐过站了", "乗り過ごしました", "のりすごしました")),
            new Group("酒店",
                    p("我要办理入住", "チェックインをお願いします", "チェックインをおねがいします"),
                    p("我有预约", "予約しています", "よやくしています"),
                    p("可以寄存行李吗？", "荷物を預かってもらえますか？", "にもつをあずかってもらえますか？"),
                    p("早餐几点开始？", "朝食は何時からですか？", "ちょうしょくはなんじからですか？"),
                    p("Wi-Fi 密码是什么？", "Wi-Fiのパスワードは何ですか？", "ワイファイのパスワードはなんですか？"),
                    p("几点退房？", "チェックアウトは何時ですか？", "チェックアウトはなんじですか？"),
                    p("房间的空调坏了", "部屋のエアコンが動きません", "へやのエアコンがうごきません")),
            new Group("问路",
                    p("车站在哪里？", "駅はどこですか？", "えきはどこですか？"),
                    p("洗手间在哪里？", "トイレはどこですか？", "トイレはどこですか？"),
                    p("走路能到吗？", "歩いて行けますか？", "あるいていけますか？"),
                    p("走路要几分钟？", "歩いて何分ですか？", "あるいてなんぷんですか？"),
                    p("请在地图上指给我看", "地図で教えてください", "ちずでおしえてください"),
                    p("便利店在哪里？", "コンビニはどこですか？", "コンビニはどこですか？"),
                    p("我迷路了", "道に迷いました", "みちにまよいました")),
            new Group("紧急",
                    p("救命！", "助けて！", "たすけて！"),
                    p("请叫救护车", "救急車を呼んでください", "きゅうきゅうしゃをよんでください"),
                    p("请叫警察", "警察を呼んでください", "けいさつをよんでください"),
                    p("我的钱包丢了", "財布をなくしました", "さいふをなくしました"),
                    p("我的护照丢了", "パスポートをなくしました", "パスポートをなくしました"),
                    p("请帮我联系中国大使馆", "中国大使館に連絡してください", "ちゅうごくたいしかんにれんらくしてください"),
                    p("着火了！", "火事です！", "かじです！")),
            new Group("健康和过敏",
                    p("我身体不舒服", "気分が悪いです", "きぶんがわるいです"),
                    p("附近有医院吗？", "近くに病院はありますか？", "ちかくにびょういんはありますか？"),
                    p("药店在哪里？", "薬局はどこですか？", "やっきょくはどこですか？"),
                    p("我对花生过敏", "ピーナッツアレルギーがあります", "ピーナッツアレルギーがあります"),
                    p("我对海鲜过敏", "魚介類のアレルギーがあります", "ぎょかいるいのアレルギーがあります"),
                    p("这个里面有鸡蛋吗？", "これに卵は入っていますか？", "これにたまごははいっていますか？"),
                    p("我头疼", "頭が痛いです", "あたまがいたいです")),
    };

    public static int count() {
        int n = 0;
        for (Group g : GROUPS) n += g.phrases.length;
        return n;
    }
}
