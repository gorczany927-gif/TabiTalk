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

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * TabiTalk: installs a downloaded, already-verified model archive (.tar.bz2) into its folder.
 * Extracts into a temporary folder first and swaps it in at the end, so an interrupted
 * installation never leaves a half-installed model behind. Pure Java, unit-tested.
 */
public final class ModelInstaller {
    private ModelInstaller() {}

    /** Extracts the files of {@code archive} that are under {@code prefix} into {@code targetDir} (prefix stripped). */
    public static void installTarBz2(File archive, String prefix, File targetDir, String[] requiredFiles) throws IOException {
        File parent = targetDir.getParentFile();
        File tmp = new File(parent, targetDir.getName() + ".installing");
        deleteRecursively(tmp);
        if (!tmp.mkdirs()) throw new IOException("cannot create " + tmp);
        String tmpCanonical = tmp.getCanonicalPath() + File.separator;
        try {
            extract(archive, prefix, tmp, tmpCanonical);
        } catch (IOException | RuntimeException e) {
            deleteRecursively(tmp);   // e.g. storage full: don't leave half an install behind
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        }
        finishInstall(tmp, targetDir, requiredFiles);
    }

    private static void extract(File archive, String prefix, File tmp, String tmpCanonical) throws IOException {
        try (InputStream fin = new BufferedInputStream(new FileInputStream(archive), 256 * 1024);
             BZip2CompressorInputStream bz = new BZip2CompressorInputStream(fin);
             TarArchiveInputStream tar = new TarArchiveInputStream(bz)) {
            TarArchiveEntry entry;
            byte[] buf = new byte[256 * 1024];
            while ((entry = tar.getNextEntry()) != null) {
                if (!entry.isFile()) continue;
                String name = entry.getName();
                if (name.startsWith("./")) name = name.substring(2);
                if (!name.startsWith(prefix)) continue;
                String relative = name.substring(prefix.length());
                if (relative.isEmpty()) continue;
                File out = new File(tmp, relative);
                if (!out.getCanonicalPath().startsWith(tmpCanonical)) {
                    throw new IOException("unsafe path in archive: " + name);
                }
                File dir = out.getParentFile();
                if (dir != null && !dir.exists() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                try (OutputStream os = new FileOutputStream(out)) {
                    int n;
                    while ((n = tar.read(buf)) != -1) os.write(buf, 0, n);
                }
            }
        }
    }

    private static void finishInstall(File tmp, File targetDir, String[] requiredFiles) throws IOException {
        for (String required : requiredFiles) {
            File f = new File(tmp, required);
            if (!f.isFile() || f.length() == 0) {
                deleteRecursively(tmp);
                throw new IOException("archive is missing " + required);
            }
        }
        deleteRecursively(targetDir);
        if (!tmp.renameTo(targetDir)) throw new IOException("cannot move " + tmp + " to " + targetDir);
    }

    /** True when the error means the phone's storage is full. */
    public static boolean isNoSpace(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String m = t.getMessage();
            if (m != null && (m.contains("ENOSPC") || m.toLowerCase(java.util.Locale.ROOT).contains("no space"))) return true;
        }
        return false;
    }

    public static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) for (File c : children) deleteRecursively(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    public static long folderSize(File file) {
        if (file == null || !file.exists()) return 0;
        if (file.isFile()) return file.length();
        long size = 0;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) size += folderSize(child);
        return size;
    }
}
