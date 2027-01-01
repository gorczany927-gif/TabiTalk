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

import java.util.ArrayList;
import java.util.List;

/**
 * TabiTalk: travel terminology hints for HY-MT1.5.
 *
 * HY-MT1.5 supports "terminology intervention": the prompt can list how specific terms must be
 * translated (template from the model card, https://huggingface.co/tencent/HY-MT1.5-1.8B):
 *
 * <pre>
 * 参考下面的翻译：
 * {source_term} 翻译成 {target_term}
 *
 * 将以下文本翻译为{target_language}，注意只需要输出翻译后的结果，不要额外解释：
 * {source_text}
 * </pre>
 *
 * Only the terms that actually appear in the text are added, so ordinary sentences keep the
 * short prompt (and its speed). Pure Java: unit-tested on the JVM.
 */
public final class TravelGlossary {
    /** Japanese term → Chinese rendering, for menus, shops, stations and receipts. */
    static final String[][] JA_TO_ZH = {
            {"お会計", "结账"},
            {"お勘定", "结账"},
            {"会計", "结账"},
            {"税込", "含税"},
            {"税抜", "不含税"},
            {"お冷", "冰水"},
            {"おしぼり", "湿毛巾"},
            {"取り皿", "小碟子"},
            {"お通し", "餐前小菜（收费）"},
            {"食券", "餐券"},
            {"卵", "鸡蛋"},          // allergens: single characters are not hinted from the menu dictionary
            {"のぞみ", "希望号"},
            {"ひかり", "光号"},
            {"こだま", "回声号"},
            {"止まり", "（终点站）"},
            {"指定席", "对号座（指定席）"},
            {"定食", "套餐"},
            {"単品", "单点"},
            {"大盛り", "大份"},
            {"並盛", "普通份"},
            {"飲み放題", "无限畅饮"},
            {"食べ放題", "自助餐（吃到饱）"},
            {"おかわり自由", "免费续"},
            {"店内", "堂食"},
            {"お持ち帰り", "外带"},
            {"テイクアウト", "外带"},
            {"レジ袋", "购物袋"},
            {"免税", "免税"},
            {"改札", "检票口"},
            {"乗り換え", "换乘"},
            {"乗換", "换乘"},
            {"各駅停車", "各站停车"},
            {"指定席", "对号座"},
            {"自由席", "自由席"},
            {"精算機", "补票机"},
            {"両替", "换零钱"},
            {"交番", "派出所"},
            {"お手洗い", "洗手间"},
            {"薬局", "药店"},
            {"チェックアウト", "退房"},
            {"チェックイン", "入住"},
            // menus
            {"冷奴", "凉拌豆腐"},
            {"枝豆", "毛豆"},
            {"唐揚げ", "日式炸鸡"},
            {"から揚げ", "日式炸鸡"},
            {"生姜焼き", "姜汁烧肉"},
            {"だし巻き", "日式高汤煎蛋卷"},
            {"焼き鳥", "烤鸡肉串"},
            {"刺身", "生鱼片"},
            {"お造り", "生鱼片拼盘"},
            {"味噌汁", "味噌汤"},
            {"赤だし", "红味噌汤"},
            {"茶碗蒸し", "日式蒸蛋"},
            {"天ぷら", "天妇罗"},
            {"ざるそば", "竹屉荞麦凉面"},
            {"かけうどん", "清汤乌冬面"},
            {"きつねうどん", "油豆腐乌冬面"},
            {"親子丼", "鸡肉滑蛋盖饭"},
            {"牛丼", "牛肉盖饭"},
            {"おにぎり", "饭团"},
            {"替え玉", "加面"},
            {"つけ麺", "蘸面"},
            {"餃子", "饺子"},
            {"ハイボール", "威士忌苏打"},
            {"日本酒", "日本清酒"},
            {"生ビール", "生啤酒"},
            {"品切れ", "售罄"},
            {"売り切れ", "售罄"},
            {"本日休業", "今日休息"},
            {"営業中", "营业中"},
            {"準備中", "准备中"},
            {"禁煙", "禁止吸烟"},
    };

