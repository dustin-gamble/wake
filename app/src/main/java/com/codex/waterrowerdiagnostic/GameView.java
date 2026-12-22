package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.Choreographer;
import android.view.View;

/**
 * Base for every game screen.
 *
 * <p>The contract is deliberately narrow: a game receives {@link #onStatus} and draws itself. It
 * never touches the protocol or the serial link, so a broken game cannot break the connection.
 *
 * <p>Two things are provided because every game needs them and getting them wrong is the mistake
 * this project keeps making: a {@link BoatSpeedModel} that coasts properly, and a smoothed
 * session distance that moves every frame rather than stepping once a second.
 */
abstract class GameView extends View {

    protected S4Protocol.Status status;
    protected boolean driving;
    protected final BoatSpeedModel boat = new BoatSpeedModel();
    /**
     * The rower's learned range. Set targets from this, never from a constant: every "the bar won't
     * move" complaint on this project came from a threshold that ignored who was rowing.
     */
    protected RowerProfile profile = new RowerProfile();

    /** Metres rowed since the game started, smoothed so a boat on screen moves continuously. */
    protected double sessionMeters;
    /** Seconds since the game started. */
    protected double sessionSeconds;
    /**
     * The rowing clock: starts on the first stroke, pauses after 15s without one, resumes on the
     * next. This is the time a game should show; {@link #sessionSeconds} keeps running and is
     * for internal timers that must not pause (an interval's rest, a boss's attack cadence).
     */
    protected double activeSeconds;
    private float steering;
    /** From a Bluetooth heart strap; 0 when none is connected. */
    private int bleHeartRate;
    private boolean steeringLive;
    private long lastDrivingMs;
    private static final long CLOCK_GRACE_MS = 15000;

    private int startDistance = -1;
    private int lastStrokeCount = -1;
    // Stroke events (3.29). The S4 counter is exact but polled about once a second, so a stroke
    // used to land in a game a second or more after the drive - "always behind my row". The pulse
    // meter counts each stroke at the next catch, about 0.2 s into the drive, so games now hear it
    // there; the counter only fills in a stroke the meter missed, after a grace period.
    private int s4StrokeBase = -1;
    private int lastMeterStrokes = -1;
    private long strokeCatchUpAtMs;
    private static final long STROKE_CATCH_UP_MS = 800;
    /** Strokes taken since {@link #start()}. */
    protected int strokesSinceStart;
    private long lastFrameMs;

    // Frame timing, reported to the laptop when the game closes (3.28). Two histograms in whole
    // milliseconds - the gap between frames (what the rower sees) and the time spent in render()
    // (what the game costs) - so recording allocates nothing and a long session costs the same as
    // a short one. The first 2 s after start are skipped (scene build, shader warm-up) and so is
    // any gap over 250 ms, which is the app being paused, not a slow frame.
    private final int[] perfGapMs = new int[101];
    private final int[] perfRenderMs = new int[101];
    private long perfLastNanos;
    private long perfFrom;
    private int perfFrames;
    private int perfJank;
    private int perfRenderMax;
    /** 0 at the catch, 1 at the finish: see {@link #strokePhase()}. */
    private float strokePhase;
    private double strokeSlowRate;
    /**
     * The paddle itself, read every frame (3.37). Null only without an activity behind the game; then
     * speed and phase come from the last status, as they used to.
     */
    private PulseMeter meter;
    private final PulseMeter.Live live = new PulseMeter.Live();
    private final StrokePhase phaseFollower = new StrokePhase();
    private long startedAtMs;
    private boolean running;

    protected final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    protected static final int ACCENT = Color.parseColor("#35D0BA");
    protected static final int BLUE = Color.parseColor("#6F8CFF");
    protected static final int WARN = Color.parseColor("#F0B132");
    protected static final int BAD = Color.parseColor("#F0655D");
    protected static final int TEXT = Color.parseColor("#E6EDF7");
    protected static final int DIM = Color.parseColor("#8D9BB0");
    protected static final int FAINT = Color.parseColor("#5D6B80");

    GameView(Context context) {
        super(context);
        textPaint.setColor(TEXT);
        textPaint.setFakeBoldText(true);
        dimPaint.setColor(DIM);
        accentPaint.setColor(ACCENT);
        accentPaint.setFakeBoldText(true);
    }

