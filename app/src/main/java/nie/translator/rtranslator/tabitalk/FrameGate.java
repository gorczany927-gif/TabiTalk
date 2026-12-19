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

/**
 * Decides when the live camera should run OCR, to save battery and heat:
 * only when the picture is steady (the phone is not moving) and has changed noticeably since the
 * last frame that was read, and never more often than {@link #minIntervalMs}.
 * Works on small grey thumbnails (values 0..255). Pure Java, unit-tested.
 */
public final class FrameGate {
    public float changeThreshold = 10f;   // mean |difference| vs the frame on screen → content changed
    public float steadyThreshold = 6f;    // mean |difference| vs the previous frame → phone is still
    public long minIntervalMs = 600;      // at most about 1.7 OCR runs per second

    private float[] previous;
    private float[] shown;   // thumbnail of the frame whose labels are on screen
    private long lastRun = Long.MIN_VALUE / 2;

    public enum Action { SKIP, RUN }

    public static final class Decision {
        public final Action action;
        /** The picture moved away from what the labels describe: hide them until the next result. */
        public final boolean labelsStale;
        Decision(Action action, boolean labelsStale) { this.action = action; this.labelsStale = labelsStale; }
    }

    public synchronized Decision offer(float[] thumb, long nowMs) {
        boolean steady = previous != null && meanAbsDiff(thumb, previous) < steadyThreshold;
        boolean changed = shown == null || meanAbsDiff(thumb, shown) > changeThreshold;
        previous = thumb;
        boolean stale = shown != null && changed;
        if (steady && changed && nowMs - lastRun >= minIntervalMs) {
            lastRun = nowMs;
            shown = thumb;
            return new Decision(Action.RUN, stale);
        }
        return new Decision(Action.SKIP, stale);
    }

    /** Forget what is on screen (e.g. after resuming), so the next steady frame is read. */
    public synchronized void reset() {
        shown = null;
        previous = null;
    }

    static float meanAbsDiff(float[] a, float[] b) {
        if (a.length != b.length) return Float.MAX_VALUE;
        double s = 0;
        for (int i = 0; i < a.length; i++) s += Math.abs(a[i] - b[i]);
        return (float) (s / a.length);
    }
}
