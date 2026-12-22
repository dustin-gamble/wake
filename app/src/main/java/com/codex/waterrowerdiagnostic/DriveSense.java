package com.codex.waterrowerdiagnostic;

/**
 * Finds each catch from the raw 25 ms pulse counts, about a tenth of a second after it happens, and
 * follows the paddle's speed with almost no lag. Everything on screen that moves with the stroke
 * reads this (3.37).
 *
 * <p><b>Why it exists.</b> Up to 3.36 a stroke was found from 300 ms averages of 100 ms bins, a rise
 * over a 0.6 s mean, and a status that reached the screen at most every 60 ms. Simulated with the
 * rower's own stroke shape, the drive was seen 410 ms after the catch, a shot left the gun at 780 ms -
 * the end of a 0.9 s drive - and the speed shown ran 320 ms behind the paddle.
 *
 * <p><b>How.</b> Between strokes nobody is pulling, so the paddle has to follow the water:
 * {@code dw/dt = -c w^2}, with {@code c} measured from every recovery by {@link PulseMeter}. A
 * tracker predicts the pulse count from that law. Counting noise is bounded - a count is a whole
 * number of a smoothly turning wheel, so the running total is never more than a pulse out - while a
 * pull runs ahead of the prediction and keeps going. The moment the total is
 * {@link #CATCH_PULSES} ahead, someone is pulling. The end of the drive is the reverse: a curve
 * fitted to the last {@link #FIT_PACKETS} packets slows down the way water alone would slow it.
 * (The dip in the middle of a real drive, legs done and back not yet, still holds its speed.)
 *
 * <p>Pure Java, no Android, no allocation after construction. Not thread-safe by itself:
 * {@link PulseMeter} owns it and guards it.
 */
final class DriveSense {

    private static final double DT = PulseMeter.PACKET_S;
    /** Pulses ahead of the coast that mean a pull. Counting noise alone stays under one. */
    static final double CATCH_PULSES = 1.65;
    /** Below this, in pulses per second, a turning paddle is drifting, not being rowed. */
    private static final double MIN_RATE = 40;
    /** Drag over inertia until a recovery has been measured: on the low side, which only costs a little delay. */
    static final double DEFAULT_C = 0.0005;
    /** Two catches closer than this are one stroke (40 a minute is 1.5 s apart). */
    private static final double MIN_STROKE_S = 0.75;
    /** 300 ms: long enough to tell a coast from a paddle merely being held at speed. */
    static final int FIT_PACKETS = 12;
    /** Share of the water's own slowing that counts as nobody pulling. */
    private static final double COAST_SHARE = 0.55;
    private static final double MAX_DRIVE_S = 3.0;

    /** Pulses counted, and the packets they came in. */
    private double counted;
    private long packets;
    private long lastPacketMs;

    // ---- the coast tracker: what the paddle should be doing if nobody pulls ----
    private double coastPos;
    private double coastRate;
    private long quietPacket;

    // ---- the fast tracker: what it is doing ----
    private double pos;
    private double rate;
    private double push;

    // ---- the stroke ----
    private boolean driving;
    private long catchPacket = -1;
    private int catches;
    private double catchRate;

    // ---- the end of the drive ----
    private long endPacket;
    /** The packet the finish was recognised at, a little after {@link #endPacket}. */
    private long finishPacket;
    /** Running totals of the last {@link #FIT_PACKETS} packets, relative to the catch. */
    private final double[] ring = new double[FIT_PACKETS];
    private double fitPos;
    private double fitRate;
    private double fitBend;

    // ---- how hard this pull is, read early ----
    /** How far into the drive the pull is judged, and so when a game's shot can leave. */
    static final double READ_S = 0.30;
    /** Drag's share of the work since the catch, over inertia. */
    private double dragWork;
    private boolean pullPending;
    private int judgedCatch;
    private double pull;
    private boolean pullTaken = true;

    // ---- how late catches are called, for the laptop's report ----
    private double delaySum;
    private int delayCount;

    private double driveSeconds = 0.85;
    private double recoverySeconds = 1.5;
    private int learned;

