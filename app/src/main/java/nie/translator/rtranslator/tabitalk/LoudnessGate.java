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

import java.util.Arrays;

/**
 * In a station or a restaurant other people talk all the time, so the voice detector hears "speech" without
 * a break and the listen screen never finds the end of a sentence. This gate only lets a frame count as
 * speech when it is also clearly louder ({@link #factor}×) than the recent background: the quietest fifth
 * of the last few seconds. The announcer or guide being followed is louder than the crowd, and the pauses
 * between their sentences drop back to crowd level, so sentences are cut where they end.
 * In a quiet room the background is near silence and the gate changes nothing.
 */
public final class LoudnessGate {
    public double factor = 2.0;
    private final float[] history;
    private int count, next;
    private final float[] scratch;

    /** @param windowFrames how many recent frames make up the background (4 s of 32 ms frames = 125) */
    public LoudnessGate(int windowFrames) {
        history = new float[windowFrames];
        scratch = new float[windowFrames];
    }

    static float rms(short[] frame) {
        double s = 0;
        for (short v : frame) s += (double) v * v;
        return frame.length == 0 ? 0 : (float) Math.sqrt(s / frame.length);
    }

    /** @return true if the detector says speech and the frame stands out from the background */
    public boolean accept(short[] frame, boolean vadSpeech) {
        float r = rms(frame);
        history[next] = r;
        next = (next + 1) % history.length;
        if (count < history.length) count++;
        if (!vadSpeech) return false;
        if (count < 8) return true;                     // not enough background heard yet
        System.arraycopy(history, 0, scratch, 0, count);
        Arrays.sort(scratch, 0, count);
        float floor = scratch[(int) (0.2 * (count - 1))];
        return r > factor * floor;
    }
}
