package nie.translator.rtranslator.tabitalk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class FrameGateTest {
    private static float[] frame(float v) {
        float[] f = new float[32 * 24];
        Arrays.fill(f, v);
        return f;
    }

    @Test
    public void runsOnceWhenSteadyThenWaitsForChange() {
        FrameGate g = new FrameGate();
        assertEquals(FrameGate.Action.SKIP, g.offer(frame(100), 0).action);      // first frame: not yet known to be steady
        assertEquals(FrameGate.Action.RUN, g.offer(frame(101), 100).action);     // steady and new → read it
        assertEquals(FrameGate.Action.SKIP, g.offer(frame(101), 900).action);    // same picture → nothing to do
        assertEquals(FrameGate.Action.SKIP, g.offer(frame(102), 1800).action);
    }

    @Test
    public void movingPhoneHidesLabelsAndWaitsUntilSteady() {
        FrameGate g = new FrameGate();
        g.offer(frame(100), 0);
        g.offer(frame(100), 100);                                   // RUN, labels for this view
        FrameGate.Decision d = g.offer(frame(160), 900);            // big jump: moving
        assertEquals(FrameGate.Action.SKIP, d.action);
        assertTrue(d.labelsStale);
        d = g.offer(frame(161), 1000);                              // steady at the new view
        assertEquals(FrameGate.Action.RUN, d.action);
    }

    @Test
    public void respectsMinimumInterval() {
        FrameGate g = new FrameGate();
        g.offer(frame(0), 0);
        assertEquals(FrameGate.Action.RUN, g.offer(frame(0), 10).action);
        g.offer(frame(80), 20);
        assertEquals(FrameGate.Action.SKIP, g.offer(frame(80), 300).action);   // changed + steady, but too soon
        assertEquals(FrameGate.Action.RUN, g.offer(frame(80), 700).action);
    }

    @Test
    public void resetReadsAgain() {
        FrameGate g = new FrameGate();
        g.offer(frame(50), 0);
        g.offer(frame(50), 1000);
        g.reset();
        assertFalse(g.offer(frame(50), 2000).labelsStale);
        assertEquals(FrameGate.Action.RUN, g.offer(frame(50), 3000).action);
    }
}
