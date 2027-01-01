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

import static org.junit.Assert.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import nie.translator.rtranslator.voice_translation.neural_networks.translation.Ask;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.HyRunner;

/** What happens around the model: remembering, checking, second tries, earlier turns. */
public class InterpreterTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private final List<Ask> asked = new ArrayList<>();

    private Interpreter with(Function<Ask, String> model, Interpreter.Store store) {
        return new Interpreter(new Interpreter.Model() {
            @Override public String run(Ask a, HyRunner.Partial p) { asked.add(a); return model.apply(a); }
            @Override public void runAll(List<Ask> l, HyRunner.Each e) { for (int i = l.size() - 1; i >= 0; i--) { asked.add(l.get(i)); l.get(i).answer = model.apply(l.get(i)); if (!e.done(i, l.get(i))) return; } }
            @Override public String name() { return "3"; }
        }, new PhraseTable(), new PhraseTable(), null, store);
    }

    @Test public void theSameSentenceIsTranslatedOnce() throws Exception {
        Interpreter it = with(a -> "这是译文。", null);
        assertEquals("这是译文。", it.translate("これは文です。", "jpn", "zho", null, null));
        assertEquals("这是译文。", it.translate("これは文です。", "jpn", "zho", null, null));
        assertEquals(1, asked.size());
        it.forget();
        it.translate("これは文です。", "jpn", "zho", null, null);
        assertEquals(2, asked.size());
    }

    @Test public void aLostNumberGetsASecondTryWithoutTheWordList() throws Exception {
        Interpreter it = with(a -> a.noHints ? "15点开门。" : "下午开门。", null);
        assertEquals("15点开门。", it.translate("15時に開きます。", "jpn", "zho", null, null));
        assertTrue(asked.size() >= 2);
        Interpreter never = with(a -> "下午开门。", null);
        assertEquals("下午开门。（没把握：原文里的数字 15）", never.translate("15時に開きます。", "jpn", "zho", null, null));
    }

    @Test public void noNumberIsMissing() {
        for (String[] x : new String[][]{{"夜11時を過ぎますと", "晚上11点以后"}, {"午後3時です", "15点"}, {"お一人様", "每位"}, {"2割引です", "打8折"}})
            assertEquals(x[0], new ArrayList<String>(), Interpreter.missingNumbers(x[0], x[1]));
        assertEquals(Arrays.asList("11"), Interpreter.missingNumbers("11番線です", "在111号站台"));
    }

    @Test public void earlierTurnsGoWithShortSentencesOnly() throws Exception {
        long[] now = {0};
        Turns turns = new Turns(() -> now[0]);
        turns.add("这趟电车去京都吗？", "この電車は京都に行きますか？");
        Interpreter it = with(a -> "では、次の電車に乗ります。", null);
        it.translate("那我坐下一趟。", "zho", "jpn", turns, null);
        assertEquals("这趟电车去京都吗？", asked.get(0).context);
        it.translate("请问从这里到最近的地铁站走路大概需要多长时间呢？", "zho", "jpn", turns, null);
        assertEquals("", asked.get(1).context);
        now[0] = Turns.FRESH_MS + 1;                // long ago
        it.translate("那我坐这一趟。", "zho", "jpn", turns, null);
        assertEquals("", asked.get(2).context);
    }

    @Test public void anAnswerWithContextIsNotKeptForOtherConversations() throws Exception {
        Turns turns = new Turns(() -> 0);
        turns.add("要加热吗？", "温めますか？");
        Interpreter it = with(a -> a.context.isEmpty() ? "はい。" : "はい、温めてください。", null);
        assertEquals("はい、温めてください。", it.translate("要的。", "zho", "jpn", turns, null));
        assertEquals("はい。", it.translate("要的。", "zho", "jpn", null, null));
    }

    @Test public void theModelRepeatingAnEarlierTurnIsNotBelieved() throws Exception {
        Turns turns = new Turns(() -> 0);
        turns.add("请问洗手间在什么地方？", "すみません、お手洗いはどこにありますか？");
        Interpreter it = with(a -> a.context.isEmpty() ? "ありがとうございました。" : "すみません、お手洗いはどこにありますか？", null);
        assertEquals("ありがとうございました。", it.translate("太谢谢你了。", "zho", "jpn", turns, null));
    }

    @Test public void aWithdrawnTurnIsForgotten() {
        Turns turns = new Turns(() -> 0);
        turns.add("甲", "こう");
        turns.add("乙", "おつ");
        turns.forget("乙", "おつ");
        assertEquals("甲", turns.context("zho"));
        assertEquals("こう", turns.context("jpn"));
    }

    @Test public void manyAtOnceComeBackUnderTheirOwnNumber() throws Exception {
        Interpreter it = with(a -> "译" + a.text, null);
        List<String> in = Arrays.asList("一行目の文字", "二行目の文字", "三行目の文字", "一行目の文字");
        String[] out = new String[4];
        it.translateAll(in, "jpn", "zho", (i, t) -> { out[i] = t; return true; });
        for (int i = 0; i < 4; i++) assertTrue(out[i], out[i] != null && out[i].startsWith("译"));
        int before = asked.size();
        it.translateAll(in, "jpn", "zho", (i, t) -> true);
        assertEquals(before, asked.size());
        int[] n = {0};
        with(a -> "译文", null).translateAll(in, "jpn", "zho", (i, t) -> { n[0]++; return false; });
        assertEquals(1, n[0]);
    }

    @Test public void whatWasTranslatedIsStillThereNextTime() throws Exception {
        File f = new File(folder.getRoot(), "a/translations.tsv");
        Interpreter it = with(a -> "译\t文\n二", new TranslationStore(f, "80"));
        String first = it.translate("文\nに", "jpn", "zho", null, null);
        int n = asked.size();
        assertEquals(first, with(a -> "别的", new TranslationStore(f, "80")).translate("文\nに", "jpn", "zho", null, null));
        assertEquals(n, asked.size());
        assertNull(new TranslationStore(f, "81").get("x"));      // a new version translates anew
        assertFalse(f.exists());
    }

    @Test public void aDoubtfulAnswerIsNotKeptForNextTime() throws Exception {
        File f = new File(folder.getRoot(), "translations.tsv");
        Interpreter it = with(a -> { a.sure = 0.4f; return "奇怪的菜"; }, new TranslationStore(f, "80"));
        it.translate("ふしぎ焼き", "jpn", "zho", null, null);
        assertEquals(0.4f, it.sureOf("ふしぎ焼き"), 0);
        assertEquals(0, new TranslationStore(f, "80").size());
        with(a -> "3万円です。", new TranslationStore(f, "80")).translate("要5万日元。", "zho", "jpn", null, null);     // FactCheck objects
        assertEquals(0, new TranslationStore(f, "80").size());
    }

    @Test public void aBrokenStoreIsNoHarm() throws Exception {
        File f = folder.newFile();
        Files.write(f.toPath(), new byte[]{'#', '8', '0', '\n', (byte) 0xff, (byte) 0xfe, '\t', 'x', '\n'});
        TranslationStore s = new TranslationStore(f, "80");
        assertNull(s.get("a"));
        s.put("a", "b");
        assertEquals("b", new TranslationStore(f, "80").get("a"));
        for (int i = 0; i < 3 * TranslationStore.MOST; i++) s.put("k" + i % 10, "v" + i);
        assertTrue(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8).size() <= 2 * TranslationStore.MOST + 2);
        s.clear();
        assertEquals(0, s.size());
        assertFalse(f.exists());
    }

    @Test public void chineseIsMended() {
        assertEquals("请在16点20分前出发。", ChineseCheck.mend("16時20分までに", "請在16时20分前出发。"));
        assertEquals("请注意", ChineseCheck.mend("ご注意", "请注意请注意"));
        assertEquals("考虑考虑", ChineseCheck.mend("考えて", "考虑考虑"));
        for (String t : new String[]{"下下周三见", "上上个月", "还有下下站"}) assertEquals(t, ChineseCheck.mend("", t));
        assertNull(ChineseCheck.wrong("空港までお願いします", "请送我去机场"));
        assertNull(ChineseCheck.wrong("20時まで営業", "营业至晚上8点"));
        assertEquals("时限24小时", ChineseCheck.mend("", "时限24小时"));
        assertEquals("否定", ChineseCheck.wrong("ここには入れませんので", "这里可以进入"));
        assertEquals("假名", ChineseCheck.wrong("お手洗い", "おてあらい"));
        assertNull(ChineseCheck.wrong("お手洗いは右です", "洗手间在右边"));
    }

    @Test public void noAllergenIsLeftOut() throws Exception {
        String ja = "小麦・卵・そばが混入する可能性があります。";
        assertEquals(Arrays.asList("小麦"), ChineseCheck.missingAllergens(ja, "可能混入鸡蛋、荞麦。"));
        assertEquals("可能混入鸡蛋、荞麦。（原文里还有：小麦）", with(a -> "可能混入鸡蛋、荞麦。", null).translate(ja, "jpn", "zho", null, null));
        assertEquals(new ArrayList<String>(), ChineseCheck.missingAllergens("確かに含まれます。いかがですか。", "确实含有。怎么样？"));
        assertEquals(new ArrayList<String>(), ChineseCheck.missingAllergens("卵焼きをください", "请给我这个"));
    }

    @Test public void aLetterNoJapaneseKnowsIsMended() {
        List<String[]> h = Arrays.asList(new String[]{"退烧药", "解熱剤"}, new String[]{"吧唧", "缶バッジ"});
        assertEquals("解熱剤を一箱ください。", JapaneseLetters.mend("解熱剓を一箱ください。", h));
        assertEquals("缶バッジはありますか？", JapaneseLetters.mend("缹バッジはありますか？", h));
        assertEquals("剓", JapaneseLetters.strange("剓を一箱"));
        for (String s : new String[]{"髙島屋の前で、喫茶店", "鯵と鱧と鰆、寿喜焼", "ヴィーガン〜①☎️"}) assertEquals("", JapaneseLetters.strange(s));
        assertNotNull(FactCheck.warning("这个有没有", "烧があります"));
    }

    @Test public void whatSomebodyInTroubleSaysIsNotDropped() {
        assertNotNull(FactCheck.warning("请帮我报警，我包没了。", "お手伝いいただけますか、私のバッグがなくなりました。"));
        assertNull(FactCheck.warning("请帮我报警，我包没了。", "警察を呼んでください。バッグがなくなりました。"));
        assertNull(FactCheck.warning("快叫救护车！", "早く救急車を呼んでください！"));
        assertEquals("要紧的词", ChineseCheck.wrong("お湯で手に火傷をしました。", "我用热水把手弄湿了。"));
        assertNull(ChineseCheck.wrong("火傷をしました。", "我烫伤了。"));
        assertNull(ChineseCheck.wrong("迷わず救急車を呼んでください。", "请马上拨打急救电话。"));
    }

    @Test public void twoPeopleOrThreeAreNotTwentyThree() {
        assertNotNull(FactCheck.warning("我们有两三个人。", "私たちは23人です。"));
        assertNull(FactCheck.warning("我们有两三个人。", "私たちは2、3人です。"));
    }

    @Test public void aQuestionStaysAQuestion() {
        assertNotNull(FactCheck.warning("会不会淋湿？", "濡れるかもしれません。"));
        for (String[] x : new String[][]{{"会不会淋湿？", "濡れますか？"}, {"能便宜点吗", "安くしてください。"}, {"这个多少钱", "おいくらですか。"}, {"我想问一下几点关门", "閉店は何時ですか。"}, {"这么好吃", "とてもおいしいです。"}})
            assertNull(x[0], FactCheck.warning(x[0], x[1]));
    }
}
