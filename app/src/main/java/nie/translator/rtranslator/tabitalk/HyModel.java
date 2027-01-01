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
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Where the Hunyuan translation models live and which one is used. The weights are downloads; the small graph files
 * that say how to run them come with the app, so an app update can make a downloaded model faster without a new download.
 */
public final class HyModel {
    /** Raise when a graph in assets/hy changes. */
    private static final int GRAPHS = 2;
    static final String OLD_DIR = "Translation/HY-MT";
    private static final String PREFS = "tabitalk_hymodel", KEY_OLD = "use_old";

    private HyModel() { }

    /** From 离线准备 the model goes to the catalogue's folder, from the first-run download to upstream's. */
    public static File newDir(Context c) {
        File first = new File(c.getFilesDir(), "Translation/HY-MT3");
        return ModelCatalog.isInstalled(first, ModelCatalog.HYMT3) ? first : ModelCatalog.installDir(c, ModelCatalog.HYMT3);
    }
    public static File oldDir(Context c) { return new File(c.getFilesDir(), OLD_DIR); }

    public static boolean hasNew(Context c) { return ModelCatalog.isInstalled(newDir(c), ModelCatalog.HYMT3); }

    public static boolean hasOld(Context c) {
        return new File(oldDir(c), "model_int8_final.onnx").isFile() && new File(oldDir(c), "tokenizer.json").isFile();
    }

    /** True when the newer model is there and the owner did not go back to the old one. */
    public static boolean usesNew(Context c) {
        return hasNew(c) && !(hasOld(c) && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OLD, false));
    }

    /** Frees the space of the old model; only offered when the new one is there. */
    static void deleteOld(nie.translator.rtranslator.Global g) {
        if (!hasNew(g)) return;
        preferOld(g, false);
        nie.translator.rtranslator.downloader.DownloadGroupInfo old = g.getOldHyMtDownloadInfo();
        for (nie.translator.rtranslator.downloader.DownloadGroupInfo i : nie.translator.rtranslator.downloader.DownloadManager.getSavedDownloadStatus(g))
            if (i.equals(old)) nie.translator.rtranslator.tools.DownloaderTools.deleteDownloadGroupInfoPreference(g, i);
        ModelInstaller.deleteRecursively(oldDir(g));
    }

    /** Cores for the translation model: what 实机测试 measured on this phone, else the fast ones. */
    public static int threads(Context c) {
        int n = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("threads", 0);
        return n > 0 ? n : CpuCores.threads();
    }

    public static void setThreads(Context c, int n) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("threads", n).apply();
    }

    static void deleteNew(Context c) { ModelInstaller.deleteRecursively(newDir(c)); }

    public static void preferOld(Context c, boolean old) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_OLD, old).apply();
    }

    /** The graph to open, copied next to its weights (ONNX Runtime looks for the weights beside the graph). */
    public static File graph(Context c, boolean useNew, boolean everyLanguage) throws IOException {
        String name = useNew ? (everyLanguage ? "hymt3_all" : "hymt3") : "hymt15";
        File dir = useNew ? newDir(c) : oldDir(c), f = new File(dir, name + "_g" + GRAPHS + ".onnx");
        if (f.isFile() && f.length() > 0) return f;
        File tmp = new File(dir, f.getName() + ".tmp");
        try (InputStream in = c.getAssets().open("hy/" + name + ".onnx"); OutputStream out = Files.newOutputStream(tmp.toPath())) {
            byte[] b = new byte[1 << 16];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        for (int old = 1; old < GRAPHS; old++) new File(dir, name + "_g" + old + ".onnx").delete();
        return f;
    }

    public static File tokenizer(Context c, boolean useNew) {
        return new File(useNew ? newDir(c) : oldDir(c), "tokenizer.json");
    }
}
