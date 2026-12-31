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
    private static final int GRAPHS = 1;
    static final String OLD_DIR = "Translation/HY-MT";
    private static final String PREFS = "tabitalk_hymodel", KEY_OLD = "use_old";

    private HyModel() { }

    public static File newDir(Context c) { return ModelCatalog.installDir(c, ModelCatalog.HYMT3); }
    public static File oldDir(Context c) { return new File(c.getFilesDir(), OLD_DIR); }

    public static boolean hasNew(Context c) { return ModelCatalog.isInstalled(c, ModelCatalog.HYMT3); }

    public static boolean hasOld(Context c) {
        return new File(oldDir(c), "model_int8_final.onnx").isFile() && new File(oldDir(c), "tokenizer.json").isFile();
    }

    /** True when the newer model is there and the owner did not go back to the old one. */
    public static boolean usesNew(Context c) {
        return hasNew(c) && !(hasOld(c) && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OLD, false));
    }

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
        return f;
    }

    public static File tokenizer(Context c, boolean useNew) {
        return new File(useNew ? newDir(c) : oldDir(c), "tokenizer.json");
    }
}
