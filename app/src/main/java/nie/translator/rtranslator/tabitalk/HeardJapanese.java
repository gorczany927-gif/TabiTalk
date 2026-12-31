/*
 * Copyright 2027 TabiTalk contributors.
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

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

import nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary;

/**
 * Two recognisers hear the same Japanese. ReazonSpeech writes the words best but leaves out the beginning of a turn or a whole
 * first sentence without a sign (この切符では、特急にはお乗りいただけません came out as 「これ」); SenseVoice leaves out little but
 * mistakes more words. Where they mostly agree the first one's words are kept and what only the second one heard is put in.
 * Where they do not, a voice across the counter is better heard by the first one, a loudspeaker in a hall by the second one. Pure Java. Measured in NOTES, round 7.
 */
final class HeardJapanese {
    private HeardJapanese() { }

    /** Share of characters that may differ before the two are taken to have heard different things. */
    static final double SAME = 0.35;
    /** ...then the first one is believed, unless it has less than this share of what the second one heard. */
    static final double SHORT = 0.9;
    /** A run of characters only the second one heard counts from this length on; shorter ones are its own slips. */
    static final int GAP = 3;
    /** A word this short that the second one did not hear at all was a noise. */
    static final int NOISE = 3;

    private static final java.util.regex.Pattern ANSWER = java.util.regex.Pattern.compile("(はい|いいえ|いえ|ええ|うん|どうぞ|そうです|ないです|あります|ダメ|だめ|無理|無料|結構|大丈夫|満席|左|右|[0-9]+.?.?)(です|ですね|でした|でございます)?[、。!?]*");

    /**
     * @param first ReazonSpeech, @param second SenseVoice (with punctuation and digits); either may be null or empty
     * @param loudspeaker true for 收听
     */
    static String join(String first, String second, boolean loudspeaker) { return mend(both(first, second, loudspeaker)); }

    /** Same sound, other word, where the words around leave no doubt. */
    private static final String[][] SOUNDS_LIKE = {
            {"社内(?=(で|の|は).*(携帯|電話|禁煙|マナー|デッキ|飲食|揺れ|放送))", "車内"}, {"二本橋(?=(、|で|駅|です|に|まで|$))", "日本橋"},
            {"(?:五道|歩道|御道|見道|ご同)(?:筋|金)?(?:線|銭|戦|船)(?=(は|へ|に|の|、))|御堂(?:筋)?(?:銭|船|戦)", "御堂筋線"}, {"(?<=ご乗車|停車|発車|到着)いたし増す", "いたします"},
            {"(?<=お忘れ|お手荷)者", "物"}, {"お(?:振り|売り|織り|折り)(?=(の|に)?(際|方|時|とき|お客)(?!.*(込|商品|切)))", "お降り"}, {"両(?:アセ|足|汗|側|あせ|手)(?=(は|も).*(バス|停車|止ま|料金))", "両替"},
            {"[有遊融郵](?:線|先|船|専)席", "優先席"}, {"(?:開|改|会|解)(?:策|作|冊|察)(?:自|時|地|口|内|付)?(?=(付近|口|を(出|通|抜)|の(外|中|前)|前|横|内|外))", "改札口"}, {"改札口口", "改札口"}, {"(?<=お?(釣り|つり).{0,14}先に)(?:行政|良裁|領載|両|良債|料裁)(?=を)", "両替"},
            {"会員(?=の(誘導|指示|案内に従))", "係員"}, {"京(?:場|様|洋|陽)線", "京葉線"}, {"(?:介|回|最)入場", "再入場"}, {"運(?:拠|級|吸|旧|九)(?=(し|いた|と|に|の|が|区|です|$))", "運休"}, {"2本橋(?=(、|で|駅|に|まで|$))", "日本橋"},
            {"ヘア?ピン(?=(は|も|の)?(お受け|でき|不可|交換|をお断り))", "返品"}, {"入会(?=(予定|し|は|する)).{0,0}(?<=(在庫|品切れ|来週|明日|来月).{0,20})", "入荷"}, {"校則(?=(を(使|ご利用|通)|で(行|よろ)|道路|代|料金|バス))", "高速"}, {"券外(?=(の|に|へ|まで))(?=.*(改札|切符|乗り越|出))", "圏外"},
    };

