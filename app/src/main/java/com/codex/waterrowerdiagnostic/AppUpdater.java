package com.codex.waterrowerdiagnostic;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * WAKE updates itself from the laptop (3.32, the rower's ask: "auto update... so you can push and
 * update it from here").
 *
 * <p>It reads the dashboard's {@code /downloads/version.json} - written by
 * {@code tools/publish-apk.sh} - and when that names a newer build, downloads the APK in the
 * background, checks it is this app at that version, and hands it to Android's own installer.
 *
 * <p><b>One tap is the floor.</b> Android 9 lets only system or device-owner apps install without
 * asking; for everything else {@link PackageInstaller} answers {@code STATUS_PENDING_USER_ACTION}
 * and the system shows "Do you want to install an update?". The first time, Android also asks to
 * allow WAKE as an install source (Settings, one switch); its own prompt walks through that.
 *
 * <p>When it may ask is the activity's call ({@code offerUpdate}): only with WAKE in front, on the
 * home screen, with no session running - an install closes the app. After an update it confirmed
 * from inside WAKE, {@link ReplacedReceiver} reopens WAKE; that is the only time WAKE ever starts
 * itself, and only within {@link #RELAUNCH_WINDOW_MS} of the rower tapping Install - the guardrail
 * is that WAKE is launched by hand, and this is the rower's own tap finishing.
 *
 * <p>Plain HTTP on the home network, like every other laptop call. A tampered APK cannot install:
 * Android refuses an update not signed with the installed app's key.
 */
final class AppUpdater {

    static final String PREFS = "wake-updater";
    private static final String KEY_COMMITTED_AT = "committedAt";
    private static final String KEY_PENDING_FROM = "pendingFrom";
    private static final String KEY_PENDING_TO = "pendingTo";
    private static final String KEY_LAST_STATUS = "lastStatus";
    private static final String KEY_LAST_MESSAGE = "lastMessage";
    static final String EXTRA_UPDATED = "wake.updated";
    static final long RELAUNCH_WINDOW_MS = 10 * 60 * 1000L;
    private static final int MAX_APK_BYTES = 64 * 1024 * 1024;

    interface Host {
        /** A forced event to the laptop. Called on any thread. */
        void report(String type, JSONObject payload);

        /** A verified update is on disk; the activity decides whether now is a good moment. */
        void updateReady(int versionCode, String versionName);
    }

    /**
     * WAKE's activity while it is resumed, else null. The installer's prompt is started from it,
     * so it opens on top of WAKE (Cancel returns to WAKE) - never as a new task over whatever else
     * is on screen, which on the tablet's kiosk would be Ergatta.
     */
    private static volatile java.lang.ref.WeakReference<android.app.Activity> front;

    static void setFront(android.app.Activity activity) {
        front = activity == null ? null : new java.lang.ref.WeakReference<>(activity);
    }

    private final Context app;
    private final Host host;
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private volatile int readyCode;
    private volatile String readyName = "";
    private volatile File readyFile;
    /** The newest build already offered this run: a Cancel is not asked again until next launch. */
    private int offeredCode;
    private volatile boolean checking;

    AppUpdater(Context context, Host host) {
        this.app = context.getApplicationContext();
        this.host = host;
    }

    /**
     * Call once at start-up: reports an update that just landed, or one the rower cancelled, and
     * clears out downloads this version has already passed.
     */
    void onLaunch() {
        SharedPreferences p = prefs();
        int to = p.getInt(KEY_PENDING_TO, 0);
        if (to > 0) {
            JSONObject o = new JSONObject();
            try {
                o.put("stage", BuildConfig.VERSION_CODE >= to ? "installed" : "not-installed");
                o.put("from", p.getInt(KEY_PENDING_FROM, 0));
                o.put("to", to);
                o.put("running", BuildConfig.VERSION_CODE);
                String status = p.getString(KEY_LAST_STATUS, null);
                if (status != null) {
                    o.put("status", status);
                }
            } catch (Exception ignored) {
                // reporting only
            }
            p.edit().remove(KEY_PENDING_TO).remove(KEY_PENDING_FROM).remove(KEY_COMMITTED_AT)
                    .remove(KEY_LAST_STATUS).remove(KEY_LAST_MESSAGE).apply();
            report(o);
        }
        net.execute(() -> {
            File[] old = dir().listFiles();
            if (old != null) {
                for (File f : old) {
                    // wake-<code>.apk: anything at or below the running version is spent.
                    int code = codeOf(f.getName());
                    if (code <= BuildConfig.VERSION_CODE && !f.delete()) {
                        f.deleteOnExit();
                    }
                }
            }
        });
    }

    /** Asks the laptop whether there is a newer build and fetches it. Never throws; cheap if not. */
    void checkSoon(String laptopUrl) {
        if (laptopUrl == null || laptopUrl.isEmpty() || checking) {
            return;
        }
        checking = true;
        net.execute(() -> {
            try {
                check(laptopUrl);
            } catch (Throwable e) {
                JSONObject o = new JSONObject();
                try {
                    o.put("stage", "check-failed");
                    o.put("error", String.valueOf(e.getMessage()));
                } catch (Exception ignored) {
                    // reporting only
                }
                report(o);
            } finally {
                checking = false;
            }
        });
    }

    private void check(String laptopUrl) throws Exception {
        JSONObject v = new JSONObject(new String(get(laptopUrl + "/downloads/version.json", 64 * 1024),
                StandardCharsets.UTF_8));
        int code = v.optInt("versionCode", 0);
        String name = v.optString("versionName", "");
        if (code <= BuildConfig.VERSION_CODE) {
            return;
        }
        if (code == readyCode && readyFile != null && readyFile.isFile()) {
            host.updateReady(code, name);
            return;
        }
        File target = new File(dir(), "wake-" + code + ".apk");
        File tmp = new File(dir(), "wake-" + code + ".apk.part");
        byte[] apk = get(laptopUrl + "/downloads/ergatta-row-diagnostic-debug.apk", MAX_APK_BYTES);
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(apk);
        }
        // version.json is written last by the publish script, but a check can still land between
        // the APK copy and it: insist the file really is this app at the advertised version.
        PackageInfo info = app.getPackageManager().getPackageArchiveInfo(tmp.getPath(), 0);
        if (info == null || !app.getPackageName().equals(info.packageName) || versionCode(info) != code) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            JSONObject o = new JSONObject();
            o.put("stage", "rejected");
            o.put("advertised", code);
            o.put("found", info == null ? "not an apk" : info.packageName + " " + versionCode(info));
            report(o);
            return;
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("cannot save the update");
        }
        readyFile = target;
        readyName = name;
        readyCode = code;
        JSONObject o = new JSONObject();
        o.put("stage", "downloaded");
        o.put("from", BuildConfig.VERSION_CODE);
        o.put("to", code);
        o.put("bytes", apk.length);
        report(o);
        host.updateReady(code, name);
    }

    /** A verified build newer than this one that has not been offered yet this run. */
    boolean hasOffer() {
        return readyCode > BuildConfig.VERSION_CODE && readyCode != offeredCode
                && readyFile != null && readyFile.isFile();
    }

    String offerName() {
        return readyName;
    }

    /**
     * Hands the download to Android's installer, which shows the system prompt. The caller has
     * already saved everything an install would lose (it closes the app).
     */
    void install() {
        final File apk = readyFile;
        final int code = readyCode;
        if (apk == null || code <= BuildConfig.VERSION_CODE) {
            return;
        }
        offeredCode = code;
        prefs().edit()
                .putLong(KEY_COMMITTED_AT, System.currentTimeMillis())
                .putInt(KEY_PENDING_FROM, BuildConfig.VERSION_CODE)
                .putInt(KEY_PENDING_TO, code)
                .remove(KEY_LAST_STATUS)
                .apply();
        net.execute(() -> {
            JSONObject o = new JSONObject();
            try {
                PackageInstaller pi = app.getPackageManager().getPackageInstaller();
                // A session left over from an earlier offer (cancelled, or the app was killed
                // mid-prompt) would leave its dialog behind; only the newest one may ask.
                for (PackageInstaller.SessionInfo old : pi.getMySessions()) {
                    try {
                        pi.abandonSession(old.getSessionId());
                    } catch (RuntimeException ignored) {
                        // already gone
                    }
                }
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(app.getPackageName());
                params.setSize(apk.length());
                int id = pi.createSession(params);
                try (PackageInstaller.Session session = pi.openSession(id)) {
                    try (InputStream in = new FileInputStream(apk);
                         OutputStream out = session.openWrite("wake.apk", 0, apk.length())) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                        session.fsync(out);
                    }
                    Intent status = new Intent(app, StatusReceiver.class).setAction(StatusReceiver.ACTION);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 31) {
                        flags |= PendingIntent.FLAG_MUTABLE;   // the installer fills in the extras
                    }
                    PendingIntent pending = PendingIntent.getBroadcast(app, 7, status, flags);
                    session.commit(pending.getIntentSender());
                }
                o.put("stage", "prompted");
                o.put("from", BuildConfig.VERSION_CODE);
                o.put("to", code);
                o.put("installsAllowed", Build.VERSION.SDK_INT < 26
                        || app.getPackageManager().canRequestPackageInstalls());
            } catch (Throwable e) {
                prefs().edit().remove(KEY_COMMITTED_AT).remove(KEY_PENDING_TO).apply();
                try {
                    o.put("stage", "install-failed");
                    o.put("error", String.valueOf(e.getMessage()));
                } catch (Exception ignored) {
                    // reporting only
                }
            }
            report(o);
        });
    }

    private void report(JSONObject payload) {
        try {
            host.report("app-update", payload);
        } catch (Throwable ignored) {
            // a report must never take the app down
        }
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private File dir() {
        File d = new File(app.getCacheDir(), "update");
        if (!d.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            d.mkdirs();
        }
        return d;
    }

    private static int codeOf(String fileName) {
        try {
            String s = fileName.replaceAll("^wake-", "").replaceAll("\\.apk(\\.part)?$", "");
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @SuppressWarnings("deprecation")
    private static int versionCode(PackageInfo info) {
        return info.versionCode;
    }

    private static byte[] get(String url, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(4000);
            c.setReadTimeout(20000);
            c.setUseCaches(false);
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException(url.replaceAll("^https?://[^/]+", "") + " answered " + code);
            }
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > max) {
                        throw new IOException("too large");
                    }
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    /**
     * The installer's answer. Not exported: only the PendingIntent this app made can reach it, so
     * no other app can hand it an activity to start.
     */
    public static final class StatusReceiver extends BroadcastReceiver {
        static final String ACTION = BuildConfig.APPLICATION_ID + ".UPDATE_STATUS";

        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION.equals(intent.getAction())) {
                return;
            }
            int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                java.lang.ref.WeakReference<android.app.Activity> ref = front;
                android.app.Activity activity = ref == null ? null : ref.get();
                if (confirm != null && activity != null && !activity.isFinishing()) {
                    activity.startActivity(confirm);
                    return;
                }
                // WAKE left the screen between asking and the installer answering: no prompt
                // over another app. The offer comes back next launch.
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .remove(KEY_COMMITTED_AT)
                        .putString(KEY_LAST_STATUS, "not-in-front")
                        .apply();
                return;
            }
            SharedPreferences.Editor e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
            e.putString(KEY_LAST_STATUS, statusName(status));
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            if (msg != null) {
                e.putString(KEY_LAST_MESSAGE, msg.length() > 160 ? msg.substring(0, 160) : msg);
            }
            if (status != PackageInstaller.STATUS_SUCCESS) {
                // Cancelled or failed: nothing will replace the app, so nothing may relaunch it.
                e.remove(KEY_COMMITTED_AT);
            }
            e.apply();
        }

        private static String statusName(int status) {
            switch (status) {
                case PackageInstaller.STATUS_SUCCESS:
                    return "success";
                case PackageInstaller.STATUS_FAILURE_ABORTED:
                    return "cancelled";
                case PackageInstaller.STATUS_FAILURE_BLOCKED:
                    return "blocked";
                case PackageInstaller.STATUS_FAILURE_CONFLICT:
                    return "conflict";
                case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                    return "incompatible";
                case PackageInstaller.STATUS_FAILURE_INVALID:
                    return "invalid";
                case PackageInstaller.STATUS_FAILURE_STORAGE:
                    return "storage";
                default:
                    return "status " + status;
            }
        }
    }

    /**
     * Android tells the new version it has replaced the old one. If the rower confirmed that
     * update from inside WAKE in the last few minutes, open WAKE again - they were using it. Any
     * other update (from the browser, say) leaves the tablet as it is.
     */
    public static final class ReplacedReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
                return;
            }
            SharedPreferences p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            long at = p.getLong(KEY_COMMITTED_AT, 0L);
            // commit, not apply: this process can be gone before an async write lands, and the
            // emulator delivered a second MY_PACKAGE_REPLACED 20 s later that found it still set.
            p.edit().remove(KEY_COMMITTED_AT).commit();
            long age = System.currentTimeMillis() - at;
            if (at <= 0L || age < 0L || age > RELAUNCH_WINDOW_MS) {
                return;
            }
            Intent launch = new Intent(context, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_UPDATED, true);
            context.startActivity(launch);
        }
    }
}
