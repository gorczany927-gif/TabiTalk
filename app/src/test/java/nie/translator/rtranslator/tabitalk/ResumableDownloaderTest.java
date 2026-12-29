package nie.translator.rtranslator.tabitalk;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ResumableDownloaderTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private byte[] payload;
    private String sha;
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger rangeRequests = new AtomicInteger();
    private volatile int dropFirstNRequestsAfterBytes = 0;   // simulate an unstable connection

    /** Tiny HTTP/1.0 server on a plain ServerSocket (com.sun.net.httpserver is not on Android's test classpath). */
    private ServerSocket server;
    private Thread serverThread;

    @Before
    public void setUp() throws Exception {
        payload = new byte[1_000_000];
        new Random(42).nextBytes(payload);
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(payload)) sb.append(String.format("%02x", b));
        sha = sb.toString();
        server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        serverThread = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                    handle(socket);
                } catch (IOException ignored) {
                }
            }
        });
        serverThread.setDaemon(true);
        serverThread.start();
    }

    private void handle(Socket socket) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
        String requestLine = in.readLine();
        if (requestLine == null) return;
        String path = requestLine.split(" ")[1];
        String range = null;
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) {
            if (line.toLowerCase(java.util.Locale.ROOT).startsWith("range:")) range = line.substring(6).trim();
        }
        OutputStream os = socket.getOutputStream();
        if (!path.equals("/model.bin")) {
            os.write("HTTP/1.0 404 Not Found\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            return;
        }
        int n = requests.incrementAndGet();
        int start = 0;
        String head;
        if (range != null && range.startsWith("bytes=")) {
            rangeRequests.incrementAndGet();
            start = Integer.parseInt(range.substring(6, range.indexOf('-')));
            head = "HTTP/1.0 206 Partial Content\r\nContent-Range: bytes " + start + "-" + (payload.length - 1) + "/" + payload.length
                    + "\r\nContent-Length: " + (payload.length - start) + "\r\n\r\n";
        } else {
            head = "HTTP/1.0 200 OK\r\nContent-Length: " + payload.length + "\r\n\r\n";
        }
        os.write(head.getBytes(StandardCharsets.ISO_8859_1));
        int end = payload.length;
        if (n <= dropFirstNRequestsAfterBytes) end = Math.min(payload.length, start + 300_000);
        os.write(payload, start, end - start);
        os.flush();
        // returning closes the socket: when end < length the client sees a dropped connection
    }

    @After
    public void tearDown() throws IOException {
        server.close();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getLocalPort() + path;
    }

    private ResumableDownloader fastDownloader() {
        ResumableDownloader d = new ResumableDownloader();
        d.baseBackoffMs = 1;
        d.maxBackoffMs = 5;
        d.readTimeoutMs = 2_000;
        return d;
    }

    private static class CountingListener implements ResumableDownloader.Listener {
        int retries;
        long lastDone;
        @Override public void onProgress(long done, long total) { lastDone = done; }
        @Override public void onRetry(int attempt, int max, String reason) { retries++; }
        @Override public boolean isCancelled() { return false; }
    }

    @Test
    public void resumesAfterDroppedConnectionsAndVerifies() throws Exception {
        dropFirstNRequestsAfterBytes = 2;
        File target = new File(tmp.getRoot(), "m/model.bin");
        CountingListener l = new CountingListener();
        fastDownloader().download(new String[]{url("/model.bin")}, target, payload.length, sha, l);
        assertArrayEquals(payload, Files.readAllBytes(target.toPath()));
        assertTrue("should have resumed with Range", rangeRequests.get() >= 1);
        assertTrue(l.retries >= 2);
        assertFalse(ResumableDownloader.partFile(target).exists());
    }

    @Test
    public void fallsBackToTheNextSource() throws Exception {
        File target = new File(tmp.getRoot(), "model.bin");
        CountingListener l = new CountingListener();
        fastDownloader().download(new String[]{url("/missing"), url("/model.bin")}, target, payload.length, sha, l);
        assertArrayEquals(payload, Files.readAllBytes(target.toPath()));
        assertEquals(1, l.retries);
    }

    @Test
    public void rejectsWrongChecksum() throws Exception {
        File target = new File(tmp.getRoot(), "model.bin");
        try {
            fastDownloader().download(new String[]{url("/model.bin")}, target, payload.length,
                    "0000000000000000000000000000000000000000000000000000000000000000", new CountingListener());
            fail("expected a verification error");
        } catch (ResumableDownloader.VerificationException expected) {
            assertFalse(target.exists());
        }
    }

    @Test
    public void cancellingKeepsThePartialFile() throws Exception {
        dropFirstNRequestsAfterBytes = 1;
        File target = new File(tmp.getRoot(), "model.bin");
        ResumableDownloader.Listener cancelAfterFirstRetry = new CountingListener() {
            boolean cancel;
            @Override public void onRetry(int attempt, int max, String reason) { cancel = true; }
            @Override public boolean isCancelled() { return cancel; }
        };
        try {
            fastDownloader().download(new String[]{url("/model.bin")}, target, payload.length, sha, cancelAfterFirstRetry);
            fail("expected cancellation");
        } catch (ResumableDownloader.CancelledException expected) {
            assertEquals(300_000, ResumableDownloader.partFile(target).length());
        }
        // a later call continues from the partial file
        fastDownloader().download(new String[]{url("/model.bin")}, target, payload.length, sha, new CountingListener());
        assertArrayEquals(payload, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void backoffGrowsAndIsCapped() {
        ResumableDownloader d = new ResumableDownloader();
        assertEquals(2_000, d.backoffMs(1));
        assertEquals(4_000, d.backoffMs(2));
        assertEquals(30_000, d.backoffMs(10));
    }

    /** The two big models of the first start: size only roughly known, no checksum, one attempt per call. */
    @Test
    public void unknownSizeContinuesWhereItStoppedOnTheNextCall() throws Exception {
        dropFirstNRequestsAfterBytes = 2;
        File target = new File(tmp.getRoot(), "zip/HY.zip");
        ResumableDownloader d = fastDownloader();
        d.setMaxAttempts(1);
        long[] kept = new long[2];
        for (int i = 0; i < 2; i++) {
            try {
                d.download(new String[]{url("/model.bin")}, target, 0, null, new CountingListener());
                org.junit.Assert.fail("a cut transfer must not count as finished");
            } catch (IOException expected) { }
            kept[i] = ResumableDownloader.partFile(target).length();
            assertFalse(target.exists());
        }
        assertEquals(300_000, kept[0]);
        assertEquals(600_000, kept[1]);
        d.download(new String[]{url("/model.bin")}, target, 0, null, new CountingListener());
        assertEquals(sha, ResumableDownloader.sha256(target));
        assertEquals(2, rangeRequests.get());
    }
}
