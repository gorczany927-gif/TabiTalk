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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the owner cannot see for themselves: does the Japanese (or the Chinese it was translated back into) still hold the
 * numbers of the Chinese sentence, and is a no still a no? Rules only, no guessing: a sentence passes unless a rule is
 * sure that something is gone. Pure Java.
 */
public final class FactCheck {
    private FactCheck() { }

    private static final String CN = "零一二三四五六七八九";
    /** 两份, 三个人, 十二点, 三百五十块: a number in words counts only in front of what it counts. */
    private static final Pattern ZH_COUNT = Pattern.compile("(第)?([一二两三四五六七八九十百千万]++)(?=(个|份|杯|张|位|名|人|点|号|楼|层|站|天|晚|瓶|碗|盘|块|元|日|月|岁|周|件|条|双|套|盒|袋|包|串|次|分|间|小时|星期|公里|米|本|支|台|片|颗|粒|升|斤|排|折))"
            + "|()((?:[一二两三四五六七八九][十百千万][一二三四五六七八九十百千万]*+|十[一二三四五六七八九]))");
    private static final Pattern NOT_A_NUMBER = Pattern.compile("二次(入|元|加热)|一(下|点(?!钟|半|多|到|[0-9零一二三四五六七八九十])|些|直|起|样|共|定|边|会儿|般|切|个人|位)|十分|万一|千万|百分");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    private static String plain(String s) { return DeviceTestScoring.norm(s).replace(",", "").replace("，", ""); }

    /** Every number of a Chinese sentence, as digits. Ones in words (一个) are left out: other languages often drop them. */
    static Set<String> numbersInChinese(String text) {
        Set<String> out = new LinkedHashSet<>();
        String s = NOT_A_NUMBER.matcher(apart(nie.translator.rtranslator.voice_translation.neural_networks.translation.SpokenChinese.ranges(text))).replaceAll(" ");
        Matcher m = DIGITS.matcher(s);
        while (m.find()) out.add(trim0(m.group()));
        m = ZH_COUNT.matcher(s);
        while (m.find()) {
            String w = m.group(2) != null ? m.group(2) : m.group(5);
            if (w.length() == 1 && "万千百".contains(w)) continue;
            long v = colloquial(w);
            if (v > 1) out.add(Long.toString(v));
        }
        return out;
    }

    /** Punctuation parts two numbers (一千二，两个 / 38.5), but 1,200 is one. */
    private static String apart(String text) {
        StringBuilder sb = new StringBuilder();
        for (String part : text.split("[、。；;：:？?！!\\s・．.]|[，,](?![0-9０-９]{3})")) sb.append(plain(part)).append(' ');
        return sb.toString();
    }

    private static String trim0(String d) { String r = d.replaceFirst("^0+(?=\\d)", ""); return r; }

    /** 一千二 is 1200, 三万五 is 35000. */
    private static long colloquial(String w) {
        int n = w.length();
        if (n >= 3) {
            int last = CN.indexOf(w.charAt(n - 1)), unit = "十百千万".indexOf(w.charAt(n - 2));
            if (last > 0 && unit > 0) return value(w.substring(0, n - 1)) + last * (long) Math.pow(10, unit == 3 ? 3 : unit);
        }
        return value(w);
    }

    static long value(String w) {
        long all = 0, total = 0, cur = 0;
        for (char c : w.toCharArray()) {
            int d = c == '两' ? 2 : c == '〇' ? 0 : CN.indexOf(c);
            if (d >= 0) { cur = cur * 10 + d; continue; }
            int unit = c == '十' ? 10 : c == '百' ? 100 : c == '千' ? 1000 : 0;
            if (c == '万') { all = (total + cur == 0 ? 1 : total + cur) * 10000; total = cur = 0; continue; }
            if (unit == 0) return -1;
            total += (cur == 0 ? 1 : cur) * unit;
            cur = 0;
        }
        return all + total + cur;
    }

    private static final String[][] JA_WORDS = {
            {"1", "ひとつ|ひとり|一つ|一人|1つ"}, {"2", "ふたつ|ふたり|二人|二つ|両方|ペア|カップル|ツイン|ダブル|ふつか"}, {"3", "みっつ|三つ|みっか"}, {"4", "よっつ|四つ|よっか"},
            {"5", "いつつ|いつか"}, {"6", "むっつ|むいか"}, {"7", "ななつ|なのか"}, {"8", "やっつ|ようか"}, {"9", "ここのつ|ここのか"}, {"10", "とお(?!り)|とおか"}, {"20", "はたち|はつか"}, {"30", "半"}};