    private static String mend(String s) { for (String[] r : SOUNDS_LIKE) s = s.replaceAll(r[0], r[1]); return s; }

    private static String both(String first, String second, boolean loudspeaker) {
        List<String> a = units(first), b = isJapanese(second) ? units(second) : new ArrayList<>();
        if (b.isEmpty() && second != null && !gapless(second).isEmpty()) return first == null ? "" : first.trim();   // it heard another language: no help
        if (b.isEmpty()) return first == null || a.size() <= NOISE && (loudspeaker || !ANSWER.matcher(first.trim()).matches()) ? "" : first.trim();
        String clean = digits(gapless(second));
        if (loudspeaker) clean = word(clean);
        if (a.isEmpty()) return b.size() <= NOISE + 1 && !ANSWER.matcher(clean).matches() ? "" : clean;
        int[][] d = distances(a, b);
        if (d[0][0] > SAME * Math.max(a.size(), b.size())) return loudspeaker || a.size() < SHORT * b.size() ? clean : digits(first.trim());
        StringBuilder out = new StringBuilder();
        int i = 0, j = 0;
        while (i < a.size() || j < b.size()) {
            if (i < a.size() && j < b.size() && plain(a.get(i)).equals(plain(b.get(j)))) { out.append(b.get(j)); i++; j++; continue; }
            // one stretch in which they differ
            int i0 = i, j0 = j;
            while (i < a.size() || j < b.size()) {
                if (i < a.size() && j < b.size() && plain(a.get(i)).equals(plain(b.get(j))) && d[i][j] == d[i + 1][j + 1]) break;
                if (i < a.size() && j < b.size() && d[i][j] == d[i + 1][j + 1] + 1) { i++; j++; }
                else if (i < a.size() && d[i][j] == d[i + 1][j] + 1) i++;
                else j++;
            }
            boolean onlySecond = (j - j0) - (i - i0) >= GAP;
            // numbers: the second one is right more often (のぞみ215号, not 25号), unless it stopped in the middle of it (2 for 20)
            boolean count = i - i0 == j - j0;
            for (int k = 0; count && k < i - i0; k++) {
                String x = plain(a.get(i0 + k)), y = plain(b.get(j0 + k));
                if (number(x) && number(y) && !(x.length() > y.length() && x.startsWith(y))) a.set(i0 + k, b.get(j0 + k));
            }
            boolean numbers = i > i0 && j > j0 && a.subList(i0, i).stream().allMatch(HeardJapanese::number) && b.subList(j0, j).stream().allMatch(HeardJapanese::number) && i - i0 != j - j0;
            List<String> from = onlySecond || numbers ? b.subList(j0, j) : a.subList(i0, i);
            for (String u : from) out.append(u);
            // the first one writes no punctuation: take over what stood behind the other's words
            if (!onlySecond && !numbers && j > j0 && i > i0) out.append(marks(b.get(j - 1)));
        }
        return loudspeaker ? word(out.toString()) : out.toString();
    }

    /** A few syllables from a hall (「し」, 「いです」) are an echo, unless they are a word people do say alone. */
    private static String word(String s) { return LanguageCheck.length(s) <= NOISE + 1 && !ANSWER.matcher(s).matches() ? "" : s; }

    /** A pause no longer than this in the middle of a sentence does not end it. */
    static final int GOES_ON_MS = 900;

    /** 收听: 「中央線は、およそ20分」 … 「遅れて運転しております」 is one sentence. The two as one, or null when the first was over. */
    static String goingOn(String before, long gapMs, String next) {
        if (gapMs > GOES_ON_MS || before.length() + next.length() > 90 || LanguageCheck.length(before) < 4 || TurnTaker.finished(before, "jpn")) return null;
        return before + (before.matches(".*[、。]$") ? "" : "、") + next;
    }

