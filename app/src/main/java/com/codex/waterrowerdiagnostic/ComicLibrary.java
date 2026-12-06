package com.codex.waterrowerdiagnostic;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where COMICS issues come from: the ones shipped in the APK ({@code assets/comics}) and the ones
 * the laptop has handed over since ({@code files/comics}), so a new story or this week's news
 * reaches the tablet without a rebuild. A downloaded issue replaces a shipped one with the same id.
 *
 * <p>Every issue is parsed and validated before it is shown; one that fails is skipped, never
 * half-drawn. The laptop is only ever asked over the home network, like everything else.
 */
final class ComicLibrary {

    private static final String DIR = "comics";
    private static final int MAX_BYTES = 768 * 1024;
    /**
     * Daily papers (3.33) arrive one a day; a downloaded one older than this is deleted. Longer than
     * the 30 days the laptop offers, so a pruned paper is never fetched again, and decided by the
     * paper's own date alone - never by whether the laptop still lists it. Collection stamps live
     * in the rower's records, so a collected paper stays collected after its file goes.
     */
    static final int KEEP_DAILY_DAYS = 45;
    private static final ExecutorService NET = Executors.newSingleThreadExecutor();
    /**
     * Moves whenever a sync saves a new or changed issue or prunes one, so an open COMICS screen
     * can notice issues that arrived after it loaded (the shelf is built once, and syncs run on
     * discovery and hourly while WAKE is in front). Written only by the single sync thread.
     */
    private static volatile int changes;

    interface Reporter {
        void report(String type, JSONObject payload);
    }

    private ComicLibrary() {
    }

    /** See {@link #changes}: compare with the value read before the last {@link #loadAll}. */
    static int changes() {
        return changes;
    }

