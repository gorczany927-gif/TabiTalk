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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chinese as it is spoken, put the way it is written, before the model sees it. The model knows the dictionary meaning of a
 * word and translates 回头发给您 as hair, 倒车 as driving backwards and 老板 as the boss. Every rule has a neighbour it must leave
 * alone (回头路, 倒车镜, 我老板): those are in the tests. Plain Java.
 */
public final class SpokenChinese {
    private SpokenChinese() { }

    private static final class Rule {
        final Pattern from; final String to; final Pattern onlyWith, notWith;
        Rule(String from, String to, String onlyWith, String notWith) {
            this.from = Pattern.compile(from); this.to = to;
            this.onlyWith = onlyWith == null ? null : Pattern.compile(onlyWith); this.notWith = notWith == null ? null : Pattern.compile(notWith);
        }
    }

    private static final List<Rule> RULES = new ArrayList<>();
    private static void rule(String from, String to) { rule(from, to, null, null); }
    private static void rule(String from, String to, String onlyWith, String notWith) {
        try {
            RULES.add(new Rule(from, to, onlyWith, notWith));
        } catch (java.util.regex.PatternSyntaxException e) {
            // Android's own reader of expressions refuses some that Java takes (ci/icu_patterns.py finds them): one rule less, not no translation
        }
    }

    private static final String END = "(?=$|[，。！？,.!?、 ])";

