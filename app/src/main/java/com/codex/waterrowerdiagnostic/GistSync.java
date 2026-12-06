package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps the rower's agent link - a secret GitHub gist - current from the tablet itself, so the
 * laptop can stay off (3.30). The rower asked for it; it is the second deliberate exception to
 * "network traffic stays local", after the gist itself.
 *
 * <p>The token arrives once from the laptop dashboard ({@code GET /api/tablet-gist/setup}), where the
 * rower pasted a token that can only edit gists. It is kept in its own preferences file,
 * {@value #PREFS}, and nowhere else: not in {@link PersonalBests} (whose every key goes into the
 * laptop backup), not in any event, not in the log. The laptop deletes its copy on hand-over.
 *
 * <p>After every committed row, and once at start-up, the primary rower's log plus the archive the
 * laptop handed over is turned into the same three files the laptop used to push
 * ({@link GistExport}) and written to the gist - only when they changed. All network work is on one
 * background thread. Never runs for the demo rower or on an emulator; MainActivity checks both and
 * so does {@link #allowed()}.
 */
final class GistSync {

    /** What the activity gets told after each attempt. Carries no token. */
    interface Reporter {
        void report(JSONObject payload);
    }

    /** Supplies the rows to export, read on the background thread. */
    interface RowSource {
        List<SessionLog.Session> sessions();

        String profileId();
    }

    static final String PREFS = "wake-gist";
    private static final String K_TOKEN = "token";
    private static final String K_GIST = "gist";
    private static final String K_OWNER = "owner";
    private static final String K_ARCHIVE = "archive";
    private static final String K_HASH = "hash";
    private static final String K_PUSHED_AT = "pushedAt";
    private static final String K_ROWS = "rows";
    private static final String K_ERROR = "error";
    private static final String K_ACKED = "acked";

    private static final String API = "https://api.github.com/gists/";
    private static final String RAW = "https://gist.githubusercontent.com/";
    /** Rows are a few KB each with their series; refuse an archive that is clearly not ours. */
    private static final int MAX_ARCHIVE_ROWS = 4000;

    private final SharedPreferences prefs;
    private final Reporter reporter;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "wake-gist");
        t.setDaemon(true);
        return t;
    });

    GistSync(Context context, Reporter reporter) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.reporter = reporter;
    }

    /** True once the tablet holds a token and knows its gist. */
    boolean configured() {
        return !prefs.getString(K_TOKEN, "").isEmpty() && !prefs.getString(K_GIST, "").isEmpty();
    }

    /** Emulators never hold the token, whatever started them. */
    static boolean allowed() {
        // Narrow on purpose: the emulator's own hardware and model names, nothing a real tablet's
        // build could happen to contain.
        String hw = String.valueOf(Build.HARDWARE);
        String model = String.valueOf(Build.MODEL);
        return !("ranchu".equals(hw) || "goldfish".equals(hw) || model.contains("sdk_gphone")
                || model.contains("Android SDK built for") || model.contains("Emulator"));
    }

    /**
     * Asks the laptop whether the rower has sent a token over. Quiet when there is none (404), which
     * is every launch but one. If there is, stores it and pushes at once, then tells the laptop it can
     * stop pushing.
     */
    void collectFromLaptop(String laptopUrl, RowSource rows) {
        if (!allowed() || laptopUrl == null || laptopUrl.isEmpty()) {
            return;
        }
        worker.execute(() -> guarded("handover", () -> collect(laptopUrl, rows)));
    }

    /** On the worker thread. */
    private void collect(String laptopUrl, RowSource rows) {
        String profile = safe(rows.profileId());
        HttpURLConnection c = null;
        JSONObject setup;
        try {
            c = (HttpURLConnection) new URL(laptopUrl + "/api/tablet-gist/setup?profile=" + profile)
                    .openConnection();
            c.setConnectTimeout(2500);
            c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/json");
            if (c.getResponseCode() != 200) {
                return;
            }
            setup = new JSONObject(read(c.getInputStream(), 8 * 1024 * 1024));
        } catch (IOException | JSONException e) {
            return;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
        String token = setup.optString("token", "");
        String gist = setup.optString("gistId", "");
        if (token.isEmpty() || !gist.matches("[0-9a-fA-F]{20,40}")) {
            return;
        }
        JSONArray archive = setup.optJSONArray("archive");
        if (archive != null && archive.length() > MAX_ARCHIVE_ROWS) {
            archive = null;
        }
        prefs.edit()
                .putString(K_TOKEN, token)
                .putString(K_GIST, gist)
                .putString(K_OWNER, setup.optString("owner", ""))
                .putString(K_ARCHIVE, archive == null ? "[]" : archive.toString())
                .remove(K_HASH)
                .putBoolean(K_ACKED, false)
                .apply();
        boolean ok = pushNow("handover", rows);
        if (ok) {
            ack(laptopUrl);
        }
    }

    /**
     * A task on an executor thread that throws reaches Android's default handler, which kills the
     * app - mid-row. Nothing in a background push is worth that: report it and carry on.
     */
    private void guarded(String reason, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            try {
                JSONObject p = new JSONObject();
                p.put("reason", reason);
                p.put("ok", false);
                p.put("http", 0);
                p.put("error", "crash avoided: " + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : ": " + e.getMessage()));
                reporter.report(p);
            } catch (JSONException | RuntimeException ignored) {
                // nothing more to do
            }
        }
    }

    /** Push if the export changed since the last good push. Call after a row is committed. */
    void pushSoon(String reason, RowSource rows, String laptopUrl) {
        if (!allowed() || !configured()) {
            return;
        }
        worker.execute(() -> guarded(reason, () -> {
            if (pushNow(reason, rows) && !prefs.getBoolean(K_ACKED, false) && laptopUrl != null
                    && !laptopUrl.isEmpty()) {
                ack(laptopUrl);
            }
        }));
    }

    /** On the worker thread. True when the gist now holds the current export. */
    private boolean pushNow(String reason, RowSource source) {
        String token = prefs.getString(K_TOKEN, "");
        String gist = prefs.getString(K_GIST, "");
        if (token.isEmpty() || gist.isEmpty()) {
            return false;
        }
        long started = System.currentTimeMillis();
        String profile = safe(source.profileId());
        List<GistExport.Row> log = new ArrayList<>();
        for (SessionLog.Session s : source.sessions()) {
            if (s == null || s.simulated || s.undated) {
                continue;
            }
            log.add(row(s, profile));
        }
        List<GistExport.Row> archive = archiveRows(profile);
        Map<String, String> links = null;
        String owner = prefs.getString(K_OWNER, "");
        if (!owner.isEmpty()) {
            String base = RAW + owner + "/" + gist + "/raw/";
            links = new LinkedHashMap<>();
            links.put("json", base + "sessions.json");
            links.put("csv", base + "sessions.csv");
        }
        GistExport.Files files = GistExport.build(GistExport.merge(log, archive), started, links);
        if (files.hash.equals(prefs.getString(K_HASH, ""))) {
            return true;
        }
        int code = 0;
        String error = "";
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            JSONObject named = new JSONObject();
            for (Map.Entry<String, String> e : files.files.entrySet()) {
                named.put(e.getKey(), new JSONObject().put("content", e.getValue()));
            }
            body.put("files", named);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c = (HttpURLConnection) new URL(API + gist).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            // POST updates a gist the same as PATCH, and HttpURLConnection has no PATCH.
            c.setRequestMethod("POST");
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            c.setRequestProperty("User-Agent", "WAKE-rowing-app");
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(data.length);
            c.setDoOutput(true);
            try (OutputStream out = c.getOutputStream()) {
                out.write(data);
            }
            code = c.getResponseCode();
            if (code != 200) {
                error = explain(code, c.getErrorStream());
            }
        } catch (IOException | JSONException e) {
            error = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
        boolean ok = code == 200;
        SharedPreferences.Editor edit = prefs.edit();
        if (ok) {
            edit.putString(K_HASH, files.hash).putLong(K_PUSHED_AT, System.currentTimeMillis())
                    .putInt(K_ROWS, files.rows).putString(K_ERROR, "");
        } else {
            edit.putString(K_ERROR, error.length() > 160 ? error.substring(0, 160) : error);
        }
        edit.apply();
        try {
            JSONObject p = new JSONObject();
            p.put("reason", reason);
            p.put("ok", ok);
            p.put("http", code);
            p.put("rows", files.rows);
            p.put("ms", System.currentTimeMillis() - started);
            if (!ok) {
                p.put("error", error);
            }
            reporter.report(p);
        } catch (JSONException ignored) {
            // the report is a courtesy
        }
        return ok;
    }

    private void ack(String laptopUrl) {
        HttpURLConnection c = null;
        try {
            byte[] data = new JSONObject().put("ok", true).put("rows", prefs.getInt(K_ROWS, 0))
                    .toString().getBytes(StandardCharsets.UTF_8);
            c = (HttpURLConnection) new URL(laptopUrl + "/api/tablet-gist/ack").openConnection();
            c.setConnectTimeout(2500);
            c.setReadTimeout(2500);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(data.length);
            c.setDoOutput(true);
            try (OutputStream out = c.getOutputStream()) {
                out.write(data);
            }
            if (c.getResponseCode() == 200) {
                prefs.edit().putBoolean(K_ACKED, true).apply();
            }
        } catch (IOException | JSONException ignored) {
            // the laptop is usually off; the next push tries again
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    /** The log's floats as the backup writes them (one decimal), so both exports see equal numbers. */
    static GistExport.Row row(SessionLog.Session s, String profile) {
        GistExport.Row r = new GistExport.Row();
        r.t = s.startedAt;
        r.d = s.durationSeconds;
        r.m = round1(s.metres);
        r.w = round1(s.avgWatts);
        r.sp = round1(s.avgSplit);
        r.st = s.strokes;
        r.pw = round1(s.peakWatts);
        r.j = Math.round(s.joules);
        r.g = s.game;
        r.bs = s.seriesBucketSeconds;
        r.ss = s.splitSeries;
        r.ws = s.wattsSeries;
        r.profile = profile;
        r.source = "tablet session log";
        return r;
    }

    private List<GistExport.Row> archiveRows(String profile) {
        List<GistExport.Row> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(K_ARCHIVE, "[]"));
            for (int i = 0; i < a.length() && i < MAX_ARCHIVE_ROWS; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null || o.optLong("t", 0L) <= 0) {
                    continue;
                }
                GistExport.Row r = new GistExport.Row();
                r.t = o.optLong("t");
                r.d = o.optInt("d");
                r.m = o.optDouble("m", 0);
                r.w = o.optDouble("w", 0);
                r.sp = o.optDouble("sp", 0);
                r.st = o.optInt("st");
                r.pw = o.optDouble("pw", 0);
                r.j = o.optDouble("j", 0);
                r.g = o.isNull("g") ? "" : o.optString("g", "");
                r.bs = o.optInt("bs", 30);
                r.ss = ints(o.optJSONArray("ss"));
                r.ws = ints(o.optJSONArray("ws"));
                r.profile = profile;
                r.source = o.optString("src", "rebuilt from link capture");
                out.add(r);
            }
        } catch (JSONException e) {
            return out;
        }
        return out;
    }

    private static int[] ints(JSONArray a) {
        if (a == null) {
            return new int[0];
        }
        int n = Math.min(a.length(), 2000);
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = a.optInt(i, 0);
        }
        return out;
    }

    private static double round1(float f) {
        if (Float.isNaN(f) || Float.isInfinite(f)) {
            return 0;
        }
        return Math.round(f * 10f) / 10.0;
    }

    private static String safe(String profile) {
        return profile != null && profile.matches("[A-Za-z0-9_-]{1,40}") ? profile : "rower";
    }

    private static String explain(int code, InputStream err) {
        String message = "";
        if (err != null) {
            try {
                message = new JSONObject(read(err, 16 * 1024)).optString("message", "");
            } catch (IOException | JSONException ignored) {
                message = "";
            }
        }
        String why = code == 401 ? "GitHub refused the token - paste a new one on the laptop dashboard"
                : code == 403 || code == 404 ? "the token cannot edit this gist"
                : "GitHub answered " + code;
        return why + (message.isEmpty() ? "" : " (" + message + ")");
    }

    private static String read(InputStream in, int limit) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > limit) {
                    throw new IOException("response too large");
                }
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