    /** Every valid issue, shipped then downloaded, by id. Slow-ish (parses JSON): not on the UI thread. */
    static List<ComicIssue> loadAll(Context ctx, List<String> problems) {
        Map<String, ComicIssue> byId = new LinkedHashMap<>();
        try {
            String[] names = ctx.getAssets().list(DIR);
            if (names != null) {
                for (String name : names) {
                    if (!name.endsWith(".json")) {
                        continue;
                    }
                    try (InputStream in = ctx.getAssets().open(DIR + "/" + name)) {
                        add(byId, read(in), "asset " + name, problems);
                    } catch (IOException | RuntimeException e) {
                        problems.add("asset " + name + ": " + e.getMessage());
                    }
                }
            }
        } catch (IOException e) {
            problems.add("assets: " + e.getMessage());
        }
        pruneOldDailies(new File(ctx.getFilesDir(), DIR));
        File[] files = new File(ctx.getFilesDir(), DIR).listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.getName().endsWith(".json")) {
                    continue;
                }
                try (InputStream in = new java.io.FileInputStream(f)) {
                    add(byId, read(in), "download " + f.getName(), problems);
                } catch (IOException | RuntimeException e) {
                    problems.add("download " + f.getName() + ": " + e.getMessage());
                }
            }
        }
        return new ArrayList<>(byId.values());
    }

    private static void add(Map<String, ComicIssue> byId, String json, String where, List<String> problems) {
        ComicIssue issue = ComicIssue.parse(json);
        List<String> errs = issue.validate();
        if (!errs.isEmpty()) {
            problems.add(where + ": " + errs.size() + " problem(s), first: " + errs.get(0));
            return;
        }
        byId.put(issue.id, issue);
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            if (out.size() > MAX_BYTES) {
                throw new IOException("issue too large");
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /**
     * Fetch any issue the laptop has that this tablet lacks or has an older copy of. Runs on its own
     * thread; reports a forced {@code comic-sync} event with what changed. Never throws.
     */
    static void syncSoon(Context ctx, String laptopUrl, Reporter reporter) {
        if (laptopUrl == null || laptopUrl.isEmpty()) {
            return;
        }
        final Context app = ctx.getApplicationContext();
        NET.execute(() -> {
            JSONObject report = new JSONObject();
            try {
                int fetched = 0;
                int same = 0;
                List<String> bad = new ArrayList<>();
                String listing;
                try {
                    listing = get(laptopUrl + "/api/comics");
                } catch (IOException first) {
                    // Right after launch the network can still be coming up (seen on the
                    // emulator): one more try, then give up until the next discovery.
                    Thread.sleep(20000);
                    listing = get(laptopUrl + "/api/comics");
                }
                JSONObject list = new JSONObject(listing);
                JSONArray issues = list.optJSONArray("issues");
                File dir = new File(app.getFilesDir(), DIR);
                if (issues != null && issues.length() > 0 && !dir.isDirectory() && !dir.mkdirs()) {
                    throw new IOException("cannot make " + dir);
                }
                for (int i = 0; issues != null && i < issues.length(); i++) {
                    JSONObject o = issues.getJSONObject(i);
                    String id = o.optString("id");
                    String sha = o.optString("sha1");
                    if (!id.matches("[a-z0-9][a-z0-9-]{0,39}")) {
                        continue;
                    }
                    if (tooOld(id)) {
                        continue; // would only be pruned again on the next load
                    }
                    File local = new File(dir, id + ".json");
                    if (sha.equals(sha1(local)) || sha.equals(assetSha1(app, id))) {
                        same++;
                        continue;
                    }
                    String json = get(laptopUrl + "/api/comics/" + id + ".json");
                    ComicIssue issue = ComicIssue.parse(json);
                    List<String> errs = issue.validate();
                    if (!errs.isEmpty() || !issue.id.equals(id)) {
                        bad.add(id + ": " + (errs.isEmpty() ? "id mismatch" : errs.get(0)));
                        continue;
                    }
                    File tmp = new File(dir, id + ".json.tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write(json.getBytes(StandardCharsets.UTF_8));
                    }
                    if (!tmp.renameTo(local)) {
                        throw new IOException("cannot save " + id);
                    }
                    fetched++;
                    changes++;
                }
                int pruned = pruneOldDailies(dir);
                if (pruned > 0) {
                    changes++;
                }
                report.put("ok", true);
                report.put("fetched", fetched);
                if (pruned > 0) {
                    report.put("pruned", pruned);
                }
                report.put("unchanged", same);
                if (!bad.isEmpty()) {
                    report.put("rejected", new JSONArray(bad));
                }
            } catch (Throwable e) {
                try {
                    report.put("ok", false);
                    report.put("error", String.valueOf(e.getMessage()));
                } catch (Exception ignored) {
                    // nothing more to say
                }
            }
            if (reporter != null) {
                try {
                    reporter.report("comic-sync", report);
                } catch (Throwable ignored) {
                    // a report must never take the app down
                }
            }
        });
    }

    /** Whether an id is a daily paper ({@code daily-YYYY-MM-DD}) dated more than KEEP_DAILY_DAYS ago. */
    static boolean tooOld(String id) {
        if (id == null || !id.startsWith("daily-") || !ComicIssue.isDate(id.substring(6))) {
            return false;
        }
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            long day = f.parse(id.substring(6)).getTime();
            return System.currentTimeMillis() - day > (KEEP_DAILY_DAYS + 1) * 86400000L;
        } catch (java.text.ParseException e) {
            return false;
        }
    }

    /** Deletes downloaded daily papers past KEEP_DAILY_DAYS. Never throws; returns how many went. */
    static int pruneOldDailies(File dir) {
        File[] files = dir.listFiles();
        int n = 0;
        if (files == null) {
            return 0;
        }
        for (File f : files) {
            String name = f.getName();
            if (name.endsWith(".json") && tooOld(name.substring(0, name.length() - 5)) && f.delete()) {
                n++;
            }
        }
        return n;
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(4000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException(url.replaceAll("^https?://[^/]+", "") + " answered " + code);
            }
            try (InputStream in = c.getInputStream()) {
                return read(in);
            }
        } finally {
            c.disconnect();
        }
    }

    private static String sha1(File f) {
        if (!f.isFile()) {
            return "";
        }
        try (InputStream in = new java.io.FileInputStream(f)) {
            return sha1(read(in));
        } catch (IOException e) {
            return "";
        }
    }

    private static String assetSha1(Context ctx, String id) {
        try (InputStream in = ctx.getAssets().open(DIR + "/" + id + ".json")) {
            return sha1(read(in));
        } catch (IOException e) {
            return "";
        }
    }

    static String sha1(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) {
                b.append(String.format("%02x", x & 0xFF));
            }
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
