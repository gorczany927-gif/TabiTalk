package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CpuCoresTest {
    private static String cpu(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) sb.append("processor\t: ").append(i).append("\nCPU implementer\t: 0x48\nCPU part\t: 0x").append(parts[i]).append("\n\n");
        return sb.toString();
    }

    @Test public void kirin990HasFourFastCores() {
        assertEquals(4, CpuCores.fastIn(cpu("d05", "d05", "d05", "d05", "d40", "d40", "d40", "d40")));
        assertEquals(4, CpuCores.choose(4, 8));
    }

    @Test public void newerPhonesWithOneThreeFour() {
        assertEquals(4, CpuCores.fastIn(cpu("d46", "d46", "d46", "d46", "d47", "d47", "d47", "d48")));
    }

    @Test public void onlySmallCoresMeansAllOfThem() {
        assertEquals(4, CpuCores.fastIn(cpu("d03", "d03", "d03", "d03")));
    }

    @Test public void nothingReadable() {
        assertEquals(0, CpuCores.fastIn("Hardware : unknown"));
        assertEquals(4, CpuCores.choose(0, 8));
        assertEquals(1, CpuCores.choose(0, 2));
        assertEquals(6, CpuCores.choose(8, 8));
    }
}
