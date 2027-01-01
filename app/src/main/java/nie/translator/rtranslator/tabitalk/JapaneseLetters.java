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

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.util.List;

/**
 * The model writes rare letters as three separate bytes and now and then gets the last one wrong: 解熱剓 for 解熱剤, 缹バッジ for 缶バッジ.
 * Such a letter is in no Japanese font set, and the word it should be was usually in the hints. Plain Java.
 */
final class JapaneseLetters {
    private JapaneseLetters() { }

    private static final CharsetEncoder SET = encoder();
    private static CharsetEncoder encoder() {
        for (String n : new String[]{"windows-31j", "Shift_JIS"}) try { return Charset.forName(n).newEncoder(); } catch (RuntimeException e) { /* the next name */ }
        return null;
    }

    private static boolean known(char c) {
        if (SET == null || !Character.isIdeographic(c)) return true;
        synchronized (SET) { return SET.canEncode(c); }
    }

    /** Chinese characters that no Japanese text holds. */
    static String strange(String japanese) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < japanese.length(); i++) if (!known(japanese.charAt(i))) sb.append(japanese.charAt(i));
        return sb.toString();
    }

    /** Puts the right letter back where one of {@code words} (the hints of this sentence) is there but for that letter. */
    static String mend(String japanese, List<String[]> words) {
        if (strange(japanese).isEmpty()) return japanese;
        char[] s = japanese.toCharArray();
        for (int i = 0; i < s.length; i++) {
            if (known(s[i])) continue;
            for (String[] w : words) {
                String right = w[1];
                for (int k = 0; k < right.length() && !known(s[i]); k++) {
                    int from = i - k;
                    if (from < 0 || from + right.length() > s.length || right.length() < 2) continue;
                    boolean same = true;
                    for (int x = 0; x < right.length() && same; x++) same = x == k || s[from + x] == right.charAt(x);
                    if (same) s[i] = right.charAt(k);
                }
            }
        }
        return new String(s);
    }
}
