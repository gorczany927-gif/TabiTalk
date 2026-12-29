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

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.List;

import nie.translator.rtranslator.tabitalk.ocr.OcrEngine;
import nie.translator.rtranslator.tabitalk.ocr.RgbImage;

/** Owns the OCR engine (loaded on first use, about 25 MB of memory) and turns photos into input for it. */
public final class OcrService {
    private static final String TAG = "TabiTalkOcr";
    private static OcrService instance;
    private final Context app;
    private OcrEngine engine;

    private OcrService(Context context) {
        app = context.getApplicationContext();
    }

    public static synchronized OcrService get(Context context) {
        if (instance == null) instance = new OcrService(context);
        return instance;
    }

    public boolean isInstalled() {
        return ModelCatalog.isInstalled(app, ModelCatalog.OCR);
    }

    /** Blocking; call off the main thread. */
    public synchronized OcrEngine engine() throws Exception {
        if (engine == null) {
            File dir = ModelCatalog.installDir(app, ModelCatalog.OCR);
            long t0 = System.currentTimeMillis();
            engine = new OcrEngine(new File(dir, "PP-OCRv5_mobile_det.onnx").getAbsolutePath(),
                    new File(dir, "PP-OCRv5_mobile_rec.onnx").getAbsolutePath(),
                    app.getAssets().open("ocr/ppocrv5_dict.txt"),
                    JapaneseVoice.numThreads());
            File plus = ModelCatalog.installDir(app, ModelCatalog.OCR_PLUS);
            if (ModelCatalog.isInstalled(plus, ModelCatalog.OCR_PLUS)) {
                try {
                    engine.setSecondRecognizer(new File(plus, "PP-OCRv6_medium_rec.onnx").getAbsolutePath(),
                            app.getAssets().open("ocr/ppocrv6_small_dict.txt"), JapaneseVoice.numThreads());
                } catch (Throwable t) {
                    Log.e(TAG, "second recogniser not loaded", t);
                }
            }
            File ja = ModelCatalog.installDir(app, ModelCatalog.OCR_JA);
            if (ModelCatalog.isInstalled(ja, ModelCatalog.OCR_JA)) {
                try {
                    engine.setParseq(new nie.translator.rtranslator.tabitalk.ocr.ParseqRecognizer(
                            new File(ja, "parseq-ndl-24x256-30.onnx").getAbsolutePath(),
                            new File(ja, "parseq-ndl-24x384-50.onnx").getAbsolutePath(),
                            app.getAssets().open("ocr/ndlmoji_charset.txt"), JapaneseVoice.numThreads()));
                } catch (Throwable t) {
                    Log.e(TAG, "NDLOCR recogniser not loaded", t);
                }
            }
            Log.i(TAG, "OCR loaded in " + (System.currentTimeMillis() - t0) + " ms");
            ModelRegistry.loaded("ocr", ModelRegistry.mb(dir, plus, ja), System.currentTimeMillis() - t0);
        }
        return engine;
    }

    /** Frees the OCR memory (e.g. before loading something big). */
    public synchronized void release() {
        if (engine != null) {
            engine.close();
            engine = null;
            ModelRegistry.unloaded("ocr");
        }
    }

    /** Blocking OCR of a bitmap. Synchronized with {@link #release()}, so memory is never freed mid-run. */
    public synchronized List<OcrEngine.Line> recognize(Bitmap bitmap, OcrEngine.Timing timing) throws Exception {
        OcrEngine e = engine();
        e.parseqEnabled = false;   // live camera: speed first, the photo mode does the thorough reading
        try {
            return e.run(toRgb(bitmap), timing);
        } finally {
            e.parseqEnabled = true;
        }
    }

    /**
     * Photo mode: finds text at up to {@link #PHOTO_DETECT_SIDE} pixels instead of 1280, so small or far-away
     * text is not shrunk away before it is found (about 3× more small menu lines found, ~1 s more).
     */
    public synchronized List<OcrEngine.Line> recognizePhoto(Bitmap bitmap, OcrEngine.Timing timing) throws Exception {
        OcrEngine e = engine();
        int old = e.maxSideLen;
        e.maxSideLen = PHOTO_DETECT_SIDE;
        e.parseqOnAllLines = true;   // photos: NDLOCR reads every line (about twice the recognition time)
        try {
            return e.runPhoto(toRgb(bitmap), timing);
        } finally {
            e.maxSideLen = old;
            e.parseqOnAllLines = false;
        }
    }

    static final int PHOTO_DETECT_SIDE = 2400;

    private MenuEngine menuEngine;

    /** Menu dictionary + translator for the photo and live screens (loads the dictionary once). */
    public synchronized MenuEngine menuEngine(nie.translator.rtranslator.Global global) throws java.io.IOException {
        if (menuEngine == null) {
            MenuDictionary dict;
            try (java.io.InputStream in = app.getAssets().open("menu/ja_zh.tsv")) { dict = new MenuDictionary(in); }
            nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary.extraJaZh = dict::entriesIn;
            menuEngine = new MenuEngine(dict, new AppTranslator(global));
        }
        return menuEngine;
    }

    /** Live camera frames: quick reading only (no NDLOCR pass). */
    public synchronized List<OcrEngine.Line> recognize(RgbImage image, OcrEngine.Timing timing) throws Exception {
        OcrEngine e = engine();
        e.parseqEnabled = false;
        try {
            return e.run(image, timing);
        } finally {
            e.parseqEnabled = true;
        }
    }

    public static RgbImage toRgb(Bitmap bitmap) {
        Bitmap b = bitmap.getConfig() == Bitmap.Config.ARGB_8888 ? bitmap : bitmap.copy(Bitmap.Config.ARGB_8888, false);
        int[] px = new int[b.getWidth() * b.getHeight()];
        b.getPixels(px, 0, b.getWidth(), 0, 0, b.getWidth(), b.getHeight());
        return new RgbImage(b.getWidth(), b.getHeight(), px);
    }

    /** Decodes a photo upright (EXIF rotation applied), scaled so the longest side is at most maxSide. */
    public static Bitmap loadPhoto(Context context, Uri uri, int maxSide) throws IOException {
        ImageDecoder.Source src = ImageDecoder.createSource(context.getContentResolver(), uri);
        return decode(src, maxSide);
    }

    public static Bitmap loadAsset(Context context, String path, int maxSide) throws IOException {
        return decode(ImageDecoder.createSource(context.getAssets(), path), maxSide);
    }

    private static Bitmap decode(ImageDecoder.Source src, int maxSide) throws IOException {
        return ImageDecoder.decodeBitmap(src, (decoder, info, source) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            int longest = Math.max(w, h);
            if (longest > maxSide) {
                double s = (double) maxSide / longest;
                decoder.setTargetSize(Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)));
            }
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);  // we read pixels
            decoder.setMutableRequired(false);
        });
    }
}
