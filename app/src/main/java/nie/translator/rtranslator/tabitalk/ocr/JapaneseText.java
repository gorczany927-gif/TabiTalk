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

package nie.translator.rtranslator.tabitalk.ocr;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What a Japanese sign cannot say. The recognisers know Chinese and Japanese and mix them on real photographs:
 * 单品 for 単品, 税按 for 税抜, 290m for 290円 (measured on ci/realset, 2026-12-29).
 */
public final class JapaneseText {
    private JapaneseText() { }

    /** Characters that do not exist in Japanese print (none of them is in JIS X 0208) and the Japanese form of the same character. */
    private static final String CHINESE =
            "单烧县钱铁馆车场药饮饭汤鸡雞鱼贝黑卖东发员间时门问长说话语请认证让诚误课调红纸纳经结给络绝续维绿綠线组细终错锅银铃顿预领" +
            "题颜额飞饺馒马驿骑验鲜鲷鲭鸟鸭齿对实导岛带帮应庆开张弹强总惯护报择换损显权样桥检汉泽满滨热现电疗监盐盘离种积竞笔简类职联" +
            "胜脑艺节苏获蓝虾补规觉览观计订记设许访诊译试详货质购贵费贷赏赠软转轻较辆输达过运还进远连迟适选递遗邮酱醬释针钟钓铜锁镇镜" +
            "阳阴阶际陆险难雾页顶项顺风处压麵圆读钥陈栏辅产產书图乐变两传归继闭闻阅队须频颗饼馅骆龙见视贩军农净减刘则创别办务劳势华协" +
            "卫厅历歷围团园块坛夹奖妇娱宽宾寻层岁歲师库忆怀态战户戶扫抢拥拨摄敌术杂构柜标树欢汇沟济测浓涂润涩渔灭炼烂爱环码确秽稅竖绍" +
            "绳绵缘缩罗罚义肤脏舰荣营蔷虑蜡袭讨议讲评诈词该诞询谈谊谱负财责败贴贸赛赞赵跃边迁违逻郑酿钢铅链销锦键闪闲闹阁陕隐雏韩顾颂" +
            "飘饥饱饲馈驻驾骏髙鲁鲍鲤鲸鲑鳄鳗鸣鸽鹤黃齐龟鲣鳕鲹";
    private static final String JAPANESE =
            "単焼県銭鉄館車場薬飲飯湯鶏鶏魚貝黒売東発員間時門問長説話語請認証譲誠誤課調紅紙納経結給絡絶続維緑緑線組細終錯鍋銀鈴頓預領" +
            "題顔額飛餃饅馬駅騎験鮮鯛鯖鳥鴨歯対実導島帯幇応慶開張弾強総慣護報択換損顕権様橋検漢沢満浜熱現電療監塩盤離種積競筆簡類職聯" +
            "勝脳芸節蘇獲藍蝦補規覚覧観計訂記設許訪診訳試詳貨質購貴費貸賞贈軟転軽較輛輸達過運還進遠連遅適選逓遺郵醤醤釈針鐘釣銅鎖鎮鏡" +
            "陽陰階際陸険難霧頁頂項順風処圧麺円読鑰陳欄輔産産書図楽変両伝帰継閉聞閲隊須頻顆餅餡駱竜見視販軍農浄減劉則創別弁務労勢華協" +
            "衛庁歴歴囲団園塊壇挟奨婦娯寛賓尋層歳歳師庫憶懐態戦戸戸掃搶擁撥摂敵術雑構櫃標樹歓匯溝済測濃塗潤渋漁滅錬爛愛環碼確穢税竪紹" +
            "縄綿縁縮羅罰義膚臓艦栄営薔慮蝋襲討議講評詐詞該誕詢談誼譜負財責敗貼貿賽賛趙躍辺遷違邏鄭醸鋼鉛鏈銷錦鍵閃閑鬧閣陝隠雛韓顧頌" +
            "飄飢飽飼饋駐駕駿高魯鮑鯉鯨鮭鰐鰻鳴鴿鶴黄斉亀鰹鱈鯵";