    /** These win over the menu dictionary: a shorter or drier hint there used to change the meaning. */
    static final String[][] JA_FIRST = {
            {"フラッシュ撮影はご遠慮ください", "请勿使用闪光灯拍照"},
            {"フラッシュ撮影", "使用闪光灯拍照"},
            {"とりあえず生", "先来杯生啤酒"},
            {"ワンドリンク制", "每人至少点一杯饮料"},
            {"お下げして", "撤走餐具"},
            {"乗車券", "乘车票"},
            {"特急券", "特急票"},
            {"試着", "试穿"},
            {"並んでいる", "正在排队的"},
            {"ひったくり", "抢包、飞车抢夺"},
            {"のぼせ", "泡澡泡到头晕"},
            {"カッパ", "雨衣"},
            {"ハイオク", "高标号汽油（98号）"},
            {"レギュラー", "普通汽油（92号）"},
            {"おおきに", "谢谢"},
            {"なんぼ", "多少钱"},
            {"お賽銭", "香火钱"},
            {"試食", "试吃"},
            {"割り勘", "AA制"},
            {"お釣り", "找的零钱"},
            // round 7: loudspeakers and staff
            {"デッキ", "车厢连接处"}, {"運転を見合わせ", "暂停运行"}, {"運転見合わせ", "暂停运行"}, {"運休", "停运"}, {"振替輸送", "改乘其他线路的替代运送"}, {"再入場", "再次入场"},
            {"料金箱", "投币箱"}, {"運賃", "车费"}, {"お降りの際", "下车时"}, {"迷子のお知らせ", "寻找走失儿童的家长"}, {"熱くなって", "很烫"}, {"お熱い", "很烫"}, {"乗り越し", "坐过站"},
            {"開封後", "拆封后"}, {"お席", "座位"}, {"順路", "参观路线"}, {"安全バー", "安全压杆"}, {"駆け込み乗車", "赶在关门前冲上车"}, {"つり革", "吊环"}, {"始発から", "从首班车起"},
    };

    /** Menu-dictionary words that are something else inside a sentence; never given as hints there. */
    private static final java.util.Set<String> NOT_IN_SENTENCES = new java.util.HashSet<>(java.util.Arrays.asList(
            "いくら", "アイス", "一品", "中止", "食事", "カウンター", "押してください", "警報", "下り", "付き", "いり", "入り", "抜き",
            "締め", "ご案内", "受付", "期間", "増し", "タン", "たら", "変更", "交換", "2駐車場", "駐車場",
            "東京", "大阪", "京都", "横浜", "品川", "神戸", "奈良", "名古屋", "福岡", "札幌", "広島", "仙台", "上野", "新宿", "渋谷", "池袋"));

    /**
     * Words the newer model (Hy-MT3) translates better by itself: with a hint it follows the hint to the letter
     * (「こちらは2人前です」 → 这边是2人份). Set by the translator when that model is loaded.
     */
    public static volatile boolean modelKnowsPlainWords;
    private static final java.util.Set<String> PLAIN = new java.util.HashSet<>(java.util.Arrays.asList(
            "こちら", "あちら", "ご注文", "注文", "メニュー", "セット", "お飲み物", "ホット", "お召し上がり", "本日", "本日の", "朝食", "夕食", "昼食", "ランチ",
            "入浴", "平日", "服用", "服用してください", "温かい", "冷たい", "免税", "現金のみ", "ご利用いただけません", "ご利用いただけます", "使えません",
            "大雨のため", "強風のため", "貴重品", "女性専用車", "女性用", "クレジットカード", "再開", "小麦", "中古品", "次の停車駅", "次は", "タトゥー", "店内",
            "お願い", "お支払い", "お部屋", "お子様", "商品", "料金", "限定", "午後", "左側", "出口", "この先", "到着", "発車", "注意", "停止", "緊急", "お酒",
            "無料", "予約", "成分", "パスワード", "レストラン", "お知らせ", "まっすぐ", "お水", "タブレット", "地震", "火災", "エレベーター", "深夜", "宿泊",
            "最後", "おすすめ", "値引き", "90分", "120分", "60分", "30分", "行き", "眠気", "眠くなる", "アレルギー", "パスポート", "お決まり", "ライス", "辛さ"));

