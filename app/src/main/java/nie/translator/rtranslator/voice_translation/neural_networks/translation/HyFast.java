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

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * TabiTalk's own runner for the Hunyuan translation models (compact graphs made by ci/hymt3). What makes it quick:
 * the attention cache lives in one fixed block of memory that every step writes into instead of copying it;
 * the beginning of a prompt that was computed before (the instruction, the turns of a conversation) is kept, one cache
 * for each direction of translation; the graph computes one word choice, not a table of 120,000 scores per position;
 * short texts of a photograph go through together, because a step for four costs about as much memory traffic as a step
 * for one; and only the fast cores work.
 * Greedy. Not thread-safe: the caller's translation lock covers it.
 */
public final class HyFast implements AutoCloseable {
    static final int LAYERS = 32, KV_HEADS = 4, HEAD_DIM = 128;
    /** Longest prompt plus answer, in tokens. */
    static final int CAPACITY = 1024;
    private static final int FIRST_CAPACITY = 256;
    /** Texts that go through the model together, and the room each has for prompt and answer. */
    public static final int TOGETHER = 4;
    private static final int TOGETHER_CAPACITY = 224;

    public interface OnToken {
        /** Tokens so far. Return false to stop. */
        boolean next(int[] ids, int count);
    }

    /** One text of several. */
    public static final class Job {
        final int[] prompt;
        final int maxNew;
        public int[] answer;                       // null until done
        public float sure = 1f;
        public Job(int[] prompt, int maxNew) { this.prompt = prompt; this.maxNew = maxNew; }
        /** Short enough to share the small cache. */
        boolean fits() { return prompt.length + Math.min(maxNew, 48) < TOGETHER_CAPACITY; }
    }

    public interface OnJob {
        /** Job {@code index} is done. Return false to stop the rest. */
        boolean done(int index, Job job);
        /** Somebody else needs the model: false lets the texts that were begun end and leaves the others without an answer. */
        default boolean goOn() { return true; }
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    private final int eos;
    private final Cache[] warm = new Cache[2];     // the last two beginnings: one per direction
    private Cache together;                        // for several texts; only while they are being translated
    private long clock;
    // how sure the model was of its words: only computed when asked for (a menu line it may be inventing)
    public boolean wantSure;
    /** Geometric mean of the probability of every word chosen in the last answer, 0 to 1; 1 when not asked for. */
    public volatile float sure = 1f;
    private final int vocabulary;
    private float[] scoreRow;
    // measurements of the last sentence
    public volatile long firstMs, totalMs;
    public volatile int tokens, reused, promptTokens;

