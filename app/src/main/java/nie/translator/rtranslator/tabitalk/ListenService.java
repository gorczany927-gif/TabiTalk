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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.Recognizer;
import nie.translator.rtranslator.voice_translation.neural_networks.voice.RecognizerListener;

/**
 * 收听 (listen mode): listens to Japanese continuously, cuts it into sentences with the Silero VAD
 * ({@link VadSegmenter}), recognises each piece with Whisper and translates it into Chinese.
 * Runs as a foreground service with a notification so Android doesn't stop it with the screen off.
 */
public class ListenService extends Service {
    private static final String TAG = "TabiTalkListen";
    private static final String CHANNEL = "tabitalk_listen";
    private static final int NOTIFICATION_ID = 7301;
    static final int SAMPLE_RATE = 16000, FRAME = 512;

    /** A subtitle line. */
    public static final class Line {
        public final long time;
        public volatile String japanese;
        public volatile String chinese;   // null while translating
        Line(long time, String japanese) { this.time = time; this.japanese = japanese; }
    }

    /** What the screen shows; also kept while the screen is closed. */
    public static final class State {
        public final List<Line> lines = new ArrayList<>();
        public volatile boolean running;
        public volatile float level;          // 0..1
        public volatile boolean hearingSpeech;
        public volatile String status = "";
        public volatile boolean speakChinese;
        public volatile int version;          // bumps on every change
    }

    public static final State state = new State();
    private static final int MAX_LINES = 300;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-listen-asr"));
    private volatile boolean stop;
    private Thread audioThread;
    @Nullable private TTS tts;
    private boolean ttsReady;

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
        if (audioThread == null) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                setStatus("没有麦克风权限，收听用不了。");
                stopSelf();
                return START_NOT_STICKY;
            }
            stop = false;
            state.running = true;
            changed();
            audioThread = new Thread(this::audioLoop, "tabitalk-listen-mic");
            audioThread.start();
            tts = new TTS(this, new TTS.InitListener() {
                @Override public void onInit() { ttsReady = true; }
                @Override public void onError(int reason) { ttsReady = false; }
            });
        }
        return START_NOT_STICKY;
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

    @Override
    public void onDestroy() {
        stop = true;
        if (audioThread != null) {
            try { audioThread.join(1500); } catch (InterruptedException ignored) { }
        }
        worker.shutdown();
        if (tts != null) tts.shutdown();
        state.running = false;
        state.level = 0;
        state.hearingSpeech = false;
        changed();
        saveSessionToHistory();
        super.onDestroy();
    }

    private void saveSessionToHistory() {
        StringBuilder ja = new StringBuilder(), zh = new StringBuilder();
        synchronized (state.lines) {
            for (Line l : state.lines) {
                if (l.time < sessionStart) continue;
                ja.append(l.japanese).append('\n');
                if (l.chinese != null) zh.append(l.chinese).append('\n');
            }
        }
        if (ja.length() > 0) History.add(this, "收听", ja.toString(), zh.toString());
    }

    private long sessionStart = System.currentTimeMillis();

    // ---------- microphone → VAD → pieces ----------

    private void audioLoop() {
        sessionStart = System.currentTimeMillis();
        Global global = (Global) getApplication();
        VadSilero vad = global.getVad();
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, FRAME * 2 * 8));
        } catch (SecurityException e) {
            setStatus("没有麦克风权限，收听用不了。");
            main.post(this::stopSelf);
            return;
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            setStatus("麦克风被占用：请关掉其他在录音的应用（包括“对话”），再点开始。");
            main.post(this::stopSelf);
            return;
        }
        VadSegmenter seg = new VadSegmenter(SAMPLE_RATE, FRAME);
        short[] frame = new short[FRAME];
        rec.startRecording();
        setStatus(isRecognizerReady() ? "正在听…" : "语音识别模型还在加载，稍等…");
        try {
            while (!stop) {
                int n = 0;
                while (n < FRAME && !stop) {
                    int r = rec.read(frame, n, FRAME - n);
                    if (r <= 0) break;
                    n += r;
                }
                if (n < FRAME) continue;
                double sum = 0;
                for (short s : frame) sum += (double) s * s;
                float rms = (float) Math.sqrt(sum / FRAME) / 32768f;
                state.level = Math.min(1f, rms * 6f);
                boolean speech = vad != null && vad.isSpeech(frame);
                state.hearingSpeech = seg.isInSpeech();
                float[] piece = seg.offer(frame, speech);
                if (piece != null) submit(piece);
            }
            float[] last = seg.flush();
            if (last != null) submit(last);
        } catch (Throwable t) {
            Log.e(TAG, "audio", t);
            setStatus("录音出错了：" + t.getClass().getSimpleName());
        } finally {
            try { rec.stop(); } catch (Throwable ignored) { }
            rec.release();
        }
    }

    private boolean isRecognizerReady() {
        Global g = (Global) getApplication();
        return g.getSpeechRecognizer() != null && g.isSpeechRecognizerInitialized();
    }

    // ---------- piece → Whisper → HY-MT ----------

    private void submit(final float[] audio) {
        final long time = System.currentTimeMillis() - audio.length * 1000L / SAMPLE_RATE;
        worker.execute(() -> {
            try {
                Global g = (Global) getApplication();
                for (int i = 0; !isRecognizerReady() && i < 60 && !stop; i++) Thread.sleep(500);
                Recognizer recognizer = g.getSpeechRecognizer();
                if (recognizer == null || !g.isSpeechRecognizerInitialized()) {
                    setStatus("语音识别模型没加载好：请回首页，等一会儿再试。");
                    return;
                }
                setStatus("正在识别…");
                String ja = recognize(recognizer, audio, new CustomLocale(g, "jpn"));
                if (ja == null || ja.trim().isEmpty() || isNoise(ja)) {
                    setStatus("正在听…");
                    return;
                }
                Line line = new Line(time, ja.trim());
                synchronized (state.lines) {
                    state.lines.add(line);
                    while (state.lines.size() > MAX_LINES) state.lines.remove(0);
                }
                changed();
                setStatus("正在翻译…");
                String zh = new AppTranslator(g).translate(line.japanese, "jpn", "zho");
                line.chinese = zh == null ? "（没译出来）" : zh.trim();
                changed();
                setStatus("正在听…");
                if (state.speakChinese && zh != null) speakChinese(line.chinese);
            } catch (InterruptedException ignored) {
            } catch (Throwable t) {
                Log.e(TAG, "recognize", t);
                setStatus("识别出错了：" + t.getClass().getSimpleName());
            }
        });
    }

    /** Whisper sometimes "hears" these in noise or music. */
    static boolean isNoise(String text) {
        String t = text.replaceAll("[\\s。、！？!?.,…「」]", "");
        if (t.length() == 0) return true;
        String[] junk = {"ご視聴ありがとうございました", "ありがとうございました", "チャンネル登録", "字幕"};
        for (String j : junk) if (t.equals(j)) return true;
        return false;
    }

    private String recognize(Recognizer recognizer, float[] audio, CustomLocale lang) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> heard = new AtomicReference<>(null);
        RecognizerListener l = new RecognizerListener() {
            @Override public void onSpeechRecognizedResult(String text, CustomLocale language, double confidenceScore, boolean isFinal) {
                if (isFinal) { heard.set(text); done.countDown(); }
            }
            @Override public void onError(int[] reasons, long value) { done.countDown(); }
        };
        recognizer.addCallback(l);
        try {
            recognizer.recognize(audio, 1, lang);
            done.await(60, TimeUnit.SECONDS);
        } finally {
            recognizer.removeCallback(l);
        }
        return heard.get();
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
