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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discounts are arithmetic, not language: 2割引 leaves 80 %, which is 8折 in Chinese. The model wrote 2折, and a shopper expected
 * to pay a fifth. Counted here, given to the model as a fixed term, and put right in its answer. Plain Java.
 */
public final class Discounts {
    private Discounts() { }

    private static final String N = "一二三四五六七八九";
    private static final Pattern WARI = Pattern.compile("(?<![0-9０-９.．〜～~])([1-9１-９一二三四五六七八九])\\s*割(?:([1-9１-９一二三四五六七八九])\\s*分)?\\s*(引き|引|びき|オフ|ＯＦＦ|OFF|off|増し|増|負担|還元|ポイント還元)?(?!量)");
    private static final Pattern PERCENT = Pattern.compile("(?<![0-9０-９.．])([0-9０-９]{1,2})\\s*(?:%|％|パーセント|ﾊﾟｰｾﾝﾄ)\\s*(ポイント還元|ポイント|還元|割引|引き|引|びき|オフ|ＯＦＦ|OFF|off|増し|増(?!量))");
    /** 糖質50%オフ: less of it, not cheaper. */
    private static final Pattern LESS_OF = Pattern.compile("(糖質|糖類|糖分|カロリー|塩分|食塩|脂質|脂肪|プリン体|カフェイン|アルコール|減塩)\\s*$");
    private static final Pattern ZHE = Pattern.compile("(?<![0-9.])([1-9一二三四五六七八九])(?:([0-9一二三四五六七八九])|\\.([0-9]))?折(?![叠扣断磨回返腾])");

    private static int digit(String c) {
        if (c == null) return 0;
        int i = N.indexOf(c);
        return i >= 0 ? i + 1 : Character.getNumericValue(c.charAt(0));
    }

    /** 80 left of 100 → 8折, 85 → 8.5折. */
    static String zhe(int left) { return left % 10 == 0 ? left / 10 + "折" : left / 10 + "." + left % 10 + "折"; }

    /** Every discount (and the like) of a Japanese text with its Chinese, in the words of the text. */
    public static Map<String, String> inJapanese(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = WARI.matcher(text);
        while (m.find()) {
            if (LESS_OF.matcher(text.substring(0, m.start())).find()) continue;
            int p = digit(m.group(1)) * 10 + digit(m.group(2));
            String kind = m.group(3);
            if (kind == null) {
                if (m.end() < text.length() && "り合勘高安にれっ増".indexOf(text.charAt(m.end())) >= 0) continue;   // 割り勘, 割合
                out.put(m.group(), p % 10 == 0 ? N.charAt(p / 10 - 1) + "成" : p + "%");
            } else if (kind.startsWith("増")) out.put(m.group(), "加价" + p + "%");
            else if (kind.equals("負担")) out.put(m.group(), "自付" + p + "%");
            else if (kind.contains("還元")) out.put(m.group(), "返" + p + "%" + (kind.startsWith("ポ") ? "积分" : ""));
            else out.put(m.group(), zhe(100 - p));
        }
        m = PERCENT.matcher(text);
        while (m.find()) {
            if (LESS_OF.matcher(text.substring(0, m.start())).find()) continue;
            int p = 0;
            for (char c : m.group(1).toCharArray()) p = p * 10 + Character.getNumericValue(c);
            if (p <= 0 || p >= 100) continue;
            String kind = m.group(2);
            if (kind.startsWith("増")) out.put(m.group(), "加价" + p + "%");
            else if (kind.startsWith("ポ") || kind.equals("還元")) out.put(m.group(), "返" + p + "%积分");
            else out.put(m.group(), zhe(100 - p));
        }
        if (text.contains("半額")) out.put("半額", "半价");
        return out;
    }

    /** 八折 → 2割引, 八五折 → 15%引き: the other way round. */
    public static Map<String, String> inChinese(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = ZHE.matcher(text);
        while (m.find()) {
            int left = digit(m.group(1)) * 10 + (m.group(2) != null ? digit(m.group(2).equals("0") ? null : m.group(2)) : m.group(3) != null ? digit(m.group(3).equals("0") ? null : m.group(3)) : 0);
            int off = 100 - left;
            out.put(m.group(), off % 10 == 0 ? off / 10 + "割引" : off + "%引き");
        }
        return out;
    }

    private static final Pattern ANY_ZHE = Pattern.compile("([0-9]{1,2}(?:\\.[0-9])?|[一二三四五六七八九]{1,2}|对)\\s*(?:折扣|折(?![叠断磨回返腾]))(?:优惠)?");
    private static final Pattern PERCENT_OFF = Pattern.compile("(?:减免|优惠|打折|折扣|便宜|降价|减价|减|省)了?\\s*([0-9]{1,2})\\s*%(?:的?(?:折扣|优惠))?|([0-9]{1,2})\\s*%\\s*(?:的?(?:折扣|优惠)|OFF|off)");

    /** The Chinese answer with its discount put right, when the Japanese holds exactly one. */
    public static String mend(String japanese, String chinese) {
        List<String> right = new ArrayList<>();
        for (String v : inJapanese(japanese).values()) if (v.endsWith("折") && !right.contains(v)) right.add(v);
        if (right.size() != 1) return chinese;
        String r = right.get(0);
        if (chinese.contains(r)) return chinese;
        Matcher m = ANY_ZHE.matcher(chinese);
        if (m.find()) {
            int at = m.start(), end = m.end();
            return m.find() ? chinese : chinese.substring(0, at) + r + chinese.substring(end);      // 五折到七折 is a range: left alone
        }
        m = PERCENT_OFF.matcher(chinese);
        if (m.find()) {
            String p = m.group(1) != null ? m.group(1) : m.group(2);
            return zhe(100 - Integer.parseInt(p)).equals(r) ? chinese : m.replaceAll("打" + r);   // 优惠20% is right as it is
        }
        return chinese;
    }

    /** True when the Japanese holds a discount that the Chinese says nothing right about. */
    public static boolean lost(String japanese, String chinese) {
        for (String v : inJapanese(japanese).values()) {
            if (!v.endsWith("折")) continue;
            if (chinese.contains(v)) continue;
            Matcher m = PERCENT_OFF.matcher(chinese);
            boolean same = false;
            while (m.find()) same |= zhe(100 - Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2))).equals(v);
            if (v.equals("5折") && chinese.contains("半价")) same = true;
            if (!same) return true;
        }
        return false;
    }
}
