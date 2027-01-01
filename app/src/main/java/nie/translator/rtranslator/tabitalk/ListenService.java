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

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Log;

import androidx.annotation.Nullable;

import com.konovalov.vad.silero.VadSilero;

import java.util.ArrayList;
import java.util.List;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;

/**
 * 收听 (listen mode): a foreground service that records continuously and hands the frames to
 * {@link ListenEngine}, which cuts, recognises and translates them on separate threads. Runs with a
 * notification so Android doesn't stop it with the screen off.
 */
public class ListenService extends Service {
    private static final String TAG = "TabiTalkListen";
    private static final String CHANNEL = "tabitalk_listen";
    private static final int NOTIFICATION_ID = 7301;
    static final int SAMPLE_RATE = 16000, FRAME = 512;

    /** What the screen shows; also kept while the screen is closed. */
    public static final class State {
        public volatile List<ListenEngine.Row> lines = new ArrayList<>();   // the engine's rows (synchronize on it)
        public volatile boolean running;
        public volatile float level;          // 0..1
        public volatile boolean hearingSpeech;
        public volatile String status = "";
        public volatile boolean speakChinese;
        public volatile String partial = "";      // words of the sentence still being spoken (not yet final)
        public final java.util.concurrent.atomic.AtomicInteger waiting = new java.util.concurrent.atomic.AtomicInteger();  // pieces heard, not yet done
        public volatile String counters = "";     // for the self-check report: no speech content
        public volatile int version;          // bumps on every change
    }

    public static final State state = new State();
    private static int sessionCounter;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stop;
    private Thread audioThread;
    @Nullable private ListenEngine engine;
    @Nullable private TTS tts;
    private boolean ttsReady;
    private long sessionStart = System.currentTimeMillis();