    /** The paddle stopped or the link dropped: forget the speed, keep what was learned of the stroke. */
    void stopped() {
        coastPos = pos = counted;
        coastRate = rate = push = 0;
        driving = false;
        pullPending = false;
        quietPacket = packets;
        lastPacketMs = 0;
    }

    /**
     * One packet.
     *
     * @param count pulses in its 25 ms
     * @param c     drag over inertia, or 0 if not measured yet
     * @return true if this packet revealed a catch
     */
    boolean onPacket(int count, long atMs, double c) {
        double drag = c > 0 ? c : DEFAULT_C;
        counted += count;
        packets++;
        ring[(int) (packets % FIT_PACKETS)] = counted;
        lastPacketMs = atMs;

        trackFast(drag);
        if (driving) {
            readThePull(drag);
            watchForTheFinish(drag);
            return false;
        }
        // The coast tracker follows slowly: a tenth of the way per packet, so it takes a couple of
        // hundred milliseconds of pulling to drag it along, and a catch is called well before that.
        double w = coastRate / (1 + drag * coastRate * DT);
        double predicted = coastPos + (coastRate + w) / 2 * DT;
        double ahead = counted - predicted;
        // Its first 300 ms are quicker, to shake off whatever the finish was misread by.
        boolean settling = packets - finishPacket <= FIT_PACKETS;
        coastPos = predicted + (settling ? 0.22 : 0.10) * ahead;
        coastRate = Math.max(0, w + (settling ? 0.022 : 0.006) * ahead / DT);
        if (ahead <= 0.35) {
            quietPacket = packets;
        }
        if (ahead < CATCH_PULSES || rate < MIN_RATE
                || catchPacket >= 0 && (packets - catchPacket) * DT
                        < Math.max(MIN_STROKE_S, 0.5 * (driveSeconds + recoverySeconds))) {
            return false;
        }
        beginDrive(drag);
        return true;
    }

    /** Position, speed and the change of speed, tracked together so a steady rise adds no lag. */
    private void trackFast(double drag) {
        double a = driving ? push : -drag * rate * rate;
        double p = pos + rate * DT + a * DT * DT / 2;
        double w = rate + a * DT;
        double r = counted - p;
        if (driving) {
            pos = p + 0.42 * r;
            rate = w + 0.11 * r / DT;
            push = a + 0.016 * r / (DT * DT);
        } else {
            pos = p + 0.28 * r;
            rate = w + 0.045 * r / DT;
            push = -drag * rate * rate;
        }
        rate = Math.max(0, rate);
    }

    private void beginDrive(double drag) {
        // The total was last where the coast said it should be at quietPacket, and by then the pull
        // was already two packets old: it takes that long for a rise in speed to add up to a pulse.
        long began = Math.max(quietPacket, packets - 7) - 2;
        if (catchPacket >= 0 && endPacket > catchPacket) {
            double recovery = (began - endPacket) * DT;
            if (recovery > 0.4 && recovery < 3.5) {
                recoverySeconds += (recovery - recoverySeconds) * (learned < 4 ? 0.5 : 0.2);
            }
        }
        catchPacket = began;
        catchRate = coastRate;
        catches++;
        driving = true;
        // Hand the fast tracker the rise the coast tracker has just refused to believe.
        double seconds = Math.max(2, packets - began) * DT;
        double ahead = counted - coastPos;
        push = 2 * ahead / (seconds * seconds);
        rate = Math.max(rate, coastRate + push * seconds * 0.6);
        pos = counted - 0.3;
        endPacket = packets;
        dragWork = drag * catchRate * catchRate * catchRate * seconds;
        pullPending = true;
        delaySum += seconds;
        delayCount++;
    }

