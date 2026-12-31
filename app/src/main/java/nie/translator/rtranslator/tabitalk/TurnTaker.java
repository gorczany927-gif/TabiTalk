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

import java.util.regex.Pattern;

/**
 * Decides when a speaker in 对话 has finished. After {@link #PAUSE_MS} of silence the piece so far is handed out to be
 * recognised already. If that text is a finished sentence the turn ends soon after; if it stops in the middle
 * (「あの、駅は…」) the speaker gets more time. So answers come sooner and people who think aloud are not cut off.
 * In a café or a station the voice detector also hears the people around, so the pause would never come: a frame only
 * counts when it is about as loud as the speaker has been in this turn ({@link SpeakerLevel}).
 * Pure Java, fed frame by frame.
 */
public final class TurnTaker {
    static final int PAUSE_MS = 420, SOON_MS = 750, NORMAL_MS = 1200, THINKING_MS = 2000;
    /** One turn with everything added to it. */
    static final int LONGEST_MS = 25000;
    static int DROWNED_MS = 900;      // somebody can still be heard, but not as loud as the speaker

    public interface Early {
        /** A pause: {@code piece} may be all there is. */
        void onPause(float[] piece, int voicedFrames);
        /** The speaker went on: whatever was started at the last pause is worthless. */
        void onResume();
    }

    public final VadSegmenter segmenter;
    private final Early early;
    private final int frameMs, rate, frame;
    private final SpeakerLevel level;
    private int pausedAt = -1, silence;
    private boolean drowned;
    private volatile int judgedAt = -1;
    private volatile int endAfterMs = NORMAL_MS;

    public TurnTaker(int rate, int frame, Early early) {
        segmenter = new VadSegmenter(rate, frame);
        segmenter.endSilenceMs = THINKING_MS;
        segmenter.preRollMs = 500;
        segmenter.minSpeechMs = 120;     // a short 「はい」 is a real answer here: the user pressed the button
        segmenter.maxSegmentMs = LONGEST_MS;
        this.early = early;
        frameMs = frame * 1000 / rate;
        level = new SpeakerLevel(SpeakerLevel.SMOOTH_MS / frameMs);
        this.rate = rate;
        this.frame = frame;
    }

    private TurnTaker(TurnTaker before, Early early) {
        rate = before.rate;
        frame = before.frame;
        frameMs = before.frameMs;
        this.early = early;
        level = before.level;            // the same person: the people around still do not count
        segmenter = new VadSegmenter(rate, frame);
        segmenter.endSilenceMs = THINKING_MS;
        segmenter.preRollMs = 300;
        segmenter.minSpeechMs = 120;
        segmenter.maxSegmentMs = LONGEST_MS;
    }

    /** How long after its end a turn stays open for the same person to go on with it, as long as nothing was read aloud. */
    public static final int GOES_ON_MS = 2500;
    /** So many speech frames are a word and not a cough. */
    public static final int GOES_ON_FRAMES = 6;

    /** Listens on after this turn has ended: what comes now belongs to the same turn. */
    public TurnTaker after(Early early) { return new TurnTaker(this, early); }

    /** True once somebody as loud as the speaker has said something again. */
    public boolean goesOn() { return segmenter.isInSpeech() && segmenter.voicedFrames() >= GOES_ON_FRAMES; }