    static {
        // dialect and lazy speech
        rule("咋(办|走|弄|用|样|回事|去|卖|吃|坐|开|换|还|没|这么|不)", "怎么$1");
        rule("怎么样办", "怎么办");
        rule("啥时候|啥时间", "什么时候");
        rule("为啥", "为什么");
        rule("啥", "什么");
        rule("甭", "不用");
        rule("(?<![A-Za-z])俺们?", "我们", "俺们", null);
        rule("俺", "我");
        rule("(贼|忒|倍儿|老)(?=(好吃|好看|贵|远|辣|咸|甜|冷|热|多人|便宜|大了|难))", "非常");
        rule("(?<![0-9])(俩)(?=人|$|[，。！？的都])", "两个");
        rule("(?<=[我你他她]|^)订的时候", "预约的时候", "房|酒店|付|钱|票|位", null);
        rule("(?<=[在回进到])屋(里头?|子里?)", "房间里");
        rule("没关系[，,]?我自己来", "没关系，我自己可以");
        rule("仨", "三个");
        rule("(半|[0-9一二两三四五六七八九十]+)个钟头", "$1个小时");
        rule("(半|[0-9一二两三四五六七八九十]+)个?钟头", "$1小时");
        rule("整(?=[一二两三四五六七八九十0-9]+(个|份|碗|杯|瓶|盘|串))", "来");
        rule("(劳驾|借光|劳烦)(您|你)?[，,]?", "不好意思，");
        rule("搭(把|个)手|帮(把|个)手", "帮个忙");
        // calling someone: in Japanese nobody is called "boss" or "master"
        rule("^(老板娘?|师傅|小哥哥?|大哥|大姐|小姐姐?|阿姨|大叔|大爷|大妈|美女|帅哥|姐姐?|哥们儿?|掌柜的?|前台)[，,！! ]+", "不好意思，");
        rule("^(老板娘?|师傅|小姐姐|美女|帅哥)(?=(请|麻烦|给|来|这|我|能|可以|有|买单|结账|再|您))", "不好意思，");
        // later, not "turn the head" and certainly not hair
        rule("回头(儿)?(?=(我|您|你|咱|他|她|再|把|给|跟|告诉|发|寄|联系|说|来|见|找|加|传|打|问|等|去|到|还))", "待会儿", null, "回头(路|客|率|看)|走回头|别回头|一回头");
        rule("待会儿发给(您|你)", "待会儿发送给$1");
        // change trains, not reverse
        rule("(?<![a-z晕摔跌滑摔绊推])倒(一次|两次|几次|一趟|两趟|几趟)(车|地铁|电车)?", "换乘$1");
        rule("倒车", "换乘", null, "倒车(镜|入库|影像|雷达|档|出)|停车|车位|车库|后面|撞|往后|司机|开车");
        rule("倒(地铁|电车|公交车?|大巴|JR|新干线)", "换乘$1");
        rule("(在|从)(哪儿?|哪里|这儿?|那儿?|这里|那里|哪站|哪一站)(儿)?倒(一下)?" + END, "$1$2换乘");
        rule("倒(一下)(?=(吗|吧|，|。|？|$))", "换乘", "车|站|线|到", "水|茶|垃圾|酒|杯");
        // small money
        rule("(一万|五千|两千|一千|10000|5000|2000|1000)(日元|块|块钱|元)?的?(纸币|票子)?(能|可以)?找[得的]?开(吗|么|不)?(?=$|[，。！？?])", "$1日元的纸币能找零吗");
        rule("(大钞|整钱|大票|这张|大额的?)?的?(能|可以)?找[得的]?开(吗|么|不)?(?=$|[，。！？?])", "用大面额的纸币付，能找零吗", "找[得的]?开", "门|人|答案|话题");
        rule("找不开(?!门|人)", "没有零钱可以找");
        rule("(没|没有|没带)(零钱|零的|散钱)(了)?", "没有小额现金$3", null, "找(的)?零");
        rule("(?<!把.{0,12})(换|破)(点儿?|一点|些)?(零钱|零的|散钱|硬币)", "把纸币换成硬币");
        // beer and glasses
        rule("([一二两三四五六七八九十0-9]+)扎(啤酒|生啤酒?|扎啤)?", "$1大杯生啤酒", "啤|酒|喝|扎", "扎针|扎头发|扎实");
        rule("扎啤", "大杯生啤酒");
        rule("毫安时?的?", "毫安时（mAh）", "充电宝|电池|电量|容量|多少毫安|[0-9]毫安|万毫安", null);
        // luggage
        rule("(投币(式)?的?|存包|存东西的?|(寄)?存(放)?(行李|东西|包)?的?)(柜子?|箱子)|存包处的柜子|储物的?柜子?(?!柜)", "投币储物柜");
        rule("(?<![纸木快递包装货冰垃圾工具水药])箱子", "行李箱", "寸|行李|托运|后备箱|拖|拉着|轮|酒店|登机|寄存|存放|倒车|换乘|大箱子|楼梯|电梯|超重|公斤", "纸箱|快递|一箱|装箱|纸盒|打包用");
        rule("(掉|丢|落|忘|拉|撂)(在)?((?:出租车?|的士|大巴|公交车?|地铁|火车|电车|新干线|巴士|飞机|车|座位|椅子|厕所|洗手间|房间|餐厅|店|柜台)(?:上|里|里面|里头)?)了", "忘在$3了", "手机|钱包|护照|包|伞|东西|行李|相机|帽子|卡|钥匙|衣服|充电|耳机|眼镜", "弄掉|打掉|掉漆|掉色");
        rule("(?<=(坐|打|叫|拦|乘|等)[一-龥]{0,4}(出租|的士))(?=[，。！？]|$)", "车");
        rule("刚(才)?坐的出租(?!车)", "刚才坐的出租车");
        // seats and sharing
        rule("爱心(座位?|专座|席)|老弱病残(孕)?(专座|座位?)?", "优先座");
        rule("拼(个|张|一下|一张)?桌(子)?(?!面)", "和别人拼桌");
        rule("和别人和别人", "和别人");
        // opening hours
        rule("(通宵|整宿|一宿|整晚|一整夜)(开着?|营业|开门)(着)?(的)?", "24小时营业$4");
        // orders
        rule("一样(儿)?(来|给我|拿|要)?(一|1)(个|份|串|杯|瓶|盒|块)", "每种各一$4");
        rule("各来(一|1)(个|份|串|杯)", "每种各一$2");
        rule("(还|怎么还|菜还)?没上(菜|呢|来|齐)?(?=$|[，。！？])", "还没有端上来", "菜|点了|点的|面|饭|汤|等", "没上班|没上车|没上去");
        rule("(麻烦|请|能不能|能)?(您|你)?(帮|给|替)?(我|我们|忙)?(催一下|催催|催)(菜|单)?(?=$|[，。！？吧])", "请快一点上菜");
        rule("上错(菜)?了", "送错了", null, "车|地铁");
        rule("(埋单|结一?下账|算一?下账|算账|结个账|买一?下单)", "结账");
        rule("(糖|甜度)?(减半|减一半)(糖)?", "$1减半", "糖|甜", null);
        rule("(便宜|优惠|少)(点|一点|些)(儿)?(呗|吧|嘛|啊)?(?=$|[，。！？])", "能便宜一点吗", null, "有没有|有便宜|想要|找|更|大小|重量|盐|糖|冰|油|辣|分量|量");
        rule("打个?折(呗|吧|嘛)?(?=$|[，。！？])", "能打折吗", null, "不打|没打|有没有|打不打|几折|[0-9一二三四五六七八九]折|能|可以");
        // asking someone to do something: 把…行吗 is a request, not an offer
        rule("^(能不能|可不可以|可以|能)?(帮(我|忙|我们))?把([^，。？！]{2,24}?)[，,]?(行吗|行不行|可以吗|好吗|好不好|成吗|行不|可不可以|能行吗)", "请帮我把$4");
        rule("(?<!(我|我们|咱们|自己)(可不|能不|也|还)?)(能|可以)(不能|不可以)?(请)?(人|你们|您|你)?(来|过来|上来)(看看|看一看|看一下|瞧瞧|瞧一下|修修|修一下)(吗|么)?", "能请你们过来$8吗");
        rule("([到快]了?)(您|你|麻烦您?|请)?(喊|叫|提醒|告诉|知会)(我|我们)(一声|一下)?", "$1的时候请告诉我一声");
        rule("喊(我|我们)(一声|一下)", "告诉$1一声");
        rule("(空调|冷气|暖气)(开|调)(小|低|弱)(一点|点儿?|些)", "$1的风量调小一点");
        rule("(空调|暖气)(开|调)(大|高|强)(一点|点儿?|些)", "$1调强一点");
        // trains
        rule("(坐|乘|搭)反(了方向|方向|了车|车|了)?(了)?(?!的|方向|着)", "坐到相反方向的车了");
        rule("(坐|搭)过(了)?(站|头)(了)?", "坐过站了");
        rule("^(我|我们|好像|是不是|不小心)*坐过了(?=$|[，。！？])", "$1坐过站了", "站|车|地铁|怎么|下车|换", "没坐过|过山车|上次|以前|已经");
        rule("(往|朝)(.{1,6})(方向)?(开|去)的", "开往$2方向的", "车|站台|列车|地铁", null);
        rule("打表", "按计价器收费");
        rule("靠边(停|儿停)(一下|车)?(就行|吧|就好|就可以)?", "在路边停车$3");
        // things lost and found, papers
        rule("(不见了|丢了|没了|找不到了?)(.{0,14})(来得及|能|可以|怎么|在哪儿?|去哪儿?)?(补办?|补一?[张个本])(?!充|课|票|丁|水)", "$1$2$3重新补办", "护照|身份证|签证|证|票|卡|手环|房卡", null);
        // money
        rule("(千万|一定)?(别|不要)(给我)?(弄|做|搞)?分期(付款)?", "请一次付清，不要分期");
        rule("(昨天|今天|早上|刚才|刚刚|前天)退的房(间)?", "$1退了房");
        rule("一会儿([^，。一]{1,6})一会儿", "有时候$1有时候");
        rule("水土不服", "换了环境身体不舒服");
        rule("起(了)?(一身|一片|好多|很多)?(疹子|红点|小红点|红疹)", "身上起了湿疹一样的红疹子");
        rule("痒死(了)?", "非常痒");
        rule("(饿|累|冷|热|困|渴|疼|辣|吵|急)死(我)?了", "$1得受不了");
        rule("([来住玩待呆])(玩|住|待)?([一二两三四五六七八九十0-9]+)天(?=[，。])", "一共$1$3天", "来|玩|酒店|住", "一共|总共");
        rule("一共来([一二两三四五六七八九十0-9]+)天", "来日本玩$1天");
        rule("没伤着", "没有受伤");
        rule("^那个[，,]", "不好意思，");
        // who does it: 帮我包一下 asks, 五点来拿 tells
        rule("(?<!能|以|想|要|你|您|们|谁|人|请|不|烦)(请)?帮(我|我们)(?=(把|包|加热|热|叫|开|拿|换|装|打包|倒|切|剪|修|看|查|订|拍|搬|提|寄|存|洗|贴|写|打|问|找|留|盛|盖|量|算|结|退|改|取))", "请", null, "帮我(们)?(忙|拍)|可以帮|能帮|谢谢你帮");
        rule("请(麻烦)?(您|你)?请", "请");
        // 后备箱麻烦开一下: "it is a lot of trouble to open it"
        rule("(?<![太很点不添怕找最真会嫌多些的挺])麻烦(您|你|您们|你们)?(?=(再|先|把|帮|给|叫|开|关|拿|换|送|查|看|等|让|快|慢|说|写|打|包|加|停|签|填|转|告诉|介绍|推荐|确认|联系|安排|处理|修|热)[^，。！？]*)", "请");
        rule("请请|请再请", "请");
        rule("(超?大杯)(?!子)(的)?", "Lサイズ$2", "咖啡|拿铁|奶茶|可乐|美式|果汁|汽水|奶昔|乌龙|红茶|绿茶|冰沙|卡布|摩卡|雪碧|柠檬", "啤|酒");
        rule("中杯(?!子)(的)?", "Mサイズ$1", "咖啡|拿铁|奶茶|可乐|美式|果汁|汽水|奶昔|乌龙|红茶|绿茶|冰沙|卡布|摩卡|雪碧|柠檬", "啤|酒");
        rule("小杯(?!子)(的)?", "Sサイズ$1", "咖啡|拿铁|奶茶|可乐|美式|果汁|汽水|奶昔|乌龙|红茶|绿茶|冰沙|卡布|摩卡|雪碧|柠檬", "啤|酒");
        // whose child? お子さん is the other person's
        rule("^(我们?)?(家)?(孩子|小孩儿?|娃)(?=(发|也|不|吃|拉|吐|咳|晕|过敏|流|摔|受|肚|头|有点|刚|一直|从|想|要|才|今年|还小|怕))", "我的孩子");
        rule("报保险", "申请保险理赔");
        rule("(快要?)没电(?=了)", "$1用完电");
        rule("(?<![能想要帮我给们])给(我|我们)?换(一)?(个|张|双|件|杯|副)(新的)?(?=吧|$|[，。！])", "请给我换一$3新的");
        rule("还(能|可以)?给(我|我们)?留(着)?(吗|么)", "还能给我们保留吗", "位|座|房|桌|票|货", null);
        rule("找(个|一个|一位)([^，。]{0,6})翻译(?!器|机|软件|成)", "找$1$2口译");
        rule("(?<![我你您他她谁人们])((?:再|直接)?(?:来(?:拿|取|办)|拿走|带走|过来拿|过来取))(?=$|[，。！])", "我$1", null, "[你您他她谁吗？?请帮]|可以|能|什么时候|别|不要拿|人|我");
        rule("(三|四|五|六|七|八|九|十|十一|十二|一|两|[0-9]{1,2})点(半)?(再)?来(?=(办|取|拿|吃|住))", "$1点$2我$3来", null, "[你您他她谁吗？?请我]");
        // times and amounts
        rule("提前(一|两|三|[0-9])天(?!预约|预订|订|买|通知|说)", "比原定提前$1天", null, "几天|要提前|需要提前|得提前");
        rule("从([^，。]{1,6}点(?:半)?)(?:改|换|推迟|提前)(?:成|到|为)([^，。]{1,6}点(?:半)?)", "把$1的改成$2", null, "从.{0,6}开");
        rule("(?<!限重)超了([一二两三四五六七八九十0-9]+)(公斤|斤|千克)", "超过限重$1$2");
        rule("([一二两三四五六])大([一二两三四五六])小", "$1个大人$2个小孩", null, "碗|份|包|袋|箱|杯|瓶|件|个头");
        // the sense a traveller means
        rule("(?<=(前|马上|[点]))(必须|得|要)走(?=了?($|[，。！？]))", "$2出发", null, "走路|步行|走过去");
        rule("只会(一点点?|几句|一两句)(日语|日文|英语|英文)?", "只会说$1$2");
        rule("刷不出(去|站)", "刷卡出不了检票口", "卡|票|站|闸", null);
        rule("(麻烦|请|师傅)?(您|你)?(能不能|能)?(把车)?开快(点|一点)(儿)?", "请开车开快一点", "麻烦|师傅|赶|飞机|火车|车|快点", "窗|门|空调|冷气");
        rule("(?<![面背钱书皮])包(子)?(?=(要|用|不用|需要|能|可以)?(不)?(加热|热一下|热热))", "面包");
        // what must never be lost: 请帮我报警，我包没了 came back as "can you help me, my bag is gone"
        rule("(能不能|能|可以|可不可以)帮(我|我们|忙)(打电话)?报(个|一下|下)?警(?!了)", "$1叫警察");
        rule("(?<![不别用没])(请|麻烦|快)?(你|您|你们)?帮(我|我们|忙)(打电话)?报(个|一下|下)?警(?!了)", "请叫警察");
        rule("([三3])分熟", "ミディアムレア");
        rule("([五5])分熟", "ミディアム");
        rule("([七7])分熟", "ミディアムウェル");
        rule("(甜度)?(要|来|做)?([三五七])分糖", "$2甜度$3成");
        rule("(?<![互相])加(个|一下|下|你的?|您的?)?微信(好友)?(?!群)", "交换WeChat");
        // words the model keeps mistaking even with the meaning beside them go in as Japanese
        rule("双肩(背)?包", "リュックサック");
        rule("内场(的)?票", "アリーナ席的票");
        rule("(彩色)?美瞳", "カラコン");
        rule("出站(?=(以后|之后|后|要|怎么|往|走|的时候|时))", "出检票口");
        rule("二次入(园|场)", "再次入$1");
        rule("打表(的)?", "按计价器收费$1", null, "时间|打表格");
        rule("帮(我|我们)(看着|看一下|看下|照看一下)(?=(一下|下)?(包|行李|箱子|东西|孩子|推车))", "帮$1看管");
        rule("坐(几|多少|哪)路(公交车?|车|巴士)?", "坐几号公交车");
        rule("([0-9一二三四五六七八九十百]+)路(公交车?|车|巴士)", "$1号公交车");
        rule("限购(几|多少)", "最多能买$1");
        rule("味(儿|道)?(大|重|冲)的?", "气味大的", "味儿|带|车|吃", "口味|味道(不错|好)");
        rule("说话(有点(儿)?|太|挺|很)?冲", "说话的语气不客气");
        rule("(卡|交通卡|票)刷进去了", "进站的时候$1刷成功了");
        rule("(出来|出站)的时候(说|显示|提示)?刷不了", "出站的时候刷不了卡");
        rule("没看(路|见路)", "走路没注意看前面");
        rule("放不下", "装不下", "后备箱|箱子|柜|车|包", null);
        rule("(拿|给我找|换)(.{1,10}?)的?(试试|试一下|试一试)", "拿$2的让我试穿一下", "尺码|码|号|衣|鞋|裤|裙", "不试");
        rule("到不到([一-龥A-Za-z]{2,8})(?=[，。？?]|$)", "去$1吗");
        rule("去不去([一-龥A-Za-z]{2,8})(?=[，。？?]|$)", "去$1吗", "车|线|站|巴士|地铁|电车", null);
        rule("去(说|讲)一声", "去提醒他们一下");
        rule("(优惠|便宜)(点|一点)(儿)?吗", "便宜一点吗");
        rule("(多大|几)码", "什么尺码", "鞋|衣|穿|裤", null);
        rule("大(一|1)号的?", "大一个尺码的", "衣|鞋|裤|尺码|紧|小了|试|穿", null);
        rule("小(一|1)号的?", "小一个尺码的", "衣|鞋|裤|尺码|松|大了|试|穿", null);
    }

