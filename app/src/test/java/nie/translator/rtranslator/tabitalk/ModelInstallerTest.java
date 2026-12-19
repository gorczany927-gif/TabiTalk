package nie.translator.rtranslator.tabitalk;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ModelInstallerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private File makeArchive(String[][] entries) throws IOException {
        File f = tmp.newFile("m.tar.bz2");
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(new BZip2CompressorOutputStream(new FileOutputStream(f)))) {
            for (String[] e : entries) {
                byte[] data = e[1].getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry entry = new TarArchiveEntry(e[0]);
                entry.setSize(data.length);
                tar.putArchiveEntry(entry);
                tar.write(data);
                tar.closeArchiveEntry();
            }
        }
        return f;
    }

    @Test
    public void extractsFilesUnderThePrefix() throws Exception {
        File archive = makeArchive(new String[][]{
                {"model-v1/a.onnx", "AAA"}, {"model-v1/sub/b.bin", "BB"}, {"model-v1/README.md", "readme"}, {"other/c.txt", "x"}});
        File target = new File(tmp.getRoot(), "models/m1");
        ModelInstaller.installTarBz2(archive, "model-v1/", target, new String[]{"a.onnx", "sub/b.bin"});
        assertEquals("AAA", new String(Files.readAllBytes(new File(target, "a.onnx").toPath()), StandardCharsets.UTF_8));
        assertTrue(new File(target, "sub/b.bin").isFile());
        assertFalse(new File(target, "c.txt").exists());
        assertFalse(new File(tmp.getRoot(), "models/m1.installing").exists());
    }

    @Test
    public void refusesIncompleteArchivesAndKeepsOldInstall() throws Exception {
        File target = new File(tmp.getRoot(), "models/m1");
        assertTrue(target.mkdirs());
        Files.write(new File(target, "a.onnx").toPath(), "OLD".getBytes(StandardCharsets.UTF_8));
        File archive = makeArchive(new String[][]{{"model-v1/a.onnx", "NEW"}});
        try {
            ModelInstaller.installTarBz2(archive, "model-v1/", target, new String[]{"a.onnx", "missing.bin"});
            fail("expected failure");
        } catch (IOException expected) {
            assertEquals("OLD", new String(Files.readAllBytes(new File(target, "a.onnx").toPath()), StandardCharsets.UTF_8));
        }
    }

    @Test
    public void rejectsPathTraversal() throws Exception {
        File archive = makeArchive(new String[][]{{"model-v1/../../evil.txt", "x"}});
        try {
            ModelInstaller.installTarBz2(archive, "model-v1/", new File(tmp.getRoot(), "models/m1"), new String[0]);
            fail("expected failure");
        } catch (IOException expected) {
            assertFalse(new File(tmp.getRoot(), "evil.txt").exists());
        }
    }
}
