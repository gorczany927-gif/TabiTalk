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
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tabitalk.ocr.OcrEngine;
import nie.translator.rtranslator.tabitalk.ocr.OcrLayout;
import nie.translator.rtranslator.tabitalk.ocr.Quad;
import nie.translator.rtranslator.tabitalk.ocr.RgbImage;

/**
 * 实时取景: camera preview with Chinese labels over Japanese text.
 * OCR runs only when the picture is steady and has changed (FrameGate, at most ~1.7 times a
 * second); translations come from the shared cache when the text was seen before; analysis
 * pauses when the phone gets hot. 「定格」 opens the current frame in 拍照翻译.
 */
public class LiveCameraActivity extends ComponentActivity {
    private static final String TAG = "TabiTalkLive";
    private static final int REQUEST_CAMERA = 61;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService analysisExecutor = Executors.newSingleThreadExecutor(r -> new Thread(r, "tabitalk-live"));
    private final FrameGate gate = new FrameGate();
    private TabiUi ui;
    private PreviewView preview;
    private LiveOverlay overlay;
    private TextView status;
    private Button torchButton;
    @Nullable private Camera camera;
    private boolean torchOn;
    private boolean waitingForModel;
    private boolean askedCamera;
    private volatile boolean paused;
    private volatile boolean hot;
    private volatile int generation;
    @Nullable private volatile RgbImage lastFrame;
    @Nullable private PowerManager.OnThermalStatusChangedListener thermalListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ModelRegistry.focus(this, ModelRegistry.Screen.LIVE);
        ui = new TabiUi(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        preview = new PreviewView(this);
        preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);
        root.addView(preview, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        overlay = new LiveOverlay(this);
        root.addView(overlay, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout top = ui.column();
        top.setBackgroundColor(Color.argb(150, 0, 0, 0));
        top.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10));
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(18);
        status.setText("正在打开相机…");
        LinearLayout topRow = ui.rowLayout();
        android.widget.ImageView close = ui.icon(nie.translator.rtranslator.R.drawable.tt_chevron_left, Color.WHITE, 32);
        close.setPadding(0, ui.dp(8), ui.dp(4), ui.dp(8));
        close.setContentDescription("返回");
        close.setOnClickListener(v -> finish());
        topRow.addView(close, new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48)));
        topRow.addView(status, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(topRow);
        root.addView(top, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(16));
        bar.setBackgroundColor(Color.argb(170, 0, 0, 0));
        torchButton = barButton(bar, "开灯", v -> toggleTorch());
        barButton(bar, "定格", v -> freeze()).setBackground(ui.pressable(ui.shu, 30));   // the one thing most people press here
        barButton(bar, "暂停", v -> togglePause((Button) v));
        root.addView(bar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        setContentView(root);
        ((Global) getApplication()).ensureEngineStarted();

        if (!OcrService.get(this).isInstalled()) {
            status.setText("实时取景");
            bar.setVisibility(android.view.View.GONE);
            FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            mp.setMargins(ui.dp(16), 0, ui.dp(16), 0);
            root.addView(ui.missingModel(this, "实时取景要先下载“拍照识字”模型，约 21 MB。下好后回来就能用，以后不用联网。", "去下载"), mp);
            waitingForModel = true;
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            status.setText("需要相机权限：用来对着日文实时看翻译，照片不会离开手机。");
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    private Button barButton(LinearLayout bar, String title, View.OnClickListener l) {
        Button b = ui.smallButton(title);
        b.setOnClickListener(l);
        b.setTextColor(Color.WHITE);
        b.setBackground(ui.pressable(Color.argb(90, 255, 255, 255), 30));   // translucent capsule, like the iOS camera
        b.setMinHeight(ui.dp(60));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(ui.dp(4), 0, ui.dp(4), 0);
        bar.addView(b, lp);
        return b;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_CAMERA) return;
        askedCamera = true;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            status.setText("没有相机权限，实时取景用不了。可以在手机“设置 → 应用 → 旅日通 → 权限”里打开相机，或改用“拍照翻译”。");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        gate.reset();
        if (waitingForModel && OcrService.get(this).isInstalled()) {
            recreate();
            return;
        }
        // back from the system settings with the camera allowed: start without having to leave this screen
        if (!waitingForModel && camera == null && askedCamera && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            thermalListener = s -> onThermal(s);
            pm.addThermalStatusListener(getMainExecutor(), thermalListener);
            onThermal(pm.getCurrentThermalStatus());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && thermalListener != null) {
            ((PowerManager) getSystemService(POWER_SERVICE)).removeThermalStatusListener(thermalListener);
            thermalListener = null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        generation++;
        analysisExecutor.shutdown();
        // free the OCR model once the last frame is done (it reloads in under a second when needed)
        new Thread(() -> {
            try { analysisExecutor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            OcrService.get(getApplicationContext()).release();
        }, "tabitalk-live-release").start();
    }

    private void onThermal(int s) {
        boolean wasHot = hot;
        hot = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && s >= PowerManager.THERMAL_STATUS_SEVERE;
        if (hot) {
            status.setText("手机太热了，先暂停识别。放一会儿凉下来会自动继续；也可以点“定格”看当前画面。");
            overlay.setLabels(new ArrayList<>(), 1, 1);
        } else if (wasHot) {
            status.setText("手机凉下来了，继续识别。");
            gate.reset();
        }
    }

    // ---------- camera ----------

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();
                Preview p = new Preview.Builder()
                        .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3)
                        .build();
                p.setSurfaceProvider(preview.getSurfaceProvider());
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                analysis.setAnalyzer(analysisExecutor, this::analyze);
                provider.unbindAll();
                camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, analysis);
                status.setText("对准日文，拿稳手机一下，译文会出现在画面上。");
            } catch (Exception e) {
                Log.e(TAG, "camera", e);
                status.setText("打不开相机：请关掉其他用相机的应用再试，或改用“拍照翻译”。");
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /** Runs on the analysis thread for every frame the camera delivers. */
    private void analyze(@NonNull ImageProxy image) {
        try {
            if (paused || hot) return;
            float[] thumb = thumbnail(image);
            FrameGate.Decision d = gate.offer(thumb, System.currentTimeMillis());
            if (d.labelsStale) main.post(() -> overlay.setLabels(new ArrayList<>(), 1, 1));
            if (d.action != FrameGate.Action.RUN) return;
            final int myGen = ++generation;
            Bitmap bmp = image.toBitmap();
            RgbImage frame = OcrService.toRgb(bmp).rotate(image.getImageInfo().getRotationDegrees());
            lastFrame = frame;
            image.close();
            image = null;
            readAndTranslate(frame, myGen);
        } catch (Throwable t) {
            Log.e(TAG, "analyze", t);
            main.post(() -> status.setText("识别出错了：" + t.getClass().getSimpleName() + "。可以点“定格”改用拍照翻译。"));
        } finally {
            if (image != null) image.close();
        }
    }

    private void readAndTranslate(RgbImage frame, int myGen) throws Exception {
        main.post(() -> status.setText("正在识别文字…"));
        List<OcrEngine.Line> lines = OcrService.get(this).recognize(frame, null);
        List<OcrLayout.Block> blocks = OcrLayout.group(lines);
        if (myGen != generation) return;
        final List<PhotoOverlayView.Label> labels = new ArrayList<>();
        for (OcrLayout.Block b : blocks) labels.add(new PhotoOverlayView.Label(b.bounds(), b.vertical, MenuDictionary.fixReading(b.text())));
        final int w = frame.width, h = frame.height;
        main.post(() -> {
            overlay.setLabels(labels, w, h);
            status.setText(labels.isEmpty() ? "没看到文字：靠近一点，对准日文。" : "正在翻译 " + labels.size() + " 段…");
        });
        if (labels.isEmpty()) return;
        final int blurry = PhotoTranslateActivity.translateBlocks((Global) getApplication(), blocks, labels,
                overlay::postInvalidate, () -> myGen != generation);
        if (blurry > 0) {
            main.post(() -> { if (myGen == generation) status.setText("有 " + blurry + " 段看不清：靠近一点、拿稳，或点“定格”。"); });
            return;
        }
        main.post(() -> { if (myGen == generation) status.setText("拿稳不动就会更新；点“定格”可以放大细看。"); });
    }

    /** 32 x 24 grey thumbnail straight from the RGBA buffer (cheap, every frame). */
    private static float[] thumbnail(ImageProxy image) {
        ImageProxy.PlaneProxy plane = image.getPlanes()[0];
        ByteBuffer buf = plane.getBuffer();
        int rowStride = plane.getRowStride(), pixelStride = plane.getPixelStride();
        int w = image.getWidth(), h = image.getHeight();
        float[] t = new float[32 * 24];
        for (int ty = 0; ty < 24; ty++) {
            int y = (ty * h + h / 2) / 24;
            for (int tx = 0; tx < 32; tx++) {
                int x = (tx * w + w / 2) / 32;
                int i = y * rowStride + x * pixelStride;
                int r = buf.get(i) & 0xff, g = buf.get(i + 1) & 0xff, b = buf.get(i + 2) & 0xff;
                t[ty * 32 + tx] = 0.299f * r + 0.587f * g + 0.114f * b;
            }
        }
        return t;
    }

    // ---------- buttons ----------

    private void toggleTorch() {
        if (camera == null || !camera.getCameraInfo().hasFlashUnit()) {
            Toast.makeText(this, "这部手机的相机没有闪光灯", Toast.LENGTH_SHORT).show();
            return;
        }
        torchOn = !torchOn;
        camera.getCameraControl().enableTorch(torchOn);
        torchButton.setText(torchOn ? "关灯" : "开灯");
    }

    private void togglePause(Button b) {
        paused = !paused;
        b.setText(paused ? "继续" : "暂停");
        if (!paused) gate.reset();
        status.setText(paused ? "已暂停识别（画面上的译文保留）。" : "继续识别。");
    }

    /** Saves the current frame and opens it in 拍照翻译 (zoom, tap, read aloud, copy). */
    private void freeze() {
        final RgbImage frame = lastFrame;
        if (frame == null) {
            Toast.makeText(this, "还没有画面，对准文字拿稳一下再点", Toast.LENGTH_SHORT).show();
            return;
        }
        paused = true;
        new Thread(() -> {
            try {
                Bitmap bmp = Bitmap.createBitmap(frame.argb, frame.width, frame.height, Bitmap.Config.ARGB_8888);
                File dir = new File(getCacheDir(), "temporary_images");
                if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("mkdirs");
                File f = new File(dir, "frozen.jpg");
                try (FileOutputStream out = new FileOutputStream(f)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 92, out);
                }
                main.post(() -> {
                    Intent i = new Intent(this, PhotoTranslateActivity.class);
                    i.putExtra(PhotoTranslateActivity.EXTRA_IMAGE_FILE, f.getAbsolutePath());
                    startActivity(i);
                    paused = false;
                });
            } catch (Exception e) {
                Log.e(TAG, "freeze", e);
                main.post(() -> { paused = false; Toast.makeText(this, "定格失败，请再试一次", Toast.LENGTH_SHORT).show(); });
            }
        }, "tabitalk-freeze").start();
    }

    /** Draws labels over the preview; frame coordinates are mapped like PreviewView's FIT_CENTER. */
    static final class LiveOverlay extends View {
        private List<PhotoOverlayView.Label> labels = new ArrayList<>();
        private int frameW = 1, frameH = 1;
        private final Paint paper = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);

        LiveOverlay(android.content.Context c) {
            super(c);
            paper.setColor(Color.argb(236, 255, 253, 240));
            edge.setColor(Color.argb(220, 255, 196, 0));
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(4);
            text.setColor(Color.rgb(17, 17, 17));
            text.setFakeBoldText(true);
        }

        void setLabels(List<PhotoOverlayView.Label> l, int w, int h) {
            labels = l;
            frameW = Math.max(1, w);
            frameH = Math.max(1, h);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (labels.isEmpty()) return;
            float s = Math.min((float) getWidth() / frameW, (float) getHeight() / frameH);
            float ox = (getWidth() - frameW * s) / 2f, oy = (getHeight() - frameH * s) / 2f;
            for (PhotoOverlayView.Label l : labels) {
                Quad q = l.box;
                RectF r = new RectF((float) q.minX() * s + ox, (float) q.minY() * s + oy, (float) q.maxX() * s + ox, (float) q.maxY() * s + oy);
                String t = l.translation;
                if (t == null) { canvas.drawRect(r, edge); continue; }
                canvas.drawRoundRect(r, 6, 6, paper);
                int width = Math.max(1, (int) r.width() - 4);
                float size = Math.max(10f, Math.min(l.vertical ? r.width() * 0.8f : r.height() * 0.8f, 64f));
                StaticLayout layout = null;
                for (int i = 0; i < 20; i++) {
                    text.setTextSize(size);
                    layout = StaticLayout.Builder.obtain(t, 0, t.length(), text, width)
                            .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).build();
                    if (layout.getHeight() <= r.height() - 4 || size <= 10f) break;
                    size *= 0.88f;
                }
                canvas.save();
                canvas.translate(r.left + 2, r.top + Math.max(2, (r.height() - layout.getHeight()) / 2f));
                canvas.clipRect(0, 0, width, r.height());
                layout.draw(canvas);
                canvas.restore();
            }
        }
    }
}
