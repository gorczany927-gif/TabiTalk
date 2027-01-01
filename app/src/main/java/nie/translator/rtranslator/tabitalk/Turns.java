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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * What was said just before, so that 「那我坐下一趟」 or 「大丈夫です」 is understood. Every turn is kept in both languages and given to the
 * model in the language of the sentence to be translated: with the original words the model sometimes answered with a line of
 * the conversation instead of translating. Thread-safe, plain Java.
 */
public final class Turns {
    static final int MOST = 3, CHARACTERS = 120;
    static final long FRESH_MS = 3 * 60_000;
    /** Longer sentences say what they mean by themselves; other people's words only mislead the model there. */
    static final int SHORT_ZH = 18, SHORT_JA = 32;

    private static final class Turn {
        final String chinese, japanese;
        final long at;
        Turn(String chinese, String japanese, long at) { this.chinese = chinese; this.japanese = japanese; this.at = at; }
    }

    private final ArrayDeque<Turn> turns = new ArrayDeque<>();
    private final LongSupplier clock;
    private final int most;
    private final long freshMs;

    public Turns(LongSupplier clock) { this(clock, MOST, FRESH_MS); }
    Turns(LongSupplier clock, int most, long freshMs) { this.clock = clock; this.most = most; this.freshMs = freshMs; }

    /** Both wordings of one turn; either may be missing. */
    public synchronized void add(String chinese, String japanese) {
        turns.addLast(new Turn(chinese == null ? "" : chinese.trim(), japanese == null ? "" : japanese.trim(), clock.getAsLong()));
        while (turns.size() > most) turns.removeFirst();
    }

    /** The last turn was withdrawn or corrected. */
    public synchronized void forget(String chinese, String japanese) { turns.removeIf(t -> t.chinese.equals(chinese) && t.japanese.equals(japanese)); }

    public synchronized void clear() { turns.clear(); }

    /** The turns as lines in the language {@code from}, oldest first; empty when there are none worth telling. */
    public synchronized String context(String from) {
        boolean zh = from.startsWith("zh");
        long now = clock.getAsLong();
        List<String> lines = new ArrayList<>();
        int room = CHARACTERS;
        for (java.util.Iterator<Turn> i = turns.descendingIterator(); i.hasNext(); ) {
            Turn t = i.next();
            if (now - t.at > freshMs) break;
            String s = zh ? t.chinese : t.japanese;
            if (s.isEmpty()) continue;
            if (s.length() > room) { if (lines.isEmpty()) lines.add(s.substring(s.length() - room)); break; }
            room -= s.length();
            lines.add(0, s.replace('\n', ' '));
        }
        return String.join("\n", lines);
    }

    String contextFor(String text, String from) {
        return text.trim().length() <= (from.startsWith("zh") ? SHORT_ZH : SHORT_JA) ? context(from) : "";
    }

    /** True when {@code answer} is the translation of an earlier turn although something else was said. */
    synchronized boolean repeats(String said, String answer) {
        for (Turn t : turns) {
            boolean zh = TravelText.alike(said, t.chinese) < 0.6 && TravelText.alike(said, t.japanese) < 0.6;
            if (zh && Math.max(TravelText.alike(answer, t.japanese), TravelText.alike(answer, t.chinese)) > 0.8) return true;
        }
        return false;
    }

    /** How much two texts have in common, 0 to 1. */
    static final class TravelText {
        static double alike(String a, String b) {
            String x = PhraseTable.normalize(a), y = PhraseTable.normalize(b);
            int longest = Math.max(x.length(), y.length());
            return longest < 4 ? (x.equals(y) ? 1 : 0) : 1 - (double) PhraseTable.distance(x, y) / longest;
        }
    }
}