    /** Chinese term → Japanese rendering, for what a Chinese traveller typically says. */
    static final String[][] ZH_TO_JA = {
            {"我们两个人", "2人です"},
            {"香菜", "パクチー"},
            {"站台", "ホーム"},
            {"结账", "お会計"},
            {"买单", "お会計"},
            {"打包", "持ち帰り"},
            {"外带", "持ち帰り"},
            {"免税", "免税"},
            {"退税", "免税手続き"},
            {"换乘", "乗り換え"},
            {"检票口", "改札"},
            {"洗手间", "お手洗い"},
            {"厕所", "お手洗い"},
            {"派出所", "交番"},
            {"药店", "薬局"},
            {"湿毛巾", "おしぼり"},
            {"退房", "チェックアウト"},
            {"入住", "チェックイン"},
            {"坐过站", "乗り過ごす"},
            {"改签", "変更"},
            {"正品", "正規品"},
            {"闸机", "改札機"},
            {"车票", "切符"},
            {"充电宝", "モバイルバッテリー"},
            {"创可贴", "絆創膏"},
            {"去冰", "氷なし"},
            {"不要冰", "氷なし"},
            {"发票", "領収書"},
            {"排队", "列に並ぶ"},
            {"手机卡", "SIMカード"},
            {"电话卡", "SIMカード"},
            {"走散", "はぐれる"},
            {"不要放", "入れないでください"},
            {"别放", "入れないでください"},
            {"游乐项目", "アトラクション"},
            {"项目要排", "アトラクションに並ぶ時間"},
            {"落在", "置き忘れる"},
            // round 7
            {"投币储物柜", "コインロッカー"}, {"游乐设施", "アトラクション"}, {"没有反应", "反応しない"}, {"小碗", "小さなお椀"}, {"炸鸡", "唐揚げ"}, {"止泻的药", "下痢止め"},
            {"淀屋桥", "淀屋橋"}, {"心斋桥", "心斎橋"}, {"难波", "なんば"}, {"环球影城", "ユニバーサル・スタジオ・ジャパン"}, {"秋叶原", "秋葉原"}, {"道顿堀", "道頓堀"}, {"涩谷", "渋谷"}, {"黑门市场", "黒門市場"}, {"通天阁", "通天閣"},
            {"晴空塔", "東京スカイツリー"}, {"台场", "お台場"}, {"关西机场", "関西空港"}, {"御堂筋线", "御堂筋線"}, {"山手线", "山手線"}, {"未拆封", "未開封"}, {"没拆封", "未開封"},
            // round 6: words that came out wrong or were left out in everyday speech, and their neighbours
            {"后天", "明後日"}, {"大后天", "しあさって"}, {"前天", "一昨日"}, {"大蒜", "にんにく"}, {"蒜", "にんにく"}, {"芥末", "わさび"},
            {"放题", "食べ放題"}, {"饮料放题", "飲み放題"}, {"交通卡", "ICカード"}, {"葱", "ネギ"}, {"毛巾", "タオル"}, {"托运", "預け荷物に入れる"}, {"支付宝", "アリペイ"}, {"银联", "銀聯"},
            {"拉肚子的药", "下痢止め"}, {"止泻药", "下痢止め"}, {"拉肚子", "下痢"}, {"晕车药", "酔い止め"}, {"退烧药", "解熱剤"}, {"止痛药", "痛み止め"}, {"感冒药", "風邪薬"},
            {"礼物", "プレゼント"}, {"找的零钱", "お釣り"}, {"小票", "レシート"}, {"塑料袋", "レジ袋"}, {"门票", "チケット"}, {"背包", "バッグ"},
            {"充值", "チャージ"}, {"储物柜", "コインロッカー"}, {"寄存", "預ける"}, {"登机牌", "搭乗券"}, {"海关", "税関"}, {"打折", "割引"}, {"含税", "税込み"}, {"有货", "在庫がある"},
            {"手办", "フィギュア"}, {"扭蛋", "ガチャガチャ"}, {"限量", "限定"}, {"快速通票", "エクスプレスパス"}, {"快速票", "エクスプレスパス"}, {"押金", "デポジット"}, {"房卡", "カードキー"},
            {"转换插头", "変換プラグ"}, {"吹风机", "ドライヤー"}, {"前台", "フロント"}, {"双床", "ツイン"}, {"大床", "ダブルベッド"}, {"加床", "エキストラベッド"},
            {"末班车", "終電"}, {"首班车", "始発"}, {"靠窗", "窓側"}, {"靠过道", "通路側"}, {"后备箱", "トランク"}, {"对号座", "指定席"}, {"不对号", "自由席"}, {"几号线", "何線"}, {"哪条线", "何線"}, {"几号站台", "何番線"},
            {"续杯", "おかわり"}, {"拼桌", "相席"}, {"儿童椅", "子供用の椅子"}, {"婴儿车", "ベビーカー"}, {"尿布", "おむつ"}, {"尿不湿", "おむつ"}, {"热水", "お湯"}, {"生啤", "生ビール"}, {"中文菜单", "中国語のメニュー"},
            {"套餐", "セット"}, {"加热", "温める"}, {"收银台", "レジ"}, {"试衣间", "試着室"}, {"保质期", "賞味期限"}, {"队尾", "最後尾"}, {"整理券", "整理券"}, {"寄到", "送る"}, {"快递", "宅配便"},
    };

    private static final String[][] ZH_ALL = joined(ZH_TO_JA, TravelWords.ZH_JA, TravelPhrases.ZH_JA), JA_ALL = joined(JA_TO_ZH, TravelWords.JA_ZH, TravelPhrases.JA_ZH);

    /** The first table wins where both have a word. */
    private static String[][] joined(String[][]... tables) {
        java.util.LinkedHashMap<String, String[]> all = new java.util.LinkedHashMap<>();
        for (String[][] t : tables) for (String[] e : t) all.putIfAbsent(e[0], e);
        return all.values().toArray(new String[0][]);
    }