    /** Called by the activity whenever a fresh status lands. Runs on the UI thread. */
    void onStatus(S4Protocol.Status s, boolean driving) {
        this.status = s;
        this.driving = driving;
        long now = System.currentTimeMillis();
        if (meter != null) {
            meter.live(live, now);   // a stroke lands between frames: let it see the paddle as it is
        }
        // Speed from the paddle itself whenever the meter knows pulses per metre (3.29): it tracks
        // the drive within ~150 ms, where 14A is an average the monitor refreshes every ~2.7 s -
        // the boat used to surge a stroke late. 14A remains the fallback, and once strokes stop
        // the boat coasts from wherever the paddle left it (BoatSpeedModel).
        double pulseSpeed = s.meter.speedMps;
        // Since 3.37 the frame loop reads the paddle itself (stepLive) and this is the fallback.
        if (meter == null && s.meter.pulsesPerMetre > 0 && !Double.isNaN(pulseSpeed) && s.flywheelMoving
                && s.stillRowing) {
            boat.setMeasured(pulseSpeed, now);
        }
        boat.setTarget(s.waterSpeedMps, driving, now);
        boat.setPaddleTurning(s.flywheelMoving);
        if (driving && running) {
            lastDrivingMs = now;
        }
        int real = s.distanceMeters > 0 ? s.distanceMeters : s.derivedDistanceMeters;
        if (startDistance < 0 && real >= 0 && running) {
            startDistance = real;
        }
        trackStrokes(s, now);
        onStatusChanged(s);
        nextFrame();
    }

    /**
     * Fires {@link #onStroke} at the catch from the pulse meter, with the S4 counter as the
     * authority on how many strokes there were. {@code ahead} is strokes fired minus strokes the
     * counter has confirmed: the meter may run one ahead (it hears the catch before the counter is
     * polled); a counter that stays ahead of the meter for {@link #STROKE_CATCH_UP_MS} means the
     * meter missed one, and it is fired then.
     */
    private void trackStrokes(S4Protocol.Status s, long now) {
        int meterNow = s.meter.strokes;
        boolean meterStroke = lastMeterStrokes >= 0 && meterNow > lastMeterStrokes;
        lastMeterStrokes = meterNow;
        if (s.strokes < 0) {
            return;
        }
        if (!running) {
            lastStrokeCount = s.strokes;
            return;
        }
        // Baseline at start and resume, and re-base if the counter went backwards (a monitor
        // reset), so the confirmed count always lines up with what has been fired.
        if (s4StrokeBase < 0 || lastStrokeCount < 0 || s.strokes < lastStrokeCount) {
            s4StrokeBase = s.strokes - strokesSinceStart;
        }
        boolean counterMoved = lastStrokeCount >= 0 && s.strokes > lastStrokeCount;
        lastStrokeCount = s.strokes;
        int confirmed = s.strokes - s4StrokeBase;
        if (meterStroke && strokesSinceStart < confirmed + 1) {
            PulseMeter.Stroke st = s.meter.lastStroke;
            int watts = st != null && !Double.isNaN(st.averagePowerW) && st.averagePowerW > 0
                    ? (int) Math.round(st.averagePowerW) : s.watts;
            strokesSinceStart++;
            strokeCatchUpAtMs = 0;
            if (BuildConfig.SCREENSHOT_UPLOAD) {
                android.util.Log.d("WAKE-STROKE", "meter #" + strokesSinceStart + " counter " + confirmed
                        + " phase " + strokePhase + " since catch " + Math.round(live.sinceCatch * 1000));
            }
            onStroke(watts);
        }
        int behind = confirmed - strokesSinceStart;
        if (behind <= 0) {
            strokeCatchUpAtMs = 0;
        } else if (counterMoved && strokeCatchUpAtMs == 0) {
            strokeCatchUpAtMs = now + STROKE_CATCH_UP_MS;
        } else if (strokeCatchUpAtMs > 0 && now >= strokeCatchUpAtMs) {
            strokeCatchUpAtMs = 0;
            if (BuildConfig.SCREENSHOT_UPLOAD) {
                android.util.Log.d("WAKE-STROKE", "catch-up " + behind + " counter " + confirmed);
            }
            for (int i = 0; i < Math.min(3, behind); i++) {
                strokesSinceStart++;
                onStroke(s.watts);
            }
            // Anything beyond three was a lumped read, not strokes to replay.
            s4StrokeBase = s.strokes - strokesSinceStart;
        }
    }

    /** Hook for games that need to react to a reading rather than just redraw. */
    protected void onStatusChanged(S4Protocol.Status s) {
    }

    /** A stroke landed. {@code watts} is the power reading at the time. */
    protected void onStroke(int watts) {
    }

    void setDrag(float k) {
        boat.setDrag(k);
    }

    /** Called by the activity before {@link #start()}. */
    void setProfile(RowerProfile p) {
        if (p != null) {
            profile = p;
        }
    }

