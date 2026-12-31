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

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How many cores should share one model. A step waits for its slowest thread, so the small power-saving cores of a
 * phone hold the fast ones back: only the fast ones are counted. What the self-check measured on this phone wins.
 */
public final class CpuCores {
    /** Arm's small cores: A53, A35, A55, A510, A520, and Kirin's and others' A7 class. */
    private static final Pattern PART = Pattern.compile("(?m)^CPU part\\s*:\\s*0x([0-9a-fA-F]+)");
    private static final java.util.Set<Integer> SMALL = new java.util.HashSet<>(java.util.Arrays.asList(
            0xd03, 0xd04, 0xd05, 0xd07, 0xd46, 0xd80, 0xc07, 0x803, 0x805));   // 803/805: Qualcomm's silver cores
    public static volatile int measured;          // set from the self-check's result, 0 = none
    private static int cached;

    private CpuCores() { }

    /** Fast cores named in /proc/cpuinfo, or 0 when it does not say. */
    static int fastIn(String cpuinfo) {
        Matcher m = PART.matcher(cpuinfo);
        int fast = 0, all = 0;
        while (m.find()) {
            all++;
            if (!SMALL.contains(Integer.parseInt(m.group(1), 16))) fast++;
        }
        return fast == 0 ? all : fast;
    }

    static int choose(int fast, int available) {
        if (fast <= 0) fast = available >= 8 ? 4 : Math.max(1, available / 2);
        return Math.max(1, Math.min(Math.min(fast, available), 6));
    }

    public static int threads() {
        if (measured > 0) return measured;
        if (cached == 0) {
            int fast = 0;
            try {
                fast = fastIn(new String(Files.readAllBytes(new File("/proc/cpuinfo").toPath()), StandardCharsets.US_ASCII));
            } catch (Exception | Error ignored) { }
            cached = choose(fast, Runtime.getRuntime().availableProcessors());
        }
        return cached;
    }
}
