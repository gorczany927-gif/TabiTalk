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

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Remembers why the app last stopped unexpectedly: our own uncaught exceptions (stack written to a local
 * file) and, on Android 11+, what the system recorded (killed for low memory, not responding, native crash).
 * Nothing leaves the phone unless the owner copies it.
 */
public final class CrashLog {
    private static final String PREFS = "tabitalk_crashlog";
    private static volatile boolean installed;

    private CrashLog() {}

    static File file(Context c) { return new File(c.getFilesDir(), "tabitalk_last_crash.txt"); }

    public static void install(Context context) {
        if (installed) return;
        installed = true;
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter sw = new StringWriter();
                error.printStackTrace(new PrintWriter(sw));
                String[] lines = sw.toString().split("\n");
                StringBuilder sb = new StringBuilder();
                sb.append("time=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append('\n');
                sb.append("thread=").append(thread.getName()).append('\n');
                sb.append("error=").append(error.getClass().getName()).append('\n');
                sb.append("sig=").append(Integer.toHexString(signature(lines))).append('\n');
                for (int i = 0; i < Math.min(20, lines.length); i++) sb.append(lines[i].trim()).append('\n');
                try (FileOutputStream out = new FileOutputStream(file(app))) {
                    out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /** A short hash of the top app frames, so the same crash can be recognised across reports. */
    static int signature(String[] stackLines) {
        int h = 17, n = 0;
        for (String l : stackLines) {
            String t = l.trim();
            if (!t.startsWith("at ")) continue;
            h = h * 31 + t.replaceAll(":\\d+\\)", ")").hashCode();
            if (++n >= 5) break;
        }
        return h;
    }

    /**
     * What happened since the last time the owner looked: null when nothing unexpected happened.
     * Includes our crash file and the system's exit reasons for this app.
     */
    public static String unseen(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long seen = prefs.getLong("seen", 0);
        StringBuilder sb = new StringBuilder();
        File f = file(context);
        if (f.exists() && f.lastModified() > seen) {
            try {
                sb.append(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            } catch (Throwable ignored) {
            }
        }
        String exits = exitReasons(context, seen, 5, true);
        if (!exits.isEmpty()) sb.append(exits);
        return sb.length() == 0 ? null : sb.toString();
    }

    public static void markSeen(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("seen", System.currentTimeMillis()).apply();
    }

    /** The system's last exit reasons for this app (Android 11+), one line each. */
    public static String exitReasons(Context context, long sinceMs, int max, boolean onlyUnexpected) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "";
        StringBuilder sb = new StringBuilder();
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ApplicationExitInfo> list = am.getHistoricalProcessExitReasons(context.getPackageName(), 0, 10);
            int n = 0;
            for (ApplicationExitInfo e : list) {
                if (e.getTimestamp() <= sinceMs) continue;
                int r = e.getReason();
                boolean unexpected = r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE
                        || r == ApplicationExitInfo.REASON_ANR || r == ApplicationExitInfo.REASON_LOW_MEMORY
                        || r == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE || r == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                        || (r == ApplicationExitInfo.REASON_SIGNALED && e.getImportance() <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);
                if (onlyUnexpected && !unexpected) continue;
                sb.append("exit=").append(new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date(e.getTimestamp())))
                        .append(',').append(reasonName(r)).append(",imp=").append(e.getImportance())
                        .append(",pss=").append(e.getPss() / 1024).append("MB,rss=").append(e.getRss() / 1024).append("MB")
                        .append(",status=").append(e.getStatus()).append('\n');
                if (++n >= max) break;
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    static String reasonName(int r) {
        switch (r) {
            case 1: return "exit_self";
            case 2: return "signaled";
            case 3: return "low_memory";
            case 4: return "crash";
            case 5: return "crash_native";
            case 6: return "anr";
            case 7: return "init_failure";
            case 8: return "permission_change";
            case 9: return "excessive_resource";
            case 10: return "user_requested";
            case 11: return "user_stopped";
            case 12: return "dependency_died";
            case 13: return "other";
            default: return "reason_" + r;
        }
    }

    /** Plain Chinese for the 「上次异常退出」 card. */
    public static String explain(String raw) {
        if (raw == null) return "";
        if (raw.contains("low_memory")) return "上次旅日通因为手机内存不够被系统关掉了。可以先关掉其他应用再用。";
        if (raw.contains("anr")) return "上次旅日通卡住没反应，被系统关掉了。";
        if (raw.contains("crash_native")) return "上次旅日通在运行模型时出错退出了。";
        return "上次旅日通出错退出了。";
    }
}
