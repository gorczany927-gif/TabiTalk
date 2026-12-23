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
import android.content.SharedPreferences;
import android.media.MediaRecorder;

/**
 * Which microphone source 收听 uses. 实机测试 measures each source on this phone and keeps the best one;
 * until then the Android default for speech (VOICE_RECOGNITION) is used.
 */
public final class MicChoice {
    private static final String PREFS = "tabitalk_mic";
    private MicChoice() {}

    public static int source(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("source", MediaRecorder.AudioSource.VOICE_RECOGNITION);
    }

    public static void save(Context c, int source, String measurement) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("source", source).putString("measured", measurement).apply();
    }

    public static String summary(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String m = p.getString("measured", "");
        return m.isEmpty() ? "" : "mic_choice=" + name(source(c)) + " " + m;
    }

    public static String name(int source) {
        switch (source) {
            case MediaRecorder.AudioSource.MIC: return "MIC";
            case MediaRecorder.AudioSource.CAMCORDER: return "CAMCORDER";
            case MediaRecorder.AudioSource.VOICE_RECOGNITION: return "VOICE_RECOGNITION";
            case MediaRecorder.AudioSource.UNPROCESSED: return "UNPROCESSED";
            default: return "src" + source;
        }
    }
}
