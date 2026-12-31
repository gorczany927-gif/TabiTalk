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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The 收听 work after the microphone, without Android: cutting, recognition and translation, each on its own
 * thread with its own queue, so that a slow translation of sentence A never stops sentence B from being
 * recognised, and the microphone never waits for either.
 * <pre>
 *  microphone frames ─▶ [frames queue] ─▶ cut thread (ListenPipeline) ─▶ [recognition queue] ─▶ ASR thread
 *                                                                                                  │ row with Japanese
 *                                                                        [translation queue] ◀─────┘
 *                                                                                  ▼
 *                                                             translation thread fills the same row's Chinese
 * </pre>
 * Rows are kept in recording order (by sample position) and each carries its session, so a result can never
 * land in a later session. Every queue is bounded; anything dropped is counted in {@link Stats#lostMs} and
 * reported. Partial text of a sentence still being spoken runs only when nothing final is waiting.
 * Unit-tested with fake recognisers and translators that stall (ListenEngineTest).
 */
public final class ListenEngine {

    /** Speech → text. Called on the recognition thread only. */
    public interface Recognizer {
        /** @return text, "" for nothing heard, or null on failure */
        String recognize(float[] audio16k) throws Exception;
        /** true when the engine can invent text in noise (Whisper), so short "thank you" clips need evidence */
        boolean inventsTextInNoise();
    }

    /** Japanese → Chinese. Called on the translation thread only. */
    public interface Translator {
        String translate(String japanese) throws Exception;
        /** Another language the second opinion heard ("en"); by default treated as Japanese. */
        default String translate(String text, String lang) throws Exception { return translate(text); }
        /** Japanese again, with the words handed over as they are written. */
        default String translate(String japanese, java.util.function.Consumer<String> soFar) throws Exception { return translate(japanese); }
    }

    /**
     * A second recogniser that hears every sentence too: it has what the first one left out ({@link HeardJapanese}), and says
     * when it was English (see LanguageCheck).
     */
    public interface SecondOpinion {
        /** @return {language code, text}, or null when it can't run */
        String[] recognize(float[] audio16k) throws Exception;
    }

    /** UI side; called from worker threads. */
    public interface Listener {
        void changed();
        void status(String chinese);
        /** A row got its Chinese (e.g. to read it aloud). */
        default void translated(Row row) { }
    }

    public static final class Row {
        public final int session, id;
        public final long startSample, endSample;
        public final long wallTimeMs;     // when the piece started, for the clock on screen
        public volatile String japanese;
        /** "ja", or the language the second opinion heard ("en"); "?" when it isn't Japanese and nothing could tell */
        public volatile String language = "ja";
        public volatile String chinese;   // null while translating
        public volatile String soFar;     // the beginning of it, while translating
        public volatile long recognisedAt, translatedAt;
        /** The recognisers got far less text than was spoken: part of it is missing, and the owner is told. */
        public volatile boolean incomplete;
        /** The next piece went on with this sentence: its row took this one's place. */
        volatile boolean replaced;
        Row(int session, int id, long startSample, long endSample, long wallTimeMs) {
            this.session = session; this.id = id; this.startSample = startSample; this.endSample = endSample; this.wallTimeMs = wallTimeMs;
        }
    }

    /** Counters for the self-check and debugging; no speech content. */
    public static final class Stats {
        public final AtomicInteger pieces = new AtomicInteger(), recognised = new AtomicInteger(), empty = new AtomicInteger(),
                filtered = new AtomicInteger(), failed = new AtomicInteger(), translated = new AtomicInteger(),
                framesHighWater = new AtomicInteger(), asrHighWater = new AtomicInteger(), mtHighWater = new AtomicInteger(),
                partials = new AtomicInteger(), staleDropped = new AtomicInteger(), otherLanguage = new AtomicInteger(), added = new AtomicInteger();
        public final AtomicLong lostMs = new AtomicLong(), maxAsrWaitMs = new AtomicLong();

        public String summary() {
            return "段 " + pieces + "，识别 " + recognised + "，空 " + empty + "，过滤 " + filtered + "，出错 " + failed
                    + "，翻译 " + translated + "，丢失 " + lostMs + " ms，录音队列最高 " + framesHighWater
                    + " 帧，识别队列最高 " + asrHighWater + "，翻译队列最高 " + mtHighWater
                    + "，识别最长等待 " + maxAsrWaitMs + " ms，非日语 " + otherLanguage + "，补回 " + added + " 字";
        }
    }

    static final class Piece {
        final int session, id, voicedMs;
        int speechMs;
        final long start, end, wall, queuedAt;
        final float[] audio;
        Piece(int session, int id, long start, long end, long wall, int voicedMs, float[] audio) {
            this.session = session; this.id = id; this.start = start; this.end = end; this.wall = wall; this.voicedMs = voicedMs;
            this.audio = audio; this.queuedAt = System.currentTimeMillis();
        }
    }

    public final int sampleRate, frameSamples;
    public final Stats stats = new Stats();
    public final List<Row> rows = new ArrayList<>();       // guarded by itself
    public volatile String partial = "";
    public int maxRows = 300;
    public int maxQueuedFrames;                            // ~60 s
    public int maxQueuedPieces = 40;                       // a few minutes of speech

    private final ListenPipeline pipe;
    private final ListenPipeline.Vad vad;
    private final Recognizer asr;
    private final Translator mt;
    private final Listener listener;
    private volatile SecondOpinion second;   // may be null

    /** Set before start(); null when no multilingual recogniser is downloaded. */
    public void setSecondOpinion(SecondOpinion s) { second = s; }
    private final LinkedBlockingDeque<short[]> frames = new LinkedBlockingDeque<>();
    private final LinkedBlockingDeque<Piece> asrQueue = new LinkedBlockingDeque<>();
    private final ExecutorService asrThread = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-listen-asr"));
    private final ExecutorService mtThread = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-listen-mt"));
    private final ExecutorService partialThread = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-listen-partial"));
    private final AtomicBoolean partialBusy = new AtomicBoolean();
    private final AtomicInteger mtPending = new AtomicInteger();
    private final AtomicInteger asrRunning = new AtomicInteger();
    private volatile boolean stopped;
    private Thread cutter;
    private volatile int session;
    private int nextId;
    private long sessionStartWall, lastPartial;

    public ListenEngine(int sampleRate, int frameSamples, ListenPipeline pipe, ListenPipeline.Vad vad,
                        Recognizer asr, Translator mt, Listener listener) {
        this.sampleRate = sampleRate; this.frameSamples = frameSamples;
        this.pipe = pipe; this.vad = vad; this.asr = asr; this.mt = mt; this.listener = listener;
        this.maxQueuedFrames = 60 * sampleRate / frameSamples;
    }

    public ListenPipeline pipeline() {
        return pipe;
    }

    /** Starts a new session; results of earlier sessions are ignored from now on. */
    public synchronized void start(int sessionId) {
        session = sessionId;
        sessionStartWall = System.currentTimeMillis();
        stopped = false;
        cutter = new Thread(this::cutLoop, "tabitalk-listen-cut");
        cutter.start();
    }

    /** Microphone thread: never blocks. */
    public void offerFrame(short[] frame) {
        frames.offerLast(frame);
        int n = frames.size();
        if (n > stats.framesHighWater.get()) stats.framesHighWater.set(n);
        while (frames.size() > maxQueuedFrames) {
            if (frames.pollFirst() != null) stats.lostMs.addAndGet(frameSamples * 1000L / sampleRate);
        }
    }

    /** No more frames; the cut thread finishes the last piece and everything queued is still recognised. */
    public void finishInput() {
        frames.offerLast(new short[0]);
    }

    /** Waits (off the main thread) until everything queued is done, at most {@code maxMs}. */
    public boolean awaitIdle(long maxMs) throws InterruptedException {
        long end = System.currentTimeMillis() + maxMs;
        if (cutter != null) cutter.join(Math.max(1, maxMs));
        while (System.currentTimeMillis() < end) {
            if (asrQueue.isEmpty() && asrRunning.get() == 0 && mtPending.get() == 0) return true;
            Thread.sleep(20);
        }
        return false;
    }

    public void shutdown() {
        stopped = true;
        frames.offerLast(new short[0]);
        asrThread.shutdownNow();
        mtThread.shutdownNow();
        partialThread.shutdownNow();
    }

    public int waiting() {
        return asrQueue.size() + asrRunning.get() + mtPending.get();
    }

    private void cutLoop() {
        try {
            while (true) {
                short[] frame = frames.pollFirst(500, TimeUnit.MILLISECONDS);
                if (frame == null) { if (stopped) break; else continue; }
                if (frame.length == 0) break;
                float[] piece = pipe.offer(frame, vad);
                if (piece != null) enqueue(piece);
                else maybePartial();
            }
            float[] last = pipe.flush();
            if (last != null) enqueue(last);
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            listener.status("录音处理出错了：" + t.getClass().getSimpleName());
        }
    }

    private void enqueue(float[] audio) {
        long end = pipe.lastPieceEnd();
        long start = end - audio.length;
        int voicedMs = pipe.lastPieceVoicedMs(sampleRate);
        Piece p = new Piece(session, nextId++, start, end, sessionStartWall + start * 1000 / sampleRate, voicedMs, audio);
        p.speechMs = pipe.lastPieceSpeechMs(sampleRate);
        stats.pieces.incrementAndGet();
        partial = "";
        asrQueue.offerLast(p);
        while (asrQueue.size() > maxQueuedPieces) {
            Piece old = asrQueue.pollFirst();
            if (old != null) { stats.lostMs.addAndGet((old.end - old.start) * 1000 / sampleRate); stats.staleDropped.incrementAndGet(); }
        }
        if (asrQueue.size() > stats.asrHighWater.get()) stats.asrHighWater.set(asrQueue.size());
        asrThread.execute(this::recogniseNext);
        listener.changed();
    }

    private void recogniseNext() {
        Piece p = asrQueue.pollFirst();
        if (p == null) return;
        asrRunning.incrementAndGet();
        try {
            long waited = System.currentTimeMillis() - p.queuedAt;
            if (waited > stats.maxAsrWaitMs.get()) stats.maxAsrWaitMs.set(waited);
            String text;
            try {
                text = asr.recognize(p.audio);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                text = null;
            }
            if (p.session != session) return;
            if (text == null) { stats.failed.incrementAndGet(); return; }
            text = text.trim();
            int sm = Math.max(p.speechMs, p.voicedMs);
            double speechSec = (sm > 0 ? sm : p.audio.length * 1000L / sampleRate) / 1000.0;
            String[] other = null;
            boolean english = false;
            // Whisper is told the language and has its own detector; ReazonSpeech only knows Japanese and skips words
            if (!asr.inventsTextInNoise()) {
                SecondOpinion so = second;
                if (so != null) {
                    try { other = so.recognize(p.audio); } catch (InterruptedException e) { return; } catch (Throwable ignored) { }
                    if (p.session != session) return;
                }
                if (other != null && other[1] != null) {
                    // only English is taken: in noise SenseVoice now and then calls garbled Japanese Korean
                    english = "en".equals(other[0]) && other[1].trim().split("\\s+").length >= 3 && LanguageCheck.suspicious(text, speechSec);
                    if (!english && ("ja".equals(other[0]) || LanguageCheck.length(other[1]) == 0)) {
                        String both = joined(text, other[1]);
                        if (both.isEmpty() && !text.isEmpty()) { stats.filtered.incrementAndGet(); return; }   // one of them made 「えっ」 of a noise
                        text = both;
                    }
                }
            }
            if (!english && text.isEmpty()) { stats.empty.incrementAndGet(); return; }
            if (!english && isNoise(text, asr.inventsTextInNoise(), p.voicedMs)) { stats.filtered.incrementAndGet(); return; }
            stats.recognised.incrementAndGet();
            Row row = new Row(p.session, p.id, p.start, p.end, p.wall);
            row.japanese = text;
            if (english) {
                row.language = "en";
                row.japanese = other[1].trim();
                stats.otherLanguage.incrementAndGet();
            } else if (!asr.inventsTextInNoise() && LanguageCheck.suspicious(text, speechSec)) {
                if (other == null && LanguageCheck.probablyForeign(text, speechSec)) {
                    row.language = "?";
                    stats.otherLanguage.incrementAndGet();
                } else row.incomplete = LanguageCheck.length(text) / speechSec < LanguageCheck.SHORT_RATE;
            }
            row.recognisedAt = System.currentTimeMillis();
            synchronized (rows) {
                Row before = rows.isEmpty() ? null : rows.get(rows.size() - 1);
                String both = before == null || asr.inventsTextInNoise() || before.session != row.session || !"ja".equals(before.language) || !"ja".equals(row.language)
                        || before.startSample >= row.startSample ? null : HeardJapanese.goingOn(before.japanese, (row.startSample - before.endSample) * 1000 / sampleRate, row.japanese);
                if (both != null) {        // one sentence, one row, translated as a whole
                    Row whole = new Row(p.session, before.id, before.startSample, row.endSample, before.wallTimeMs);
                    whole.japanese = both;
                    whole.soFar = before.chinese != null ? before.chinese : before.soFar;
                    whole.recognisedAt = row.recognisedAt;
                    whole.incomplete = before.incomplete || row.incomplete;
                    before.replaced = true;
                    rows.remove(before);
                    row = whole;
                }
                int i = rows.size();
                while (i > 0 && rows.get(i - 1).startSample > row.startSample) i--;   // keep recording order
                rows.add(i, row);
                while (rows.size() > maxRows) rows.remove(0);
            }
            listener.changed();
            mtPending.incrementAndGet();
            if (mtPending.get() > stats.mtHighWater.get()) stats.mtHighWater.set(mtPending.get());
            final Row toDo = row;
            mtThread.execute(() -> translate(toDo));
        } finally {
            asrRunning.decrementAndGet();
            listener.changed();
        }
    }

    private void translate(Row row) {
        try {
            if (row.session != session || row.replaced) return;
            String zh;
            if ("?".equals(row.language)) {
                // not Japanese: label it rather than translate a Japanese reading of it
                row.chinese = LanguageCheck.label(null);
                row.translatedAt = System.currentTimeMillis();
                stats.translated.incrementAndGet();
                return;
            }
            try {
                zh = "ja".equals(row.language) ? mt.translate(row.japanese, t -> { row.soFar = t; listener.changed(); }) : mt.translate(row.japanese, row.language);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                zh = null;
            }
            if (row.session != session) return;
            row.chinese = zh == null || zh.trim().isEmpty() ? "（没译出来）"
                    : ("ja".equals(row.language) ? "" : LanguageCheck.label(row.language)) + zh.trim() + (row.incomplete ? "（没听全）" : "");
            row.translatedAt = System.currentTimeMillis();
            stats.translated.incrementAndGet();
            if (zh != null && !zh.trim().isEmpty() && !row.replaced) listener.translated(row);
        } finally {
            mtPending.decrementAndGet();
            listener.changed();
        }
    }

    /** Counts what the second recogniser added. */
    private String joined(String first, String second) {
        if (second == null) return first;
        String s = HeardJapanese.join(first, second, true);
        int more = LanguageCheck.length(s) - LanguageCheck.length(first);
        if (more >= HeardJapanese.GAP) stats.added.addAndGet(more);
        return s;
    }

    /** Words of the sentence still being spoken, only when nothing final waits. */
    private void maybePartial() {
        if (!pipe.keepEverything || !asrQueue.isEmpty() || asrRunning.get() > 0 || partialBusy.get()) return;
        if (frames.size() > 8 || System.currentTimeMillis() - lastPartial < 1200) return;
        float[] pending = pipe.continuous.pending();
        if (pending == null || pending.length > sampleRate * 10) return;   // keep partials short so a final never waits long
        lastPartial = System.currentTimeMillis();
        partialBusy.set(true);
        final int s = session;
        partialThread.execute(() -> {
            try {
                String t = asr.recognize(pending);
                // a final piece started meanwhile: this partial is out of date
                if (s == session && asrQueue.isEmpty() && asrRunning.get() == 0 && t != null) {
                    partial = t.trim();
                    stats.partials.incrementAndGet();
                    listener.changed();
                } else {
                    stats.staleDropped.incrementAndGet();
                }
            } catch (Throwable ignored) {
            } finally {
                partialBusy.set(false);
            }
        });
    }

    /**
     * Whisper invents phrases like 「ご視聴ありがとうございました」 in silence or music. Those are dropped only
     * when the engine is one that does that, and a genuine short 「ありがとうございました」 is kept when the
     * voice detector heard enough speech in the piece.
     */
    static boolean isNoise(String text, boolean engineInventsText, int voicedMs) {
        String t = text.replaceAll("[\\s。、！？!?.,…「」]", "");
        if (t.isEmpty()) return true;
        if (!engineInventsText) return false;
        String[] alwaysJunk = {"ご視聴ありがとうございました", "チャンネル登録", "チャンネル登録お願いします", "字幕"};
        for (String j : alwaysJunk) if (t.equals(j)) return true;
        if (t.equals("ありがとうございました") || t.equals("ありがとうございます")) return voicedMs < 600;
        return false;
    }
}
