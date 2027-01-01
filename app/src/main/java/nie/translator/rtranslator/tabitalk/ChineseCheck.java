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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Is the Chinese clean? The model sometimes writes 時間 for 时间, doubles a word (境内内), leaves kana standing or stops in the middle
 * (因此 请勿。). What a rule can mend is mended; the rest is reported so that the sentence is tried once more. Plain Java.
 */
public final class ChineseCheck {
    private ChineseCheck() { }

    private static final String OLD = "時間長開關門車東語說話請問過還對這個們來為見貴買賣錢銀飯館廳廁場氣熱電話號碼線紅綠藍黃齡歲顧處費發廣應響機樓層內區單雙張餐廳點鐘預約訂記錄證簽護檢驗辦務員醫藥痛頭腦髮頸臉眼睛麼樣種類辣鹹鮮魚雞鴨豬貝麵條湯圓麥廚師傅書寫讀聽覺學習題難輕鬆緊閉節約總統計劃變換選擇釋確認誤錯離遠進運動靜優惠減價額積滿無論將當後會與從邊裡遲遊戲樂園園區劇場務實際標準僅須勿擔壞斷續繼續紙幣幾階電梯聯絡網絡設備環境禮貌衛潔淨濕乾燥溫濃淡鹽糖醬純釀搭乘陸軍飛機場終於們";
    private static final String NEW = "时间长开关门车东语说话请问过还对这个们来为见贵买卖钱银饭馆厅厕场气热电话号码线红绿蓝黄龄岁顾处费发广应响机楼层内区单双张餐厅点钟预约订记录证签护检验办务员医药痛头脑发颈脸眼睛么样种类辣咸鲜鱼鸡鸭猪贝面条汤圆麦厨师傅书写读听觉学习题难轻松紧闭节约总统计划变换选择释确认误错离远进运动静优惠减价额积满无论将当后会与从边里迟游戏乐园园区剧场务实际标准仅须勿担坏断续继续纸币几阶电梯联络网络设备环境礼貌卫洁净湿干燥温浓淡盐糖酱纯酿搭乘陆军飞机场终于们";
    private static final java.util.Map<Character, Character> SIMPLE = new java.util.HashMap<>();
    static {
        for (int i = 0; i < OLD.length(); i++) if (OLD.charAt(i) != NEW.charAt(i)) SIMPLE.put(OLD.charAt(i), NEW.charAt(i));
        String more = "円元駅站売卖読读気气円元広广検检込入働动図图圏圈売卖変变実实対对帰归広广弁便徳德応应戻回払付択择拝拜挙举数数斎斋暁晓暦历楽乐歩步歯齿残残毎每沢泽浅浅涙泪温温満满焼烧犠牺獣兽瓶瓶画画県县砕碎禅禅稲稻穂穗竜龙粋粹経经絵绘続续総总緑绿縁缘縄绳繊纤聴听脳脑臓脏芸艺茎茎荘庄蔵藏薬药覚觉観观訳译証证豊丰買买賛赞転转軽轻辞辞辺边逓递遅迟郷乡酔醉釈释鉄铁銭钱鋳铸錬炼録录関关険险随随隠隐難难霊灵頼赖顕显騒骚験验髄髓鶏鸡麺面黒黑島岛橋桥鳥鸟鐵铁雑杂剤剂歳岁様样発发図图説说録录験验営营価价児儿冊册処处勧劝医医厳严収收団团圧压塁垒壱壹壌壤奨奖専专将将悪恶戦战拡扩拠据揺摇摂摄敗败斉齐栄荣桜樱検检権权毀毁涼凉済济滝泷漢汉災灾為为焙焙煙烟猟猎瑠瑠療疗監监矯矫礎础種种窓窗競竞節节約约級级紹绍細细終终組组結结絶绝給给統统継继維维網网綿绵緊紧編编縮缩織织職职膚肤興兴舗铺艶艳荷荷葉叶補补製制複复規规視视計计討讨訪访設设許许診诊評评詞词試试詳详誠诚諸诸講讲謝谢識识議议護护負负財财責责貯贮費费資资質质購购贈赠軟软輪轮輸输農农適适遺遗郵邮鑑鉴針针釣钓銘铭鋭锐鍋锅鍵键鎖锁鏡镜閲阅陳陈陽阳隊队雲云項项順顺預预領领類类願愿飲饮飼饲飾饰養养駐驻駆驱駄驮騎骑魚鱼鮮鲜鯛鲷鰻鳗麦麦";
        for (int i = 0; i + 1 < more.length(); i += 2) if (more.charAt(i) != more.charAt(i + 1)) SIMPLE.putIfAbsent(more.charAt(i), more.charAt(i + 1));
        SIMPLE.remove('円'); SIMPLE.remove('込'); SIMPLE.remove('駅'); SIMPLE.remove('戻'); SIMPLE.remove('払'); SIMPLE.remove('働');   // those are Japanese words, not old forms
    }

    private static final Pattern DOUBLED = Pattern.compile("([\\p{IsHan}]{2,6})\\1(?![\\p{IsHan}]?\\1)");
    private static final Pattern SIDE_TWICE = Pattern.compile("([内外里中])\\1");
    private static final Pattern HOUR = Pattern.compile("(?<![0-9])([01]?[0-9]|2[0-4])时(?!间|限|段|长|候|速|区|常|刻)");

