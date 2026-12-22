package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;

/**
 * FLOORFALL - a story campaign in six floors, built for the rower who is reading a dungeon-crawl
 * comedy and wanted to row inside one.
 *
 * <p>The premise (all original): you were rowing when the floor opened, and now you are ROWBERT, a
 * contestant on FLOORFALL, the galaxy's favourite show about people falling through floors. Its
 * host is HOSTILE, a sarcastic television. Your gym bag DUFFEL is a mimic now and loves you. Every
 * floor collapses on a timer - the chapter timer - and the only way down is the stairwell.
 *
 * <p>Campaign rules (STORY_SPEC): six chapters of 5-8 minutes of ROWING time
 * ({@link #activeSeconds}, so resting does not advance the story), saved as rowing seconds so the
 * card resumes mid-floor tomorrow; an ~8 s collapse-and-title transition between floors that counts
 * toward the new floor; no game over - how well you row changes fans, viewers, outcomes, lines and
 * the ending, never whether the story continues. After floor six the season ends, counts as a run,
 * and SEASON 2 starts from floor one with harder targets and different lines.
 *
 * <p>The body drives everything: {@link #strokePhase()} is the swing (the hero acts on the drive),
 * each stroke's measured power against the rower's own profile is the damage and the viewer count,
 * and the decisions are made with the legs - SURGE to take the bold route, row easy for the safe
 * one. No taps mid-stroke.
 *
 * <p>GPU budget (FANOUT_BRIEF): each floor's far scenery is one cached bitmap, the HUD is opaque
 * rects and text, render() allocates nothing (text is built in reused char buffers).
 */
final class DungeonGame extends GameView {

    static final String ID = "dungeon";
    static final int CHAPTERS = 6;
    /** Rowing seconds per floor: an opener of 5 minutes, a finale of 8. 38.5 minutes in all. */
    static final int[] DURATION = {300, 360, 390, 420, 360, 480};
    private static final double[] VIEWER_BASE = {8400, 31000, 120000, 640000, 2100000, 9800000};

    static final int M_PROLOGUE = 0;
    static final int M_TITLE = 1;
    static final int M_PLAY = 2;
    static final int M_ENDING = 3;

    private static final double COLLAPSE_LEN = 2.2;
    private static final double CARD_END = 6.2;
    private static final double TITLE_LEN = 8.0;
    private static final double PROLOGUE_LEN = 11.5;
    private static final double ENDING_LEN = 17.0;
    private static final double MIN_SHOW = 5.0;
    private static final double DECISION_WINDOW = 20.0;
    /** Seconds of surging the decision meter needs. */
    private static final float DECISION_FILL = 9f;

    final PersonalBests bests;
    final DungeonHero hero = new DungeonHero();
    final Fx.Particles parts = new Fx.Particles();
    final Fx.Shake shake = new Fx.Shake();
    /** ROWBERT's swing, kick and the flash where they land - visual only, see DungeonSwing. */
    final DungeonSwing swing = new DungeonSwing(parts);

    // ---------------------------------------------------------------- campaign state (saved)
    int chapter;
    double chapterSec;
    int runs;
    long fans;
    final char[] choices = {'-', '-', '-', '-', '-', '-'};
    final boolean[] ach = new boolean[DungeonLines.ACH_COUNT];
    int achCount;
    long lootMask;
    double seasonEffort;
    int seasonStrokes;

    // ---------------------------------------------------------------- modes
    int mode = M_PLAY;
    double modeAt;
    boolean previously;
    DungeonFloor floor;
    DungeonFloor oldFloor;
    private boolean jumpPending;
    private int jumpChapter;
    private float jumpProgress;
    private int endingTier;
    private long endingFans;
    private int endingBold;
    private int endingAch;

    // ---------------------------------------------------------------- per-frame signals for floors
    double now;
    float phase;
    float lastPhase;
    /** 1 while driving, easing to 0 through the recovery. */
    float driveBlend;
    float speed;
    float uu = 1f;
    int vw;
    int vh;
    private boolean swingArmed = true;
    private boolean catchArmed = true;
    double lastSwingAt = -10;
    private float hitStop;
    private double lastActive;

    // ---------------------------------------------------------------- effort
    private double peakWatts;
    private int lastMeterStroke = -1;
    private boolean meterPowered;
    double lastStrokeW;
    double lastStrokeAt = -100;
    /** The last stroke's power against the rower's usual. */
    float lastRel = 1f;
    /** The last few strokes over typical, mostly the last one. */
    private float levelRel;
    /** Smoothed stroke power against usual: 1.0 is a typical stroke. */
    float effort;
    int chapterStrokes;
    int totalStrokes;
    int chapterHits;
    private double restStartedAt = -1;

    // ---------------------------------------------------------------- viewers and fans
    double viewers = 5000;
    private double viewersShown = 5000;
    private float viewerBoost = 1f;
    private int viewerTrend;

    // ---------------------------------------------------------------- narration
    private final Chars line = new Chars(220);
    private int lineBreak = -1;
    private float lineSize = 20f;
    private double lineAt = -100;
    private double lineUntil = -100;
    private int pendCat = -1;
    private int pendIdx = -1;
    private int pendPri;
    private double pendAt;
    private double nextTalkAt;
    private int introIdx = 99;
    private double nextIntroAt;
    private final boolean[][] used = new boolean[26][40];
    private double lastRestLine = -100;
    private double lastStrongLine = -100;
    private double lastWeakLine = -100;
    private double lastRateLine = -100;
    private boolean saidMinute;
    private boolean saidFinal;
    private float narrW = 600f;

    // ---------------------------------------------------------------- decisions
    private boolean decisionDone;
    boolean decisionActive;
    private double decisionStart;
    float decisionMeter;
    private double decisionResultAt = -100;
    private boolean decisionBold;

    // ---------------------------------------------------------------- toasts, loot, alerts
    private final int[] achQueue = new int[8];
    private int achQueueLen;
    private int toastId = -1;
    private double toastAt = -100;
    private int toastNum;
    private int lootTier = -1;
    private int lootItem;
    private double lootAt = -100;
    private int lootQueued = -1;
    private String alertText;
    private String alertSub;
    private double alertUntil = -100;
    private double alertAt = -100;
    private int alertColour;
    /** A floor sets this each frame while its alert has a meter; -1 hides it. */
    float alertMeter = -1f;

    // Flying text
    private static final int FT = 12;
    private final String[] ftWord = new String[FT];
    private final int[] ftNum = new int[FT];
    private final float[] ftX = new float[FT];
    private final float[] ftY = new float[FT];
    private final float[] ftAge = new float[FT];
    private final float[] ftLife = new float[FT];
    private final float[] ftSize = new float[FT];
    private final int[] ftCol = new int[FT];
    private int ftNext;
    static final int NO_NUM = Integer.MIN_VALUE;

    // ---------------------------------------------------------------- drawing
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rr = new RectF();
    private final Path tri = new Path();
    private final Chars tmp = new Chars(160);
    private final Chars tmp2 = new Chars(160);
    private final java.util.Random rnd = new java.util.Random();
    private double lastSaveAt;
    private final float[] starX = new float[48];
    private final float[] starY = new float[48];

    DungeonGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeJoin(Paint.Join.ROUND);
        outline.setFakeBoldText(true);
        outline.setColor(0xFF120E18);
        for (int i = 0; i < starX.length; i++) {
            starX[i] = DungeonFloor.hash(i * 7 + 3);
            starY[i] = DungeonFloor.hash(i * 13 + 5);
        }
        load();
    }

    // ================================================================= public hooks (STORY_SPEC)

    static String[] chapterTitles() {
        return DungeonLines.TITLES.clone();
    }

    /** Short PB line for the home card. */
    String cardLine() {
        return cardLine(bests);
    }

    /**
     * The home card's line, with no game instance: "FLOOR 3/6", "FLOOR 2/6  S2" in a later season, or
     * "CLEARED x1" between seasons. Reads the store only; never writes.
     */
    static String cardLine(PersonalBests bests) {
        int ch = Math.max(0, Math.min(CHAPTERS - 1, Math.round(bests.get("dungeon.chapter", 0))));
        float sec = bests.get("dungeon.seconds", 0);
        int done = Math.max(0, Math.round(bests.get("dungeon.runs", 0)));
        if (done > 0 && ch == 0 && sec < 1) {
            return "CLEARED x" + done;
        }
        return "FLOOR " + (ch + 1) + "/" + CHAPTERS + (done > 0 ? "  S" + (done + 1) : "");
    }

    /** Jump to a chapter (0-based) at a fraction through it, skipping the prologue. For filming. */
    void debugJump(int chapterIndex, float progress01) {
        jumpChapter = Math.max(0, Math.min(CHAPTERS - 1, chapterIndex));
        jumpProgress = Math.max(0f, Math.min(0.999f, progress01));
        jumpPending = true;
        if (isRunning()) {
            applyJump();
        }
    }

    /** Wipe the season and start again from the prologue. */
    void restartCampaign() {
        chapter = 0;
        chapterSec = 0;
        fans = 0;
        java.util.Arrays.fill(choices, '-');
        java.util.Arrays.fill(ach, false);
        achCount = 0;
        seasonEffort = 0;
        seasonStrokes = 0;
        save();
        if (isRunning()) {
            enterFloor(0, 0);
            beginPrologue();
        }
    }

    int chapter() {
        return chapter;
    }

    // ================================================================= persistence

    private void load() {
        chapter = Math.max(0, Math.min(CHAPTERS - 1, Math.round(bests.get("dungeon.chapter", 0))));
        chapterSec = Math.max(0, Math.min(DURATION[chapter] - 1, bests.get("dungeon.seconds", 0)));
        runs = Math.max(0, Math.round(bests.get("dungeon.runs", 0)));
        String st = bests.getString("dungeon.state");
        fans = 0;
        java.util.Arrays.fill(choices, '-');
        java.util.Arrays.fill(ach, false);
        achCount = 0;
        lootMask = 0;
        seasonEffort = 0;
        seasonStrokes = 0;
        if (st != null) {
            String[] f = st.split(";");
            try {
                if (f.length > 0) {
                    fans = Long.parseLong(f[0]);
                }
                if (f.length > 1) {
                    for (int i = 0; i < Math.min(CHAPTERS, f[1].length()); i++) {
                        choices[i] = f[1].charAt(i);
                    }
                }
                if (f.length > 2) {
                    for (int i = 0; i < Math.min(ach.length, f[2].length()); i++) {
                        ach[i] = f[2].charAt(i) == '1';
                        if (ach[i]) {
                            achCount++;
                        }
                    }
                }
                if (f.length > 3) {
                    lootMask = Long.parseLong(f[3]);
                }
                if (f.length > 4) {
                    seasonEffort = Double.parseDouble(f[4]);
                }
                if (f.length > 5) {
                    seasonStrokes = Integer.parseInt(f[5]);
                }
            } catch (NumberFormatException ignored) {
                // A damaged state line starts the season's extras from zero; the chapter survives.
            }
        }
    }

    private void save() {
        bests.putFloat("dungeon.chapter", chapter);
        bests.putFloat("dungeon.seconds", (float) chapterSec);
        bests.putFloat("dungeon.runs", runs);
        StringBuilder sb = new StringBuilder(96);
        sb.append(fans).append(';').append(choices).append(';');
        for (boolean a : ach) {
            sb.append(a ? '1' : '0');
        }
        sb.append(';').append(lootMask).append(';')
                .append(String.format(java.util.Locale.US, "%.2f", seasonEffort)).append(';').append(seasonStrokes);
        bests.putString("dungeon.state", sb.toString());
    }

    // ================================================================= lifecycle

    @Override
    protected void onStart() {
        now = sessionSeconds;
        lastActive = activeSeconds;
        lastStrokeAt = now;
        restStartedAt = -1;
        effort = 0f;
        peakWatts = 0;
        lastMeterStroke = -1;
        meterPowered = false;
        parts.step(10f, 0f);
        swing.reset();
        for (int i = 0; i < FT; i++) {
            ftLife[i] = 0;
        }
        lineAt = -100;
        lineUntil = -100;
        pendCat = -1;
        lootTier = -1;
        toastId = -1;
        achQueueLen = 0;
        alertUntil = -100;
        lastSaveAt = now;
        if (jumpPending) {
            applyJump();
            return;
        }
        load();
        enterFloor(chapter, chapterSec);
        if (chapter == 0 && chapterSec < 0.5) {
            beginPrologue();
        } else {
            mode = M_TITLE;
            previously = true;
            modeAt = now - COLLAPSE_LEN;
        }
    }

    @Override
    protected void onStop() {
        save();
        if (oldFloor != null) {
            oldFloor.release();
            oldFloor = null;
        }
    }

    private void applyJump() {
        jumpPending = false;
        if (oldFloor != null) {
            oldFloor.release();
            oldFloor = null;
        }
        chapter = jumpChapter;
        chapterSec = jumpProgress * DURATION[chapter];
        enterFloor(chapter, chapterSec);
        mode = M_PLAY;
        modeAt = now;
        introIdx = chapterSec < 4 ? 0 : 99;
        nextIntroAt = now + 0.5;
        decisionDone = chapterSec > DURATION[chapter] * floor.decisionAt() + 1;
    }

    private void enterFloor(int index, double sec) {
        if (floor != null && floor != oldFloor) {
            floor.release();
        }
        floor = makeFloor(index);
        floor.enter(sec);
        chapterStrokes = 0;
        chapterHits = 0;
        for (boolean[] u : used) {
            java.util.Arrays.fill(u, false);
        }
        saidMinute = sec > DURATION[index] - 60;
        saidFinal = sec > DURATION[index] - 20;
        decisionDone = sec > DURATION[index] * floor.decisionAt() + 1;
        decisionActive = false;
        decisionResultAt = -100;
        introIdx = sec < 4 ? 0 : 99;
        nextTalkAt = now + 12;
    }

    private DungeonFloor makeFloor(int index) {
        switch (index) {
            case 1:
                return new DungeonSewer(this);
            case 2:
                return new DungeonMarket(this);
            case 3:
                return new DungeonArena(this);
            case 4:
                return new DungeonCollapse(this);
            case 5:
                return new DungeonFinale(this);
            default:
                return new DungeonTutorial(this);
        }
    }

    private void beginPrologue() {
        mode = M_PROLOGUE;
        modeAt = now;
        previously = false;
    }

    private void nextChapter() {
        double carry = Math.max(0, chapterSec - DURATION[chapter]);
        if (chapter >= CHAPTERS - 1) {
            beginEnding();
            return;
        }
        if (oldFloor != null) {
            oldFloor.release();
        }
        oldFloor = floor;
        floor = null;
        chapter++;
        enterFloor(chapter, carry);
        chapterSec = carry;
        mode = M_TITLE;
        previously = false;
        modeAt = now;
        shake.kick(16f * uu);
        save();
    }

    private void beginEnding() {
        int bold = 0;
        for (char ch : choices) {
            if (ch == 'B') {
                bold++;
            }
        }
        double avg = seasonStrokes > 0 ? seasonEffort / seasonStrokes : 0;
        endingTier = (avg >= 1.04 || bold >= 5) ? 2 : (avg >= 0.92 || bold >= 3) ? 1 : 0;
        endingBold = bold;
        achieve(DungeonLines.ACH_SEASON, NO_NUM);
        endingFans = fans;
        endingAch = achCount;
        bests.recordHighest("dungeon.best", fans);
        runs++;
        bests.putFloat("dungeon.runs", runs);
        mode = M_ENDING;
        modeAt = now;
        chapterSec = DURATION[chapter];
    }

    private void newSeason() {
        chapter = 0;
        chapterSec = 0;
        fans = 0;
        java.util.Arrays.fill(choices, '-');
        java.util.Arrays.fill(ach, false);
        achCount = 0;
        seasonEffort = 0;
        seasonStrokes = 0;
        if (oldFloor != null) {
            oldFloor.release();
            oldFloor = null;
        }
        enterFloor(0, 0);
        save();
        beginPrologue();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_DOWN) {
            return true;
        }
        // Taps only ever skip a cinematic. Nothing in play needs a hand off the handle.
        double t = now - modeAt;
        if (mode == M_PROLOGUE && t > 1.0) {
            toTitleFromPrologue();
        } else if (mode == M_TITLE && t > COLLAPSE_LEN + 0.8 && t < CARD_END) {
            modeAt = now - CARD_END;
        } else if (mode == M_ENDING && t > 4.0) {
            newSeason();
        }
        return true;
    }

    private void toTitleFromPrologue() {
        mode = M_TITLE;
        previously = false;
        modeAt = now - COLLAPSE_LEN;
    }

    // ================================================================= signals

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        // Peak power is read here, never in onStroke (which fires ~1 s late, after power collapses).
        peakWatts = Math.max(peakWatts, s.watts);
        PulseMeter.Stroke st = s.meter.lastStroke;
        if (st != null && st.index != lastMeterStroke) {
            boolean first = lastMeterStroke < 0;
            lastMeterStroke = st.index;
            if (!first && !Double.isNaN(st.averagePowerW)) {
                meterPowered = true;
                strokePower(st.averagePowerW);
            }
        }
    }

    @Override
    protected void onStroke(int watts) {
        if (!meterPowered) {
            strokePower(peakWatts > 0 ? peakWatts : watts);
        }
        peakWatts = 0;
        // No pulses, no stroke phase: the counter is the swing.
        // While a pull can be seen its own swing is on the way, and this one made two of every stroke
        // slower than 33 a minute (found in 3.37).
        if (!pulling() && now - lastSwingAt > 1.8 && isPlaying()) {
            lastSwingAt = now;
            doSwing();
        }
    }

    private void strokePower(double w) {
        double typical = Math.max(30, profile.typicalWatts());
        float rel = (float) Math.max(0, Math.min(2.5, w / typical));
        boolean wasResting = restStartedAt > 0 && now - restStartedAt > 12;
        lastStrokeW = w;
        lastStrokeAt = now;
        restStartedAt = -1;
        lastRel = rel;
        levelRel = levelRel > 0f ? levelRel * 0.35f + rel * 0.65f : rel;
        effort = chapterStrokes == 0 && effort < 0.1f ? rel : effort * 0.65f + rel * 0.35f;
        chapterStrokes++;
        totalStrokes++;
        seasonEffort += Math.min(2.0, rel);
        seasonStrokes++;
        if (floor != null && isPlaying()) {
            floor.onStrokeLanded(w, rel);
        }
        achieve(DungeonLines.ACH_FIRST_STROKE, NO_NUM);
        if (totalStrokes >= 50) {
            achieve(DungeonLines.ACH_50_STROKES, NO_NUM);
        }
        if (seasonStrokes >= 300) {
            achieve(DungeonLines.ACH_300_STROKES, NO_NUM);
        }
        if (w >= Math.max(profile.highWatts() * 1.12, typical * 1.3)) {
            achieve(DungeonLines.ACH_BIG_STROKE, (int) Math.round(w));
        }
        if (wasResting && mode == M_PLAY) {
            say(DungeonLines.BACK, 2);
        }
    }

    boolean isPlaying() {
        return mode == M_PLAY || (mode == M_TITLE && now - modeAt > CARD_END);
    }

    /** The last stroke's watts, held until the next and fading out after five quiet seconds. */
    double heldWatts() {
        double age = now - lastStrokeAt;
        if (age < 4) {
            return lastStrokeW;
        }
        return lastStrokeW * Math.max(0, 1 - (age - 4) / 2);
    }

    /** The bar for "surge": a real effort for this rower, from their own profile. */
    double surgeWatts() {
        double base = Math.max(profile.typicalWatts() * 1.10, profile.wattsAt(0.72));
        return base * (1 + 0.04 * Math.min(runs, 3));
    }

    boolean surging() {
        return heldWatts() >= surgeWatts();
    }

    double restingFor() {
        return now - lastStrokeAt;
    }

    float chapterFrac() {
        return (float) Math.min(1, chapterSec / DURATION[chapter]);
    }

    double secondsLeft() {
        return Math.max(0, DURATION[chapter] - chapterSec);
    }

    int strokeRate() {
        if (status == null) {
            return 0;
        }
        return status.strokeRateAverage > 0 ? status.strokeRateAverage : status.strokeRate;
    }

    /** Season multiplier for difficulty: 1, then a little harder each season. */
    float ngScale() {
        return 1f + 0.06f * Math.min(runs, 4);
    }

    void hitStop(float seconds) {
        hitStop = Math.max(hitStop, seconds);
    }

    void countHit() {
        chapterHits++;
        if (chapterHits == 10) {
            achieve(DungeonLines.ACH_TEN_HITS, NO_NUM);
        }
    }

    /**
     * This stroke's power over typical. Its measured watts only arrive at the next catch, so up to 3.36
     * the oar hit with the stroke before; now the last few set the level and this pull's own first
     * 0.3 s says harder or easier. The first strokes read low while the monitor catches up.
     */
    private float swingPower() {
        if (chapterStrokes == 0) {
            return 1f;
        }
        float k = levelRel;
        if (livePaddle() && pullReady() && pullRatio() > 0f) {
            k *= Math.max(0.6f, Math.min(1.6f, pullRatio()));
        }
        return chapterStrokes < 3 ? Math.max(0.8f, k) : k;
    }

    private void doSwing() {
        if (floor == null) {
            return;
        }
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            android.util.Log.d("WAKE-SHOT", "swing shot t " + Math.round(now * 10) / 10.0 + " k "
                    + Math.round(swingPower() * 100) / 100.0 + " strokes " + totalStrokes);
        }
        float power = Math.max(0.35f, Math.min(2.2f, swingPower()));
        swing.onSwing(power, knockFor(power), now);
        floor.onSwing(power);
    }

    /**
     * How hard a swing of this power should knock things about, 0..1 across the rower's own envelope:
     * 0 at their low (p10) stroke, 1 a little past their high (p90). Visual only.
     */
    float knockFor(float power) {
        double typical = Math.max(30, profile.typicalWatts());
        float lo = (float) (profile.lowWatts() / typical);
        float hi = (float) (profile.highWatts() * 1.1 / typical);
        if (!(hi - lo > 0.25f)) {
            lo = 0.6f;
            hi = 1.45f;
        }
        return Math.max(0f, Math.min(1f, (power - lo) / (hi - lo)));
    }

    /**
     * The highest a swing may reach at screen x (scene space) without passing under the HUD: the
     * narration and viewer panels always, and a centre banner (alert, choice, result) while one is up.
     * A swing reaches about 260 px either side of the hero, which is added to the banner's width.
     */
    float heroCeiling(float x) {
        float u = uu;
        float d = Math.abs(x - vw / 2f);
        float reach = 270f * u;
        if (decisionActive) {
            if (d < Math.min(vw - 40f * u, 1040f * u) / 2f + reach) {
                return 404f * u;
            }
        } else if (now - decisionResultAt < 3.5) {
            if (d < Math.min(vw - 40f * u, 1040f * u) * 0.38f + reach) {
                return 292f * u;
            }
        } else if (alertText != null && now <= alertUntil) {
            if (d < Math.min(vw - 40f * u, 860f * u) / 2f + reach) {
                return 322f * u;
            }
        }
        return 188f * u;
    }

    // ================================================================= fans, toasts, loot

    void addFans(int n, float x, float y) {
        if (n == 0) {
            return;
        }
        fans = Math.max(0, fans + n);
        viewerBoost = Math.min(1.6f, viewerBoost + Math.max(0, n) / 4000f);
        if (x >= 0) {
            fly(n > 0 ? "+" : "", n, x, y, n > 0 ? 0xFFFFD34A : 0xFFF0655D, n > 300 ? 30f : 22f);
        }
    }

    void fly(String word, int num, float x, float y, int colour, float sizeDp) {
        int i = ftNext;
        ftNext = (ftNext + 1) % FT;
        ftWord[i] = word;
        ftNum[i] = num;
        ftX[i] = x;
        ftY[i] = y;
        ftAge[i] = 0;
        ftLife[i] = 1.4f;
        ftSize[i] = sizeDp;
        ftCol[i] = colour;
    }

    void achieve(int id, int num) {
        if (id < 0 || id >= ach.length || ach[id]) {
            return;
        }
        ach[id] = true;
        achCount++;
        fans += 250;
        if (achQueueLen < achQueue.length) {
            achQueue[achQueueLen++] = id | ((num == NO_NUM ? 0 : Math.max(0, Math.min(9999, num))) << 8);
        }
    }

    void loot(int tier) {
        tier = Math.max(0, Math.min(3, tier));
        if (lootTier >= 0 && now - lootAt < 6.0) {
            lootQueued = Math.max(lootQueued, tier);
            return;
        }
        startLoot(tier);
    }

    private void startLoot(int tier) {
        lootTier = tier;
        lootAt = now;
        int n = DungeonLines.LOOT_NAME.length;
        if (Long.bitCount(lootMask) >= n) {
            lootMask = 0;
        }
        int pick = rnd.nextInt(n);
        for (int k = 0; k < n; k++) {
            int i = (pick + k) % n;
            if ((lootMask & (1L << i)) == 0) {
                pick = i;
                break;
            }
        }
        lootItem = pick;
        lootMask |= 1L << pick;
        int[] bonus = {150, 400, 1000, 2500};
        fans += Math.round(bonus[tier] * (1 + chapter * 0.3f));
        achieve(DungeonLines.ACH_LOOT, NO_NUM);
    }

    /** A big centre banner, e.g. "SURGE TO DODGE!". Floors may also set {@link #alertMeter}. */
    void alert(String text, String sub, double seconds, int colour) {
        if (alertText != text || now > alertUntil) {
            alertAt = now;
        }
        alertText = text;
        alertSub = sub;
        alertUntil = now + seconds;
        alertColour = colour;
    }

    void clearAlert() {
        alertUntil = -100;
    }

    // ================================================================= narration

    /**
     * Ask HOSTILE to say something from a category. A line already on screen keeps its five
     * seconds; the request waits (highest priority wins) and is dropped if it goes stale.
     */
    boolean say(int cat, int pri) {
        if (now < lineUntil && now - lineAt < MIN_SHOW) {
            if (pendCat < 0 || pri >= pendPri) {
                pendCat = cat;
                pendIdx = -1;
                pendPri = pri;
                pendAt = now;
            }
            return true;
        }
        return showLine(cat);
    }

    /**
     * Say one particular line of a category - for beats whose outcome the line must match (the
     * finale's wheel). Queues like {@link #say} when a line is still on screen.
     */
    void sayIndex(int cat, int idx, int pri) {
        if (now < lineUntil && now - lineAt < MIN_SHOW) {
            if (pendCat < 0 || pri >= pendPri) {
                pendCat = cat;
                pendIdx = idx;
                pendPri = pri;
                pendAt = now;
            }
            return;
        }
        showIndexed(cat, idx);
    }

    private void showIndexed(int cat, int idx) {
        String[] pool = DungeonLines.pool(chapter, cat);
        if (idx < 0 || idx >= pool.length) {
            showLine(cat);
            return;
        }
        if (idx < used[cat].length) {
            used[cat][idx] = true;
        }
        setLine(pool[idx]);
    }

    /** HOSTILE's mouth, 0..1, while a line is being delivered - for floors that draw him too. */
    float hostTalk() {
        boolean showing = now < lineUntil && line.len > 0;
        return showing && now - lineAt < Math.min(3.5, lineUntil - lineAt - 1)
                ? (float) Math.abs(Math.sin(now * 17)) : 0f;
    }

    /** HOSTILE's mood: -1 annoyed .. 1 delighted, from how the rower is doing against their usual. */
    float hostMood() {
        return effort >= 1.08f ? 1f : effort < 0.85f && chapterStrokes > 3 ? -1f : 0.2f;
    }

    private boolean showLine(int cat) {
        String tpl = pick(cat);
        if (tpl == null && (cat == DungeonLines.STRONG || cat == DungeonLines.SH_STRONG)) {
            tpl = pick(cat == DungeonLines.STRONG ? DungeonLines.SH_STRONG : DungeonLines.STRONG);
        }
        if (tpl == null && (cat == DungeonLines.WEAK || cat == DungeonLines.SH_WEAK)) {
            tpl = pick(cat == DungeonLines.WEAK ? DungeonLines.SH_WEAK : DungeonLines.WEAK);
        }
        if (tpl == null) {
            return false;
        }
        setLine(tpl);
        return true;
    }

    private void setLine(String tpl) {
        fill(line, tpl);
        wrap();
        lineAt = now;
        lineUntil = now + Math.max(5.5, 2.6 + line.len * 0.055);
        nextTalkAt = lineUntil + 6 + rnd.nextDouble() * 6;
    }

    /** A random line from a category that has not been said on this floor; null when all have. */
    private String pick(int cat) {
        String[] pool = DungeonLines.pool(chapter, cat);
        if (pool.length == 0) {
            return null;
        }
        boolean[] u = used[cat];
        int free = 0;
        for (int i = 0; i < pool.length && i < u.length; i++) {
            if (!u[i]) {
                free++;
            }
        }
        if (free == 0) {
            return null;
        }
        int k = rnd.nextInt(free);
        for (int i = 0; i < pool.length && i < u.length; i++) {
            if (!u[i]) {
                if (k == 0) {
                    u[i] = true;
                    return pool[i];
                }
                k--;
            }
        }
        return null;
    }

    private void fill(Chars out, String tpl) {
        out.clear();
        int n = tpl.length();
        for (int i = 0; i < n; i++) {
            char ch = tpl.charAt(i);
            if (ch == '{' && i + 2 < n && tpl.charAt(i + 2) == '}') {
                char tok = tpl.charAt(i + 1);
                switch (tok) {
                    case 'W':
                        out.addInt(Math.round(lastStrokeW));
                        break;
                    case 'P':
                        out.addInt(Math.max(1, Math.round(Math.abs(effort - 1f) * 100f)));
                        break;
                    case 'V':
                        out.addShort(viewersShown);
                        break;
                    case 'S':
                        out.addInt(strokeRate());
                        break;
                    case 'G':
                        out.addInt(Math.round(floor != null ? floor.gapMetres() : 0));
                        break;
                    case 'N':
                        out.addInt(runs + 1);
                        break;
                    case 'K':
                        out.addInt(chapterHits);
                        break;
                    case 'F':
                        out.addGrouped(fans);
                        break;
                    default:
                        out.add(ch).add(tok).add('}');
                        break;
                }
                i += 2;
            } else {
                out.add(ch);
            }
        }
    }

    private void wrap() {
        float[] sizes = WRAP_SIZES;
        int best = -1;
        for (float size : sizes) {
            textPaint.setTextSize(dp(textDp(size)));
            if (textPaint.measureText(line.buf, 0, line.len) <= narrW) {
                lineBreak = -1;
                lineSize = size;
                return;
            }
            best = -1;
            for (int i = 1; i < line.len; i++) {
                if (line.buf[i] == ' ' && textPaint.measureText(line.buf, 0, i) <= narrW) {
                    best = i;
                }
            }
            if (best > 0 && textPaint.measureText(line.buf, best + 1, line.len - best - 1) <= narrW) {
                lineBreak = best;
                lineSize = size;
                return;
            }
        }
        lineBreak = best;
        lineSize = sizes[sizes.length - 1];
    }

    private static final float[] WRAP_SIZES = {20f, 18.5f, 17f, 15.5f};

    private void stepNarration() {
        if (pendCat >= 0 && (now - lineAt >= MIN_SHOW || now >= lineUntil)) {
            int cat = pendCat;
            int idx = pendIdx;
            pendCat = -1;
            pendIdx = -1;
            if (now - pendAt < 9) {
                if (idx >= 0) {
                    showIndexed(cat, idx);
                } else {
                    showLine(cat);
                }
            }
        }
        if (mode != M_PLAY) {
            return;
        }
        // The floor's opening lines, in order.
        if (introIdx < 3 && now >= nextIntroAt && now >= lineUntil - 0.01 && pendCat < 0) {
            String[] intro = DungeonLines.pool(chapter, DungeonLines.INTRO);
            String tpl;
            if (introIdx == 0 && runs > 0) {
                String[] ng = DungeonLines.pool(chapter, DungeonLines.NGPLUS);
                tpl = ng[rnd.nextInt(ng.length)];
            } else {
                tpl = intro[Math.min(introIdx, intro.length - 1)];
            }
            setLine(tpl);
            used[DungeonLines.INTRO][Math.min(introIdx, 2)] = true;
            introIdx++;
            nextIntroAt = lineUntil + 0.4;
            nextTalkAt = lineUntil + 8;
            return;
        }
        double left = secondsLeft();
        if (!saidMinute && left <= 60) {
            saidMinute = true;
            say(DungeonLines.MINUTE, 4);
        }
        if (!saidFinal && left <= 20) {
            saidFinal = true;
            say(DungeonLines.FINAL, 4);
        }
        if (now < nextTalkAt || now < lineUntil || pendCat >= 0 || introIdx < 3) {
            return;
        }
        int rate = strokeRate();
        boolean said;
        if (hasClockStarted() && restingFor() > 9 && now - lastRestLine > 40) {
            lastRestLine = now;
            said = say(DungeonLines.REST, 1);
        } else if (chapterStrokes >= 4 && effort >= 1.10f && now - lastStrongLine > 40) {
            lastStrongLine = now;
            said = say(rnd.nextBoolean() ? DungeonLines.STRONG : DungeonLines.SH_STRONG, 1);
        } else if (chapterStrokes >= 4 && effort <= 0.86f && effort > 0.2f && restingFor() < 5
                && now - lastWeakLine > 50) {
            lastWeakLine = now;
            said = say(rnd.nextBoolean() ? DungeonLines.WEAK : DungeonLines.SH_WEAK, 1);
        } else if (rate >= profile.typicalRate() + 4 && now - lastRateLine > 90) {
            lastRateLine = now;
            said = say(DungeonLines.RATE, 1);
        } else {
            said = say(floor.ambientCategory(), 0);
            if (!said) {
                said = say(DungeonLines.AMBIENT, 0);
            }
        }
        if (!said) {
            nextTalkAt = now + 8;
        }
    }

    // ================================================================= decisions

    private void stepDecision(float dt) {
        if (floor == null) {
            return;
        }
        if (!decisionDone && !decisionActive && chapterSec >= DURATION[chapter] * floor.decisionAt()) {
            decisionActive = true;
            decisionStart = now;
            decisionMeter = 0f;
            floor.onDecisionStart();
            say(DungeonLines.DECIDE, 5);
        }
        if (!decisionActive) {
            return;
        }
        if (surging()) {
            decisionMeter = Math.min(1f, decisionMeter + dt / DECISION_FILL);
        } else {
            decisionMeter = Math.max(0f, decisionMeter - dt / 40f);
        }
        if (decisionMeter >= 1f) {
            resolveDecision(true);
        } else if (now - decisionStart >= DECISION_WINDOW) {
            resolveDecision(false);
        }
    }

    private void resolveDecision(boolean bold) {
        decisionActive = false;
        decisionDone = true;
        decisionBold = bold;
        decisionResultAt = now;
        choices[chapter] = bold ? 'B' : 'S';
        floor.onDecision(bold);
        if (bold) {
            addFans(Math.round(1200 * (1 + chapter * 0.4f)), vw * 0.5f, vh * 0.42f);
            achieve(DungeonLines.ACH_BOLD, NO_NUM);
            shake.kick(10f * uu);
        } else {
            addFans(250, vw * 0.5f, vh * 0.42f);
            achieve(DungeonLines.ACH_SAFE, NO_NUM);
        }
        say(bold ? DungeonLines.BOLD : DungeonLines.SAFE, 6);
    }

    /** Did the rower take the bold route on floor {@code i}? Later floors call back to it. */
    boolean tookBold(int i) {
        return i >= 0 && i < CHAPTERS && choices[i] == 'B';
    }

    // ================================================================= frame

    @Override
    protected void render(Canvas c, float dt) {
        int W = getWidth();
        int H = getHeight();
        if (W == 0 || H == 0) {
            return;
        }
        vw = W;
        vh = H;
        uu = H / 830f;
        narrW = W * 0.40f - 160f * uu;
        now = sessionSeconds;
        speed = boat.value();
        if (jumpPending) {
            applyJump();
        }
        if (floor == null) {
            enterFloor(chapter, chapterSec);
        }
        // A new floor paints its backdrop when the title card first covers the screen, so the
        // one-off build never lands in the middle of the collapse animation.
        if (mode != M_TITLE || oldFloor == null || now - modeAt >= COLLAPSE_LEN) {
            floor.size(W, H);
        }

        double dA = activeSeconds - lastActive;
        lastActive = activeSeconds;
        if (dA < 0 || dA > 0.25) {
            dA = 0;
        }

        // The stroke: the catch and the swing come from the paddle's real acceleration.
        float ph = strokePhase();
        swing.step(dt, ph, now, lastRel);
        boolean rising = ph > lastPhase + 0.0001f;
        driveBlend += ((rising ? 1f : 0f) - driveBlend) * Math.min(1f, dt * (rising ? 14f : 5f));
        if (ph < 0.12f) {
            catchArmed = true;
        }
        if (catchArmed && rising && ph > 0.03f) {
            catchArmed = false;
            if (isPlaying()) {
                floor.onCatch();
            }
        }
        if (ph < 0.25f) {
            swingArmed = true;
        }
        if (swingArmed && ph >= 0.5f) {
            swingArmed = false;
            lastSwingAt = now;
            if (isPlaying()) {
                doSwing();
            }
        }
        lastPhase = ph;

        if (restingFor() > 4) {
            effort = Math.max(0f, effort - dt * 0.15f);
            if (restStartedAt < 0) {
                restStartedAt = lastStrokeAt;
            }
            if (restingFor() > 12 && hasClockStarted() && chapterStrokes > 0) {
                achieve(DungeonLines.ACH_RESTED, NO_NUM);
            }
        }
        float wdt = dt;
        if (hitStop > 0) {
            hitStop -= dt;
            wdt = dt * 0.08f;
        }
        shake.step(dt);
        parts.step(wdt, 1500f * uu);
        swing.stepProps(wdt, uu, W, H);
        alertMeter = -1f;

        double t = now - modeAt;
        switch (mode) {
            case M_PROLOGUE:
                if (t >= PROLOGUE_LEN) {
                    toTitleFromPrologue();
                }
                floor.step(wdt, chapterSec);
                break;
            case M_TITLE:
                chapterSec += dA;
                if (oldFloor != null && t < COLLAPSE_LEN) {
                    oldFloor.step(wdt, DURATION[Math.max(0, chapter - 1)]);
                    if (t < 0.8) {
                        shake.kick(12f * uu);
                    }
                }
                floor.step(wdt, chapterSec);
                if (t >= TITLE_LEN) {
                    mode = M_PLAY;
                    modeAt = now;
                    if (oldFloor != null) {
                        oldFloor.release();
                        oldFloor = null;
                    }
                    nextIntroAt = now + 0.3;
                    if (chapterSec > 20) {
                        introIdx = 99;
                        nextTalkAt = now + 1;
                    }
                }
                break;
            case M_ENDING:
                floor.step(wdt, chapterSec);
                if (t < 6 && rnd.nextFloat() < dt * 30f) {
                    int k = rnd.nextInt(4);
                    parts.spawn(rnd.nextFloat() * W, -10f, (rnd.nextFloat() - 0.5f) * 120f, 80f + rnd.nextFloat() * 120f,
                            3.2f, 6f * uu, k == 0 ? 0xFFFFD34A : k == 1 ? 0xFFFF5FC8 : k == 2 ? 0xFF35D0BA : 0xFF8FB4FF,
                            true);
                }
                if (t >= ENDING_LEN) {
                    newSeason();
                }
                break;
            default:
                chapterSec += dA;
                floor.step(wdt, chapterSec);
                stepDecision(dt);
                if (chapterSec >= DURATION[chapter]) {
                    nextChapter();
                }
                break;
        }
        stepNarration();
        stepViewers(dt);
        stepToasts();
        if (strokeRate() >= 30) {
            achieve(DungeonLines.ACH_BLENDER, NO_NUM);
        }
        if (now - lastSaveAt > 30) {
            lastSaveAt = now;
            save();
        }

        // ---------------------------------------------------------------- draw
        t = now - modeAt;
        if (mode == M_PROLOGUE) {
            drawPrologue(c, W, H, t);
            return;
        }
        if (mode == M_TITLE) {
            if (oldFloor != null && t < COLLAPSE_LEN) {
                drawCollapse(c, W, H, t);
                drawFly(c, dt);
                return;
            }
            if (t < CARD_END) {
                drawTitleCard(c, W, H, t, 0f);
                return;
            }
            float e = DungeonFloor.smooth((float) ((t - CARD_END) / (TITLE_LEN - CARD_END)));
            c.drawColor(0xFF000000);
            c.save();
            c.translate(0, H * 0.7f * (1f - e));
            drawScene(c);
            c.restore();
            drawTitleCard(c, W, H, t, -H * e);
            drawHud(c, W, H);
            drawFly(c, dt);
            return;
        }
        drawScene(c);
        drawFly(c, dt);
        if (mode == M_ENDING) {
            drawEnding(c, W, H, t);
            return;
        }
        drawHud(c, W, H);
    }

    private void drawScene(Canvas c) {
        c.save();
        c.translate(shake.dx, shake.dy);
        floor.draw(c);
        swing.drawProps(c);
        parts.draw(c);
        swing.drawImpacts(c, now);
        c.restore();
    }

    private void stepViewers(float dt) {
        double base = VIEWER_BASE[chapter] * (1 + runs * 1.5);
        float e = Math.max(0f, Math.min(1.6f, effort));
        double target = base * (0.45 + 0.7 * e) * viewerBoost * (1 + 0.6 * chapterFrac()) * floor.viewerFactor();
        viewerBoost = Math.max(1f, viewerBoost - dt * 0.04f);
        viewers = target;
        double before = viewersShown;
        viewersShown += (target - viewersShown) * Math.min(1, dt * 0.7);
        viewerTrend = viewersShown > before + base * 0.0005 * dt ? 1 : viewersShown < before - base * 0.0005 * dt ? -1 : 0;
        if (viewersShown >= 1_000_000) {
            achieve(DungeonLines.ACH_MILLION, NO_NUM);
        }
    }

    double viewersShown() {
        return viewersShown;
    }

    private void stepToasts() {
        if (toastId >= 0 && now - toastAt > 4.4) {
            toastId = -1;
        }
        boolean lootShowing = lootTier >= 0 && now - lootAt < 6.0;
        if (lootTier >= 0 && !lootShowing) {
            lootTier = -1;
            if (lootQueued >= 0) {
                int q = lootQueued;
                lootQueued = -1;
                startLoot(q);
                lootShowing = true;
            }
        }
        if (toastId < 0 && !lootShowing && achQueueLen > 0) {
            int v = achQueue[0];
            System.arraycopy(achQueue, 1, achQueue, 0, achQueueLen - 1);
            achQueueLen--;
            toastId = v & 0xFF;
            toastNum = v >>> 8;
            toastAt = now;
        }
    }

    // ================================================================= HUD

    private void panel(Canvas c, float l, float t, float r, float b, int body, int edge) {
        fill.setColor(body);
        rr.set(l, t, r, b);
        c.drawRoundRect(rr, 14f * uu, 14f * uu, fill);
        stroke.setColor(edge);
        stroke.setStrokeWidth(3f * uu);
        c.drawRoundRect(rr, 14f * uu, 14f * uu, stroke);
    }

    static float pop(double age) {
        if (age < 0) {
            return 1f;
        }
        return age < 0.2 ? 1f + 0.28f * (float) Math.pow(1 - age / 0.2, 3) : 1f;
    }

    void text(Canvas c, Chars t, int from, int to, float x, float y, float sizeDp, int colour, Paint.Align a,
              boolean heavy) {
        Paint pt = heavy ? textPaint : dimPaint;
        pt.setColor(colour);
        pt.setTextSize(dp(textDp(sizeDp)));
        pt.setTextAlign(a);
        pt.setFakeBoldText(heavy);
        c.drawText(t.buf, from, to - from, x, y, pt);
    }

    void text(Canvas c, Chars t, float x, float y, float sizeDp, int colour, Paint.Align a, boolean heavy) {
        text(c, t, 0, t.len, x, y, sizeDp, colour, a, heavy);
    }

    /** Big outlined text for flying numbers and banners over the scene. */
    void outlined(Canvas c, Chars t, float x, float y, float sizeDp, int colour, Paint.Align a) {
        float px = dp(textDp(sizeDp));
        outline.setTextSize(px);
        outline.setTextAlign(a);
        outline.setStrokeWidth(Math.max(3f, px * 0.16f));
        c.drawText(t.buf, 0, t.len, x, y, outline);
        textPaint.setColor(colour);
        textPaint.setTextSize(px);
        textPaint.setTextAlign(a);
        textPaint.setFakeBoldText(true);
        c.drawText(t.buf, 0, t.len, x, y, textPaint);
    }

    private void drawHud(Canvas c, int W, int H) {
        int accent = DungeonLines.ACCENT[chapter];
        float u = uu;
        // ---- top strip: floor, title, collapse clock, and the season's six floors
        // Read from the seat, 1.2 m away: the label and the collapse clock are the biggest text up here.
        float stripH = 46f * u;
        float base = stripH * 0.74f;
        fill.setColor(0xFF0D0B14);
        c.drawRect(0, 0, W, stripH, fill);
        tmp.clear().add("FLOOR ").addInt(chapter + 1).add(" OF ").addInt(CHAPTERS).add("  ·  ")
                .add(DungeonLines.TITLES[chapter]);
        text(c, tmp, 16f * u, base, 18f, accent, Paint.Align.LEFT, true);
        double left = secondsLeft();
        boolean paused = !isClockRunning();
        boolean urgent = left <= 60 && !paused;
        float urgentPop = urgent ? 1f + 0.08f * (float) Math.max(0, Math.sin(now * 6)) : 1f;
        int clockCol = urgent ? 0xFFFF6A5A : paused ? DIM : TEXT;
        // The digits, big, right-aligned; the caption sits to their left.
        tmp.clear().addClock((int) Math.ceil(left));
        text(c, tmp, W - 16f * u, base + 2f * u, 26f * urgentPop, clockCol, Paint.Align.RIGHT, true);
        float clockW = textPaint.measureText(tmp.buf, 0, tmp.len);
        tmp.clear().add(paused && hasClockStarted() ? "PAUSED - ROW TO RESUME" : "COLLAPSES IN");
        text(c, tmp, W - 16f * u - clockW - 12f * u, base, 18f, paused ? DIM : 0xFFB8B0C8, Paint.Align.RIGHT,
                true);
        // Season pips
        float pipW = 34f * u;
        float pipGap = 8f * u;
        float px0 = W * 0.5f - (CHAPTERS * pipW + (CHAPTERS - 1) * pipGap) / 2f;
        for (int i = 0; i < CHAPTERS; i++) {
            float x0 = px0 + i * (pipW + pipGap);
            int col = i < chapter ? (choices[i] == 'B' ? 0xFFFFD34A : 0xFF8D9BB0) : i == chapter ? accent : 0xFF2C2838;
            fill.setColor(col);
            rr.set(x0, stripH * 0.32f, x0 + pipW, stripH * 0.68f);
            c.drawRoundRect(rr, 4f * u, 4f * u, fill);
        }
        // Progress bar under the strip
        fill.setColor(0xFF1E1A28);
        c.drawRect(0, stripH, W, stripH + 7f * u, fill);
        fill.setColor(urgent ? 0xFFFF6A5A : accent);
        c.drawRect(0, stripH, W * chapterFrac(), stripH + 7f * u, fill);

        float top = stripH + 16f * u;
        drawNarration(c, W, H, top);
        drawViewers(c, W, H, top);
        drawCentreCard(c, W, H, top);
        drawDecision(c, W, H, top + 128f * u);
    }

    private void drawNarration(Canvas c, int W, int H, float top) {
        float u = uu;
        float l = 12f * u;
        float r = W * 0.40f;
        float b = top + 112f * u;
        boolean showing = now < lineUntil && line.len > 0;
        float sc = showing ? pop(now - lineAt) : 1f;
        c.save();
        c.scale(sc, sc, l + 60f * u, top + 56f * u);
        panel(c, l, top, r, b, 0xFF15121F, showing ? DungeonLines.ACCENT[chapter] : 0xFF2C2838);
        hero.host(c, l + 64f * u, top + 60f * u, 0.82f * u, hostTalk(), hostMood(), now);
        float tx = l + 128f * u;
        if (showing) {
            if (lineBreak < 0) {
                text(c, line, 0, line.len, tx, top + 66f * u, lineSize, TEXT, Paint.Align.LEFT, true);
            } else {
                text(c, line, 0, lineBreak, tx, top + 48f * u, lineSize, TEXT, Paint.Align.LEFT, true);
                text(c, line, lineBreak + 1, line.len, tx, top + 84f * u, lineSize, TEXT, Paint.Align.LEFT, true);
            }
        } else {
            label(c, DungeonLines.HOST, tx, top + 52f * u, 15f, DungeonLines.ACCENT[chapter], Paint.Align.LEFT);
            label(c, "is watching. Always.", tx, top + 82f * u, 14f, DIM, Paint.Align.LEFT);
        }
        c.restore();
    }

    private void drawViewers(Canvas c, int W, int H, float top) {
        float u = uu;
        float r = W - 12f * u;
        float l = r - 330f * u;
        float b = top + 112f * u;
        panel(c, l, top, r, b, 0xFF15121F, 0xFF2C2838);
        // LIVE badge
        boolean blink = (now % 1.2) < 0.8;
        fill.setColor(blink ? 0xFFE8433A : 0xFF7A2420);
        rr.set(l + 14f * u, top + 14f * u, l + 72f * u, top + 38f * u);
        c.drawRoundRect(rr, 6f * u, 6f * u, fill);
        bold(c, "LIVE", l + 43f * u, top + 32f * u, 12f, 0xFFFFFFFF, Paint.Align.CENTER);
        label(c, "VIEWERS", l + 84f * u, top + 33f * u, 13f, DIM, Paint.Align.LEFT);
        tmp.clear().addShort(viewersShown);
        text(c, tmp, l + 16f * u, top + 82f * u, 34f, 0xFFFFFFFF, Paint.Align.LEFT, true);
        textPaint.setTextSize(dp(textDp(34f)));
        float nw = textPaint.measureText(tmp.buf, 0, tmp.len);
        // Trend arrow
        if (viewerTrend != 0) {
            float ax = l + 30f * u + nw;
            float ay = top + 66f * u;
            tri.rewind();
            if (viewerTrend > 0) {
                tri.moveTo(ax, ay + 10f * u);
                tri.lineTo(ax + 18f * u, ay + 10f * u);
                tri.lineTo(ax + 9f * u, ay - 8f * u);
            } else {
                tri.moveTo(ax, ay - 8f * u);
                tri.lineTo(ax + 18f * u, ay - 8f * u);
                tri.lineTo(ax + 9f * u, ay + 10f * u);
            }
            tri.close();
            fill.setColor(viewerTrend > 0 ? 0xFF6AF08A : 0xFFF0655D);
            c.drawPath(tri, fill);
        }
        tmp.clear().add("FANS ").addGrouped(fans);
        text(c, tmp, r - 14f * u, top + 102f * u, 13f, 0xFFFFD34A, Paint.Align.RIGHT, true);
    }

    /** Loot box or achievement, top centre, one at a time. */
    private void drawCentreCard(Canvas c, int W, int H, float top) {
        float u = uu;
        float l = W * 0.40f + 14f * u;
        float r = W - 12f * u - 330f * u - 14f * u;
        float b = top + 112f * u;
        float cx = (l + r) / 2f;
        if (lootTier >= 0 && now - lootAt < 6.0) {
            double a = now - lootAt;
            float sc = pop(a);
            c.save();
            c.scale(sc, sc, cx, (top + b) / 2f);
            int col = DungeonLines.BOX_COLOUR[lootTier];
            panel(c, l, top, r, b, 0xFF17141F, col);
            float lid = a < 1.1 ? 0f : Math.min(1f, (float) (a - 1.1) * 5f);
            hero.lootBox(c, l + 62f * u, top + 92f * u, 1.05f * u, col, lid, a < 1.1 ? (float) (a / 1.1) : 0f, now);
            if (a >= 1.1 && a < 1.15) {
                parts.burst(l + 62f * u, top + 60f * u, 18, 420f * u, 0.9f, 5f * u, col, true);
            }
            float tx = l + 124f * u;
            bold(c, DungeonLines.BOX_TIER[lootTier], tx, top + 34f * u, 14f, col, Paint.Align.LEFT);
            if (a < 1.1) {
                label(c, "opening...", tx, top + 72f * u, 18f, DIM, Paint.Align.LEFT);
            } else {
                bold(c, DungeonLines.LOOT_NAME[lootItem], tx, top + 68f * u, 19f, TEXT, Paint.Align.LEFT);
                label(c, DungeonLines.LOOT_DESC[lootItem], tx, top + 98f * u, 15f, DIM, Paint.Align.LEFT);
            }
            c.restore();
            return;
        }
        if (toastId >= 0) {
            double a = now - toastAt;
            float sc = pop(a);
            c.save();
            c.scale(sc, sc, cx, (top + b) / 2f);
            panel(c, l, top, r, b, 0xFF17141F, 0xFFFFD34A);
            hero.trophy(c, l + 54f * u, top + 72f * u, 1.2f * u, 0xFFFFD34A);
            float tx = l + 104f * u;
            bold(c, "ACHIEVEMENT UNLOCKED", tx, top + 32f * u, 12f, 0xFFFFD34A, Paint.Align.LEFT);
            bold(c, DungeonLines.ACH_NAME[toastId], tx, top + 66f * u, 19f, TEXT, Paint.Align.LEFT);
            String d = DungeonLines.ACH_DESC[toastId];
            if (d.indexOf('{') >= 0) {
                double saved = lastStrokeW;
                lastStrokeW = toastNum;
                fill(tmp2, d);
                lastStrokeW = saved;
                text(c, tmp2, tx, top + 96f * u, 15f, DIM, Paint.Align.LEFT, false);
            } else {
                label(c, d, tx, top + 96f * u, 15f, DIM, Paint.Align.LEFT);
            }
            c.restore();
        }
    }

    /** True while a centre banner (an alert, a choice, or a choice's result) is on screen, so a floor
     *  can move big background lettering out from under it. */
    boolean bannerUp() {
        return decisionActive || now - decisionResultAt < 3.5 || (alertText != null && now <= alertUntil);
    }

    private void drawDecision(Canvas c, int W, int H, float top) {
        float u = uu;
        boolean result = !decisionActive && now - decisionResultAt < 3.5;
        if (!decisionActive && !result) {
            drawAlert(c, W, top);
            return;
        }
        float pw = Math.min(W - 40f * u, 1040f * u);
        float l = (W - pw) / 2f;
        float r = l + pw;
        if (result) {
            float b = top + 86f * u;
            float sc = pop(now - decisionResultAt);
            c.save();
            c.scale(sc, sc, W / 2f, top + 43f * u);
            int col = decisionBold ? 0xFFFFD34A : 0xFF8FB4FF;
            panel(c, l + pw * 0.12f, top, r - pw * 0.12f, b, 0xFF17141F, col);
            bold(c, decisionBold ? "BOLD ROUTE" : "SAFE ROUTE", W / 2f, top + 34f * u, 15f, col, Paint.Align.CENTER);
            bold(c, decisionBold ? floor.boldLabel() : floor.safeLabel(), W / 2f, top + 70f * u, 24f, TEXT,
                    Paint.Align.CENTER);
            c.restore();
            return;
        }
        double age = now - decisionStart;
        float sc = pop(age);
        float b = top + 190f * u;
        c.save();
        c.scale(sc, sc, W / 2f, top + 95f * u);
        panel(c, l, top, r, b, 0xFF141019, DungeonLines.ACCENT[chapter]);
        bold(c, floor.decisionTitle(), W / 2f, top + 38f * u, 22f, TEXT, Paint.Align.CENTER);
        // Countdown
        int secs = (int) Math.ceil(Math.max(0, DECISION_WINDOW - age));
        tmp.clear().addInt(secs).add("s");
        text(c, tmp, r - 22f * u, top + 38f * u, 20f, secs <= 5 ? 0xFFFF6A5A : DIM, Paint.Align.RIGHT, true);
        float mid = (l + r) / 2f;
        float oy = top + 56f * u;
        float oh = 116f * u;
        // Bold option (left), safe option (right)
        boolean hot = surging();
        panel(c, l + 18f * u, oy, mid - 9f * u, oy + oh, hot ? 0xFF3A2410 : 0xFF221A14, 0xFFFFB13A);
        panel(c, mid + 9f * u, oy, r - 18f * u, oy + oh, 0xFF141C2A, 0xFF8FB4FF);
        tmp.clear().add("SURGE  →  ").add(floor.boldLabel());
        text(c, tmp, l + 36f * u, oy + 36f * u, 19f, 0xFFFFC65A, Paint.Align.LEFT, true);
        label(c, floor.boldHint(), l + 36f * u, oy + 64f * u, 14f, 0xFFE8CFA6, Paint.Align.LEFT);
        tmp.clear().add("EASY  →  ").add(floor.safeLabel());
        text(c, tmp, mid + 27f * u, oy + 36f * u, 19f, 0xFFB5CBFF, Paint.Align.LEFT, true);
        label(c, floor.safeHint(), mid + 27f * u, oy + 64f * u, 14f, 0xFFB9C3D6, Paint.Align.LEFT);
        label(c, "row easy and it's yours", mid + 27f * u, oy + 98f * u, 13f, 0xFF7F8AA0, Paint.Align.LEFT);
        // Live surge meter
        float ml = l + 36f * u;
        float mr = mid - 30f * u;
        float my = oy + 84f * u;
        fill.setColor(0xFF120D08);
        rr.set(ml, my, mr, my + 16f * u);
        c.drawRoundRect(rr, 8f * u, 8f * u, fill);
        fill.setColor(hot ? 0xFFFFC65A : 0xFFB07A2A);
        rr.set(ml, my, ml + (mr - ml) * decisionMeter, my + 16f * u);
        c.drawRoundRect(rr, 8f * u, 8f * u, fill);
        tmp.clear().add("HOLD ").addInt((int) Math.round(surgeWatts())).add("+ W  ·  NOW ")
                .addInt((int) Math.round(heldWatts())).add(" W");
        text(c, tmp, ml, my + 36f * u, 13f, hot ? 0xFFFFE2A0 : 0xFFB39470, Paint.Align.LEFT, true);
        c.restore();
    }

    private void drawAlert(Canvas c, int W, float top) {
        if (now > alertUntil || alertText == null) {
            return;
        }
        float u = uu;
        float sc = pop(now - alertAt);
        float pw = Math.min(W - 40f * u, 860f * u);
        float l = (W - pw) / 2f;
        float b = top + (alertMeter >= 0 ? 112f : 84f) * u;
        c.save();
        c.scale(sc, sc, W / 2f, top + 40f * u);
        panel(c, l, top, l + pw, b, 0xFF160F12, alertColour);
        bold(c, alertText, W / 2f, top + 40f * u, 24f, alertColour, Paint.Align.CENTER);
        if (alertSub != null) {
            label(c, alertSub, W / 2f, top + 70f * u, 15f, 0xFFD8D0E0, Paint.Align.CENTER);
        }
        if (alertMeter >= 0) {
            float ml = l + 40f * u;
            float mr = l + pw - 40f * u;
            float my = top + 84f * u;
            fill.setColor(0xFF2A1A1E);
            rr.set(ml, my, mr, my + 14f * u);
            c.drawRoundRect(rr, 7f * u, 7f * u, fill);
            fill.setColor(alertColour);
            rr.set(ml, my, ml + (mr - ml) * Math.min(1f, alertMeter), my + 14f * u);
            c.drawRoundRect(rr, 7f * u, 7f * u, fill);
        }
        c.restore();
    }

    private void drawFly(Canvas c, float dt) {
        for (int i = 0; i < FT; i++) {
            if (ftLife[i] <= 0) {
                continue;
            }
            ftAge[i] += dt;
            if (ftAge[i] >= ftLife[i]) {
                ftLife[i] = 0;
                continue;
            }
            float a = ftAge[i];
            float y = ftY[i] - 90f * uu * a;
            float sc = a < 0.15f ? 1f + 0.6f * (1f - a / 0.15f) : 1f;
            tmp.clear().add(ftWord[i]);
            if (ftNum[i] != NO_NUM) {
                tmp.addGrouped(Math.abs((long) ftNum[i]));
            }
            outlined(c, tmp, ftX[i], y, ftSize[i] * sc, ftCol[i], Paint.Align.CENTER);
        }
    }

    // ================================================================= cinematics

    private void drawStars(Canvas c, int W, int H, float drift) {
        for (int i = 0; i < starX.length; i++) {
            float tw = 0.5f + 0.5f * (float) Math.sin(now * (1.3 + (i % 5) * 0.4) + i);
            fill.setColor(((int) (60 + 150 * tw) << 24) | 0xFFFFFF);
            float y = (starY[i] * H + drift * (0.3f + (i % 3) * 0.3f)) % H;
            c.drawCircle(starX[i] * W, y, (1.2f + (i % 3)) * uu, fill);
        }
    }

    private void drawPrologue(Canvas c, int W, int H, double t) {
        float u = uu;
        c.drawColor(0xFF07060C);
        drawStars(c, W, H, (float) (now * 120.0) * u);
        // Show logo
        float lx = W * 0.5f;
        float sc = pop(t - 0.1);
        c.save();
        c.scale(sc, sc, lx, 110f * u);
        tmp.clear().add(DungeonLines.SHOW);
        outlined(c, tmp, lx, 120f * u, 64f, 0xFFFFD34A, Paint.Align.CENTER);
        c.restore();
        fill.setColor(0xFFE8433A);
        rr.set(lx - 62f * u, 140f * u, lx + 62f * u, 168f * u);
        c.drawRoundRect(rr, 6f * u, 6f * u, fill);
        tmp.clear();
        if (runs > 0) {
            tmp.add("SEASON ").addInt(runs + 1);
        } else {
            tmp.add("LIVE");
        }
        text(c, tmp, lx, 161f * u, 13f, 0xFFFFFFFF, Paint.Align.CENTER, true);

        // The fall: ROWBERT and DUFFEL tumbling down through a hole, forever.
        float fx = W * 0.20f;
        fill.setColor(0xFF000000);
        rr.set(fx - 150f * u, 200f * u, fx + 150f * u, 250f * u);
        c.drawOval(rr, fill);
        stroke.setColor(0xFFFF5A36);
        stroke.setStrokeWidth(5f * u);
        c.drawOval(rr, stroke);
        float fallY = (float) ((t * 260.0) % 700.0) * u;
        c.save();
        c.translate(fx, 330f * u + fallY * 0.25f);
        c.rotate((float) (t * 90.0));
        hero.runner(c, 0, 110f * u, 0.78f * u, (float) (now * 9.0), 1f, 0.5f + 0.5f * (float) Math.sin(now * 5),
                DungeonHero.ARMS_OAR, 0.3f, 0f, 1f, runs > 0, now);
        c.restore();
        c.save();
        c.translate(fx + 120f * u, 520f * u + fallY * 0.12f);
        c.rotate((float) (-t * 140.0));
        hero.duffel(c, 0, 20f * u, 1.1f * u, 0.8f, 0f, true, false, now);
        c.restore();

        // HOSTILE and the premise, a line at a time.
        float px = W * 0.38f;
        float pr = W - 40f * u;
        float pt = 210f * u;
        float pb = H - 90f * u;
        panel(c, px, pt, pr, pb, 0xFF15121F, 0xFFFFD34A);
        hero.host(c, px + 90f * u, pt + 110f * u, 1.25f * u, (float) Math.abs(Math.sin(now * 15)), 0.6f, now);
        String[] lines = runs > 0 ? DungeonLines.PROLOGUE_NG : DungeonLines.PROLOGUE;
        float ly = pt + 70f * u;
        float tx = px + 190f * u;
        float maxW = pr - tx - 30f * u;
        for (int i = 0; i < lines.length; i++) {
            double at = 0.6 + i * 2.5;
            if (t < at) {
                break;
            }
            float s = pop(t - at);
            fill(tmp, lines[i]);
            c.save();
            c.scale(s, s, tx, ly);
            ly = drawWrapped(c, tmp, tx, ly, maxW, 21f, i == lines.length - 1 ? 0xFFFFD34A : TEXT) + 26f * u;
            c.restore();
        }
        label(c, "tap to skip", W / 2f, H - 40f * u, 13f, FAINT, Paint.Align.CENTER);
    }

    /** Draws a Chars wrapped into rows no wider than {@code maxW}; returns the next baseline. */
    private float drawWrapped(Canvas c, Chars t, float x, float y, float maxW, float sizeDp, int colour) {
        textPaint.setTextSize(dp(textDp(sizeDp)));
        float lh = dp(textDp(sizeDp)) * 1.32f;
        int start = 0;
        while (start < t.len) {
            int end = t.len;
            if (textPaint.measureText(t.buf, start, end - start) > maxW) {
                int best = -1;
                for (int i = start + 1; i < t.len; i++) {
                    if (t.buf[i] == ' ' && textPaint.measureText(t.buf, start, i - start) <= maxW) {
                        best = i;
                    }
                }
                end = best > start ? best : t.len;
            }
            text(c, t, start, end, x, y, sizeDp, colour, Paint.Align.LEFT, true);
            y += lh;
            start = end + 1;
        }
        return y - lh;
    }

    private void drawCollapse(Canvas c, int W, int H, double t) {
        c.drawColor(0xFF000000);
        float drop = t < 0.7 ? 0f : (float) (0.5 * 2600.0 * (t - 0.7) * (t - 0.7)) * uu;
        c.save();
        c.translate(shake.dx, shake.dy + drop);
        oldFloor.draw(c);
        // Cracks race across the floor before it goes.
        float k = DungeonFloor.clamp01((float) (t / 0.7));
        stroke.setColor(0xFF000000);
        stroke.setStrokeWidth(6f * uu);
        float gy = H * 0.84f;
        float x0 = 0;
        float y0 = gy;
        for (int i = 1; i <= 9; i++) {
            float x1 = W * i / 9f * k;
            float y1 = gy + (DungeonFloor.hash(i * 31) - 0.5f) * 60f * uu;
            c.drawLine(x0, y0, x1, y1, stroke);
            x0 = x1;
            y0 = y1;
        }
        c.restore();
        parts.draw(c);
        if (t > 0.15) {
            float s = pop(t - 0.15);
            c.save();
            c.scale(s, s, W / 2f, H * 0.42f);
            tmp.clear().add("FLOOR ").addInt(chapter).add(" CLEARED");
            outlined(c, tmp, W / 2f, H * 0.42f, 48f, 0xFFFFD34A, Paint.Align.CENTER);
            tmp.clear().add("it's collapsing anyway");
            outlined(c, tmp, W / 2f, H * 0.42f + 60f * uu, 20f, 0xFFFFFFFF, Paint.Align.CENTER);
            c.restore();
        }
        if (rnd.nextFloat() < 0.6f) {
            parts.spawn(rnd.nextFloat() * W, H * 0.9f + drop, (rnd.nextFloat() - 0.5f) * 200f, -200f * rnd.nextFloat(),
                    1.4f, (4f + rnd.nextFloat() * 8f) * uu, 0xFF5A5060, true);
        }
    }

    private void drawTitleCard(Canvas c, int W, int H, double t, float yOff) {
        float u = uu;
        int accent = DungeonLines.ACCENT[chapter];
        c.save();
        c.translate(0, yOff);
        fill.setColor(0xFF0A0812);
        c.drawRect(0, 0, W, H, fill);
        drawStars(c, W, H, 0f);
        // Two accent bands, tilted, like a show's title sting.
        c.save();
        c.rotate(-6f, W / 2f, H / 2f);
        fill.setColor((accent & 0x00FFFFFF) | 0x38000000);
        c.drawRect(-W * 0.2f, H * 0.30f, W * 1.2f, H * 0.36f, fill);
        fill.setColor((accent & 0x00FFFFFF) | 0x20000000);
        c.drawRect(-W * 0.2f, H * 0.66f, W * 1.2f, H * 0.69f, fill);
        c.restore();
        double ct = t - COLLAPSE_LEN;
        float cx = W * 0.56f;
        if (previously) {
            label(c, "PREVIOUSLY ON " + DungeonLines.SHOW + "...", cx, H * 0.22f, 18f, DIM, Paint.Align.CENTER);
        }
        float s1 = pop(ct - 0.1);
        c.save();
        c.scale(s1, s1, cx, H * 0.30f);
        tmp.clear().add("FLOOR ").addInt(chapter + 1).add(" OF ").addInt(CHAPTERS);
        text(c, tmp, cx, H * 0.31f, 24f, accent, Paint.Align.CENTER, true);
        c.restore();
        float s2 = pop(ct - 0.45);
        if (ct > 0.45) {
            c.save();
            c.scale(s2, s2, cx, H * 0.45f);
            tmp.clear().add(DungeonLines.TITLES[chapter]);
            outlined(c, tmp, cx, H * 0.47f, 70f, 0xFFFFFFFF, Paint.Align.CENTER);
            c.restore();
        }
        if (ct > 1.1) {
            float s3 = pop(ct - 1.1);
            c.save();
            c.scale(s3, s3, cx, H * 0.58f);
            bold(c, DungeonLines.SETUP_A[chapter], cx, H * 0.58f, 21f, 0xFFE6E0F0, Paint.Align.CENTER);
            bold(c, DungeonLines.SETUP_B[chapter], cx, H * 0.58f + 40f * u, 21f, accent, Paint.Align.CENTER);
            c.restore();
        }
        hero.host(c, W * 0.14f, H * 0.48f, 1.6f * u, (float) Math.abs(Math.sin(now * 14)), 0.5f, now);
        // The season so far
        float pipW = 60f * u;
        float gap = 14f * u;
        float x0 = cx - (CHAPTERS * pipW + (CHAPTERS - 1) * gap) / 2f;
        for (int i = 0; i < CHAPTERS; i++) {
            int col = i < chapter ? (choices[i] == 'B' ? 0xFFFFD34A : 0xFF8D9BB0) : i == chapter ? accent : 0xFF2C2838;
            fill.setColor(col);
            rr.set(x0 + i * (pipW + gap), H * 0.78f, x0 + i * (pipW + gap) + pipW, H * 0.78f + 12f * u);
            c.drawRoundRect(rr, 6f * u, 6f * u, fill);
        }
        tmp.clear().add("FANS ").addGrouped(fans).add("   ·   ACHIEVEMENTS ").addInt(achCount);
        text(c, tmp, cx, H * 0.78f + 48f * u, 15f, DIM, Paint.Align.CENTER, true);
        c.restore();
    }

    private void drawEnding(Canvas c, int W, int H, double t) {
        float u = uu;
        float pw = Math.min(W - 80f * u, 1100f * u);
        float l = (W - pw) / 2f;
        float top = 70f * u;
        float b = H - 50f * u;
        float sc = pop(t - 1.0);
        if (t < 1.0) {
            return;
        }
        c.save();
        c.scale(sc, sc, W / 2f, H / 2f);
        panel(c, l, top, l + pw, b, 0xFF120F1A, 0xFFFFD34A);
        hero.host(c, l + 120f * u, top + 140f * u, 1.3f * u, (float) Math.abs(Math.sin(now * 15)), 1f, now);
        float cx = l + pw * 0.58f;
        tmp.clear().add("SEASON ").addInt(runs).add(" COMPLETE");
        text(c, tmp, cx, top + 70f * u, 22f, DIM, Paint.Align.CENTER, true);
        if (t > 2.0) {
            float s2 = pop(t - 2.0);
            c.save();
            c.scale(s2, s2, cx, top + 160f * u);
            tmp.clear().add(DungeonLines.ENDING_TIER[endingTier]);
            outlined(c, tmp, cx, top + 170f * u, 72f, endingTier == 2 ? 0xFFFFD34A : endingTier == 1 ? 0xFF6AF08A
                    : 0xFFF0655D, Paint.Align.CENTER);
            c.restore();
        }
        if (t > 3.2) {
            bold(c, DungeonLines.ENDING_LINE_A[endingTier], cx, top + 240f * u, 20f, TEXT, Paint.Align.CENTER);
            bold(c, DungeonLines.ENDING_LINE_B[endingTier], cx, top + 278f * u, 18f, DIM, Paint.Align.CENTER);
        }
        if (t > 4.5) {
            tmp.clear().add("FANS ").addGrouped(endingFans).add("   ·   BOLD ROUTES ").addInt(endingBold)
                    .add("/6   ·   ACHIEVEMENTS ").addInt(endingAch);
            text(c, tmp, cx, top + 340f * u, 17f, 0xFFFFD34A, Paint.Align.CENTER, true);
            float best = bests.get("dungeon.best", 0);
            tmp.clear().add("BEST SEASON ").addGrouped((long) best);
            text(c, tmp, cx, top + 374f * u, 14f, DIM, Paint.Align.CENTER, true);
        }
        if (t > 6.0) {
            int left = (int) Math.ceil(ENDING_LEN - t);
            tmp.clear().add("SEASON ").addInt(runs + 1).add(" STARTS IN ").addInt(left).add("  -  NEW GAME+");
            text(c, tmp, cx, b - 36f * u, 16f, DungeonLines.ACCENT[0], Paint.Align.CENTER, true);
        }
        c.restore();
    }

    // ================================================================= text buffer

    /** A reusable character buffer, so numbers on screen are built without allocating Strings. */
    static final class Chars {
        final char[] buf;
        int len;

        Chars(int capacity) {
            buf = new char[capacity];
        }

        Chars clear() {
            len = 0;
            return this;
        }

        Chars add(String s) {
            if (s == null) {
                return this;
            }
            int n = Math.min(s.length(), buf.length - len);
            s.getChars(0, n, buf, len);
            len += n;
            return this;
        }

        Chars add(char ch) {
            if (len < buf.length) {
                buf[len++] = ch;
            }
            return this;
        }

        Chars addInt(long v) {
            if (v < 0) {
                add('-');
                v = -v;
            }
            if (v == 0) {
                return add('0');
            }
            int start = len;
            while (v > 0 && len < buf.length) {
                buf[len++] = (char) ('0' + (v % 10));
                v /= 10;
            }
            for (int i = start, j = len - 1; i < j; i++, j--) {
                char t = buf[i];
                buf[i] = buf[j];
                buf[j] = t;
            }
            return this;
        }

        /** 12,345 */
        Chars addGrouped(long v) {
            if (v < 0) {
                add('-');
                v = -v;
            }
            if (v < 1000) {
                return addInt(v);
            }
            addGrouped(v / 1000);
            add(',');
            long r = v % 1000;
            if (r < 100) {
                add('0');
            }
            if (r < 10) {
                add('0');
            }
            return addInt(r);
        }

        /** 8,412 / 31.2K / 1.24M / 2.1B */
        Chars addShort(double v) {
            if (v < 10000) {
                return addGrouped(Math.round(v));
            }
            double d;
            char unit;
            if (v < 1e6) {
                d = v / 1e3;
                unit = 'K';
            } else if (v < 1e9) {
                d = v / 1e6;
                unit = 'M';
            } else {
                d = v / 1e9;
                unit = 'B';
            }
            if (d < 10) {
                long hundredths = Math.round(d * 100);
                addInt(hundredths / 100).add('.');
                long f = hundredths % 100;
                if (f < 10) {
                    add('0');
                }
                addInt(f);
            } else if (d < 100) {
                long tenths = Math.round(d * 10);
                addInt(tenths / 10).add('.').addInt(tenths % 10);
            } else {
                addInt(Math.round(d));
            }
            return add(unit);
        }

        /** m:ss */
        Chars addClock(int secs) {
            secs = Math.max(0, secs);
            addInt(secs / 60).add(':');
            int s = secs % 60;
            if (s < 10) {
                add('0');
            }
            return addInt(s);
        }
    }
}
