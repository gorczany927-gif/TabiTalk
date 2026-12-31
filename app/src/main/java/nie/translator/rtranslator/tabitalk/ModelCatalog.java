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

import java.io.File;

/**
 * TabiTalk's own extra models (the upstream RTranslator models keep using upstream's downloader).
 * Every entry is pinned: exact URL, exact size and SHA-256 (verified when the model was added),
 * so a damaged or substituted download is never installed.
 */
public final class ModelCatalog {

    /** One downloadable file, pinned by size and SHA-256. URLs are tried in order. */
    public static final class Part {
        public final String fileName;   // name of the downloaded file (and of the installed file for plain parts)
        public final String[] urls;
        public final long sizeBytes;
        public final String sha256;

        Part(String fileName, long sizeBytes, String sha256, String... urls) {
            this.fileName = fileName;
            this.urls = urls;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
        }
    }

    public static final class Model {
        public final String id;            // folder name under files/tabitalk/
        public final String displayName;   // shown to the user
        public final String purpose;       // one line: what it is for
        public final Part[] parts;         // what to download
        public final String archivePrefix; // non-null: parts[0] is a .tar.bz2, this top folder is stripped on extraction
        public final String[] requiredFiles;

        Model(String id, String displayName, String purpose, Part[] parts, String archivePrefix, String[] requiredFiles) {
            this.id = id;
            this.displayName = displayName;
            this.purpose = purpose;
            this.parts = parts;
            this.archivePrefix = archivePrefix;
            this.requiredFiles = requiredFiles;
        }

        public boolean isArchive() {
            return archivePrefix != null;
        }

        public long sizeBytes() {
            long n = 0;
            for (Part p : parts) n += p.sizeBytes;
            return n;
        }
    }

