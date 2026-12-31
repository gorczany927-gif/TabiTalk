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

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import nie.translator.rtranslator.Global;
import nie.translator.rtranslator.tabitalk.ocr.OcrEngine;
import nie.translator.rtranslator.tabitalk.ocr.OcrLayout;
import nie.translator.rtranslator.tools.CustomLocale;
import nie.translator.rtranslator.tools.TTS;

/**
 * 拍照翻译: take a photo or pick one → OCR (PP-OCRv5) → group into blocks → translate ja→zh
 * (one batch, shared cache) → Chinese labels over the original text. Pinch to zoom; tap a label
 * for the original, the translation and buttons to read either aloud.
 */
public class PhotoTranslateActivity extends Activity {
    private static final String TAG = "TabiTalkPhoto";
    private static final int REQUEST_CAMERA = 51, REQUEST_GALLERY = 52;
    public static final String EXTRA_IMAGE_FILE = "image_file";  // a JPEG to open (from 实时取景's 定格)
    static final int MAX_SIDE = 2400;

    /** Shared with 实时取景 so a sign seen there is not translated twice. */
    static TranslationBatch sharedBatch;
    private static boolean batchOfNewModel;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TabiUi ui;
    private PhotoOverlayView overlay;
    private TextView status;
    private LinearLayout body, panel, dock, orderBar;
    private TextView orderText;
    private long orderBarSince;
    private View empty;
    private PhotoResultList results;
    private TextView toggleText;
    private boolean waitingForModel;
    private File cameraFile;
    private volatile int runId;
    @Nullable private TTS tts;

    static synchronized TranslationBatch batch(Global global) throws java.io.IOException {
        // the answers of one model are not those of the other (离线准备 can switch between them)
        boolean model = HyModel.usesNew(global);
        if (sharedBatch == null || model != batchOfNewModel) sharedBatch = new TranslationBatch(OcrService.get(global).menuEngine(global), OcrLayout::needsTranslation);
        batchOfNewModel = model;
        return sharedBatch;
    }

    /** Below this recognition confidence a line is too blurry: it is only looked up in the menu dictionary. */
    static final float UNSURE_CONFIDENCE = 0.72f;
    static final String TOO_BLURRY = "看不清";

    /**
     * A single letter that is no known word (a shadow on a beer glass read as 尿) says nothing useful: it is not shown.
     * 大, 小, 男, 押 and other real one-letter signs are in the dictionary and stay.
     */
    static boolean isStray(String text, float confidence, java.util.function.Function<String, String> dictionary) {
        String t = text.trim();
        return t.isEmpty() || t.codePointCount(0, t.length()) == 1 && !Character.isDigit(t.charAt(0)) && dictionary.apply(t) == null && confidence < 0.995f;
    }

