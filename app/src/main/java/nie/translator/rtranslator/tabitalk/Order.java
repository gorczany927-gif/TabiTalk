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

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 点菜单: dishes picked from a photographed menu. What the staff read is the menu's own lettering and fixed sentences; no
 * translation takes part, so nothing on it can be mistranslated. Pure Java, unit-tested. Used on the main thread.
 */
final class Order {
    static final class Line {
        /** As it stands on the menu, without its price. */
        final String japanese;
        final String chinese;
        /** In yen; 0 when it could not be read for certain or the menu gives several. */
        final int price;
        /** The recogniser was not sure of the lettering: the owner should point at the menu too. */
        final boolean unsure;
        int count;
        boolean soldOut;
        Line(String japanese, String chinese, int price, boolean unsure) { this.japanese = japanese; this.chinese = chinese; this.price = price; this.unsure = unsure; }
    }

    /** Fixed requests: Chinese button, Japanese sentence. */
    static final String[][] REQUESTS = {
            {"小碟子", "取り皿をお願いします。"}, {"水", "お水をお願いします。"}, {"打包带走", "持ち帰りでお願いします。"}, {"在店里吃", "店内で食べます。"},
            {"不要辣", "辛くしないでください。"}, {"不要葱", "ネギ抜きでお願いします。"}, {"不要芥末", "わさび抜きでお願いします。"}, {"饮料去冰", "飲み物は氷なしでお願いします。"},
            {"米饭少一点", "ご飯は少なめでお願いします。"}, {"筷子", "お箸をお願いします。"}, {"勺子和叉子", "スプーンとフォークをお願いします。"}, {"一起上菜", "料理は一緒に出してください。"},
    };

    /** 过敏: what the owner cannot eat. */
    static final String[][] ALLERGIES = {
            {"花生", "ピーナッツ"}, {"坚果", "ナッツ"}, {"虾", "エビ"}, {"螃蟹", "カニ"}, {"鸡蛋", "卵"}, {"牛奶", "乳製品"}, {"小麦", "小麦"}, {"荞麦", "そば"}, {"鱼", "魚"}, {"贝类", "貝類"}, {"芝麻", "ごま"}, {"大豆", "大豆"},
    };

    static String allergy(String food) { return food + "アレルギーがあります。入っている料理があれば教えてください。"; }

    /** The order being put together; kept while other photographs are taken. */
    static final Order CURRENT = new Order();
    static final long FORGOTTEN_AFTER_MS = 3 * 60 * 60 * 1000L;

    final List<Line> lines = new ArrayList<>();
    final List<String[]> requests = new ArrayList<>();
    private long touched;

    /** An order of this morning is not continued at dinner. */
    void freshen(long now) {
        if (touched > 0 && now - touched > FORGOTTEN_AFTER_MS) clear();
    }

    void clear() { lines.clear(); requests.clear(); touched = 0; }

    /** The same name at another price is another dish: the large one, or the one with rice. */
    Line find(String japanese, int price) {
        for (Line l : lines) if (l.japanese.equals(japanese) && l.price == price) return l;
        return null;
    }

    int countOf(String japanese, int price) { Line l = find(japanese, price); return l == null ? 0 : l.count; }

    /** Adds {@code change} portions (may be negative); a dish with none left leaves the order. */
    int change(String japanese, String chinese, int price, boolean unsure, int change, long now) {
        touched = now;
        Line l = find(japanese, price);
        if (l == null) {
            if (change <= 0) return 0;
            lines.add(l = new Line(japanese, chinese, price, unsure));
        }
        if (change > 0) l.soldOut = false;      // asked for again
        l.count = Math.max(0, Math.min(99, l.count + change));
        if (l.count == 0) lines.remove(l);
        return l.count;
    }

    void toggle(String[] request) {
        for (String[] r : requests) if (r[1].equals(request[1])) { requests.remove(r); return; }
        requests.add(request);
    }

    boolean has(String[] request) {
        for (String[] r : requests) if (r[1].equals(request[1])) return true;
        return false;
    }

    boolean hasAllergy() { for (String[] r : requests) if (r[1].contains("アレルギー")) return true; return false; }