    /** Called by the activity before {@link #start()}: the live paddle, read every frame. */
    void setMeter(PulseMeter m) {
        meter = m;
    }

    void start() {
        running = true;
        startedAtMs = System.currentTimeMillis();
        lastFrameMs = 0;
        sessionMeters = 0;
        sessionSeconds = 0;
        activeSeconds = 0;
        lastDrivingMs = 0;
        startDistance = -1;
        lastStrokeCount = -1;
        s4StrokeBase = -1;
        lastMeterStrokes = -1;
        strokeCatchUpAtMs = 0;
        strokesSinceStart = 0;
        boat.reset();
        resetPerf();
        onStart();
        postInvalidateOnAnimation();
    }

    /**
     * Come back to a game that was only stepped away from - SHUFFLE's look at the gauges. Unlike
     * {@link #start()} this keeps the clock, the distance, the stroke count and the scene, because
     * the rower never left the piece; they looked at their numbers and came back. {@code onStart}
     * is deliberately NOT called again: the games use it to build their world, and a second call
     * would deal a new one. The stroke counter is re-baselined because it moved while away.
     */
    void resume() {
        running = true;
        lastFrameMs = 0;
        perfLastNanos = 0;
        lastStrokeCount = -1;
        s4StrokeBase = -1;
        lastMeterStrokes = -1;
        strokeCatchUpAtMs = 0;
        onResume();
        postInvalidateOnAnimation();
    }

    void stop() {
        running = false;
        onStop();
    }

    protected void onStart() {
    }

    protected void onStop() {
    }

    /** Back from {@link #stop} by way of {@link #resume}, not {@link #start}: SHUFFLE's look at the gauges. */
    protected void onResume() {
    }

    /** A view this game wants stacked over itself, under anything the activity adds (3.39), or null. */
    android.view.View pageView() {
        return null;
    }

    /**
     * Where SHUFFLE may put its wildcard card and its boss without covering this game's own panels (3.39), in
     * dp: the card's left and top, how far the boss's middle is from the right edge, and the boss's width.
     * Null for the usual places, top left and top centre.
     */
    float[] shuffleSpots() {
        return null;
    }

    boolean isRunning() {
        return running;
    }

    /** True from the first stroke until 15s have passed without one. */
    boolean isClockRunning() {
        return lastDrivingMs > 0 && System.currentTimeMillis() - lastDrivingMs < CLOCK_GRACE_MS;
    }

    /** True once the clock has started at all, even if currently paused. */
    boolean hasClockStarted() {
        return lastDrivingMs > 0;
    }

    double activeSeconds() {
        return activeSeconds;
    }

    /**
     * Steering, -1 (hard left) to +1 (hard right), from the tilt sensor on the handle.
     *
     * <p>Zero when no sensor is connected, so a game can use it unconditionally and simply does
     * not turn without one. The activity feeds it; games never touch Bluetooth.
     */
    protected float steering() {
        return steering;
    }

    void setHeartRate(int bpm) {
        bleHeartRate = Math.max(0, bpm);
    }

    /** Heart rate from a Bluetooth strap, else the monitor's register (which reads 0 on this machine). */
    protected int heartRate() {
        if (bleHeartRate > 0) {
            return bleHeartRate;
        }
        return status != null ? status.heartRate : 0;
    }

    void setSteering(float value) {
        steering = Math.max(-1f, Math.min(1f, value));
    }

    /** True once a handle tilt sensor is actually feeding steering. */
    protected boolean hasSteering() {
        return steeringLive;
    }

    void setSteeringLive(boolean live) {
        steeringLive = live;
        if (!live) {
            steering = 0f;
        }
    }

    /** Carries the needle over from the previous game in SHUFFLE. Call after {@link #start()}. */
    void seedSpeed(float metresPerSecond) {
        boat.seed(metresPerSecond);
    }

    /** Coasted boat speed, for the shared vitals strip. */
    float boatSpeed() {
        return boat.value();
    }

    /**
     * True while a web page covers this view completely (COAST FLIGHT, SPACE). The physics, the
     * clocks and {@link #render} still run every frame, but without asking for a redraw: any redraw
     * of this view makes Android composite the whole page again, and up to 3.37 that happened 60
     * times a second under a page that had 25 to 40 new frames to show.
     */
    protected boolean coveredByPage() {
        return false;
    }

    private boolean unseenPosted;
    private final Choreographer.FrameCallback unseen = nanos -> {
        unseenPosted = false;
        if (!running) {
            return;
        }
        if (coveredByPage()) {
            frame(null);
        } else {
            postInvalidateOnAnimation();
        }
    };

