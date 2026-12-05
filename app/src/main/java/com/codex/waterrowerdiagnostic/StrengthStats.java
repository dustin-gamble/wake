package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * "Are you getting stronger?" answered from the rower's own rows, honestly.
 *
 * <p>The rules, all of them, so the screen can state them and a test can pin them:
 * <ul>
 *   <li><b>What counts.</b> A row with at least {@link #MIN_SECONDS} of rowing-clock time and a
 *       sane average power. Shorter rows are warm-ups and false starts; they would let a hard
 *       one-minute burst read as a stronger month. Rows recorded under the demo rower are never
 *       counted ({@link Row#simulated}).</li>
 *   <li><b>The statistic.</b> Typical power is the <b>minutes-weighted median</b> of each row's
 *       average watts: a 40-minute steady piece outweighs a 5-minute blast, and one odd row cannot
 *       drag it the way a mean would.</li>
 *   <li><b>Baseline.</b> The first {@link #WINDOW_DAYS} days of counted rows - extended, row by row,
 *       until it holds {@link #MIN_WINDOW_SESSIONS} rows and {@link #MIN_WINDOW_MINUTES} minutes.</li>
 *   <li><b>Recent.</b> Counted rows in the last {@link #WINDOW_DAYS} days that are after the baseline
 *       - extended back (never into the baseline) until it holds the same minimum.</li>
 *   <li><b>A change is claimed only when both windows meet the minimum.</b> Otherwise the state says
 *       how many rows or minutes are still needed.</li>
 *   <li><b>Sign.</b> Within {@link #FLAT_PERCENT}% either way is HOLDING. Beyond it the percentage is
 *       rounded to a whole number, which can never cross zero. A decline is shown as a decline.</li>
 * </ul>
 *
 * <p>Pure Java, no Android imports: compiled and tested by {@code StrengthStatsTest} with plain javac.
 */
final class StrengthStats {

    static final int MIN_SECONDS = 180;
    static final int MIN_WINDOW_SESSIONS = 3;
    static final double MIN_WINDOW_MINUTES = 30.0;
    static final int WINDOW_DAYS = 30;
    static final double FLAT_PERCENT = 2.0;
    /** Trailing span for the smoothed trend line on the chart. */
    static final int TREND_DAYS = 21;
    /** Weeks of minutes-per-week bars. */
    static final int WEEKS = 12;
    /** Best sustained power is over this long. */
    static final int BEST_SECONDS = 240;

    static final long DAY_MS = 86400000L;

    /** Above this, a row's average power is a corrupt reading, not a rower. */
    private static final float MAX_SANE_WATTS = 1000f;

    static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
    static final String[] MONTHS_LONG = {
            "January", "February", "March", "April", "May", "June", "July", "August", "September",
            "October", "November", "December"};

    enum State {
        /** Not enough counted rows yet to set a baseline. */
        BUILDING_BASELINE,
        /** Baseline set; not enough counted rows since it to compare against. */
        WAITING_FOR_RECENT,
        /** Both windows meet the minimum; {@link Result#changePercent} is meaningful. */
        COMPARED
    }

    enum Verdict { UP, FLAT, DOWN, NONE }

    /** One logged row, as the maths sees it. */
    static final class Row {
        final long at;
        final int seconds;
        final float metres;
        final float watts;
        /** Seconds per 500 m; 0 when unknown. */
        final float split;
        /** Per-bucket average watts over the rowing clock; may be empty. */
        final int[] wattsSeries;
        final int bucketSeconds;
        /** Recorded while the demo rower drove the monitor. Never counted. */
        final boolean simulated;

        Row(long at, int seconds, float metres, float watts, float split, int[] wattsSeries,
            int bucketSeconds, boolean simulated) {
            this.at = at;
            this.seconds = seconds;
            this.metres = metres;
            this.watts = watts;
            this.split = split;
            this.wattsSeries = wattsSeries == null ? new int[0] : wattsSeries;
            this.bucketSeconds = bucketSeconds;
            this.simulated = simulated;
        }

        double minutes() {
            return seconds / 60.0;
        }

        /** The rule for "counts towards strength". */
        boolean counts() {
            return !simulated && seconds >= MIN_SECONDS && watts > 0f && watts < MAX_SANE_WATTS
                    && !Float.isNaN(watts) && at > 0L;
        }
    }

    /** One side of the comparison. */
    static final class Window {
        long from;
        long to;
        int sessions;
        double minutes;
        /** Minutes-weighted median of row average watts; 0 when empty. */
        double typicalWatts;
        /** Minutes-weighted median of row average split (s/500 m); 0 when unknown. */
        double typicalSplit;
        /** Best sustained {@link #BEST_SECONDS} power in any row of the window; 0 when none long enough. */
        double best4;

        boolean enough() {
            return sessions >= MIN_WINDOW_SESSIONS && minutes >= MIN_WINDOW_MINUTES - 1e-9;
        }
    }

    static final class Result {
        State state = State.BUILDING_BASELINE;
        Verdict verdict = Verdict.NONE;
        final Window baseline = new Window();
        final Window recent = new Window();
        /** Recent vs baseline typical power, percent. Only meaningful when {@link State#COMPARED}. */
        double changePercent;
        double changeWatts;
        /** Seconds per 500 m faster (positive) or slower (negative). */
        double paceChangeSeconds;
        /** Recent rows whose average beat the baseline typical - the plain-language evidence. */
        int recentAbove;

        /** What is still needed before the current window counts. */
        int sessionsNeeded;
        double minutesNeeded;

        /** Every counted row, all time. */
        int countedSessions;
        double countedMinutes;
        /** Rows logged but too short (or unusable) to count. Not simulated ones. */
        int shortSessions;
        /** Rowing minutes in every real row, short ones included. */
        double allMinutes;

        double bestEver4;
        long bestEver4At;

        // Chart: one point per counted row, oldest first.
        int points;
        long[] pointAt = new long[0];
        float[] pointWatts = new float[0];
        float[] pointMinutes = new float[0];
        /** Trailing {@link #TREND_DAYS}-day minutes-weighted median, at each point. */
        float[] trendWatts = new float[0];
        /** 0 neither, 1 baseline, 2 recent. */
        byte[] pointWindow = new byte[0];

        // Minutes per week, oldest first, the last one being this week.
        final long[] weekStart = new long[WEEKS];
        final float[] weekMinutes = new float[WEEKS];

        // Words for the home tile.
        String big = "";
        String label = "";
        String sub = "";
    }

    private StrengthStats() {
    }

    // ------------------------------------------------------------------ the computation

    static Result compute(List<Row> rows, long now, TimeZone zone) {
        Result r = new Result();
        ArrayList<Row> counted = new ArrayList<>();
        if (rows != null) {
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                if (row == null || row.simulated) {
                    continue;
                }
                r.allMinutes += Math.max(0, row.seconds) / 60.0;
                if (row.counts()) {
                    counted.add(row);
                } else {
                    r.shortSessions++;
                }
            }
        }
        Collections.sort(counted, OLDEST_FIRST);
        r.countedSessions = counted.size();
        for (int i = 0; i < counted.size(); i++) {
            r.countedMinutes += counted.get(i).minutes();
            double b = best4(counted.get(i));
            if (b > r.bestEver4) {
                r.bestEver4 = b;
                r.bestEver4At = counted.get(i).at;
            }
        }
        weeks(rows, now, zone, r);

        // ---- baseline: first WINDOW_DAYS days, extended until it meets the minimum.
        int baseEnd = 0;   // exclusive index into counted
        if (!counted.isEmpty()) {
            long first = counted.get(0).at;
            long windowEnd = first + WINDOW_DAYS * DAY_MS;
            int n = 0;
            double minutes = 0;
            while (baseEnd < counted.size()) {
                Row row = counted.get(baseEnd);
                boolean inDays = row.at < windowEnd;
                boolean stillShort = n < MIN_WINDOW_SESSIONS || minutes < MIN_WINDOW_MINUTES - 1e-9;
                if (!inDays && !stillShort) {
                    break;
                }
                n++;
                minutes += row.minutes();
                baseEnd++;
            }
        }
        fill(r.baseline, counted, 0, baseEnd);
        if (!r.baseline.enough()) {
            r.state = State.BUILDING_BASELINE;
            r.sessionsNeeded = Math.max(0, MIN_WINDOW_SESSIONS - r.baseline.sessions);
            r.minutesNeeded = Math.max(0, MIN_WINDOW_MINUTES - r.baseline.minutes);
            chart(counted, 0, 0, 0, r);
            words(r, zone);
            return r;
        }

        // ---- recent: the last WINDOW_DAYS days after the baseline, extended back to the minimum.
        long recentFrom = now - WINDOW_DAYS * DAY_MS;
        int recentStart = counted.size();
        int n = 0;
        double minutes = 0;
        while (recentStart > baseEnd) {
            Row row = counted.get(recentStart - 1);
            boolean inDays = row.at >= recentFrom;
            boolean stillShort = n < MIN_WINDOW_SESSIONS || minutes < MIN_WINDOW_MINUTES - 1e-9;
            if (!inDays && !stillShort) {
                break;
            }
            n++;
            minutes += row.minutes();
            recentStart--;
        }
        fill(r.recent, counted, recentStart, counted.size());
        chart(counted, baseEnd, recentStart, counted.size(), r);
        if (!r.recent.enough()) {
            r.state = State.WAITING_FOR_RECENT;
            r.sessionsNeeded = Math.max(0, MIN_WINDOW_SESSIONS - r.recent.sessions);
            r.minutesNeeded = Math.max(0, MIN_WINDOW_MINUTES - r.recent.minutes);
            words(r, zone);
            return r;
        }

        r.state = State.COMPARED;
        r.changeWatts = r.recent.typicalWatts - r.baseline.typicalWatts;
        r.changePercent = r.baseline.typicalWatts > 0
                ? r.changeWatts / r.baseline.typicalWatts * 100.0 : 0.0;
        r.verdict = r.changePercent >= FLAT_PERCENT ? Verdict.UP
                : r.changePercent <= -FLAT_PERCENT ? Verdict.DOWN : Verdict.FLAT;
        if (r.baseline.typicalSplit > 0 && r.recent.typicalSplit > 0) {
            r.paceChangeSeconds = r.baseline.typicalSplit - r.recent.typicalSplit;
        }
        for (int i = recentStart; i < counted.size(); i++) {
            if (counted.get(i).watts > r.baseline.typicalWatts) {
                r.recentAbove++;
            }
        }
        words(r, zone);
        return r;
    }

    private static void fill(Window w, List<Row> counted, int from, int to) {
        int n = Math.max(0, to - from);
        w.sessions = n;
        w.minutes = 0;
        w.typicalWatts = 0;
        w.typicalSplit = 0;
        w.best4 = 0;
        if (n == 0) {
            return;
        }
        w.from = counted.get(from).at;
        w.to = counted.get(to - 1).at;
        double[] watts = new double[n];
        double[] weights = new double[n];
        double[] splits = new double[n];
        double[] splitWeights = new double[n];
        int ns = 0;
        for (int i = 0; i < n; i++) {
            Row row = counted.get(from + i);
            watts[i] = row.watts;
            weights[i] = row.minutes();
            w.minutes += row.minutes();
            if (row.split > 0f && row.split < 600f) {
                splits[ns] = row.split;
                splitWeights[ns] = row.minutes();
                ns++;
            }
            w.best4 = Math.max(w.best4, best4(row));
        }
        w.typicalWatts = weightedMedian(watts, weights, n);
        w.typicalSplit = ns > 0 ? weightedMedian(splits, splitWeights, ns) : 0;
    }

    /**
     * The value at which half the weight lies below and half above. When the halfway point falls
     * exactly between two values, their midpoint - so equal weights reduce to the ordinary median.
     */
    static double weightedMedian(double[] values, double[] weights, int n) {
        if (n <= 0) {
            return 0;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        final double[] v = values;
        Arrays.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return Double.compare(v[a], v[b]);
            }
        });
        double total = 0;
        for (int i = 0; i < n; i++) {
            total += Math.max(0, weights[i]);
        }
        if (total <= 0) {
            return values[order[n / 2]];
        }
        double half = total / 2.0;
        double cum = 0;
        for (int k = 0; k < n; k++) {
            cum += Math.max(0, weights[order[k]]);
            if (Math.abs(cum - half) < 1e-9 * total && k + 1 < n) {
                return (values[order[k]] + values[order[k + 1]]) / 2.0;
            }
            if (cum > half) {
                return values[order[k]];
            }
        }
        return values[order[n - 1]];
    }

    /**
     * Best average power over {@link #BEST_SECONDS} of rowing, from the row's stored per-bucket
     * series. 0 when the row is shorter than that or has no series.
     */
    static double best4(Row row) {
        return bestSustained(row.wattsSeries, row.bucketSeconds, BEST_SECONDS);
    }

    static double bestSustained(int[] series, int bucketSeconds, int seconds) {
        if (series == null || bucketSeconds <= 0 || bucketSeconds > seconds) {
            return 0;
        }
        int k = (seconds + bucketSeconds - 1) / bucketSeconds;
        if (series.length < k) {
            return 0;
        }
        long sum = 0;
        for (int i = 0; i < k; i++) {
            sum += series[i];
        }
        long best = sum;
        for (int i = k; i < series.length; i++) {
            sum += series[i] - series[i - k];
            if (sum > best) {
                best = sum;
            }
        }
        return best / (double) k;
    }

    /** Chart points for every counted row, with a trailing weighted-median trend. */
    private static void chart(List<Row> counted, int baseEnd, int recentStart, int recentEnd,
                              Result r) {
        int n = counted.size();
        r.points = n;
        r.pointAt = new long[n];
        r.pointWatts = new float[n];
        r.pointMinutes = new float[n];
        r.trendWatts = new float[n];
        r.pointWindow = new byte[n];
        double[] vals = new double[n];
        double[] wts = new double[n];
        int lo = 0;
        for (int i = 0; i < n; i++) {
            Row row = counted.get(i);
            r.pointAt[i] = row.at;
            r.pointWatts[i] = row.watts;
            r.pointMinutes[i] = (float) row.minutes();
            r.pointWindow[i] = (byte) (i < baseEnd ? 1 : (i >= recentStart && i < recentEnd ? 2 : 0));
            long from = row.at - TREND_DAYS * DAY_MS;
            while (lo < i && counted.get(lo).at <= from) {
                lo++;
            }
            int m = 0;
            for (int j = lo; j <= i; j++) {
                vals[m] = counted.get(j).watts;
                wts[m] = counted.get(j).minutes();
                m++;
            }
            r.trendWatts[i] = (float) weightedMedian(vals, wts, m);
        }
    }

    /** Minutes per Monday-start week, every real row, short ones included. */
    private static void weeks(List<Row> rows, long now, TimeZone zone, Result r) {
        Calendar cal = Calendar.getInstance(zone == null ? TimeZone.getDefault() : zone, Locale.US);
        long thisWeek = weekStart(cal, now);
        cal.setTimeInMillis(thisWeek);
        cal.add(Calendar.DAY_OF_YEAR, -7 * (WEEKS - 1));
        for (int i = 0; i < WEEKS; i++) {
            r.weekStart[i] = cal.getTimeInMillis();
            r.weekMinutes[i] = 0f;
            cal.add(Calendar.DAY_OF_YEAR, 7);
        }
        if (rows == null) {
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row == null || row.simulated || row.seconds <= 0) {
                continue;
            }
            for (int w = WEEKS - 1; w >= 0; w--) {
                long end = w + 1 < WEEKS ? r.weekStart[w + 1] : Long.MAX_VALUE;
                if (row.at >= r.weekStart[w] && row.at < end) {
                    r.weekMinutes[w] += row.seconds / 60f;
                    break;
                }
            }
        }
    }

    /** Local midnight of the Monday on or before {@code millis}. */
    static long weekStart(Calendar cal, long millis) {
        cal.setTimeInMillis(millis);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        int dow = cal.get(Calendar.DAY_OF_WEEK);           // Sunday 1 .. Saturday 7
        int back = (dow + 5) % 7;                           // Monday 0 .. Sunday 6
        cal.add(Calendar.DAY_OF_YEAR, -back);
        return cal.getTimeInMillis();
    }

    // ------------------------------------------------------------------ words

    private static void words(Result r, TimeZone zone) {
        switch (r.state) {
            case BUILDING_BASELINE:
                if (r.sessionsNeeded > 0) {
                    r.big = r.sessionsNeeded + " MORE";
                    r.label = r.sessionsNeeded == 1 ? "ROW TO A BASELINE" : "ROWS TO A BASELINE";
                } else {
                    r.big = Math.round(Math.ceil(r.minutesNeeded)) + " MIN";
                    r.label = "MORE TO A BASELINE";
                }
                r.sub = r.baseline.sessions == 0 ? "rows of 3+ minutes count"
                        : r.baseline.sessions + " counted so far · " + Math.round(r.baseline.typicalWatts) + " W typical";
                break;
            case WAITING_FOR_RECENT:
                r.big = Math.round(r.baseline.typicalWatts) + " W";
                r.label = "BASELINE SET";
                r.sub = (r.sessionsNeeded > 0
                        ? r.sessionsNeeded + (r.sessionsNeeded == 1 ? " more row" : " more rows")
                        : Math.round(Math.ceil(r.minutesNeeded)) + " more min")
                        + " to compare";
                break;
            default:
                String since = "since " + monthShort(r.baseline.from, zone);
                if (r.verdict == Verdict.FLAT) {
                    r.big = Math.round(r.recent.typicalWatts) + " W";
                    r.label = "HOLDING";
                    r.sub = signedPercent(r.changePercent) + " " + since;
                } else {
                    r.big = signedPercent(r.changePercent);
                    r.label = "POWER";
                    r.sub = Math.round(r.baseline.typicalWatts) + " → "
                            + Math.round(r.recent.typicalWatts) + " W " + since;
                }
                break;
        }
    }

    /** One honest sentence about the comparison, for the screen. */
    static String verdictLine(Result r, TimeZone zone) {
        switch (r.state) {
            case BUILDING_BASELINE:
                return "Building your baseline. A change is only claimed once your first rows add up to "
                        + MIN_WINDOW_SESSIONS + " rows and " + Math.round(MIN_WINDOW_MINUTES) + " minutes.";
            case WAITING_FOR_RECENT:
                return "Baseline set at " + Math.round(r.baseline.typicalWatts) + " W. Row "
                        + (r.sessionsNeeded > 0 ? r.sessionsNeeded + " more" : "on") + " to compare against it"
                        + (r.minutesNeeded > 0 ? " (" + Math.round(Math.ceil(r.minutesNeeded)) + " more minutes)" : "") + ".";
            default:
                String month = monthLong(r.baseline.from, zone);
                long base = Math.round(r.baseline.typicalWatts);
                long now = Math.round(r.recent.typicalWatts);
                if (r.verdict == Verdict.UP) {
                    return "Your typical row is " + (now - base) + " W stronger than in " + month
                            + ". " + r.recentAbove + " of " + r.recent.sessions
                            + " recent rows beat your " + month + " typical.";
                }
                if (r.verdict == Verdict.DOWN) {
                    return "Your typical row is " + (base - now) + " W below " + month + ". "
                            + (r.recentAbove > 0
                            ? r.recentAbove + " of " + r.recent.sessions + " recent rows still beat it"
                            : "A lighter stretch")
                            + " - the baseline is there to win back.";
                }
                return "Holding " + now + " W against " + base + " W in " + month
                        + " - consistency is the work.";
        }
    }

    /**
     * One line for the session-end card, or null when there is nothing honest to say: the row is
     * too short to count, or no baseline has been set yet.
     */
    static String sessionLine(float watts, int seconds, Result r, TimeZone zone) {
        if (r == null || seconds < MIN_SECONDS || watts <= 0f
                || r.state == State.BUILDING_BASELINE || r.baseline.typicalWatts <= 0) {
            return null;
        }
        double base = r.baseline.typicalWatts;
        double pct = (watts - base) / base * 100.0;
        String month = monthLong(r.baseline.from, zone);
        String today = "Today " + Math.round(watts) + " W";
        if (pct >= FLAT_PERCENT) {
            return today + " - " + Math.round(pct) + "% above your " + month + " typical";
        }
        if (pct <= -FLAT_PERCENT) {
            return today + " - " + Math.round(-pct) + "% below your " + month + " typical";
        }
        return today + " - level with your " + month + " typical (" + Math.round(base) + " W)";
    }

    /**
     * A signed percentage that can never cross zero by rounding: whole numbers beyond the flat
     * band (where rounding cannot reach 0), one decimal inside it, and no sign on a zero.
     */
    static String signedPercent(double pct) {
        if (Double.isNaN(pct)) {
            return "0%";
        }
        if (Math.abs(pct) >= FLAT_PERCENT) {
            long whole = Math.round(pct);
            return (whole > 0 ? "+" : "") + whole + "%";
        }
        long tenths = Math.round(pct * 10.0);
        if (tenths == 0) {
            return "0.0%";
        }
        String body = String.format(Locale.US, "%.1f", Math.abs(tenths) / 10.0);
        return (tenths > 0 ? "+" : "-") + body + "%";
    }

    static String formatSplit(double secondsPer500) {
        if (secondsPer500 <= 0 || secondsPer500 > 600) {
            return "--:--";
        }
        long total = Math.round(secondsPer500);
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60);
    }

    static String monthShort(long millis, TimeZone zone) {
        return MONTHS[month(millis, zone)];
    }

    static String monthLong(long millis, TimeZone zone) {
        return MONTHS_LONG[month(millis, zone)];
    }

    /** "Sep 3". */
    static String dayLabel(long millis, TimeZone zone) {
        Calendar cal = Calendar.getInstance(zone == null ? TimeZone.getDefault() : zone, Locale.US);
        cal.setTimeInMillis(millis);
        return MONTHS[cal.get(Calendar.MONTH)] + " " + cal.get(Calendar.DAY_OF_MONTH);
    }

    private static int month(long millis, TimeZone zone) {
        Calendar cal = Calendar.getInstance(zone == null ? TimeZone.getDefault() : zone, Locale.US);
        cal.setTimeInMillis(millis);
        return cal.get(Calendar.MONTH);
    }

    private static final Comparator<Row> OLDEST_FIRST = new Comparator<Row>() {
        @Override
        public int compare(Row a, Row b) {
            return a.at < b.at ? -1 : (a.at > b.at ? 1 : 0);
        }
    };
}
