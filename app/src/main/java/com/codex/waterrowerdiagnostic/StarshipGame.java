package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * STARSHIP - "The Rusty Oar", a story campaign in six chapters.
 *
 * <p>The rower asked for themed games that play like a story: "you row like 5-10 min then the story
 * changes to another scene which you are in". This is the military space comedy one: an ordinary
 * depot guard, a smug, impossibly old brass wedge called WEDGE that you used as a
 * doorstop, and a stolen alien warship that - because Wedge is lazy and a genius - runs on your legs.
 *
 * <p><b>The campaign.</b> Six chapters, each a different scene you are in: a hover-skiff escape across
 * a burning battlefield, a dead reactor you row awake, a chase through an asteroid belt, a stealth run
 * through an enemy dock, a collapsing wormhole and a fleet battle that ends in the jump home. Each
 * lasts 5-8 minutes of ROWING time ({@link #activeSeconds}): resting does not move the story. The
 * chapter and the seconds into it are saved every 30 s and on {@link #onStop()}, so the ~39 minute
 * campaign is a journey across sessions. Finishing it banks a run and starts NEW GAME+.
 *
 * <p><b>No game over.</b> How well you row decides what happens - challenges dodged or taken on the
 * hull, which branch of a decision, which lines Wedge says, how good the ending is - never whether
 * the story goes on.
 *
 * <p><b>This class</b> owns the campaign: the clock, the narration queue, the challenges (a timed
 * push measured from per-stroke power against the rower's own profile), the leg decisions, the blast
 * doors and title cards between chapters, and the HUD. Each chapter's scene is a
 * {@link StarshipScene} that builds its own bitmaps and draws itself.
 */
final class StarshipGame extends GameView {

    static final String K_CHAPTER = "starship.chapter";
    static final String K_SECONDS = "starship.seconds";
    static final String K_RUNS = "starship.runs";
    /** Highest RENOWN at the end of a campaign. The home card's PB. */
    static final String K_BEST = "starship.best";
    static final String K_SCORE = "starship.score";
    static final String K_CHOICES = "starship.choices";
    static final String K_HULL = "starship.hull";
    static final String K_WON = "starship.won";
    static final String K_TRIES = "starship.tries";

    static final int CHAPTERS = 6;
    /** Rowing seconds per chapter: an opener of 5 minutes, a finale of 8. */
    static final float[] DURATION = {300f, 360f, 420f, 420f, 360f, 480f};
    static final String[] TITLES = {"THE DOORSTOP", "WAKE THE BEAST", "THE GRAVEL RUN", "QUIET AS A MOUSE",
            "THE CLOSING THROAT", "THE LAST JUMP"};
    private static final String[] HEADER = {"CHAPTER 1  -  THE DOORSTOP", "CHAPTER 2  -  WAKE THE BEAST",
            "CHAPTER 3  -  THE GRAVEL RUN", "CHAPTER 4  -  QUIET AS A MOUSE", "CHAPTER 5  -  THE CLOSING THROAT",
            "CHAPTER 6  -  THE LAST JUMP"};
    private static final String[] CARD_NUM = {"CHAPTER ONE", "CHAPTER TWO", "CHAPTER THREE", "CHAPTER FOUR",
            "CHAPTER FIVE", "CHAPTER SIX"};

    static String[] chapterTitles() {
        return TITLES.clone();
    }

    /* Narration priorities. */
    static final int PR_FILL = 0;
    static final int PR_REACT = 1;
    static final int PR_EVENT = 2;
    static final int PR_BEAT = 3;
    static final int PR_DECISION = 4;

    /* Challenge measurement. */
    static final int EV_AVG = 0;
    static final int EV_COUNT = 1;
    static final int EV_CUSTOM = 2;

    private static final int M_INTRO = 0;
    private static final int M_PLAY = 1;
    private static final int M_TRANS = 2;
    private static final int M_END = 3;

    private static final int INTRO_PROLOGUE = 0;
    private static final int INTRO_NG = 1;
    private static final int INTRO_RESUME = 2;

    private static final float T_RESOLVE = 1.8f;
    private static final float T_CLOSE = 0.7f;
    private static final float T_CARD = 4.8f;
    private static final float T_OPEN = 1.0f;
    private static final float T_END_CARD = 17f;

    /**
     * A line stays up at least this long: read mid-effort from 1.2 m. 3.33: lines are short now and
     * ride on top of the action, so they turn over faster and leave the screen sooner.
     */
    private static final double MIN_SHOW = 4.2;
    private static final double HOLD = 5.8;

    private final PersonalBests bests;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Rect srcRect = new Rect();
    final Fx.Particles fx = new Fx.Particles();
    final Fx.Shake shake = new Fx.Shake();
    private final java.util.Random rnd = new java.util.Random();

    /* ---- campaign state (saved) ---- */
    int chapter;
    double chapterSec;
    int runs;
    float score;
    int choices;
    float hull = 100f;
    float won;
    float tries;

    private double lastActive;
    private double saveMark;
    private float chapterScoreStart;
    private float chapterWonStart;
    private float chapterTriesStart;

    /* ---- presentation ---- */
    private int mode = M_INTRO;
    private int introKind;
    private double modeAt;
    private boolean clanged;
    private final StarshipScene[] scenes = new StarshipScene[CHAPTERS];
    private StarshipScene scene;
    private int sceneChapter = -1;
    private Bitmap doorBmp;
    private Bitmap portraitBmp;
    private int sharedW;
    private int sharedH;
    private int endTier;
    private float endScore;
    private String cardA;
    private String cardB;
    private String cardC;
    private String cardD;
    private String cardE;

    /* ---- the rower's numbers ---- */
    private double peakWatts;
    private int lastMeterStroke = -1;
    private boolean meterPowered;
    private boolean judgedByCounter;
    /** Per-stroke power over the rower's typical, smoothed over a few strokes; decays when they stop. */
    float powerK;
    double lastStrokeW;
    double lastStrokeAt = -100;
    int strokesSeen;
    private final float[] recentK = new float[8];
    private int recentN;
    private int recentNext;
    private int easyRun;
    private double chapterBestW;
    private boolean stoppedSaid;
    private boolean waitSaid;
    float hitStop;

    /* ---- challenges and decisions ---- */
    private int evKind;          // 0 none, 1 challenge, 2 decision
    private int evId;
    private int evMode;
    private double evAt;
    private double evLen;
    private double evThr;
    private int evNeed;
    private double evSum;
    private int evN;
    private int evHard;
    private float evShown;
    private int evOkPool;
    private int evFailPool;
    private String evLabel;
    private int decIndex;
    private boolean lastOk;
    private double resultAt = -100;
    private int resultKind;
    private String resultText;

    /* ---- narration ---- */
    private StarshipLines.Line cur;
    private String curA;
    private String curB;
    private int curWho;
    private double curAt = -100;
    private float curW;
    private static final int QMAX = 6;
    private final StarshipLines.Line[] qLine = new StarshipLines.Line[QMAX];
    private final int[] qPrio = new int[QMAX];
    private final int[] qN = new int[QMAX];
    private final double[] qAt = new double[QMAX];
    private int qSize;
    private final boolean[][] used = new boolean[StarshipLines.POOLS][];
    private final boolean[][] usedGeneric = new boolean[StarshipLines.POOLS][];
    private int beatNext;
    private double lastReactAt = -100;
    private double nextFillAt;

    /* ---- callouts: outlined, placed clear of each other and of every panel, FLY_LIVE at most ---- */
    private static final int FLY = 12;
    /** On screen at once; a new one drops the oldest. */
    private static final int FLY_LIVE = 5;
    private static final float FLY_LIFE = 1.5f;
    /** Climb, dp per second. */
    private static final float FLY_RISE = 38f;
    private final float[] flyX = new float[FLY];
    private final float[] flyY = new float[FLY];
    private final float[] flyT = new float[FLY];
    private final float[] flyZ = new float[FLY];
    /** Settled half width, height above and below the baseline (with the outline and a margin). */
    private final float[] flyHW = new float[FLY];
    private final float[] flyUp = new float[FLY];
    private final float[] flyDn = new float[FLY];
    private final int[] flyC = new int[FLY];
    private final int[] flyF = new int[FLY];
    private final String[] flyS = new String[FLY];
    /** A score riding under a word ("+25" under SCRAPPED!), so a kill takes one place, not two. */
    private final String[] flySub = new String[FLY];
    /** Panels a callout must keep clear of for its whole climb: l, t, r, b. */
    private final float[] zone = new float[4 * 6];
    private int zoneN;
    private int frameNo;
    private static final String[] PLUS = new String[101];

    private final char[] chars = new char[32];

    /* ---- the drive: catch and fire from the paddle, as DUNGEON swings ---- */
    /** Inside a drive found in {@link #strokePhase()}: from a rise off its low point to a fall off its peak. */
    private boolean driving;
    private float trough;
    private float drivePeak;
    /** The phase this drive fires at: half way up from where it started. */
    private float fireAtPh = 0.5f;
    private boolean fireArmed;
    private double lastFireAt = -100;
    private double lastPhaseFireAt = -100;
    private double fireRateMean;
    private int fireCount;
    /** The rower's session-average stroke power over typical, for scaling the live estimate. */
    private float sessionK = 1f;
    /** Measured strokes' power over typical, mostly the last one (0.65 to the newest): a shot's level. */
    private float heightK = 1f;
    /**
     * This shot's paddle speed at mid-drive against the last shots' ({@link #kRate}), cubed: how much
     * harder or easier this pull is than the strokes {@link #heightK} measured. 0 when the meter cannot say.
     */
    private float lastKr;
    /** Paddle speed at mid-drive, mostly the last shot's (weight 0.65 to the newest, as heightK). */
    private double kRate;
    /** The last shot's power over typical. */
    float lastFireK = 1f;
    private double lastActionSayAt = -100;

    /* ---- action: explosions, debris and shock rings drawn over the scene ---- */
    private static final int DEBRIS = 48;
    private final float[] dbX = new float[DEBRIS];
    private final float[] dbY = new float[DEBRIS];
    private final float[] dbVx = new float[DEBRIS];
    private final float[] dbVy = new float[DEBRIS];
    private final float[] dbRot = new float[DEBRIS];
    private final float[] dbVr = new float[DEBRIS];
    private final float[] dbS = new float[DEBRIS];
    private final float[] dbT = new float[DEBRIS];
    private final float[] dbLife = new float[DEBRIS];
    private final int[] dbC = new int[DEBRIS];
    private int dbNext;
    private static final int RINGS = 10;
    private final float[] rgX = new float[RINGS];
    private final float[] rgY = new float[RINGS];
    private final float[] rgR = new float[RINGS];
    private final float[] rgT = new float[RINGS];
    private final float[] rgLen = new float[RINGS];
    private final float[] rgSq = new float[RINGS];
    private final int[] rgC = new int[RINGS];
    private int rgNext;
    private static final int FLASHES = 10;
    private final float[] flX = new float[FLASHES];
    private final float[] flY = new float[FLASHES];
    private final float[] flR = new float[FLASHES];
    private final float[] flT = new float[FLASHES];
    private final float[] flLen = new float[FLASHES];
    private final int[] flC = new int[FLASHES];
    private int flNext;
    private final Paint actionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /* ---- testing ---- */
    private boolean debugPending;
    private int debugChapter;
    private float debugProgress;

    StarshipGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        bmpPaint.setFilterBitmap(true);
        for (int p = 0; p < StarshipLines.POOLS; p++) {
            usedGeneric[p] = new boolean[StarshipLines.GENERIC[p].length];
        }
    }

    /* ================================================================ public hooks ===== */

    /** Jumps to {@code chapter} (0-based) at {@code progress01} of the way through, for filming. */
    void debugJump(int chapter, float progress01) {
        debugChapter = Math.max(0, Math.min(CHAPTERS - 1, chapter));
        debugProgress = Math.max(0f, Math.min(0.99f, progress01));
        debugPending = true;
        if (isRunning()) {
            applyDebugJump();
        }
    }

    private void applyDebugJump() {
        debugPending = false;
        chapter = debugChapter;
        chapterSec = DURATION[chapter] * debugProgress;
        // Decisions from here on are open again, so a jump to just before one films it.
        for (int ch = chapter; ch < CHAPTERS; ch++) {
            for (int i = 0; i < 2; i++) {
                choices &= ~(3 << ((ch * 2 + i) * 2));
            }
        }
        resetChapterState();
        skipBeatsTo((float) (chapterSec / DURATION[chapter]));
        evKind = 0;
        mode = M_PLAY;
        modeAt = sessionSeconds - 30;
        sceneChapter = -1;
        if (getWidth() > 0) {
            switchScene();
        }
        say(StarshipLines.PREVIOUSLY[chapter], PR_BEAT, 0);
    }

    /** The home card's line: where the story is, or how many times it has been finished. */
    String cardLine() {
        return cardLine(bests);
    }

    static String cardLine(PersonalBests bests) {
        int runs = Math.round(bests.get(K_RUNS, 0f));
        int ch = Math.round(bests.get(K_CHAPTER, 0f));
        boolean started = bests.has(K_CHAPTER) && (ch > 0 || bests.get(K_SECONDS, 0f) > 10f);
        if (runs > 0) {
            return started ? "CLEARED x" + runs + "  CH " + (ch + 1) : "CLEARED x" + runs;
        }
        return started ? "CH " + (ch + 1) + "/" + CHAPTERS : "NEW STORY";
    }

    /* ================================================================ lifecycle ===== */

    @Override
    protected void onStart() {
        load();
        lastActive = 0;
        saveMark = 0;
        peakWatts = 0;
        lastMeterStroke = -1;
        meterPowered = false;
        judgedByCounter = false;
        powerK = 0;
        lastStrokeAt = -100;
        strokesSeen = 0;
        recentN = 0;
        stoppedSaid = false;
        waitSaid = false;
        evKind = 0;
        qSize = 0;
        cur = null;
        curAt = -100;
        hitStop = 0;
        for (int i = 0; i < FLY; i++) {
            flyT[i] = 0;
            flySub[i] = null;
        }
        clearAction();
        driving = false;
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
        lastActionSayAt = -100;
        resetChapterState();
        skipBeatsTo((float) (chapterSec / DURATION[chapter]));
        mode = M_INTRO;
        modeAt = 0;
        clanged = true;
        boolean fresh = chapter == 0 && chapterSec < 1.0;
        introKind = fresh ? (runs > 0 ? INTRO_NG : INTRO_PROLOGUE) : INTRO_RESUME;
        buildIntroCard();
        sceneChapter = -1;
        if (debugPending) {
            applyDebugJump();
        }
    }

    @Override
    protected void onStop() {
        save();
    }

    private void load() {
        chapter = Math.max(0, Math.min(CHAPTERS - 1, Math.round(bests.get(K_CHAPTER, 0f))));
        chapterSec = Math.max(0, Math.min(DURATION[chapter] - 1, bests.get(K_SECONDS, 0f)));
        runs = Math.max(0, Math.round(bests.get(K_RUNS, 0f)));
        score = Math.max(0f, bests.get(K_SCORE, 0f));
        choices = Math.round(bests.get(K_CHOICES, 0f));
        hull = Math.max(5f, Math.min(100f, bests.get(K_HULL, 100f)));
        won = Math.max(0f, bests.get(K_WON, 0f));
        tries = Math.max(0f, bests.get(K_TRIES, 0f));
    }

    private void save() {
        bests.putFloat(K_CHAPTER, chapter);
        bests.putFloat(K_SECONDS, (float) chapterSec);
        bests.putFloat(K_RUNS, runs);
        bests.putFloat(K_SCORE, score);
        bests.putFloat(K_CHOICES, choices);
        bests.putFloat(K_HULL, hull);
        bests.putFloat(K_WON, won);
        bests.putFloat(K_TRIES, tries);
    }

    private void resetChapterState() {
        int ch = chapter;
        for (int p = 0; p < StarshipLines.POOLS; p++) {
            used[p] = new boolean[StarshipLines.POOL[ch][p].length];
            java.util.Arrays.fill(usedGeneric[p], false);
        }
        chapterScoreStart = score;
        chapterWonStart = won;
        chapterTriesStart = tries;
        chapterBestW = 0;
        easyRun = 0;
        lastReactAt = sessionSeconds;
        nextFillAt = sessionSeconds + 45;
        waitSaid = false;
    }

    private void skipBeatsTo(float prog) {
        float[] at = StarshipLines.BEAT_AT[chapter];
        beatNext = 0;
        if (prog <= 0.005f) {
            return;
        }
        while (beatNext < at.length && at[beatNext] <= prog + 0.002f) {
            beatNext++;
        }
    }

    /* ================================================================ campaign accessors ===== */

    /** 0 on the first campaign, then 1, 2... - harder targets and a few new lines. */
    int ng() {
        return runs;
    }

    /** -1 not made, 0 eased off, 1 surged. */
    int choice(int ch, int i) {
        int v = (choices >> ((ch * 2 + i) * 2)) & 3;
        return v == 0 ? -1 : v - 1;
    }

    float progress() {
        return (float) Math.min(1.0, chapterSec / DURATION[chapter]);
    }

    double now() {
        return sessionSeconds;
    }

    float drive() {
        return strokePhase();
    }

    float speedK() {
        return (float) (boat.value() / Math.max(1.0, profile.typicalSpeed()));
    }

    double typicalWatts() {
        return Math.max(40.0, profile.typicalWatts());
    }

    double profileTypicalSpeed() {
        return Math.max(1.0, profile.typicalSpeed());
    }

    /** 0..1 while Wedge is speaking (the first three seconds of its line), for its eye. */
    float aiTalk() {
        if (cur == null || curWho != StarshipLines.WHO_AI) {
            return 0f;
        }
        double age = sessionSeconds - curAt;
        if (age > 3.0) {
            return 0f;
        }
        return 0.5f + 0.5f * (float) Math.abs(Math.sin(age * 13.0));
    }

    /** Who is speaking, for the first four seconds of a line; -1 otherwise. */
    int speaker() {
        if (cur == null || sessionSeconds - curAt > 4.0) {
            return -1;
        }
        return curWho;
    }

    float bandHeight() {
        return dp(40f);
    }

    boolean inPlay() {
        return mode == M_PLAY;
    }

    /* ================================================================ the rower's strokes ===== */

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        // Peaks are read here, never in onStroke (which fires ~1 s late, after power collapses).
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

    private void handleStroke(double watts) {
        double now = sessionSeconds;
        double typ = typicalWatts();
        float k = (float) (watts / typ);
        boolean wasStopped = stoppedSaid;
        lastStrokeW = watts;
        lastStrokeAt = now;
        strokesSeen++;
        powerK = strokesSeen == 1 ? k : powerK * 0.6f + k * 0.4f;
        float kc = Math.max(0.3f, Math.min(2f, k));
        heightK = strokesSeen == 1 ? kc : heightK * 0.35f + kc * 0.65f;
        sessionK = strokesSeen == 1 ? Math.max(0.5f, Math.min(1.6f, k))
                : sessionK * 0.9f + Math.max(0.3f, Math.min(2f, k)) * 0.1f;
        recentK[recentNext] = k;
        recentNext = (recentNext + 1) % recentK.length;
        recentN = Math.min(recentK.length, recentN + 1);
        easyRun = k < 0.78f ? easyRun + 1 : 0;

        if (evKind != 0) {
            evSum += watts;
            evN++;
            if (watts >= evThr) {
                evHard++;
            }
        }
        if (sceneLive()) {
            scene.onStroke(watts, k);
        }
        // No paddle pulses, so no stroke phase: the stroke itself is the shot. Not while a pull can be
        // seen: since 3.37 a stroke is heard before its own shot, and the first after a rest fired twice.
        if (!pulling() && now - lastPhaseFireAt > 8 && now - lastFireAt > 1.2) {
            fire(Math.max(0.4f, Math.min(2f, k)));
        }
        if (wasStopped) {
            stoppedSaid = false;
            sayPool(StarshipLines.RESUME, PR_REACT, 0);
            lastReactAt = now;
        } else {
            react(watts, k, now);
        }
        if (watts > chapterBestW) {
            chapterBestW = watts;
        }
    }

    /** Wedge reacts to the rower's real numbers - not every stroke, and never over a challenge. */
    private void react(double watts, float k, double now) {
        if (mode != M_PLAY || evKind != 0 || now - lastReactAt < 22 || strokesSeen < 4) {
            return;
        }
        if (rnd.nextFloat() > 0.55f) {
            return;
        }
        boolean said = false;
        if (k >= 1.32f && watts > chapterBestW && chapterBestW > 0) {
            said = sayPool(StarshipLines.BIG, PR_REACT, (int) Math.round(watts));
        } else if (k >= 1.12f) {
            said = sayPool(StarshipLines.POWER_UP, PR_REACT, Math.round((k - 1f) * 100f));
        } else if (easyRun >= 3) {
            said = sayPool(StarshipLines.EASY, PR_REACT, 0);
        } else if (steady()) {
            said = sayPool(StarshipLines.STEADY, PR_REACT, 0);
        } else if (status != null && status.strokeRateAverage >= profile.typicalRate() + 4) {
            said = sayPool(StarshipLines.RATE_HIGH, PR_REACT, status.strokeRateAverage);
        }
        if (said) {
            lastReactAt = now;
        }
    }

    /** The last six strokes all within 7% of their mean. */
    boolean steady() {
        if (recentN < 6) {
            return false;
        }
        float sum = 0;
        for (int i = 0; i < 6; i++) {
            sum += recentK[(recentNext - 1 - i + recentK.length) % recentK.length];
        }
        float mean = sum / 6f;
        if (mean < 0.5f) {
            return false;
        }
        for (int i = 0; i < 6; i++) {
            float v = recentK[(recentNext - 1 - i + recentK.length) % recentK.length];
            if (Math.abs(v - mean) > mean * 0.07f) {
                return false;
            }
        }
        return true;
    }

    /* ================================================================ score and damage ===== */

    void addScore(int points, float x, float y) {
        score += points;
        if (points > 0 && x >= 0) {
            fly(plus(points), x, y, 0xFFFFD27A);
        }
    }

    void damage(float pct) {
        hull = Math.max(5f, hull - pct);
    }

    void fly(String text, float x, float y, int colour) {
        pop(text, x, y, colour, 26f);
    }

    /**
     * A word that pops at (x, y) and climbs: BOOM, NEAR MISS, +30. {@code sizeDp} before the text curve.
     *
     * <p>Round 2 (the filmstrips): callouts piled on top of each other in ch1, slid under the
     * narration panel, and in ch5/ch6 dark red or violet words vanished into the scene. Now every
     * callout is drawn bright with a thick dark outline, a score that lands with a word in the same
     * frame rides under that word, and {@link #place} moves each new one to the nearest spot clear of
     * the live callouts and of every panel (narration, the scene HUD, the challenge and decision
     * panels) for its whole climb. At most {@link #FLY_LIVE} are on screen; a new one drops the oldest.
     */
    void pop(String text, float x, float y, int colour, float sizeDp) {
        if (text == null || getWidth() <= 0) {
            return;
        }
        boolean isScore = isScore(text);
        float nearX = dp(170f);
        float nearY = dp(130f);
        // A score and a word that land together become one callout.
        for (int i = 0; i < FLY; i++) {
            if (flyT[i] <= 0 || flyF[i] != frameNo || Math.abs(flyX[i] - x) > nearX
                    || Math.abs(flyY[i] - y) > nearY) {
                continue;
            }
            if (isScore && flySub[i] == null && !isScore(flyS[i])) {
                flySub[i] = text;
                measureFly(i);
                place(i, flyX[i], flyY[i]);
                return;
            }
            if (!isScore && isScore(flyS[i]) && flySub[i] == null) {
                flySub[i] = flyS[i];
                flyS[i] = text;
                flyC[i] = bright(colour);
                flyZ[i] = Math.max(24f, sizeDp);
                measureFly(i);
                place(i, x, y);
                return;
            }
        }
        // The same word again close by, while the first is fresh: pop that one again instead.
        for (int i = 0; i < FLY; i++) {
            if (flyT[i] > FLY_LIFE - 0.6f && text.equals(flyS[i]) && Math.abs(flyX[i] - x) < nearX * 1.5f
                    && Math.abs(flyY[i] - y) < nearY * 1.5f) {
                flyT[i] = FLY_LIFE;
                place(i, flyX[i], flyY[i]);
                return;
            }
        }
        int live = 0;
        int slot = -1;
        for (int i = 0; i < FLY; i++) {
            if (flyT[i] > 0) {
                live++;
            } else if (slot < 0) {
                slot = i;
            }
        }
        while (live >= FLY_LIVE || slot < 0) {
            int oldest = -1;
            for (int i = 0; i < FLY; i++) {
                if (flyT[i] > 0 && (oldest < 0 || flyT[i] < flyT[oldest])) {
                    oldest = i;
                }
            }
            if (oldest < 0) {
                break;
            }
            flyT[oldest] = 0;
            live--;
            if (slot < 0) {
                slot = oldest;
            }
        }
        if (slot < 0) {
            return;
        }
        flyS[slot] = text;
        flySub[slot] = null;
        flyC[slot] = bright(colour);
        flyZ[slot] = Math.max(24f, sizeDp);
        flyT[slot] = FLY_LIFE;
        flyF[slot] = frameNo;
        measureFly(slot);
        place(slot, x, y);
    }

    private static boolean isScore(String s) {
        return s != null && s.length() > 1 && s.charAt(0) == '+';
    }

    /** Dark callout colours lifted toward white until they read on any scene; bright ones untouched. */
    static int bright(int c) {
        int r = (c >> 16) & 255;
        int gr = (c >> 8) & 255;
        int b = c & 255;
        float lum = 0.299f * r + 0.587f * gr + 0.114f * b;
        float want = 150f;
        if (lum < want) {
            float t = (want - lum) / (255f - lum);
            r += (int) ((255 - r) * t);
            gr += (int) ((255 - gr) * t);
            b += (int) ((255 - b) * t);
        }
        return 0xFF000000 | (r << 16) | (gr << 8) | b;
    }

    private void measureFly(int i) {
        float ts = dp(textDp(flyZ[i]));
        textPaint.setTextSize(ts);
        float tw = textPaint.measureText(flyS[i]);
        float dn = ts * 0.12f;
        if (flySub[i] != null) {
            float ss = ts * 0.62f;
            textPaint.setTextSize(ss);
            tw = Math.max(tw, textPaint.measureText(flySub[i]));
            dn = ss * 1.2f;
        }
        float edge = ts * 0.11f + dp(5f);
        flyHW[i] = tw / 2f + edge;
        flyUp[i] = ts * 0.76f + edge;
        flyDn[i] = dn + edge;
    }

    /** Moves callout {@code i} to the nearest spot to (rx, ry) clear of the live callouts and the panels. */
    private void place(int i, float rx, float ry) {
        int w = getWidth();
        int h = getHeight();
        float hw = flyHW[i];
        float up = flyUp[i];
        float dn = flyDn[i];
        float rise = dp(FLY_RISE) * Math.max(0f, flyT[i]);
        float minX = hw + dp(8f);
        float maxX = Math.max(minX, w - hw - dp(8f));
        float minY = bandHeight() + dp(6f) + up + rise;
        float maxY = Math.max(minY, h - dp(8f) - dn);
        rx = Math.max(minX, Math.min(maxX, rx));
        ry = Math.max(minY, Math.min(maxY, ry));
        buildZones(w);
        float bestX = rx;
        float bestY = ry;
        float bestD = Float.MAX_VALUE;
        for (int k = 0; k < 3; k++) {
            float cx = k == 0 ? rx : k == 1 ? rx - 2 * hw - dp(16f) : rx + 2 * hw + dp(16f);
            if (cx < minX || cx > maxX) {
                continue;
            }
            for (int dir = 1; dir >= -1; dir -= 2) {
                float cy = settle(i, cx, ry, dir, hw, up, dn, rise, minY, maxY);
                if (cy == cy) {
                    float d = Math.abs(cy - ry) + Math.abs(cx - rx) * 0.7f;
                    if (d < bestD) {
                        bestD = d;
                        bestX = cx;
                        bestY = cy;
                    }
                }
            }
            if (bestD < dp(90f)) {
                break;
            }
        }
        if (bestD == Float.MAX_VALUE) {
            // Nowhere clear: the callouts in the way give up their place.
            for (int j = 0; j < FLY; j++) {
                if (j != i && flyT[j] > 0 && rx + hw > flyX[j] - flyHW[j] && rx - hw < flyX[j] + flyHW[j]
                        && ry + dn > flyY[j] - flyUp[j] && ry - up < flyY[j] + flyDn[j]) {
                    flyT[j] = 0;
                }
            }
        }
        flyX[i] = bestX;
        flyY[i] = bestY;
    }

    /** Pushes a callout up or down ({@code dir}) until it is clear; NaN if it runs off the play area. */
    private float settle(int self, float cx, float cy, int dir, float hw, float up, float dn, float rise,
                         float minY, float maxY) {
        float gap = dp(4f);
        float l = cx - hw;
        float r = cx + hw;
        for (int iter = 0; iter < 14; iter++) {
            if (cy < minY - 0.5f || cy > maxY + 0.5f) {
                return Float.NaN;
            }
            boolean moved = false;
            for (int z = 0; z < zoneN; z++) {
                int o = z * 4;
                if (r <= zone[o] || l >= zone[o + 2]) {
                    continue;
                }
                // The whole climb, from here up to where it fades, keeps clear of a panel.
                if (cy + dn <= zone[o + 1] || cy - up - rise >= zone[o + 3]) {
                    continue;
                }
                cy = dir > 0 ? zone[o + 3] + gap + up + rise : zone[o + 1] - gap - dn;
                moved = true;
            }
            for (int j = 0; j < FLY; j++) {
                if (j == self || flyT[j] <= 0) {
                    continue;
                }
                if (r <= flyX[j] - flyHW[j] || l >= flyX[j] + flyHW[j]) {
                    continue;
                }
                float jt = flyY[j] - flyUp[j];
                float jb = flyY[j] + flyDn[j];
                // Every callout climbs at the same speed, so clear now is clear for good.
                if (cy + dn <= jt || cy - up >= jb) {
                    continue;
                }
                cy = dir > 0 ? jb + gap + up : jt - gap - dn;
                moved = true;
            }
            if (!moved) {
                return cy;
            }
        }
        return Float.NaN;
    }

    private void addZone(float l, float t, float r, float b) {
        if (zoneN * 4 + 4 > zone.length) {
            return;
        }
        int o = zoneN * 4;
        zone[o] = l;
        zone[o + 1] = t;
        zone[o + 2] = r;
        zone[o + 3] = b;
        zoneN++;
    }

    private void buildZones(int w) {
        zoneN = 0;
        float band = bandHeight();
        // Narration, top left: always kept clear, since a line can arrive while a callout climbs.
        float nw = dp(620f);
        if (cur != null) {
            nw = Math.max(nw, dp(10f) + dp(96f) + dp(16f) + curW + dp(22f));
        }
        addZone(0, band, dp(14f) + nw + dp(10f), band + dp(10f) + dp(116f) + dp(8f));
        if (scene == null || mode != M_PLAY) {
            return;
        }
        float hb = scene.hudBottom();
        addZone(scene.hudLeft() - dp(10f), band, w, hb + dp(8f));
        boolean result = sessionSeconds - resultAt < 2.0 && resultText != null;
        if (evKind == 1 || (result && resultKind != 2)) {
            addZone(w - dp(14f) - dp(520f) - dp(10f), hb, w, hb + dp(8f) + dp(104f) + dp(10f));
        }
        if (evKind == 2) {
            float pw = Math.min(w - dp(40f), dp(1000f));
            addZone((w - pw) / 2f - dp(8f), band + dp(150f) - dp(8f), (w + pw) / 2f + dp(8f), band + dp(394f));
        }
        if (result && resultKind == 2) {
            addZone(w / 2f - dp(340f), band + dp(185f), w / 2f + dp(340f), band + dp(275f));
        }
    }

    static String plus(int v) {
        if (v >= 0 && v <= 1000 && v % 10 == 0) {
            int i = v / 10;
            if (PLUS[i] == null) {
                PLUS[i] = "+" + v;
            }
            return PLUS[i];
        }
        return "+" + v;
    }

    /* ================================================================ the drive ===== */

    private boolean sceneLive() {
        return mode == M_PLAY && scene != null && sceneChapter == chapter;
    }

    /**
     * The catch and the shot, from the paddle's real acceleration ({@link #strokePhase()}), the way
     * DUNGEON swings: the catch is the phase rising off its low point and the shot fires half way up
     * from there, so the gun goes off while the rower is pulling, not a second later.
     *
     * <p>This used to re-arm only when the phase fell below 0.25. At 31 spm the recovery is too short
     * for it to get reliably back down there: the demo surge's catches landed at phase 0.23-0.31, so it
     * fired by luck - 5 shots in 6 strokes on the emulator, 2 in 6 in simulation - and it also dropped a
     * stroke while rowing back up after a stop. FIRE BRIGADE found it; this is its fix (14 of 14).
     */
    private void stepDrive() {
        float ph = strokePhase();
        if (!driving) {
            // Recovery: follow the phase down. A rise off the lowest point is the next drive, wherever
            // that low point was.
            if (ph < trough) {
                trough = ph;
            }
            if (ph > trough + 0.05f) {
                driving = true;
                drivePeak = ph;
                fireAtPh = Math.min(0.95f, trough + 0.47f);
                fireArmed = true;
                if (sceneLive()) {
                    scene.onCatch();
                }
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
            // A fall off the peak ends it; one quiet 100 ms bin mid-drive (0.06) does not.
            if (ph < drivePeak - 0.09f) {
                driving = false;
                fireArmed = false;
                trough = ph;
            }
        }
    }

    /**
     * The shot's power over typical. For the first strokes the live estimate ({@link #liveK()}); after
     * that the measured strokes set the level ({@link #heightK}, mostly the last one) and the paddle's
     * speed at mid-drive only says whether this pull is harder or easier than those. The live estimate
     * alone leans on the session average and lags a change: on the emulator's demo surge (1.7x) it read
     * a median 1.57 against this one's 1.73, and the first easy strokes after it (0.65x) at 0.99 and
     * 1.37 - a double bolt for an easy stroke - where this reads 0.64. Steady strokes read the same
     * (median 1.00 against 1.04).
     */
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

    /**
     * This stroke's power over typical, while it is still being pulled. A stroke's measured watts only
     * arrive at the NEXT catch, so the shot would show the previous stroke. Instead: the paddle's speed
     * at mid-drive against its own running mean, cubed (drag power goes as speed cubed), scaled by the
     * rower's session level - blended with the measured strokes so a noisy reading cannot run away.
     * Also keeps {@link #kRate} and {@link #lastKr} for {@link #shotK()}.
     */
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
            android.util.Log.d("WAKE-SHOT", "shot t " + Math.round(sessionSeconds * 10) / 10.0 + " k "
                    + Math.round(k * 100) / 100.0 + " trough " + Math.round(trough * 100) / 100.0
                    + " strokes " + strokesSeen + (sceneLive() ? "" : " (no scene)"));
        }
        lastFireAt = sessionSeconds;
        lastFireK = k;
        if (sceneLive()) {
            scene.onFire(k);
        }
    }

    /** Seconds since the last shot, for a muzzle flash. */
    double sinceFire() {
        return sessionSeconds - lastFireAt;
    }

    /**
     * A reaction to the action (a kill, a gunship down) - at most every {@code gap} seconds, and never
     * over a line that is still being read or one waiting its turn.
     */
    boolean sayAction(int pool, double gap) {
        double now = sessionSeconds;
        if (mode != M_PLAY || now - lastActionSayAt < gap || qSize > 0 || (cur != null && now - curAt < MIN_SHOW)) {
            return false;
        }
        if (sayPool(pool, PR_REACT, 0)) {
            lastActionSayAt = now;
            lastReactAt = now;
            return true;
        }
        return false;
    }

    /* ================================================================ explosions ===== */

    /**
     * An explosion at (x, y), {@code size} its radius in pixels: a white flash, a shock ring, fire and
     * smoke from the particle pool, tumbling chunks of {@code chunkColour}, and a shake that scales
     * with it. Everything is pooled; nothing is allocated.
     */
    void boom(float x, float y, float size, int chunkColour) {
        flash(x, y, size * 1.8f, 0.32f, 0xFFFFE6B0);
        ring(x, y, size * 2.4f, 0.45f, 1f, 0xFFFFD8A0);
        int n = (int) Math.max(8, Math.min(22, size / 5f));
        for (int i = 0; i < n; i++) {
            double a = rnd.nextFloat() * Math.PI * 2;
            float s = size * (2.5f + rnd.nextFloat() * 5f);
            int col = i % 3 == 0 ? 0xFFFFF2C0 : i % 3 == 1 ? 0xFFFFA040 : 0xFFE0501C;
            fx.spawn(x, y, (float) Math.cos(a) * s, (float) Math.sin(a) * s - size * 1.2f,
                    0.3f + rnd.nextFloat() * 0.45f, size * (0.07f + rnd.nextFloat() * 0.07f), col, false);
        }
        for (int i = 0; i < 3; i++) {
            fx.spawn(x + (rnd.nextFloat() - 0.5f) * size, y + (rnd.nextFloat() - 0.5f) * size * 0.5f,
                    (rnd.nextFloat() - 0.5f) * size, -size * (0.6f + rnd.nextFloat()), 1.0f + rnd.nextFloat() * 0.5f,
                    size * (0.22f + rnd.nextFloat() * 0.12f), 0x70302828, false);
        }
        int chunks = (int) Math.max(3, Math.min(8, size / 16f));
        for (int i = 0; i < chunks; i++) {
            debris(x, y, (rnd.nextFloat() - 0.5f) * size * 10f, -size * (2.5f + rnd.nextFloat() * 5f),
                    size * (0.07f + rnd.nextFloat() * 0.08f), chunkColour);
        }
        shake.kick(Math.min(dp(22f), size * 0.09f));
    }

    /** A blast in the dirt: a flat shock ring, a column of earth thrown up and falling back. */
    void groundBoom(float x, float y, float size) {
        flash(x, y - size * 0.4f, size * 1.6f, 0.3f, 0xFFFFC880);
        ring(x, y, size * 3f, 0.5f, 0.28f, 0xFFFFD8A0);
        for (int i = 0; i < 14; i++) {
            boolean fire = i % 4 == 0;
            fx.spawn(x + (rnd.nextFloat() - 0.5f) * size * 0.6f, y, (rnd.nextFloat() - 0.5f) * size * 5f,
                    -size * (4f + rnd.nextFloat() * 6f), 0.6f + rnd.nextFloat() * 0.5f,
                    size * (fire ? 0.08f : 0.06f + rnd.nextFloat() * 0.08f), fire ? 0xFFFFA040 : 0xE05A3A24, true);
        }
        for (int i = 0; i < 3; i++) {
            fx.spawn(x + (rnd.nextFloat() - 0.5f) * size * 0.8f, y - size * 0.3f, (rnd.nextFloat() - 0.5f) * size * 0.6f,
                    -size * (0.8f + rnd.nextFloat()), 1.4f, size * (0.3f + rnd.nextFloat() * 0.15f), 0x60281C18, false);
        }
        for (int i = 0; i < 4; i++) {
            debris(x, y, (rnd.nextFloat() - 0.5f) * size * 8f, -size * (5f + rnd.nextFloat() * 5f),
                    size * (0.06f + rnd.nextFloat() * 0.06f), 0xFF2A1A12);
        }
        shake.kick(Math.min(dp(20f), size * 0.08f));
    }

    /** A spray of sparks: a hit that did not kill, a bolt off a shield. */
    void sparks(float x, float y, int n, float speed, int colour) {
        for (int i = 0; i < n; i++) {
            double a = rnd.nextFloat() * Math.PI * 2;
            float s = speed * (0.4f + rnd.nextFloat() * 0.6f);
            fx.spawn(x, y, (float) Math.cos(a) * s, (float) Math.sin(a) * s - speed * 0.3f, 0.35f + rnd.nextFloat() * 0.3f,
                    dp(2.5f), colour, true);
        }
    }

    void flash(float x, float y, float r, float len, int colour) {
        int i = flNext;
        flNext = (flNext + 1) % FLASHES;
        flX[i] = x;
        flY[i] = y;
        flR[i] = r;
        flT[i] = len;
        flLen[i] = len;
        flC[i] = colour;
    }

    /** An expanding shock ring; {@code squash} flattens it (0.3 for one lying on the ground). */
    void ring(float x, float y, float r, float len, float squash, int colour) {
        int i = rgNext;
        rgNext = (rgNext + 1) % RINGS;
        rgX[i] = x;
        rgY[i] = y;
        rgR[i] = r;
        rgT[i] = len;
        rgLen[i] = len;
        rgSq[i] = squash;
        rgC[i] = colour;
    }

    /** One tumbling chunk with gravity. */
    void debris(float x, float y, float vx, float vy, float size, int colour) {
        int i = dbNext;
        dbNext = (dbNext + 1) % DEBRIS;
        dbX[i] = x;
        dbY[i] = y;
        dbVx[i] = vx;
        dbVy[i] = vy;
        dbRot[i] = rnd.nextFloat() * 360f;
        dbVr[i] = (rnd.nextFloat() - 0.5f) * 1400f;
        dbS[i] = Math.max(dp(3f), size);
        float life = 1.0f + rnd.nextFloat() * 0.6f;
        dbT[i] = life;
        dbLife[i] = life;
        dbC[i] = colour;
    }

    private void clearAction() {
        for (int i = 0; i < DEBRIS; i++) {
            dbT[i] = 0;
        }
        for (int i = 0; i < RINGS; i++) {
            rgT[i] = 0;
        }
        for (int i = 0; i < FLASHES; i++) {
            flT[i] = 0;
        }
    }

    private void stepAction(float dt) {
        float grav = dp(1500f);
        for (int i = 0; i < DEBRIS; i++) {
            if (dbT[i] <= 0) {
                continue;
            }
            dbT[i] -= dt;
            dbX[i] += dbVx[i] * dt;
            dbY[i] += dbVy[i] * dt;
            dbVy[i] += grav * dt;
            dbVx[i] *= 1f - Math.min(1f, dt * 0.8f);
            dbRot[i] += dbVr[i] * dt;
        }
        for (int i = 0; i < RINGS; i++) {
            rgT[i] -= dt;
        }
        for (int i = 0; i < FLASHES; i++) {
            flT[i] -= dt;
        }
    }

    private void drawAction(Canvas c) {
        for (int i = 0; i < FLASHES; i++) {
            if (flT[i] <= 0) {
                continue;
            }
            float f = 1f - flT[i] / flLen[i];
            float a = (1f - f) * (1f - f);
            Fx.glow(c, flX[i], flY[i], flR[i] * (0.7f + 0.5f * f), ((int) (235 * a) << 24) | (flC[i] & 0xFFFFFF));
            Fx.glow(c, flX[i], flY[i], flR[i] * 0.35f, ((int) (255 * a) << 24) | 0xFFFFFF);
        }
        Paint p = actionPaint;
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < RINGS; i++) {
            if (rgT[i] <= 0) {
                continue;
            }
            float f = 1f - rgT[i] / rgLen[i];
            float e = 1f - (1f - f) * (1f - f);
            float r = rgR[i] * (0.15f + 0.85f * e);
            p.setColor(((int) (220 * (1f - f)) << 24) | (rgC[i] & 0xFFFFFF));
            p.setStrokeWidth(dp(2f) + dp(10f) * (1f - f));
            rect.set(rgX[i] - r, rgY[i] - r * rgSq[i], rgX[i] + r, rgY[i] + r * rgSq[i]);
            c.drawOval(rect, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void drawDebris(Canvas c) {
        Paint p = actionPaint;
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < DEBRIS; i++) {
            if (dbT[i] <= 0) {
                continue;
            }
            float f = dbT[i] / dbLife[i];
            int a = f < 0.3f ? (int) (255 * f / 0.3f) : 255;
            float s = dbS[i];
            c.save();
            c.rotate(dbRot[i], dbX[i], dbY[i]);
            p.setColor((a << 24) | (dbC[i] & 0xFFFFFF));
            c.drawRect(dbX[i] - s, dbY[i] - s * 0.55f, dbX[i] + s, dbY[i] + s * 0.55f, p);
            if (f > 0.7f) {
                // Still glowing from the blast.
                p.setColor(((int) (255 * (f - 0.7f) / 0.3f) << 24) | 0xFFA040);
                c.drawRect(dbX[i] - s * 0.5f, dbY[i] - s * 0.25f, dbX[i] + s * 0.5f, dbY[i] + s * 0.25f, p);
            }
            c.restore();
        }
    }

    /* ================================================================ challenges ===== */

    /**
     * Starts a timed challenge: hold average stroke power at {@code frac} of the way up the rower's
     * own range (EV_AVG), land {@code need} hard strokes (EV_COUNT), or a scene-measured test
     * (EV_CUSTOM). Returns false if one is already running.
     */
    boolean startEvent(int id, String label, float seconds, float frac, int evMode, int need,
                       int warnPool, int okPool, int failPool) {
        if (evKind != 0 || mode != M_PLAY) {
            return false;
        }
        evKind = 1;
        evId = id;
        this.evMode = evMode;
        evAt = sessionSeconds;
        evLen = seconds;
        evThr = profile.wattsAt(Math.min(0.95f, frac + 0.05f * Math.min(2, runs)));
        evNeed = need;
        evSum = 0;
        evN = 0;
        evHard = 0;
        evShown = Math.min(1.5f, powerK * (float) (typicalWatts() / evThr));
        evOkPool = okPool;
        evFailPool = failPool;
        evLabel = label;
        say(warnPool, PR_EVENT);
        return true;
    }

    boolean eventActive() {
        return evKind == 1;
    }

    boolean decisionActive() {
        return evKind == 2;
    }

    int eventId() {
        return evKind == 1 ? evId : -1;
    }

    /** Smoothed live reading of the running challenge: 1 or more is making it. */
    float eventLive() {
        return evShown;
    }

    float eventLeft() {
        return (float) Math.max(0, evLen - (sessionSeconds - evAt));
    }

    float eventFrac() {
        return evLen <= 0 ? 0f : (float) Math.min(1.0, (sessionSeconds - evAt) / evLen);
    }

    private float liveRatio() {
        if (evMode == EV_COUNT) {
            return evNeed <= 0 ? 1f : evHard / (float) evNeed;
        }
        if (evMode == EV_CUSTOM && scene != null) {
            return scene.customLive(evId);
        }
        double est;
        if (evN > 0) {
            est = evSum / evN;
        } else {
            est = powerK * typicalWatts();
        }
        // Stopping counts against you even before the next stroke would.
        if (sessionSeconds - lastStrokeAt > 4) {
            est *= 0.5;
        }
        return (float) (est / evThr);
    }

    private void startDecision(int i) {
        evKind = 2;
        decIndex = i;
        evMode = EV_AVG;
        evAt = sessionSeconds;
        evLen = 15;
        evThr = profile.wattsAt(Math.min(0.95f, 0.72f + 0.05f * Math.min(2, runs)));
        evSum = 0;
        evN = 0;
        evHard = 0;
        evShown = Math.min(1.5f, powerK * (float) (typicalWatts() / evThr));
        StarshipLines.Line[] setups = StarshipLines.DEC_SETUP[chapter];
        say(setups[Math.min(i, setups.length - 1)], PR_DECISION, 0);
    }

    private void stepEvent(float dt) {
        if (evKind == 0) {
            return;
        }
        float live = liveRatio();
        evShown += (Math.min(1.5f, live) - evShown) * Math.min(1f, dt * 3f);
        double t = sessionSeconds - evAt;
        boolean done = t >= evLen || (evMode == EV_COUNT && evHard >= evNeed);
        if (!done) {
            return;
        }
        double expected = evLen * profile.typicalRate() / 60.0;
        boolean enoughStrokes = evN >= Math.max(1.0, expected * 0.45);
        if (evKind == 2) {
            boolean bold = enoughStrokes && evSum / evN >= evThr;
            int i = decIndex;
            choices = (choices & ~(3 << ((chapter * 2 + i) * 2))) | ((bold ? 2 : 1) << ((chapter * 2 + i) * 2));
            evKind = 0;
            addScore(bold ? 150 : 60, getWidth() * 0.5f, getHeight() * 0.42f);
            StarshipLines.Line[][] outs = bold ? StarshipLines.DEC_BOLD_OUT[chapter] : StarshipLines.DEC_SAFE_OUT[chapter];
            StarshipLines.Line[] set = outs[Math.min(i, outs.length - 1)];
            say(set[rnd.nextInt(set.length)], PR_DECISION, 0);
            resultKind = 2;
            lastOk = bold;
            resultAt = sessionSeconds;
            String[] labels = bold ? StarshipLines.DEC_BOLD[chapter] : StarshipLines.DEC_SAFE[chapter];
            resultText = labels[Math.min(i, labels.length - 1)];
            if (scene != null) {
                scene.onDecision(i, bold);
            }
            save();
            return;
        }
        boolean ok;
        if (evMode == EV_COUNT) {
            ok = evHard >= evNeed;
        } else if (evMode == EV_CUSTOM) {
            ok = scene == null || scene.customOk(evId);
        } else {
            ok = enoughStrokes && evSum / evN >= evThr;
        }
        evKind = 0;
        tries++;
        if (ok) {
            won++;
        }
        resultKind = 1;
        lastOk = ok;
        resultAt = sessionSeconds;
        resultText = ok ? "MADE IT" : "TOOK A HIT";
        say(ok ? evOkPool : evFailPool, PR_EVENT);
        if (scene != null) {
            scene.onEvent(evId, ok);
        }
    }

    /* ================================================================ narration ===== */

    void say(int pool, int prio) {
        sayPool(pool, prio, 0);
    }

    /** Says an unused line from the chapter's pool, or the shared one when it has run dry. */
    boolean sayPool(int pool, int prio, int n) {
        StarshipLines.Line[] lines = StarshipLines.POOL[chapter][pool];
        boolean[] u = used[pool];
        int pick = pickUnused(u, lines.length);
        if (pick >= 0) {
            u[pick] = true;
            say(lines[pick], prio, n);
            return true;
        }
        lines = StarshipLines.GENERIC[pool];
        u = usedGeneric[pool];
        pick = pickUnused(u, lines.length);
        if (pick >= 0) {
            u[pick] = true;
            say(lines[pick], prio, n);
            return true;
        }
        return false;
    }

    /** Says the next line of a pool in order (the reactor's sections). */
    boolean sayNext(int pool, int prio) {
        StarshipLines.Line[] lines = StarshipLines.POOL[chapter][pool];
        boolean[] u = used[pool];
        for (int i = 0; i < lines.length; i++) {
            if (!u[i]) {
                u[i] = true;
                say(lines[i], prio, 0);
                return true;
            }
        }
        return false;
    }

    /** Marks the first {@code n} lines of a pool as said, for a chapter resumed part-way. */
    void markUsed(int pool, int n) {
        boolean[] u = used[pool];
        for (int i = 0; i < n && i < u.length; i++) {
            u[i] = true;
        }
    }

    private int pickUnused(boolean[] u, int n) {
        int free = 0;
        for (int i = 0; i < n; i++) {
            if (!u[i]) {
                free++;
            }
        }
        if (free == 0) {
            return -1;
        }
        int k = rnd.nextInt(free);
        for (int i = 0; i < n; i++) {
            if (!u[i] && k-- == 0) {
                return i;
            }
        }
        return -1;
    }

    void say(StarshipLines.Line line, int prio, int n) {
        if (line == null) {
            return;
        }
        double now = sessionSeconds;
        if (qSize == 0 && (cur == null || now - curAt >= MIN_SHOW)) {
            show(line, n);
            return;
        }
        if (qSize == QMAX) {
            // Full: drop the lowest-priority, oldest entry if the new one outranks it.
            int low = 0;
            for (int i = 1; i < qSize; i++) {
                if (qPrio[i] < qPrio[low]) {
                    low = i;
                }
            }
            if (qPrio[low] > prio) {
                return;
            }
            removeQueued(low);
        }
        qLine[qSize] = line;
        qPrio[qSize] = prio;
        qN[qSize] = n;
        qAt[qSize] = now;
        qSize++;
    }

    private void removeQueued(int i) {
        for (int j = i; j < qSize - 1; j++) {
            qLine[j] = qLine[j + 1];
            qPrio[j] = qPrio[j + 1];
            qN[j] = qN[j + 1];
            qAt[j] = qAt[j + 1];
        }
        qSize--;
        qLine[qSize] = null;
    }

    private void show(StarshipLines.Line line, int n) {
        cur = line;
        curWho = line.who;
        if (line.tokens) {
            String num = Integer.toString(n);
            curA = fill(line.a, num);
            curB = line.b == null ? null : fill(line.b, num);
        } else {
            curA = line.a;
            curB = line.b;
        }
        curAt = sessionSeconds;
        textPaint.setTextSize(dp(textDp(NARR_SIZE)));
        curW = textPaint.measureText(curA);
        if (curB != null) {
            curW = Math.max(curW, textPaint.measureText(curB));
        }
        textPaint.setTextSize(dp(textDp(13f)));
        curW = Math.max(curW, textPaint.measureText(StarshipLines.WHO_NAME[curWho]));
    }

    private static String fill(String s, String num) {
        if (s.indexOf('{') < 0) {
            return s;
        }
        return s.replace("{p}", num).replace("{w}", num).replace("{r}", num).replace("{n}", num);
    }

    private void stepNarration() {
        double now = sessionSeconds;
        if (qSize > 0 && (cur == null || now - curAt >= MIN_SHOW)) {
            // Highest priority first; stale reactions (waited 7 s) are dropped.
            int best = -1;
            for (int i = 0; i < qSize; i++) {
                if (qPrio[i] <= PR_REACT && now - qAt[i] > 5) {
                    removeQueued(i);
                    i--;
                    continue;
                }
                if (best < 0 || qPrio[i] > qPrio[best]) {
                    best = i;
                }
            }
            if (best >= 0) {
                StarshipLines.Line l = qLine[best];
                int n = qN[best];
                removeQueued(best);
                show(l, n);
            }
        }
        if (mode != M_PLAY) {
            return;
        }
        // Story beats.
        float prog = progress();
        float[] at = StarshipLines.BEAT_AT[chapter];
        while (beatNext < at.length && prog >= at[beatNext]) {
            StarshipLines.Line beat = StarshipLines.BEATS[chapter][beatNext];
            if (beatNext == 0 && runs > 0) {
                say(StarshipLines.NG_OPEN[chapter], PR_BEAT, 0);
            }
            say(beat, PR_BEAT, 0);
            beatNext++;
        }
        // Rested: say so once. Resumed: handled on the stroke.
        boolean rowedRecently = now - lastStrokeAt < 8;
        if (strokesSeen > 0 && !rowedRecently && !stoppedSaid && now - modeAt > 4) {
            stoppedSaid = true;
            sayPool(StarshipLines.STOPPED, PR_REACT + 1, 0);
        }
        if (strokesSeen == 0 && !waitSaid && now - modeAt > 7) {
            waitSaid = true;
            say(StarshipLines.WAIT[chapter], PR_REACT, 0);
        }
        // Filler when nothing has been said for a while and the rower is working.
        if (rowedRecently && evKind == 0 && now > nextFillAt && now - curAt > 25 && qSize == 0) {
            nextFillAt = now + 50 + rnd.nextFloat() * 30;
            sayPool(StarshipLines.AMBIENT, PR_FILL, 0);
        }
    }

    /* ================================================================ campaign flow ===== */

    private void advanceClock() {
        double d = activeSeconds - lastActive;
        lastActive = activeSeconds;
        if (d <= 0 || d > 1.0) {
            return;
        }
        if (mode == M_END) {
            // The new campaign's first chapter: the ending card counts as its rowing.
            chapterSec += d;
            return;
        }
        chapterSec += d;
        if (sessionSeconds - lastStrokeAt < 6) {
            // A trickle of renown for the work itself, scaled by how hard it is.
            score += (float) (d * 1.5 * Math.min(1.5, powerK));
        }
        if (chapterSec - saveMark >= 30) {
            saveMark = chapterSec;
            save();
        }
        if (mode == M_PLAY && chapterSec >= DURATION[chapter]) {
            if (chapter == CHAPTERS - 1) {
                beginEnding();
            } else {
                beginTransition();
            }
        }
    }

    private void beginTransition() {
        int done = chapter;
        int gained = Math.round(score - chapterScoreStart) + 200;
        int w = Math.round(won - chapterWonStart);
        int t = Math.round(tries - chapterTriesStart);
        score += 200;
        say(StarshipLines.RESOLVE[done], PR_DECISION + 1, 0);
        if (evKind != 0) {
            evKind = 0;
        }
        chapterSec = Math.max(0, chapterSec - DURATION[done]);
        saveMark = chapterSec;
        chapter = done + 1;
        hull = Math.min(100f, hull + 15f);
        resetChapterState();
        beatNext = 0;
        mode = M_TRANS;
        modeAt = sessionSeconds;
        clanged = false;
        cardA = "CHAPTER " + (done + 1) + " CLEARED   +" + gained + " RENOWN   "
                + (t > 0 ? w + " OF " + t + " CHALLENGES" : "");
        cardB = CARD_NUM[chapter];
        cardC = TITLES[chapter];
        cardD = StarshipLines.CARD[chapter][0];
        cardE = StarshipLines.CARD[chapter][1];
        save();
    }

    private void beginEnding() {
        score += 400;
        endScore = score;
        float ratio = tries > 0 ? won / tries : 0.6f;
        endTier = ratio >= 0.72f ? 0 : ratio >= 0.42f ? 1 : 2;
        say(StarshipLines.RESOLVE[CHAPTERS - 1], PR_DECISION + 1, 0);
        bests.recordHighest(K_BEST, endScore);
        float best = bests.get(K_BEST, endScore);
        // Callbacks to choices made on the way.
        StarshipLines.Line callback = choice(5, 1) == 1 ? StarshipLines.FLAGSHIP_CALLBACK : null;
        say(StarshipLines.END_LINE[endTier], PR_DECISION + 1, 0);
        if (callback != null) {
            say(callback, PR_DECISION, 0);
        }
        cardA = "CAMPAIGN COMPLETE";
        cardB = StarshipLines.END_TITLE[endTier];
        cardC = StarshipLines.END_TEXT[endTier][0] + "  " + StarshipLines.END_TEXT[endTier][1];
        cardD = "RENOWN " + Math.round(endScore) + "    BEST " + Math.round(best) + "    "
                + Math.round(won) + " OF " + Math.round(tries) + " CHALLENGES    HULL " + Math.round(hull) + "%";
        cardE = boldCount() + " OF 7 CHOICES SURGED    CAMPAIGNS CLEARED: " + (runs + 1);
        if (evKind != 0) {
            evKind = 0;
        }
        // The next campaign begins now; its first chapter clock runs from here.
        runs++;
        chapter = 0;
        chapterSec = 0;
        saveMark = 0;
        score = 0;
        choices = 0;
        hull = 100f;
        won = 0;
        tries = 0;
        mode = M_END;
        modeAt = sessionSeconds;
        clanged = false;
        save();
        bests.putFloat(K_RUNS, runs);
    }

    private int boldCount() {
        int n = 0;
        for (int ch = 0; ch < CHAPTERS; ch++) {
            for (int i = 0; i < 2; i++) {
                if (choice(ch, i) == 1) {
                    n++;
                }
            }
        }
        return n;
    }

    private void buildIntroCard() {
        if (introKind == INTRO_RESUME) {
            cardA = "PREVIOUSLY ON THE RUSTY OAR";
            cardB = CARD_NUM[chapter];
            cardC = TITLES[chapter];
            int left = (int) Math.max(0, DURATION[chapter] - chapterSec);
            cardD = PersonalBests.formatTime(left) + " OF ROWING LEFT IN THIS CHAPTER";
            cardE = "RENOWN " + Math.round(score) + "    HULL " + Math.round(hull) + "%"
                    + (runs > 0 ? "    NEW GAME+" + (runs > 1 ? " x" + runs : "") : "");
        } else {
            cardA = introKind == INTRO_NG ? "NEW GAME+" + (runs > 1 ? "  x" + runs : "") : "A STORY IN SIX CHAPTERS";
            cardB = StarshipLines.TITLE;
            cardC = null;
            cardD = null;
            cardE = null;
        }
    }

    /** 3.33: the cold open was 12 s of closed doors; the story is told under the action now. */
    private float introLength() {
        return introKind == INTRO_PROLOGUE ? 6.5f : introKind == INTRO_NG ? 5f : 3.2f;
    }

    /** 0 open .. 1 closed, from the mode clock. */
    private float doorClose(double t) {
        switch (mode) {
            case M_INTRO: {
                float len = introLength();
                return t < len - T_OPEN ? 1f : 1f - StarshipScene.smooth((float) (t - (len - T_OPEN)) / T_OPEN);
            }
            case M_TRANS: {
                if (t < T_RESOLVE) {
                    return 0f;
                }
                if (t < T_RESOLVE + T_CLOSE) {
                    float k = (float) (t - T_RESOLVE) / T_CLOSE;
                    return k * k;
                }
                double open = T_RESOLVE + T_CLOSE + T_CARD;
                if (t < open) {
                    return 1f;
                }
                return 1f - StarshipScene.smooth((float) (t - open) / T_OPEN);
            }
            case M_END: {
                if (t < T_RESOLVE + 0.4f) {
                    return 0f;
                }
                float k = (float) (t - T_RESOLVE - 0.4f) / T_CLOSE;
                return Math.min(1f, k * k);
            }
            default:
                return 0f;
        }
    }

    private void stepMode() {
        double t = sessionSeconds - modeAt;
        if (mode == M_INTRO) {
            if (!prologueSaid) {
                if (introKind == INTRO_PROLOGUE && t > 2.4) {
                    prologueSaid = true;
                    say(StarshipLines.PROLOGUE_A, PR_DECISION, 0);
                } else if (introKind == INTRO_NG && t > 1.5) {
                    prologueSaid = true;
                    say(StarshipLines.NG_PROLOGUE_A, PR_DECISION, 0);
                } else if (introKind == INTRO_RESUME && t > 0.4) {
                    prologueSaid = true;
                    say(StarshipLines.PREVIOUSLY[chapter], PR_BEAT + 1, 0);
                }
            }
            if (t >= introLength()) {
                mode = M_PLAY;
                modeAt = sessionSeconds;
                prologueSaid = false;
            }
        } else if (mode == M_TRANS) {
            if (t >= T_RESOLVE + T_CLOSE + T_CARD + T_OPEN) {
                mode = M_PLAY;
                modeAt = sessionSeconds;
            }
        } else if (mode == M_END) {
            if (t >= T_RESOLVE + 0.4f + T_CLOSE + T_END_CARD) {
                mode = M_INTRO;
                introKind = INTRO_NG;
                modeAt = sessionSeconds;
                prologueSaid = false;
                resetChapterState();
                beatNext = 0;
                buildIntroCard();
            }
        }
        float close = doorClose(sessionSeconds - modeAt);
        if (close >= 0.999f) {
            if (!clanged) {
                clanged = true;
                shake.kick(dp(10f));
                float w = getWidth();
                for (int i = 0; i < 14; i++) {
                    fx.spawn(w * 0.5f, getHeight() * (0.1f + 0.8f * rnd.nextFloat()),
                            (rnd.nextFloat() - 0.5f) * dp(500f), -dp(80f) - rnd.nextFloat() * dp(200f),
                            0.7f, dp(2.5f), 0xFFFFC060, true);
                }
            }
            if (sceneChapter != chapter && mode != M_END) {
                switchScene();
            }
        }
        if (sceneChapter < 0 && mode != M_END) {
            switchScene();
        }
    }

    private boolean prologueSaid;

    private void switchScene() {
        if (scene != null && sceneChapter != chapter) {
            scene.releaseAll();
        }
        if (scenes[chapter] == null) {
            scenes[chapter] = makeScene(chapter);
        }
        scene = scenes[chapter];
        sceneChapter = chapter;
        scene.ensure(getWidth(), getHeight());
        scene.boost = 0f;
        scene.enter(progress());
    }

    private StarshipScene makeScene(int ch) {
        switch (ch) {
            case 0:
                return new StarshipEscape(this);
            case 1:
                return new StarshipReactor(this);
            case 2:
                return new StarshipBelt(this);
            case 3:
                return new StarshipStealth(this);
            case 4:
                return new StarshipWormhole(this);
            default:
                return new StarshipBattle(this);
        }
    }

    private void stepDecisions() {
        if (mode != M_PLAY || evKind != 0 || scene == null || sceneChapter != chapter) {
            return;
        }
        float prog = progress();
        int n = Math.min(2, scene.decisions());
        for (int i = 0; i < n; i++) {
            if (choice(chapter, i) < 0 && prog >= scene.decisionAt(i)) {
                startDecision(i);
                return;
            }
        }
    }

    /* ================================================================ frame ===== */

    @Override
    protected void render(Canvas c, float dt) {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        if (doorBmp == null || w != sharedW || h != sharedH) {
            sharedW = w;
            sharedH = h;
            doorBmp = StarshipArt.door(w / 2 + 2, h);
            portraitBmp = StarshipArt.portraits(Math.round(dp(96f)));
            if (scene != null) {
                scene.ensure(w, h);
            }
        }
        advanceClock();
        if (sessionSeconds - lastStrokeAt > 3.5) {
            powerK *= (float) Math.exp(-dt / 3.0);
        }
        stepMode();
        stepDecisions();
        stepEvent(dt);
        stepDrive();
        stepNarration();

        double mt = sessionSeconds - modeAt;
        float close = doorClose(mt);
        float sdt = hitStop > 0 ? dt * 0.15f : dt;
        hitStop = Math.max(0f, hitStop - dt);
        if (scene != null && close < 0.999f) {
            scene.stepBoost(sdt);
            scene.step(sdt, sceneChapter == chapter ? progress() : 1f);
        }
        shake.step(dt);
        fx.step(sdt, dp(700f));
        stepAction(sdt);

        if (scene != null && close < 0.999f) {
            scene.draw(c);
            if ((mode == M_TRANS || mode == M_END) && mt < T_RESOLVE + 0.4f) {
                scene.drawResolve(c, (float) Math.min(1.0, mt / T_RESOLVE));
            }
        }
        c.save();
        c.translate(shake.dx, shake.dy);
        drawAction(c);
        fx.draw(c);
        drawDebris(c);
        c.restore();
        if (mode == M_PLAY && scene != null) {
            scene.drawHud(c);
            if (evKind == 1) {
                drawEventPanel(c, w, scene.hudBottom() + dp(8f));
            } else if (evKind == 2) {
                drawDecisionPanel(c, w, h);
            }
            drawResult(c, w, h);
        }
        drawFlying(c, dt);
        if (close > 0.001f) {
            drawDoors(c, w, h, close);
            if (close >= 0.999f) {
                drawCard(c, w, h, mt);
            }
        }
        drawBand(c, w);
        drawNarration(c);
    }

    /* ================================================================ HUD ===== */

    private static final float NARR_SIZE = 21f;

    private void drawBand(Canvas c, int w) {
        float bh = bandHeight();
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF00A0E15);
        c.drawRect(0, 0, w, bh, paint);
        float pad = dp(14f);
        bold(c, HEADER[chapter], pad, bh * 0.66f, 15f, 0xFFFFD27A, Paint.Align.LEFT);
        // Right side: time left, renown and hull.
        int left = (int) Math.max(0, Math.ceil(DURATION[chapter] - chapterSec));
        int n = 0;
        n = putTime(chars, n, left);
        n = putString(chars, n, " LEFT");
        drawChars(c, n, w - pad, bh * 0.66f, 15f, 0xFFE6EDF7, Paint.Align.RIGHT, true);
        textPaint.setTextSize(dp(textDp(15f)));
        float tw = textPaint.measureText(chars, 0, n);
        n = putString(chars, 0, "RENOWN ");
        n = putInt(chars, n, Math.round(score));
        n = putString(chars, n, "    HULL ");
        n = putInt(chars, n, Math.round(hull));
        n = putString(chars, n, "%");
        drawChars(c, n, w - pad - tw - dp(30f), bh * 0.66f, 14f, hull < 40 ? 0xFFF0655D : 0xFF8D9BB0,
                Paint.Align.RIGHT, false);
        // The campaign: six segments sized by chapter length, the current one filling.
        float total = 0;
        for (float d : DURATION) {
            total += d;
        }
        float x = 0;
        float gap = dp(4f);
        float y0 = bh - dp(5f);
        for (int i = 0; i < CHAPTERS; i++) {
            float sw = w * DURATION[i] / total;
            paint.setColor(0xFF1E2633);
            c.drawRect(x, y0, x + sw - gap, bh, paint);
            float f = i < chapter ? 1f : i == chapter ? progress() : 0f;
            if (f > 0) {
                paint.setColor(i == chapter ? 0xFFFFD27A : 0xFFB08A40);
                c.drawRect(x, y0, x + (sw - gap) * f, bh, paint);
            }
            x += sw;
        }
    }

    private void drawNarration(Canvas c) {
        if (cur == null) {
            return;
        }
        double age = sessionSeconds - curAt;
        if (age > HOLD + 0.2 && qSize == 0) {
            return;
        }
        float pop;
        if (age < 0.25) {
            float k = (float) (age / 0.25);
            pop = 0.82f + 0.18f * k + 0.08f * (float) Math.sin(k * Math.PI);
        } else if (age > HOLD) {
            pop = 1f - (float) (age - HOLD) / 0.2f * 0.6f;
        } else {
            pop = 1f;
        }
        float x = dp(14f);
        float y = bandHeight() + dp(10f);
        float cell = dp(96f);
        float pad = dp(10f);
        float pw = pad + cell + dp(16f) + curW + dp(22f);
        float ph = cell + pad * 2;
        int edge = whoColour(curWho);
        c.save();
        c.scale(pop, pop, x, y);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF50B1018);
        rect.set(x, y, x + pw, y + ph);
        c.drawRoundRect(rect, dp(14f), dp(14f), paint);
        paint.setColor(edge);
        rect.set(x, y + dp(14f), x + dp(5f), y + ph - dp(14f));
        c.drawRect(rect, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        rect.set(x, y, x + pw, y + ph);
        c.drawRoundRect(rect, dp(14f), dp(14f), paint);
        paint.setStyle(Paint.Style.FILL);
        // Portrait.
        if (portraitBmp != null) {
            int cs = portraitBmp.getHeight();
            srcRect.set(curWho * cs, 0, curWho * cs + cs, cs);
            rect.set(x + pad, y + pad, x + pad + cell, y + pad + cell);
            c.drawBitmap(portraitBmp, srcRect, rect, bmpPaint);
            if (curWho == StarshipLines.WHO_AI) {
                // Wedge's eye flickers while it talks.
                float talk = age < 3.0 ? 0.55f + 0.45f * (float) Math.abs(Math.sin(age * 13.0)) : 0.75f;
                float k = cell / 100f;
                StarshipArt.drawWedgeEye(c, paint, x + pad + StarshipArt.PORTRAIT_AI_X * k,
                        y + pad + StarshipArt.PORTRAIT_AI_Y * k, StarshipArt.PORTRAIT_AI_S * k, talk);
            }
        }
        float tx = x + pad + cell + dp(16f);
        bold(c, StarshipLines.WHO_NAME[curWho], tx, y + pad + dp(17f), 13f, edge, Paint.Align.LEFT);
        float line = dp(textDp(NARR_SIZE)) * 1.22f;
        float ty = y + pad + dp(17f) + line + dp(4f);
        bold(c, curA, tx, ty, NARR_SIZE, 0xFFF4F6FA, Paint.Align.LEFT);
        if (curB != null) {
            bold(c, curB, tx, ty + line, NARR_SIZE, 0xFFF4F6FA, Paint.Align.LEFT);
        }
        c.restore();
    }

    static int whoColour(int who) {
        switch (who) {
            case StarshipLines.WHO_YOU:
                return 0xFF35D0BA;
            case StarshipLines.WHO_VARRAK:
                return 0xFFF0655D;
            case StarshipLines.WHO_CHOIR:
                return 0xFFC8A8FF;
            case StarshipLines.WHO_STATION:
                return 0xFF4AE08A;
            default:
                return 0xFFFFC94A;
        }
    }

    private void drawEventPanel(Canvas c, int w, float top) {
        float pw = dp(520f);
        float ph = dp(104f);
        float l = w - dp(14f) - pw;
        float t = top;
        double age = sessionSeconds - evAt;
        float pop = age < 0.25 ? 0.85f + 0.15f * (float) (age / 0.25) + 0.08f * (float) Math.sin(age / 0.25 * Math.PI) : 1f;
        c.save();
        c.scale(pop, pop, l + pw, t);
        panel(c, l, t, l + pw, t + ph, 0xF5101620, 0xFFFF8A3D);
        float left = eventLeft();
        bold(c, evLabel, l + dp(18f), t + dp(30f), 17f, 0xFFFFE2C8, Paint.Align.LEFT);
        int n = putInt(chars, 0, (int) Math.ceil(left));
        drawChars(c, n, l + pw - dp(18f), t + dp(44f), 34f, left < 3 ? 0xFFF0655D : 0xFFFFFFFF, Paint.Align.RIGHT, true);
        // Meter.
        float bl = l + dp(18f);
        float br = l + pw - dp(92f);
        float bt = t + dp(48f);
        float bb = bt + dp(20f);
        meter(c, bl, bt, br, bb, evShown);
        String hint;
        if (evMode == EV_COUNT) {
            hint = evHard >= evNeed ? "DONE!" : "BIG STROKES";
        } else if (evMode == EV_CUSTOM) {
            hint = evShown >= 1f ? "QUIET" : "TOO NOISY";
        } else {
            hint = evShown >= 1f ? "ON PACE" : "PUSH!";
        }
        bold(c, hint, bl, bb + dp(26f), 14f, evShown >= 1f ? 0xFF7CF29A : 0xFFFFB070, Paint.Align.LEFT);
        if (evMode == EV_COUNT) {
            n = putInt(chars, 0, evHard);
            n = putString(chars, n, " / ");
            n = putInt(chars, n, evNeed);
            drawChars(c, n, br, bb + dp(26f), 14f, 0xFFE6EDF7, Paint.Align.RIGHT, true);
        }
        c.restore();
    }

    /** A bar from 0 to 1.5x the target, with the target marked at two thirds. */
    private void meter(Canvas c, float l, float t, float r, float b, float v) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1B2330);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, dp(6f), dp(6f), paint);
        float f = Math.max(0f, Math.min(1.5f, v)) / 1.5f;
        paint.setColor(v >= 1f ? 0xFF3FD27A : v >= 0.85f ? 0xFFF0B132 : 0xFFF07A3D);
        rect.set(l, t, l + (r - l) * f, b);
        c.drawRoundRect(rect, dp(6f), dp(6f), paint);
        float mx = l + (r - l) / 1.5f;
        paint.setColor(0xFFFFFFFF);
        c.drawRect(mx - dp(2f), t - dp(5f), mx + dp(2f), b + dp(5f), paint);
    }

    private void drawDecisionPanel(Canvas c, int w, int h) {
        float pw = Math.min(w - dp(40f), dp(1000f));
        float ph = dp(236f);
        float l = (w - pw) / 2f;
        float t = bandHeight() + dp(150f);
        double age = sessionSeconds - evAt;
        float pop = age < 0.3 ? 0.8f + 0.2f * (float) (age / 0.3) + 0.1f * (float) Math.sin(age / 0.3 * Math.PI) : 1f;
        boolean surging = evShown >= 1f;
        c.save();
        c.scale(pop, pop, w / 2f, t + ph / 2f);
        panel(c, l, t, l + pw, t + ph, 0xF70B1018, 0xFFFFD27A);
        String[] titles = StarshipLines.DEC_TITLE[chapter];
        bold(c, titles[Math.min(decIndex, titles.length - 1)], w / 2f, t + dp(42f), 28f, 0xFFFFFFFF, Paint.Align.CENTER);
        label(c, "YOUR LEGS DECIDE", w / 2f, t + dp(66f), 12f, 0xFF8D9BB0, Paint.Align.CENTER);
        // The two options.
        float bw = (pw - dp(200f)) / 2f;
        float bt = t + dp(80f);
        float bb = bt + dp(86f);
        String[] boldL = StarshipLines.DEC_BOLD[chapter];
        String[] safeL = StarshipLines.DEC_SAFE[chapter];
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 8);
        option(c, l + dp(24f), bt, l + dp(24f) + bw, bb, "EASE OFF", safeL[Math.min(decIndex, safeL.length - 1)],
                0xFF6F8CFF, !surging, pulse);
        option(c, l + pw - dp(24f) - bw, bt, l + pw - dp(24f), bb, "SURGE", boldL[Math.min(decIndex, boldL.length - 1)],
                0xFFFF8A3D, surging, pulse);
        // Countdown in the middle.
        float left = (float) Math.max(0, evLen - age);
        int n = putInt(chars, 0, (int) Math.ceil(left));
        drawChars(c, n, w / 2f, bt + dp(58f), 44f, left < 4 ? 0xFFF0655D : 0xFFFFFFFF, Paint.Align.CENTER, true);
        // Meter across the bottom.
        meter(c, l + dp(24f), bb + dp(22f), l + pw - dp(24f), bb + dp(44f), evShown);
        label(c, "row hard for 15 s to surge   -   row easy to ease off", w / 2f, t + ph - dp(10f), 12f,
                0xFF8D9BB0, Paint.Align.CENTER);
        c.restore();
    }

    private void option(Canvas c, float l, float t, float r, float b, String kind, String text, int colour,
                        boolean lit, float pulse) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(lit ? StarshipArt.mix(0xFF141C28, colour, 0.28f + 0.1f * pulse) : 0xFF141C28);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, dp(12f), dp(12f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(lit ? 4f : 2f));
        paint.setColor(lit ? colour : 0xFF2E3A4C);
        c.drawRoundRect(rect, dp(12f), dp(12f), paint);
        paint.setStyle(Paint.Style.FILL);
        float cx = (l + r) / 2f;
        bold(c, kind, cx, t + dp(28f), 14f, colour, Paint.Align.CENTER);
        bold(c, text, cx, t + dp(64f), 21f, lit ? 0xFFFFFFFF : 0xFF9AA6B8, Paint.Align.CENTER);
    }

    private void drawResult(Canvas c, int w, int h) {
        double age = sessionSeconds - resultAt;
        if (age < 0 || age > 2.0 || resultText == null) {
            return;
        }
        float pop = age < 0.2 ? 1.5f - 0.5f * (float) (age / 0.2) : 1f;
        float y = resultKind == 2 ? bandHeight() + dp(250f) : scene.hudBottom() + dp(62f);
        float x = resultKind == 2 ? w / 2f : w - dp(14f) - dp(260f);
        int col = resultKind == 2 ? (lastOk ? 0xFFFF8A3D : 0xFF8FA8FF) : (lastOk ? 0xFF7CF29A : 0xFFF0655D);
        c.save();
        c.scale(pop, pop, x, y);
        textPaint.setTextSize(dp(textDp(resultKind == 2 ? 40f : 30f)));
        float tw = textPaint.measureText(resultText);
        panel(c, x - tw / 2f - dp(22f), y - dp(resultKind == 2 ? 52f : 42f), x + tw / 2f + dp(22f), y + dp(16f),
                0xF7101620, col);
        bold(c, resultText, x, y, resultKind == 2 ? 40f : 30f, col, Paint.Align.CENTER);
        c.restore();
    }

    private void drawFlying(Canvas c, float dt) {
        frameNo++;
        float rise = dp(FLY_RISE) * dt;
        boolean any = false;
        for (int i = 0; i < FLY; i++) {
            if (flyT[i] <= 0) {
                continue;
            }
            flyT[i] -= dt;
            if (flyT[i] <= 0) {
                continue;
            }
            flyY[i] -= rise;
            float k = flyT[i] / FLY_LIFE;
            // Pops in at 1.25x and settles; stepped, so the glyph cache sees a few sizes, not one a frame.
            float s = k > 0.88f ? 1f + (k - 0.88f) * 2.1f : 1f;
            s = Math.round(s * 16f) / 16f;
            int a = (int) (255 * Math.min(1f, k * 3f));
            float ts = dp(textDp(flyZ[i])) * s;
            outlined(c, flyS[i], flyX[i], flyY[i], ts, flyC[i], a);
            if (flySub[i] != null) {
                float ss = ts * 0.62f;
                outlined(c, flySub[i], flyX[i], flyY[i] + ss * 1.05f, ss, 0xFFFFD27A, a);
            }
            any = true;
        }
        if (any) {
            textPaint.setStyle(Paint.Style.FILL);
            textPaint.setStrokeWidth(0f);
        }
    }

    /** Outlined text a scene draws itself, centred - a warning that rides on a threat ("INCOMING!"). */
    void tag(Canvas c, String s, float x, float y, float sizeDp, int colour) {
        outlined(c, s, x, y, dp(textDp(sizeDp)), bright(colour), 255);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setStrokeWidth(0f);
    }

    /** Bright text on a thick near-black outline: reads over fire, violet rings and starfields alike. */
    private void outlined(Canvas c, String s, float x, float y, float ts, int colour, int a) {
        textPaint.setTextSize(ts);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setStyle(Paint.Style.STROKE);
        textPaint.setStrokeJoin(Paint.Join.ROUND);
        textPaint.setStrokeWidth(Math.max(dp(4f), ts * 0.2f));
        textPaint.setColor(((a * 235 / 255) << 24) | 0x04060B);
        c.drawText(s, x, y, textPaint);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setColor((a << 24) | (colour & 0x00FFFFFF));
        c.drawText(s, x, y, textPaint);
    }

    void panel(Canvas c, float l, float t, float r, float b, int fill, int edge) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, dp(12f), dp(12f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(edge);
        c.drawRoundRect(rect, dp(12f), dp(12f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /* ================================================================ doors and cards ===== */

    private void drawDoors(Canvas c, int w, int h, float close) {
        if (doorBmp == null) {
            return;
        }
        float dw = doorBmp.getWidth();
        float lx = (close - 1f) * dw;
        c.drawBitmap(doorBmp, lx, 0, bmpPaint);
        c.save();
        c.translate(w - (close - 1f) * dw, 0);
        c.scale(-1f, 1f);
        c.drawBitmap(doorBmp, 0, 0, bmpPaint);
        c.restore();
        if (close >= 0.999f) {
            // The seam glows where the doors meet.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFF9A40);
            c.drawRect(w / 2f - dp(2f), 0, w / 2f + dp(2f), h, paint);
        }
    }

    private void drawCard(Canvas c, int w, int h, double t) {
        double since = mode == M_TRANS ? t - T_RESOLVE - T_CLOSE : mode == M_END ? t - T_RESOLVE - 0.4f - T_CLOSE : t;
        if (since < 0) {
            return;
        }
        float pw = Math.min(w - dp(80f), dp(1320f));
        float l = (w - pw) / 2f;
        float top = h * 0.17f;
        float bot = h * 0.86f;
        panel(c, l, top, l + pw, bot, 0xFA0A0E15, 0xFFFFD27A);
        float cx = w / 2f;
        float pop = since < 0.35 ? 1.25f - 0.25f * (float) (since / 0.35) : 1f;
        if (mode == M_INTRO && introKind != INTRO_RESUME) {
            bold(c, cardA, cx, top + dp(56f), 16f, 0xFFFFD27A, Paint.Align.CENTER);
            c.save();
            c.scale(pop, pop, cx, top + dp(130f));
            bold(c, cardB, cx, top + dp(130f), 56f, 0xFFFFFFFF, Paint.Align.CENTER);
            c.restore();
            String[] lines = introKind == INTRO_NG ? StarshipLines.NG_PROLOGUE : StarshipLines.PROLOGUE;
            for (int i = 0; i < lines.length; i++) {
                double at = 0.4 + i * 0.85;
                if (since < at) {
                    break;
                }
                float k = (float) Math.min(1.0, (since - at) / 0.25);
                float y = top + dp(200f) + i * dp(40f);
                c.save();
                c.scale(0.9f + 0.1f * k, 0.9f + 0.1f * k, cx, y);
                bold(c, lines[i], cx, y, 19f, i == lines.length - 1 ? 0xFFFFD27A : 0xFFE6EDF7, Paint.Align.CENTER);
                c.restore();
            }
            return;
        }
        if (mode == M_END) {
            bold(c, cardA, cx, top + dp(56f), 16f, 0xFFFFD27A, Paint.Align.CENTER);
            drawHomePlanet(c, cx, top + dp(150f), dp(70f), since);
            c.save();
            c.scale(pop, pop, cx, top + dp(270f));
            bold(c, cardB, cx, top + dp(270f), 46f, 0xFFFFFFFF, Paint.Align.CENTER);
            c.restore();
            if (since > 1.2) {
                label(c, cardC, cx, top + dp(316f), 16f, 0xFFE6EDF7, Paint.Align.CENTER);
            }
            if (since > 2.2) {
                bold(c, cardD, cx, top + dp(366f), 16f, 0xFFFFD27A, Paint.Align.CENTER);
                label(c, cardE, cx, top + dp(398f), 14f, 0xFF8D9BB0, Paint.Align.CENTER);
            }
            if (since > 4.0) {
                bold(c, StarshipLines.NG_TEASER, cx, bot - dp(26f), 14f, 0xFF35D0BA, Paint.Align.CENTER);
            }
            return;
        }
        // Chapter card (transition or resume).
        if (cardA != null) {
            bold(c, cardA, cx, top + dp(50f), 15f, mode == M_TRANS ? 0xFF7CF29A : 0xFF8D9BB0, Paint.Align.CENTER);
        }
        bold(c, cardB, cx, top + dp(112f), 20f, 0xFFFFD27A, Paint.Align.CENTER);
        c.save();
        c.scale(pop, pop, cx, top + dp(186f));
        bold(c, cardC, cx, top + dp(186f), 54f, 0xFFFFFFFF, Paint.Align.CENTER);
        c.restore();
        if (cardD != null && since > 0.7) {
            bold(c, cardD, cx, top + dp(250f), 18f, 0xFFE6EDF7, Paint.Align.CENTER);
        }
        if (cardE != null && since > 1.5) {
            bold(c, cardE, cx, top + dp(290f), mode == M_TRANS ? 18f : 15f,
                    mode == M_TRANS ? 0xFFE6EDF7 : 0xFF8D9BB0, Paint.Align.CENTER);
        }
        label(c, "KEEP ROWING  -  THIS COUNTS", cx, bot - dp(22f), 12f, 0xFF5D6B80, Paint.Align.CENTER);
    }

    private void drawHomePlanet(Canvas c, float x, float y, float r, double t) {
        Fx.glow(c, x, y, r * 1.5f, 0x705AA8FF);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2A6FD0);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xFF3FA05A);
        rect.set(x - r * 0.6f, y - r * 0.5f, x - r * 0.05f, y + r * 0.15f);
        c.drawOval(rect, paint);
        rect.set(x + r * 0.15f, y + r * 0.05f, x + r * 0.65f, y + r * 0.55f);
        c.drawOval(rect, paint);
        paint.setColor(0xD0FFFFFF);
        rect.set(x - r * 0.8f, y - r * 0.15f, x + r * 0.3f, y - r * 0.02f);
        c.drawOval(rect, paint);
        paint.setColor(0x90000818);
        rect.set(x - r * 0.2f, y - r, x + r * 1.6f, y + r);
        c.drawArc(rect, 90, 180, true, paint);
        // The ship, in orbit.
        float a = (float) (t * 0.6);
        float sx = x + (float) Math.cos(a) * r * 1.5f;
        float sy = y + (float) Math.sin(a) * r * 0.35f;
        paint.setColor(0xFFFFE6A8);
        c.drawCircle(sx, sy, dp(3f), paint);
        Fx.glow(c, sx, sy, dp(10f), 0x90FFE6A8);
    }

    /* ================================================================ text helpers ===== */

    private void drawChars(Canvas c, int n, float x, float y, float sizeDp, int colour, Paint.Align align,
                           boolean heavy) {
        Paint p = heavy ? textPaint : dimPaint;
        p.setColor(colour);
        p.setTextSize(dp(textDp(sizeDp)));
        p.setTextAlign(align);
        if (!heavy) {
            p.setFakeBoldText(false);
        }
        c.drawText(chars, 0, n, x, y, p);
    }

    static int putString(char[] out, int n, String s) {
        for (int i = 0; i < s.length() && n < out.length; i++) {
            out[n++] = s.charAt(i);
        }
        return n;
    }

    static int putInt(char[] out, int n, int v) {
        if (v < 0) {
            out[n++] = '-';
            v = -v;
        }
        int start = n;
        do {
            out[n++] = (char) ('0' + v % 10);
            v /= 10;
        } while (v > 0 && n < out.length);
        for (int i = start, j = n - 1; i < j; i++, j--) {
            char t = out[i];
            out[i] = out[j];
            out[j] = t;
        }
        return n;
    }

    static int putTime(char[] out, int n, int seconds) {
        n = putInt(out, n, seconds / 60);
        out[n++] = ':';
        int s = seconds % 60;
        out[n++] = (char) ('0' + s / 10);
        out[n++] = (char) ('0' + s % 10);
        return n;
    }
}
