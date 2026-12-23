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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Durations per stage (OCR, MT, ASR…) for the diagnostic report: count, p50 and p95, no content.
 * Keeps the last 200 values of each stage.
 */
public final class Timings {
    private static final int KEEP = 200;
    private static final Map<String, List<Long>> stages = new LinkedHashMap<>();

    private Timings() {}

    public static void record(String stage, long ms) {
        if (ms < 0) return;
        synchronized (stages) {
            List<Long> l = stages.get(stage);
            if (l == null) { l = new ArrayList<>(); stages.put(stage, l); }
            l.add(ms);
            if (l.size() > KEEP) l.remove(0);
        }
    }

    /** p in 0..100, nearest-rank. -1 when there is no value. */
    public static long percentile(List<Long> values, int p) {
        if (values.isEmpty()) return -1;
        List<Long> s = new ArrayList<>(values);
        Collections.sort(s);
        int rank = (int) Math.ceil(p / 100.0 * s.size());
        return s.get(Math.max(0, Math.min(s.size() - 1, rank - 1)));
    }

    /** "stage=n/p50/p95" lines. */
    public static String summary() {
        StringBuilder sb = new StringBuilder();
        synchronized (stages) {
            for (Map.Entry<String, List<Long>> e : stages.entrySet()) {
                List<Long> v = e.getValue();
                sb.append("t_").append(e.getKey()).append('=').append(v.size()).append('/')
                        .append(percentile(v, 50)).append('/').append(percentile(v, 95)).append("ms\n");
            }
        }
        return sb.toString();
    }

    static void clearForTest() {
        synchronized (stages) { stages.clear(); }
    }
}