    private static final Pattern TAX_EXCLUDED = Pattern.compile("税(?:技|按|拔|拨|扳|抜き?)"), TAX_INCLUDED = Pattern.compile("税(?:达|達|迅|迄|辻|这|込み?)");
    private static final Pattern YEN = Pattern.compile("\\d円|[¥￥]\\d");
    /** a price whose 円 was read as something like it; three digits at least, so 5月 and 30A stay */
    private static final Pattern NOT_YEN = Pattern.compile("(?<![\\d.,])(\\d{3}|\\d,?\\d{3})(?:[mnAHMN月]|Fl|FI|P9|H9)(?=$|[\\s(（)）~～])");

    private static final String KATA = "[ァ-ヺ]";
    /** Kanji and katakana that look the same; the neighbours tell which it is. */
    private static final Pattern[] TWINS = {
            Pattern.compile("(?<=" + KATA + ")力|(?<![一-龠々ぁ-んァ-ヺー\\d])力(?=" + KATA + ")"),
            Pattern.compile("(?<=" + KATA + ")夕|(?<![一-龠々ぁ-んァ-ヺー\\d])夕(?=" + KATA + ")"),
            Pattern.compile("(?<=" + KATA + ")工(?![一-龠々])|(?<![一-龠々ぁ-んァ-ヺー\\d])工(?=" + KATA + ")"),
            Pattern.compile("(?<=" + KATA + ")口(?=" + KATA + "|$)"),
            Pattern.compile("(?<=" + KATA + ")二(?=" + KATA + ")"),
            Pattern.compile("(?<=" + KATA + ")卜|卜(?=" + KATA + ")"),
            Pattern.compile("(?<=" + KATA + ")一(?=" + KATA + ")"),
            Pattern.compile("ー(?=番|人前|品料|切れ|部屋)"),
            Pattern.compile("(?<=[キシチニヒミリギジヂビピ])ヤ(?=[ーンッベブ])"),
            Pattern.compile("(?<=[キシチニヒミリギジヂビピ])ユ(?=[ーン])"),
            Pattern.compile("(?<=[キシチニヒミリギジヂビピ])ヨ(?=[ーンッ])"),
            Pattern.compile("(?<=フ)エ(?=ア|リ|ス)"),
    };
    private static final String[] TWIN = {"カ", "タ", "エ", "ロ", "ニ", "ト", "ー", "一", "ャ", "ュ", "ョ", "ェ"};

    static String fixCharacters(String t) {
        StringBuilder sb = null;
        for (int i = 0; i < t.length(); i++) {
            int k = CHINESE.indexOf(t.charAt(i));
            if (k < 0) continue;
            if (sb == null) sb = new StringBuilder(t);
            sb.setCharAt(i, JAPANESE.charAt(k));
        }
        if (sb != null) t = sb.toString();
        for (int i = 0; i < TWINS.length; i++) t = TWINS[i].matcher(t).replaceAll(TWIN[i]);
        if (t.indexOf('税') >= 0) {
            t = TAX_EXCLUDED.matcher(t).replaceAll(m(t, "抜き") ? "税抜き" : "税抜");
            t = TAX_INCLUDED.matcher(t).replaceAll(m(t, "込み") ? "税込み" : "税込");
        }
        return t;
    }

    private static boolean m(String t, String s) { return t.contains("税" + s); }

    /** All lines of one photograph. A page with prices in 円 is a price list, there 290m is 290円; elsewhere 300m is a distance. */
    public static List<OcrEngine.Line> fix(List<OcrEngine.Line> lines) {
        int yen = 0;
        for (OcrEngine.Line l : lines) if (YEN.matcher(l.text).find()) yen++;
        List<OcrEngine.Line> out = new ArrayList<>(lines.size());
        for (OcrEngine.Line l : lines) {
            String t = fixCharacters(l.text);
            if (yen >= 2) t = NOT_YEN.matcher(t).replaceAll("$1円");
            out.add(t.equals(l.text) ? l : new OcrEngine.Line(l.box, t, l.confidence, l.vertical));
        }
        return out;
    }
}