    int portions() { int n = 0; for (Line l : lines) if (!l.soldOut) n += l.count; return n; }

    int total() { int n = 0; for (Line l : lines) if (!l.soldOut) n += l.count * l.price; return n; }

    /** Dishes whose price is not in {@link #total}. */
    int withoutPrice() { int n = 0; for (Line l : lines) if (!l.soldOut && l.price == 0) n++; return n; }

    /** 合计 2,930円, and what is missing from it. */
    String totalInChinese() {
        int none = withoutPrice(), t = total();
        if (t == 0) return none > 0 ? "价格没看清" : "";
        return "合计 " + yen(t) + (none > 0 ? "（另有 " + none + " 样价格没算进去）" : "");
    }

    static String yen(int v) { return String.format(java.util.Locale.US, "%,d円", v); }

    // ---------- what the staff read and hear ----------

    private static final String[] COUNT = {"", "一つ", "二つ", "三つ", "四つ", "五つ", "六つ", "七つ", "八つ", "九つ", "十"};

    static String count(int n) { return n < COUNT.length ? COUNT[n] : n + "個"; }

    static final String HEADING = "注文をお願いします";

    /** 「すみません、注文をお願いします。唐揚げ定食を一つ、生ビールを二つ、お願いします。取り皿をお願いします。」 */
    String spoken() {
        StringBuilder sb = new StringBuilder("すみません、注文をお願いします。");
        boolean any = false;
        for (Line l : lines) if (!l.soldOut) { sb.append(l.japanese.replaceAll("[（(][^）)]*[）)]", "")).append("を").append(count(l.count)).append("、"); any = true; }
        if (any) sb.append("お願いします。");
        for (String[] r : requests) sb.append(r[1]);
        return sb.toString();
    }

    // ---------- the phone may end the app while the camera is open ----------

    String pack() {
        StringBuilder sb = new StringBuilder().append(touched);
        for (Line l : lines) sb.append("\nD\t").append(flat(l.japanese)).append('\t').append(flat(l.chinese)).append('\t').append(l.price).append('\t').append(l.unsure).append('\t').append(l.count).append('\t').append(l.soldOut);
        for (String[] r : requests) sb.append("\nR\t").append(flat(r[0])).append('\t').append(flat(r[1]));
        return sb.toString();
    }

    private static String flat(String s) { return s.replaceAll("[\t\n\r]+", " "); }

    /** Takes over a packed order; a damaged one is an empty one. */
    void unpack(String packed) {
        clear();
        if (packed == null || packed.isEmpty()) return;
        try {
            String[] rows = packed.split("\n");
            for (int i = 1; i < rows.length; i++) {
                String[] c = rows[i].split("\t", -1);
                if (c[0].equals("R")) { requests.add(new String[]{c[1], c[2]}); continue; }
                Line l = new Line(c[1], c[2], Integer.parseInt(c[3]), Boolean.parseBoolean(c[4]));
                l.count = Integer.parseInt(c[5]);
                l.soldOut = Boolean.parseBoolean(c[6]);
                lines.add(l);
            }
            touched = Long.parseLong(rows[0]);
        } catch (RuntimeException e) { clear(); }
    }

    /** One line per dish for the history. */
    String japanese() {
        StringBuilder sb = new StringBuilder();
        for (Line l : lines) if (!l.soldOut) sb.append(l.japanese).append("　").append(count(l.count)).append('\n');
        for (String[] r : requests) sb.append(r[1]).append('\n');
        return sb.toString().trim();
    }

    String chinese() {
        StringBuilder sb = new StringBuilder();
        for (Line l : lines) if (!l.soldOut) sb.append(l.chinese).append(" ×").append(l.count).append(l.price > 0 ? "  " + yen(l.price * l.count) : "").append('\n');
        for (String[] r : requests) sb.append(r[0]).append('\n');
        String t = totalInChinese();
        return (sb + t).trim();
    }

    // ---------- from the photograph ----------