    /** Every number a Japanese sentence can be read as holding: digits, kanji numbers, ふたつ, 午後3時 as 3 and 15. */
    static Set<String> numbersInJapanese(String text) {
        Set<String> out = new LinkedHashSet<>();
        String s = apart(text);
        Matcher m = Pattern.compile("([0-9]+)(万|千)?").matcher(s);
        while (m.find()) {
            String d = trim0(m.group(1));
            out.add(d);
            if (m.group(2) != null && d.length() < 6) out.add(Long.toString(Long.parseLong(d) * (m.group(2).equals("万") ? 10000 : 1000)));
        }
        m = Pattern.compile("[〇一二三四五六七八九十百千万]+").matcher(s);
        while (m.find()) { long v = value(m.group()); if (v >= 0) out.add(Long.toString(v)); }
        for (String[] w : JA_WORDS) if (Pattern.compile(w[1]).matcher(s).find()) out.add(w[0]);
        return halves(out);
    }

    /** 3 and 15 are the same hour. */
    private static Set<String> halves(Set<String> in) {
        Set<String> out = new LinkedHashSet<>(in);
        for (String d : in) if (d.length() <= 2) { int v = Integer.parseInt(d); if (v > 12 && v < 24) out.add(Integer.toString(v - 12)); else if (v > 0 && v <= 12) out.add(Integer.toString(v + 12)); }
        return out;
    }

    /** Numbers of the Chinese sentence that its Japanese translation does not hold. */
    public static List<String> lostInJapanese(String chinese, String japanese) {
        List<String> lost = new ArrayList<>();
        Set<String> has = numbersInJapanese(japanese);
        for (String n : numbersInChinese(chinese)) if (!has.contains(n) && !(n.length() > 3 && has.containsAll(java.util.Arrays.asList(n.split(""))))) lost.add(n);
        return lost;
    }

    /** Numbers of one Chinese sentence missing in another one (the translation back). */
    static List<String> lostInChinese(String chinese, String back) {
        List<String> lost = new ArrayList<>();
        Set<String> has = halves(numbersInChinese(back));
        Matcher m = Pattern.compile("[零一二两三四五六七八九十百千万]+").matcher(plain(back));
        while (m.find()) { long v = value(m.group()); if (v >= 0) has.add(Long.toString(v)); }
        if (back.contains("半")) has.add("30");
        for (String n : numbersInChinese(chinese)) if (!has.contains(n)) lost.add(n);
        return lost;
    }

    // ---------- yes or no ----------

    /** Words with 不/没 in them that say nothing negative, and questions that offer both. */
    private static final Pattern ZH_NOT_NEGATIVE = Pattern.compile("不好意思|对不起|不错|不过|不管|差不多|不久|不但|不仅|不如|不得不|不客气|不用客气|不用谢|没关系|没问题|没事|不要紧|了不起|无线|无论|无糖|无麸质|特别|别的|别人|区别|个别|级别|别处|分别|"
            + "(.)[不没]\\1|有没有|能不能|可不可以|是不是|要不要|会不会|好不好|行不行|对不对|还没|要不(?!了)|不一会儿|不同|不一样|不对|不合适|不少|不然|不舒服|不方便|不知道|不懂|不会(说|讲)|听不(懂|清)|看不(懂|清)|不见了|找不(到|着)|没了|不够|不太|不了|不到|不行|不能|没法|无法|不通|不动|不亮|不出|不热|不冷|没带|没有带");
    /** What stands behind a real 不: an order, a wish, a fact the other person acts on. */
    private static final Pattern ZH_NO = Pattern.compile("不|没|别|无|勿|未");
    private static final Pattern JA_NO = Pattern.compile("ない|なく|なかっ|なけれ|ません|なし|無し|抜き|ぬき|抜い|ずに|ず[、。]?$|無|不|禁止|以外|だめ|ダメ|結構です|けっこうです|遠慮|苦手|嫌|いや|やめ|止め|控え|だけ|のみ|無理|まだ|未|外し|除|減ら|断|ノー|ノン|フリー|アレルギー|カット|少なめ|弱|避け|故障|切れ|違|無理|落とし|忘れ");
    /** Polite Japanese asks with a no: ありませんか. */
    private static final Pattern JA_POLITE_NO = Pattern.compile("(ません|ない)(か|でしょうか|ですか)|すみません|すいません|かまいません|構いません|かもしれ(ない|ません)|なければ(なりません|ならない|いけません|いけない)|ないと(いけません|いけない|だめ)|ないで(しょうか|すか)|違いありません|差し支えなければ|よろしくなければ|もしなければ|問題(ない|ありません)|間違いない|少ない|危ない|もったいない|申し訳(ない|ありません|ございません)|つまらない|くだらない");

    static boolean saysNoInChinese(String text) {
        String s = ZH_NOT_NEGATIVE.matcher(text).replaceAll(" ");
        return ZH_NO.matcher(s).find();
    }

    static boolean anyNoInChinese(String text) { return Pattern.compile("不|没|别|无|勿|未|免|禁|拒|只|仅|除|过敏|停|错|反了|晚|少|去掉|去除|取消|坏").matcher(text).find(); }

