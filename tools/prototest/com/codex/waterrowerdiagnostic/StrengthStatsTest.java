package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Offline checks for the STRONGER comparison: windows, weighting, sign honesty, exclusions. */
public class StrengthStatsTest {

    private static int failures;
    private static final TimeZone LA = TimeZone.getTimeZone("America/Los_Angeles");
    /** Saturday 5 December 2026, noon, Pacific. */
    private static final long NOW = at(2026, Calendar.DECEMBER, 5);

    public static void main(String[] args) {
        increase();
        decrease();
        flat();
        notEnoughData();
        baselineSetButNothingToCompare();
        shortSessionsExcluded();
        simulatedRowsExcluded();
        weighting();
        weightedMedianBasics();
        bestFourMinutes();
        signNeverCrossesZero();
        weeksCountEveryRealRow();
        sessionLine();
        if (failures > 0) {
            System.out.println("\n" + failures + " check(s) FAILED");
            System.exit(1);
        }
        System.out.println("\nAll strength checks passed");
    }

    private static void increase() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        // September: three 20-minute rows around 129 W.
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 125));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 131));
        // November-December: four 20-minute rows around 138 W.
        rows.add(row(at(2026, Calendar.NOVEMBER, 10), 20, 136));
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 20, 138));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 20, 140));
        rows.add(row(at(2026, Calendar.DECEMBER, 3), 20, 139));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("increase: compared", r.state, StrengthStats.State.COMPARED);
        check("increase: verdict up", r.verdict, StrengthStats.Verdict.UP);
        near("increase: baseline typical 129", r.baseline.typicalWatts, 129, 1e-9);
        near("increase: recent typical 138.5 (midpoint of equal weights)", r.recent.typicalWatts, 138.5, 1e-9);
        near("increase: +7.36%", r.changePercent, 7.364, 0.01);
        check("increase: headline +7%", r.big, "+7%");
        check("increase: sub line", r.sub, "129 → 139 W since Sep");
        check("increase: baseline is September only", r.baseline.sessions, 3);
        check("increase: recent is the last four", r.recent.sessions, 4);
        check("increase: all four recent rows beat 129", r.recentAbove, 4);
        System.out.println("  " + StrengthStats.verdictLine(r, LA));
    }

    private static void decrease() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 128));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 130));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 129));
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 20, 122));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 20, 124));
        rows.add(row(at(2026, Calendar.DECEMBER, 3), 20, 123));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("decrease: compared", r.state, StrengthStats.State.COMPARED);
        check("decrease: verdict down", r.verdict, StrengthStats.Verdict.DOWN);
        check("decrease: headline is negative", r.big, "-5%");
        check("decrease: never shown as a gain", r.big.startsWith("+"), false);
        check("decrease: change in watts negative", r.changeWatts < 0, true);
        String line = StrengthStats.verdictLine(r, LA);
        check("decrease: line says below", line.contains("below"), true);
        check("decrease: line does not say stronger", line.contains("stronger"), false);
        System.out.println("  " + line);
    }

    private static void flat() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 129));
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 20, 130));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 20, 130));
        rows.add(row(at(2026, Calendar.DECEMBER, 3), 20, 130));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("flat: compared", r.state, StrengthStats.State.COMPARED);
        check("flat: verdict flat (+0.8%)", r.verdict, StrengthStats.Verdict.FLAT);
        check("flat: headline holds the watts", r.big, "130 W");
        check("flat: label", r.label, "HOLDING");
        check("flat: sub shows the small signed change", r.sub, "+0.8% since Sep");
        String line = StrengthStats.verdictLine(r, LA);
        check("flat: consistency line", line.contains("consistency is the work"), true);
        System.out.println("  " + line);
    }

    private static void notEnoughData() {
        StrengthStats.Result empty = StrengthStats.compute(new ArrayList<StrengthStats.Row>(), NOW, LA);
        check("empty: building", empty.state, StrengthStats.State.BUILDING_BASELINE);
        check("empty: needs three", empty.sessionsNeeded, 3);
        check("empty: headline", empty.big, "3 MORE");

        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 20, 130));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 20, 132));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("two rows: still building", r.state, StrengthStats.State.BUILDING_BASELINE);
        check("two rows: one more needed", r.sessionsNeeded, 1);
        check("two rows: headline", r.big, "1 MORE");
        check("two rows: no change claimed", r.verdict, StrengthStats.Verdict.NONE);

        // Three rows but only 12 minutes: the minutes rule holds the baseline open.
        rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 4, 130));
        rows.add(row(at(2026, Calendar.NOVEMBER, 22), 4, 130));
        rows.add(row(at(2026, Calendar.NOVEMBER, 24), 4, 130));
        r = StrengthStats.compute(rows, NOW, LA);
        check("12 minutes: still building", r.state, StrengthStats.State.BUILDING_BASELINE);
        near("12 minutes: 18 more minutes needed", r.minutesNeeded, 18, 1e-9);
        check("12 minutes: headline in minutes", r.big, "18 MIN");
    }

    private static void baselineSetButNothingToCompare() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 20, 130));
        rows.add(row(at(2026, Calendar.NOVEMBER, 24), 20, 128));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 20, 133));
        rows.add(row(at(2026, Calendar.DECEMBER, 3), 20, 150));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        // All four fall inside the first 30 days, so they are all baseline.
        check("young log: waiting", r.state, StrengthStats.State.WAITING_FOR_RECENT);
        check("young log: baseline holds all four", r.baseline.sessions, 4);
        check("young log: no verdict", r.verdict, StrengthStats.Verdict.NONE);
        check("young log: three more rows needed", r.sessionsNeeded, 3);
        check("young log: label", r.label, "BASELINE SET");
    }

    private static void shortSessionsExcluded() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 129));
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 20, 129));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 20, 129));
        rows.add(row(at(2026, Calendar.DECEMBER, 3), 20, 129));
        // Ten two-minute all-out blasts in the recent window must change nothing.
        for (int i = 0; i < 10; i++) {
            rows.add(row(at(2026, Calendar.DECEMBER, 1) + i * 3600000L, 2, 300));
        }
        // A row of 2:59 is short; exactly 3:00 counts.
        rows.add(new StrengthStats.Row(at(2026, Calendar.DECEMBER, 4), 179, 700, 400, 120, null, 30, false));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("short: recent still three rows", r.recent.sessions, 3);
        near("short: recent typical unmoved", r.recent.typicalWatts, 129, 1e-9);
        check("short: flat", r.verdict, StrengthStats.Verdict.FLAT);
        check("short: eleven rows set aside", r.shortSessions, 11);
        check("short: but their minutes are still rowing time", r.allMinutes > r.countedMinutes, true);

        // Short rows cannot make up the minimum either.
        List<StrengthStats.Row> few = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            few.add(row(at(2026, Calendar.NOVEMBER, 1 + i), 2, 130));
        }
        StrengthStats.Result f = StrengthStats.compute(few, NOW, LA);
        check("short: nine blasts are not a baseline", f.state, StrengthStats.State.BUILDING_BASELINE);
        check("short: still three needed", f.sessionsNeeded, 3);

        check("3:00 counts", new StrengthStats.Row(NOW, 180, 700, 130, 120, null, 30, false).counts(), true);
    }

    private static void simulatedRowsExcluded() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 129));
        for (int i = 0; i < 40; i++) {
            rows.add(new StrengthStats.Row(at(2026, Calendar.NOVEMBER, 10) + i * 3600000L, 1200, 5000,
                    180, 115, null, 30, true));
        }
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("demo: forty demo rows prove nothing", r.state, StrengthStats.State.WAITING_FOR_RECENT);
        check("demo: not counted", r.countedSessions, 3);
        check("demo: not even as short rows", r.shortSessions, 0);
        near("demo: weekly minutes hold only the real 17 Sep row", sum(r.weekMinutes), 20, 1e-4);
    }

    private static void weighting() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 129));
        // One long steady hour and two short hard rows: the hour decides the typical.
        rows.add(row(at(2026, Calendar.NOVEMBER, 20), 60, 130));
        rows.add(row(at(2026, Calendar.NOVEMBER, 28), 5, 200));
        rows.add(row(at(2026, Calendar.DECEMBER, 3), 5, 200));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("weighting: compared", r.state, StrengthStats.State.COMPARED);
        near("weighting: the hour wins (unweighted median would be 200)", r.recent.typicalWatts, 130, 1e-9);
        check("weighting: flat, not +55%", r.verdict, StrengthStats.Verdict.FLAT);
        near("weighting: recent minutes", r.recent.minutes, 70, 1e-9);
    }

    private static void weightedMedianBasics() {
        near("median of 1,2,3", StrengthStats.weightedMedian(new double[]{3, 1, 2}, new double[]{1, 1, 1}, 3), 2, 1e-9);
        near("median of 1,2,3,4", StrengthStats.weightedMedian(new double[]{4, 1, 3, 2}, new double[]{1, 1, 1, 1}, 4), 2.5, 1e-9);
        near("heavy value wins", StrengthStats.weightedMedian(new double[]{100, 200, 200}, new double[]{30, 5, 5}, 3), 100, 1e-9);
        near("only the first n are read", StrengthStats.weightedMedian(new double[]{5, 9, 999}, new double[]{1, 1, 1}, 2), 7, 1e-9);
    }

    private static void bestFourMinutes() {
        int[] s = {100, 100, 150, 150, 150, 150, 150, 150, 150, 150, 100};
        near("best 4 min at 30 s buckets", StrengthStats.bestSustained(s, 30, 240), 150, 1e-9);
        near("best 4 min at 60 s buckets", StrengthStats.bestSustained(new int[]{90, 140, 160, 150, 130, 80}, 60, 240), 145, 1e-9);
        near("too short for 4 min", StrengthStats.bestSustained(new int[]{200, 200, 200}, 60, 240), 0, 1e-9);
        StrengthStats.Row row = new StrengthStats.Row(NOW, 330, 1300, 140, 126, s, 30, false);
        near("row best4", StrengthStats.best4(row), 150, 1e-9);
    }

    private static void signNeverCrossesZero() {
        check("+7.36", StrengthStats.signedPercent(7.36), "+7%");
        check("-2.4 stays negative", StrengthStats.signedPercent(-2.4), "-2%");
        check("+2.0", StrengthStats.signedPercent(2.0), "+2%");
        check("-1.96 inside the band shows its sign", StrengthStats.signedPercent(-1.96), "-2.0%");
        check("-0.04 is zero, not a gain", StrengthStats.signedPercent(-0.04), "0.0%");
        check("+0.04 is zero", StrengthStats.signedPercent(0.04), "0.0%");
        check("-0.6", StrengthStats.signedPercent(-0.6), "-0.6%");
        check("+0.8", StrengthStats.signedPercent(0.8), "+0.8%");
    }

    private static void weeksCountEveryRealRow() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        // Monday 30 Nov and Saturday 5 Dec are this week; Sunday 29 Nov is last week.
        rows.add(row(at(2026, Calendar.NOVEMBER, 30), 20, 130));
        rows.add(row(at(2026, Calendar.DECEMBER, 5), 2, 130));      // short rows still count as minutes
        rows.add(row(at(2026, Calendar.NOVEMBER, 29), 15, 130));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        near("this week 22 min", r.weekMinutes[StrengthStats.WEEKS - 1], 22, 1e-4);
        near("last week 15 min", r.weekMinutes[StrengthStats.WEEKS - 2], 15, 1e-4);
        check("this week starts Monday 30 Nov", StrengthStats.dayLabel(r.weekStart[StrengthStats.WEEKS - 1], LA), "Nov 30");
    }

    private static void sessionLine() {
        List<StrengthStats.Row> rows = new ArrayList<>();
        rows.add(row(at(2026, Calendar.SEPTEMBER, 3), 20, 125));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 10), 20, 129));
        rows.add(row(at(2026, Calendar.SEPTEMBER, 17), 20, 131));
        StrengthStats.Result r = StrengthStats.compute(rows, NOW, LA);
        check("session line above", StrengthStats.sessionLine(134f, 1200, r, LA),
                "Today 134 W - 4% above your September typical");
        check("session line below", StrengthStats.sessionLine(120f, 1200, r, LA),
                "Today 120 W - 7% below your September typical");
        check("session line level", StrengthStats.sessionLine(130f, 1200, r, LA),
                "Today 130 W - level with your September typical (129 W)");
        check("too short for a line", StrengthStats.sessionLine(200f, 120, r, LA), null);
        StrengthStats.Result none = StrengthStats.compute(new ArrayList<StrengthStats.Row>(), NOW, LA);
        check("no baseline, no line", StrengthStats.sessionLine(134f, 1200, none, LA), null);
    }

    // ------------------------------------------------------------------ helpers

    private static StrengthStats.Row row(long at, int minutes, float watts) {
        int seconds = minutes * 60;
        // Speed follows the cube root of power, as on a water rower: split ~ 500 / (watts/2.8)^(1/3).
        double speed = Math.cbrt(watts / 2.8);
        float metres = (float) (speed * seconds);
        float split = (float) (500.0 / speed);
        return new StrengthStats.Row(at, seconds, metres, watts, split, null, 30, false);
    }

    private static long at(int year, int month, int day) {
        Calendar c = Calendar.getInstance(LA, Locale.US);
        c.clear();
        c.set(year, month, day, 12, 0, 0);
        return c.getTimeInMillis();
    }

    private static double sum(float[] v) {
        double s = 0;
        for (float f : v) s += f;
        return s;
    }

    private static void check(String name, Object actual, Object expected) {
        boolean ok = actual == null ? expected == null : actual.equals(expected);
        System.out.println((ok ? "  ok   " : "  FAIL ") + name + (ok ? "" : "  (got " + actual + ", want " + expected + ")"));
        if (!ok) failures++;
    }

    private static void near(String name, double actual, double expected, double tol) {
        boolean ok = Math.abs(actual - expected) <= tol;
        System.out.println((ok ? "  ok   " : "  FAIL ") + name + (ok ? "" : "  (got " + actual + ", want " + expected + ")"));
        if (!ok) failures++;
    }
}