    /** Mends what needs no thinking. */
    static String mend(String japanese, String chinese) {
        StringBuilder sb = new StringBuilder(chinese.length());
        for (int i = 0; i < chinese.length(); i++) {
            char c = chinese.charAt(i);
            Character s = SIMPLE.get(c);
            sb.append(s == null ? c : s);
        }
        String z = sb.toString();
        z = SIDE_TWICE.matcher(z).replaceAll("$1");
        Matcher m = DOUBLED.matcher(z);
        StringBuffer out = new StringBuffer();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(m.group(1).length() >= 3 ? m.group(1) : m.group()));   // 考虑考虑 is fine, 请注意请注意 is not
        z = m.appendTail(out).toString();
        z = HOUR.matcher(z).replaceAll("$1点");                    // 16时20分 → 16点20分
        z = z.replaceAll("(?<=[0-9])[ ]?[円圆](?![形圈环])", "日元");
        z = z.replace("。。", "。").replace("，，", "，").replace("，。", "。").replace("请请", "请").replace("日元日元", "日元").replace("日元元", "日元");
        return nie.translator.rtranslator.voice_translation.neural_networks.translation.Discounts.mend(japanese, z);
    }

    private static final Pattern KANA = Pattern.compile("[ぁ-ゖ]{1,}|[ァ-ヺー]{2,}");
    private static final Pattern CUT_OFF = Pattern.compile("(请勿|请|因此|所以|但是|如果|关于|以及|或者|并且|，|、|：)[。！.]?$");
    private static final Pattern JA_NO = Pattern.compile("ません(?!か|でしょうか)|ないで(?!しょう)|なく(?!て(は|も))|できかね|いたしかね|かねます|禁止|不可|ご遠慮|お控え|お断り|以外|でないと|なければ|ないと|のみ|限り|無し|なし(?!ゃ)|ダメ|だめ|無理");
    private static final Pattern ZH_NO = Pattern.compile("不|没|无|未|勿|别|禁|谢绝|以外|除|只|仅|限|拒|否则|才|免|停|难以|缺|非|之前|为止|到|空|少|错|差|满|完|售罄|结束|取消|避免|谨慎|少量|请.{0,4}后");

    private static final String[][] ALLERGENS = {{"小麦", "小麦"}, {"卵|玉子|たまご", "蛋"}, {"乳(?!液|児|幼|酸)|ミルク", "奶|乳"}, {"そば(?!に|で|の席|へ)|蕎麦", "荞麦"}, {"落花生|ピーナッツ", "花生"}, {"えび|エビ|海老", "虾"}, {"(?<![一-龥ぁ-ん])かに|カニ|蟹", "蟹"},
            {"くるみ|クルミ", "核桃"}, {"アーモンド", "杏仁|扁桃"}, {"カシューナッツ", "腰果"}, {"大豆", "大豆|黄豆"}, {"ごま|ゴマ|胡麻", "芝麻"}, {"さば|サバ|鯖", "鲭|青花"}, {"(?<![一-龥ぁ-ん])いか(?!が|に|な)|イカ", "鱿|墨鱼|乌贼|枪乌"}, {"鶏肉", "鸡"}, {"豚肉", "猪"}, {"牛肉", "牛"}, {"ゼラチン", "明胶"}, {"アルコール|酒", "酒"}};
    private static final Pattern INGREDIENTS = Pattern.compile("アレルギ|アレルゲン|含み|含ま|含む|含有|混入|原材料|原料|使用して|成分");

    /** Names of a list of ingredients that the Chinese does not hold: the one left out may be the dangerous one. */
    static java.util.List<String> missingAllergens(String japanese, String chinese) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!INGREDIENTS.matcher(japanese).find()) return out;
        for (String[] a : ALLERGENS) if (Pattern.compile(a[0]).matcher(japanese).find() && !Pattern.compile(a[1]).matcher(chinese).find()) out.add(a[1].split("\\|")[0].replace("蛋", "鸡蛋").replace("奶", "牛奶"));
        return out;
    }

    /** Words of an emergency: a translation without them is no help. */
    private static final Pattern[][] IN_NEED = need("火傷|やけど(?=を|に注意)", "烫|烧伤|灼伤", "骨折", "骨折|骨头", "アレルギー", "过敏", "救急車", "急救|救护车|120|119", "警察", "警|派出所|110", "火事|火災", "火",
            "地震", "地震", "津波", "海啸", "避難", "避难|疏散|撤离|逃生|紧急出口|安全出口", "意識", "意识|昏迷|知觉|清醒", "妊娠|妊婦", "孕");
    private static Pattern[][] need(String... s) {
        Pattern[][] out = new Pattern[s.length / 2][];
        for (int i = 0; i < out.length; i++) out[i] = new Pattern[]{Pattern.compile(s[2 * i]), Pattern.compile(s[2 * i + 1])};
        return out;
    }

    /** What is wrong with a Chinese translation, or null: a second try is worth it. */
    static String wrong(String japanese, String chinese) {
        String z = chinese.trim();
        if (z.isEmpty()) return "空";
        Matcher k = KANA.matcher(z);
        int kana = 0;
        while (k.find()) kana += k.group().length();
        if (kana > 0 && !(z.contains("「") || z.contains("“") || z.contains("『")) || kana > 6) return "假名";
        if (CUT_OFF.matcher(z).find() && !CUT_OFF.matcher(japanese.trim()).find()) return "没说完";
        if (nie.translator.rtranslator.voice_translation.neural_networks.translation.Discounts.lost(japanese, z)) return "折扣";
        if (JA_NO.matcher(japanese).find() && !ZH_NO.matcher(z).find()) return "否定";
        if (!missingAllergens(japanese, z).isEmpty()) return "过敏原";
        for (Pattern[] p : IN_NEED) if (p[0].matcher(japanese).find() && !p[1].matcher(z).find()) return "要紧的词";
        int s = japanese.codePointCount(0, japanese.length()), o = z.codePointCount(0, z.length());
        if (s >= 24 && o * 4 < s) return "太短";
        if (o > 3 * s + 12) return "太长";
        return null;
    }
}
