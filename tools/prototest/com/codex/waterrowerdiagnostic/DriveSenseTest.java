package com.codex.waterrowerdiagnostic;

import java.util.Random;

/**
 * Checks the catch detector and everything that hangs off it (PulseMeter.Live, StrokePhase) against a
 * simulated paddle pulled with this rower's own stroke shape - sharp catch, dip as the back takes over,
 * second push - folded from 20 minutes of real rowing on 2026-12-13.
 */
public class DriveSenseTest {

    private static final double[] FORCE = {0.0, 1.55, 1.30, 0.75, 0.80, 1.15, 1.35, 1.20, 0.95, 0.75, 0.0};
    private static int failures;

    static final class Row {
        final double c;
        final double period0;
        final Random rnd;
        double drive = 0.92;
        double w = 250;
        double t;
        double strokeT;
        double carry;
        double period;
        double catchAt = -1;
        int strokes;
        double power = 1;
        double next = 1;

        Row(double c, double spm, long seed) {
            this.c = c;
            period0 = period = 60 / spm;
            rnd = new Random(seed);
        }

        int packet() {
            for (int ms = 0; ms < 25; ms++) {
                double p = 0;
                if (strokeT < drive && power > 0) {
                    double x = strokeT / drive * 10;
                    int i = (int) Math.min(9, x);
                    p = 110 * power * period / drive * (FORCE[i] + (FORCE[i + 1] - FORCE[i]) * (x - i));
                }
                w += (p / (0.004 * Math.max(w, 1)) - c * w * w) * 0.001;
                carry += w * 0.001;
                t += 0.001;
                strokeT += 0.001;
                if (strokeT >= period) {
                    strokeT = 0;
                    power = next;
                    if (power > 0) {
                        strokes++;
                        catchAt = t;
                    }
                    period = period0 * (1 + 0.05 * rnd.nextGaussian());
                }
            }
            // The magnets are not evenly spaced and the 25 ms window wobbles: 0.12 pulses on the machine.
            int n = Math.max(0, (int) Math.floor(carry + 0.12 * rnd.nextGaussian()));
            carry -= n;
            return n;
        }

        long now() {
            return 100000 + Math.round(t * 1000);
        }
    }

    public static void main(String[] args) {
        for (double spm : new double[]{20, 25, 31}) {
            catches(spm, 0.00095, 0.00095, 0);
        }
        // A saved drag that is wrong either way: late is tolerable, a flood of false catches is not.
        catches(25, 0.00095, 0.0005, 0);
        catches(25, 0.00095, 0.0014, 30);
        catches(25, 0.0005, 0, 20);
        speedHasNoLag();
        stopsWithTheRower();
        pullsReadHardAndEasy();
        if (failures > 0) {
            System.out.println("\n" + failures + " check(s) FAILED");
            System.exit(1);
        }
        System.out.println("\nAll drive sense checks passed");
    }

    /** @param settle seconds given to learn the drag before counting */
    private static void catches(double spm, double c, double seed, double settle) {
        Row row = new Row(c, spm, 7);
        PulseMeter meter = new PulseMeter();
        if (seed > 0) {
            meter.setDragSeed(seed);
        }
        PulseMeter.Live live = new PulseMeter.Live();
        StrokePhase phase = new StrokePhase();
        double from = Math.max(8, settle);
        double[] late = new double[400];
        double[] half = new double[400];
        int lates = 0;
        int halves = 0;
        int real = 0;
        int seen = -1;
        double lastCatch = -1;
        boolean owed = false;
        boolean halfOwed = false;
        int extra = 0;
        int missed = 0;
        while (row.t < from + 120) {
            meter.onPulse(row.packet(), row.now(), 110);
            meter.live(live, row.now());
            float ph = phase.step(live, 0.025);
            if (row.catchAt != lastCatch) {
                lastCatch = row.catchAt;
                if (row.t > from) {
                    real++;
                    missed += owed ? 1 : 0;
                    owed = halfOwed = true;
                }
            }
            if (live.catches != seen) {
                if (seen >= 0 && row.t > from) {
                    if (owed) {
                        late[lates++] = row.t - lastCatch;
                        owed = false;
                    } else if (row.t - from > 3) {
                        extra++;
                    }
                }
                seen = live.catches;
            }
            if (halfOwed && !owed && ph >= 0.5f) {
                half[halves++] = row.t - lastCatch;
                halfOwed = false;
            }
        }
        java.util.Arrays.sort(late, 0, lates);
        java.util.Arrays.sort(half, 0, halves);
        double mid = lates > 0 ? late[lates / 2] : 9;
        double worst = lates > 0 ? late[(int) (lates * 0.9)] : 9;
        double reach = halves > 0 ? half[halves / 2] : 9;
        String what = String.format("%.0f spm, drag %.5f told %.5f", spm, c, seed);
        System.out.printf("   %s: caught in %.0f ms (p90 %.0f), half reach at %.0f ms, %d extra, %d missed of %d%n",
                what, mid * 1000, worst * 1000, reach * 1000, extra, missed, real);
        check(what + ": a catch is called within 250 ms", mid < 0.25 && worst < 0.33, true);
        check(what + ": figure at half reach by 0.55 s", reach < 0.55, true);
        check(what + ": at most 2 false and 2 missed", extra <= 2 && missed <= 2, true);
    }

