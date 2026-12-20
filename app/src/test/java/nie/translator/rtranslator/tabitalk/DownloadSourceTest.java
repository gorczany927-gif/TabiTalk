package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DownloadSourceTest {
    private static final String GH = "https://github.com/x/y/releases/download/models-v1/a.onnx";
    private static final String HF = "https://huggingface.co/P/a/resolve/main/inference.onnx";
    private static final String MIRROR = "https://hf-mirror.com/P/a/resolve/main/inference.onnx";
    private static final String MS = "https://www.modelscope.cn/models/P/a/resolve/master/inference.onnx";

    @Test
    public void recognisesSources() {
        assertEquals("GitHub", ModelCatalog.sourceOf(GH));
        assertEquals("Hugging Face", ModelCatalog.sourceOf(HF));
        assertEquals("hf-mirror.com", ModelCatalog.sourceOf(MIRROR));
        assertEquals("ModelScope", ModelCatalog.sourceOf(MS));
    }

    @Test
    public void preferredSourceFirstOthersKeptAsFallback() {
        String[] urls = {GH, HF, MIRROR, MS};
        assertArrayEquals(urls, ModelCatalog.orderBySource(urls, "自动"));
        assertArrayEquals(new String[]{MS, GH, HF, MIRROR}, ModelCatalog.orderBySource(urls, "ModelScope"));
        assertArrayEquals(new String[]{MIRROR, GH, HF, MS}, ModelCatalog.orderBySource(urls, "hf-mirror.com"));
        // a file that only one source has is still downloaded from it
        assertArrayEquals(new String[]{GH}, ModelCatalog.orderBySource(new String[]{GH}, "ModelScope"));
    }

    @Test
    public void everyCatalogueFileHasAGithubCopy() {
        for (ModelCatalog.Model m : ModelCatalog.ALL) {
            for (ModelCatalog.Part p : m.parts) {
                assertEquals(p.fileName, "GitHub", ModelCatalog.sourceOf(p.urls[0]));
            }
        }
    }
}
