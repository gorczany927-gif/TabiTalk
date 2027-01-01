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

import androidx.annotation.Nullable;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Translations of single texts, kept on this phone so that the same menu or sign is there at once the next time, also after the app
 * was closed. One file, one line each; a new version of the app starts an empty one, because it may translate better. Plain Java.
 */
public final class TranslationStore implements Interpreter.Store {
    static final int MOST = 2000;
    /** Longer texts are not met twice. */
    static final int LONGEST = 200;
    private final File file;
    private final String version;
    private Map<String, String> all;
    private int lines;

    public TranslationStore(File file, String version) { this.file = file; this.version = version; }

    private static String line(String key, String value) { return escape(key) + "\t" + escape(value); }
    private static String escape(String s) { return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t").replace("\r", " "); }
    private static String unescape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\' || i + 1 == s.length()) { b.append(c); continue; }
            char n = s.charAt(++i);
            b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
        }
        return b.toString();
    }

    private void load() {
        if (all != null) return;
        all = new LinkedHashMap<String, String>(256, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > MOST; }
        };
        if (!file.isFile()) return;
        try {
            java.util.List<String> rows = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            if (rows.isEmpty() || !rows.get(0).equals("#" + version)) { delete(file); return; }
            for (String r : rows.subList(1, rows.size())) {
                int tab = r.indexOf('\t');
                if (tab > 0) all.put(unescape(r.substring(0, tab)), unescape(r.substring(tab + 1)));
            }
            lines = rows.size();
        } catch (IOException | RuntimeException e) {          // half a line after a power cut: start again
            all.clear();
            delete(file);
        }
    }

    @Override @Nullable public synchronized String get(String key) { load(); return all.get(key); }

    @Override
    public synchronized void put(String key, String value) {
        load();
        if (key.length() > LONGEST || value.equals(all.put(key, value))) return;
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
            if (!file.isFile() || lines > 2 * MOST) {          // the same text again and again: write it anew
                File tmp = new File(file.getPath() + ".tmp");
                try (BufferedWriter w = Files.newBufferedWriter(tmp.toPath(), StandardCharsets.UTF_8)) {
                    w.write("#" + version + "\n");
                    for (Map.Entry<String, String> e : all.entrySet()) w.write(line(e.getKey(), e.getValue()) + "\n");
                }
                Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                lines = all.size() + 1;
            } else {
                Files.write(file.toPath(), (line(key, value) + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
                lines++;
            }
        } catch (IOException ignored) { }                      // no room: it is only a convenience
    }

    public synchronized int size() { load(); return all.size(); }

    public synchronized void clear() { all = null; lines = 0; delete(file); }

    static void delete(File f) { try { Files.deleteIfExists(f.toPath()); } catch (IOException ignored) { } }
}