    private static final Pattern MARKS = Pattern.compile("^[\\s■□◆◇●○◎★☆▲△▼▽※＊*・･.．。、,，:：;；|｜\\-—_~〜「」『』<>＜＞]+|[\\s■□◆◇●○◎★☆▲△▼▽※＊*・･.…‥．。、,，:：;；|｜\\-—_~〜<>＜＞]+$");
    private static final Pattern NUMBERED = Pattern.compile("^(?:[0-9]{1,3}[.．:：)）、]\\s*|[①-⑳]\\s*|[(（][0-9]{1,2}[)）]\\s*)(?=\\D)");
    private static final Pattern PRICE_AT_END = Pattern.compile("[\\s.…‥・･·:：]*[¥￥]?\\s*[0-9][0-9,.]*\\s*円?\\s*(?:[(（]?(?:税込|税抜|税別)[)）]?)?\\s*$");

    /** The dish as the staff know it: ■ざんぎ …… 280円 → ざんぎ. Null when no name is left. */
    static String dishName(String original, boolean priceInside) {
        String s = original.replace('\n', ' ').trim();
        if (priceInside) s = PRICE_AT_END.matcher(s).replaceFirst("");
        for (int i = 0; i < 2; i++) { s = MARKS.matcher(s).replaceAll(""); s = NUMBERED.matcher(s).replaceFirst(""); }
        int letters = 0;
        for (int i = 0; i < s.length(); i++) { char c = s.charAt(i); if (c >= 'ぁ' && c <= 'ヺ' || c >= '一' && c <= '鿿') letters++; }
        return letters == 0 || s.length() > 30 ? null : s;
    }

    private static final Pattern YEN = Pattern.compile("([0-9][0-9,]*)");

    /** The price of one portion, 0 when unread, unsure or different for different sizes. */
    static int price(List<String> prices) {
        int found = 0;
        for (String p : prices) {
            if (PhotoRows.UNSURE_PRICE.equals(p)) return 0;
            Matcher m = YEN.matcher(p);
            if (!m.find()) return 0;
            int v;
            try { v = Integer.parseInt(m.group(1).replace(",", "")); } catch (NumberFormatException e) { return 0; }
            if (found > 0 && found != v) return 0;
            found = v;
        }
        return found > 200000 ? 0 : found;
    }

    /** Sentences are no dishes: 「お会計はレジでお願いします」, 「10:00〜22:00」, 「税込価格」. */
    private static final Pattern NOT_A_DISH = Pattern.compile("ください|下さい|ます$|です$|ません|お会計|会計|営業|時間|税込|税抜|税別|価格|料金|お品書|メニュー|食券|お釣|おつり|両替|現金|領収|注意|禁煙|喫煙|電話|定休|ラストオーダー|^本日$|^おすすめ$|[0-9]{1,2}[:：][0-9]{2}|お願い|受付|案内|千円札|硬貨|紙幣|売切|売り切れ|準備中");

    private static final Pattern FOOD = Pattern.compile("焼|揚|煮|蒸|炒|刺|造り|丼|[麺麵]|飯|めし|鍋|汁|酒|酎|ビール|ハイボール|サワー|ワイン|定食|そば|蕎麦|うどん|ラーメン|らーめん|カレー|サラダ|スープ|茶|コーヒー|珈琲|ジュース|コーラ|水割|魚|肉|鶏|鳥|牛|豚|馬|海老|エビ|えび|いか|イカ|たこ|タコ|鮪|まぐろ|鮭|鯖|さば|貝|蟹|カニ|串|漬|酢|寿司|鮨|にぎり|巻|セット|ランチ|御膳|弁当|豆腐|冷奴|枝豆|玉子|卵|たまご|ポテト|フライ|カツ|コロッケ|餃子|チャーハン|唐|天ぷら|つまみ|トマト|チーズ|パン|トースト|ケーキ|パフェ|アイス|ソフト|プリン|餅|だんご|ライス|キムチ|ナムル|ホルモン|カルビ|ロース|タン|ハラミ|つくね|手羽|ねぎま|レバー");

    static boolean looksLikeFood(String name) { return FOOD.matcher(name).find(); }

    static boolean isDish(String name) { return name != null && !NOT_A_DISH.matcher(name).find(); }
}
