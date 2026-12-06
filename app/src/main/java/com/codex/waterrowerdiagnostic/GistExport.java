package com.codex.waterrowerdiagnostic;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * The rower's agent-link files - sessions.json, sessions.csv and README.md - built from logged
 * rows (3.30). A line-for-line port of server/agent-share.js so the tablet can keep the secret gist
 * up to date on its own; GistExportTest checks the two agree on the same rows. Change one, change
 * both.
 *
 * <p>No Android imports on purpose: it compiles under plain javac with the other prototests.
 */
final class GistExport {

    private GistExport() {
    }

    /** One row, in the session log's own units. */
    static final class Row {
        long t;          // epoch ms at the first stroke
        int d;           // rowing-clock seconds
        double m;        // metres
        double w;        // average watts
        double sp;       // seconds per 500 m, 0 if unknown
        int st;          // strokes
        double pw;       // peak watts
        double j;        // joules
        String g = "";   // screen(s)
        int bs = 30;     // series bucket seconds
        int[] ss = new int[0];
        int[] ws = new int[0];
        String profile = "rower";
        String source = "tablet session log";
    }

    /** The three files, and a hash of the content that ignores when it was generated. */
    static final class Files {
        final Map<String, String> files = new LinkedHashMap<>();
        String hash;
        int rows;
    }

    static final String TZ = "America/Los_Angeles";
    static final double MAX_PLAUSIBLE_SPM = 45;
    static final int COUNTED_ROW_SECONDS = 180;
    private static final long DAY = 86_400_000L;
    /** Anything before 2015 is a tablet whose clock had not been set (SessionLog's MIN_EPOCH). */
    private static final long MIN_EPOCH = 1_420_070_400_000L;

    static final String WHAT = "Rowing sessions from one person on an Ergatta (WaterRower) water rower, "
            + "recorded by WAKE, a home-made Android app that reads the rower's S4 monitor over USB. "
            + "Newest first.";
    static final String[][] UNITS = {
            {"rowingMinutes", "minutes of rowing; pauses longer than 15 s without a stroke are not counted"},
            {"meters", "boat metres from the S4 monitor"},
            {"avgWatts", "average power over the row, watts (S4 monitor, or the app's paddle meter once calibrated)"},
            {"peakWatts", "highest power reading in the row, watts"},
            {"split500", "average time per 500 m, m:ss.s; splitSeconds is the same in seconds"},
            {"strokes", "strokes in the row; null where an early app version recorded the monitor's lifetime counter"},
            {"strokeRate", "strokes per minute of rowing"},
            {"workKJ", "mechanical work, kilojoules"},
            {"kcalEstimate", "workKJ converted at 25% muscle efficiency (a gross estimate, resting metabolism excluded)"},
            {"games", "the WAKE screen(s) rowed on; \"SHUFFLE +7\" means a shuffle across eight games"},
            {"series", "per-bucket average watts and split seconds, bucketSeconds long each (30 s; longer rows are "
                    + "decimated to 60 s, 120 s...). Index 0 is the start of the row."},
            {"start", "UTC time of the first stroke; startLocal is the same in US Pacific time"},
            {"source", "\"tablet session log\" for rows the app logged; \"rebuilt from link capture\" for rows before "
                    + "2026-09-20, reconstructed from the laptop's raw link data (checked against logged rows: strokes "
                    + "exact, watts within 1%, metres within ~3%)"},
    };
    static final String REFRESHED = "The links above always serve the newest copy, refreshed after every row.";
    static final String ENVELOPE = "For scale: this rower's steady rowing is typically ~95-160 W at 23-27 "
            + "strokes/min, about 2:00-2:20 per 500 m. Heart rate is not recorded (no strap).";
    static final String[] CAVEATS = {
            "Games pace the rower differently - a game row is not always a steady piece.",
            "Rows shorter than 3 minutes are warm-ups, game visits or false starts; judge fitness on 3+ minute rows.",
            "Demo/emulator rows are excluded.",
    };

    /** Clean, sorted rows (newest first) as the export sees them. */
    static final class Out {
        Row r;
        String start;
        String startLocal;
        double rowingMinutes;
        long meters;
        double avgWatts;
        Long peakWatts;
        String split500;
        Double splitSeconds;
        Integer strokes;
        Double strokeRate;
        Double workKJ;
        Long kcalEstimate;
        String games;
    }