    /** Ask for the next frame, drawn or not. UI thread. */
    protected final void nextFrame() {
        if (!coveredByPage()) {
            postInvalidateOnAnimation();
        } else if (!unseenPosted) {
            unseenPosted = true;
            Choreographer.getInstance().postFrameCallback(unseen);
        }
    }

    @Override
    protected final void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        frame(canvas);
    }

    /** One step of the game. {@code canvas} is null while {@link #coveredByPage()}. */
    private void frame(Canvas canvas) {
        long now = System.currentTimeMillis();
        float dt = lastFrameMs > 0 ? Math.min(0.1f, (now - lastFrameMs) / 1000f) : 0f;
        lastFrameMs = now;

        if (meter != null) {
            meter.live(live, now);
            if (running && !Double.isNaN(live.speedMps)) {
                boat.setMeasured(live.speedMps, now);
            }
        }
        if (running) {
            sessionSeconds = (now - startedAtMs) / 1000.0;
            if (isClockRunning()) {
                activeSeconds += dt;
            }
            boat.step(dt, now);
            // Dead-reckon from the coasted speed, then pull gently toward the monitor's real
            // distance whenever it is ahead. The real figure only steps every ~2s; without this
            // the boat on screen would lurch.
            sessionMeters += boat.value() * dt;
            if (status != null && startDistance >= 0) {
                int real = status.distanceMeters > 0
                        ? status.distanceMeters : status.derivedDistanceMeters;
                double realSession = real - startDistance;
                if (realSession > sessionMeters) {
                    sessionMeters += (realSession - sessionMeters) * Math.min(1f, 1.5f * dt);
                }
            }
        }

        stepStrokePhase(dt);
        long t0 = System.nanoTime();
        render(canvas, dt);
        if (running) {
            recordFrame(t0, System.nanoTime());
        }
        if (running) {
            nextFrame();
        }
    }

    protected abstract void render(Canvas canvas, float dt);

    private void resetPerf() {
        java.util.Arrays.fill(perfGapMs, 0);
        java.util.Arrays.fill(perfRenderMs, 0);
        perfLastNanos = 0;
        perfFrom = System.nanoTime() + 2_000_000_000L;
        perfFrames = 0;
        perfJank = 0;
        perfRenderMax = 0;
    }

    private void recordFrame(long renderStart, long renderEnd) {
        long last = perfLastNanos;
        perfLastNanos = renderStart;
        if (last == 0 || renderStart < perfFrom) {
            return;
        }
        int gap = (int) ((renderStart - last + 500_000L) / 1_000_000L);
        if (gap > 250) {
            return;
        }
        int cost = (int) ((renderEnd - renderStart + 500_000L) / 1_000_000L);
        perfGapMs[Math.min(100, gap)]++;
        perfRenderMs[Math.min(100, cost)]++;
        perfFrames++;
        if (gap > 25) {
            perfJank++; // at least one 60 Hz frame missed
        }
        if (cost > perfRenderMax) {
            perfRenderMax = cost;
        }
    }

    /** Frames measured since start, after the warm-up. */
    int perfFrames() {
        return perfFrames;
    }

    /**
     * Frame timing as a JSON object for the laptop, or null if fewer than 120 frames were measured.
     * gapP50/P90/P99 are milliseconds between frames (16-17 is a held 60 fps), renderP50/P90/P99/
     * Max are milliseconds inside render(), jankPct is the share of frames that missed a 60 Hz slot.
     */
    org.json.JSONObject perfReport() throws org.json.JSONException {
        if (perfFrames < 120) {
            return null;
        }
        org.json.JSONObject o = new org.json.JSONObject();
        o.put("game", getClass().getSimpleName());
        o.put("frames", perfFrames);
        long sum = 0;
        for (int i = 0; i < perfGapMs.length; i++) {
            sum += (long) perfGapMs[i] * i;
        }
        o.put("seconds", Math.round(sum / 100.0) / 10.0);
        o.put("fps", sum > 0 ? Math.round(perfFrames * 10000.0 / sum) / 10.0 : 0);
        o.put("gapP50", percentile(perfGapMs, 0.50));
        o.put("gapP90", percentile(perfGapMs, 0.90));
        o.put("gapP99", percentile(perfGapMs, 0.99));
        o.put("renderP50", percentile(perfRenderMs, 0.50));
        o.put("renderP90", percentile(perfRenderMs, 0.90));
        o.put("renderP99", percentile(perfRenderMs, 0.99));
        o.put("renderMax", perfRenderMax);
        o.put("jankPct", Math.round(perfJank * 1000.0 / perfFrames) / 10.0);
        o.put("width", getWidth());
        o.put("height", getHeight());
        o.put("hardwareAccelerated", isHardwareAccelerated());
        if (meter != null) {
            o.put("catchDelayMs", Math.round(meter.meanCatchDelay() * 1000));
            o.put("strokes", strokesSinceStart);
        }
        return o;
    }

    private int percentile(int[] hist, double q) {
        int target = (int) Math.ceil(perfFrames * q);
        int seen = 0;
        for (int i = 0; i < hist.length; i++) {
            seen += hist[i];
            if (seen >= target) {
                return i;
            }
        }
        return hist.length - 1;
    }

    /**
     * Where you are in the stroke right now: 0 at the catch, 1 at the finish, easing back to 0
     * through the recovery. Taken from the pulse meter - the paddle only accelerates while the
     * handle is being pulled - so anything drawn from this moves with the real stroke rather than a
     * free-running animation. Used for the sweeping oars in the boat games (3.19.6).
     */
    protected float strokePhase() {
        return strokePhase;
    }

    /** The paddle is read every frame, so {@link #pulling}, {@link #pullReady} and the rest mean something. */
    protected boolean livePaddle() {
        return meter != null;
    }

    /** The handle is being pulled right now. */
    protected boolean pulling() {
        return live.driving;
    }

    /** This drive's strength is known: 0.3 s after the catch, the moment to fire. */
    protected boolean pullReady() {
        return live.judged;
    }

    /** This pull against the last few: 1 is the same, 0 when there is nothing to compare it with yet. */
    protected float pullRatio() {
        return (float) live.pullRatio;
    }

    /** 0..1 from the catch to {@link #pullReady}. */
    protected float pullProgress() {
        return (float) Math.max(0, Math.min(1, live.sinceCatch / DriveSense.READ_S));
    }

    private void stepStrokePhase(float dt) {
        if (dt <= 0) {
            return;
        }
        if (meter != null) {
            strokePhase = phaseFollower.step(live, dt);
            return;
        }
        double rate = status != null ? status.meter.paddleRate : 0;
        strokeSlowRate += (rate - strokeSlowRate) * Math.min(1.0, dt / 0.6);
        boolean driveNow = rate > 40 && rate > strokeSlowRate * 1.03;
        // A drive takes about 0.8 s and the recovery about twice that: the 1:2 ratio the coach aims at.
        strokePhase += driveNow ? dt / 0.8f : -dt / 1.6f;
        strokePhase = Math.max(0f, Math.min(1f, strokePhase));
    }

    /* ---------- helpers ---------- */

    protected float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /**
     * Every game's text goes through {@link #label} and {@link #bold} - 879 of the 895 draws - so
     * this one curve is how big the games read. The rower's verdict after a 25-minute piece on the
     * tablet was that the text is too small, and the frames agree: the captions are 10dp on a
     * 1920x1080 screen read from a rowing seat, an arm's length further away than a phone.
     *
     * <p>Small text scales hardest and large text barely moves. That is deliberate: the captions
     * are what is illegible, while the big figures were already sized to fit their panels, so a
     * flat multiplier would push those out of their boxes. 10dp becomes 13.5dp, 14dp becomes
     * 18dp, 40dp gains 8%.
     */
    // Protected (3.25.0): a game that wraps or fits text has to measure it at the size it is
    // actually drawn, not the nominal one, or the 3.24 curve pushes lines into each other.
    protected static float textDp(float sizeDp) {
        float scale;
        if (sizeDp <= 10f) {
            scale = 1.35f;
        } else if (sizeDp >= 30f) {
            scale = 1.08f;
        } else {
            scale = 1.35f + (1.08f - 1.35f) * ((sizeDp - 10f) / 20f);
        }
        return sizeDp * scale;
    }

    protected void label(Canvas c, String text, float x, float y, float sizeDp, int color,
                         Paint.Align align) {
        dimPaint.setColor(color);
        dimPaint.setTextSize(dp(textDp(sizeDp)));
        dimPaint.setTextAlign(align);
        dimPaint.setFakeBoldText(false);
        c.drawText(text, x, y, dimPaint);
    }

    protected void bold(Canvas c, String text, float x, float y, float sizeDp, int color,
                        Paint.Align align) {
        textPaint.setColor(color);
        textPaint.setTextSize(dp(textDp(sizeDp)));
        textPaint.setTextAlign(align);
        c.drawText(text, x, y, textPaint);
    }

    protected static String pace(double mps) {
        if (mps < 0.5) {
            return "--:--";
        }
        return PersonalBests.formatPace((float) (500.0 / mps));
    }

    protected static String clock(double seconds) {
        return PersonalBests.formatTime((float) seconds);
    }
}