    public static void start(Context c) {
        Intent i = new Intent(c, ListenService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i); else c.startService(i);
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, ListenService.class));
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startAsForeground();
        Global g = (Global) getApplication();
        g.ensureEngineStarted();
        if (audioThread == null) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                setStatus("没有麦克风权限，收听用不了。");
                stopSelf();
                return START_NOT_STICKY;
            }
            stop = false;
            state.running = true;
            engine = buildEngine(g);
            state.lines = engine.rows;
            state.partial = "";
            changed();
            engine.start(++sessionCounter);
            audioThread = new Thread(this::audioLoop, "tabitalk-listen-mic");
            audioThread.start();
            tts = new TTS(this, new TTS.InitListener() {
                @Override public void onInit() { ttsReady = true; }
                @Override public void onError(int reason) { ttsReady = false; }
            });
        }
        return START_NOT_STICKY;
    }

    private ListenEngine buildEngine(Global g) {
        VadSilero vad = g.getVad();
        ListenPipeline pipe = new ListenPipeline(SAMPLE_RATE, FRAME);
        SherpaAsr japanese = SherpaAsr.japanese(this);
        // With ReazonSpeech every sound is kept and only cut at pauses (it doesn't invent words in silence);
        // with Whisper only the detected speech is sent, as Whisper makes up text from noise.
        boolean better = japanese.isInstalled();
        pipe.keepEverything = better;
        ListenEngine.Recognizer asr = new ListenEngine.Recognizer() {
            @Override public String recognize(float[] audio) throws Exception {
                if (better) {
                    String t = japanese.recognize(audio);
                    if (t != null) return t;      // on failure fall back to Whisper below
                }
                if (!Asr.waitReady(g, 30000)) {
                    setStatus("语音识别模型没加载好：请回首页，等一会儿再试。");
                    return null;
                }
                return Asr.recognizeWhisper(g, audio, "jpn");
            }
            @Override public boolean inventsTextInNoise() { return !better; }
        };
        ListenEngine.Translator mt = new ListenEngine.Translator() {
            // pieces of one talk or announcement explain each other, but only for as long as one person speaks
            private final Turns before = new Turns(android.os.SystemClock::elapsedRealtime, 2, 25_000);
            @Override public String translate(String ja) throws Exception { return translate(ja, t -> { }); }
            @Override public String translate(String ja, java.util.function.Consumer<String> soFar) throws Exception {
                String zh = new AppTranslator(g).translate(ja, "jpn", "zho", before, t -> { soFar.accept(t); return true; });
                if (zh != null) before.add(zh, ja);
                return zh;
            }
            @Override public String translate(String text, String lang) throws Exception {
                // the second opinion heard English: HY-MT translates English too
                return "en".equals(lang) ? new AppTranslator(g).translate(text, "eng", "zho") : translate(text);
            }
        };
        ListenEngine.Listener ui = new ListenEngine.Listener() {
            @Override public void changed() {
                ListenEngine e = engine;
                if (e != null) {
                    state.partial = e.partial;
                    state.waiting.set(e.waiting());
                    state.counters = e.stats.summary();
                }
                ListenService.changed();
            }
            @Override public void status(String s) { setStatus(s); }
            @Override public void translated(ListenEngine.Row row) {
                if (state.speakChinese && row.chinese != null) speakChinese(row.chinese);
            }
        };
        ListenEngine e = new ListenEngine(SAMPLE_RATE, FRAME, pipe, f -> vad != null && vad.isSpeech(f), asr, mt, ui);
        // the downloaded Chinese recogniser (SenseVoice) hears every sentence too: it has the words ReazonSpeech leaves out, and
        // writes English announcements; without it such speech is labelled instead of translated as Japanese
        SherpaAsr multi = SherpaAsr.chinese(this);
        if (better && multi.isInstalled() && "SenseVoice".equals(multi.engineName())) e.setSecondOpinion(multi::recognizeAnyLanguage);
        return e;
    }

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "收听（日语字幕）", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, ListenActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Notification n = b.setContentTitle("旅日通正在收听")
                .setContentText("把日语变成中文字幕。点这里打开，点“停止”结束。")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
    }

    /**
     * Stop: the microphone is released at once (the mic thread ends within one read), the last piece is cut,
     * and everything already heard is still recognised and translated in the background; history is saved
     * once that is done (at most 2 minutes), never blocking the main thread.
     */
    @Override
    public void onDestroy() {
        stop = true;
        state.running = false;
        state.level = 0;
        state.hearingSpeech = false;
        final ListenEngine e = engine;
        final long start = sessionStart;
        engine = null;
        if (e != null) {
            new Thread(() -> {
                try {
                    if (audioThread != null) audioThread.join(1500);
                    e.finishInput();
                    if (!e.awaitIdle(120_000)) Log.w(TAG, "stopped with work left: " + e.stats.summary());
                } catch (InterruptedException ignored) {
                } finally {
                    if (!state.running) {   // a new session may have started meanwhile: leave its numbers alone
                        state.waiting.set(0);
                        state.partial = "";
                        state.counters = e.stats.summary();
                        changed();
                    }
                    saveSessionToHistory(e, start);
                    e.shutdown();
                }
            }, "tabitalk-listen-finish").start();
        }
        if (tts != null) tts.shutdown();
        changed();
        super.onDestroy();
    }

    private void saveSessionToHistory(ListenEngine e, long start) {
        StringBuilder ja = new StringBuilder(), zh = new StringBuilder();
        synchronized (e.rows) {
            for (ListenEngine.Row l : e.rows) {
                ja.append(l.japanese).append('\n');
                if (l.chinese != null) zh.append(l.chinese).append('\n');
            }
        }
        if (ja.length() > 0) History.add(getApplicationContext(), "收听", ja.toString(), zh.toString());
    }

    // ---------- microphone ----------

    /**
     * Only reads the microphone (high priority, 4 s buffer) and hands frames to the engine, which never blocks;
     * cutting, recognition and translation run on other threads.
     */
    private void audioLoop() {
        sessionStart = System.currentTimeMillis();
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        AudioRecord rec = openRecorder(true);
        if (rec == null) return;
        setStatus("正在听…");
        ListenEngine e = engine;
        int recoveries = 0;
        long lastSilencedCheck = 0;
        boolean silenced = false;
        try {
            while (!stop && e != null) {
                if (rec == null) {
                    // the microphone was taken away (a call, a headset switch): try again every second, up to 30 s
                    if (++recoveries > 30) {
                        setStatus("麦克风一直被占用，收听停了。挂断电话或关掉在录音的应用后，再点“开始收听”。");
                        main.post(this::stopSelf);
                        return;
                    }
                    Thread.sleep(1000);
                    rec = openRecorder(false);
                    if (rec == null) continue;
                    setStatus("正在听…");
                }
                short[] frame = new short[FRAME];
                int n = 0;
                boolean broken = false;
                while (n < FRAME && !stop) {
                    int r = rec.read(frame, n, FRAME - n);
                    if (r < 0) { broken = true; break; }      // e.g. a phone call or a Bluetooth headset took the mic
                    if (r == 0) { Thread.sleep(5); continue; }
                    n += r;
                }
                if (broken) {
                    try { rec.stop(); } catch (Throwable ignored) { }
                    rec.release();
                    rec = null;
                    setStatus("录音被打断了（可能是来电、耳机切换或别的应用在用麦克风），正在恢复…");
                    continue;
                }
                if (n < FRAME) continue;
                long now = System.currentTimeMillis();
                if (Build.VERSION.SDK_INT >= 29 && now - lastSilencedCheck > 2000) {
                    lastSilencedCheck = now;
                    boolean s = isSilenced(rec);
                    if (s != silenced) {
                        silenced = s;
                        setStatus(s ? "别的应用（比如通话）正在用麦克风，收听暂时听不到声音。" : "正在听…");
                    }
                }
                state.level = AutoGain.levelOf(frame);
                state.hearingSpeech = e.pipeline().inSpeech();
                e.offerFrame(frame);
            }
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            Log.e(TAG, "audio", t);
            setStatus("录音出错了：" + t.getClass().getSimpleName());
        } finally {
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) { }
                rec.release();
            }
        }
    }

    /** Opens the microphone chosen by 实机测试, else VOICE_RECOGNITION. On the first try a failure stops 收听. */
    @Nullable
    private AudioRecord openRecorder(boolean first) {
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int[] sources = MicChoice.source(this) == MediaRecorder.AudioSource.VOICE_RECOGNITION
                ? new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION}
                : new int[]{MicChoice.source(this), MediaRecorder.AudioSource.VOICE_RECOGNITION};
        for (int source : sources) {
            AudioRecord rec;
            try {
                rec = new AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, SAMPLE_RATE * 2 * 4));
            } catch (SecurityException e) {
                setStatus("没有麦克风权限，收听用不了。");
                main.post(this::stopSelf);
                return null;
            } catch (Throwable t) {
                continue;
            }
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) { rec.release(); continue; }
            try {
                rec.startRecording();
            } catch (Throwable t) {
                rec.release();
                continue;
            }
            if (rec.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) return rec;
            rec.release();
        }
        if (first) {
            setStatus("麦克风被占用：请关掉其他在录音的应用（包括“对话”），再点开始。");
            main.post(this::stopSelf);
        }
        return null;
    }

    /** True when Android is feeding us silence because another app (a call) has the microphone. */
    private boolean isSilenced(AudioRecord rec) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
            for (android.media.AudioRecordingConfiguration c : am.getActiveRecordingConfigurations()) {
                if (c.getClientAudioSessionId() == rec.getAudioSessionId()) return c.isClientSilenced();
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void speakChinese(String text) {
        main.post(() -> {
            if (tts == null || !ttsReady) return;
            Global g = (Global) getApplication();
            if (tts.setLanguage(new CustomLocale(g, "zho"), g) >= TextToSpeech.LANG_AVAILABLE) {
                tts.speak(text, TextToSpeech.QUEUE_ADD, null, "listen" + System.nanoTime());
            }
        });
    }

    private void setStatus(String s) {
        state.status = s;
        changed();
    }

    private static void changed() {
        state.version++;
    }
}
