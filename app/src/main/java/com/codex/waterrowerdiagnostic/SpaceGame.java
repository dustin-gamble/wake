package com.codex.waterrowerdiagnostic;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.util.Locale;

/**
 * SPACE: a 3D dogfight round a refinery station, flown by rowing. Every drive fires; the coasted boat
 * speed closes the gap on the target; waves get harder and shoot back; a shielded gunship every fourth
 * wave needs a ten-second surge. No game over: shields down only slows you until they recharge.
 *
 * <p>Built like {@link CoastFlightGame}: a {@link GameView} (coasted speed, rowing clock, vitals strip)
 * with a WebGL page in {@code assets/space/} stacked on top of it. The page is our own renderer and
 * generates every model and texture in code; the WebView refuses network loads.
 *
 * <p>The drive is found here, not in the page, with FIRE BRIGADE's detector ({@link #stepDrive()},
 * {@link #shotK()}, {@link #liveK()} - the same code STARSHIP took in 3.35.1): each drive fires once at
 * mid-drive, and the shot's {@code k} (this stroke's power over the rower's typical) goes to the page
 * in the next feed, which is pushed at once. The page scores a hit when the bolt lands.
 *
 * <p>Every visit loads the page fresh (a new game, so "best wave in one visit" means what it says),
 * and leaving the screen unloads it so a hidden WebGL context does not hold the tablet's GPU memory.
 */
class SpaceGame extends GameView {

    /** What the game needs from the activity. */
    interface Host {
        /** The page asked to go back. */
        void onSpaceHome();

        /** Something worth seeing from the laptop: the engine, a perf line, or a failure. */
        void onSpaceReport(String stage, String detail);
    }

    private static final String PAGE = "file:///android_asset/space/space.html";
    /** Record: the highest wave reached in one visit. */
    static final String K_BEST = "space.best";
    /** Record: raiders and gunships destroyed, lifetime. */
    static final String K_KILLS = "space.kills";
    /** ~12Hz. The page eases between samples; a shot is pushed at once, not on this clock. */
    private static final long PUSH_INTERVAL_MS = 50;
    private static final int MAX_CONSOLE_REPORTS = 12;
    /** Engine, perf every 60 s, scale changes: a long row sends ~100. More than this is a loop. */
    private static final int MAX_PAGE_REPORTS = 400;
    private static final long TICK_MS = 100;
    /** Hidden this long, the page is unloaded (after its last perf report has gone). */
    private static final long UNLOAD_AFTER_MS = 600;
    /** A real visit cannot kill more than this; a page bug calling addKill in a loop can. */
    private static final int MAX_KILLS_PER_VISIT = 5000;

    private final WebView web;
    private final PersonalBests bests;
    private final Host host;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile boolean pageReady;
    private volatile boolean visible;
    private String notice = "Fuelling the fighter…";
    private boolean failed;
    private long lastPushMs;
    private int consoleReports;
    private int pageReports;
    private int killsVisit;
    private boolean ticking;

    /* ---- shots waiting for the next feed ---- */
    private final float[] pendingK = new float[6];
    private int pendingCount;

    /* ---- the rower's numbers (FIRE BRIGADE's) ---- */
    private double peakWatts;
    private int lastMeterStroke = -1;
    private boolean meterPowered;
    private boolean judgedByCounter;
    private float powerK;
    private double lastStrokeAt = -100;
    private int strokesSeen;

    /* ---- the drive: catch and fire from the paddle (FIRE BRIGADE's stepDrive) ---- */
    /** Inside a drive found in {@link #strokePhase()}: from a rise off its low point to a fall off its peak. */
    private boolean inDrive;
    private float trough;
    private float drivePeak;
    private float fireAtPh = 0.5f;
    private boolean fireArmed;
    private double lastFireAt = -100;
    private double lastPhaseFireAt = -100;
    private double fireRateMean;
    private int fireCount;
    private float sessionK = 1f;
    private float heightK = 1f;
    private float lastKr;
    private double kRate;