    /**
     * The tablet's own log plus the rows the laptop handed over once (rebuilt from old captures, or
     * received row by row before the log existed). An archive row is dropped when a log row is the
     * same piece - within five minutes and 5% of the distance - exactly as agent-share.js does.
     */
    static List<Row> merge(List<Row> log, List<Row> archive) {
        List<Row> out = new ArrayList<>(log);
        if (archive == null) {
            return out;
        }
        for (Row a : archive) {
            boolean dup = false;
            long am = Math.round(a.m);
            for (Row l : log) {
                if (Math.abs(l.t - a.t) < 5 * 60_000L
                        && Math.abs(Math.round(l.m) - am) <= Math.max(20, am * 0.05)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                out.add(a);
            }
        }
        return out;
    }

    static Files build(List<Row> input, long now, Map<String, String> links) {
        List<Out> rows = new ArrayList<>();
        for (Row r : input) {
            if (r == null || r.t < MIN_EPOCH) {
                continue;
            }
            rows.add(clean(r));
        }
        Collections.sort(rows, (a, b) -> Long.compare(b.r.t, a.r.t));

        String generatedAt = iso(now);
        String generatedLocal = localStamp(now);
        StringBuilder summary = new StringBuilder();
        Summary s = summarise(rows, now);
        writeSummary(summary, s);

        // sessions.json
        StringBuilder json = new StringBuilder(16384);
        json.append("{\n \"about\": ");
        writeAbout(json);
        json.append(",\n \"generatedAt\": ").append(str(generatedAt));
        json.append(",\n \"generatedLocal\": ").append(str(generatedLocal));
        json.append(",\n \"summary\": ").append(summary);
        json.append(",\n \"sessions\": [");
        StringBuilder sessionsOnly = new StringBuilder(16384);
        for (int i = 0; i < rows.size(); i++) {
            StringBuilder one = new StringBuilder(512);
            writeRow(one, rows.get(i));
            sessionsOnly.append(one);
            json.append(i == 0 ? "\n  " : ",\n  ").append(one);
        }
        json.append(rows.isEmpty() ? "]\n}\n" : "\n ]\n}\n");

        Files f = new Files();
        f.rows = rows.size();
        f.files.put("README.md", readme(rows, s, generatedLocal, links));
        f.files.put("sessions.json", json.toString());
        f.files.put("sessions.csv", csv(rows));
        // Like agent-share.js: the 7/30-day windows move with the clock alone, so they are left out.
        f.hash = sha256(sessionsOnly + "|" + s.rows + "|" + s.typicalWatts + "|" + s.typicalWattsLast30);
        return f;
    }

    static Out clean(Row r) {
        Out o = new Out();
        o.r = r;
        double rate = r.d > 0 ? r.st / (r.d / 60.0) : 0;
        boolean plausible = rate > 0 && rate <= MAX_PLAUSIBLE_SPM;
        o.start = iso(r.t);
        o.startLocal = localStamp(r.t);
        o.rowingMinutes = round(r.d / 60.0, 1);
        o.meters = Math.round(r.m);
        o.avgWatts = round(r.w, 1);
        long peak = Math.round(r.pw);
        o.peakWatts = peak != 0 ? peak : null;
        o.split500 = splitText(r.sp);
        o.splitSeconds = r.sp > 0 ? round(r.sp, 1) : null;
        o.strokes = plausible ? r.st : null;
        o.strokeRate = plausible ? round(rate, 1) : null;
        o.workKJ = r.j > 0 ? round(r.j / 1000.0, 1) : null;
        o.kcalEstimate = r.j > 0 ? Math.round(r.j / 4184.0 / 0.25) : null;
        o.games = r.g == null ? "" : r.g.replaceAll("\\s+", " ").trim();
        return o;
    }

    /* ---------------- summary ---------------- */

    static final class Summary {
        int rows;
        String firstRow;
        String lastRow;
        long totalMeters;
        double totalRowingMinutes;
        int w7Rows;
        long w7Meters;
        double w7Minutes;
        int w30Rows;
        long w30Meters;
        double w30Minutes;
        Long typicalWatts;
        Long typicalWattsLast30;
        Out best;
        Out longest;
    }

    static Summary summarise(List<Out> rows, long now) {
        Summary s = new Summary();
        s.rows = rows.size();
        s.firstRow = rows.isEmpty() ? null : rows.get(rows.size() - 1).startLocal;
        s.lastRow = rows.isEmpty() ? null : rows.get(0).startLocal;
        double minutes = 0;
        List<Out> counted = new ArrayList<>();
        List<Out> recentCounted = new ArrayList<>();
        double m7 = 0;
        double m30 = 0;
        for (Out o : rows) {
            s.totalMeters += o.meters;
            minutes += o.rowingMinutes;
            long age = now - o.r.t;
            if (age <= 7 * DAY) {
                s.w7Rows++;
                s.w7Meters += o.meters;
                m7 += o.rowingMinutes;
            }
            if (age <= 30 * DAY) {
                s.w30Rows++;
                s.w30Meters += o.meters;
                m30 += o.rowingMinutes;
            }
            if (o.rowingMinutes * 60 >= COUNTED_ROW_SECONDS && o.avgWatts > 0) {
                counted.add(o);
                if (age <= 30 * DAY) {
                    recentCounted.add(o);
                }
                if (s.best == null || o.avgWatts > s.best.avgWatts) {
                    s.best = o;
                }
            }
            if (s.longest == null || o.meters > s.longest.meters) {
                s.longest = o;
            }
        }
        s.totalRowingMinutes = round(minutes, 1);
        s.w7Minutes = round(m7, 1);
        s.w30Minutes = round(m30, 1);
        s.typicalWatts = typical(counted);
        s.typicalWattsLast30 = typical(recentCounted);
        return s;
    }

    /** Minutes-weighted median of average watts, rounded like agent-share.js. */
    static Long typical(List<Out> list) {
        if (list.isEmpty()) {
            return null;
        }
        List<Out> sorted = new ArrayList<>(list);
        Collections.sort(sorted, (a, b) -> Double.compare(a.avgWatts, b.avgWatts));
        double total = 0;
        for (Out o : sorted) {
            total += o.rowingMinutes;
        }
        double run = 0;
        for (Out o : sorted) {
            run += o.rowingMinutes;
            if (run >= total / 2) {
                return Math.round(o.avgWatts);
            }
        }
        return null;
    }

    private static void writeSummary(StringBuilder b, Summary s) {
        b.append("{\n  \"rows\": ").append(s.rows);
        b.append(",\n  \"firstRow\": ").append(s.firstRow == null ? "null" : str(s.firstRow));
        b.append(",\n  \"lastRow\": ").append(s.lastRow == null ? "null" : str(s.lastRow));
        b.append(",\n  \"totalMeters\": ").append(s.totalMeters);
        b.append(",\n  \"totalRowingMinutes\": ").append(num(s.totalRowingMinutes));
        b.append(",\n  \"last7Days\": {\"rows\": ").append(s.w7Rows).append(", \"meters\": ").append(s.w7Meters)
                .append(", \"rowingMinutes\": ").append(num(s.w7Minutes)).append('}');
        b.append(",\n  \"last30Days\": {\"rows\": ").append(s.w30Rows).append(", \"meters\": ").append(s.w30Meters)
                .append(", \"rowingMinutes\": ").append(num(s.w30Minutes)).append('}');
        b.append(",\n  \"typicalWatts\": ").append(s.typicalWatts == null ? "null" : String.valueOf(s.typicalWatts));
        b.append(",\n  \"typicalWattsLast30Days\": ")
                .append(s.typicalWattsLast30 == null ? "null" : String.valueOf(s.typicalWattsLast30));
        b.append(",\n  \"typicalWattsNote\": ")
                .append(str("minutes-weighted median of average watts over rows of 3+ minutes"));
        b.append(",\n  \"bestAvgWatts3MinPlus\": ");
        if (s.best == null) {
            b.append("null");
        } else {
            b.append("{\"avgWatts\": ").append(num(s.best.avgWatts)).append(", \"rowingMinutes\": ")
                    .append(num(s.best.rowingMinutes)).append(", \"when\": ").append(str(s.best.startLocal)).append('}');
        }
        b.append(",\n  \"longestRow\": ");
        if (s.longest == null) {
            b.append("null");
        } else {
            b.append("{\"meters\": ").append(s.longest.meters).append(", \"rowingMinutes\": ")
                    .append(num(s.longest.rowingMinutes)).append(", \"when\": ").append(str(s.longest.startLocal))
                    .append('}');
        }
        b.append("\n }");
    }

    private static void writeAbout(StringBuilder b) {
        b.append("{\n  \"what\": ").append(str(WHAT)).append(",\n  \"units\": {");
        for (int i = 0; i < UNITS.length; i++) {
            b.append(i == 0 ? "\n   " : ",\n   ").append(str(UNITS[i][0])).append(": ").append(str(UNITS[i][1]));
        }
        b.append("\n  },\n  \"machineEnvelope\": ").append(str(ENVELOPE)).append(",\n  \"caveats\": [");
        for (int i = 0; i < CAVEATS.length; i++) {
            b.append(i == 0 ? "\n   " : ",\n   ").append(str(CAVEATS[i]));
        }
        b.append("\n  ]\n }");
    }

    private static void writeRow(StringBuilder b, Out o) {
        Row r = o.r;
        b.append("{\"start\": ").append(str(o.start));
        b.append(", \"startLocal\": ").append(str(o.startLocal));
        b.append(", \"profile\": ").append(str(r.profile));
        b.append(", \"rowingMinutes\": ").append(num(o.rowingMinutes));
        b.append(", \"meters\": ").append(o.meters);
        b.append(", \"avgWatts\": ").append(num(o.avgWatts));
        b.append(", \"peakWatts\": ").append(o.peakWatts == null ? "null" : String.valueOf(o.peakWatts));
        b.append(", \"split500\": ").append(o.split500 == null ? "null" : str(o.split500));
        b.append(", \"splitSeconds\": ").append(o.splitSeconds == null ? "null" : num(o.splitSeconds));
        b.append(", \"strokes\": ").append(o.strokes == null ? "null" : String.valueOf(o.strokes));
        b.append(", \"strokeRate\": ").append(o.strokeRate == null ? "null" : num(o.strokeRate));
        b.append(", \"workKJ\": ").append(o.workKJ == null ? "null" : num(o.workKJ));
        b.append(", \"kcalEstimate\": ").append(o.kcalEstimate == null ? "null" : String.valueOf(o.kcalEstimate));
        b.append(", \"games\": ").append(str(o.games));
        b.append(", \"series\": {\"bucketSeconds\": ").append(r.bs > 0 ? r.bs : 30).append(", \"watts\": ");
        ints(b, r.ws);
        b.append(", \"splitSeconds\": ");
        ints(b, r.ss);
        b.append("}, \"source\": ").append(str(r.source)).append('}');
    }

    /* ---------------- csv and readme ---------------- */

    static String csv(List<Out> rows) {
        StringBuilder b = new StringBuilder(4096);
        b.append("start,startLocal,rowingMinutes,meters,avgWatts,peakWatts,split500,splitSeconds,strokes,strokeRate,")
                .append("workKJ,kcalEstimate,games,profile,source\n");
        for (Out o : rows) {
            b.append(cell(o.start)).append(',').append(cell(o.startLocal)).append(',').append(num(o.rowingMinutes))
                    .append(',').append(o.meters).append(',').append(num(o.avgWatts)).append(',')
                    .append(o.peakWatts == null ? "" : String.valueOf(o.peakWatts)).append(',')
                    .append(o.split500 == null ? "" : cell(o.split500)).append(',')
                    .append(o.splitSeconds == null ? "" : num(o.splitSeconds)).append(',')
                    .append(o.strokes == null ? "" : String.valueOf(o.strokes)).append(',')
                    .append(o.strokeRate == null ? "" : num(o.strokeRate)).append(',')
                    .append(o.workKJ == null ? "" : num(o.workKJ)).append(',')
                    .append(o.kcalEstimate == null ? "" : String.valueOf(o.kcalEstimate)).append(',')
                    .append(cell(o.games)).append(',').append(cell(o.r.profile)).append(',').append(cell(o.r.source))
                    .append('\n');
        }
        return b.toString();
    }

    private static String cell(String s) {
        if (s == null) {
            return "";
        }
        if (s.indexOf('"') >= 0 || s.indexOf(',') >= 0 || s.indexOf('\n') >= 0) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    static String readme(List<Out> rows, Summary s, String generatedLocal, Map<String, String> links) {
        StringBuilder b = new StringBuilder(4096);
        b.append("# WAKE rowing data\n\n").append(WHAT).append("\n\n");
        b.append("Updated ").append(generatedLocal).append(". ").append(s.rows).append(" rows, ")
                .append(String.format(Locale.US, "%,d", s.totalMeters)).append(" m, ").append(num(s.totalRowingMinutes))
                .append(" min of rowing, ").append(s.firstRow == null ? "-" : s.firstRow.substring(0, 10)).append(" to ")
                .append(s.lastRow == null ? "-" : s.lastRow.substring(0, 10)).append(".\n\n");
        b.append("## Files\n\n");
        b.append("- `sessions.json` - every row with all fields and the 30 s power/split series, plus a summary.")
                .append(links != null ? " " + links.get("json") : "").append('\n');
        b.append("- `sessions.csv` - one line per row, no series.")
                .append(links != null ? " " + links.get("csv") : "").append('\n');
        b.append("- `README.md` - this file.\n\n");
        b.append(REFRESHED).append("\n\n");
        b.append("## Summary\n\n");
        b.append("- Last 7 days (as of the update): ").append(plural(s.w7Rows)).append(", ").append(s.w7Meters)
                .append(" m, ").append(num(s.w7Minutes)).append(" min\n");
        b.append("- Last 30 days: ").append(plural(s.w30Rows)).append(", ").append(s.w30Meters).append(" m, ")
                .append(num(s.w30Minutes)).append(" min\n");
        b.append("- Typical power (3+ min rows): ").append(s.typicalWatts == null ? "-" : s.typicalWatts + " W")
                .append("; last 30 days: ").append(s.typicalWattsLast30 == null ? "-" : s.typicalWattsLast30 + " W")
                .append('\n');
        if (s.best != null) {
            b.append("- Best average power over 3+ min: ").append(num(s.best.avgWatts)).append(" W for ")
                    .append(num(s.best.rowingMinutes)).append(" min (").append(s.best.startLocal).append(")\n");
        }
        if (s.longest != null) {
            b.append("- Longest row: ").append(s.longest.meters).append(" m in ").append(num(s.longest.rowingMinutes))
                    .append(" min (").append(s.longest.startLocal).append(")\n");
        }
        b.append("\n## Recent rows\n\n");
        b.append("| When (Pacific) | Min | Metres | Avg W | Split /500 | Rate | Screen |\n");
        b.append("|---|---:|---:|---:|---:|---:|---|\n");
        for (int i = 0; i < Math.min(15, rows.size()); i++) {
            Out o = rows.get(i);
            b.append("| ").append(o.startLocal).append(" | ").append(num(o.rowingMinutes)).append(" | ")
                    .append(o.meters).append(" | ").append(num(o.avgWatts)).append(" | ")
                    .append(o.split500 == null ? "-" : o.split500).append(" | ")
                    .append(o.strokeRate == null ? "-" : num(o.strokeRate)).append(" | ").append(o.games)
                    .append(" |\n");
        }
        b.append("\n## Fields\n\n");
        for (String[] u : UNITS) {
            b.append("- `").append(u[0]).append("`: ").append(u[1]).append('\n');
        }
        b.append('\n').append(ENVELOPE).append("\n\n");
        for (String c : CAVEATS) {
            b.append("- ").append(c).append('\n');
        }
        return b.toString();
    }

    private static String plural(int n) {
        return n + " row" + (n == 1 ? "" : "s");
    }

    /* ---------------- formatting ---------------- */

    static double round(double x, int places) {
        double k = Math.pow(10, places);
        return Math.round(x * k) / k;
    }

    /** A number the way JavaScript prints it: no trailing ".0". */
    static String num(double x) {
        if (x == Math.rint(x) && Math.abs(x) < 1e15) {
            return String.valueOf((long) x);
        }
        return String.valueOf(x);
    }

    /** m:ss.s, rounded first so 129.96 s reads 2:10.0, not 2:010.0. Same arithmetic as the JS. */
    static String splitText(double seconds) {
        if (!(seconds > 0)) {
            return null;
        }
        double t = Math.round(seconds * 10) / 10.0;
        int m = (int) Math.floor(t / 60);
        double s = t - m * 60;
        // JavaScript's toFixed rounds the double's exact value; BigDecimal(double) is that value.
        String text = new BigDecimal(s).setScale(1, RoundingMode.HALF_UP).toPlainString();
        return m + ":" + (s < 10 ? "0" : "") + text;
    }

    static String iso(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    static String localStamp(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone(TZ));
        return f.format(new Date(ms));
    }

    private static void ints(StringBuilder b, int[] a) {
        b.append('[');
        if (a != null) {
            for (int i = 0; i < a.length; i++) {
                if (i > 0) {
                    b.append(',');
                }
                b.append(a[i]);
            }
        }
        b.append(']');
    }

    /** A JSON string literal. */
    static String str(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.append('"').toString();
    }

    static String sha256(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder(64);
            for (byte x : d) {
                b.append(String.format(Locale.US, "%02x", x & 0xff));
            }
            return b.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