    private static final Pattern RANGE = Pattern.compile("(?<![一二三四五六七八九百千])(十)?([一二两三四五六七八])([二三四五六七八九])(十)?(?=(多|来)?(个|岁|天|点|块|分钟|人|位|年|公里|米|次|瓶|件|度|张|小时|日元|晚|站|杯|份|盒|片|粒|斤|公斤|周|月|楼))");

    /** 七八岁 is 7、8岁 and 二三十个 20、30个: the model reads the two numbers as one, 78, and with 到 between them still does. */
    public static String ranges(String t) {
        Matcher m = RANGE.matcher(t);
        StringBuffer sb = new StringBuffer();
        String n = "一二三四五六七八九";
        while (m.find()) {
            int a = m.group(2).equals("两") ? 2 : n.indexOf(m.group(2)) + 1, b = n.indexOf(m.group(3)) + 1;
            boolean teens = m.group(1) != null, tens = m.group(4) != null;
            m.appendReplacement(sb, a >= b || b - a > 2 || teens && tens ? m.group() : teens ? "1" + a + "、1" + b : tens ? a + "0、" + b + "0" : a + "、" + b);
        }
        return m.appendTail(sb).toString();
    }

    /** The sentence the model gets. Words of everyday speech only; anything a rule is not sure of stays. */
    public static String plain(String t) {
        t = ranges(t);
        for (Rule r : RULES) {
            if (r.onlyWith != null && !r.onlyWith.matcher(t).find()) continue;
            if (r.notWith != null && r.notWith.matcher(t).find()) continue;
            Matcher m = r.from.matcher(t);
            if (!m.find()) continue;
            StringBuffer sb = new StringBuffer();
            do {
                String to = r.to;
                for (int g = 9; g >= 1; g--) to = to.replace("$" + g, g <= m.groupCount() && m.group(g) != null ? m.group(g) : "");
                m.appendReplacement(sb, Matcher.quoteReplacement(to));
            } while (m.find());
            t = m.appendTail(sb).toString();
        }
        return t;
    }
}