    /**
     * Translates every block into its label: the dictionary and the model for clear text, the dictionary only
     * (with one misread character allowed) for blurry text, which otherwise gets “看不清” instead of a guess.
     * Calls {@code onEach} after every label. Returns how many blocks were too blurry to translate.
     */
    static int translateBlocks(Global global, List<OcrLayout.Block> blocks, final List<PhotoOverlayView.Label> labels,
                               final Runnable onEach, final java.util.function.BooleanSupplier cancelled) throws Exception {
        MenuEngine engine = OcrService.get(global).menuEngine(global);
        List<String> texts = new ArrayList<>();
        final List<Integer> index = new ArrayList<>();
        int blurry = 0;
        for (int i = 0; i < blocks.size(); i++) {
            OcrLayout.Block b = blocks.get(i);
            String t = MenuDictionary.fixReading(b.text());
            if (b.needsTranslation() && b.minConfidence() < UNSURE_CONFIDENCE) {
                String hit = engine.dictionaryOnly(t);
                if (hit == null) blurry++;
                labels.get(i).translation = hit != null ? hit : TOO_BLURRY;
                onEach.run();
                continue;
            }
            texts.add(t);
            index.add(i);
        }
        batch(global).translateAll(texts, "jpn", "zho", new TranslationBatch.Listener() {
            @Override public void onResult(int k, String original, String translation, boolean fromCache) {
                PhotoOverlayView.Label l = labels.get(index.get(k));
                l.translation = nie.translator.rtranslator.tabitalk.ocr.PriceText.isPrice(l.original) ? PhotoRows.price(l) : translation == null ? "（没译出来）" : translation;
                onEach.run();
            }
            @Override public boolean isCancelled() { return cancelled.getAsBoolean(); }
        });
        return blurry;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ModelRegistry.focus(this, ModelRegistry.Screen.PHOTO);
        ui = new TabiUi(this);
        ui.applyWindow(this);
        LinearLayout root = ui.column();
        root.setBackgroundColor(ui.background);
        root.addView(ui.titleBar(this, "拍照翻译", ui.barIcon(nie.translator.rtranslator.R.drawable.tt_list, "更多", v -> moreMenu())));

        // the photo above (or left of) the readable list
        body = new LinearLayout(this);
        android.widget.FrameLayout stage = new android.widget.FrameLayout(this);
        overlay = new PhotoOverlayView(this);
        overlay.setBackground(ui.rounded(ui.card, TabiUi.R_CARD));
        overlay.setClipToOutline(true);
        overlay.setOnLabelTap(l -> select(l, true));
        stage.addView(overlay);
        empty = emptyState();
        stage.addView(empty);
        body.addView(stage);

        panel = ui.column();
        status = ui.text("", 16, false);
        status.setPadding(ui.dp(24), ui.dp(10), ui.dp(24), ui.dp(2));
        panel.addView(status);
        results = new PhotoResultList(ui, new PhotoResultList.Listener() {
            @Override public void onSelect(PhotoOverlayView.Label l) { select(l, false); }
            @Override public void onSpeak(PhotoOverlayView.Label l) { speak(l.original, "jpn"); }
            @Override public void onOpen(PhotoOverlayView.Label l) { showLabel(l); }
            @Override public void onOrder() { OrderActivity.keep(PhotoTranslateActivity.this); paintOrder(); }
        });
        final android.widget.FrameLayout listArea = new android.widget.FrameLayout(this);
        listArea.addView(results);
        panel.addView(listArea, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        body.addView(panel);
        root.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 点菜: what has been picked, one touch away from the page for the staff
        orderBar = ui.rowLayout();
        orderBar.setBackground(ui.pressable(ui.accentFill, 18));
        orderBar.setPadding(ui.dp(18), ui.dp(8), ui.dp(14), ui.dp(8));
        orderBar.setMinimumHeight(ui.dp(56));
        orderText = ui.text("", 17, true);
        orderText.setTextColor(ui.onAccent);
        orderBar.addView(orderText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView show = ui.text("给店员看", 17, true);
        show.setTextColor(ui.onAccent);
        orderBar.addView(show);
        orderBar.addView(ui.icon(nie.translator.rtranslator.R.drawable.tt_chevron_right, ui.onAccent, 22));
        orderBar.setOnClickListener(v -> {
            // it slides in under the finger that is tapping ＋ twice: that second tap was not meant for it
            if (android.os.SystemClock.uptimeMillis() - orderBarSince > 700) startActivity(new Intent(this, OrderActivity.class));
        });
        // over the end of the list, not under it: nothing moves away from the finger that is counting portions
        android.widget.FrameLayout.LayoutParams op = new android.widget.FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, android.view.Gravity.BOTTOM);
        op.setMargins(ui.dp(16), 0, ui.dp(16), 0);
        listArea.addView(orderBar, op);
        orderBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> results.roomBelow(v.getVisibility() == View.VISIBLE ? b - t + ui.dp(10) : 0));
        OrderActivity.restore(this);
        paintOrder();

        // everything the thumb needs, along the bottom
        dock = ui.rowLayout();
        dock.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(14));
        dock.addView(dockButton(nie.translator.rtranslator.R.drawable.tt_image, "相册", v -> pickPhoto(), null));
        LinearLayout middle = ui.column();
        middle.setGravity(Gravity.CENTER_HORIZONTAL);
        middle.addView(ui.circleButton(nie.translator.rtranslator.R.drawable.tt_camera, ui.shu, 72, "拍照", v -> takePhoto()));
        dock.addView(middle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f));
        TextView[] made = new TextView[1];
        dock.addView(dockButton(nie.translator.rtranslator.R.drawable.tt_languages, "看原文", v -> toggleLabels(), made));
        toggleText = made[0];
        root.addView(dock);
        setContentView(root);
        layoutFor(getResources().getConfiguration());
        showEmpty(true);
        ((Global) getApplication()).ensureEngineStarted();

        if (!OcrService.get(this).isInstalled()) {
            showMissingModel();
        } else {
            String file = getIntent().getStringExtra(EXTRA_IMAGE_FILE);
            if (file != null) processFile(new File(file));
        }
    }

    private void paintOrder() {
        Order o = Order.CURRENT;
        int n = o.portions();
        if (n > 0 && orderBar.getVisibility() != View.VISIBLE) orderBarSince = android.os.SystemClock.uptimeMillis();
        orderBar.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        if (n == 0) results.roomBelow(0);
        if (n > 0) orderText.setText("已点 " + n + " 份" + (o.totalInChinese().isEmpty() ? "" : "\n" + o.totalInChinese()));
    }

    /** Portrait: photo above the list. Landscape: side by side. */
    private void layoutFor(android.content.res.Configuration c) {
        boolean wide = c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        body.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        View stage = body.getChildAt(0);
        int full = LinearLayout.LayoutParams.MATCH_PARENT;
        LinearLayout.LayoutParams sp = wide ? new LinearLayout.LayoutParams(0, full, 1.1f) : new LinearLayout.LayoutParams(full, 0, 1.15f);
        sp.setMargins(ui.dp(12), 0, wide ? 0 : ui.dp(12), 0);
        stage.setLayoutParams(sp);
        panel.setLayoutParams(wide ? new LinearLayout.LayoutParams(0, full, 1f) : new LinearLayout.LayoutParams(full, 0, 1f));
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (body != null) layoutFor(c);
    }

    private View emptyState() {
        LinearLayout box = ui.column();
        box.setGravity(Gravity.CENTER);
        box.setPadding(ui.dp(28), ui.dp(16), ui.dp(28), ui.dp(16));
        box.addView(ui.iconTile(nie.translator.rtranslator.R.drawable.tt_scan_text, ui.accent, 72));
        TextView t = ui.text("拍下看不懂的日文", 24, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, ui.dp(20), 0, ui.dp(6));
        box.addView(t);
        TextView s = ui.text("菜单、招牌、告示、药盒都行。中文会贴在原文的位置上，下面再列一遍。", 17, false);
        s.setGravity(Gravity.CENTER);
        box.addView(s);
        TextView tip = ui.text("拍正一点、离近一点、等对好焦再按", 16, false);
        tip.setTextColor(ui.accent);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, ui.dp(18), 0, 0);
        box.addView(tip);
        return box;
    }

    private void showEmpty(boolean on) {
        empty.setVisibility(on ? View.VISIBLE : View.GONE);
        panel.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    private void select(PhotoOverlayView.Label l, boolean fromPhoto) {
        overlay.select(l);
        results.select(l, fromPhoto);
    }

    /** Icon with its name below, for the bottom bar. */
    private View dockButton(int icon, String title, View.OnClickListener l, @Nullable TextView[] label) {
        LinearLayout box = ui.column();
        box.setGravity(Gravity.CENTER);
        box.setMinimumHeight(ui.dp(64));
        box.setBackground(ui.pressable(android.graphics.Color.TRANSPARENT, 20));
        box.addView(ui.icon(icon, ui.accent, 26));
        TextView t = ui.text(title, 16, false);
        t.setTextColor(ui.accent);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, ui.dp(4), 0, 0);
        box.addView(t);
        box.setOnClickListener(l);
        box.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (label != null) label[0] = t;
        return box;
    }

    private void showMissingModel() {
        body.setVisibility(View.GONE);
        dock.setVisibility(View.GONE);
        waitingForModel = true;
        ((LinearLayout) body.getParent()).addView(ui.missingModel(this, "拍照翻译要先下载“拍照识字”模型，约 21 MB。下好后回来就能用，以后不用联网。", "去下载"), 1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (orderBar != null) { OrderActivity.restore(this); paintOrder(); results.recount(); }
        if (OcrService.get(this).isInstalled() && waitingForModel) {
            recreate();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        runId++;
        if (tts != null) tts.shutdown();
    }

    // ---------- getting a photo ----------

    private void takePhoto() {
        if (!OcrService.get(this).isInstalled()) { showMissingModelToast(); return; }
        // the app declares CAMERA (for 实时取景), so the system camera app also needs it granted
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQUEST_CAMERA);
            return;
        }
        try {
            File dir = new File(getCacheDir(), "temporary_images");
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("mkdirs");
            cameraFile = new File(dir, "photo.jpg");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", cameraFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQUEST_CAMERA);
        } catch (Exception e) {
            Log.e(TAG, "camera", e);
            Toast.makeText(this, "打不开相机：可以先用手机相机拍照，再点“相册”选这张照片", Toast.LENGTH_LONG).show();
        }
    }

    private void pickPhoto() {
        if (!OcrService.get(this).isInstalled()) { showMissingModelToast(); return; }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        try {
            startActivityForResult(Intent.createChooser(i, "选一张照片"), REQUEST_GALLERY);
        } catch (Exception e) {
            Toast.makeText(this, "打不开相册", Toast.LENGTH_LONG).show();
        }
    }

    private void showMissingModelToast() {
        Toast.makeText(this, "请先到“离线准备”下载拍照识字模型", Toast.LENGTH_LONG).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_CAMERA) return;
        if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) takePhoto();
        else ui.ask(this, "没有相机权限", "可以先用手机自带的相机拍照，再从相册里选。想在这里直接拍，请到手机“设置 → 应用 → 旅日通 → 权限”打开相机。", "从相册选", this::pickPhoto, "知道了", null);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;
        // rebuild the path: the activity may have been recreated while the camera app was open
        File shot = new File(new File(getCacheDir(), "temporary_images"), "photo.jpg");
        if (requestCode == REQUEST_CAMERA && shot.isFile()) {
            processUri(Uri.fromFile(shot));
        } else if (requestCode == REQUEST_GALLERY && data != null && data.getData() != null) {
            processUri(data.getData());
        }
    }

    private void processFile(File f) {
        processUri(Uri.fromFile(f));
    }

    // ---------- OCR + translation ----------

    private void processUri(final Uri uri) {
        final int myRun = ++runId;
        showEmpty(false);
        status.setText("正在读取照片…");
        overlay.setLabels(new ArrayList<>());
        results.show(new ArrayList<>());
        final Global global = (Global) getApplication();
        new Thread(() -> {
            try {
                Bitmap bmp = OcrService.loadPhoto(this, uri, MAX_SIDE);
                main.post(() -> { if (myRun == runId) overlay.setPhoto(bmp); });
                final boolean dark = isDark(bmp);
                setStatus(myRun, "正在识别文字…");
                long t0 = System.currentTimeMillis();
                OcrEngine.Timing timing = new OcrEngine.Timing();
                List<OcrEngine.Line> lines = OcrService.get(this).recognizePhoto(bmp, timing);
                List<OcrLayout.Block> blocks = OcrLayout.group(lines);
                MenuEngine words = OcrService.get(this).menuEngine(global);
                blocks.removeIf(b -> isStray(b.text(), b.minConfidence(), words::dictionaryOnly));
                if (myRun != runId) return;
                if (blocks.isEmpty()) {
                    setStatus(myRun, dark ? "没有找到文字。照片太暗：开灯或到亮处再拍一次。" : "没有找到文字。请靠近一点、拍正、拍清楚再试一次。");
                    return;
                }
                final List<PhotoOverlayView.Label> labels = new ArrayList<>();
                for (OcrLayout.Block b : blocks) labels.add(new PhotoOverlayView.Label(b.box(), b.vertical, MenuDictionary.fixReading(b.text()), b.minConfidence()));
                // what is too blurred is known before anything is translated: it goes to the end of the list
                for (int i = 0; i < labels.size(); i++) {
                    OcrLayout.Block b = blocks.get(i);
                    if (b.needsTranslation() && b.minConfidence() < UNSURE_CONFIDENCE && words.dictionaryOnly(labels.get(i).original) == null) labels.get(i).translation = TOO_BLURRY;
                }
                main.post(() -> { if (myRun == runId) { overlay.setLabels(labels); results.show(labels); } });
                final int total = labels.size();
                final int[] done = {0};
                setStatus(myRun, "找到 " + total + " 段文字，正在翻译…");
                int blurry = translateBlocks(global, blocks, labels, () -> {
                    synchronized (done) { done[0]++; }
                    overlay.postInvalidate();
                    main.post(() -> { if (myRun == runId) results.refresh(); });
                    setStatus(myRun, "正在翻译… " + done[0] + "/" + total);
                }, () -> myRun != runId);
                if (myRun != runId) return;
                long ms = System.currentTimeMillis() - t0;
                setStatus(myRun, "完成：" + total + " 段，" + String.format(java.util.Locale.US, "%.1f", ms / 1000.0)
                        + " 秒。点一行可圈出位置"
                        + (dark ? "\n照片太暗，容易认错字和价格：开灯或到亮处再拍一次。"
                        : blurry > 0 ? "\n有 " + blurry + " 段太模糊，标了“看不清”：走近一点、对好焦再拍。" : ""));
                History.add(this, "拍照翻译", joinOriginals(labels), joinTranslations(labels));
            } catch (InterruptedException e) {
                // a newer photo replaced this one
            } catch (OutOfMemoryError e) {
                OcrService.get(this).release();
                setStatus(myRun, "手机内存不够了：请关掉一些其他应用再试。");
            } catch (Exception e) {
                Log.e(TAG, "photo translate", e);
                setStatus(myRun, "出错了：" + e.getClass().getSimpleName() + "。请换一张照片再试；一直出错就跑一次“一键自检”发给开发者。");
            }
        }, "tabitalk-photo").start();
    }

    /** A dark photograph loses about a third of its lines, and brightening it afterwards does not bring them back. */
    private static boolean isDark(Bitmap photo) {
        Bitmap small = Bitmap.createScaledBitmap(photo, 48, 48, true);
        int[] p = new int[48 * 48];
        small.getPixels(p, 0, 48, 0, 0, 48, 48);
        if (small != photo) small.recycle();
        long sum = 0;
        int bright = 0;
        for (int c : p) {
            int y = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10;
            sum += y;
            if (y > 110) bright++;
        }
        return sum / p.length < 45 && bright < p.length / 20;    // white writing on a black board is not a dark photograph
    }

    private void setStatus(int myRun, String text) {
        main.post(() -> { if (myRun == runId) status.setText(text); });
    }

    static String joinOriginals(List<PhotoOverlayView.Label> labels) {
        StringBuilder sb = new StringBuilder();
        for (PhotoRows.Row<PhotoOverlayView.Label> r : PhotoRows.of(labels)) {
            if (r.main.translation == null || r.prices.isEmpty() && PhotoRows.isLeftover(r.main, r.main.translation)) continue;
            sb.append(r.main.original);
            for (PhotoOverlayView.Label n : r.notes) sb.append(' ').append(n.original);
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    static String joinTranslations(List<PhotoOverlayView.Label> labels) {
        // as in the list on the screen: every dish with its small print and its price, what could not be read left out
        StringBuilder sb = new StringBuilder();
        for (PhotoRows.Row<PhotoOverlayView.Label> r : PhotoRows.of(labels)) {
            if (r.main.translation == null || r.prices.isEmpty() && PhotoRows.isLeftover(r.main, r.main.translation)) continue;
            sb.append(r.chinese(r.main.translation));
            for (PhotoOverlayView.Label n : r.notes) if (n.translation != null) sb.append(' ').append(r.note(n, n.translation));
            for (String p : r.prices) sb.append("  ").append(p);
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    // ---------- buttons ----------

    private void toggleLabels() {
        boolean show = !overlay.isShowingLabels();
        overlay.setShowLabels(show);
        toggleText.setText(show ? "看原文" : "看译文");
    }

    private void moreMenu() {
        ui.choose(this, null, new String[]{"复制全部原文和译文", "保存对照图到相册"}, which -> {
            if (which == 0) copyAll(); else saveOverlay();
        });
    }

    /** Saves what is on screen (photo, boxes and Chinese) to the gallery, only when the owner taps it. */
    private void saveOverlay() {
        if (overlay.getLabels().isEmpty() || overlay.getWidth() == 0) {
            Toast.makeText(this, "还没有翻译结果", Toast.LENGTH_SHORT).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "这台手机的系统版本太旧，保存不了，可以直接截屏", Toast.LENGTH_LONG).show();
            return;
        }
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(overlay.getWidth(), overlay.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
        canvas.drawColor(ui.card);
        overlay.draw(canvas);
        new Thread(() -> {
            boolean ok = false;
            try {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "旅日通对照图_" + System.currentTimeMillis() + ".jpg");
                cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/旅日通");
                android.net.Uri uri = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                        ok = out != null && bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out);
                    }
                }
            } catch (Throwable t) {
                ok = false;
            }
            final boolean saved = ok;
            main.post(() -> Toast.makeText(this, saved ? "已保存到相册的“旅日通”文件夹" : "保存失败，可以直接截屏", Toast.LENGTH_LONG).show());
        }, "tabitalk-save").start();
    }

    private void copyAll() {
        List<PhotoOverlayView.Label> labels = overlay.getLabels();
        if (labels.isEmpty()) {
            Toast.makeText(this, "还没有翻译结果", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (PhotoOverlayView.Label l : labels) {
            sb.append(l.original).append('\n').append(l.translation == null ? "" : l.translation).append("\n\n");
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("旅日通", sb.toString().trim()));
        Toast.makeText(this, "已复制全部原文和译文", Toast.LENGTH_SHORT).show();
    }

    /** One text in large type: to read it, hear it, or show the Japanese to someone. */
    private void showLabel(PhotoOverlayView.Label l) {
        LinearLayout box = ui.column();
        TextView zh = ui.text(l.translation == null ? "正在翻译…" : l.translation, 28, true);
        zh.setTextIsSelectable(true);
        TextView ja = ui.text(l.original, 24, false);
        ja.setTextIsSelectable(true);
        ja.setPadding(0, ui.dp(10), 0, ui.dp(16));
        box.addView(zh);
        box.addView(ja);
        LinearLayout row = ui.rowLayout();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(ui.dp(4), 0, ui.dp(4), 0);
        row.addView(ui.mediumButton("读日语", v -> speak(l.original, "jpn")), lp);
        row.addView(ui.mediumButton("读中文", v -> { if (l.translation != null) speak(l.translation, "zho"); }), new LinearLayout.LayoutParams(lp));
        box.addView(row);
        TextView ask = ui.text("这段翻得对吗？只记次数，用来改进", 16, false);
        ask.setPadding(ui.dp(4), ui.dp(20), 0, ui.dp(8));
        box.addView(ask);
        LinearLayout rate = ui.rowLayout();
        String[] marks = {"对", "错", "看不懂"};
        for (int i = 0; i < marks.length; i++) {
            final int kind = i;
            Button b = ui.smallButton(marks[i]);
            b.setOnClickListener(v -> {
                PhotoRatings.add(this, kind);
                Toast.makeText(this, "记下了", Toast.LENGTH_SHORT).show();
            });
            rate.addView(b, new LinearLayout.LayoutParams(lp));
        }
        box.addView(rate);
        ui.sheet(this, box).show();
    }

    private void speak(final String text, final String lang) {
        if (tts == null) {
            Toast.makeText(this, "正在准备朗读…", Toast.LENGTH_SHORT).show();
            tts = new TTS(this, new TTS.InitListener() {
                @Override public void onInit() { main.post(() -> speakNow(text, lang)); }
                @Override public void onError(int reason) {
                    main.post(() -> Toast.makeText(PhotoTranslateActivity.this, "朗读不可用：请到“离线准备”下载日语朗读语音", Toast.LENGTH_LONG).show());
                }
            });
        } else {
            speakNow(text, lang);
        }
    }

    private void speakNow(String text, String lang) {
        if (tts == null) return;
        int r = tts.setLanguage(new CustomLocale(this, lang), this);
        if (r < TextToSpeech.LANG_AVAILABLE) {
            Toast.makeText(this, "jpn".equals(lang) ? "手机读不了日语：请到“离线准备”下载日语朗读语音" : "手机读不了中文", Toast.LENGTH_LONG).show();
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "photo");
    }
}
