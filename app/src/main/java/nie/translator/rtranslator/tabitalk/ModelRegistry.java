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

import android.content.Context;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One place that knows which large models are in memory, with their size on disk and load time, for the
 * diagnostic report; and that frees the extra models the current screen does not use, so that besides the
 * translation model at most one more large model is kept (they reload on demand, in about a second).
 */
public final class ModelRegistry {
    private static final Map<String, long[]> resident = new LinkedHashMap<>();   // name → {mb, loadMs, sinceMs}
    private static final ArrayDeque<String> events = new ArrayDeque<>();
    private static int loads;

    private ModelRegistry() {}

    public static void loaded(String name, long mb, long loadMs) {
        synchronized (resident) {
            resident.put(name, new long[]{mb, loadMs, System.currentTimeMillis()});
            loads++;
            event("+" + name + ":" + mb + "MB/" + loadMs + "ms");
        }
        Timings.record("load_" + name, loadMs);
    }

    public static void unloaded(String name) {
        synchronized (resident) {
            if (resident.remove(name) != null) event("-" + name);
        }
    }

    private static void event(String e) {
        events.addLast(e);
        while (events.size() > 16) events.removeFirst();
    }

    public static int residentCount() {
        synchronized (resident) { return resident.size(); }
    }

    public static String summary() {
        StringBuilder sb = new StringBuilder("models_resident=");
        synchronized (resident) {
            long total = 0;
            for (Map.Entry<String, long[]> e : resident.entrySet()) {
                sb.append(e.getKey()).append(':').append(e.getValue()[0]).append("MB ");
                total += e.getValue()[0];
            }
            sb.append("total:").append(total).append("MB loads:").append(loads).append("\nmodel_events=").append(String.join(" ", events));
        }
        return sb.toString();
    }

    public enum Screen { PHOTO, LIVE, LISTEN, CONVERSATION, OTHER }

    /** Frees what the screen being opened does not need (never the translation model). Off the main thread. */
    public static void focus(Context context, Screen screen) {
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                switch (screen) {
                    case PHOTO:
                    case LIVE:
                        if (!ListenService.state.running) SherpaAsr.japanese(app).releaseIfIdle();   // 收听 may run in the background
                        SherpaAsr.chinese(app).releaseIfIdle();
                        break;
                    case LISTEN:
                        OcrService.get(app).release();
                        SherpaAsr.chinese(app).releaseIfIdle();
                        JapaneseVoice.get(app).releaseIfIdle();
                        break;
                    case CONVERSATION:
                        OcrService.get(app).release();
                        if (!ListenService.state.running) SherpaAsr.chinese(app).releaseLanguageCheck();
                        break;
                    default:
                        break;
                }
            } catch (Throwable ignored) {
            }
        }, "tabitalk-focus").start();
    }

    static long mb(java.io.File... files) {
        long b = 0;
        for (java.io.File f : files) if (f != null && f.exists()) b += f.isDirectory() ? DiagnosticReport.folderSize(f) : f.length();
        return b >> 20;
    }
}