    static boolean saysNoInJapanese(String text) { return JA_NO.matcher(text).find(); }

    /** True when the Chinese says no and the Japanese has no trace of it, or the other way round. */
    public static boolean noIsLost(String chinese, String japanese) {
        if (saysNoInChinese(chinese)) return !saysNoInJapanese(japanese);
        if (anyNoInChinese(chinese)) return false;
        String j = JA_POLITE_NO.matcher(japanese).replaceAll(" ");
        return Pattern.compile("ません|ないで|ないです|ないように|なかった").matcher(j).find();
    }

    private static final Pattern ZH_ASKS = Pattern.compile("(吗|么(?<!什么|怎么|这么|那么)|行不行|好不好|可以不|对不对|是不是|会不会|能不能|有没有|要不要|可不可以|多少钱|哪儿|哪里|几点|多久|多远|什么时候)[^，。！？]{0,12}[？?]?$");
    private static final Pattern JA_ASKS = Pattern.compile("か(ね|な|しら)?[？?。、）)」]|か$|[？?]|ください|下さい|教えて|お願い|でしょう|ほしい|欲しい|たい(です|の)|よね");

    /** 会不会淋湿 came out as "may get wet": an answer where a question was asked. */
    static boolean questionIsLost(String chinese, String japanese) { return ZH_ASKS.matcher(chinese.trim()).find() && !JA_ASKS.matcher(japanese).find(); }

    /** Words somebody in trouble says: a translation without them is no help, however well it reads. */
    private static final String[][] IN_NEED = {
        {"报警", "警察|110|通報|おまわり|交番"}, {"警察", "警察|110|交番|おまわり|お巡り"}, {"救护车", "救急車|119"}, {"着火", "火|燃え"}, {"过敏", "アレルギー|アレルゲン|花粉症|かぶれ"}, {"医院", "病院|医院|クリニック|医者|診療"},
        {"大使馆", "大使館"}, {"领事馆", "領事館"}, {"怀孕|孕妇", "妊娠|妊婦|マタニティ"}, {"救命", "助け"}, {"护照", "パスポート|旅券"}};
    private static final Pattern[][] IN_NEED_P = new Pattern[IN_NEED.length][];
    static { for (int i = 0; i < IN_NEED.length; i++) IN_NEED_P[i] = new Pattern[]{Pattern.compile(IN_NEED[i][0]), Pattern.compile(IN_NEED[i][1])}; }
    @androidx.annotation.Nullable
    static String lostInNeed(String chinese, String japanese) {
        for (Pattern[] p : IN_NEED_P) { Matcher m = p[0].matcher(chinese); if (m.find() && !p[1].matcher(japanese).find()) return m.group(); }
        return null;
    }

    /** Why a Japanese translation of a Chinese sentence cannot be right, in Chinese for the owner; null when nothing is wrong. */
    public static String warning(String chinese, String japanese) {
        List<String> lost = lostInJapanese(chinese, japanese);
        if (!lost.isEmpty()) return "日语里没找到数字 " + String.join("、", lost) + "，最好用手比一下或换个说法";
        if (!DeviceTestScoring.simplifiedLeak(japanese).isEmpty() || !JapaneseLetters.strange(japanese).isEmpty()) return "日语里混进了中文字，对方可能看不懂，换个说法再试";
        String gone = lostInNeed(chinese, japanese);
        if (gone != null) return "日语里没说到“" + gone + "”，换个简单的说法再试";
        if (questionIsLost(chinese, japanese)) return "你问的是问题，日语不像在问，换个简单的问法再试";
        if (noIsLost(chinese, japanese)) return "“要”和“不要”可能译反了，换个简单的说法再试";
        return null;
    }

    /** The same sentence with its numbers as digits (两份 → 2份) and without the little words of speech, for a second try. */
    static String plainer(String chinese) {
        Matcher m = ZH_COUNT.matcher(chinese);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            long v = colloquial(m.group(2) != null ? m.group(2) : m.group(5));
            m.appendReplacement(sb, v > 1 ? (m.group(1) == null ? "" : "第") + v : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(sb);
        String s = sb.toString().replaceAll("^(那个|就是|嗯|呃|然后|哎|诶)[，、]?", "").replaceAll("[啊呀嘛啦哦喔]([，。！？]|$)", "$1").replaceAll("[吧呢]$", "");
        return s.isEmpty() ? chinese : s;
    }

    /** Does the translation back contradict the sentence? Used to paint it red. */
    static boolean contradicts(String chinese, String back) {
        if (!lostInChinese(chinese, back).isEmpty()) return true;
        return saysNoInChinese(chinese) && !anyNoInChinese(back) || !anyNoInChinese(chinese) && saysNoInChinese(back) && !back.contains("吗") && !back.contains("？");
    }
}