    /**
     * Supertonic 3 (Supertone, model weights OpenRAIL-M; sample code MIT), int8, packaged by sherpa-onnx.
     * 31 languages including Japanese. Release "tts-models" of k2-fsa/sherpa-onnx.
     */
    public static final Model JAPANESE_VOICE = new Model(
            "tts-ja-supertonic3",
            "日语朗读语音",
            "手机没有日语语音包时（比如华为手机），用它朗读日语。",
            new Part[]{new Part("sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
                    128_774_318L,
                    "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427",
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2")},
            "sherpa-onnx-supertonic-3-tts-int8-2026-05-11/",
            new String[]{
                    "duration_predictor.int8.onnx",
                    "text_encoder.int8.onnx",
                    "vector_estimator.int8.onnx",
                    "vocoder.int8.onnx",
                    "tts.json",
                    "unicode_indexer.bin",
                    "voice.bin",
            });

    /** Mirror of the official files, made by .github/workflows/mirror-models.yml (checksums identical). */
    static final String GITHUB_MIRROR = "https://github.com/gorczany927-gif/TabiTalk/releases/download/models-v1/";

    /**
     * PaddleOCR PP-OCRv5 mobile text detection + recognition, official ONNX export (Apache-2.0).
     * One model reads Simplified/Traditional Chinese, Japanese (incl. vertical) and English.
     * The character dictionary (ppocrv5_dict.txt) is bundled in the app's assets.
     */
    public static final Model OCR = new Model(
            "ocr-ppocrv5-mobile",
            "拍照识字",
            "拍照翻译和实时取景用它认出图片里的日文。",
            new Part[]{
                    new Part("PP-OCRv5_mobile_det.onnx", 4_826_518L,
                            "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d",
                            GITHUB_MIRROR + "PP-OCRv5_mobile_det.onnx",
                            "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx",
                            "https://hf-mirror.com/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/main/inference.onnx",
                            "https://www.modelscope.cn/models/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/master/inference.onnx"),
                    new Part("PP-OCRv5_mobile_rec.onnx", 16_534_782L,
                            "da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092",
                            GITHUB_MIRROR + "PP-OCRv5_mobile_rec.onnx",
                            "https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx",
                            "https://hf-mirror.com/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/main/inference.onnx",
                            "https://www.modelscope.cn/models/PaddlePaddle/PP-OCRv5_mobile_rec_onnx/resolve/master/inference.onnx"),
            },
            null,
            new String[]{"PP-OCRv5_mobile_det.onnx", "PP-OCRv5_mobile_rec.onnx"});

    /**
     * ReazonSpeech k2 v2 (Zipformer transducer, Apache-2.0), int8 files from sherpa-onnx's
     * sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01 package (only the int8 files, mirrored to GitHub).
     */
    public static final Model JAPANESE_ASR = new Model(
            "asr-ja-reazonspeech",
            "日语语音识别（高精度）",
            "听日语更准：错字比原来的语音识别少一半，嘈杂的地方也一样。",
            new Part[]{
                    new Part("encoder-epoch-99-avg-1.int8.onnx", 154_670_139L,
                            "2c7bd08a8a99f9ddd0d9e458456577b1f6279214e51426f114f9eced44c54e1d",
                            GITHUB_MIRROR + "reazon-encoder-epoch-99-avg-1.int8.onnx",
                            "https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/encoder-epoch-99-avg-1.int8.onnx",
                            "https://hf-mirror.com/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/encoder-epoch-99-avg-1.int8.onnx"),
                    new Part("decoder-epoch-99-avg-1.int8.onnx", 2_959_337L,
                            "8f0bff94d38797b03b762634ed03211a8e303d06cc4603cdd0cf4199d6eb1485",
                            GITHUB_MIRROR + "reazon-decoder-epoch-99-avg-1.int8.onnx",
                            "https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/decoder-epoch-99-avg-1.int8.onnx",
                            "https://hf-mirror.com/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/decoder-epoch-99-avg-1.int8.onnx"),
                    new Part("joiner-epoch-99-avg-1.int8.onnx", 2_696_970L,
                            "49cc7ea1d3d35a40a27442db5e89996da64bf0e683a903dce76e99e57a12e4de",
                            GITHUB_MIRROR + "reazon-joiner-epoch-99-avg-1.int8.onnx",
                            "https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/joiner-epoch-99-avg-1.int8.onnx",
                            "https://hf-mirror.com/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/joiner-epoch-99-avg-1.int8.onnx"),
                    new Part("tokens.txt", 45_754L,
                            "2c3ac659818a48a0c04010e0593bbc4d7c8a24a054340b01131499c05fd52def",
                            GITHUB_MIRROR + "reazon-tokens.txt",
                            "https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/tokens.txt",
                            "https://hf-mirror.com/csukuangfj/sherpa-onnx-zipformer-ja-reazonspeech-2024-08-01/resolve/main/tokens.txt"),
            },
            null,
            new String[]{"encoder-epoch-99-avg-1.int8.onnx", "decoder-epoch-99-avg-1.int8.onnx",
                    "joiner-epoch-99-avg-1.int8.onnx", "tokens.txt"});

    /**
     * SenseVoice Small (FunAudioLLM / Alibaba, FunASR Model Open Source License), int8, packaged by sherpa-onnx
     * as sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17. Used for Chinese speech.
     */
    public static final Model CHINESE_ASR = new Model(
            "asr-zh-sensevoice",
            "中文语音识别（高精度）",
            "听你说中文更准：错字比原来的语音识别少很多，嘈杂的地方也更好。",
            new Part[]{
                    new Part("model.int8.onnx", 239_233_841L,
                            "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",
                            GITHUB_MIRROR + "sensevoice-model.int8.onnx",
                            "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17/resolve/main/model.int8.onnx",
                            "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17/resolve/main/model.int8.onnx"),
                    new Part("tokens.txt", 315_894L,
                            "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
                            GITHUB_MIRROR + "sensevoice-tokens.txt",
                            "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17/resolve/main/tokens.txt",
                            "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17/resolve/main/tokens.txt"),
            },
            null,
            new String[]{"model.int8.onnx", "tokens.txt"});

    /**
     * PaddleOCR PP-OCRv6 medium recognition, official ONNX export (Apache-2.0). Re-reads lines the PP-OCRv5
     * recogniser is unsure about and keeps the more confident reading: on 27 blurred/small test photos
     * 104 -> 126 lines read (PP-OCRv6 small: 113), no loss on the sharp test set. Used only as a second
     * opinion because on its own it drops dakuten more often and is slower.
     */
    public static final Model OCR_PLUS = new Model(
            "ocr-ppocrv6-medium-rec",
            "拍照识字增强：模糊照片",
            "照片模糊、字很小时多认出一些字。",
            new Part[]{
                    new Part("PP-OCRv6_medium_rec.onnx", 76_554_979L,
                            "9c09abf0957f7968c7586464b7397b84ad2387a0497a351af40e9acc71b673ba",
                            GITHUB_MIRROR + "PP-OCRv6_medium_rec.onnx",
                            "https://huggingface.co/PaddlePaddle/PP-OCRv6_medium_rec_onnx/resolve/main/inference.onnx",
                            "https://hf-mirror.com/PaddlePaddle/PP-OCRv6_medium_rec_onnx/resolve/main/inference.onnx",
                            "https://www.modelscope.cn/models/PaddlePaddle/PP-OCRv6_medium_rec_onnx/resolve/master/inference.onnx"),
            },
            null,
            new String[]{"PP-OCRv6_medium_rec.onnx"});

    /**
     * NDLOCR-Lite text-line recognisers (National Diet Library of Japan, PARSeq-tiny, CC BY 4.0), 30- and
     * 50-character models. Japanese alphabet of 7,141 characters incl. 鯵, 鰊, 鰺, ヱ that PP-OCR cannot output.
     * In photo mode every line gets its reading; it replaces PP-OCR's when PP-OCR was unsure or NDLOCR found
     * a character missing from PP-OCR's alphabet. On the held-out photo set 2 (60 images): strict CER
     * 5.5% -> 5.2%, exact lines 119 -> 123 of 149, with PP-OCRv6 medium also installed.
     */
    public static final Model OCR_JA = new Model(
            "ocr-ndlocr-lite-parseq",
            "拍照识字增强：生僻字",
            "认出鯵、鰊、ヱ 这些别的模型认不出的字。",
            new Part[]{
                    new Part("parseq-ndl-24x256-30.onnx", 36_738_502L,
                            "063ec5b3201bce79d56c3ad73b5726cf76ec6a82f42e11a89466ae683755296c",
                            GITHUB_MIRROR + "parseq-ndl-24x256-30-tiny-499epoch-261124.onnx",
                            "https://raw.githubusercontent.com/ndl-lab/ndlocr-lite/master/src/model/parseq-ndl-24x256-30-tiny-499epoch-261124.onnx"),
                    new Part("parseq-ndl-24x384-50.onnx", 37_808_553L,
                            "d3dd9e7733aeff5c9f50687c7da6e8d01915a0bf07cfbefe1d9ac58241c61471",
                            GITHUB_MIRROR + "parseq-ndl-24x384-50-tiny-278epoch-261124.onnx",
                            "https://raw.githubusercontent.com/ndl-lab/ndlocr-lite/master/src/model/parseq-ndl-24x384-50-tiny-278epoch-261124.onnx"),
            },
            null,
            new String[]{"parseq-ndl-24x256-30.onnx", "parseq-ndl-24x384-50.onnx"});

    /**
     * Tencent Hy-MT3-1.8B (Apache-2.0, 2026-11), quantised to 4 bits for phones by ci/hymt3: the translation model.
     * Replaces HY-MT1.5 (2.1 GB) and is more accurate in our travel scenes. In several files so that a broken
     * download only repeats one of them.
     */
    public static final Model HYMT3 = new Model(
            "mt-hymt3",
            "中日翻译（新一代）",
            "把日文和中文互相翻译，所有页面都用它。",
            new Part[]{
                    new Part("tokenizer.json", 9527287L,
                            "b475bbef1b0b2fd57dcb865332b546475bd1ede2deb3bb91bafd0c047a8a530a",
                            GITHUB_MIRROR + "hymt3-tokenizer.json"),
                    new Part("hymt3-a.bin", 342732800L,
                            "37c77877aa482231c517d41fed0140bd899168401ca741783707ab7db8328f29",
                            GITHUB_MIRROR + "hymt3-a.bin"),
                    new Part("hymt3-b.bin", 334430208L,
                            "8f470efe1edba288a57d06fcc5213e808ced6aa91900a299ff3426f43df770f7",
                            GITHUB_MIRROR + "hymt3-b.bin"),
                    new Part("hymt3-c.bin", 334233600L,
                            "8f6cae71ec379eb96048fdfc8922342641fa95e8cdd9fd362f91f70edb9b150a",
                            GITHUB_MIRROR + "hymt3-c.bin"),
                    new Part("hymt3-d.bin", 327483392L,
                            "0c321cb5106f331f9c968cde672bd757680ba11792849c00983e3d7e9fba940c",
                            GITHUB_MIRROR + "hymt3-d.bin"),
            },
            null,
            new String[]{"hymt3-a.bin", "hymt3-b.bin", "hymt3-c.bin", "hymt3-d.bin", "tokenizer.json"});

    /** The same files as one archive, for the first-run download. */
    public static final Part HYMT3_ZIP = new Part("HY-MT3.zip", 1256049543L,
            "6ea8130679fc7f2132dc886c053d8eafa2a2e4a5faa5f047069b1b60b8588ea1",
            GITHUB_MIRROR + "HY-MT3.zip");

    public static final Model[] ALL = {HYMT3, OCR, OCR_PLUS, OCR_JA, JAPANESE_ASR, CHINESE_ASR, JAPANESE_VOICE};

    /** Finds the part that a file of this size could be (for “import from phone storage”). */
    public static Model modelForSize(long size) {
        for (Model m : ALL) for (Part p : m.parts) if (p.sizeBytes == size) return m;
        return null;
    }

    private ModelCatalog() {}

    // ---------- download sources ----------

    /** Sources the user can pick in 离线准备; "自动" tries them all in the catalogue's order. */
    public static final String[] SOURCES = {"自动", "GitHub", "Hugging Face", "hf-mirror.com", "ModelScope"};
    private static final String PREF = "tabitalk";
    private static final String PREF_SOURCE = "downloadSource";

    public static String sourceOf(String url) {
        String u = url.toLowerCase(java.util.Locale.ROOT);
        if (u.startsWith("https://github.com/")) return "GitHub";
        if (u.startsWith("https://huggingface.co/")) return "Hugging Face";
        if (u.startsWith("https://hf-mirror.com/")) return "hf-mirror.com";
        if (u.contains("modelscope.cn/")) return "ModelScope";
        return "其他";
    }

    /** The preferred source first, then the others as fallbacks (a file only one source has still downloads). */
    public static String[] orderBySource(String[] urls, String preferred) {
        if (preferred == null || "自动".equals(preferred)) return urls.clone();
        java.util.List<String> first = new java.util.ArrayList<>(), rest = new java.util.ArrayList<>();
        for (String u : urls) (sourceOf(u).equals(preferred) ? first : rest).add(u);
        first.addAll(rest);
        return first.toArray(new String[0]);
    }

    public static String preferredSource(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(PREF_SOURCE, "自动");
    }

    public static void setPreferredSource(Context c, String source) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(PREF_SOURCE, source).apply();
    }

    public static File rootDir(Context context) {
        return new File(context.getFilesDir(), "tabitalk");
    }

    public static File installDir(Context context, Model model) {
        return new File(rootDir(context), model.id);
    }

    public static boolean isInstalled(File dir, Model model) {
        for (String name : model.requiredFiles) {
            File f = new File(dir, name);
            if (!f.isFile() || f.length() == 0) return false;
        }
        return true;
    }

    public static boolean isInstalled(Context context, Model model) {
        return isInstalled(installDir(context, model), model);
    }
}
