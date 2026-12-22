package com.codex.waterrowerdiagnostic;

/**
 * Where the rower is in the stroke, 0 at the catch and 1 at the finish, stepped once a frame from the
 * paddle's live state ({@link PulseMeter.Live}).
 *
 * <p>Up to 3.36 this was a ramp that ran while a 300 ms average sat above a 600 ms one: it started
 * 0.4 s into the drive and took 0.8 s whatever the rower did. Now the detector says when the handle
 * was taken, and the phase runs over this rower's own drive and recovery, so a figure on screen is
 * at half reach when the rower is.
 *
 * <p>Pure Java, no allocation: what the latency simulation runs is what ships.
 */
final class StrokePhase {

    /** The most it may move in a second while catching up with a catch called a little late. */
    private static final double CATCH_UP = 6.0;
    /** Back at zero a little before the next catch is due, so the next rise starts from the bottom. */
    private static final double RECOVERY_SHARE = 0.85;

    private double phase;
    private double from;
    private int seen = -1;

    float step(PulseMeter.Live live, double dt) {
        if (live.driving) {
            if (live.catches != seen) {
                seen = live.catches;
                from = phase;
            }
            double done = Math.min(1, live.sinceCatch / Math.max(0.4, live.driveSeconds));
            double target = from + (1 - from) * done;
            if (target > phase) {
                phase = Math.min(target, phase + CATCH_UP * dt);
            }
        } else {
            phase = Math.max(0, phase - dt / (RECOVERY_SHARE * Math.max(0.5, live.recoverySeconds)));
        }
        return (float) phase;
    }
}
