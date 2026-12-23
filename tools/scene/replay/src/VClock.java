package replay;

import java.util.HashMap;
import java.util.Random;

/** The harness's time and chance. run.sh rewrites the game's own calls to these. */
public final class VClock {
    /** 2026-12-22 17:00 UTC unless told otherwise. */
    public static long ms = 1797958800000L;
    private static final HashMap<String, Random> STREAMS = new HashMap<>();
    private static final StackWalker WALK = StackWalker.getInstance();

    public static long now() { return ms; }

    public static long nanos() { return ms * 1000000L; }

    /**
     * One stream per calling method, so moving or removing a sparkle does not change what the rules draw.
     * A rule that uses chance must stay in a method of the same name.
     */
    public static double random() {
        String who = WALK.walk(s -> s.skip(1).findFirst().map(f -> f.getClassName() + "." + f.getMethodName()).orElse("?"));
        return STREAMS.computeIfAbsent(who, k -> new Random(k.hashCode())).nextDouble();
    }
    /** For {@code new Random()}: the same dice every run, a different set each time one is made. */
    public static java.util.Random dice() { return new java.util.Random(0x57414B45L + 7919L * made++); }
    private static int made;
}
