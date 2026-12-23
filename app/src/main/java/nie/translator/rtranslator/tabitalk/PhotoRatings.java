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

/** Counts of the owner's ✓ / ✗ / ? marks on photo results (counts only, no text). */
public final class PhotoRatings {
    private static final String PREFS = "tabitalk_photo_ratings";
    private static final String[] KEYS = {"ok", "bad", "unsure"};
    private PhotoRatings() {}

    public static void add(Context c, int kind) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String k = KEYS[Math.max(0, Math.min(2, kind))];
        p.edit().putInt(k, p.getInt(k, 0) + 1).apply();
    }

    public static String summary(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int ok = p.getInt("ok", 0), bad = p.getInt("bad", 0), unsure = p.getInt("unsure", 0);
        return ok + bad + unsure == 0 ? "" : "photo_rating=ok:" + ok + ",bad:" + bad + ",unsure:" + unsure;
    }
}
