package com.codex.waterrowerdiagnostic;

import android.os.SystemClock;

/**
 * The drive, as the GAUGES screen's instruments see it: a 0..1 level that rises at the catch and
 * falls away through the recovery, and the moment of the latest catch.
 *
 * <p>Purely visual. It decides nothing about speed, power or rate - those still come from the
 * monitor and the coast model exactly as before. It only tells the dials, the wheel and the bars
 * when a stroke is being pulled, so they can flare with it instead of looking the same on the
 * drive as on the slide.
 *
 * <p>Read from the paddle's own pulse rate (the same test {@code GameView.strokePhase} and Coast
 * Flight use: the rate more than 3% above its 0.6 s average is a drive), so it lands with the
 * body rather than with the once-a-second memory poll. Fed by {@link StrokeShapeView#update}, the
 * one gauge view that is handed every pulse-meter reading.
 *
 * <p>Never holds: between feeds the level keeps easing toward zero, and once feeds stop for
 * 300 ms the drive counts as over.
 */
final class GaugeDrive {

    /** Below this the paddle is barely turning; no drive is read. */
    private static final double MOVING_RATE = 40.0;
    /** A second catch inside this window is the same drive flickering, not a new stroke. */
    private static final long CATCH_REFRACTORY_MS = 900;

    private double slowRate;
    private long lastFeedMs;
    private boolean driving;
    private long catchMs;
    private int catches;

    private float level;
    private long levelMs;

    /** The paddle itself, read once a frame for every view that asks (3.37); null falls back to {@link #feed}. */
    private PulseMeter meter;
    private final PulseMeter.Live live = new PulseMeter.Live();
    private long liveMs;

    void setMeter(PulseMeter meter) {
        this.meter = meter;
    }

    private void refresh(long now) {
        if (meter != null && now != liveMs) {
            liveMs = now;
            meter.live(live, System.currentTimeMillis());
            catches = live.catches;
            driving = live.driving;
        }
    }

    /** Boat speed off the paddle this instant, NaN when the needle should coast by itself. */
    double speed() {
        refresh(SystemClock.uptimeMillis());
        return meter != null ? live.speedMps : Double.NaN;
    }

    /** One pulse-meter reading: the paddle rate, pulses per second. */
    void feed(double paddleRate) {
        if (meter != null) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        float dt = lastFeedMs > 0 ? Math.min(0.5f, (now - lastFeedMs) / 1000f) : 0f;
        level(now);   // bring the eased level up to now before the state changes under it
        lastFeedMs = now;
        if (!(paddleRate >= 0) || Double.isInfinite(paddleRate)) {
            paddleRate = 0;
        }
        slowRate += (paddleRate - slowRate) * Math.min(1.0, dt / 0.6);
        boolean d = paddleRate > MOVING_RATE && paddleRate > slowRate * 1.03;
        if (d && !driving && now - catchMs > CATCH_REFRACTORY_MS) {
            catchMs = now;
            catches++;
        }
        driving = d;
    }

    /**
     * 0..1: climbs in ~0.1 s at the catch, eases off over about half a second once the drive ends.
     * Safe to call from several views in one frame - time only moves forward once.
     */
    float level(long now) {
        float dt = levelMs > 0 ? Math.min(0.1f, (now - levelMs) / 1000f) : 0f;
        levelMs = now;
        if (dt <= 0f) {
            return level;
        }
        refresh(now);
        boolean on = driving && (meter != null || now - lastFeedMs < 300);
        float target = on ? 1f : 0f;
        float tau = target > level ? 0.08f : 0.45f;
        level += (target - level) * Math.min(1f, dt / tau);
        if (level < 0.002f) {
            level = 0f;
        }
        return level;
    }

    float level() {
        return level(SystemClock.uptimeMillis());
    }

    /** Seconds since the latest catch; large before the first. */
    float sinceCatch() {
        if (meter != null) {
            refresh(SystemClock.uptimeMillis());
            return catches == 0 ? 99f : (float) live.sinceCatch;
        }
        return catches == 0 ? 99f : (SystemClock.uptimeMillis() - catchMs) / 1000f;
    }

    /** Counts catches, so a view can tell a new one from the one it already reacted to. */
    int catches() {
        return catches;
    }
}