    /** SenseVoice names no language when asked in Chinese: Korean letters, or a sentence without any kana, are not Japanese. */
    static boolean isJapanese(String t) {
        if (t == null) return false;
        int kana = 0, all = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= '\uAC00' && c <= '\uD7A3') return false;
            if (c >= '\u3041' && c <= '\u30FA') kana++;
            if (Character.isLetter(c)) all++;
        }
        return kana > 0 || all <= 4;
    }

    /** One unit per character, a number is one unit, punctuation stays behind the unit before it. */
    private static List<String> units(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String s = digits(gapless(text));
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i), n = Character.charCount(cp);
            boolean letter = Character.isLetterOrDigit(cp) || cp == 'ー' || cp == '々';
            String c = s.substring(i, i + n);
            if (letter && Character.isDigit(cp) && !out.isEmpty() && Character.isDigit(out.get(out.size() - 1).charAt(out.get(out.size() - 1).length() - 1))) out.set(out.size() - 1, out.get(out.size() - 1) + c);
            else if (letter) out.add(c);
            else if (!out.isEmpty()) out.set(out.size() - 1, out.get(out.size() - 1) + c);
            i += n;
        }
        return out;
    }

    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile("(?!十分(?!間|ほど|ごろ|頃|前|後|発|着|遅|くらい|ぐらい))[一二三四五六七八九十百千万]*[十百千万][一二三四五六七八九十百千万]*");

    /** 二十五号 and 25号 are the same: numbers of more than one kanji as digits (十分 may be "enough"). */
    static String digits(String t) {
        java.util.regex.Matcher m = NUMBER.matcher(TravelGlossary.kanjiNumbersToDigits(t));
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            long v = m.group().length() < 2 ? -1 : FactCheck.value(m.group());
            m.appendReplacement(sb, v > 0 ? Long.toString(v) : m.group());
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean number(String u) { return Character.isDigit(u.charAt(0)); }

    private static final String[][] SPELLINGS = {{"下さい", "ください"}, {"頂", "いただ"}, {"致し", "いたし"}, {"御座", "ござ"}};

    /** SenseVoice puts gaps between Japanese words; a gap between two sentences is a full stop it did not write. */
    static String gapless(String t) {
        String s = Normalizer.normalize(t, Normalizer.Form.NFKC).trim();
        s = s.replaceAll("[。.、,]+$", "").replaceAll("(?<=(です|ます|した|せん|さい))\\s+(?!(から|ので|が|けど|けれ|ね|よ|か|し|と|の|\\p{Punct}|[。、？！]))(?=\\S)", "。").replaceAll("\\s+(?=[^\\x00-\\x7f])|(?<=[^\\x00-\\x7f])\\s+", "");
        for (String[] w : SPELLINGS) s = s.replace(w[0], w[1]);
        return s.matches("[\\p{Punct}。、！？・]*") ? "" : s;
    }

    private static String plain(String unit) {
        int n = unit.length();
        while (n > 1 && !Character.isLetterOrDigit(unit.charAt(n - 1)) && unit.charAt(n - 1) != 'ー' && unit.charAt(n - 1) != '々' && !Character.isSurrogate(unit.charAt(n - 1))) n--;
        return unit.substring(0, n).toLowerCase(java.util.Locale.ROOT);
    }

    private static String marks(String unit) { return unit.substring(plain(unit).length()); }

    /** d[i][j]: smallest number of changes from a[i..] to b[j..]. */
    private static int[][] distances(List<String> a, List<String> b) {
        int n = a.size(), m = b.size();
        int[][] d = new int[n + 2][m + 2];
        for (int i = n; i >= 0; i--) for (int j = m; j >= 0; j--) {
            if (i == n) { d[i][j] = m - j; continue; }
            if (j == m) { d[i][j] = n - i; continue; }
            int same = plain(a.get(i)).equals(plain(b.get(j))) ? 0 : 1;
            d[i][j] = Math.min(d[i + 1][j + 1] + same, Math.min(d[i + 1][j], d[i][j + 1]) + 1);
        }
        return d;
    }
}