    public static float[] join(float[] a, float[] b) {
        float[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** What was recognised at a pause; may come from another thread and late. */
    public void heardAtPause(int voicedFrames, String text, String language) {
        endAfterMs = text == null || text.isEmpty() ? NORMAL_MS : finished(text, language) ? SOON_MS : hanging(text, language) ? THINKING_MS : NORMAL_MS;
        judgedAt = voicedFrames;
    }

    /** Feeds one frame; returns the whole utterance when it is over, else null. */
    public float[] offer(short[] frame, boolean speech) {
        boolean anyVoice = speech;
        speech = level.isSpeaker(frame, speech);
        // somebody can still be heard: a quiet ending or the people around? Give it the normal time.
        if (speech) drowned = false; else if (anyVoice) drowned = true;
        float[] whole = segmenter.offer(frame, speech);
        if (whole != null) return whole;
        silence = speech ? 0 : silence + frameMs;
        int voiced = segmenter.voicedFrames();
        if (pausedAt >= 0 && voiced > pausedAt) { pausedAt = -1; early.onResume(); }
        float[] piece = segmenter.pausedPiece(PAUSE_MS);
        if (piece != null) { pausedAt = voiced; early.onPause(piece, voiced); }
        // a cough or a word from the next table after the pause does not make the judgement wrong
        int wait = judgedAt >= 0 && voiced - judgedAt <= 5 ? endAfterMs : NORMAL_MS;
        if (drowned) wait = Math.max(wait, DROWNED_MS);
        if (segmenter.isInSpeech() && silence >= wait) return segmenter.flush();
        return null;
    }

    private static final Pattern JA_DONE = Pattern.compile("(です|ます|ました|ません|でした|ください|下さい|ましょう|でしょう|ございます|ですか|ますか|ですね|ますね|ですよ|ますよ|お願いします|大丈夫|はい|いいえ|[。？！?!])$");
    private static final Pattern JA_OPEN = Pattern.compile("(あの|えっと|えーと|その|は|が|を|に|で|と|の|も|から|けど|けれど|ので|て|たら|れば|、)$");
    private static final Pattern ZH_DONE = Pattern.compile("(吗|呢|吧|谢谢|多少钱|在哪里|在哪儿|怎么走|可以|不用|好的|是的|不是|没有|了|想要这个|就这些|买单|结账|[？！?!])$");
    private static final Pattern ZH_OPEN = Pattern.compile("(那个|这个|嗯|呃|就是|然后|因为|所以|但是|还有|和|跟|的|在|是|要|想|把|给|，|、)$");

    /** 「すみません」, 「はい」, 你好: what comes before the actual question, so more usually follows. */
    private static final Pattern OPENING = Pattern.compile("^(あの|えっと|えーと|あ|ああ|はい|ええ|そうですね|すみません|すいません|こんにちは|失礼します|あのすみません|はいすみません|不好意思|请问|请问一下|你好|您好|打扰一下|对不起|谢谢你|是的|好的|嗯)[、，。,.!！?？]?$");

    /** The Chinese recogniser puts a full stop after everything (「我的行李。」): it says nothing about the sentence. */
    private static String said(String text, String language) {
        String t = text.trim();
        return language.startsWith("j") ? t : t.replaceFirst("[。.，,]$", "");
    }

    public static boolean finished(String text, String language) {
        String t = said(text, language);
        return !OPENING.matcher(t).matches() && (language.startsWith("j") ? JA_DONE : ZH_DONE).matcher(t).find();
    }

    static boolean hanging(String text, String language) {
        String t = said(text, language);
        return OPENING.matcher(t).matches() || !finished(text, language) && (language.startsWith("j") ? JA_OPEN : ZH_OPEN).matcher(t).find();
    }

    /** Tells the person speaking into the phone from the voices behind them, by loudness. */
    static final class SpeakerLevel {
        /** Below this share of the speaker's own level it is somebody else, or the end of the sentence. */
        static double SHARE = 0.65;
        static int SMOOTH_MS = 500;
        private final float[] last;
        private final float[] heard = new float[1024];
        private int frames, voiced;

        SpeakerLevel(int smooth) { last = new float[Math.max(1, smooth)]; }

        boolean isSpeaker(short[] frame, boolean speech) {
            float r = LoudnessGate.rms(frame);
            last[frames++ % last.length] = r * r;
            double sum = 0;
            int n = Math.min(frames, last.length);
            for (int i = 0; i < n; i++) sum += last[i];
            float now = (float) Math.sqrt(sum / n);
            if (!speech) return false;
            float usual = usual();
            if (voiced >= 15 && now < SHARE * usual) return false;
            heard[voiced++ % heard.length] = now;
            return true;
        }

        /** The level reached by the louder part of what was said. */
        private float usual() {
            int n = Math.min(voiced, heard.length);
            if (n == 0) return 0;
            float[] s = java.util.Arrays.copyOf(heard, n);
            java.util.Arrays.sort(s);
            return s[(int) (0.75 * (n - 1))];
        }
    }
}
