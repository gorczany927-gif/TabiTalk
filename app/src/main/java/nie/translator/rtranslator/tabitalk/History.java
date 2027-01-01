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
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 历史: the last 200 translations from every mode, kept only on this phone
 * (files/tabitalk/history.json). Newest first.
 */
public final class History {
    private static final String TAG = "TabiTalkHistory";
    static final int MAX = 200;
    private static List<Item> cache;

    public static final class Item {
        public final long time;
        public final String mode;
        public final String original;
        public final String translation;
        Item(long time, String mode, String original, String translation) {
            this.time = time; this.mode = mode; this.original = original; this.translation = translation;
        }
        boolean matches(String q) {
            return original.contains(q) || translation.contains(q) || mode.contains(q);
        }
    }

    private History() { }

    private static File file(Context c) {
        return new File(ModelCatalog.rootDir(c), "history.json");
    }

    public static synchronized List<Item> all(Context c) {
        if (cache == null) {
            cache = new ArrayList<>();
            File f = file(c);
            if (f.isFile()) {
                try {
                    String json = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                    JSONArray a = new JSONArray(json);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        cache.add(new Item(o.getLong("t"), o.optString("m"), o.optString("o"), o.optString("r")));
                    }
                } catch (Exception e) {
                    Log.e(TAG, "read", e);
                }
            }
        }
        return new ArrayList<>(cache);
    }

    public static synchronized List<Item> search(Context c, String query) {
        List<Item> out = new ArrayList<>();
        String q = query == null ? "" : query.trim();
        for (Item i : all(c)) if (q.isEmpty() || i.matches(q)) out.add(i);
        return out;
    }

    public static synchronized void add(Context c, String mode, String original, String translation) {
        if (original == null || original.trim().isEmpty()) return;
        all(c);
        cache.add(0, new Item(System.currentTimeMillis(), mode, original.trim(), translation == null ? "" : translation.trim()));
        while (cache.size() > MAX) cache.remove(cache.size() - 1);
        save(c);
    }

    public static synchronized void delete(Context c, Item item) {
        all(c);
        cache.remove(item);
        save(c);
    }

    public static synchronized void clear(Context c) {
        cache = new ArrayList<>();
        save(c);
        AppTranslator.forgetAll(c);
    }

    private static void save(Context c) {
        try {
            JSONArray a = new JSONArray();
            for (Item i : cache) {
                JSONObject o = new JSONObject();
                o.put("t", i.time); o.put("m", i.mode); o.put("o", i.original); o.put("r", i.translation);
                a.put(o);
            }
            File f = file(c);
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
            File tmp = new File(f.getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(f)) Log.e(TAG, "rename failed");
        } catch (Exception e) {
            Log.e(TAG, "save", e);
        }
    }
}
