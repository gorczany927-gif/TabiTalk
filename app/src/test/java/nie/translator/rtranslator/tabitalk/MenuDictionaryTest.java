package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class MenuDictionaryTest {
    static MenuDictionary dict;

    @BeforeClass
    public static void load() throws Exception {
        Path p = Paths.get("src/main/assets/menu/ja_zh.tsv");
        if (!Files.exists(p)) p = Paths.get("app/src/main/assets/menu/ja_zh.tsv");
        try (InputStream in = new FileInputStream(p.toFile())) { dict = new MenuDictionary(in); }
    }

    static MenuDictionary dictOrLoad() throws Exception {
        if (dict == null) load();
        return dict;
    }

    private static String zh(String line) {
        MenuDictionary.Hit h = dict.lookup(line, true);
        return h == null ? null : h.chinese;
    }

    @Test
    public void dictionaryIsBig() {
        assertTrue(dict.size() > 300);
    }

    /** The words the v1.0.2 self-check got wrong on the phone. */
    @Test
    public void wordsTheModelGotWrong() {
        assertEquals("味噌炖青花鱼套餐", zh("鯖の味噌煮定食"));
        assertEquals("炸猪排套餐", zh("とんかつ定食"));
        assertEquals("烤鸡肉串", zh("焼き鳥"));
        assertEquals("鰤鱼（幼鱼）", zh("はまち"));
        assertEquals("醋拌章鱼", zh("たこ酢"));
        assertEquals("醋腌青花鱼", zh("しめ鯖"));
        assertEquals("鱿鱼刺身", zh("いか刺し"));
        assertEquals("日式高汤煎蛋卷", zh("だし巻き玉子"));
        assertEquals("营业时间", zh("営業時間"));
        assertEquals("日本清酒", zh("日本酒"));
    }

    /** Yakiniku cuts the model turned into names (中川, 茨拉米, 星野). */
    @Test
    public void yakinikuCuts() {
        assertEquals("牛肋条肉", zh("中落ちカルビ"));
        assertEquals("牛脸颊肉", zh("ツラミ"));
        assertEquals("牛横膈膜肉", zh("ハラミ"));
        assertEquals("上等牛肚", zh("上ミノ"));
        assertEquals("上等牛五花", zh("上カルビ"));
        assertEquals("带骨牛五花", zh("骨付きカルビ"));
        assertEquals("内脏拼盘", zh("ホルモン盛り合わせ"));
    }

    @Test
    public void pricesAndAmountsStayAsTheyAre() {
        assertEquals("酱油拉面 ¥850", zh("醤油ラーメン ￥850"));
        assertEquals("酱油拉面 850円", zh("醤油ラーメン　850円"));
        assertEquals("饺子（6个）", zh("餃子 (6個)"));
        assertEquals("烤鸡肉串（2串）", zh("焼き鳥（2本）"));
    }

    @Test
    public void bilingualLinesDropTheEnglishAndFixTheDollar() {
        assertEquals("毛豆 $3", zh("枝豆 Edamame S3"));
        assertEquals("泡菜拼盘 $7", zh("キムチ盛り合わせ Assorted KimchiS7"));
        assertEquals("牛脸颊肉 $10", zh("ツラミ Cheek $10"));
    }

    @Test
    public void combinations() {
        assertEquals("炸鸡套餐", zh("唐揚げ定食"));
        assertEquals("牛舌盖饭", zh("牛タン丼"));
        assertEquals("特级牛五花", zh("特上カルビ"));
    }

    /** Wrong or doubled words the real photographs brought up (ci/realset). */
    @Test
    public void realPhotoDishes() {
        String[][] want = {{"野菜そば（大）", "蔬菜荞麦面（大份）"}, {"生ビール（中）", "生啤酒（中杯）"}, {"瓶ビール（中）", "瓶装啤酒（中瓶）"}, {"まぐろ中とろ", "金枪鱼中腹"},
                {"まぐろ大とろ・中とろ", "金枪鱼大腹／金枪鱼中腹"}, {"濃厚豚骨魚介スープ", "浓厚豚骨海鲜汤"}, {"若鶏半身揚げ", "炸半只嫩鸡"}, {"塩ざんぎ", "盐味北海道炸鸡块"},
                {"皮付きポテトフライ", "带皮炸薯条"}, {"生姜焼定食", "姜汁烧肉套餐"}, {"天ざるそば", "天妇罗配荞麦凉面"}, {"そら豆", "蚕豆"}};
        for (String[] w : want) assertEquals(w[0], w[1], zh(w[0]));
    }

    @Test
    public void oneMisreadCharacterIsFixed() {
        MenuDictionary.Hit h = dict.lookup("ボテトフライ", true);
        assertEquals("炸薯条", h.chinese);
        assertTrue(h.corrected);
        assertEquals("ポテトフライ", h.japanese);
        assertEquals("炸薯条", dict.lookup("ボテトフライ", false).chinese);   // ボ and ポ look alike: fixed in clear text too
        assertNull(dict.lookup("ポネトフライ", false));                    // ネ and テ do not
        assertNull(zh("塩ラー"));                 // too short to guess
        assertNull(zh("お客様へのお願い"));        // not a menu word
    }

    @Test
    public void splitKeepsWordsOnly() {
        MenuDictionary.Parts p = MenuDictionary.split("● 生ビール (中) ¥600");
        assertEquals("生ビール(中)", p.core);
        assertEquals(" ¥600", p.extra);
        assertFalse(MenuDictionary.split("Assorted Kimchi").core.isEmpty());   // English only: left for the model
    }

    @Test
    public void hintsForTheModel() {
        java.util.List<String[]> e = dict.entriesIn("和牛上カルビとタン塩のセット");
        assertEquals("上カルビ", e.get(0)[0]);
        boolean hasTanShio = false;
        for (String[] x : e) if (x[0].equals("タン塩")) hasTanShio = true;
        assertTrue(hasTanShio);
    }
    @Test
    public void unreadableFishIsGuessedOnlyInMenuContext() throws Exception {
        MenuDictionary d = dictOrLoad();
        MenuDictionary.Hit h = d.guessUnreadable("縦の開き");
        assertNotNull(h);
        assertEquals("𩸽の開き", h.japanese);
        assertTrue(h.chinese, h.chinese.contains("推测") && h.chinese.contains("多线鱼"));
        assertNull(d.guessUnreadable("縦書き"));         // not a dish: left for the model
        assertNull(d.guessUnreadable("ポテトフライ"));   // nothing to guess
    }

    /** Real ticket-machine photo (2026-12-29): 丼 came out as 井, そば as そは. */
    @Test
    public void lookalikesFromRealPhotos() throws Exception {
        MenuDictionary d = dictOrLoad();
        assertEquals("かつ丼セット", MenuDictionary.fixReading("かつ井セット"));
        assertEquals("ミニ親子丼セット", MenuDictionary.fixReading("ミニ親子井セット"));
        for (String same : new String[]{"天井", "三井住友", "井の頭線", "松井", "吉祥寺・井の頭公園"}) assertEquals(same, MenuDictionary.fixReading(same));
        assertEquals("荞麦面", d.lookup("そは", false).chinese);
        assertEquals("咖喱", d.lookup("力レー", false).chinese);
        assertEquals("荞麦面／乌冬面", d.lookup("そは・うどん", false).chinese);
        for (String unknown : new String[]{"はい", "ここ", "縦書き", "三井"}) assertNull(unknown, d.lookup(unknown, false));
    }
}
