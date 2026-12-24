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
    };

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

    /**
     * Hints built from a pattern rather than a word: 「京都止まり」 (the train ends at Kyoto) came out as
     * "stops at Kyoto", so it is given as 开往京都（京都是终点站）.
     */
    static List<String[]> withPatterns(String text, List<String[]> terms) {
        List<String[]> out = new ArrayList<>();
        java.util.regex.Matcher m = TERMINUS.matcher(text);
        while (m.find()) {
            String place = m.group(1);
            out.add(new String[]{place + "止まり", "开往" + place + "（" + place + "是终点站）"});
        }
        if (out.isEmpty()) return terms;
        for (String[] t : terms) if (!t[0].equals("止まり") && out.size() < 6) out.add(t);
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
            table = JA_TO_ZH;
        } else if (isSimplifiedChinese(srcLanguage) && isJapanese(tgtLanguage)) {
            table = ZH_TO_JA;
        } else {
            return result;
        }
        List<String[]> candidates = new ArrayList<>(java.util.Arrays.asList(table));
        java.util.function.Function<String, List<String[]>> extra = extraJaZh;
        if (extra != null && table == JA_TO_ZH) candidates.addAll(0, extra.apply(text));
        candidates.sort((a, b) -> b[0].length() - a[0].length());
        for (String[] entry : candidates) {
            if (result.size() >= 6) break;
            if (!text.contains(entry[0])) {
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

    private static final java.util.regex.Pattern KANJI_COUNT = java.util.regex.Pattern.compile(
            // a kanji number right before a counter: 三十分, 二時間, 五百円, 二階, 三名…
            // Not 一時 (いちじ, "for a while"), not 十分 alone (じゅうぶん, "enough") unless 前/後/以内… follows.
            "([一二三四五六七八九十百千]+)(?=(分前|分後|分以内|分ほど|分程度|分間|分|時間|時半|時|円|人|名|個|階|日間|日|回|枚|本|杯|歳|泊|件|年|か月|ヶ月|ケ月|週間))");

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
            boolean bareJuubun = num.equals("十") && counter.equals("分");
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

    /**
     * Builds the user part of the HY-MT prompt (without the special tokens).
     * When Chinese is one of the two languages the Chinese template of the model card is used
     * (recommended for ZH⇄XX), otherwise the English one.
     */
    public static String buildHyUserPrompt(String text, String srcLanguage, String tgtLanguage, String tgtLangZhName, String tgtLangEnName) {
        boolean chineseInvolved = isChinese(srcLanguage) || isChinese(tgtLanguage);
        if (!chineseInvolved) {
            return "Translate the following segment into " + tgtLangEnName + ", without additional explanation.\n\n" + text;
        }
        // "中文" alone makes HY-MT sometimes answer in both scripts ("營業時間 /营业时间")
        if (isSimplifiedChinese(tgtLanguage)) tgtLangZhName = "简体中文";
        // a traveller speaks to staff: polite です/ます form (「我的护照丢了」 came out as なくなってしまった)
        if (isChinese(srcLanguage) && isJapanese(tgtLanguage)) tgtLangZhName = tgtLangZhName + "（用です・ます礼貌体）";
        boolean noHints = false;   // the translator may hand over one sentence of a longer text
        for (String t : noHintsFor) if (t.contains(text)) { noHints = true; break; }
        List<String[]> terms = noHints ? new ArrayList<>() : termsFor(text, srcLanguage, tgtLanguage);
        if (isJapanese(srcLanguage)) {
            // numbers inside a dictionary term (「お一人様一点限り」) keep their kanji, so the term still matches
            java.util.List<String> keep = new java.util.ArrayList<>();
            for (String[] t : terms) keep.add(t[0]);
            text = kanjiNumbersToDigits(text, keep);
            terms = withNumbers(text, terms);
            if (!noHints) terms = withPatterns(text, terms);
        }
        if (terms.isEmpty()) {
            return "将以下文本翻译为" + tgtLangZhName + "，注意只需要输出翻译后的结果，不要额外解释：\n\n" + text;
        }
        StringBuilder sb = new StringBuilder("参考下面的翻译：\n");
        for (String[] term : terms) {
            sb.append(term[0]).append(" 翻译成 ").append(term[1]).append('\n');
        }
        sb.append('\n');
        sb.append("将以下文本翻译为").append(tgtLangZhName).append("，注意只需要输出翻译后的结果，不要额外解释：\n");
        sb.append(text);
        return sb.toString();
    }
}
