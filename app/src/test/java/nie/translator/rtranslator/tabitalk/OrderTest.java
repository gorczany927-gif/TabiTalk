package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class OrderTest {
    @Test
    public void theStaffReadTheMenusOwnWords() {
        Order o = new Order();
        o.change("唐揚げ定食", "炸鸡套餐", 980, false, 1, 1);
        o.change("生ビール", "生啤酒", 580, false, 1, 1);
        o.change("生ビール", "生啤酒", 580, false, 1, 1);
        o.toggle(Order.REQUESTS[0]);
        assertEquals("すみません、注文をお願いします。唐揚げ定食を一つ、生ビールを二つ、お願いします。取り皿をお願いします。", o.spoken());
        assertEquals("唐揚げ定食　一つ\n生ビール　二つ\n取り皿をお願いします。", o.japanese());
        assertEquals(3, o.portions());
        assertEquals("合计 2,140円", o.totalInChinese());
    }

    @Test
    public void aPriceThatIsNotKnownIsSaidNotGuessed() {
        Order o = new Order();
        o.change("おまかせ", "主厨推荐", Order.price(Collections.singletonList(PhotoRows.UNSURE_PRICE)), false, 1, 1);
        assertEquals("价格没看清", o.totalInChinese());
        o.change("枝豆", "毛豆", 380, false, 2, 1);
        assertEquals("合计 760円（另有 1 样价格没算进去）", o.totalInChinese());
        assertEquals(0, Order.price(Arrays.asList("390円", "490円")));     // 並 and 大盛: which one is asked for is not known
        assertEquals(1050, Order.price(Collections.singletonList("1,050円")));
        assertEquals(1050, Order.price(Collections.singletonList("￥1050")));
        assertEquals(0, Order.price(Collections.emptyList()));
    }

    @Test
    public void soldOutLeavesTheTotalAndTheSentence() {
        Order o = new Order();
        o.change("枝豆", "毛豆", 380, false, 1, 1);
        o.change("冷奴", "凉拌豆腐", 350, false, 1, 1);
        o.find("冷奴", 350).soldOut = true;
        assertEquals(380, o.total());
        assertFalse(o.spoken().contains("冷奴"));
        assertEquals(1, o.portions());
    }

    @Test
    public void lessThanOneLeavesTheOrder() {
        Order o = new Order();
        assertEquals(0, o.change("枝豆", "毛豆", 380, false, -1, 1));
        o.change("枝豆", "毛豆", 380, false, 1, 1);
        assertEquals(0, o.change("枝豆", "毛豆", 380, false, -1, 1));
        assertTrue(o.lines.isEmpty());
        assertEquals("", o.totalInChinese());
    }

    @Test
    public void breakfastIsNotOrderedAgainAtDinner() {
        Order o = new Order();
        o.change("モーニング", "早餐套餐", 500, false, 1, 1000);
        o.freshen(1000 + 60_000);
        assertEquals(1, o.lines.size());
        o.freshen(1000 + Order.FORGOTTEN_AFTER_MS + 1);
        assertTrue(o.lines.isEmpty());
    }

    @Test
    public void theNameIsWhatStandsOnTheMenu() {
        assertEquals("ざんぎ", Order.dishName("■ざんぎ", false));
        assertEquals("若鶏半身揚げ", Order.dishName("若鶏半身揚げ……880円", true));
        assertEquals("牛丼(並)", Order.dishName("牛丼(並)", false));
        assertEquals("餃子 (6個)", Order.dishName("餃子 (6個)", false));
        assertEquals("海老天丼", Order.dishName("3. 海老天丼", false));
        assertEquals("海老天丼", Order.dishName("③海老天丼 ￥1,280（税込）", true));
        assertEquals("ラーメン", Order.dishName("ラーメン…", false));
        assertNull(Order.dishName("SALE 50%", false));
        assertNull(Order.dishName("980円", true));
    }

    @Test
    public void noticesAreNoDishes() {
        for (String s : new String[]{"お会計はレジでお願いします", "税込価格", "営業時間 10:00〜22:00", "食券をお買い求めください", "売切", "本日"}) assertFalse(s, Order.isDish(s));
        for (String s : new String[]{"本日の刺身盛り合わせ", "おすすめ三点盛り", "生ビール", "ご飯(大盛り無料)", "日替わり定食"}) assertTrue(s, Order.isDish(s));
        assertFalse(Order.isDish(null));
    }

    @Test
    public void everyRequestIsAPoliteSentence() {
        for (String[] r : Order.REQUESTS) assertTrue(r[1], r[1].matches(".*(ください|お願いします|食べます)。"));
        for (String[] a : Order.ALLERGIES) assertTrue(Order.allergy(a[1]).startsWith(a[1] + "アレルギー"));
        assertEquals("十", Order.count(10));
        assertEquals("11個", Order.count(11));
    }

    @Test public void survivesTheAppBeingClosed() {
        Order o = new Order(), p = new Order();
        o.change("唐揚げ定食", "炸鸡套餐", 850, false, 2, 1000);
        o.change("おまかせ\t刺身", "刺身拼盘", 0, true, 1, 2000);
        o.lines.get(1).soldOut = true;
        o.toggle(Order.REQUESTS[1]);
        p.unpack(o.pack());
        assertEquals(o.chinese(), p.chinese());
        assertEquals(2, p.countOf("唐揚げ定食", 850));
        assertEquals(1700, p.total());
        assertEquals(false, p.hasAllergy());
        o.toggle(new String[]{"对花生过敏", Order.allergy("ピーナッツ")});
        assertEquals(true, o.hasAllergy());
        assertEquals(true, p.lines.get(1).soldOut);
        assertEquals(true, p.has(Order.REQUESTS[1]));
        p.freshen(2000 + Order.FORGOTTEN_AFTER_MS + 1);
        assertEquals(0, p.lines.size());
        for (String broken : new String[]{null, "", "x", "1\nD\ta", "1\nD\ta\tb\tc\td\te\tf"}) { p.unpack(broken); assertEquals(0, p.lines.size()); }
    }
}