    /* ---- engine flare: 0..1, the paddle accelerating (CoastFlight's trackDrive) ---- */
    private float drive;
    private double slowRate;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    SpaceGame(Context context, PersonalBests bests, Host host) {
        super(context);
        this.bests = bests;
        this.host = host;
        setBackgroundColor(Color.parseColor("#05040C"));

        web = new WebView(context);
        web.setBackgroundColor(Color.parseColor("#05040C"));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(false);
        settings.setAllowFileAccess(true);
        // Our own assets on file://, loaded by <script> tags. No cross-origin access and no network:
        // a stray remote URL fails here instead of reaching the internet.
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setBlockNetworkLoads(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setHorizontalScrollBarEnabled(false);
        web.setVerticalScrollBarEnabled(false);
        web.addJavascriptInterface(new Bridge(this), "WakeNative");

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage message) {
                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR
                        && consoleReports < MAX_CONSOLE_REPORTS) {
                    consoleReports++;
                    report("console", message.message() + " @" + message.lineNumber());
                }
                return true;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    fail("The space page did not load.");
                    report("page-error", String.valueOf(error != null ? error.getDescription() : ""));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // The page never navigates; a link would strand the rower in a browser.
                return true;
            }
        });
    }

    /** The visible game. The activity places this above the view in a stack. */
    View webView() {
        return web;
    }

    /** The home card's line: the best wave, or nothing yet. */
    static String cardLine(PersonalBests bests) {
        int best = Math.round(bests.get(K_BEST, 0f));
        return best > 0 ? "WAVE " + best : "NEW";
    }

    /* ================================================================ lifecycle ===== */

    @Override
    protected void onStart() {
        ui.removeCallbacks(unload);
        visible = true;
        pageReady = false;
        failed = false;
        consoleReports = 0;
        pageReports = 0;
        killsVisit = 0;
        pendingCount = 0;
        notice = "Fuelling the fighter…";
        resetDrive();
        web.setVisibility(View.VISIBLE);
        web.onResume();
        // A fresh page every visit: a new game, and the page re-signals ready().
        web.loadUrl(PAGE);
        if (!ticking) {
            ticking = true;
            ui.post(tick);
        }
    }

    @Override
    protected void onStop() {
        visible = false;
        ticking = false;
        ui.removeCallbacks(tick);
        pageReady = false;
        // The page's last perf line goes out on wakeSave; give it a moment, then free the GPU.
        web.evaluateJavascript("window.wakeSave&&window.wakeSave();", null);
        ui.postDelayed(unload, UNLOAD_AFTER_MS);
    }

    private final Runnable unload = new Runnable() {
        @Override
        public void run() {
            if (visible) {
                return;
            }
            web.loadUrl("about:blank");
            web.onPause();
        }
    };

    @Override
    protected boolean coveredByPage() {
        return pageReady;
    }

    /** Keeps this covered view's frame loop alive: it steps the coast and pushes the feed. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!ticking) {
                return;
            }
            nextFrame();
            ui.postDelayed(this, TICK_MS);
        }
    };

    private void resetDrive() {
        peakWatts = 0;
        lastMeterStroke = -1;
        meterPowered = false;
        judgedByCounter = false;
        powerK = 0;
        lastStrokeAt = -100;
        strokesSeen = 0;
        inDrive = false;
        trough = 0;
        drivePeak = 0;
        fireAtPh = 0.5f;
        fireArmed = false;
        lastFireAt = -100;
        lastPhaseFireAt = -100;
        fireRateMean = 0;
        fireCount = 0;
        sessionK = 1f;
        heightK = 1f;
        lastKr = 0;
        kRate = 0;
        drive = 0;
        slowRate = 0;
    }

    /* ================================================================ the frame ===== */

    @Override
    protected void render(Canvas canvas, float dt) {
        if (sessionSeconds - lastStrokeAt > 3.5) {
            powerK *= (float) Math.exp(-dt / 3.0);
        }
        stepDrive();
        trackDrive(dt);
        long now = System.currentTimeMillis();
        if (pendingCount > 0 || now - lastPushMs >= PUSH_INTERVAL_MS) {
            lastPushMs = now;
            pushFeed();
        }
        if (pageReady) {
            return;
        }
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        bold(canvas, "SPACE", cx, cy - dp(10), 20, ACCENT, Paint.Align.CENTER);
        label(canvas, notice, cx, cy + dp(14), 13, DIM, Paint.Align.CENTER);
    }

    private void trackDrive(float dt) {
        double rate = status != null ? status.meter.paddleRate : 0;
        slowRate += (rate - slowRate) * Math.min(1.0, dt / 0.6);
        float target = inDrive || (livePaddle() ? pulling() : rate > 40 && rate > slowRate * 1.03) ? 1f : 0f;
        drive += (target - drive) * Math.min(1f, dt * (target > drive ? 14f : 5f));
    }

    /**
     * The page must never re-derive speed or the clock: {@code s} is the coasted needle value and
     * {@code t} the rowing clock with its 15-second pause rule. {@code p}/{@code q} are this rower's
     * typical watts and speed, which set how fast the targets flee. {@code f} carries the shots fired
     * since the last push, each as its k.
     */
    private void pushFeed() {
        if (!pageReady) {
            pendingCount = 0;
            return;
        }
        int watts = status != null ? status.watts : 0;
        int rate = status != null ? status.strokeRate : 0;
        StringBuilder shots = new StringBuilder(8 + pendingCount * 6);
        for (int i = 0; i < pendingCount; i++) {
            if (i > 0) {
                shots.append(',');
            }
            shots.append(String.format(Locale.US, "%.2f", pendingK[i]));
        }
        pendingCount = 0;
        String js = String.format(Locale.US,
                "window.wakeFeed&&window.wakeFeed({w:%d,r:%d,s:%.3f,t:%.1f,n:%d,p:%.0f,q:%.2f,d:%.2f,"
                        + "c:%.2f,f:[%s]});",
                watts, rate, boat.value(), activeSeconds, strokesSinceStart, typicalWatts(),
                profile.typicalSpeed(), drive, driveProgress(), shots);
        web.evaluateJavascript(js, null);
    }

    /* ================================================================ the rower's strokes ===== */

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        // Peaks are read here, never in onStroke (which fires late, after power collapses).
        peakWatts = Math.max(peakWatts, s.watts);
        PulseMeter.Stroke st = s.meter.lastStroke;
        if (st != null && st.index != lastMeterStroke) {
            boolean first = lastMeterStroke < 0;
            lastMeterStroke = st.index;
            if (!first && !Double.isNaN(st.averagePowerW)) {
                boolean handover = !meterPowered && judgedByCounter;
                meterPowered = true;
                if (!handover) {
                    handleStroke(st.averagePowerW);
                }
            }
        }
        judgedByCounter = false;
    }

    @Override
    protected void onStroke(int watts) {
        // Before the pulse meter has measured a coast: the peak reading since the last stroke.
        if (!meterPowered) {
            handleStroke(peakWatts);
            judgedByCounter = true;
        }
        peakWatts = 0;
    }

    private double typicalWatts() {
        return Math.max(40.0, profile.typicalWatts());
    }

    private void handleStroke(double watts) {
        double now = sessionSeconds;
        float k = (float) (watts / typicalWatts());
        lastStrokeAt = now;
        strokesSeen++;
        powerK = strokesSeen == 1 ? k : powerK * 0.6f + k * 0.4f;
        float kc = Math.max(0.3f, Math.min(2f, k));
        heightK = strokesSeen == 1 ? kc : heightK * 0.35f + kc * 0.65f;
        sessionK = strokesSeen == 1 ? Math.max(0.5f, Math.min(1.6f, k))
                : sessionK * 0.9f + Math.max(0.3f, Math.min(2f, k)) * 0.1f;
        // No paddle pulses, so no stroke phase: the stroke itself is the shot. Not while a pull can be
        // seen: since 3.37 a stroke is heard before its own shot, and the first after a rest fired twice.
        if (!pulling() && now - lastPhaseFireAt > 8 && now - lastFireAt > 1.2) {
            fire(Math.max(0.4f, Math.min(2f, k)));
        }
    }

    /** FIRE BRIGADE's drive: a rise of 0.05 off the phase's running minimum is a catch; fire 0.47 above it. */
    private void stepDrive() {
        float ph = strokePhase();
        if (!inDrive) {
            if (ph < trough) {
                trough = ph;
            }
            if (ph > trough + 0.05f) {
                inDrive = true;
                drivePeak = ph;
                fireAtPh = Math.min(0.95f, trough + 0.47f);
                fireArmed = true;
            }
        } else {
            if (ph > drivePeak) {
                drivePeak = ph;
            }
            // Live, the shot leaves as soon as the pull's strength is known, 0.3 s after the catch.
            if (fireArmed && (livePaddle() ? pullReady() : ph >= fireAtPh)) {
                fireArmed = false;
                lastPhaseFireAt = sessionSeconds;
                fire(shotK());
            }
            if (ph < drivePeak - 0.09f) {
                inDrive = false;
                fireArmed = false;
                trough = ph;
            }
        }
    }

    /** How far this drive is from its catch to its shot, 0..1, or -1 outside a drive that will fire. */
    private float driveProgress() {
        if (!inDrive || !fireArmed) {
            return -1f;
        }
        if (livePaddle()) {
            return pullProgress();
        }
        float span = Math.max(0.05f, fireAtPh - trough);
        return Math.max(0f, Math.min(1f, (strokePhase() - trough) / span));
    }

    /** FIRE BRIGADE's shot power: measured strokes set the level, mid-drive paddle speed says harder or easier. */
    private float shotK() {
        float kl = liveK();
        if (strokesSeen < 3) {
            // The monitor's watts are still climbing: a normal first stroke reads 0.4 of what it was.
            return Math.max(0.8f, kl);
        }
        float k = Math.min(1.9f, heightK);
        if (lastKr > 0f) {
            k *= Math.max(0.6f, Math.min(1.6f, lastKr));
        }
        return Math.max(0.4f, Math.min(2.0f, k));
    }

    /** FIRE BRIGADE's (and STARSHIP's) live estimate of this stroke's power over typical. */
    private float liveK() {
        float k = strokesSeen > 0 && powerK > 0.3f ? Math.min(1.8f, powerK) : 1f;
        if (livePaddle()) {
            // The work in this pull's first 0.3 s against the last few (DriveSense).
            lastKr = pullRatio() > 0f ? Math.max(0.4f, Math.min(2.2f, pullRatio())) : 0f;
            if (++fireCount > 3 && lastKr > 0f) {
                k = 0.6f * lastKr * sessionK + 0.4f * k;
            }
            return Math.max(0.4f, Math.min(2.0f, k));
        }
        double rate = status != null ? status.meter.paddleRate : 0;
        lastKr = 0f;
        if (rate > 5) {
            if (fireRateMean <= 0) {
                fireRateMean = rate;
            }
            double r = rate / fireRateMean;
            float kr = (float) Math.max(0.4, Math.min(2.2, r * r * r));
            fireRateMean += (rate - fireRateMean) * 0.15;
            fireCount++;
            if (kRate > 0) {
                double q = rate / kRate;
                lastKr = (float) Math.max(0.4, Math.min(2.2, q * q * q));
            }
            kRate = kRate <= 0 ? rate : kRate * 0.35 + rate * 0.65;
            if (fireCount > 3) {
                k = 0.6f * kr * sessionK + 0.4f * k;
            }
        }
        return Math.max(0.4f, Math.min(2.0f, k));
    }

    private void fire(float k) {
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            android.util.Log.d("WAKE-SHOT", "space shot t " + Math.round(sessionSeconds * 10) / 10.0 + " k "
                    + Math.round(k * 100) / 100.0 + " trough " + Math.round(trough * 100) / 100.0
                    + " strokes " + strokesSeen + (pageReady ? "" : " (no page)"));
        }
        lastFireAt = sessionSeconds;
        if (!pageReady) {
            return;
        }
        if (pendingCount < pendingK.length) {
            pendingK[pendingCount++] = k;
        }
    }

    /* ================================================================ page plumbing ===== */

    private void fail(String message) {
        ui.post(() -> {
            pageReady = false;
            failed = true;
            notice = message;
            web.setVisibility(View.GONE);
            postInvalidateOnAnimation();
        });
    }

    private void report(String stage, String detail) {
        ui.post(() -> host.onSpaceReport(stage, detail));
    }

    /**
     * The JS side of the bridge. Public and static on purpose: {@code addJavascriptInterface} reaches
     * these by reflection, which does not reliably work on anonymous or private classes. Every method
     * runs on a WebView thread; anything that writes records hops to the UI thread.
     */
    public static final class Bridge {
        private final SpaceGame game;

        Bridge(SpaceGame game) {
            this.game = game;
        }

        /** The best wave so far, shown on the HUD. */
        @JavascriptInterface
        public int best() {
            return Math.round(game.bests.get(K_BEST, 0f));
        }

        /** Lifetime kills, so the page can say when a milestone falls. */
        @JavascriptInterface
        public int kills() {
            return Math.round(game.bests.get(K_KILLS, 0f));
        }

        /** A wave began; the record is the highest wave reached in one visit. */
        @JavascriptInterface
        public void recordWave(int wave) {
            if (wave < 1 || wave > 9999) {
                return;
            }
            game.ui.post(() -> game.bests.recordHighest(K_BEST, wave));
        }

        /** One kill, counted when the bolt lands (the page never counts an animation's end). */
        @JavascriptInterface
        public void addKill() {
            game.ui.post(() -> {
                if (game.killsVisit >= MAX_KILLS_PER_VISIT) {
                    return;
                }
                game.killsVisit++;
                game.bests.putFloat(K_KILLS, game.bests.get(K_KILLS, 0f) + 1f);
            });
        }

        /** The page is up and listening; the feed can start. */
        @JavascriptInterface
        public void ready() {
            game.ui.post(() -> {
                if (game.visible && !game.failed) {
                    game.pageReady = true;
                    game.postInvalidateOnAnimation();
                }
            });
        }

        @JavascriptInterface
        public void home() {
            game.ui.post(game.host::onSpaceHome);
        }

        @JavascriptInterface
        public void report(String stage, String detail) {
            if (game.pageReports >= MAX_PAGE_REPORTS) {
                return;
            }
            game.pageReports++;
            game.report(stage, detail == null ? "" : detail);
        }
    }
}
