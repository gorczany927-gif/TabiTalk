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
 * Pure Java, fed frame by frame.
 */
final class TurnTaker {
    static final int PAUSE_MS = 420, SOON_MS = 750, NORMAL_MS = 1200, THINKING_MS = 1700;

    interface Early {
        /** A pause: {@code piece} may be all there is. */
        void onPause(float[] piece, int voicedFrames);
        /** The speaker went on: whatever was started at the last pause is worthless. */
        void onResume();
    }

    final VadSegmenter segmenter;
    private final Early early;
    private final int frameMs;
    private int pausedAt = -1, silence;
    private volatile int judgedAt = -1;
    private volatile int endAfterMs = NORMAL_MS;

    TurnTaker(int rate, int frame, Early early) {
        segmenter = new VadSegmenter(rate, frame);
        segmenter.endSilenceMs = THINKING_MS;
        segmenter.preRollMs = 500;
        segmenter.minSpeechMs = 120;     // a short 「はい」 is a real answer here: the user pressed the button
        segmenter.maxSegmentMs = 25000;
        this.early = early;
        frameMs = frame * 1000 / rate;
    }

    /** What was recognised at a pause; may come from another thread and late. */
    void heardAtPause(int voicedFrames, String text, String language) {
        endAfterMs = text == null || text.isEmpty() ? NORMAL_MS : finished(text, language) ? SOON_MS : hanging(text, language) ? THINKING_MS : NORMAL_MS;
        judgedAt = voicedFrames;
    }

    /** Feeds one frame; returns the whole utterance when it is over, else null. */
    float[] offer(short[] frame, boolean speech) {
        float[] whole = segmenter.offer(frame, speech);
        if (whole != null) return whole;
        silence = speech ? 0 : silence + frameMs;
        int voiced = segmenter.voicedFrames();
        if (pausedAt >= 0 && voiced > pausedAt) { pausedAt = -1; early.onResume(); }
        float[] piece = segmenter.pausedPiece(PAUSE_MS);
        if (piece != null) { pausedAt = voiced; early.onPause(piece, voiced); }
        int wait = judgedAt == voiced ? endAfterMs : NORMAL_MS;
        if (segmenter.isInSpeech() && silence >= wait) return segmenter.flush();
        return null;
    }

    private static final Pattern JA_DONE = Pattern.compile("(です|ます|ました|ません|でした|ください|下さい|ましょう|でしょう|ございます|ですか|ますか|ですね|ますね|ですよ|ますよ|お願いします|大丈夫|はい|いいえ|[。？！?!])$");
    private static final Pattern JA_OPEN = Pattern.compile("(あの|えっと|えーと|その|は|が|を|に|で|と|の|も|から|けど|けれど|ので|て|たら|れば|、)$");
    private static final Pattern ZH_DONE = Pattern.compile("(吗|呢|吧|谢谢|多少钱|在哪里|在哪儿|怎么走|可以|不用|好的|是的|不是|没有|了|[。？！?!])$");
    private static final Pattern ZH_OPEN = Pattern.compile("(那个|这个|嗯|呃|就是|然后|因为|所以|但是|还有|和|跟|的|在|是|要|想|把|给|，|、)$");

    static boolean finished(String text, String language) {
        return (language.startsWith("j") ? JA_DONE : ZH_DONE).matcher(text.trim()).find();
    }

    static boolean hanging(String text, String language) {
        return !finished(text, language) && (language.startsWith("j") ? JA_OPEN : ZH_OPEN).matcher(text.trim()).find();
    }
}
