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
 * Japanese wordings that the model turns into something else with consequences: 5日分 (five days of medicine) came out as "on the 5th",
 * 15歳未満 as "up to 15", そばが含まれます as "noodles", お電話します as "please call". Given to it as hints, built from the numbers of the text.
 */
final class JapanesePatterns {
    private JapanesePatterns() { }

    private static final class P {
        final Pattern from, with, not; final String to;
        P(String from, String to, String with, String not) { this.from = Pattern.compile(from); this.to = to; this.with = with == null ? null : Pattern.compile(with); this.not = not == null ? null : Pattern.compile(not); }
    }
    private static final List<P> ALL = new ArrayList<>();
    private static void p(String from, String to) { p(from, to, null, null); }
    private static void p(String from, String to, String with, String not) {
        try { ALL.add(new P(from, to, with, not)); } catch (java.util.regex.PatternSyntaxException refusedByAndroid) { /* see ci/icu_patterns.py */ }
    }

    /** What a text about ingredients looks like. */
    static final String INGREDIENTS = "アレルギ|アレルゲン|含み|含ま|含む|含有|混入|原材料|原料|特定原材料|使用して|成分";

    static {
        // amounts and limits
        p("([0-9,]+(?:万(?:[0-9,]+)?|千)?)円の(?:お返し|お釣り)", "找您$1日元");
        p("([0-9,]+(?:万(?:[0-9,]+)?|千)?)円(?:から|を)?お預かり(?:いた)?します", "收您$1日元");
        p("日替わり(?!で|に|ま)", "今日特餐", "どう|おすすめ|お勧め|ください|お願い|にし|代わり|売り切れ|まだ|残", "定食|ランチ|弁当|スープ|メニュー");
        p("番号でお呼び(?:いたし|し)ます", "会叫您的号码");
        p("書き置き", "事先写好的纸", "御朱印|朱印", null);
        p("電源オフ", "请关机");
        p("中ジョッキ", "中杯", "生", null);
        p("([0-9]+)両目", "第$1节车厢");
        p("何両目", "第几节车厢");
        p("([0-9]+)日分", "$1天的量");
        p("([0-9]+)(?:歳|才)未満", "未满$1岁");
        p("([0-9]+)(?:cm|㎝|センチ)未満", "不到$1厘米");
        p("([0-9]+)個買うと([0-9]+)個(?:無料|サービス|プレゼント|タダ)", "买$1送$2");
        p("([2-9]|[1-9][0-9]+)点(?=(?:以上|で|まで|限り|のみ|お買い|買|セット|ずつ|以内|を?お?持ち|ご試着|試着))", "$1件", "買|引|割|限|試着|商品|衣|お一人|購入|会計|品|OFF|オフ", "ポイント|得点|ゴール|満点|点数|スコア");
        p("最後の(?:一|1)点", "最后一件");
        p("([SMLX]{2,3})サイズ", "$1号");
        // time
        p("((?:午前|午後|朝|夜)?[0-9]+時(?:[0-9]+分|半)?)の?ちょっと前", "快到$1的时候（还没到）");
        p("([0-9]+(?:時|分|歳|人|名|個|枚|本))(?:の|より)?ちょっと(?:過ぎ|すぎ)", "$1多一点");
        // medicine and ingredients
        p("飲むのを?(?:やめ|止め|中止)", "停止服用", "薬|錠|症状|服用|痛|発疹|アレルギ|医師", null);
        p("(?<![焼き中華油])そば(?!に|で|の席|を通|へ|まで)", "荞麦", INGREDIENTS + "|小麦|卵|乳", "焼きそば|焼そば");
        // who does it: お…します is the speaker
        p("お電話(?:を)?(?:いた|差し上げ|さしあげ)?します|お電話(?:を)?(?:差し上げ|さしあげ)ます", "我们会打电话联系您");
        p("(?:こちらから)?ご連絡(?:を)?(?:いた|差し上げ|さしあげ)?します|ご連絡(?:を)?(?:差し上げ|さしあげ)ます", "我们会联系您");
        p("お呼び(?:いた)?します", "我们会叫您");
        p("お届け(?:いた)?します", "我们会送到");
        p("お預かり(?:いた)?します", "由我们保管", null, "円");
        p("お渡し(?:いた)?します", "我们会交给您");
        p("お持ち(?:いた)?します", "我给您拿来");
        p("お調べ(?:いた)?します", "我来查一下");
        p("お付けしますか|おつけしますか", "需要吗", null, "何|いく|どちら");
        p("お客様からご案内", "先接待这些顾客");
        // places and instructions
        p("出口から(?:降り|下り|おり)", "从出口下去");
        p("(?:1|一)(?:本|つ)手前の(道|角|信号)", "前一个路口（拐早了）", "曲が", null);
        p("在日中国(大使館|領事館|総領事館)", "中国驻日本$1");
        p("裏面まで", "正反两面");
        p("二度漬け|二度づけ", "蘸过的再蘸一次");
        p("(?:大変|かなり|とても|びしょびしょに|すごく)?濡れま(?:す|した)", "会被淋湿", null, "床|足元|路面|濡れません");
        p("本体", "主机", "ゲーム|ソフト|版|充電|電池|起動|動[かき]|コントローラ|カメラ", "価格|のみ|化粧|ファンデ|詰め?替");
        p("お?持ち込み", "带入", "液体|機内|荷物|刃物|ペット|ベビーカー|自転車", "飲食|食べ物|飲み物|弁当|禁止");
    }

    /** At most four, in the order of the list. {@code $1} of a hint is filled in from the text. */
    static List<String[]> hints(String text) {
        List<String[]> out = new ArrayList<>();
        for (P p : ALL) {
            if (out.size() >= 4) break;
            Matcher m = p.from.matcher(text);
            if (!m.find() || p.with != null && !p.with.matcher(text).find() || p.not != null && p.not.matcher(text).find()) continue;
            do {
                String to = p.to;
                for (int g = m.groupCount(); g > 0; g--) to = to.replace("$" + g, m.group(g) == null ? "" : chinese(m.group(g)));
                boolean same = false;
                for (String[] o : out) same |= o[0].equals(m.group());
                if (!same) out.add(new String[]{m.group(), to});
            } while (m.find() && out.size() < 4);
        }
        return out;
    }

    private static String chinese(String s) {
        return s.replace("午前", "上午").replace("午後", "下午").replace("朝", "早上").replace("夜", "晚上").replace("時", "点").replace("総領事館", "总领事馆").replace("領事館", "领事馆").replace("大使館", "大使馆")
                .replace("歳", "岁").replace("個", "个").replace("枚", "张").replace("本", "根").replace("名", "人");
    }
}
