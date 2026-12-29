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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * TabiTalk: a small download helper made for slow, unstable connections (e.g. through a VPN):
 * resumes with HTTP Range after every interruption, retries by itself with a growing pause,
 * tries the next source when one keeps failing, and only accepts the file if its size and
 * SHA-256 match. Pure Java (no Android classes), unit-tested on the JVM.
 */
public final class ResumableDownloader {

    public interface Listener {
        /** Called often while bytes arrive. */
        void onProgress(long downloadedBytes, long totalBytes);

        /** Called before an automatic retry; attempt starts at 1. */
        void onRetry(int attempt, int maxAttempts, String reason);

        /** Polled; return true to stop as soon as possible (the partial file is kept for resuming). */
        boolean isCancelled();
    }

    public static class CancelledException extends IOException {
        public CancelledException() { super("cancelled"); }
    }

    public static class VerificationException extends IOException {
        public VerificationException(String message) { super(message); }
    }

    int maxAttempts = 12;
    int connectTimeoutMs = 20_000;
    int readTimeoutMs = 30_000;
    long maxBackoffMs = 30_000;
    long baseBackoffMs = 2_000;

    public void setMaxAttempts(int n) { maxAttempts = n; }

    /** Partial download file used for resuming. */
    public static File partFile(File target) {
        return new File(target.getPath() + ".part");
    }

    /**
     * Downloads to {@code target}. Throws if all attempts fail, if cancelled, or if the file does not verify.
     * A partial file is kept between calls, so calling again continues where it stopped.
     */
    public void download(String[] urls, File target, long expectedSize, String expectedSha256, Listener listener) throws IOException {
        File part = partFile(target);
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("cannot create " + parent);
        }
        IOException last = null;
        int attempt = 0;
        boolean verifiedOnceFailed = false;
        while (attempt < maxAttempts) {
            String url = urls[attempt % urls.length];
            try {
                if (part.length() < expectedSize || expectedSize <= 0) {
                    fetch(url, part, expectedSize, listener);
                }
                verify(part, expectedSize, expectedSha256);
                if (target.exists() && !target.delete()) throw new IOException("cannot replace " + target);
                if (!part.renameTo(target)) throw new IOException("cannot rename " + part);
                return;
            } catch (CancelledException e) {
                throw e;
            } catch (VerificationException e) {
                // corrupted data: start over once from zero, then give up
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                if (verifiedOnceFailed) throw e;
                verifiedOnceFailed = true;
                last = e;
            } catch (IOException e) {
                last = e;
            }
            attempt++;
            if (attempt >= maxAttempts) break;
            listener.onRetry(attempt, maxAttempts, last.getMessage());
            sleep(backoffMs(attempt), listener);
        }
        throw last != null ? last : new IOException("download failed");
    }

    long backoffMs(int attempt) {
        long ms = baseBackoffMs * (1L << Math.min(attempt - 1, 4));
        return Math.min(ms, maxBackoffMs);
    }

    private void sleep(long ms, Listener listener) throws IOException {
        long end = System.currentTimeMillis() + ms;
        try {
            while (System.currentTimeMillis() < end) {
                if (listener.isCancelled()) throw new CancelledException();
                Thread.sleep(Math.min(200, Math.max(1, end - System.currentTimeMillis())));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }

    private void fetch(String url, File part, long expectedSize, Listener listener) throws IOException {
        long have = part.exists() ? part.length() : 0;
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(connectTimeoutMs);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestProperty("User-Agent", "TabiTalk");
        c.setRequestProperty("Accept-Encoding", "identity");
        if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
        try {
            int code = c.getResponseCode();
            boolean append;
            if (code == HttpURLConnection.HTTP_PARTIAL && have > 0) {
                append = true;
            } else if (code == HttpURLConnection.HTTP_OK) {
                append = false;  // server ignored the range: start over
                have = 0;
            } else if (code == 416 && have > 0) {
                return;  // range not satisfiable: we probably have the whole file already, verify decides
            } else {
                throw new IOException("HTTP " + code);
            }
            long total = expectedSize > 0 ? expectedSize : have + Math.max(0, c.getContentLengthLong());
            listener.onProgress(have, total);
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part, append)) {
                byte[] buf = new byte[64 * 1024];
                long done = have;
                long lastReport = 0;
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (listener.isCancelled()) throw new CancelledException();
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastReport > 200) {
                        listener.onProgress(done, total);
                        lastReport = now;
                    }
                }
                out.flush();
                listener.onProgress(done, total);
                // size not known beforehand: the server's own word on the length decides whether all of it is here
                if (c.getContentLengthLong() >= 0 && done < have + c.getContentLengthLong()) throw new IOException("incomplete: " + done + " of " + (have + c.getContentLengthLong()));
            }
        } finally {
            c.disconnect();
        }
    }

    static void verify(File file, long expectedSize, String expectedSha256) throws IOException {
        if (expectedSize > 0 && file.length() != expectedSize) {
            if (file.length() > expectedSize) throw new VerificationException("size " + file.length() + " > " + expectedSize);
            throw new IOException("incomplete: " + file.length() + " of " + expectedSize);
        }
        if (expectedSha256 != null && !expectedSha256.isEmpty()) {
            String actual = sha256(file);
            if (!actual.equalsIgnoreCase(expectedSha256)) {
                throw new VerificationException("checksum mismatch");
            }
        }
    }

    public static String sha256(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
