package nie.translator.rtranslator.tabitalk;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
/**
 * What 对话 and 收听 make of the two recognisers, from kept texts. usage: HeardJoin <in.tsv> [loudspeaker]
 * in: sentence, start (s), end (s), first, second   out: sentence, text (pieces of one sentence joined as in 收听)
 */
public class HeardJoin {
    public static void main(String[] a) throws Exception {
        boolean far = a.length > 1;
        String id = null, text = null; double end = 0;
        for (String l : Files.readAllLines(Paths.get(a[0]), StandardCharsets.UTF_8)) {
            String[] t = l.split("\t", -1);
            String now = HeardJapanese.join(t[3], t[4], far);
            if (now.isEmpty()) continue;
            String both = far && t[0].equals(id) && text != null ? HeardJapanese.goingOn(text, Math.round((Double.parseDouble(t[1]) - end) * 1000), now) : null;
            if (both == null && text != null) System.out.println(id + "\t" + text);
            text = both != null ? both : now; id = t[0]; end = Double.parseDouble(t[2]);
        }
        if (text != null) System.out.println(id + "\t" + text);
    }
}
