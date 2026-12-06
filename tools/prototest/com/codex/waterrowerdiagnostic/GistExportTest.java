package com.codex.waterrowerdiagnostic;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline checks for the agent-link export the tablet pushes to the gist (3.30).
 *
 * <p>With no arguments it runs its own checks. With {@code <rows.tsv> <nowMillis> <outDir>} it
 * writes the three files for those rows instead, which tools/gist-export-check.js compares with
 * server/agent-share.js on the same rows - the two must produce the same data.
 */
public class GistExportTest {

    private static int failures;

    public static void main(String[] args) throws Exception {
        if (args.length == 3) {
            dump(args[0], Long.parseLong(args[1]), args[2]);
            return;
        }
        splitsRoundBeforeFormatting();
        lifetimeStrokeCountsAreBlanked();
        archiveRowsMatchingTheLogAreDropped();
        oldClockRowsAreLeftOut();
        summaryUsesThreeMinuteRows();
        if (failures > 0) {
            System.out.println("\n" + failures + " check(s) FAILED");
            System.exit(1);
        }
        System.out.println("\nAll gist export checks passed");
    }

    private static void splitsRoundBeforeFormatting() {
        check("128.0 s", GistExport.splitText(128.0), "2:08.0");
        check("129.96 s rounds up to the next whole second", GistExport.splitText(129.96), "2:10.0");
        check("59.96 s rounds into the next minute", GistExport.splitText(59.96), "1:00.0");
        check("143.65 s", GistExport.splitText(143.65), "2:23.7");
        check("zero is no split", GistExport.splitText(0), null);
    }

    private static void lifetimeStrokeCountsAreBlanked() {
        GistExport.Row r = row(1_790_000_000_000L, 120, 400, 100, 600);
        GistExport.Out o = GistExport.clean(r);
        check("300 spm is a leaked lifetime counter, so strokes are null", o.strokes, null);
        check("and so is the rate", o.strokeRate, null);
        r.st = 50;
        o = GistExport.clean(r);
        check("25 spm is kept", o.strokeRate, 25.0);
    }

    private static void archiveRowsMatchingTheLogAreDropped() {
        List<GistExport.Row> log = new ArrayList<>();
        log.add(row(1_790_000_000_000L, 600, 2000, 120, 250));
        List<GistExport.Row> archive = new ArrayList<>();
        archive.add(row(1_790_000_120_000L, 600, 2040, 120, 250));   // same piece, 2 min and 2% off
        archive.add(row(1_790_000_000_000L - 86_400_000L, 600, 2000, 120, 250));   // a day earlier
        List<GistExport.Row> merged = GistExport.merge(log, archive);
        check("the log row and the earlier archive row survive", merged.size(), 2);
    }

    private static void oldClockRowsAreLeftOut() {
        List<GistExport.Row> rows = new ArrayList<>();
        rows.add(row(5_000_000L, 600, 2000, 120, 250));   // 1970: clock never set
        rows.add(row(1_790_000_000_000L, 600, 2000, 120, 250));
        GistExport.Files f = GistExport.build(rows, 1_790_100_000_000L, null);
        check("only the dated row is exported", f.rows, 1);
    }

    private static void summaryUsesThreeMinuteRows() {
        List<GistExport.Row> rows = new ArrayList<>();
        rows.add(row(1_790_000_000_000L, 600, 2000, 120, 250));
        rows.add(row(1_790_001_000_000L, 60, 200, 300, 25));   // a one-minute sprint
        rows.add(row(1_790_002_000_000L, 1200, 4100, 110, 500));
        List<GistExport.Out> outs = new ArrayList<>();
        for (GistExport.Row r : rows) {
            outs.add(GistExport.clean(r));
        }
        GistExport.Summary s = GistExport.summarise(outs, 1_790_003_000_000L);
        check("the sprint is not the typical power", s.typicalWatts, 110L);
        check("nor the best 3+ minute row", s.best.avgWatts, 120.0);
        check("longest is the 4,100 m row", s.longest.meters, 4100L);
    }

    private static GistExport.Row row(long t, int d, double m, double w, int st) {
        GistExport.Row r = new GistExport.Row();
        r.t = t;
        r.d = d;
        r.m = m;
        r.w = w;
        r.sp = m > 0 ? d / m * 500 : 0;
        r.sp = Math.round(r.sp * 10) / 10.0;
        r.st = st;
        r.pw = w * 1.6;
        r.g = "HEAD RACE";
        return r;
    }

    /**
     * rows.tsv, one row a line: t d m w sp st pw j bs profile source game ss ws (ss/ws comma
     * separated, game last but two so it may hold spaces). Written by gist-export-check.js.
     */
    private static void dump(String tsv, long now, String outDir) throws Exception {
        List<GistExport.Row> log = new ArrayList<>();
        List<GistExport.Row> archive = new ArrayList<>();
        for (String line : Files.readAllLines(new File(tsv).toPath(), StandardCharsets.UTF_8)) {
            if (line.isEmpty()) {
                continue;
            }
            String[] f = line.split("\t", -1);
            GistExport.Row r = new GistExport.Row();
            r.t = Long.parseLong(f[0]);
            r.d = Integer.parseInt(f[1]);
            r.m = Double.parseDouble(f[2]);
            r.w = Double.parseDouble(f[3]);
            r.sp = Double.parseDouble(f[4]);
            r.st = Integer.parseInt(f[5]);
            r.pw = Double.parseDouble(f[6]);
            r.j = Double.parseDouble(f[7]);
            r.bs = Integer.parseInt(f[8]);
            r.profile = f[9];
            r.source = f[10];
            r.g = f[11];
            r.ss = ints(f[12]);
            r.ws = ints(f[13]);
            if ("tablet session log".equals(r.source)) {
                log.add(r);
            } else {
                archive.add(r);
            }
        }
        Map<String, String> links = new LinkedHashMap<>();
        links.put("json", "https://example.invalid/raw/sessions.json");
        links.put("csv", "https://example.invalid/raw/sessions.csv");
        GistExport.Files out = GistExport.build(GistExport.merge(log, archive), now, links);
        new File(outDir).mkdirs();
        for (Map.Entry<String, String> e : out.files.entrySet()) {
            try (FileOutputStream o = new FileOutputStream(new File(outDir, e.getKey()))) {
                o.write(e.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        System.out.println(out.rows + " rows");
    }

    private static int[] ints(String s) {
        if (s.isEmpty()) {
            return new int[0];
        }
        String[] p = s.split(",");
        int[] a = new int[p.length];
        for (int i = 0; i < p.length; i++) {
            a[i] = Integer.parseInt(p[i]);
        }
        return a;
    }

    private static void check(String what, Object got, Object want) {
        boolean ok = want == null ? got == null : want.equals(got);
        System.out.println((ok ? "  ok   " : "  FAIL ") + what + (ok ? "" : "  got " + got + ", want " + want));
        if (!ok) {
            failures++;
        }
    }
}
