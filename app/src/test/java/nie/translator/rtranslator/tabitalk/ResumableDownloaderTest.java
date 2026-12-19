package nie.translator.rtranslator.tabitalk;

import com.sun.net.httpserver.HttpServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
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

    private HttpServer server;
    private byte[] payload;
    private String sha;
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger rangeRequests = new AtomicInteger();
    private volatile int dropFirstNRequestsAfterBytes = 0;   // simulate an unstable connection

    @Before
    public void setUp() throws Exception {
        payload = new byte[1_000_000];
        new Random(42).nextBytes(payload);
        StringBuilder sb = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(payload)) sb.append(String.format("%02x", b));
        sha = sb.toString();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/model.bin", exchange -> {
            int n = requests.incrementAndGet();
            String range = exchange.getRequestHeaders().getFirst("Range");
            int start = 0;
            if (range != null && range.startsWith("bytes=")) {
                rangeRequests.incrementAndGet();
                start = Integer.parseInt(range.substring(6, range.indexOf('-')));
                exchange.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + (payload.length - 1) + "/" + payload.length);
                exchange.sendResponseHeaders(206, payload.length - start);
            } else {
                exchange.sendResponseHeaders(200, payload.length);
            }
            OutputStream os = exchange.getResponseBody();
            int end = payload.length;
            if (n <= dropFirstNRequestsAfterBytes) end = Math.min(payload.length, start + 300_000);
            os.write(payload, start, end - start);
            os.flush();
            if (end < payload.length) {
                exchange.close();   // connection dropped mid-transfer
                return;
            }
            os.close();
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
    }

    @After
    public void tearDown() {
        server.stop(0);
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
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
}
