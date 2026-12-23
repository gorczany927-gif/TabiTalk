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

/** Keeps the score lines of the last 实机测试 for the diagnostic report (no content, only numbers). */
public final class DeviceTestResult {
    private static final String PREFS = "tabitalk_devicetest";
    private DeviceTestResult() {}

    public static void save(Context c, String lines) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("last", lines).apply();
    }

    public static String last(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getString("last", "");
    }
}
