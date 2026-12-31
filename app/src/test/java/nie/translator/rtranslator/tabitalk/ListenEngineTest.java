package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Transport tests for 收听 with fake recognition and translation: sentences A, B, C are spoken one after
 * another and each must come out once, in order, translated, even when recognition or translation stalls for
 * up to 10 s and B is spoken entirely while A is still being processed.
 */
public class ListenEngineTest {
    static final int SR = 16000, FRAME = 512;
    static final short A = 3000, B = 4000, C = 5000;
    /** What the fake recogniser "hears" for each sentence: Japanese-length text, so LanguageCheck leaves it alone. */
    static final String WA = "あいうえおかきくけこです。", WB = "さしすせそたちつてとです。", WC = "なにぬねのはひふへほです。";
    static String word(char c) { return c == 'A' ? WA : c == 'B' ? WB : WC; }

    /** Recognises which "sentences" (constant levels) a piece holds. */
    static final class FakeAsr implements ListenEngine.Recognizer {
        final long stallMs; final boolean whisperLike; final List<Long> calls = new ArrayList<>();
        FakeAsr(long stallMs, boolean whisperLike) { this.stallMs = stallMs; this.whisperLike = whisperLike; }
        @Override public String recognize(float[] a) throws Exception {
            synchronized (calls) { calls.add(System.currentTimeMillis()); }
            Thread.sleep(stallMs);
            StringBuilder out = new StringBuilder();
            char last = 0; int run = 0;
            for (float v : a) {
                int s = Math.round(v * 32768);
                char c = s == A ? 'A' : s == B ? 'B' : s == C ? 'C' : 0;
                run = c == last ? run + 1 : 1;
                last = c;
                if (c != 0 && run == SR / 4 && out.indexOf(word(c)) < 0) out.append(word(c));
            }
            return out.toString();
        }
        @Override public boolean inventsTextInNoise() { return whisperLike; }
    }

    static final class FakeMt implements ListenEngine.Translator {
        final long stallMs;
        FakeMt(long stallMs) { this.stallMs = stallMs; }
        @Override public String translate(String ja) throws Exception { Thread.sleep(stallMs); return "译" + ja; }
    }

    static ListenEngine engine(ListenEngine.Recognizer asr, ListenEngine.Translator mt, boolean keepEverything) {
        ListenPipeline pipe = new ListenPipeline(SR, FRAME);
        pipe.keepEverything = keepEverything;
        pipe.gain.maxGain = 1f;   // keep the levels exact for the fake recogniser
        ListenPipeline.Vad vad = f -> Math.abs(f[0]) > 1000;
        return new ListenEngine(SR, FRAME, pipe, vad, asr, mt, new ListenEngine.Listener() {
            @Override public void changed() { }
            @Override public void status(String s) { }
        });
    }

    /** silence 0.5 s, A 2 s, silence 1 s, B 2 s, silence 1 s, C 2 s, silence 1.5 s; fed in real time / speed */
    static void speak(ListenEngine e, int speedup) throws InterruptedException {
        speakOnce(e, speedup);
        e.finishInput();
    }

    static void speakOnce(ListenEngine e, int speedup) throws InterruptedException {
        int[][] script = {{0, 500}, {A, 2000}, {0, 1000}, {B, 2000}, {0, 1000}, {C, 2000}, {0, 1500}};
        long frameNs = FRAME * 1_000_000_000L / SR / speedup;
        long t = System.nanoTime();
        for (int[] part : script) {
            int frames = part[1] * SR / 1000 / FRAME;
            for (int i = 0; i < frames; i++) {
                short[] f = new short[FRAME];
                java.util.Arrays.fill(f, (short) part[0]);
                e.offerFrame(f);
                t += frameNs;
                long wait = t - System.nanoTime();
                if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
            }
        }
    }

    private static String texts(ListenEngine e) {
        StringBuilder sb = new StringBuilder();
        synchronized (e.rows) { for (ListenEngine.Row r : e.rows) sb.append(r.japanese).append('=').append(r.chinese).append(' '); }
        return sb.toString().trim();
    }

