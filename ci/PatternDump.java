import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import java.util.regex.Pattern;

/** Every regular expression held in a static field (also inside lists and small classes) of the classes in a folder, one per line, \n written out. usage: PatternDump classes-dir */
public class PatternDump {
    static final Set<String> out = new LinkedHashSet<>();
    static final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());

    static void walk(Object o, int depth) throws Exception {
        if (o == null || depth > 4 || !seen.add(o)) return;
        if (o instanceof Pattern) { out.add(((Pattern) o).pattern()); return; }
        if (o instanceof Object[]) { for (Object x : (Object[]) o) walk(x, depth + 1); return; }
        if (o instanceof Iterable) { for (Object x : (Iterable<?>) o) walk(x, depth + 1); return; }
        if (o instanceof Map) { for (Object x : ((Map<?, ?>) o).values()) walk(x, depth + 1); return; }
        if (o.getClass().getName().startsWith("nie.")) for (Field f : o.getClass().getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && !f.getType().isPrimitive()) { f.setAccessible(true); walk(f.get(o), depth + 1); }
    }

    static void files(File d, String pkg) throws Exception {
        for (File f : Objects.requireNonNull(d.listFiles())) {
            if (f.isDirectory()) { files(f, pkg + f.getName() + "."); continue; }
            if (!f.getName().endsWith(".class") || !pkg.startsWith("nie.")) continue;
            try {
                Class<?> c = Class.forName(pkg + f.getName().replace(".class", ""));
                for (Field x : c.getDeclaredFields()) if (Modifier.isStatic(x.getModifiers()) && !x.getType().isPrimitive()) { x.setAccessible(true); walk(x.get(null), 0); }
            } catch (Throwable notForADesktop) { System.err.println("skipped " + f.getName()); }
        }
    }

    public static void main(String[] a) throws Exception {
        files(new File(a[0]), "");
        for (String p : out) System.out.println(p.replace("\n", "\\n"));
    }
}
