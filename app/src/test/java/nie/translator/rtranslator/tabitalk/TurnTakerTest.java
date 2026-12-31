package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class TurnTakerTest {
    private static final int RATE = 16000, FRAME = 512, MS = 32;
    private final List<String> events = new ArrayList<>();
    private TurnTaker taker;
    private String hear;                 // what the recogniser would say at a pause

    private TurnTaker make() {
        taker = new TurnTaker(RATE, FRAME, new TurnTaker.Early() {
            @Override public void onPause(float[] piece, int voiced) {
                events.add("pause");
                if (hear != null) taker.heardAtPause(voiced, hear, "jpn");
            }
            @Override public void onResume() { events.add("resume"); }
        });
        return taker;
    }

    /** Feeds time until the turn ends; returns the milliseconds of silence that it took, or -1. */
    private int feed(boolean speech, int ms) {
        for (int t = 0; t < ms; t += MS) if (taker.offer(new short[FRAME], speech) != null) return t + MS;
        return -1;
    }

    @Test public void aFinishedSentenceEndsSoon() {
        hear = "駅はどこですか";
        make();
        assertEquals(-1, feed(true, 1500));
        int took = feed(false, 3000);
        assertTrue("" + took, took >= 700 && took <= 850);
        assertEquals("[pause]", events.toString());
    }

    @Test public void aHangingSentenceGetsTime() {
        hear = "あの駅は";
        make();
        feed(true, 1000);
        int took = feed(false, 3000);
        assertTrue("" + took, took >= 1600);
    }

    @Test public void withoutEarlyTextItWaitsAsBefore() {
        make();
        feed(true, 1000);
        int took = feed(false, 3000);
        assertTrue("" + took, took >= 1150 && took <= 1300);
    }

    @Test public void goingOnThrowsTheEarlyWorkAway() {
        make();
        feed(true, 800);
        assertEquals(-1, feed(false, 600));
        hear = "すみません駅はどこですか";
        feed(true, 800);
        int took = feed(false, 3000);
        assertEquals("[pause, resume, pause]", events.toString());
        assertTrue("" + took, took <= 850);
    }

    @Test public void silenceNeverMakesATurn() {
        make();
        assertEquals(-1, feed(false, 5000));
        assertNull(taker.segmenter.flush());
        assertTrue(events.isEmpty());
    }

    /** The voice detector hears the next table all the time; the speaker is louder. */
    @Test public void peopleTalkingBehindDoNotKeepTheTurnOpen() {
        hear = "駅はどこですか";
        make();
        assertEquals(-1, feed(300, 640));
        assertEquals(-1, feed(2500, 1600));
        int took = feed(900, 4000);
        assertTrue("" + took, took > 800 && took <= 1700);
    }

    @Test public void aSofterWordInTheSentenceIsKept() {
        make();
        feed(2500, 1000);
        assertEquals(-1, feed(1100, 500));
        assertEquals(-1, feed(2500, 1000));
        assertTrue(taker.segmenter.flush().length > RATE * 2.4);
    }

    @Test public void openingWordsAreNotAFinishedTurn() {
        for (String s : new String[]{"すみません", "はい", "あの"}) assertFalse(s, TurnTaker.finished(s, "jpn"));
        for (String s : new String[]{"你好。", "不好意思", "请问"}) assertFalse(s, TurnTaker.finished(s, "zho"));
        assertTrue(TurnTaker.hanging("すみません", "jpn"));
        assertTrue(TurnTaker.finished("はい、大丈夫です", "jpn"));
    }

    private int feed(int loud, int ms) {
        short[] f = new short[FRAME];
        for (int i = 0; i < FRAME; i++) f[i] = (short) (i % 2 == 0 ? loud : -loud);
        for (int t = 0; t < ms; t += MS) if (taker.offer(f, true) != null) return t + MS;
        return -1;
    }

    @Test public void theWholeUtteranceIsReturned() {
        make();
        feed(true, 1000);
        feed(false, 600);
        feed(true, 1000);
        float[] whole = null;
        for (int t = 0; whole == null && t < 3000; t += MS) whole = taker.offer(new short[FRAME], false);
        assertNotNull(whole);
        assertTrue(whole.length > RATE * 2.5);
    }

    @Test public void sentenceEnds() {
        assertTrue(TurnTaker.finished("これはいくらですか", "jpn"));
        assertTrue(TurnTaker.finished("请问厕所在哪里", "zho"));
        assertFalse(TurnTaker.finished("駅の", "jpn"));
        assertTrue(TurnTaker.hanging("我想要", "zho"));
        assertTrue(TurnTaker.hanging("えっと", "jpn"));
        assertFalse(TurnTaker.hanging("ありがとうございます", "jpn"));
    }

    /** 「请问一下…（两秒）…去机场的车在哪里坐」: the second half joins the turn that had already ended. */
    @Test public void aSpeakerWhoGoesOnIsTheSameTurn() {
        make();
        feed(true, 900);
        assertTrue(feed(false, 3000) > 0);
        taker = taker.after(new TurnTaker.Early() { @Override public void onPause(float[] p, int v) { } @Override public void onResume() { } });
        assertEquals(-1, feed(false, 1500));
        assertFalse(taker.goesOn());
        feed(true, 100);
        assertFalse("a cough is not a word", taker.goesOn());
        feed(true, 200);
        assertTrue(taker.goesOn());
        feed(true, 800);
        assertTrue(feed(false, 3000) > 0);
        assertEquals(5, TurnTaker.join(new float[2], new float[3]).length);
    }
}
