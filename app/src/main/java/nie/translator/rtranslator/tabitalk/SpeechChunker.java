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
import java.util.List;

/**
 * Splits text into short pieces for speech, so the first piece can play while the
 * rest is still being generated. Splits after sentence punctuation, and after a comma
 * when a piece would otherwise get long. Pure Java so it is unit-tested on the JVM.
 */
public final class SpeechChunker {
    private SpeechChunker() { }

    static final int SOFT_LIMIT = 18;   // characters after which a comma also ends a piece
    static final int FIRST_SOFT_LIMIT = 8;  // the first piece is split sooner so speech starts quickly

    public static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cur.append(c);
            boolean end = isSentenceEnd(c);
            int limit = out.isEmpty() ? FIRST_SOFT_LIMIT : SOFT_LIMIT;
            if (!end && isComma(c) && letters(cur) >= limit) end = true;
            if (c == '\n') end = true;
            if (end) {
                // keep closing quotes/brackets and repeated punctuation with this piece
                while (i + 1 < text.length() && isTrailing(text.charAt(i + 1))) {
                    cur.append(text.charAt(++i));
                }
                flush(cur, out);
            }
        }
        flush(cur, out);
        return out;
    }

    private static void flush(StringBuilder cur, List<String> out) {
        String s = cur.toString().trim();
        cur.setLength(0);
        if (s.isEmpty()) return;
        if (letters(s) == 0) {
            // only punctuation: attach it to the previous piece
            if (!out.isEmpty()) out.set(out.size() - 1, out.get(out.size() - 1) + s);
            return;
        }
        out.add(s);
    }

    private static int letters(CharSequence s) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) n++;
        return n;
    }

    private static boolean isSentenceEnd(char c) {
        return c == '。' || c == '！' || c == '？' || c == '!' || c == '?' || c == '．' || c == '…';
    }

    private static boolean isComma(char c) {
        return c == '、' || c == '，' || c == ',' || c == '；' || c == ';';
    }

    private static boolean isTrailing(char c) {
        return c == '」' || c == '』' || c == '）' || c == ')' || c == '"' || c == '”' || isSentenceEnd(c);
    }
}
