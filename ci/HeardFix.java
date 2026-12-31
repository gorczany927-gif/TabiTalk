package nie.translator.rtranslator.tabitalk;
import java.io.*;
import java.nio.charset.StandardCharsets;
/** Chinese lines from stdin through HeardChinese, as 对话 does with what it heard. usage: HeardFix <assets> [changes]  (changes: only the lines that change) */
public class HeardFix {
    public static void main(String[] a) throws Exception {
        HeardChinese.load(new FileInputStream(a[0] + "/heard/pinyin.tsv"), new FileInputStream(a[0] + "/heard/words_zh.tsv"));
        BufferedReader r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        for (String l; (l = r.readLine()) != null; ) { String f = HeardChinese.fix(l); if (a.length < 2) System.out.println(f); else if (!f.equals(l)) System.out.println(l + "  →  " + f); }
    }
}
