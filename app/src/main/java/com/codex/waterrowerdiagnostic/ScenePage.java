package com.codex.waterrowerdiagnostic;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.util.Locale;

/**
 * The picture of a game drawn by a WebGL page of our own (3.39), with everything else still the
 * game's: its rules, its taps, its saved records and its on-screen panels stay in Java.
 *
 * <p>Three layers, bottom to top: the {@link GameView} (which steps the rules and draws nothing while
 * the page is up), the page (scenery), and a clear view over it where the game draws its panels with
 * the same code as before. Neither of the upper two takes touches, so a tap still reaches the game.
 *
 * <p>The page gets the game's state about twenty times a second and moves smoothly between; things
 * that happen (a ring, a rock, a catch) go with the next one, in order. If the page cannot start,
 * stalls, or is hopelessly slow on this tablet, {@link #covers()} turns false for the rest of the
 * visit and the game draws its old flat picture: a rower is never left with a blank screen.
 *
 * <p>Like COAST FLIGHT and SPACE it loads nothing from the network, and the page is thrown away on
 * leaving so its graphics memory goes back.
 */
@SuppressLint("ViewConstructor")
final class ScenePage extends FrameLayout {

    /** The activity: page errors and frame times go to the laptop through it. */
    interface Host {
        void onSceneReport(String scene, String stage, String detail);
    }

    /** The game's panels. {@code dt} is the time since they were last drawn. */
    interface Hud {
        void drawHud(Canvas c, float dt);
    }

    private static final long FEED_MS = 50;
    private static final long TICK_MS = 100;
    private static final long SPLASH_MS = 100;
    private static final long UNLOAD_MS = 600;
    private static final int MAX_CONSOLE_REPORTS = 12;

    private final String scene;
    private final String title;
    private final String path;
    private final GameView game;
    private final Hud hud;
    private final HudView hudView;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final StringBuilder events = new StringBuilder();

    private WebView web;
    private boolean open;
    /** The page's script is up and takes the feed; the scene may still be building behind it. */
    private volatile boolean booted;
    /** The scene has been drawn and the splash can go. */
    private volatile boolean ready;
    private boolean gaveUp;
    private String progress = "";
    private long openedAt;
    private long lastFeed;
    private long lastHud;
    private long hudEvery = 200;
    private int visit;
    private int consoleReports;

