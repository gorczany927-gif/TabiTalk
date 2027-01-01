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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Translates a batch of texts (all blocks of one photo) with a shared cache:
 * identical texts are translated once, texts seen before (e.g. the same sign in the live camera)
 * come straight from the cache, and texts that are only numbers/prices are kept as they are.
 * Results are reported one by one, so the screen fills in while the rest is still translating.
 * Pure Java (the real translator is passed in), so it is unit-tested on the JVM.
 */
public final class TranslationBatch {

    /** Blocking translation of one text; returns null on failure. */
    public interface Engine {
        String translate(String text, String from, String to) throws InterruptedException;
    }

    /** An engine that is quicker with many texts at once. */
    public interface Many extends Engine {
        void translateAll(List<String> texts, String from, String to, Found each) throws InterruptedException;
    }

    public interface Found {
        /** One of the texts is done (null: failed). Return false to stop. */
        boolean found(int index, String translation);
    }

    public interface Listener {
        /** Called for every input index, in input order of completion. */
        void onResult(int index, String original, String translation, boolean fromCache);
        default boolean isCancelled() { return false; }
    }

    /** Decides whether a text needs the translator at all (prices and numbers do not). */
    public interface Filter {
        boolean needsTranslation(String text);
    }

    private static final int CACHE_SIZE = 500;
    private final Map<String, String> cache = new LinkedHashMap<String, String>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > CACHE_SIZE; }
    };
    private final Engine engine;
    private final Filter filter;
    private int translatorCalls;

    public TranslationBatch(Engine engine, Filter filter) {
        this.engine = engine;
        this.filter = filter;
    }

    static String key(String text, String from, String to) {
        return from + "\u0001" + to + "\u0001" + text.trim();
    }

    public synchronized String cached(String text, String from, String to) {
        return cache.get(key(text, from, to));
    }

    /** How many times the real translator was called (for tests and the self-check). */
    public synchronized int translatorCalls() {
        return translatorCalls;
    }

    /** Blocking. Cached and untranslatable texts are reported first, then the rest one by one. */
    public void translateAll(List<String> texts, String from, String to, Listener listener) throws InterruptedException {
        List<Integer> pending = new ArrayList<>();
        Map<String, List<Integer>> sameText = new LinkedHashMap<>();
        for (int i = 0; i < texts.size(); i++) {
            String t = texts.get(i) == null ? "" : texts.get(i).trim();
            if (!filter.needsTranslation(t)) {
                listener.onResult(i, t, t, true);
                continue;
            }
            String hit;
            synchronized (this) { hit = cache.get(key(t, from, to)); }
            if (hit != null) {
                listener.onResult(i, t, hit, true);
                continue;
            }
            List<Integer> same = sameText.get(t);
            if (same == null) {
                same = new ArrayList<>();
                sameText.put(t, same);
                pending.add(i);
            }
            same.add(i);
        }
        if (pending.isEmpty()) return;
        if (engine instanceof Many) {
            List<String> rest = new ArrayList<>();
            for (int i : pending) rest.add(texts.get(i).trim());
            synchronized (this) { translatorCalls += rest.size(); }
            ((Many) engine).translateAll(rest, from, to, (k, result) -> {
                report(rest.get(k), result, from, to, sameText, listener);
                return !listener.isCancelled() && !Thread.currentThread().isInterrupted();
            });
            if (listener.isCancelled() || Thread.currentThread().isInterrupted()) throw new InterruptedException();
            return;
        }
        for (int i : pending) {
            if (listener.isCancelled() || Thread.currentThread().isInterrupted()) throw new InterruptedException();
            String t = texts.get(i).trim();
            synchronized (this) { translatorCalls++; }
            report(t, engine.translate(t, from, to), from, to, sameText, listener);
        }
    }

    private void report(String t, String result, String from, String to, Map<String, List<Integer>> sameText, Listener listener) {
        if (result != null && !result.trim().isEmpty()) {
            result = tidy(t, result.trim());
            synchronized (this) { cache.put(key(t, from, to), result); }
        }
        for (int j : sameText.get(t)) listener.onResult(j, t, result, false);
    }

    private static final String SENTENCE_END = "。．.！!？?";

    /**
     * The translator adds a full stop to everything, so a menu item comes back as "酱油拉面。".
     * Drop a final 。/．/. when the source text has no sentence ending of its own.
     */
    static String tidy(String source, String result) {
        if (result.isEmpty()) return result;
        String src = source.trim();
        boolean srcEnds = !src.isEmpty() && SENTENCE_END.indexOf(src.charAt(src.length() - 1)) >= 0;
        if (srcEnds) return result;
        char last = result.charAt(result.length() - 1);
        if (last == '。' || last == '．' || (last == '.' && !result.endsWith(".."))) {
            String cut = result.substring(0, result.length() - 1).trim();
            return cut.isEmpty() ? result : cut;
        }
        return result;
    }
}