    private void run(long asrStall, long mtStall, boolean keepEverything) throws Exception {
        FakeAsr asr = new FakeAsr(asrStall, !keepEverything);
        ListenEngine e = engine(asr, new FakeMt(mtStall), keepEverything);
        e.start(1);
        speak(e, 4);   // 4x real time keeps the test short; stalls are real time
        assertTrue("finished", e.awaitIdle(60_000));
        String got = texts(e);
        assertEquals("asr " + asrStall + " mt " + mtStall + " keep " + keepEverything + ": " + got,
                WA + "=译" + WA + " " + WB + "=译" + WB + " " + WC + "=译" + WC, got);
        assertEquals(0, e.stats.lostMs.get());
        e.shutdown();
    }

    @Test public void noStalls() throws Exception { run(0, 0, true); run(0, 0, false); }
    @Test public void recognitionStalls() throws Exception { run(2000, 0, true); run(5000, 0, true); run(10_000, 0, false); }
    @Test public void translationStalls() throws Exception { run(0, 2000, true); run(0, 5000, false); run(0, 10_000, true); }
    @Test public void bothStall() throws Exception { run(5000, 10_000, true); run(10_000, 5000, false); }

    @Test
    public void bIsRecognisedWhileAIsStillBeingTranslated() throws Exception {
        ListenEngine e = engine(new FakeAsr(100, false), new FakeMt(10_000), true);
        e.start(1);
        speak(e, 4);
        assertTrue(e.awaitIdle(60_000));
        ListenEngine.Row a = e.rows.get(0), b = e.rows.get(1);
        assertEquals(WA, a.japanese);
        assertEquals(WB, b.japanese);
        assertTrue("B recognised before A's translation finished", b.recognisedAt < a.translatedAt);
        e.shutdown();
    }

    @Test
    public void overflowIsCountedNotHidden() throws Exception {
        ListenEngine e = engine(new FakeAsr(3000, false), new FakeMt(0), true);
        e.maxQueuedPieces = 1;
        e.start(1);
        speak(e, 8);
        assertTrue(e.awaitIdle(60_000));
        int heard = e.rows.size();
        assertTrue(heard < 3 || e.stats.lostMs.get() == 0);
        if (heard < 3) assertTrue("lost time reported", e.stats.lostMs.get() > 0);
        e.shutdown();
    }

    /** An English announcement read as 「はい」 by the Japanese recogniser. */
    static final class EnglishAsr implements ListenEngine.Recognizer {
        @Override public String recognize(float[] a) { return a.length > SR ? "はい" : ""; }
        @Override public boolean inventsTextInNoise() { return false; }
    }

    @Test
    public void englishIsLabelledOrTranslatedNotReadAsJapanese() throws Exception {
        // no multilingual recogniser: labelled, not translated as 「是的」
        ListenEngine e = engine(new EnglishAsr(), new FakeMt(0), true);
        e.start(1);
        speak(e, 4);
        assertTrue(e.awaitIdle(60_000));
        for (ListenEngine.Row r : e.rows) { assertEquals("?", r.language); assertTrue(r.chinese, r.chinese.contains("英语")); }
        assertTrue(e.stats.otherLanguage.get() > 0);
        e.shutdown();
        // with one: the English text is translated from English and labelled
        ListenEngine f = engine(new EnglishAsr(), new ListenEngine.Translator() {
            @Override public String translate(String ja) { return "日译" + ja; }
            @Override public String translate(String t, String lang) { return lang + "译" + t; }
        }, true);
        f.setSecondOpinion(a -> new String[]{"en", "Please stand behind the yellow line."});
        f.start(1);
        speak(f, 4);
        assertTrue(f.awaitIdle(60_000));
        assertFalse(f.rows.isEmpty());
        for (ListenEngine.Row r : f.rows) assertEquals("（英语广播）en译Please stand behind the yellow line.", r.chinese);
        f.shutdown();
    }

    /** Seen on the emulated phone: a humming microphone gave 「えっ」 and "." and the page showed "（英语广播）.". */
    @Test
    public void aFullStopIsNotAnEnglishAnnouncement() throws Exception {
        ListenEngine e = engine(new EnglishAsr(), new FakeMt(0), true);
        e.setSecondOpinion(a -> new String[]{"en", "."});
        e.start(1);
        speak(e, 4);
        assertTrue(e.awaitIdle(60_000));
        assertTrue(e.rows.isEmpty());
        assertTrue(e.stats.filtered.get() > 0);
        e.shutdown();
    }

