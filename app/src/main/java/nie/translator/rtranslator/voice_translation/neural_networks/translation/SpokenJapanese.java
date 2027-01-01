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
 * Japanese as it is heard, put the way it is written, before the model sees it: Osaka words (まけとくわ, 知らへん), drawn-out and swallowed sounds
 * (くださーい, 手ぇ, すんません). Only endings and words that mean nothing else. Plain Java.
 */
public final class SpokenJapanese {
    private SpokenJapanese() { }

    private static final List<Object[]> RULES = new ArrayList<>();
    private static void rule(String from, String to) {
        try { RULES.add(new Object[]{Pattern.compile(from), to}); } catch (java.util.regex.PatternSyntaxException refusedByAndroid) { /* see ci/icu_patterns.py */ }
    }

    static {
        rule("やけど(?=を|に注意)|(?<=[にのがで、]|^)やけど(?=[がのし])", "火傷");   // in hiragana it was read as wet hands; そうやけど stays Osaka for but
        rule("くださ[ーあぁ]+い", "ください");
        rule("ませ[ーえぇ]+ん", "ません");
        rule("で[ーえぇ]+す(?=[。、！？]|$)", "です");
        rule("ま[ーあぁ]+す(?=[。、！？]|$)", "ます");
        rule("(手|足|頭)[ぇぃぁえ]、?気(を|ぃ|ぃを)?つけ", "$1に気をつけ");
        rule("(手|目|気|血|歯)[ぇぃぁえ](?=[をがはに]|気|つけ|洗|開|出|挟|、)", "$1を");
        rule("すんません|すいません", "すみません");
        rule("(ます|です)んで(?=、|[一-龥ぁ-ん])", "$1ので");
        rule("わかんない|分かんない", "分からない");
        rule("なんない", "ならない");
        // Osaka
        rule("まけと(く|き)(わ|ます|まっさ|で|よ)?", "安くしておきます");
        rule("まけたる(わ|で)?", "安くしてあげます");
        rule("(もうちょっと|もう少し|もっと|ちょっと|少し)(負け|まけ)(?=(たい|られ|て(くれ|もら|ほし|よ|や)))", "$1値引きし");
        rule("堪忍(な|や|して)?(?=[。、！]|$)", "すみません");
        rule("閉めるとこ", "閉めるところ");
        rule("(?<=[一-龥ぁ-ん])や(から|けど|ので)(?=[、。一-龥ぁ-んァ-ヺ]|$)", "だ$1");
        rule("(?<=[一-龥ァ-ヺー])や(で|ねん|わ|な|よ)?(?=[。！？]|$)", "です");
        rule("やねん", "なんです");
        rule("(し|て|で)はる(?!か|ばる|ま)", "$1いらっしゃる");
        rule("でけへん", "できない");
        rule("気(い|ィ)つけ", "気をつけ");
        rule("(?<=て|で)(帰り|行き|食べ|見|乗り|座り|待ち)や(?=[。、！]|$)", "$1なさい");
        rule("(?<=[一-龥ぁ-ん])しとる(?=[。、んよでわ]|$)", "している");
        rule("(知ら|分から|わから|行か|食べ|飲ま|使え|入れ|乗れ|止まら|かまわ|構わ|でき|開か|動か|売ら|買わ|いら|要ら|来|け)へん(?!か)", "$1ない");
        rule("あらへん", "ない");
        rule("せなあか(ん|へん)", "しなければなりません");
        rule("(し|て)たらあかん", "$1てはいけません");
        rule("(?<=[てで])ええ(?=(よ|で|か|わ|です|、|。|$))", "いい");
        rule("(?<![一-龥ぁ-ん])ええ(?=(よ|で|か|わ)[。、！？]|[よで]$)", "いい");
        rule("あかん(で|わ|よ|ねん)?(?=[。、！？]|$)", "だめです");
        rule("ほな", "それでは");
        rule("おおきに", "ありがとうございます");
        rule("なんぼ", "いくら");
        rule("せや(から|けど)", "そうです$1");
        rule("めっちゃ|めちゃくちゃ|むっちゃ|ごっつ", "とても");
        rule("ほんまに?", "本当に");
        rule("(?<=[てで])とる(?=[。、んよでわ]|$)", "いる");
        rule("してもろて", "してもらって");
        rule("しもうた|してもうた", "してしまった");
    }

    public static String plain(String t) {
        for (Object[] r : RULES) {
            Matcher m = ((Pattern) r[0]).matcher(t);
            if (m.find()) t = m.replaceAll((String) r[1]);
        }
        return t;
    }
}
