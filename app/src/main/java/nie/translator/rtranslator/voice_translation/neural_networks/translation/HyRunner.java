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

package nie.translator.rtranslator.voice_translation.neural_networks.translation;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Texts in, texts out: builds the prompts, runs {@link HyFast}, puts long texts together again. Plain Java, so the same
 * class answers in the app and in the tests on a computer. Not thread-safe, like HyFast.
 */
public final class HyRunner implements AutoCloseable {
    /** The model's vocabulary. */
    public interface Words {
        int[] encode(String prompt);
        String decode(int[] ids);
    }

    public interface Partial {
        /** The translation so far. Return false to stop: the answer is no longer wanted. */
        boolean onText(String soFar);
    }

    public interface Each {
        /** Text {@code index} has its answer. Return false to stop the rest. */
        boolean done(int index, Ask ask);
        /** False when somebody else needs the model: texts not begun yet stay without an answer. */
        default boolean goOn() { return true; }
    }

    static final String BEGIN = "<｜hy_begin▁of▁sentence｜><｜hy_User｜>", END = "<｜hy_Assistant｜>";

    public final HyFast model;
    private final Words words;

    public HyRunner(HyFast model, Words words) { this.model = model; this.words = words; }

    private int[] prompt(Ask a) { return words.encode(BEGIN + TravelGlossary.prompt(a) + END); }

    /** One text. {@code answer} stays null when {@code partial} or an interrupt stopped it. */
    public String translate(Ask a, Partial partial) throws Exception {
        a.sure = 1f;
        a.answer = null;
        String clean = clean(a.text);
        if (clean.isEmpty()) return a.answer = "";
        StringBuilder done = new StringBuilder();
        for (String piece : pieces(clean, a.from)) {
            String before = done.toString();
            String out = one(a.piece(piece), partial == null ? null : t -> partial.onText(before + t), a);
            if (out == null) return null;
            if (done.length() > 0 && !cjk(a.to)) done.append(' ');
            done.append(out);
        }
        return a.answer = done.toString();
    }

    private String one(Ask a, Partial partial, Ask whole) throws Exception {
        int[] ids = prompt(a);
        boolean[] stopped = {false};
        Thread me = Thread.currentThread();
        model.wantSure = a.wantSure;
        int[] out = model.generate(ids, limit(a), (soFar, n) -> {
            if (me.isInterrupted()) { stopped[0] = true; return false; }
            if (partial == null) return true;
            String t = words.decode(Arrays.copyOf(soFar, n));
            while (t.endsWith("\uFFFD")) t = t.substring(0, t.length() - 1);   // half a character
            if (!partial.onText(t)) stopped[0] = true;
            return !stopped[0];
        });
        if (a.wantSure) whole.sure = Math.min(whole.sure, model.sure);
        if (me.isInterrupted()) throw new InterruptedException();
        return stopped[0] ? null : words.decode(out).trim();
    }

    private int limit(Ask a) { return HyFast.limitFor(words.encode(a.text).length); }

    /** Several texts, four at a time; the answers come in the order they are finished. */
    public void translateAll(List<Ask> asks, Each each) throws Exception {
        List<HyFast.Job> jobs = new ArrayList<>();
        List<Integer> which = new ArrayList<>(), alone = new ArrayList<>();
        boolean sure = false;
        for (int i = 0; i < asks.size(); i++) {
            Ask a = asks.get(i);
            a.sure = 1f;
            a.answer = null;
            String clean = clean(a.text);
            if (clean.isEmpty()) { a.answer = ""; if (!each.done(i, a)) return; continue; }
            if (clean.length() >= LONG) { alone.add(i); continue; }
            sure |= a.wantSure;
            Ask p = a.piece(clean);
            which.add(i);
            jobs.add(new HyFast.Job(prompt(p), limit(p)));
        }
        Thread me = Thread.currentThread();
        boolean[] stopped = {false};
        model.wantSure = sure;
        model.generateAll(jobs, new HyFast.OnJob() {
            @Override public boolean done(int k, HyFast.Job job) {
                Ask a = asks.get(which.get(k));
                a.sure = job.sure;
                a.answer = words.decode(job.answer).trim();
                if (!each.done(which.get(k), a)) stopped[0] = true;
                return !stopped[0] && !me.isInterrupted();
            }
            @Override public boolean goOn() { return each.goOn(); }
        });
        if (me.isInterrupted()) throw new InterruptedException();
        boolean first = jobs.isEmpty();
        for (int i : alone) {
            if (stopped[0] || !first && !each.goOn()) return;
            first = false;
            translate(asks.get(i), null);
            if (!each.done(i, asks.get(i))) return;
        }
    }

    /** Computes what the next sentence of this direction will begin with, while it is still being said. */
    public void warm(Ask next) throws Exception {
        String full = TravelGlossary.prompt(next);
        int end = TravelGlossary.commonBeginning(next);
        if (end <= 0) return;
        int[] ids = words.encode(BEGIN + full.substring(0, end));
        // the last two tokens may come out differently once the sentence follows
        if (ids.length > 3) model.warm(Arrays.copyOf(ids, ids.length - 1));
    }

    static String clean(String text) { return text.trim().replaceAll("\\s+", " "); }

    static boolean cjk(String code) { return code.startsWith("zh") || code.startsWith("ja") || code.startsWith("jpn"); }

    private static final int LONG = 160;

    /** Long texts go sentence by sentence, joined up to about 200 tokens so that neighbours still help each other. */
    static List<String> pieces(String text, String from) {
        if (text.length() < LONG) return Collections.singletonList(text);
        List<String> out = new ArrayList<>();
        BreakIterator it = BreakIterator.getSentenceInstance(from.startsWith("zh") ? Locale.CHINESE : TravelGlossary.isJapanese(from) ? Locale.JAPANESE : Locale.ENGLISH);
        it.setText(text);
        StringBuilder cur = new StringBuilder();
        for (int s = it.first(), e = it.next(); e != BreakIterator.DONE; s = e, e = it.next()) {
            String one = text.substring(s, e);
            while (one.length() > 400) {              // no full stop anywhere: cut at a comma, or hard
                int cut = Math.max(one.lastIndexOf('、', 400), one.lastIndexOf('，', 400));
                if (cut < 100) cut = 399;
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
                out.add(one.substring(0, cut + 1));
                one = one.substring(cut + 1);
            }
            if (cur.length() > 0 && cur.length() + one.length() > 240) { out.add(cur.toString()); cur.setLength(0); }
            cur.append(one);
        }
        if (cur.toString().trim().length() > 0) out.add(cur.toString());
        return out;
    }

    /** Gives back the memory that several texts at once needed. */
    public void release() { model.release(); }

    @Override public void close() { model.close(); }
}