    @Test
    public void genuineThankYouIsKept() {
        assertFalse(ListenEngine.isNoise("ありがとうございました。", false, 0));        // ReazonSpeech/SenseVoice: never dropped
        assertFalse(ListenEngine.isNoise("ありがとうございました", true, 900));          // Whisper, clearly spoken
        assertTrue(ListenEngine.isNoise("ありがとうございました", true, 200));           // Whisper, barely any voice
        assertTrue(ListenEngine.isNoise("ご視聴ありがとうございました", true, 2000));    // the classic Whisper invention
        assertFalse(ListenEngine.isNoise("はい", true, 300));
    }

    /** Three pieces, each with its own words. */
    static ListenEngine.Recognizer says(String a, String b, String c) {
        return new ListenEngine.Recognizer() {
            @Override public String recognize(float[] x) {
                for (float v : x) { int s = Math.round(v * 32768); if (s == A) return a; if (s == B) return b; if (s == C) return c; }
                return "";
            }
            @Override public boolean inventsTextInNoise() { return false; }
        };
    }

    @Test
    public void whatOnlyTheSecondOneHeardIsPutIn() throws Exception {
        ListenEngine e = engine(says("これ。", "", "はい。"), new FakeMt(0), true);
        ListenEngine.Recognizer two = says("この切符では、特急にはお乗りいただけません。", "ドアが閉まります。", "。");
        e.setSecondOpinion(a -> new String[]{"ja", two.recognize(a)});
        e.start(1);
        speak(e, 4);
        assertTrue(e.awaitIdle(60_000));
        assertEquals("この切符では、特急にはお乗りいただけません=译この切符では、特急にはお乗りいただけません ドアが閉まります=译ドアが閉まります", texts(e));   // はい, of which the second one heard nothing, was a noise
        assertTrue(e.stats.added.get() > 20);
        assertTrue(e.stats.summary().contains("补回"));
        e.shutdown();
    }

    @Test
    public void tooLittleTextForTheTimeSaysSo() throws Exception {
        ListenEngine e = engine(says("ただいま到着の電車は", "", ""), new FakeMt(0), true);
        e.setSecondOpinion(a -> new String[]{"ja", "ただいま到着の電車は"});
        e.start(1);
        // 8 s of voice, ten syllables
        int frames = 8 * SR / FRAME;
        for (int i = 0; i < 20; i++) e.offerFrame(new short[FRAME]);
        for (int i = 0; i < frames; i++) { short[] f = new short[FRAME]; java.util.Arrays.fill(f, A); e.offerFrame(f); if (i % 50 == 0) Thread.sleep(20); }
        for (int i = 0; i < 100; i++) e.offerFrame(new short[FRAME]);
        e.finishInput();
        assertTrue(e.awaitIdle(60_000));
        assertTrue(texts(e), texts(e).contains("（没听全）"));
        e.shutdown();
    }

    /** 「中央線は、およそ20分」, half a second, 「遅れて運転しております」: one sentence, one row. */
    @Test
    public void aSentenceCutAtAPauseIsOneRow() throws Exception {
        ListenEngine e = engine(says("中央線は、人身事故の影響で、およそ20分、", "遅れて運転しております。", "ご迷惑をおかけいたします。"), new FakeMt(0), true);
        e.start(1);
        int[][] script = {{0, 500}, {A, 2000}, {0, 700}, {B, 2000}, {0, 700}, {C, 2000}, {0, 1500}};
        for (int[] part : script) for (int i = 0; i < part[1] * SR / 1000 / FRAME; i++) {
            short[] f = new short[FRAME];
            java.util.Arrays.fill(f, (short) part[0]);
            e.offerFrame(f);
            if (i % 10 == 0) Thread.sleep(30);
        }
        e.finishInput();
        assertTrue(e.awaitIdle(60_000));
        assertEquals("中央線は、人身事故の影響で、およそ20分、遅れて運転しております。=译中央線は、人身事故の影響で、およそ20分、遅れて運転しております。 ご迷惑をおかけいたします。=译ご迷惑をおかけいたします。", texts(e));
        e.shutdown();
    }
}