    /**
     * @param scene short name for the reports ("canyon")
     * @param title what the splash says ("CANYON")
     * @param path  the page inside assets ("canyon/canyon.html")
     */
    ScenePage(Context context, String scene, String title, String path, GameView game, Hud hud) {
        super(context);
        this.scene = scene;
        this.title = title;
        this.path = path;
        this.game = game;
        this.hud = hud;
        hudView = new HudView(context);
        addView(hudView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /** Load the page. From the game's {@code onStart} and {@code onResume}. */
    void open() {
        if (open || gaveUp) {
            return;
        }
        open = true;
        visit++;
        booted = false;
        ready = false;
        consoleReports = 0;
        progress = "";
        events.setLength(0);
        openedAt = System.currentTimeMillis();
        lastFeed = 0;
        dropWeb();
        try {
            web = makeWeb();
        } catch (RuntimeException e) {
            giveUp("webview", String.valueOf(e.getMessage()));
            return;
        }
        addView(web, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        web.loadUrl("file:///android_asset/" + path);
        setVisibility(VISIBLE);
        hudView.invalidate();
        ui.removeCallbacks(tick);
        ui.post(tick);
    }

    /** Leave. From the game's {@code onStop}. The page saves nothing, so there is nothing to wait for. */
    void close() {
        if (!open) {
            return;
        }
        open = false;
        booted = false;
        ready = false;
        ui.removeCallbacks(tick);
        if (web != null) {
            web.evaluateJavascript("window.wakeStop&&window.wakeStop();", null);
        }
        final int left = visit;
        // Not straight away: a WebView torn down under its own last frame blinks black.
        ui.postDelayed(() -> {
            if (!open && visit == left) {
                dropWeb();
            }
        }, UNLOAD_MS);
    }

    /** True while the page is the picture (or its splash is up), so the game draws nothing itself. */
    boolean covers() {
        return open && !gaveUp;
    }

    /** True once the scene is on screen. */
    boolean live() {
        return ready;
    }

    /** True when it is time to send the state; the game builds its text only then. */
    boolean feedDue() {
        return booted && open && System.currentTimeMillis() - lastFeed >= FEED_MS;
    }

    /** Sends {@code window.wakeFeed({state}, [[event, args...], ...])}. {@code state} is JSON. */
    void feed(CharSequence state) {
        if (!booted || web == null) {
            return;
        }
        lastFeed = System.currentTimeMillis();
        String js = "window.wakeFeed&&window.wakeFeed(" + state + ",[" + events + "]);";
        events.setLength(0);
        web.evaluateJavascript(js, null);
    }

    /** Something happened. It travels with the next {@link #feed}, in order. */
    void event(String name, double... args) {
        if (!booted) {
            return;
        }
        if (events.length() > 4000) {
            events.setLength(0);    // nobody is listening
        }
        if (events.length() > 0) {
            events.append(',');
        }
        events.append("[\"").append(name).append('"');
        for (double a : args) {
            events.append(',').append(num(a));
        }
        events.append(']');
    }

    /** A number as JSON takes it: never NaN, never an exponent, no needless digits. */
    static String num(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return "0";
        }
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            return Long.toString((long) v);
        }
        return String.format(Locale.US, "%.4f", v);
    }

    /**
     * How often the panels are drawn. Each time is one more composite of the page beneath, so ask for
     * 40-60 ms only while something on them is moving, and 200 or more when only figures change.
     */
    void hudEvery(long ms) {
        hudEvery = ms;
    }

    /** Draw the panels now: a tap changed them. */
    void hudNow() {
        lastHud = 0;
        hudView.invalidate();
    }

    /** Call every frame from the game's {@code render}: draws the panels when they are due. */
    void step() {
        if (!covers()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastHud >= (ready ? hudEvery : SPLASH_MS)) {
            hudView.invalidate();
        }
        if (!ready && now - openedAt > (onEmulator() ? 90000 : 25000)) {
            giveUp("timeout", "not drawn after " + (now - openedAt) / 1000 + " s, booted=" + booted);
        }
    }

    /** Emulators draw in software: slow there says nothing about the tablet. */
    private static boolean onEmulator() {
        return !GistSync.allowed();
    }

    private void giveUp(String stage, String detail) {
        if (gaveUp) {
            return;
        }
        gaveUp = true;
        booted = false;
        ready = false;
        setVisibility(GONE);
        report(stage, detail + " - drawing the old picture");
        dropWeb();
        game.postInvalidateOnAnimation();
    }

    private void dropWeb() {
        if (web != null) {
            WebView old = web;
            web = null;
            removeView(old);
            old.stopLoading();
            old.destroy();
        }
    }

    private void report(String stage, String detail) {
        Context c = getContext();
        if (c instanceof Host) {
            ((Host) c).onSceneReport(scene, stage, detail);
        }
    }

    /** The game's frame loop must not depend on a covered view being drawn. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (open) {
                game.nextFrame();
                ui.postDelayed(this, TICK_MS);
            }
        }
    };

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private WebView makeWeb() {
        WebView w = new WebView(getContext()) {
            @Override
            public boolean onTouchEvent(MotionEvent e) {
                return false;   // taps belong to the game underneath
            }
        };
        w.setBackgroundColor(Color.parseColor("#03080F"));
        w.setFocusable(false);
        w.setHorizontalScrollBarEnabled(false);
        w.setVerticalScrollBarEnabled(false);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // the picture's sharpness level, nothing else
        s.setAllowFileAccess(true);
        // Everything is our own files loaded by <script> tags: no cross-origin access, no network.
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setBlockNetworkLoads(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setSupportZoom(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        w.addJavascriptInterface(new Bridge(this, visit), "WakeNative");
        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR && consoleReports < MAX_CONSOLE_REPORTS) {
                    consoleReports++;
                    report("console", m.message() + " @" + m.lineNumber());
                }
                return true;
            }
        });
        w.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame() && Build.VERSION.SDK_INT >= 23) {
                    giveUp("page-error", String.valueOf(error != null ? error.getDescription() : ""));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true;
            }
        });
        return w;
    }

    /** From the page, on the UI thread, and only while its own visit is the current one. */
    private void fromPage(int from, Runnable r) {
        ui.post(() -> {
            if (open && !gaveUp && from == visit) {
                r.run();
            }
        });
    }

    /**
     * What the page may call. Public and static on purpose: {@code addJavascriptInterface} finds these
     * by reflection, which is unreliable on anonymous or private classes. Runs on a WebView thread.
     */
    public static final class Bridge {
        private final ScenePage page;
        private final int visit;

        Bridge(ScenePage page, int visit) {
            this.page = page;
            this.visit = visit;
        }

        /** The script is running: start the feed, so the page knows where in the world to build. */
        @JavascriptInterface
        public void boot() {
            page.fromPage(visit, () -> page.booted = true);
        }

        /** The scene has been drawn: the splash can go. */
        @JavascriptInterface
        public void ready() {
            page.fromPage(visit, () -> {
                page.ready = true;
                page.hudNow();
                page.report("ready", (System.currentTimeMillis() - page.openedAt) + " ms");
            });
        }

        /** One line under the splash's title. */
        @JavascriptInterface
        public void progress(String text) {
            page.fromPage(visit, () -> page.progress = text == null ? "" : text);
        }

        @JavascriptInterface
        public void report(String stage, String detail) {
            page.fromPage(visit, () -> page.report(stage, detail));
        }

        /** The page cannot draw at all, or not at a speed anyone could row to. */
        @JavascriptInterface
        public void fail(String why) {
            page.fromPage(visit, () -> {
                if (why != null && why.startsWith("slow") && onEmulator()) {
                    return;
                }
                page.giveUp("gave-up", why);
            });
        }
    }

    /** The panels, or the splash until the scene is there. */
    private final class HudView extends View {
        HudView(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            super.onDraw(c);
            long now = System.currentTimeMillis();
            float dt = lastHud > 0 ? Math.min(0.5f, (now - lastHud) / 1000f) : 0f;
            lastHud = now;
            if (ready) {
                hud.drawHud(c, dt);
                return;
            }
            float w = getWidth();
            float h = getHeight();
            paint.setColor(0xFF03080F);
            c.drawRect(0, 0, w, h, paint);
            game.bold(c, title, w / 2f, h / 2f - game.dp(14f), 34f, 0xFFE6EDF7, Paint.Align.CENTER);
            game.label(c, progress.isEmpty() ? "Loading\u2026" : progress, w / 2f, h / 2f + game.dp(22f), 14f,
                    0xFF8D9BB0, Paint.Align.CENTER);
            // A slim bar that keeps moving, so a long load never looks like a hang.
            float bw = game.dp(220f);
            float k = (float) ((now / 1400.0) % 1.0);
            paint.setColor(0xFF16202E);
            c.drawRect(w / 2f - bw / 2f, h / 2f + game.dp(40f), w / 2f + bw / 2f, h / 2f + game.dp(43f), paint);
            paint.setColor(0xFF35D0BA);
            float x0 = w / 2f - bw / 2f + bw * Math.max(0f, k * 1.3f - 0.3f);
            float x1 = w / 2f - bw / 2f + bw * Math.min(1f, k * 1.3f);
            c.drawRect(x0, h / 2f + game.dp(40f), x1, h / 2f + game.dp(43f), paint);
        }
    }
}