    /**
     * Work done on the paddle since the catch, over its inertia: what it gained in speed plus what
     * the water took. {@link PulseMeter} sets it against the strokes it has measured to say how hard
     * this pull is while it is still being made. Being work and not speed, it does not mistake a
     * paddle spinning up from rest for a hard pull.
     */
    private void readThePull(double drag) {
        dragWork += drag * rate * rate * rate * DT;
        if (!pullPending || (packets - catchPacket) * DT < READ_S - 1e-6) {
            return;
        }
        pullPending = false;
        pull = Math.max(1, (rate * rate - catchRate * catchRate) / 2 + dragWork);
        pullTaken = false;
        judgedCatch = catches;
    }

    private void watchForTheFinish(double drag) {
        double soFar = (packets - catchPacket) * DT;
        if (soFar < Math.max(FIT_PACKETS * DT, 0.55 * driveSeconds)) {
            return;
        }
        fit();
        if (fitBend > -COAST_SHARE * drag * fitRate * fitRate && soFar < MAX_DRIVE_S) {
            return;
        }
        // The curve only reads as a coast once most of it is one, so the hand let go before now.
        driving = false;
        endPacket = packets - FIT_PACKETS * 2 / 3;
        finishPacket = packets;
        double drive = (endPacket - catchPacket) * DT;
        if (drive > 0.3 && drive < 2.0) {
            driveSeconds += (drive - driveSeconds) * (learned < 4 ? 0.5 : 0.2);
            learned++;
        }
        coastPos = fitPos;
        coastRate = Math.max(0, fitRate);
        pos = fitPos;
        rate = coastRate;
        quietPacket = packets;
    }

    /** Least squares parabola through the running totals: where, how fast and how it is bending, now. */
    private void fit() {
        int n = FIT_PACKETS;
        double mid = (n - 1) / 2.0;
        double sy = 0;
        double sxy = 0;
        double sqy = 0;
        double sxx = 0;
        double sqq = 0;
        double q0 = (n * n - 1) / 12.0;
        double base = ring[(int) ((packets + 1) % n)];
        for (int i = 0; i < n; i++) {
            double x = i - mid;
            double q = x * x - q0;
            double y = ring[(int) ((packets + 1 + i) % n)] - base;
            sy += y;
            sxy += x * y;
            sqy += q * y;
            sxx += x * x;
            sqq += q * q;
        }
        double b1 = sxy / sxx;
        double b2 = sqy / sqq;
        fitPos = base + sy / n + b1 * mid + b2 * (mid * mid - q0);
        fitRate = (b1 + 2 * b2 * mid) / DT;
        fitBend = 2 * b2 / (DT * DT);
    }

    /* ------------------------------------------------------------------ reading */

    /** Someone is pulling. */
    boolean driving() {
        return driving;
    }

    /** Catches seen, for spotting a new one. */
    int catches() {
        return catches;
    }

    /** Seconds since the latest catch, counted in packets and run on to {@code nowMs}. */
    double sinceCatch(long nowMs) {
        if (catchPacket < 0) {
            return 1e6;
        }
        double extra = lastPacketMs > 0 ? Math.max(0, Math.min(0.2, (nowMs - lastPacketMs) / 1000.0)) : 0;
        return (packets - catchPacket) * DT + extra;
    }

    /** Paddle speed now, pulses per second. */
    double rate() {
        return rate;
    }

    /** Paddle speed at the latest catch: the low point of the stroke. */
    double catchRate() {
        return catchRate;
    }

    /** The drive under way (or just finished) has been judged. */
    boolean judged() {
        return judgedCatch == catches && catches > 0;
    }

    /** Work in the latest pull's first {@link #READ_S}, over inertia. */
    double pull() {
        return pull;
    }

    /** {@link #pull} once per drive, for the stroke that has just been measured; 0 if it had none. */
    double takePull() {
        double p = pullTaken ? 0 : pull;
        pullTaken = true;
        return p;
    }

    /** Mean seconds from a catch to calling it, for the laptop's report; 0 before the first. */
    double meanCatchDelay() {
        return delayCount > 0 ? delaySum / delayCount : 0;
    }

    /** This rower's drive and recovery, learned from the last few strokes. */
    double driveSeconds() {
        return driveSeconds;
    }

    double recoverySeconds() {
        return recoverySeconds;
    }

    long lastPacketMs() {
        return lastPacketMs;
    }
}
