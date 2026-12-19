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

    public static final class Model {
        public final String id;            // folder name under files/tabitalk/
        public final String displayName;   // shown to the user
        public final String[] urls;        // tried in order
        public final long sizeBytes;       // size of the download
        public final String sha256;        // of the download
        public final String archivePrefix; // top folder inside the archive, stripped on extraction
        public final String[] requiredFiles;

        Model(String id, String displayName, String[] urls, long sizeBytes, String sha256, String archivePrefix, String[] requiredFiles) {
            this.id = id;
            this.displayName = displayName;
            this.urls = urls;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.archivePrefix = archivePrefix;
            this.requiredFiles = requiredFiles;
        }
    }

    /**
     * Supertonic 3 (Supertone, model weights OpenRAIL-M; sample code MIT), int8, packaged by sherpa-onnx.
     * 31 languages including Japanese. Release "tts-models" of k2-fsa/sherpa-onnx.
     */
    public static final Model JAPANESE_VOICE = new Model(
            "tts-ja-supertonic3",
            "日语朗读语音（离线）",
            new String[]{
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
            },
            128_774_318L,
            "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427",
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

    public static final Model[] ALL = {JAPANESE_VOICE};

    private ModelCatalog() {}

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