    public HyFast(OrtEnvironment env, String graph, int threads, int eos) throws OrtException {
        this.env = env;
        this.eos = eos;
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setIntraOpNumThreads(threads);
            o.setInterOpNumThreads(1);
            o.setMemoryPatternOptimization(true);
            o.setCPUArenaAllocator(true);
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.EXTENDED_OPT);
            o.addConfigEntry("session.prepack.enable_parallel", "1");
            o.addConfigEntry("session.dynamic_block_base", "4");   // a core that is slower or busy takes smaller pieces
            session = env.createSession(graph, o);
        }
        int v = 0;
        ai.onnxruntime.NodeInfo info = session.getOutputInfo().get("logits");
        if (info != null && info.getInfo() instanceof ai.onnxruntime.TensorInfo) {
            long[] shape = ((ai.onnxruntime.TensorInfo) info.getInfo()).getShape();
            v = (int) Math.max(0, shape[shape.length - 1]);
        }
        vocabulary = v;
    }

    private static ByteBuffer bytes(long n) { return ByteBuffer.allocateDirect((int) n).order(ByteOrder.nativeOrder()); }

    /**
     * Attention of {@code slots} texts in one block per layer. A slot can be filled alone (a view of its part of the
     * block) and then all slots take a step together; nothing is copied.
     */
    private final class Cache implements AutoCloseable {
        final int slots, capacity;
        final int[][] known;                       // the tokens whose attention is in each slot
        long used;
        private final OnnxTensor[] block;
        private final Map<String, OnnxTensor>[] in;
        private final Map<String, OnnxValue>[] out; // index: slots 1..n together at n-1; filling slot k alone at slots + k

        private final LongBuffer ids, pos, next, keep;
        private final IntBuffer last, total;
        private final java.util.List<OnnxTensor> owned = new java.util.ArrayList<>();
        private final OnnxTensor keepT, totalT;
        private FloatBuffer scores;
        private final ByteBuffer idBytes, posBytes, lastBytes, nextBytes;
        private ByteBuffer scoreBytes;
        private final ByteBuffer[] memory = new ByteBuffer[2 * LAYERS];

        @SuppressWarnings("unchecked")
        Cache(int slots, int capacity) throws OrtException {
            this.slots = slots;
            this.capacity = capacity;
            known = new int[slots][];
            Arrays.fill(known, new int[0]);
            block = new OnnxTensor[2 * LAYERS];
            in = new Map[2 * slots];
            out = new Map[2 * slots];
            for (int i = 0; i < 2 * LAYERS; i++) memory[i] = bytes(4L * slots * KV_HEADS * capacity * HEAD_DIM);
            idBytes = bytes(8L * slots); posBytes = bytes(8L * slots); nextBytes = bytes(8L * slots); lastBytes = bytes(4L * slots);
            ids = idBytes.asLongBuffer(); pos = posBytes.asLongBuffer(); next = nextBytes.asLongBuffer(); last = lastBytes.asIntBuffer();
            keep = bytes(8).asLongBuffer();
            keep.put(0, -1);
            total = bytes(4).asIntBuffer();
            keepT = OnnxTensor.createTensor(env, keep, new long[]{1});
            totalT = OnnxTensor.createTensor(env, total, new long[]{1});
        }

        private ByteBuffer part(ByteBuffer b, long from, long n) {
            ByteBuffer d = b.duplicate();
            d.position((int) from);
            d.limit((int) (from + n));
            return d.slice().order(ByteOrder.nativeOrder());
        }

        /** Inputs and outputs for the slots {@code from} to {@code from + n}. */
        private int view(int from, int n) throws OrtException {
            int key = from == 0 ? n - 1 : slots + from;
            if (in[key] != null) return key;
            Map<String, OnnxTensor> i = new LinkedHashMap<>();
            Map<String, OnnxValue> o = new HashMap<>();
            long one = 4L * KV_HEADS * capacity * HEAD_DIM;
            long[] shape = {n, KV_HEADS, capacity, HEAD_DIM};
            for (int l = 0; l < 2 * LAYERS; l++) {
                OnnxTensor t = own(OnnxTensor.createTensor(env, part(memory[l], from * one, n * one).asFloatBuffer(), shape));
                String name = l / 2 + (l % 2 == 0 ? ".key" : ".value");
                i.put("past_key_values." + name, t);
                o.put("present." + name, t);
            }
            i.put("seqlens_k", own(OnnxTensor.createTensor(env, part(lastBytes, 4L * from, 4L * n).asIntBuffer(), new long[]{n})));
            i.put("total_sequence_length", totalT);
            i.put("keep", keepT);
            i.put("input_ids", own(OnnxTensor.createTensor(env, part(idBytes, 8L * from, 8L * n).asLongBuffer(), new long[]{n, 1})));
            i.put("position_ids", own(OnnxTensor.createTensor(env, part(posBytes, 8L * from, 8L * n).asLongBuffer(), new long[]{n, 1})));
            o.put("next_token", own(OnnxTensor.createTensor(env, part(nextBytes, 8L * from, 8L * n).asLongBuffer(), new long[]{n, 1})));
            in[key] = i;
            out[key] = o;
            return key;
        }

        private OnnxTensor own(OnnxTensor t) { owned.add(t); return t; }

        private void run(Map<String, OnnxTensor> i, int from, int n, boolean judge) throws OrtException {
            Map<String, OnnxValue> o = out[view(from, n)];
            if (judge) {
                if (scores == null) { scoreBytes = bytes(4L * slots * vocabulary); scores = scoreBytes.asFloatBuffer(); }
                OnnxTensor s = OnnxTensor.createTensor(env, part(scoreBytes, 4L * from * vocabulary, 4L * n * vocabulary).asFloatBuffer(), new long[]{n, 1, vocabulary});
                o = new HashMap<>(o);
                o.put("logits", s);
                try (OnnxTensor ignored = s; OrtSession.Result r = session.run(i, Collections.emptySet(), o)) { return; }
            }
            try (OrtSession.Result ignored = session.run(i, Collections.emptySet(), o)) { }
        }

        /** How many tokens at the beginning of {@code prompt} are in the slot already; the last one is always computed. */
        int sharedWith(int slot, int[] prompt) {
            int[] k = known[slot];
            int same = 0;
            while (same < Math.min(k.length, prompt.length - 1) && k[same] == prompt[same]) same++;
            return same;
        }

        private void copy(int from, int to, int first, int end) {
            long row = 4L * HEAD_DIM, head = row * capacity, slot = head * KV_HEADS;
            byte[] b = new byte[(int) (row * (end - first))];
            for (ByteBuffer m : memory) for (int h = 0; h < KV_HEADS; h++) {
                ByteBuffer d = m.duplicate();
                d.position((int) (from * slot + h * head + first * row));
                d.get(b);
                d.position((int) (to * slot + h * head + first * row));
                d.put(b);
            }
        }

        /** Reads a prompt into a slot and returns the first word of the answer. */
        int fill(int slot, int[] prompt, boolean judge) throws OrtException {
            int same = sharedWith(slot, prompt);
            for (int k = 0; k < slots; k++) {          // another text has computed this beginning already
                int there = k == slot ? 0 : sharedWith(k, prompt);
                if (there > same + 4) { copy(k, slot, same, there); same = there; }
            }
            int n = prompt.length - same;
            known[slot] = Arrays.copyOf(prompt, same); // if a run fails, only this much is still true
            LongBuffer a = bytes(8L * n).asLongBuffer(), b = bytes(8L * n).asLongBuffer();
            for (int i = 0; i < n; i++) { a.put(i, prompt[same + i]); b.put(i, same + i); }
            last.put(slot, prompt.length - 1);
            total.put(0, prompt.length);
            Map<String, OnnxTensor> i = new LinkedHashMap<>(in[view(slot, 1)]);
            try (OnnxTensor x = OnnxTensor.createTensor(env, a, new long[]{1, n}); OnnxTensor y = OnnxTensor.createTensor(env, b, new long[]{1, n})) {
                i.put("input_ids", x);
                i.put("position_ids", y);
                run(i, slot, 1, judge);
            }
            known[slot] = prompt.clone();
            reused = same;
            return (int) next.get(slot);
        }

        /** Hands one word to each of the first {@code n} slots. Afterwards {@code next} holds what follows. */
        void step(int n, int longest, boolean judge) throws OrtException {
            total.put(0, longest);
            run(in[view(0, n)], 0, n, judge);
        }

        void put(int slot, int token, int position) {
            ids.put(slot, token);
            pos.put(slot, position);
            last.put(slot, position);
        }

        int next(int slot) { return (int) next.get(slot); }

        /** Log of the probability of the word chosen last in a slot. */
        double logOfBest(int slot) {
            if (scoreRow == null) scoreRow = new float[vocabulary];
            FloatBuffer f = scores.duplicate();
            f.position(slot * vocabulary);
            f.get(scoreRow);
            float best = Float.NEGATIVE_INFINITY;
            for (float x : scoreRow) if (x > best) best = x;
            double sum = 0;
            for (float x : scoreRow) if (x > best - 12) sum += Math.exp(x - best);
            return -Math.log(sum);
        }

        @Override public void close() {
            for (OnnxTensor t : owned) t.close();
            keepT.close();
            totalT.close();
        }
    }

    /** The warm cache that already holds most of this prompt, or the one not used for longest. */
    private Cache cacheFor(int[] prompt, int room) throws OrtException {
        int best = -1, most = MIN_SHARED;
        for (int k = 0; k < warm.length; k++) {
            if (warm[k] == null) continue;
            int same = warm[k].sharedWith(0, prompt);
            if (same >= most) { most = same; best = k; }
        }
        if (best < 0) {
            best = 0;
            for (int k = 0; k < warm.length; k++) if (warm[k] == null) { best = k; break; } else if (warm[k].used < warm[best].used) best = k;
        }
        Cache c = warm[best];
        if (c == null || c.capacity < room) {
            int size = room <= FIRST_CAPACITY ? FIRST_CAPACITY : room <= 512 ? 512 : CAPACITY;
            warm[best] = null;
            if (c != null) c.close();
            warm[best] = c = new Cache(1, size);
        } else if (c.capacity == CAPACITY && room <= FIRST_CAPACITY) {     // one long text must not keep 130 MB for ever
            warm[best] = null;
            c.close();
            warm[best] = c = new Cache(1, FIRST_CAPACITY);
        }
        c.used = ++clock;
        return c;
    }

    /** Fewer equal tokens than this at the beginning are only the opening words every prompt has. */
    private static final int MIN_SHARED = 10;

    /** Computes the beginning of prompts that are about to come, so that the sentence itself starts at once. */
    public void warm(int[] beginning) throws OrtException {
        if (beginning.length < MIN_SHARED || beginning.length > FIRST_CAPACITY - 80) return;
        Cache c = cacheFor(beginning, FIRST_CAPACITY);
        if (c.sharedWith(0, beginning) < beginning.length - 1) c.fill(0, beginning, false);
    }

    /**
     * The answer to {@code ids} without the end mark. At most {@code maxNew} tokens; an answer that starts repeating
     * itself is cut at the first repetition.
     */
    public int[] generate(int[] ids, int maxNew, OnToken listener) throws OrtException {
        long t0 = System.nanoTime();
        if (ids.length + 8 > CAPACITY) throw new IllegalArgumentException("too long: " + ids.length);
        Cache c = cacheFor(ids, Math.min(CAPACITY, ids.length + maxNew + 1));
        maxNew = Math.min(maxNew, c.capacity - ids.length - 1);
        boolean judge = wantSure && vocabulary > 0;
        sure = 1f;
        double logs = 0;
        int judged = 0;
        int token = c.fill(0, ids, judge);
        int same = reused;
        firstMs = (System.nanoTime() - t0) / 1_000_000;
        if (judge) { logs += c.logOfBest(0); judged++; }
        int[] all = Arrays.copyOf(ids, ids.length + maxNew);
        int[] answer = new int[maxNew];
        int count = 0, pos = ids.length;
        while (token != eos && count < maxNew) {
            answer[count++] = token;
            int loop = repeatedFrom(answer, count);
            if (loop >= 0) { count = loop; break; }
            if (listener != null && !listener.next(answer, count)) break;
            if (count == maxNew) break;
            all[pos] = token;
            c.known[0] = Arrays.copyOf(ids, ids.length);   // if the step fails, the prompt is still there
            c.put(0, token, pos);
            pos++;
            c.step(1, pos, judge);
            token = c.next(0);
            if (judge) { logs += c.logOfBest(0); judged++; }
        }
        c.known[0] = Arrays.copyOf(all, pos);
        if (judged > 0) sure = (float) Math.exp(logs / judged);
        tokens = count;
        reused = same;
        promptTokens = ids.length;
        totalMs = (System.nanoTime() - t0) / 1_000_000;
        return Arrays.copyOf(answer, count);
    }

    /**
     * Several texts at once. A slot that is done takes the next text. What is too long for the small cache is done alone
     * at the end. The memory for it is kept until {@link #release}. Stops early when {@code listener} says so.
     */
    public void generateAll(List<Job> jobs, OnJob listener) throws OrtException {
        boolean judge = wantSure && vocabulary > 0;
        java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>(), alone = new java.util.ArrayDeque<>();
        for (int i = 0; i < jobs.size(); i++) (jobs.get(i).fits() ? queue : alone).add(i);
        if (queue.size() < 2) { alone.addAll(queue); queue.clear(); }
        if (!queue.isEmpty()) {
            if (together == null) {
                for (int k = 0; k < warm.length; k++) if (warm[k] != null && warm[k].capacity > FIRST_CAPACITY) { warm[k].close(); warm[k] = null; }
                try {
                    together = new Cache(TOGETHER, TOGETHER_CAPACITY);
                } catch (OutOfMemoryError e) {                         // a full phone: one after the other still works
                    alone.addAll(queue);
                    queue.clear();
                }
            }
        }
        if (!queue.isEmpty()) {
            Cache c = together;
            boolean begun = false;
            int n = c.slots;
            int[] who = new int[n], count = new int[n], pos = new int[n], judged = new int[n];
            int[][] answer = new int[n][];
            double[] logs = new double[n];
            Arrays.fill(who, -1);
            while (true) {
                int top = 0, longest = 1;
                for (int k = 0; k < n; k++) {
                    while (who[k] < 0 && !queue.isEmpty() && (!begun || listener.goOn())) {     // the next text, into the slot that is free
                        begun = true;
                        Job j = jobs.get(who[k] = queue.poll());
                        int token = c.fill(k, j.prompt, judge);
                        logs[k] = judge ? c.logOfBest(k) : 0;
                        judged[k] = 1;
                        answer[k] = new int[Math.max(1, Math.min(j.maxNew, c.capacity - j.prompt.length - 2))];
                        count[k] = 0;
                        pos[k] = j.prompt.length;
                        if (!take(k, token, who, count, answer, logs, judged, judge, jobs, listener, alone)) return;
                    }
                    if (who[k] >= 0) top = k + 1;
                }
                if (top == 0) break;
                for (int k = 0; k < top; k++) {
                    if (who[k] < 0) { c.known[k] = new int[0]; c.put(k, 0, 0); continue; }   // an empty slot writes over its own beginning
                    c.put(k, answer[k][count[k] - 1], pos[k]++);
                    c.known[k] = jobs.get(who[k]).prompt.clone();
                    longest = Math.max(longest, pos[k]);
                }
                c.step(top, longest, judge);
                int[] tokens = new int[top];
                for (int k = 0; k < top; k++) {
                    if (who[k] < 0) continue;
                    tokens[k] = c.next(k);
                    if (judge) { logs[k] += c.logOfBest(k); judged[k]++; }
                }
                for (int k = 0; k < top; k++) if (who[k] >= 0 && !take(k, tokens[k], who, count, answer, logs, judged, judge, jobs, listener, alone)) return;
            }
        }
        boolean first = jobs.size() == alone.size();
        for (int i : alone) {
            if (!first && !listener.goOn()) return;
            first = false;
            Job j = jobs.get(i);
            j.answer = generate(j.prompt, j.maxNew, null);
            j.sure = sure;
            if (!listener.done(i, j)) return;
        }
    }

    /** One more word for the text in slot {@code k}; frees the slot when that was the end. False: stop everything. */
    private boolean take(int k, int token, int[] who, int[] count, int[][] answer, double[] logs, int[] judged, boolean judge, List<Job> jobs, OnJob listener, java.util.Collection<Integer> alone) {
        boolean over = token == eos;
        if (!over) {
            answer[k][count[k]++] = token;
            int loop = repeatedFrom(answer[k], count[k]);
            if (loop >= 0) { count[k] = loop; over = true; }
            else if (count[k] >= answer[k].length) {
                if (answer[k].length < jobs.get(who[k]).maxNew) { alone.add(who[k]); who[k] = -1; return true; }   // no room for the rest of it here
                over = true;
            }
        }
        if (!over) return true;
        int i = who[k];
        Job j = jobs.get(i);
        j.answer = Arrays.copyOf(answer[k], count[k]);
        if (judge) j.sure = (float) Math.exp(logs[k] / judged[k]);
        who[k] = -1;
        return listener.done(i, j);
    }

    /** Gives back the memory for several texts. */
    public void release() {
        if (together != null) { together.close(); together = null; }
    }

    /** Where an answer starts going round in circles (the same 1–8 tokens four times in a row), or -1. */
    static int repeatedFrom(int[] a, int count) {
        for (int len = 1; len <= 8; len++) {
            int times = len <= 2 ? 6 : 4;          // はははは and 0000 are real text
            if (count < len * times) continue;
            boolean same = true;
            for (int i = count - len * (times - 1); i < count && same; i++) same = a[i] == a[i - len];
            if (same) return count - len * (times - 1);
        }
        return -1;
    }

    /** Answers are about as long as their source; anything far beyond is the model running on. */
    static int limitFor(int sourceTokens) { return Math.min(CAPACITY, 40 + 3 * sourceTokens); }

    @Override
    public void close() {
        release();
        for (int k = 0; k < warm.length; k++) if (warm[k] != null) { warm[k].close(); warm[k] = null; }
        try { session.close(); } catch (OrtException ignored) { }
    }
}
