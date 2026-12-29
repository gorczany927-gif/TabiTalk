import nie.translator.rtranslator.tabitalk.*;
import nie.translator.rtranslator.tabitalk.ocr.*;
import nie.translator.rtranslator.voice_translation.neural_networks.translation.TravelGlossary;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * What 拍照翻译 makes of real photographs: the app's own reading, grouping and "too blurry" rule, on the desktop.
 * usage: java RealPhotoEval <models dir> <assets dir> <photo dir> <out.tsv>
 * One output line per block: photo, confidence, x0,y0,x1,y1, how it would be labelled (NONE|DICT|BLUR|MODEL), text, label or prompt.
 */
public class RealPhotoEval {
    public static void main(String[] a) throws Exception {
        String m = a[0] + "/", as = a[1] + "/";
        MenuDictionary menu = new MenuDictionary(new FileInputStream(as + "menu/ja_zh.tsv"));
        PhraseTable phrases = new PhraseTable(new FileInputStream(as + "menu/phrases_ja_zh.tsv"));
        TravelGlossary.extraJaZh = menu::entriesIn;
        List<Path> imgs = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Paths.get(a[2]), "*.jpg")) { for (Path p : ds) imgs.add(p); }
        Collections.sort(imgs);
        try (OcrEngine e = new OcrEngine(m + "PP-OCRv5_mobile_det.onnx", m + "PP-OCRv5_mobile_rec.onnx", new FileInputStream(as + "ocr/ppocrv5_dict.txt"), Integer.getInteger("thr", 4));
             PrintStream out = new PrintStream(new FileOutputStream(a[3]), true, "UTF-8")) {
            e.maxSideLen = Integer.getInteger("det", 2400);
            if (System.getProperty("box") != null) e.post.boxThresh = Float.parseFloat(System.getProperty("box"));
            if (System.getProperty("th") != null) e.post.thresh = Float.parseFloat(System.getProperty("th"));
            if (System.getProperty("clip") != null) e.post.unclipRatio = Float.parseFloat(System.getProperty("clip"));
            e.enlargeTo = Integer.getInteger("en", 1800);
            e.smallPrint = Double.parseDouble(System.getProperty("small", "32"));
            if (System.getProperty("thick") != null) { for (Path p : imgs) { BufferedImage b = ImageIO.read(p.toFile()); System.out.println(p.getFileName() + " " + Math.round(OcrEngine.thickness(e.detect(new RgbImage(b.getWidth(), b.getHeight(), b.getRGB(0, 0, b.getWidth(), b.getHeight(), null, 0, b.getWidth()))))));} return; }
            e.vote = !"0".equals(System.getProperty("vote"));
            e.voteBelow = Float.parseFloat(System.getProperty("vb", "0.995"));
            e.secondOpinionBelow = Float.parseFloat(System.getProperty("second", "0.85"));
            e.parseqBelow = Float.parseFloat(System.getProperty("pq", "0.85"));
            e.setSecondRecognizer(m + "PP-OCRv6_medium_rec.onnx", new FileInputStream(as + "ocr/ppocrv6_small_dict.txt"), Integer.getInteger("thr", 4));
            e.setParseq(new ParseqRecognizer(m + "parseq-ndl-24x256-30-tiny-499epoch-261124.onnx", m + "parseq-ndl-24x384-50-tiny-278epoch-261124.onnx",
                    new FileInputStream(as + "ocr/ndlmoji_charset.txt"), Integer.getInteger("thr", 4)));
            e.parseqOnAllLines = true;
            for (Path p : imgs) {
                String base = p.getFileName().toString().replace(".jpg", "");
                BufferedImage bi = ImageIO.read(p.toFile());
                int side = Math.max(bi.getWidth(), bi.getHeight());
                if (side > 2400) {
                    double r = 2400.0 / side;
                    int w = (int) (bi.getWidth() * r), h = (int) (bi.getHeight() * r);
                    BufferedImage s = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                    s.createGraphics().drawImage(bi.getScaledInstance(w, h, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null);
                    bi = s;
                }
                int up = Integer.getInteger("up", 0);                    // what if small photos were enlarged first
                if (Math.max(bi.getWidth(), bi.getHeight()) < up) {
                    double r = (double) up / Math.max(bi.getWidth(), bi.getHeight());
                    BufferedImage s = new BufferedImage((int) (bi.getWidth() * r), (int) (bi.getHeight() * r), BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics2D g = s.createGraphics();
                    g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                    g.drawImage(bi, 0, 0, s.getWidth(), s.getHeight(), null);
                    bi = s;
                }
                int[] px = bi.getRGB(0, 0, bi.getWidth(), bi.getHeight(), null, 0, bi.getWidth());
                long t0 = System.currentTimeMillis();
                List<OcrLayout.Block> blocks = OcrLayout.group(e.runPhoto(new RgbImage(bi.getWidth(), bi.getHeight(), px), null));
                System.out.println(base + " " + blocks.size() + " blocks " + (System.currentTimeMillis() - t0) + " ms");
                for (OcrLayout.Block b : blocks) {
                    String t = MenuDictionary.fixReading(b.text()), kind, label;
                    MenuDictionary.Hit h;
                    if (!b.needsTranslation()) { kind = "NONE"; label = t; }
                    else if (b.minConfidence() < 0.72f) {
                        h = menu.lookup(t, true);
                        kind = h == null ? "BLUR" : "DICT"; label = h == null ? "看不清" : h.chinese;
                    } else if ((h = menu.lookup(t, false)) != null) { kind = "DICT"; label = h.chinese; }
                    else {
                        String core = MenuDictionary.split(t).core, fixed = phrases.lookup(core);
                        kind = fixed != null ? "DICT" : "MODEL";
                        label = fixed != null ? fixed : TravelGlossary.buildHyUserPrompt(core, "ja", "zh", "中文", "Chinese");
                    }
                    Quad q = b.bounds();
                    out.printf(Locale.ROOT, "%s\t%.2f\t%d,%d,%d,%d\t%s\t%s\t%s%n", base, b.minConfidence(), (int) q.minX(), (int) q.minY(), (int) q.maxX(), (int) q.maxY(),
                            kind, t.replace("\n", " "), label.replace("\n", "\\n"));
                }
            }
        }
    }
}
