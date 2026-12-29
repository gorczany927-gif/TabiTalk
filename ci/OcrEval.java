/*
 * TabiTalk OCR evaluation on the hard test set (ci/testset): runs the app's own OCR + layout code
 * (app/src/main/java/.../tabitalk/ocr) through ONNX Runtime on the desktop JVM.
 * For every image it checks against the .tsv next to it:
 *   item  — the text is read (≥ 80 % of its characters, in order) and stays in its OWN block
 *           (no other expected item merged into the same block, which garbles the translation);
 *   para  — the wrapped paragraph comes out as one block.
 * Writes an overlay PNG per image (boxes + block text) and a summary; exits 1 if a score is
 * below the minimum given on the command line.
 * Usage: java OcrEval <det.onnx> <rec.onnx> <dict.txt> <testset dir> <out dir> <minRead> <minSeparate>
 */
import nie.translator.rtranslator.tabitalk.ocr.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;

public class OcrEval {
    static String norm(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (Character.isWhitespace(c)) continue;
            if (c >= '！' && c <= '～') c = (char) (c - 0xFEE0);   // full-width ASCII → ASCII
            if (c == '・' || c == '･' || c == '.' || c == '…') continue;
            b.append(c);
        }
        return b.toString();
    }

    /** Length of the longest common subsequence of a in b, divided by a's length. */
    static double coverage(String a, String b) {
        if (a.isEmpty()) return 1;
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 1; i <= a.length(); i++)
            for (int j = 1; j <= b.length(); j++)
                dp[i][j] = a.charAt(i - 1) == b.charAt(j - 1) ? dp[i - 1][j - 1] + 1 : Math.max(dp[i - 1][j], dp[i][j - 1]);
        return (double) dp[a.length()][b.length()] / a.length();
    }

    public static void main(String[] args) throws Exception {
        String det = args[0], rec = args[1], dict = args[2];
        Path dir = Paths.get(args[3]), out = Paths.get(args[4]);
        double minRead = Double.parseDouble(args[5]), minSep = Double.parseDouble(args[6]);
        Files.createDirectories(out);
        Font cjk = null;
        for (String f : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
            if (f.contains("IPAGothic") || f.contains("Noto Sans CJK") || f.contains("WenQuanYi")) { cjk = new Font(f, Font.PLAIN, 18); break; }
        }
        int items = 0, read = 0, separate = 0, paras = 0, parasOk = 0;
        long strictLen = 0, strictEdits = 0; int strictExact = 0, strictN = 0;
        int numItems = 0, numKept = 0; StringBuilder numMisses = new StringBuilder();
        long totalMs = 0;
        StringBuilder report = new StringBuilder();
        List<Path> images = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.{jpg,png}")) { for (Path p : ds) images.add(p); }
        Collections.sort(images);
        int appMaxSide = Integer.getInteger("app.maxSide", 2400);   // PhotoTranslateActivity.MAX_SIDE
        try (OcrEngine e = new OcrEngine(det, rec, new FileInputStream(dict), 4)) {
            e.maxSideLen = Integer.getInteger("det.maxSide", e.maxSideLen);
            if (System.getProperty("det.thresh") != null) e.post.thresh = Float.parseFloat(System.getProperty("det.thresh"));
            if (System.getProperty("det.box") != null) e.post.boxThresh = Float.parseFloat(System.getProperty("det.box"));
            if (System.getProperty("det.unclip") != null) e.post.unclipRatio = Float.parseFloat(System.getProperty("det.unclip"));
            if (System.getProperty("ndl30") != null) {
                e.setParseq(new ParseqRecognizer(System.getProperty("ndl30"), System.getProperty("ndl50"),
                        new FileInputStream(System.getProperty("ndl.charset")), 4));
                if (System.getProperty("ndl.min") != null) e.parseqMinConfidence = Float.parseFloat(System.getProperty("ndl.min"));
                if (System.getProperty("ndl.below") != null) e.parseqBelow = Float.parseFloat(System.getProperty("ndl.below"));
                e.parseqOnAllLines = Boolean.getBoolean("ndl.all");
            }
            if (System.getProperty("rec2") != null) {
                e.setSecondRecognizer(System.getProperty("rec2"), new FileInputStream(System.getProperty("rec2.dict")), 4);
                if (System.getProperty("rec2.below") != null) e.secondOpinionBelow = Float.parseFloat(System.getProperty("rec2.below"));
                if (System.getProperty("rec2.margin") != null) e.secondOpinionMargin = Float.parseFloat(System.getProperty("rec2.margin"));
            }
            for (Path img : images) {
                String base = img.getFileName().toString().replaceAll("\\.(jpg|png)$", "");
                List<String[]> truth = new ArrayList<>();
                for (String l : Files.readAllLines(dir.resolve(base + ".tsv"), StandardCharsets.UTF_8)) {
                    String[] p = l.split("\t", 2);
                    if (p.length == 2) truth.add(p);
                }
                BufferedImage bi = ImageIO.read(img.toFile());
                int side = Math.max(bi.getWidth(), bi.getHeight());
                if (side > appMaxSide) {   // the app loads photos at most this big
                    double r = (double) appMaxSide / side;
                    int w = (int) Math.round(bi.getWidth() * r), h = (int) Math.round(bi.getHeight() * r);
                    BufferedImage sm = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                    java.awt.Graphics2D g2 = sm.createGraphics();
                    g2.drawImage(bi.getScaledInstance(w, h, java.awt.Image.SCALE_AREA_AVERAGING), 0, 0, null);
                    g2.dispose();
                    bi = sm;
                }
                int[] px = bi.getRGB(0, 0, bi.getWidth(), bi.getHeight(), null, 0, bi.getWidth());
                long t0 = System.currentTimeMillis();
                List<OcrEngine.Line> lines = e.runPhoto(new RgbImage(bi.getWidth(), bi.getHeight(), px), null);
                List<OcrLayout.Block> blocks = OcrLayout.group(lines);
                long ms = System.currentTimeMillis() - t0;
                totalMs += ms;
                List<String> bt = new ArrayList<>();
                for (OcrLayout.Block b : blocks) bt.add(norm(b.text()));
                List<String> itemTexts = new ArrayList<>();
                for (String[] t : truth) if (t[0].equals("item")) itemTexts.add(norm(t[1]));
                int iRead = 0, iSep = 0, iN = 0;
                StringBuilder misses = new StringBuilder();
                for (String[] t : truth) {
                    String want = norm(t[1]);
                    int best = -1; double bestCov = 0;
                    for (int k = 0; k < bt.size(); k++) {
                        double c = coverage(want, bt.get(k));
                        if (c > bestCov) { bestCov = c; best = k; }
                    }
                    // strict: code points, only whitespace removed; the block that covers it best
                    String wantRaw = t[1].replaceAll("[\\s、]", "");
                    String gotRaw = best >= 0 ? blocks.get(best).text().replaceAll("[\\s、]", "") : "";
                    strictLen += wantRaw.codePointCount(0, wantRaw.length());
                    strictEdits += editDistance(wantRaw, gotRaw);
                    if (wantRaw.equals(gotRaw)) strictExact++;
                    // critical facts: every number of the line (times, prices, platforms, doses) read exactly
                    String wantNums = numbers(norm(t[1]));
                    if (!wantNums.isEmpty()) {
                        numItems++;
                        String gotNums = best >= 0 ? numbers(norm(blocks.get(best).text())) : "";
                        if (gotNums.contains(wantNums)) numKept++; else numMisses.append(' ').append(base).append(':').append(wantNums).append('≠').append(gotNums);
                    }
                    strictN++;
                    if (t[0].equals("para")) {
                        paras++;
                        boolean ok = best >= 0 && bestCov >= 0.85 && bt.get(best).length() <= want.length() * 1.2;
                        if (ok) parasOk++; else {
                            misses.append(" [段落没合成一段]");
                            if (System.getProperty("dumpBoxes") != null) for (OcrLayout.Block bb : blocks) for (OcrEngine.Line ll : bb.lines)
                                System.out.printf("    box %s x%.0f-%.0f y%.0f-%.0f h%.0f%n", ll.text, ll.box.minX(), ll.box.maxX(), ll.box.minY(), ll.box.maxY(), ll.box.height());
                        }
                        continue;
                    }
                    iN++; items++;
                    if (bestCov >= 0.8) {
                        iRead++; read++;
                        boolean alone = true;
                        for (String other : itemTexts) {
                            if (other.equals(want) || other.length() < 2) continue;
                            if (bt.get(best).contains(other) && !want.contains(other)) { alone = false; break; }
                        }
                        if (alone) { iSep++; separate++; } else misses.append(" [和别的条目合并:").append(t[1]).append("→").append(bt.get(best)).append("]");
                    } else {
                        misses.append(" [没读对:").append(t[1]).append(best >= 0 ? "≈" + bt.get(best) : "").append("]");
                    }
                }
                String line = String.format(Locale.ROOT, "%-28s read %2d/%-2d own-block %2d/%-2d %5d ms%s", base, iRead, iN, iSep, iN, ms, misses);
                System.out.println(line);
                report.append(line).append('\n');
                // overlay
                Graphics2D g = bi.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setStroke(new BasicStroke(3));
                if (cjk != null) g.setFont(cjk);
                Color[] cs = {Color.RED, Color.BLUE, new Color(0, 140, 0), Color.MAGENTA, new Color(200, 120, 0)};
                for (int k = 0; k < blocks.size(); k++) {
                    Quad q = blocks.get(k).bounds();
                    g.setColor(cs[k % cs.length]);
                    g.drawRect((int) q.minX(), (int) q.minY(), (int) (q.maxX() - q.minX()), (int) (q.maxY() - q.minY()));
                    g.drawString(k + ":" + blocks.get(k).text(), (int) q.minX(), (int) Math.max(14, q.minY() - 4));
                }
                g.dispose();
                ImageIO.write(bi, "png", out.resolve(base + "_overlay.png").toFile());
            }
        }
        System.out.printf(Locale.ROOT, "STRICT code-point CER %.1f%% (%d edits / %d chars), exact %d/%d%n",
                100.0 * strictEdits / Math.max(1, strictLen), strictEdits, strictLen, strictExact, strictN);
        report.append(String.format(Locale.ROOT, "STRICT code-point CER %.1f%%, exact %d/%d%n", 100.0 * strictEdits / Math.max(1, strictLen), strictExact, strictN));
        String numLine = String.format(Locale.ROOT, "NUMBERS kept %d/%d%s", numKept, numItems, numMisses);
        System.out.println(numLine);
        report.append(numLine).append('\n');
        double rr = items == 0 ? 1 : (double) read / items, sr = read == 0 ? 1 : (double) separate / read;
        String sum = String.format(Locale.ROOT, "TOTAL read %d/%d (%.0f%%), own block %d/%d (%.0f%%), paragraphs %d/%d, %d ms for %d images",
                read, items, rr * 100, separate, read, sr * 100, parasOk, paras, totalMs, images.size());
        System.out.println(sum);
        report.append(sum).append('\n');
        Files.write(out.resolve("summary.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
        if (Boolean.getBoolean("numbers.all") && numKept < numItems) {
            System.out.println("FAILED: a number was misread");
            System.exit(1);
        }
        if (rr < minRead || sr < minSep || parasOk < paras) {
            System.out.println("FAILED: below minimum (read " + minRead + ", own block " + minSep + ", all paragraphs)");
            System.exit(1);
        }
    }

    /** The numbers of a line, in order: "14:33 22番線" → "14:33 22". */
    static String numbers(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+(?:[.,:]\\d+)*").matcher(s);
        StringBuilder b = new StringBuilder();
        while (m.find()) { if (b.length() > 0) b.append(' '); b.append(m.group()); }
        return b.toString();
    }

    /** Levenshtein distance over code points. */
    static int editDistance(String a, String b) {
        int[] x = a.codePoints().toArray(), y = b.codePoints().toArray();
        int[] prev = new int[y.length + 1], cur = new int[y.length + 1];
        for (int j = 0; j <= y.length; j++) prev[j] = j;
        for (int i = 1; i <= x.length; i++) {
            cur[0] = i;
            for (int j = 1; j <= y.length; j++)
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + (x[i - 1] == y[j - 1] ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[y.length];
    }
}