    private static final java.util.Map<String, String> JA_WORDS = new java.util.HashMap<>();
    static { for (String[] e : TravelWords.JA_ZH) JA_WORDS.put(e[0], e[1]); }

    /** The Chinese of a word of the travel list when it stands alone, or null. */
    public static String wordOf(String japanese) { return JA_WORDS.get(japanese); }

    private static final java.util.regex.Pattern SHORT_NUMBER = java.util.regex.Pattern.compile("([一二两三四五六七八九])(万|千|百)([一二三四五六七八九])(?![十百千万点号楼层个月])");

    /**
     * Words of everyday speech put the way they are written, before the model sees them: 一千二 is 1200, 借过 asks people to
     * make way, a 包 one carries is a 背包, and medicine is not eaten in Japanese.
     */
    static String spokenChinese(String t) {
        t = SpokenChinese.plain(t);
        java.util.regex.Matcher m = SHORT_NUMBER.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            int a = m.group(1).equals("两") ? 2 : "〇一二三四五六七八九".indexOf(m.group(1)), b = "〇一二三四五六七八九".indexOf(m.group(3));
            int unit = m.group(2).equals("万") ? 10000 : m.group(2).equals("千") ? 1000 : 100;
            m.appendReplacement(sb, Integer.toString(a * unit + b * unit / 10));
        }
        t = m.appendTail(sb).toString();
        t = t.replaceAll("借过一?下?", "请让我过去一下").replaceAll("找错钱了?|钱找错了|找错了钱", "找的零钱不对").replaceAll("送人的|要送人", "是送人的礼物")
                .replaceAll("微信(支付)?(?=付|支|吗|扫码|行|可以|结|买|，|。|？|$)(付款|扫码)?", "WeChat Pay")
                .replaceAll("(?<![信用交通银行房门手机会员礼品贺])卡里", "交通卡里").replaceAll("不用找(了|钱了?|零)?(?=$|，|。|！)", "零钱不用找给我了").replaceAll("(麻烦|请)?让一让|(麻烦|请)让一下", "请让我过去一下").replaceAll("里头", "里面").replaceAll("包不包(在里面|含在内)?", "包含在内吗")
                .replaceAll("(?<![面书钱红打沙荷手背挎一二两三四五六七八九十几个小大腰豆汤肉])包(?=(可以|能|要|太|放|丢|落|忘|在|被|是|很|得|坏|带|不能))", "背包").replaceAll("(我|他|她|这|那)的包(?![子装括含])", "$1的背包")
                .replaceAll("(?<![门车机船彩钞发邮选小张指席座程月])票(?=(丢|没|找不|在|弄|能|可以|买|多少|怎么|要|是|，))", "门票");
        t = t.replaceAll("(寄存|存放?|放)(行李|东西|箱子|包)的(柜子|箱子)", "投币储物柜").replaceAll("(交通卡|西瓜卡|车票|票)(刷不(出来|了|上|过去?)|刷了没反应)", "$1在闸机上刷了没有反应")
                .replaceAll("(左转|右转|拐弯|路口)就停(?!车)", "$1以后马上停车").replaceAll("放在?(.{1,6})忘(了拿|记拿)了?", "忘在$1");
        if (t.matches("(?s).*项目.*(小孩|孩子|多高|身高|排队|排多久|要排|刺激|淋湿|坐|玩).*|(?s).*(小孩|孩子|排队|刺激|淋湿|玩|坐).*项目.*")) t = t.replaceAll("(?<!游乐)项目", "游乐设施");
        if (t.matches("(?s).*(药|怀孕|孕妇|哺乳|片|粒|胶囊|空腹|饭前|饭后).*")) t = t.replaceAll("能吃(?=吗|么|$|，|。|？)", "能服用").replaceAll("(一天|一次|每天|每次)吃", "$1服用").replaceAll("怎么吃(?=$|，|。|？)", "怎么服用");
        if (t.matches("(?s).*(身高|厘米|一米|过山车|项目|孩子多高).*")) t = t.replaceAll("(能|可以)坐(?=吗|么|$|，|。|？|得|不)", "$1乘坐");
        return t;
    }

    private static final java.util.regex.Pattern METRES = java.util.regex.Pattern.compile("(?<![0-9〇一二两三四五六七八九十百千.])([1一])米([0-9〇一二三四五六七八九]{1,2})(?![0-9〇一二三四五六七八九十百千]|米|左右的?距离|远|外|处|开外)");

    /** 一米一 is a height, 110厘米: the model read it as "1 metre 1". */
    static String heights(String chinese) {
        java.util.regex.Matcher m = METRES.matcher(chinese);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String d = m.group(2);
            int v = 0;
            for (char c : d.toCharArray()) v = v * 10 + (c <= '9' ? c - '0' : "〇一二三四五六七八九".indexOf(c));
            m.appendReplacement(sb, (100 + (d.length() == 1 ? v * 10 : v)) + "厘米");
        }
        return m.appendTail(sb).toString();
    }

    /** Extra Japanese → Chinese hints (the photo screen's menu dictionary), set when it is loaded. */
    public static volatile java.util.function.Function<String, List<String[]>> extraJaZh;

    private TravelGlossary() {}

    /** Language codes may be ISO 639-1 ("zh", "ja") or ISO 639-3 ("zho", "jpn", "zho-TWN"). */
    static boolean isChinese(String code) {
        return code != null && code.startsWith("zh");
    }

    /** Simplified Chinese only: the glossary's Chinese terms are simplified characters. */
    static boolean isSimplifiedChinese(String code) {
        return code != null && (code.equals("zh") || code.equals("zho") || code.equals("zh-CN") || code.equals("zho-CHN"));
    }

    static boolean isJapanese(String code) {
        return code != null && (code.startsWith("ja") || code.startsWith("jpn"));
    }

    /**
     * Sentences AppTranslator retries without hints (a hint made the model drop a number). A set, so retries on
     * two screens at once don't undo each other; the prompt is built on the translator's own thread.
     */
    public static final java.util.Set<String> noHintsFor = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final java.util.regex.Pattern DIGITS_BEFORE = java.util.regex.Pattern.compile("([0-9０-９]+)$");

    /**
     * 「2番線」 with the hint 番線→号站台 came out as 号站台 without the 2: a hint on a counter is given with the
     * number in front, 2番線 → 2号站台, for every number that stands right before it.
     */
    static List<String[]> withNumbers(String text, List<String[]> terms) {
        List<String[]> out = new ArrayList<>();
        for (String[] t : terms) {
            List<String[]> expanded = new ArrayList<>();
            for (int i = text.indexOf(t[0]); i >= 0; i = text.indexOf(t[0], i + 1)) {
                java.util.regex.Matcher m = DIGITS_BEFORE.matcher(text.substring(0, i));
                if (m.find() && !t[1].isEmpty() && !Character.isDigit(t[1].charAt(0))) {
                    String[] e = {m.group(1) + t[0], m.group(1) + t[1]};
                    boolean dup = false;
                    for (String[] x : expanded) if (x[0].equals(e[0])) dup = true;
                    if (!dup) expanded.add(e);
                }
            }
            if (expanded.isEmpty()) out.add(t); else out.addAll(expanded);
        }
        return out.size() > 6 ? out.subList(0, 6) : out;
    }

    private static final java.util.regex.Pattern TERMINUS = java.util.regex.Pattern.compile("([\\p{IsHan}\\p{IsKatakana}ー]+)止まり");

    /** A traffic light to walk past, not the railway signal of 信号故障 or 信号確認. */
    private static final java.util.regex.Pattern SIGNAL = java.util.regex.Pattern.compile("信号(?=を|の手前|の先|のところ|のある|の角|が青|が赤|機)|つ目の信号");
    /** 前から3両目: the third car, not "the former third". */
    private static final java.util.regex.Pattern CAR = java.util.regex.Pattern.compile("前から([0-9一二三四五六七八九十]+)両目");
    private static final java.util.regex.Pattern CHANGED_TO = java.util.regex.Pattern.compile("([0-9]{1,3})番(線|ホーム|搭乗口|ゲート)?から([0-9]{1,3})番(?:線|ホーム|搭乗口|ゲート)?(?:に|へ)(?:変わ|変更|なり)(?:って|りまし|いたしまし|しまし)?(?:た)?");
    private static final java.util.regex.Pattern STILL = java.util.regex.Pattern.compile("あと([0-9]{1,3})(?:センチ|cm|㎝)");
    private static final java.util.regex.Pattern ALL_OF = java.util.regex.Pattern.compile("([0-9０-９]+)枚とも");

    /**
     * Hints built from a pattern rather than a word: 「京都止まり」 (the train ends at Kyoto) came out as
     * "stops at Kyoto", so it is given as 开往京都（京都是终点站）.
     */
    static List<String[]> withPatterns(String text, List<String[]> terms) {
        List<String[]> out = new ArrayList<>();
        java.util.regex.Matcher m = TERMINUS.matcher(text);
        while (m.find()) {
            String place = m.group(1);
            if (place.endsWith("駅") && place.length() == 2) { out.add(new String[]{place + "止まり", "本站是终点站，不再前进"}); continue; }    // 当駅止まり
            out.add(new String[]{place + "止まり", "开往" + place + "（" + place + "是终点站）"});
        }
        m = CAR.matcher(text);
        if (m.find()) out.add(new String[]{m.group(), "从前面数第" + kanjiNumbersToDigits(m.group(1) + "人").replace("人", "") + "节车厢"});
        m = CHANGED_TO.matcher(text);      // 8番から15番に変わりました came out as "gates 8 to 15"
        if (m.find()) out.add(new String[]{m.group(), "从" + m.group(1) + "号改为" + m.group(3) + "号"});
        m = STILL.matcher(text);
        if (m.find()) out.add(new String[]{m.group(), "还差" + m.group(1) + "厘米"});
        m = SIGNAL.matcher(text);
        if (m.find()) out.add(new String[]{"信号", "红绿灯"});
        m = ALL_OF.matcher(text);
        if (m.find()) out.add(new String[]{m.group(), m.group(1) + "张都"});
        out.addAll(JapanesePatterns.hints(text));
        if (out.isEmpty()) return terms;
        int own = out.size();
        for (String[] t : terms) {
            boolean covered = t[0].equals("止まり");
            for (int i = 0; i < own; i++) covered |= out.get(i)[0].contains(t[0]) || t[0].contains(out.get(i)[0]);
            if (!covered && out.size() < 6) out.add(t);
        }
        return out;
    }

    /** Returns the glossary entries whose source term appears in {@code text}, longest terms first, no duplicates. */
    public static List<String[]> termsFor(String text, String srcLanguage, String tgtLanguage) {
        List<String[]> result = new ArrayList<>();
        if (text == null || srcLanguage == null || tgtLanguage == null) {
            return result;
        }
        String[][] table;
        if (isJapanese(srcLanguage) && isSimplifiedChinese(tgtLanguage)) {
            table = JA_ALL;
        } else if (isSimplifiedChinese(srcLanguage) && isJapanese(tgtLanguage)) {
            table = ZH_ALL;
        } else {
            return result;
        }
        List<String[]> candidates = new ArrayList<>(java.util.Arrays.asList(table));
        java.util.function.Function<String, List<String[]>> extra = extraJaZh;
        if (extra != null && table == JA_ALL) candidates.addAll(0, extra.apply(text));
        if (table == JA_ALL) candidates.addAll(0, java.util.Arrays.asList(JA_FIRST));
        candidates.sort((a, b) -> b[0].length() - a[0].length());
        for (String[] entry : candidates) {
            if (result.size() >= 6) break;
            if (NOT_IN_SENTENCES.contains(entry[0]) || modelKnowsPlainWords && (table == JA_ALL ? PLAIN.contains(entry[0]) || KnownWords.JA.contains(entry[0]) : KnownWords.ZH.contains(entry[0]))
                    || !text.contains(entry[0]) || !isFirst(entry) && !standsAlone(text, entry[0])) {
                continue;
            }
            boolean coveredByLonger = false;
            for (String[] chosen : result) {
                if (chosen[0].contains(entry[0]) || chosen[0].equals(entry[0])) {  // e.g. 会計 inside お会計
                    coveredByLonger = true;
                    break;
                }
            }
            if (!coveredByLonger) {
                result.add(entry);
            }
        }
        return result;
    }

    /**
     * True when {@code term} occurs as a word of its own. たら (cod) is not in 曲がったら, いか (squid) not in いかがですか,
     * タン (tongue) not in ボタン or スタンプ: a word in one kana script must not continue in the same script.
     */
    static boolean standsAlone(String text, String term) {
        int kind = kana(term);
        for (int i = text.indexOf(term); i >= 0; i = text.indexOf(term, i + 1)) {
            if (kind == 0) return true;
            char before = i == 0 ? ' ' : text.charAt(i - 1), after = i + term.length() >= text.length() ? ' ' : text.charAt(i + term.length());
            if (kind == 2) {
                if (!isKatakana(before) && !isKatakana(after)) return true;
            } else {
                // 出たら, 見たら: after a kanji a short hiragana word is the ending of a verb
                boolean start = !isHiragana(before) && !(term.length() <= 2 && before >= '一' && before <= '鿿') || "のとやはがをにもでか".indexOf(before) >= 0 || term.length() >= 3 && "たいな".indexOf(before) >= 0;
                boolean end = !isHiragana(after) || "のとやはをにもで".indexOf(after) >= 0 || term.length() >= 4 || term.length() == 3 && "かなだじ".indexOf(after) >= 0;
                if (start && end) return true;
            }
        }
        return false;
    }

    private static boolean isFirst(String[] entry) {
        for (String[] f : JA_FIRST) if (f == entry) return true;
        return false;
    }

    /** 1: only hiragana, 2: only katakana, 0: anything else (kanji mark their own edges). */
    private static int kana(String s) {
        boolean h = true, k = true;
        for (int i = 0; i < s.length(); i++) { h &= isHiragana(s.charAt(i)); k &= isKatakana(s.charAt(i)); }
        return h ? 1 : k ? 2 : 0;
    }
    private static boolean isHiragana(char c) { return c >= 'ぁ' && c <= 'ゖ'; }
    private static boolean isKatakana(char c) { return c >= 'ァ' && c <= 'ヺ' || c == 'ー'; }

    private static final java.util.regex.Pattern KANJI_COUNT = java.util.regex.Pattern.compile(
            // a kanji number right before a counter: 三十分, 二時間, 五百円, 二階, 三名…
            // Not 一時 (いちじ, "for a while"), not 十分 alone (じゅうぶん, "enough") unless 前/後/以内… follows.
            "([一二三四五六七八九十百千]+)(?=(番線|番のりば|番乗り場|番出口|号車|号室|号線|分前|分後|分以内|分ほど|分程度|分間|分|時間|時半|時|円|人|名|個|階|日間|日|回|枚|本|杯|歳|泊|件|年|か月|ヶ月|ケ月|週間))");

    /**
     * HY-MT reads kanji numbers badly (「閉店の三十分前」 came out as 打烊前三分钟), so numbers written in
     * kanji before a counter are given to it as digits. Words that only look like numbers stay.
     */
    public static String kanjiNumbersToDigits(String text) {
        return kanjiNumbersToDigits(text, java.util.Collections.emptyList());
    }

    private static final java.util.regex.Pattern PM_HOUR = java.util.regex.Pattern.compile("午後([0-9]{1,2})時");

    public static String kanjiNumbersToDigits(String text, java.util.List<String> keepWhole) {
        boolean[] keep = new boolean[text.length()];
        for (String k : keepWhole) {
            if (k.isEmpty()) continue;
            for (int i = text.indexOf(k); i >= 0; i = text.indexOf(k, i + 1)) for (int j = i; j < i + k.length(); j++) keep[j] = true;
        }
        java.util.regex.Matcher m = KANJI_COUNT.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String num = m.group(1), counter = m.group(2);
            String replacement = num;
            boolean bareJuubun = num.equals("十") && counter.equals("分") && !text.substring(m.end()+1).matches("(?s)(くらい|ぐらい|ごろ|頃|で(着|行|つき|終|戻|来)|かかり|かかる|遅れ|待).*");
            boolean clock = m.start() >= 2 && (text.startsWith("午前", m.start() - 2) || text.startsWith("午後", m.start() - 2));
            boolean ichiji = num.equals("一") && counter.equals("時") && !clock;
            boolean kept = false;
            for (int j = m.start(); j < m.end(1); j++) kept |= keep[j];
            boolean prevIsKanjiNumber = m.start() > 0 && "一二三四五六七八九十百千万".indexOf(text.charAt(m.start() - 1)) >= 0;
            if (!bareJuubun && !ichiji && !prevIsKanjiNumber && !kept) {
                long v = parseKanji(num);
                if (v > 0) replacement = Long.toString(v);
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        // 「午後3時」 came out as 上午3点; the 24-hour clock is not misread
        java.util.regex.Matcher pm = PM_HOUR.matcher(sb.toString());
        StringBuffer out = new StringBuffer();
        while (pm.find()) {
            int h = Integer.parseInt(pm.group(1));
            pm.appendReplacement(out, h >= 1 && h <= 11 ? (h + 12) + "時" : pm.group(0));
        }
        pm.appendTail(out);
        return out.toString();
    }

    private static long parseKanji(String s) {
        long total = 0, cur = 0;
        for (char ch : s.toCharArray()) {
            int d = "〇一二三四五六七八九".indexOf(ch);
            if (d >= 0) { cur = cur * 10 + d; continue; }
            int unit = ch == '十' ? 10 : ch == '百' ? 100 : ch == '千' ? 1000 : 0;
            if (unit == 0) return -1;
            total += (cur == 0 ? 1 : cur) * unit;
            cur = 0;
        }
        return total + cur;
    }

    /** Said before the sentence when a second wording is wanted: it makes the model hear a traveller, not a text. */
    static final String SCENE_FROM_ZH = "中国游客在日本旅行，正在和日本的店员、站员或路人当面说话。下面是游客说的一句口语。";
    static final String SCENE_FROM_JA = "中国游客在日本旅行。下面是日本的店员、站员或路人对游客说的话，或者广播、告示。";

    public static String buildHyUserPrompt(String text, String srcLanguage, String tgtLanguage, String tgtLangZhName, String tgtLangEnName) {
        Ask a = new Ask(text, srcLanguage, tgtLanguage);
        a.toNameZh = tgtLangZhName;
        a.toNameEn = tgtLangEnName;
        for (String t : noHintsFor) if (t.contains(text)) { a.noHints = true; break; }   // the translator may hand over one sentence of a longer text
        return prompt(a);
    }

    private static String toName(Ask a) {
        // "中文" alone makes HY-MT sometimes answer in both scripts ("營業時間 /营业时间")
        if (isSimplifiedChinese(a.to)) return "简体中文";
        String n = a.toNameZh != null ? a.toNameZh : isJapanese(a.to) ? "日语" : isChinese(a.to) ? "中文" : a.to;
        // a traveller speaks to staff: polite です/ます form (「我的护照丢了」 came out as なくなってしまった)
        return isChinese(a.from) && isJapanese(a.to) ? n + "（用です・ます礼貌体）" : n;
    }

    /** What stands in front of everything that changes with the sentence: the turns before it, or the scene. */
    private static String opening(Ask a) {
        String s = a.plainScene ? (isChinese(a.from) ? SCENE_FROM_ZH : SCENE_FROM_JA) + "\n" : "";
        if (!a.context.isEmpty()) s += a.context.trim() + "\n";
        return s.isEmpty() ? "" : s + "\n";
    }

    private static String instruction(Ask a, boolean opened) {
        return opened ? "参考上面的信息，把下面的文本翻译成" + toName(a) + "，注意不需要翻译上文，也不要额外解释：\n"
                : "将以下文本翻译为" + toName(a) + "，注意只需要输出翻译后的结果，不要额外解释：\n";
    }

    /** Length of the part of {@link #prompt} that does not depend on the sentence; 0 when there is none worth keeping. */
    static int commonBeginning(Ask a) {
        if (!isChinese(a.from) && !isChinese(a.to)) return 0;
        String o = opening(a);
        return (o + instruction(a, !o.isEmpty())).length();
    }

    /**
     * Builds the user part of the HY-MT prompt (without the special tokens) after the templates of the model card.
     * When Chinese is one of the two languages the Chinese template is used (recommended for ZH⇄XX), otherwise the
     * English one. What was said before comes first, so that it is computed once for all that follows.
     */
    public static String prompt(Ask a) {
        String text = a.text;
        if (!isChinese(a.from) && !isChinese(a.to)) {
            return "Translate the following segment into " + (a.toNameEn != null ? a.toNameEn : isJapanese(a.to) ? "Japanese" : a.to) + ", without additional explanation.\n\n" + text;
        }
        boolean spoken = isChinese(a.from);
        if (spoken && isJapanese(a.to)) text = spokenChinese(text);
        if (isJapanese(a.from) && isChinese(a.to)) text = SpokenJapanese.plain(text);
        List<String[]> terms = a.noHints ? new ArrayList<>() : termsFor(text, a.from, a.to);
        if (isJapanese(a.from)) {
            // numbers inside a dictionary term (「お一人様一点限り」) keep their kanji, so the term still matches
            java.util.List<String> keep = new java.util.ArrayList<>();
            java.util.Map<String, String> discounts = Discounts.inJapanese(text);
            keep.addAll(discounts.keySet());
            for (String[] t : terms) keep.add(t[0]);
            text = kanjiNumbersToDigits(text, keep);
            terms = withNumbers(text, terms);
            if (!a.noHints) terms = withPatterns(text, terms);
            if (isSimplifiedChinese(a.to)) terms = withDiscounts(terms, discounts);   // also without the word list: this is arithmetic
        }
        if (spoken) {
            text = heights(text);
            if (isJapanese(a.to)) terms = withDiscounts(terms, Discounts.inChinese(text));
        }
        String opening = opening(a);
        StringBuilder sb = new StringBuilder(opening);
        if (!terms.isEmpty()) {
            sb.append("参考下面的翻译：\n");
            for (String[] term : terms) sb.append(term[0]).append(" 翻译成 ").append(term[1]).append('\n');
            sb.append('\n');
        }
        sb.append(instruction(a, !opening.isEmpty()));
        if (terms.isEmpty() && opening.isEmpty()) sb.append('\n');
        return sb.append(text).toString();
    }

    private static List<String[]> withDiscounts(List<String[]> terms, java.util.Map<String, String> discounts) {
        if (discounts.isEmpty()) return terms;
        List<String[]> out = new ArrayList<>();
        for (java.util.Map.Entry<String, String> d : discounts.entrySet()) out.add(new String[]{d.getKey(), d.getValue()});
        for (String[] t : terms) {
            boolean same = false;
            for (String k : discounts.keySet()) same |= k.contains(t[0]) || t[0].contains(k);
            if (!same && out.size() < 6) out.add(t);
        }
        return out;
    }
}