    private static void speedHasNoLag() {
        Row row = new Row(0.00095, 25, 3);
        PulseMeter meter = new PulseMeter();
        meter.setDragSeed(0.00095);
        meter.setPulsesPerMetreSeed(100);
        PulseMeter.Live live = new PulseMeter.Live();
        double sum = 0;
        double old = 0;
        int n = 0;
        while (row.t < 60) {
            meter.onPulse(row.packet(), row.now(), 110);
            meter.live(live, row.now());
            if (row.t > 10) {
                double e = live.speedMps - row.w / 100;
                double o = meter.reading(row.now()).speedMps - row.w / 100;
                sum += e * e;
                old += o * o;
                n++;
            }
        }
        double rms = Math.sqrt(sum / n);
        System.out.printf("   speed error %.3f m/s rms, the 300 ms average's %.3f%n", rms, Math.sqrt(old / n));
        check("live speed within 0.12 m/s of the paddle", rms < 0.12, true);
        check("and at least twice as close as the average", rms * 2 < Math.sqrt(old / n), true);
    }

    private static void stopsWithTheRower() {
        Row row = new Row(0.00095, 25, 5);
        PulseMeter meter = new PulseMeter();
        meter.setDragSeed(0.00095);
        meter.setPulsesPerMetreSeed(100);
        PulseMeter.Live live = new PulseMeter.Live();
        while (row.t < 30) {
            meter.onPulse(row.packet(), row.now(), 110);
        }
        row.next = 0;
        while (row.power > 0) {
            meter.onPulse(row.packet(), row.now(), 110);
        }
        meter.live(live, row.now());
        int before = live.catches;
        int strokes = row.strokes;
        double stopped = row.t;
        double released = -1;
        while (row.t < stopped + 12) {
            meter.onPulse(row.packet(), row.now(), 0);
            meter.live(live, row.now());
            if (released < 0 && Double.isNaN(live.speedMps)) {
                released = row.t - stopped;
            }
        }
        System.out.printf("   after the last stroke the boat is let go to coast at %.1f s; %d false catches%n",
                released, live.catches - before);
        check("a paddle left to spin is not a stroke", live.catches - before <= 0, true);
        check("speed is handed to the coast within 3 s of a stroke not coming", released > 0 && released < 3, true);
        check("nobody is pulling", live.driving, false);
        meter.live(live, row.now() + 1000);
        check("silence is not a pull", live.driving || !Double.isNaN(live.speedMps), false);
        check("strokes counted", Math.abs(meter.reading(row.now() + 5000).strokes - strokes) <= 1, true);
    }

    private static void pullsReadHardAndEasy() {
        Row row = new Row(0.00095, 25, 11);
        PulseMeter meter = new PulseMeter();
        meter.setDragSeed(0.00095);
        PulseMeter.Live live = new PulseMeter.Live();
        double[] sum = new double[3];
        int[] n = new int[3];
        boolean was = true;
        while (row.t < 200) {
            // Mostly steady, every fifth pull hard, every fifth easy.
            row.next = row.strokes % 5 == 2 ? 1.5 : row.strokes % 5 == 4 ? 0.6 : 1;
            meter.onPulse(row.packet(), row.now(), 110);
            meter.live(live, row.now());
            if (live.judged && !was && row.t > 25) {
                int kind = row.power > 1.2 ? 2 : row.power < 0.8 ? 0 : 1;
                sum[kind] += live.pullRatio;
                n[kind]++;
            }
            was = live.judged;
        }
        double easy = sum[0] / n[0];
        double even = sum[1] / n[1];
        double hard = sum[2] / n[2];
        System.out.printf("   0.3 s in, an easy pull reads %.2f, a usual one %.2f, a hard one %.2f%n", easy, even, hard);
        check("a hard pull reads harder than usual", hard > even * 1.15, true);
        check("an easy pull reads easier than usual", easy < even * 0.9, true);
    }

    private static void check(String name, boolean got, boolean want) {
        if (got == want) {
            System.out.println("PASS " + name);
        } else {
            failures++;
            System.out.println("FAIL " + name + "  (got " + got + ")");
        }
    }
}
