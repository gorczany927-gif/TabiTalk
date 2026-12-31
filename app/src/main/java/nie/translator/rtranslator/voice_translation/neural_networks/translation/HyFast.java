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
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * TabiTalk's own runner for the Hunyuan translation models (compact graphs made by ci/hymt3). What makes it quick:
 * the attention cache lives in one fixed block of memory that every step writes into instead of copying it;
 * the instruction in front of every sentence is the same, so its part of the cache is kept from the last sentence;
 * the graph computes one word choice, not a table of 120,000 scores per position; and only the fast cores work.
 * Greedy, one sentence at a time. Not thread-safe: the caller's translation lock covers it.
 */
public final class HyFast implements AutoCloseable {
    static final int LAYERS = 32, KV_HEADS = 4, HEAD_DIM = 128;
    /** Longest prompt plus answer, in tokens. */
    static final int CAPACITY = 1024;
    private static final int FIRST_CAPACITY = 384;

    public interface OnToken {
        /** Tokens so far. Return false to stop. */
        boolean next(int[] ids, int count);
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    private final int eos;
    private int capacity;
    private OnnxTensor[] kv;                       // key, value per layer; input and output at once
    private final Map<String, OnnxTensor> stepIn = new LinkedHashMap<>(), promptIn = new LinkedHashMap<>();
    private final Map<String, OnnxValue> out = new HashMap<>();
    private final LongBuffer oneId = longs(1), onePos = longs(1), next = longs(1);
    private final IntBuffer last = ints(1), total = ints(1);
    private final OnnxTensor idT, posT, lastT, totalT, nextT;
    private int[] cached = new int[0];             // the tokens whose attention is in the cache now
    // how sure the model was of its words: only computed when asked for (a menu line it may be inventing)
    public boolean wantSure;
    /** Geometric mean of the probability of every word chosen in the last answer, 0 to 1; 1 when not asked for. */
    public volatile float sure = 1f;
    private final int vocabulary;
    private OnnxTensor scoresT;
    private java.nio.FloatBuffer scores;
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
        idT = OnnxTensor.createTensor(env, oneId, new long[]{1, 1});
        posT = OnnxTensor.createTensor(env, onePos, new long[]{1, 1});
        lastT = OnnxTensor.createTensor(env, last, new long[]{1});
        totalT = OnnxTensor.createTensor(env, total, new long[]{1});
        nextT = OnnxTensor.createTensor(env, next, new long[]{1, 1});
        allocate(FIRST_CAPACITY);
    }

    private static LongBuffer longs(int n) { return ByteBuffer.allocateDirect(8 * n).order(ByteOrder.nativeOrder()).asLongBuffer(); }
    private static IntBuffer ints(int n) { return ByteBuffer.allocateDirect(4 * n).order(ByteOrder.nativeOrder()).asIntBuffer(); }

    private void allocate(int size) throws OrtException {
        freeCache();
        capacity = size;
        cached = new int[0];
        kv = new OnnxTensor[2 * LAYERS];
        stepIn.clear();
        promptIn.clear();
        out.clear();
        long[] shape = {1, KV_HEADS, size, HEAD_DIM};
        for (int l = 0; l < LAYERS; l++) {
            for (int k = 0; k < 2; k++) {
                OnnxTensor t = OnnxTensor.createTensor(env, ByteBuffer.allocateDirect(4 * KV_HEADS * size * HEAD_DIM).order(ByteOrder.nativeOrder()).asFloatBuffer(), shape);
                kv[2 * l + k] = t;
                String name = l + (k == 0 ? ".key" : ".value");
                stepIn.put("past_key_values." + name, t);
                out.put("present." + name, t);
            }
        }
        stepIn.put("seqlens_k", lastT);
        stepIn.put("total_sequence_length", totalT);
        promptIn.putAll(stepIn);
        stepIn.put("input_ids", idT);
        stepIn.put("position_ids", posT);
        out.put("next_token", nextT);
    }

    private void freeCache() {
        if (kv != null) for (OnnxTensor t : kv) if (t != null) t.close();
        kv = null;
    }

    private int run(Map<String, OnnxTensor> in, int length) throws OrtException {
        last.put(0, length - 1);
        total.put(0, length);
        try (OrtSession.Result ignored = session.run(in, Collections.emptySet(), out)) {
            return (int) next.get(0);
        }
    }

    private void askForScores(boolean on) throws OrtException {
        if (!on) { out.remove("logits"); return; }
        if (scoresT == null) {
            scores = ByteBuffer.allocateDirect(4 * vocabulary).order(ByteOrder.nativeOrder()).asFloatBuffer();
            scoresT = OnnxTensor.createTensor(env, scores, new long[]{1, 1, vocabulary});
            scoreRow = new float[vocabulary];
        }
        out.put("logits", scoresT);
    }

    /** Log of the probability of the word chosen last. */
    private double logOfBest() {
        scores.rewind();
        scores.get(scoreRow);
        float best = Float.NEGATIVE_INFINITY;
        for (float x : scoreRow) if (x > best) best = x;
        double sum = 0;
        for (float x : scoreRow) if (x > best - 12) sum += Math.exp(x - best);
        return -Math.log(sum);
    }

    /**
     * The answer to {@code ids} without the end mark. At most {@code maxNew} tokens; an answer that starts repeating
     * itself is cut at the first repetition.
     */
    public int[] generate(int[] ids, int maxNew, OnToken listener) throws OrtException {
        long t0 = System.nanoTime();
        if (ids.length + 8 > CAPACITY) throw new IllegalArgumentException("too long: " + ids.length);
        int room = Math.min(CAPACITY, ids.length + maxNew + 1);
        if (room > capacity) allocate(room > 640 ? CAPACITY : 640);
        maxNew = Math.min(maxNew, capacity - ids.length - 1);
        boolean judge = wantSure && vocabulary > 0;
        askForScores(judge);
        sure = 1f;
        double logs = 0;
        int judged = 0;
        int same = 0;
        while (same < Math.min(cached.length, ids.length - 1) && cached[same] == ids[same]) same++;
        cached = Arrays.copyOf(ids, same);         // if a run fails, only this much is still true
        int n = ids.length - same;
        LongBuffer idBuf = longs(n), posBuf = longs(n);
        for (int i = 0; i < n; i++) { idBuf.put(i, ids[same + i]); posBuf.put(i, same + i); }
        int token;
        try (OnnxTensor a = OnnxTensor.createTensor(env, idBuf, new long[]{1, n}); OnnxTensor b = OnnxTensor.createTensor(env, posBuf, new long[]{1, n})) {
            promptIn.put("input_ids", a);
            promptIn.put("position_ids", b);
            token = run(promptIn, ids.length);
        } finally {
            promptIn.remove("input_ids");
            promptIn.remove("position_ids");
        }
        firstMs = (System.nanoTime() - t0) / 1_000_000;
        if (judge) { logs += logOfBest(); judged++; }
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
            oneId.put(0, token);
            onePos.put(0, pos);
            pos++;
            token = run(stepIn, pos);
            if (judge) { logs += logOfBest(); judged++; }
        }
        cached = Arrays.copyOf(all, pos);
        if (judged > 0) sure = (float) Math.exp(logs / judged);
        tokens = count;
        reused = same;
        promptTokens = ids.length;
        totalMs = (System.nanoTime() - t0) / 1_000_000;
        return Arrays.copyOf(answer, count);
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
        freeCache();
        if (scoresT != null) scoresT.close();
        for (OnnxTensor t : new OnnxTensor[]{idT, posT, lastT, totalT, nextT}) t.close();
        try { session.close(); } catch (OrtException ignored) { }
    }
}
