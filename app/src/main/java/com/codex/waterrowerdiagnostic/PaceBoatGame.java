package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

/**
 * Pace Boat: a target boat at a pace you choose. Stay level, fall behind, or pull ahead.
 *
 * <p>The race clock does not start until the first stroke, so sitting on the seat costs
 * nothing. The gap is the whole game: it is drawn large and every stroke moves it.
 *
 * <p>3.19.5 (the emulator screenshot was two boats on dark water): an evening sky, a crowd on the
 * bank that cheers while you lead, a buoy line between the lanes, 250 m boards, a finish line that
 * sails in, reeds on the near shore, bigger boats, a splash on every stroke, callouts when the lead
 * changes, and confetti when you win.
 *
 * <p>The RACE upgrades (five items the rower approved), all in this base so every opponent mode
 * gets them:
 * <ul>
 *   <li><b>Several crews at once.</b> Up to three opponents, one per lane ({@link #crewCount()} and
 *       the {@code crew*} hooks). The gap on the HUD is to whoever leads the field.</li>
 *   <li><b>Splits at every 500 m.</b> Your time for each 500 m, and how far ahead or behind the
 *       fastest crew through that marker you were, in a table and a banner as you cross.</li>
 *   <li><b>A sprint call for the last 250 m.</b> A countdown, a bar that fills as you push past your
 *       usual speed, and the one crew you can catch (or must hold off) named with the metres.</li>
 *   <li><b>Crews with personalities.</b> {@link #taunt(int, int)} gives a crew a line for a pass, a
 *       split, the sprint or a quiet stretch; it is shown in a speech bubble over its boat.</li>
 *   <li><b>Current and wind by lane.</b> Each of the four lanes has a current and a wind that drift
 *       over the race, worth up to about four percent. Tap a lane (or tilt the handle sensor) to move
 *       into it; a crew already there swaps into yours. Recordings do not feel today's water.</li>
 * </ul>
 *
 * <p>The second round of RACE upgrades (3.22.x), again in the base so every opponent gets them:
 * <ul>
 *   <li><b>A handicap that learns.</b> The field starts a few metres up the course (or behind it) so
 *       the race is decided in the last minute rather than in the first. The stagger is carried in
 *       {@code race.hcp.*} and moves by 60% of the margin of the last race, clamped to -15%/+30% of
 *       the distance. It is shown on a chip you can tap off, and it never touches your own metres, so
 *       {@code time.<m>} and the recordings stay comparable.</li>
 *   <li><b>A best-of-three series across the week.</b> Every finished race scores a point; first to
 *       two takes the week. Pips on the HUD, a scoreboard at the finish, and Monday clears it.</li>
 *   <li><b>Push prompts.</b> A crew lifting 5% above its own recent pace for more than a second is
 *       "making a move": an 18 s window opens with a bar that fills as you answer it. Matching the
 *       move counts; ignoring it does not.</li>
 *   <li><b>Split-by-split afterwards.</b> The finish has a second page: every 500 m against the
 *       reference crew with a gain/loss bar, where the race was won and lost, and a 12x replay of the
 *       two boats along the course.</li>
 *   <li><b>Beat a crew and they join yours.</b> Recruited crews row in your boat (drawn, and they
 *       shout at the pushes and the sprint) and each one hands the field another 12 m of stagger, so
 *       the racing stays honest as the crew grows. Kept in {@code race.crew}.</li>
 * </ul>
 */
class PaceBoatGame extends GameView {

    enum State { READY, RACING, FINISHED }

    protected static final int MAX_CREWS = 3;
    private static final int LANES = 4;
    private static final int MAX_SPLITS = 10;       // 5000 m / 500 m
    private static final float SPRINT_METRES = 250f;
    /**
     * The water's largest effect, as a fraction of boat speed: 2.5% from current, 2% from wind. Worth a
     * few seconds over 1000 m to a rower who keeps finding the fast lane - enough to be worth a tap,
     * not enough to decide a race the rowing did not.
     */
    private static final float CURRENT_MAX = 0.025f;
    private static final float WIND_MAX = 0.02f;

    // What a crew can be given a line for (see taunt()).
    protected static final int SAY_START = 0;
    protected static final int SAY_PASSED_YOU = 1;
    protected static final int SAY_YOU_PASSED = 2;
    protected static final int SAY_SPRINT = 3;
    protected static final int SAY_SPLIT = 4;
    protected static final int SAY_LANE = 5;
    protected static final int SAY_CHATTER = 6;
    protected static final int SAY_WON = 7;
    protected static final int SAY_LOST = 8;
    /** A crew announcing its own move, when a push prompt opens. */
    protected static final int SAY_MOVE = 9;

    /** "+2.8%" style tags for the lane boost, -5.0% to +5.0% in tenths, built once. */
    private static final String[] BOOST_TEXT = new String[101];
    private static final int[] CONFETTI = {0xFFF5C518, 0xFFF0655D, 0xFF35D0BA, 0xFF6F8CFF, 0xFFFFFFFF};
    private static final int[] CROWD_SHIRTS = {0xFFF0655D, 0xFF35D0BA, 0xFFF5C518, 0xFF6F8CFF, 0xFFE6EDF7,
            0xFFB48CFF, 0xFF2E7D4F, 0xFFE98AB0, 0xFF3A4A66};
    private static final int[] CROWD_SKIN = {0xFFE2B27E, 0xFFC68A5A, 0xFF8D5A3B, 0xFFF0C9A0};
    private static final int[] CROWD_FLAGS = {0xFF35D0BA, 0xFFF5C518, 0xFFF0655D, 0xFF6F8CFF};
    private static final String[] LANE_NAME = {"LANE 1", "LANE 2", "LANE 3", "LANE 4"};
    private static final String[] LANE_WATER = {"LANE 1 WATER", "LANE 2 WATER", "LANE 3 WATER", "LANE 4 WATER"};

    static {
        for (int i = 0; i < BOOST_TEXT.length; i++) {
            int tenths = i - 50;
            BOOST_TEXT[i] = (tenths >= 0 ? "+" : "−") + (Math.abs(tenths) / 10) + "." + (Math.abs(tenths) % 10) + "%";
        }
    }

    /** The 3D picture (3.40). Everything it is told goes through {@link #sceneState}. */
    private final ScenePage page = new ScenePage(getContext(), "race", "RACE", "race/race.html", this, this::drawOverlay);
    /** Counts races, so the page knows a new one from a jump. */
    private int raceId;

    private final RiverRenderer river;
    protected final PersonalBests bests;

    // 2:06 /500m: just inside the measured median of 2:08, so holding it is a real contest.
    private float targetPaceSec = 126f;
    protected int raceMeters = 1000;
    protected State state = State.READY;

    private double raceStartSeconds;
    private double raceStartMeters;
    protected double finishTime;
    protected boolean newBest;
    private final RiverScenery scenery;
    private final Fx.Particles fx = new Fx.Particles();
    private final Paint scenePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boardText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private android.graphics.LinearGradient skyShader;
    private float skyHeight;
    private float cheer;
    private int lastLeader;
    private String callout = "";
    private int calloutColor = ACCENT;
    private double calloutUntil;
    private float lastYouX;
    private float lastYouY;

    // Lanes and water.
    private int youLane = 2;
    private float youLanePos = 2f;
    private final int[] crewLane = new int[MAX_CREWS];
    private final float[] crewLanePos = new float[MAX_CREWS];
    private double youWater;
    private final double[] crewWater = new double[MAX_CREWS];
    private final double[] currentSeed = new double[LANES];
    private final float[] currentAmp = new float[LANES];
    private double windSeed;
    private final float[] chevronDrift = new float[LANES];
    private boolean laneHintShown;
    private double laneHintSince = -1;
    private boolean steerArmed = true;
    /** The lane with the fastest water now, and whether it is worth a tap. */
    private int bestLane;
    private boolean bestWorthIt;

    // Crews on screen.
    private final float[] crewX = new float[MAX_CREWS];
    private final double[] crewStrokeAngle = new double[MAX_CREWS];
    private final int[] crewSide = new int[MAX_CREWS];
    private final int[] order = new int[MAX_CREWS];

    // Splits: index k is the 500 m marker k (k = 1..splitCount()).
    private final double[] youSplit = new double[MAX_SPLITS + 1];
    private final double[][] crewSplit = new double[MAX_CREWS][MAX_SPLITS + 1];
    private final double[] crewFinish = new double[MAX_CREWS];
    private int youNextSplit;
    private final int[] crewNextSplit = new int[MAX_CREWS];
    private final String[] splitRows = new String[MAX_SPLITS + 1];
    private final int[] splitRowColor = new int[MAX_SPLITS + 1];
    private String splitBanner = "";
    private String splitBannerSub = "";
    private int splitBannerSplit;
    private double splitBannerUntil;

    // The sprint.
    private boolean sprinting;
    private float sprintFlash;

    // Taunts.
    private String bubble = "";
    private int bubbleCrew = -1;
    private double bubbleUntil;
    private double lastTauntAt = -100;

    /* ---------- handicap, series, pushes, crew ---------- */

    /** What one recruited crew is worth to the field's stagger. Three mates = 36 m, about 9 s. */
    private static final float MATE_METRES = 12f;
    private static final int MAX_MATES = 3;
    private static final float PUSH_SECONDS = 18f;
    private static final int[] MATE_COLORS = {0xFFB48CFF, 0xFFF0655D, 0xFFF5C518};
    private static final String[] MATE_LINES = {
            "WITH YOU!", "SEND IT!", "LENGTH! LENGTH!", "WE'VE GOT THIS.", "LEGS NOW!", "HOLD THE RATIO!"};

    private boolean handicapOn = true;
    /** Metres the field starts up the course. Negative puts them behind the line. */
    private float handicapMetres;
    private float mateMetres;
    private float handicapShown;
    private float handicapNext;
    private float nextFieldMetres;
    /**
     * The first 500 m marker the field actually rows through. A learned stagger at 2000 m or 5000 m
     * can be more than 500 m, and a marker behind the field's start line was never raced - timing it
     * at the gun made the first split read "+120 s" and the analysis blame a 500 nobody rowed.
     */
    private int fieldFirstSplit = 1;

    private long seriesWeek;
    private int seriesYou;
    private int seriesThem;
    private int seriesPipPop = -1;
    private boolean seriesPipMine;
    private boolean seriesDecided;
    private String seriesLine = "";

    private final double[] crewSpeedAvg = new double[MAX_CREWS];
    private final double[] crewMoveFor = new double[MAX_CREWS];
    private double yourSpeedAvg;
    private int pushCrew = -1;
    private double pushUntil;
    private double pushBase;
    private double pushSum;
    private double pushTime;
    private double pushCooldownUntil;
    private int pushesCalled;
    private int pushesAnswered;
    private String pushResult = "";
    private String pushTitle = "";
    private double pushResultUntil;
    private boolean pushResultGood;

    private final java.util.ArrayList<String> mates = new java.util.ArrayList<>();
    private String mateStrip = "";
    private String recruited;
    private double recruitAnim;
    private String mateBubble = "";
    private double mateBubbleUntil;

    // The finish has two pages: the result, then the split-by-split analysis.
    private int finishPage;
    private float analysisT;
    private double replayT;
    private int analysisCrew = -1;
    private final double[] analysisSplit = new double[MAX_SPLITS + 1];
    private final boolean[] analysisProjected = new boolean[MAX_SPLITS + 1];
    /** Segment k began behind the field's start line, so there is nothing to compare it with. */
    private final boolean[] analysisPreStart = new boolean[MAX_SPLITS + 1];
    private String analysisWon = "";
    private String analysisLost = "";

    // Results, built once at the finish.
    private int finishPlace;
    private final double[] resultTime = new double[MAX_CREWS];
    private final String[] resultRows = new String[MAX_CREWS];
    private String resultMargin = "";
    private String resultSplits = "";
    private String resultQuote = "";
    private boolean resultWon;
    private String resultTitle = "";

    /* ---------- the 3.25.0 graphics pass: caches, so the frame allocates nothing ---------- */

    // Glass panels, one cached vertical gradient per slot; rebuilt only when a slot's edges move.
    private static final int P_GAP = 0;
    private static final int P_GAP_BANNER = 1;
    private static final int P_GAP_SPRINT = 2;
    private static final int P_PACE_L = 3;
    private static final int P_PACE_R = 4;
    private static final int P_SPLITS = 5;
    private static final int P_STANDINGS = 6;
    private static final int P_FOOTER = 7;
    private static final int P_CHIP = 8;
    private static final int P_PUSH = 9;
    private static final int P_FINISH = 10;
    private static final int P_ANALYSIS = 11;
    private static final int P_REPLAY = 12;
    private static final int P_LANE = 13;
    private static final int PANEL_SLOTS = P_LANE + LANES;
    private static final int GLASS_TOP = 0xC81A2638;
    private static final int GLASS_BOT = 0xD80A111C;
    private static final int GLASS_EDGE = 0x66324460;
    private final android.graphics.LinearGradient[] panelShader = new android.graphics.LinearGradient[PANEL_SLOTS];
    private final float[] panelT = new float[PANEL_SLOTS];
    private final float[] panelB = new float[PANEL_SLOTS];
    private final int[] panelC0 = new int[PANEL_SLOTS];
    private final int[] panelC1 = new int[PANEL_SLOTS];
    private final Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF prect = new RectF();

    // Sky: a dusk gradient, three ranges of hills at different depths, and the near bank.
    private static final int[] SKY_COLORS = {0xFF060E20, 0xFF112447, 0xFF2A4473, 0xFF5E6390, 0xFFC4846F, 0xFFEFB07A};
    private static final float[] SKY_STOPS = {0f, 0.28f, 0.50f, 0.66f, 0.82f, 1f};
    private final android.graphics.Path hillFar = new android.graphics.Path();
    private final android.graphics.Path hillMid = new android.graphics.Path();
    private android.graphics.LinearGradient hillFarShader;
    private android.graphics.LinearGradient hillMidShader;
    private float hillW = -1f;
    // The two ranges baked into strips one screen wide: a full-width path that is mostly off one
    // edge is rasterised on the CPU and uploaded every frame; a strip is one texture draw.
    private android.graphics.Bitmap hillFarBmp;
    private android.graphics.Bitmap hillMidBmp;
    private float hillBmpW = -1f;
    private float hillBmpBase = Float.NaN;
    private int hillFarTop;
    private int hillMidTop;
    private boolean hillBakeFailed;
    private final android.graphics.RectF hillDst = new android.graphics.RectF();
    private final Paint hillBlit = new Paint(Paint.FILTER_BITMAP_FLAG);
    private android.graphics.LinearGradient shoreShader;
    private float shoreTop = -1f;
    private float shoreBottom = -1f;
    private android.graphics.LinearGradient overlayShader;
    private float overlayH = -1f;

    // Boats: one hull outline at the origin (drawn by translation so its mask is cached), a flag.
    private final android.graphics.Path hullShape = new android.graphics.Path();
    private float hullShapeLen = -1f;
    private final android.graphics.Path flagPath = new android.graphics.Path();
    private final Paint dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] ghostWisp = new float[MAX_CREWS];

    // Text widths measured as each line is drawn, so the panel behind it fits next frame.
    private final float[] crewLabelW = new float[MAX_CREWS];
    private float youLabelW;
    private float gapPanelW;
    private float splitsW;
    private float standGapW;
    private float paceLW;
    private float paceRW;
    private float finishW;
    private float pushW;

    /* ---------- the 3.27.0 motion pass: a broadcast camera on the race ---------- */

    /**
     * A single scull is about eight metres, and every boat is now drawn at that true length on the
     * same scale as the course, so a gap of 4 m is visibly half a boat and the bank, buoys and boards
     * stream past at the speed the boat is really going.
     */
    private static final float BOAT_M = 8f;
    /** The water seen from a launch rather than from overhead: hulls and oars flattened to 62%. */
    private static final float SQUASH = 0.62f;
    /** How far a hull runs ahead of its mean place at the finish and drops back at the catch, in lengths. */
    private static final float SURGE = 0.22f;
    /** The camera's zoom range in px per metre: widest 86 m of course (boat 176 px), closest 47 m (320 px). */
    private static final float PPM_MIN = 22f;
    private static final float PPM_MAX = 40f;
    /** Crews further than this from you are left to their edge arrows rather than framed. */
    private static final double FRAME_METRES = 60.0;
    private static final float LANE_FIRST = 0.12f;
    private static final float LANE_STEP = 0.215f;
    /** Where the coach's launch runs: between lane 4 and the near bank. */
    private static final float LAUNCH_LANE = 3.78f;

    // Layout of the water, worked out each frame from the view height and used by touch too.
    private float layTop;
    private float layBottom;
    // The camera: centre (as an offset from your bow, so following you never lags), zoom, and a
    // damped punch-in that overshoots and settles on lead changes and at the line.
    private float w0;
    private double camCentre;
    private double camOff;
    private float camPpm;
    private float punch;
    private float punchV;
    private final Fx.Shake shake = new Fx.Shake();
    private float flash;
    private float cheerBoost;
    private State lastState = State.READY;
    private double finishShownAt;
    private double calloutAt;

    // Your stroke as the boat feels it: surge on the drive, check on the recovery.
    private float lastPhase;
    private boolean inDrive;
    private double lastCatchAt = -100;
    private float youSurge;
    private float youTilt;
    private float youDriveFx;
    private float youDrawX;
    private float youDrawY;
    private float boatPx;
    private float leadPop;
    private float youLanePrev = -1f;

    // The crews as drawn this frame.
    private final float[] crewDrawY = new float[MAX_CREWS];
    private final float[] crewSurge = new float[MAX_CREWS];
    private final float[] crewPhasePrev = new float[MAX_CREWS];
    private final float[] passPop = new float[MAX_CREWS];
    private final boolean[] passGood = new boolean[MAX_CREWS];
    private final int[] drawOrder = new int[MAX_CREWS + 1];

    // Puddles: the swirls each blade leaves where it came out, anchored to the course, so the run of
    // the boat between strokes is laid out on the water behind it.
    private static final int PUDDLES = 48;
    private final double[] pudM = new double[PUDDLES];
    private final float[] pudLane = new float[PUDDLES];
    private final float[] pudSide = new float[PUDDLES];
    private final float[] pudAge = new float[PUDDLES];
    private final float[] pudSize = new float[PUDDLES];
    private int pudNext;
    // The wake each boat leaves on the course: foam that stays where it was made and spreads.
    private static final int TRAILS = 96;
    private final double[] trM = new double[TRAILS];
    private final float[] trLane = new float[TRAILS];
    private final float[] trAge = new float[TRAILS];
    private final float[] trPower = new float[TRAILS];
    private int trNext;
    private final float[] trailClock = new float[MAX_CREWS + 1];

    // The coach's launch, following you down the course.
    private double launchM = Double.NaN;
    private final android.graphics.Path launchHull = new android.graphics.Path();
    private final android.graphics.Path launchDeck = new android.graphics.Path();
    private boolean launchBuilt;

    // Strings built once and then looked up, so the frame never formats.
    private final String[] plusMetres = new String[5001];
    private final String[] minusMetres = new String[5001];
    private final String[] plainMetres = new String[5001];
    private final String[] intText = new String[10001];
    private final String[][] arrowText = new String[2][1000];
    private final String[] paceCache = new String[601];
    private final String[] clockCache = new String[4000];
    private final String[] secondsLeft = new String[61];
    private final String[] sprintToGo = new String[501];
    private static final String[] LENGTHS = new String[41];
    private static final String[] YOU_ROW = {"1  YOU", "2  YOU", "3  YOU", "4  YOU", "5  YOU"};
    private final String[][] standName = new String[MAX_CREWS + 2][MAX_CREWS];
    private final String[][] standNameSrc = new String[MAX_CREWS + 2][MAX_CREWS];
    private String[] boardLabels = new String[0];
    private String[] markerLabels = new String[0];
    private int labelsFor = -1;
    private int liveRowK = -1;
    private int liveRowToGo = Integer.MIN_VALUE;
    private String liveRow = "";
    private final String[] splitRowEmpty = new String[MAX_SPLITS + 1];
    private int targetCrewShown = -1;
    private int targetMetresShown = -1;
    private boolean targetCatch;
    private String targetText = "";
    private String finishHcp = "";
    private String finishPushes = "";
    private String finishBest = "";
    private double calloutShownUntil;
    private String finishRecruit = "";
    private float finishHcpFor = Float.NaN;
    private boolean finishHcpOn;
    private String ofText = "";
    private final String[] behindStr = new String[MAX_CREWS];
    private final String[] behindSrc = new String[MAX_CREWS];
    private final String[][] targetStr = new String[2][MAX_CREWS];
    private final String[][] targetSrc = new String[2][MAX_CREWS];
    private final int[][] targetM = new int[2][MAX_CREWS];
    private String pushPastText = "";
    private int pushPastFor = -1;
    private float streamPx;
    private int overlayAlpha = 255;
    private float gapLabelW;

    // Label placement (round 2): boxes nothing may be written over, rebuilt every frame.
    private static final int OBSTACLES = 2 * MAX_CREWS + 6;
    private static final float[] CALLOUT_LANES = {1.5f, 0.5f, 2.5f, 1f, 2f, 0f, 3f};
    private static final float[] CALLOUT_XS = {0.5f, 0.72f, 0.28f, 0.85f, 0.15f};
    private final float[] obL = new float[OBSTACLES];
    private final float[] obT = new float[OBSTACLES];
    private final float[] obR = new float[OBSTACLES];
    private final float[] obB = new float[OBSTACLES];
    private int obN;
    private final float[] plateAt = {-10000f, -10000f, -10000f};
    private float youPlateAt = -10000f;
    private float gapLabelX = -10000f;
    private float gapLabelY;
    private int gapLabelFor = -1;
    private float calloutW;
    private float calloutX;
    private float calloutY;
    private float calloutTargetX;
    private float calloutTargetY;
    private double calloutPlacedAt = -1;

    static {
        LENGTHS[0] = "LEVEL";
        String[] frac = {"", "¼", "½", "¾"};
        for (int q = 1; q < LENGTHS.length; q++) {
            int whole = q / 4;
            String f = frac[q % 4];
            String n = whole == 0 ? f : f.isEmpty() ? String.valueOf(whole) : whole + f;
            LENGTHS[q] = n + (q <= 4 ? " LENGTH" : " LENGTHS");
        }
    }

    PaceBoatGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        this.river = new RiverRenderer(getResources().getDisplayMetrics().density);
        river.setGameDrawsWakes(true);   // Race draws its own wake trails, puddles and bow wave
        this.scenery = new RiverScenery(getResources().getDisplayMetrics().density);
        boardText.setTextSize(dp(11f));
        boardText.setFakeBoldText(true);
        bubblePaint.setTextSize(dp(12f));
        bubblePaint.setFakeBoldText(true);
        bubblePaint.setTextAlign(Paint.Align.CENTER);
        dashPaint.setStyle(Paint.Style.STROKE);
        dashPaint.setStrokeWidth(dp(1.6f));
        dashPaint.setPathEffect(new android.graphics.DashPathEffect(new float[] {dp(6f), dp(4f)}, 0f));
    }

    @Override
    protected void onStroke(int watts) {
        if (state != State.RACING || lastYouX == 0f) {
            return;
        }
        // The catch splash now comes from strokePhase() the moment the blades go in. This counter
        // tick lands up to a second late, so it only stands in when the pulse stream has gone quiet.
        if (sessionSeconds - lastCatchAt > 3.0) {
            catchSplash(lastYouX, lastYouY, boatPx > 0f ? boatPx : dp(176f), 1f, 0xEEDDF2FF);
        }
    }

    /* ---------- strings looked up, never formatted in a frame ---------- */

    private String signedM(double m) {
        int v = (int) Math.min(5000, Math.round(Math.abs(m)));
        if (m >= 0) {
            if (plusMetres[v] == null) {
                plusMetres[v] = "+" + v + " m";
            }
            return plusMetres[v];
        }
        if (minusMetres[v] == null) {
            minusMetres[v] = "−" + v + " m";
        }
        return minusMetres[v];
    }

    private String plainM(double m) {
        int v = (int) Math.max(0, Math.min(5000, Math.round(m)));
        if (plainMetres[v] == null) {
            plainMetres[v] = v + " m";
        }
        return plainMetres[v];
    }

    private String intStr(long n) {
        if (n < 0 || n > 10000) {
            return String.valueOf(n);
        }
        int v = (int) n;
        if (intText[v] == null) {
            intText[v] = String.valueOf(v);
        }
        return intText[v];
    }

    private String arrow(boolean right, double m) {
        int v = (int) Math.max(0, Math.min(999, Math.round(m)));
        int s = right ? 1 : 0;
        if (arrowText[s][v] == null) {
            arrowText[s][v] = (right ? "→ " : "← ") + v + " m";
        }
        return arrowText[s][v];
    }

    /** {@link #pace(double)} with the result kept per whole second. */
    private String paceC(double mps) {
        if (mps < 0.5) {
            return "--:--";
        }
        int s = Math.round((float) (500.0 / mps));
        if (s <= 0 || s > 600) {
            return "--:--";
        }
        if (paceCache[s] == null) {
            paceCache[s] = PersonalBests.formatPace(s);
        }
        return paceCache[s];
    }

    /** {@link #clock(double)} with the result kept per whole second. */
    private String clockC(double seconds) {
        int s = Math.round((float) seconds);
        if (s < 0 || s >= clockCache.length) {
            return clock(seconds);
        }
        if (clockCache[s] == null) {
            clockCache[s] = clock(s);
        }
        return clockCache[s];
    }

    private String liftText(long seconds) {
        int v = (int) Math.max(0, Math.min(60, seconds));
        if (secondsLeft[v] == null) {
            secondsLeft[v] = "LIFT YOUR SPEED  ·  " + v + " s";
        }
        return secondsLeft[v];
    }

    private String sprintHead(float left) {
        int v = (int) Math.max(0, Math.min(500, Math.round(left)));
        if (sprintToGo[v] == null) {
            sprintToGo[v] = "SPRINT  ·  " + v + " m TO GO";
        }
        return sprintToGo[v];
    }

    private String pushPast(double mps) {
        int s = mps < 0.5 ? -1 : Math.round((float) (500.0 / mps));
        if (s != pushPastFor) {
            pushPastFor = s;
            pushPastText = "PUSH PAST " + pace(mps);
        }
        return pushPastText;
    }

    private String sprintTarget(int i, boolean catchIt, double metres) {
        int k = catchIt ? 0 : 1;
        int m = (int) Math.round(metres);
        String name = crewName(i);
        if (targetStr[k][i] == null || targetSrc[k][i] != name || targetM[k][i] != m) {
            targetSrc[k][i] = name;
            targetM[k][i] = m;
            targetStr[k][i] = (catchIt ? "CATCH " : "HOLD OFF ") + name + "  ·  " + m + " m";
        }
        return targetStr[k][i];
    }

    private String behindText(int i) {
        String name = crewName(i);
        if (behindStr[i] == null || behindSrc[i] != name) {
            behindSrc[i] = name;
            behindStr[i] = "BEHIND " + name;
        }
        return behindStr[i];
    }

    private String standRow(int row, int i) {
        String name = crewName(i);
        int r = Math.max(0, Math.min(standName.length - 1, row));
        if (standName[r][i] == null || standNameSrc[r][i] != name) {
            standNameSrc[r][i] = name;
            standName[r][i] = row + "  " + name;
        }
        return standName[r][i];
    }

    /** Board and marker texts for this distance, rebuilt only when the distance changes. */
    private void ensureCourseLabels() {
        if (labelsFor == raceMeters) {
            return;
        }
        labelsFor = raceMeters;
        ofText = "OF " + raceMeters + " M";
        boardLabels = new String[raceMeters / 250 + 1];
        for (int k = 0; k < boardLabels.length; k++) {
            boardLabels[k] = (raceMeters - k * 250) + " m";
        }
        markerLabels = new String[raceMeters / 50 + 1];
        for (int k = 0; k < markerLabels.length; k++) {
            markerLabels[k] = String.valueOf(raceMeters - k * 50);
        }
        for (int k = 0; k <= MAX_SPLITS; k++) {
            splitRowEmpty[k] = String.format(java.util.Locale.US, "%5d m", k * 500);
        }
    }

    void setTargetPace(float secondsPer500) {
        this.targetPaceSec = secondsPer500;
        if (state != State.RACING) {
            state = State.READY;
        }
    }

    void setRaceMeters(int meters) {
        this.raceMeters = meters;
        if (state != State.RACING) {
            state = State.READY;
        }
    }

    float targetPace() {
        return targetPaceSec;
    }

    int raceMeters() {
        return raceMeters;
    }

    @Override
    protected void onStart() {
        raceId++;
        page.open();
        state = State.READY;
        newBest = false;
        youWater = 0;
        youNextSplit = 1;
        sprinting = false;
        sprintFlash = 0f;
        lastLeader = 0;
        calloutUntil = 0;
        splitBannerUntil = 0;
        bubbleUntil = 0;
        bubbleCrew = -1;
        lastTauntAt = -100;
        laneHintShown = false;
        laneHintSince = -1;
        for (int k = 0; k <= MAX_SPLITS; k++) {
            youSplit[k] = -1;
            splitRows[k] = null;
        }
        // Keep the lane you chose last race; the crews fill the others, nearest the middle first.
        int[] prefer = {1, 3, 0, 2};
        int n = 0;
        for (int p = 0; p < prefer.length && n < MAX_CREWS; p++) {
            if (prefer[p] != youLane) {
                crewLane[n++] = prefer[p];
            }
        }
        for (int i = 0; i < MAX_CREWS; i++) {
            crewLanePos[i] = crewLane[i];
            crewWater[i] = 0;
            crewFinish[i] = -1;
            crewNextSplit[i] = 1;
            crewX[i] = 0f;
            crewSide[i] = 0;
            crewStrokeAngle[i] = i * 2.1;
            for (int k = 0; k <= MAX_SPLITS; k++) {
                crewSplit[i][k] = -1;
            }
        }
        youLanePos = youLane;
        // Fresh water for every race: each lane's current on its own slow cycle, and a wind whose
        // gusts sweep across the lanes.
        for (int l = 0; l < LANES; l++) {
            currentSeed[l] = Math.random() * Math.PI * 2;
            currentAmp[l] = 0.6f + (float) Math.random() * 0.4f;
        }
        windSeed = Math.random() * Math.PI * 2;

        // The handicap, the crew and the week's series.
        loadMates();
        handicapMetres = clampHandicap(bests.get(handicapKey(), 0f));
        handicapNext = handicapMetres;
        mateMetres = mates.size() * MATE_METRES;
        handicapShown = handicap();
        syncHandicap();
        // The field's timing starts at the first marker ahead of its start line.
        for (int i = 0; i < MAX_CREWS; i++) {
            crewNextSplit[i] = fieldFirstSplit;
        }
        loadSeries();
        finishPage = 0;
        analysisT = 0f;
        replayT = 0;
        analysisCrew = -1;
        recruited = null;
        recruitAnim = 0;
        mateBubbleUntil = 0;
        pushCrew = -1;
        pushResultUntil = 0;
        pushCooldownUntil = 0;
        pushesCalled = 0;
        pushesAnswered = 0;
        yourSpeedAvg = profile.typicalSpeed();
        for (int i = 0; i < MAX_CREWS; i++) {
            crewSpeedAvg[i] = 0;
            crewMoveFor[i] = 0;
        }
        for (int k = 0; k <= MAX_SPLITS; k++) {
            analysisSplit[k] = -1;
            analysisProjected[k] = false;
            analysisPreStart[k] = false;
        }
        // The camera and everything left on the water start fresh with the race.
        camPpm = 0f;
        punch = 0f;
        punchV = 0f;
        flash = 0f;
        cheerBoost = 0f;
        lastState = State.READY;
        launchM = Double.NaN;
        youSurge = 0f;
        youTilt = 0f;
        leadPop = 0f;
        for (int k = 0; k < PUDDLES; k++) {
            pudAge[k] = -1f;
        }
        for (int k = 0; k < TRAILS; k++) {
            trAge[k] = -1f;
        }
        for (int i = 0; i < MAX_CREWS; i++) {
            passPop[i] = 0f;
            crewSurge[i] = 0f;
        }
        targetCrewShown = -1;
    }

    @Override
    protected void onResume() {
        super.onResume();
        page.open();
    }

    @Override
    protected void onStop() {
        super.onStop();
        page.close();
    }

    @Override
    android.view.View pageView() {
        return page;
    }

    @Override
    protected boolean coveredByPage() {
        return page.covers();
    }

    /** The card under the place plate; the boss between the course bar and the standings. */
    @Override
    float[] shuffleSpots() {
        return page.covers() ? SHUFFLE_SPOTS : null;
    }

    private static final float[] SHUFFLE_SPOTS = {12f, 150f, 536f, 290f};

    /**
     * Re-derives everything that depends on the size of the head start. Called when the race is set
     * up and whenever the chip changes it, so nothing is left describing a stagger that is no longer
     * being raced.
     */
    private void syncHandicap() {
        float start = Math.max(0f, handicap());
        fieldFirstSplit = Math.min(MAX_SPLITS + 1, (int) Math.floor(start / 500.0) + 1);
        onHandicapChanged();
    }

    /** The head start changed: subclasses re-solve anything they worked out from it. */
    protected void onHandicapChanged() {
    }

    /** Where the learned stagger is kept. Subclasses split it per opponent. */
    protected String handicapKey() {
        return "race.hcp." + raceMeters;
    }

    /** Where the week's best-of-three is kept. Subclasses split it per opponent. */
    protected String seriesKey() {
        return "race.series";
    }

    /** True if beating this crew should recruit it. */
    protected boolean crewRecruitable(int i) {
        return false;
    }

    /**
     * Metres of stagger the field starts with: what the last races taught, plus 12 m for every crew
     * that has joined yours. It is added to the crews' distance only - your own metres are untouched,
     * so a handicapped race still sets an honest {@code time.<m>}.
     */
    protected final float handicap() {
        return handicapOn ? handicapMetres + mateMetres : 0f;
    }

    private float clampHandicap(float v) {
        return Math.max(-raceMeters * 0.15f, Math.min(raceMeters * 0.30f, v));
    }

    /** Monday-start week number. Epoch day 0 was a Thursday; plain arithmetic, as Android 9 has no floorMod(long,int). */
    private static long weekNow() {
        long now = System.currentTimeMillis();
        long day = (now + java.util.TimeZone.getDefault().getOffset(now)) / 86400000L;
        long d = day + 3;
        return d >= 0 ? d / 7 : (d - 6) / 7;
    }

    private void loadMates() {
        mates.clear();
        String saved = bests.getString("race.crew");
        if (saved != null && !saved.isEmpty()) {
            for (String s : saved.split(",")) {
                if (!s.isEmpty() && mates.size() < MAX_MATES) {
                    mates.add(s);
                }
            }
        }
        buildMateStrip();
    }

    private void saveMates() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < mates.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(mates.get(i));
        }
        bests.putString("race.crew", sb.toString());
        buildMateStrip();
    }

    /** Built when the crew changes, never in a frame. */
    private void buildMateStrip() {
        if (mates.isEmpty()) {
            mateStrip = "";
            return;
        }
        StringBuilder sb = new StringBuilder("YOUR CREW: ");
        for (int i = 0; i < mates.size(); i++) {
            if (i > 0) {
                sb.append("  ·  ");
            }
            sb.append(mates.get(i));
        }
        mateStrip = sb.toString();
    }

    private void loadSeries() {
        seriesWeek = weekNow();
        seriesYou = 0;
        seriesThem = 0;
        String s = bests.getString(seriesKey());
        if (s != null) {
            String[] p = s.split("\\|");
            if (p.length == 3) {
                try {
                    if (Long.parseLong(p[0]) == seriesWeek) {
                        seriesYou = Math.max(0, Math.min(3, Integer.parseInt(p[1])));
                        seriesThem = Math.max(0, Math.min(3, Integer.parseInt(p[2])));
                    }
                } catch (NumberFormatException ignored) {
                    // A key written by an older build: start the week fresh.
                }
            }
        }
        seriesDecided = seriesYou >= 2 || seriesThem >= 2;
        seriesPipPop = -1;
        seriesLine = seriesDecided
                ? (seriesYou >= 2 ? "SERIES WON THIS WEEK" : "SERIES LOST - MONDAY RESETS IT")
                : "BEST OF 3  ·  RACE " + Math.min(3, seriesYou + seriesThem + 1);
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (state == State.READY && driving && boat.value() > 0.3f) {
            state = State.RACING;
            raceStartSeconds = sessionSeconds;
            raceStartMeters = sessionMeters;
            // Someone always has something to say at the gun.
            int n = crewCount();
            if (n > 0) {
                say((int) (Math.random() * n), SAY_START, true);
            }
        }
    }

    protected double raceTime() {
        return state == State.READY ? 0 : sessionSeconds - raceStartSeconds;
    }

    /** Your race metres: what the monitor counted, plus what the lane's water gave or took. */
    protected double raceDistance() {
        return state == State.READY ? 0 : sessionMeters - raceStartMeters + youWater;
    }

    protected boolean sprinting() {
        return sprinting;
    }

    /* ---------- crew hooks: the default is one pace boat ---------- */

    protected int crewCount() {
        return 1;
    }

    /** Metres this crew has rowed by itself, before the lane's water is added. */
    protected double crewMeters(int i) {
        return paceBoatMeters();
    }

    /** A boat at the chosen pace since the gun. */
    protected final double paceBoatMeters() {
        return (500.0 / targetPaceSec) * raceTime();
    }

    protected float crewSpeed(int i) {
        return state == State.RACING ? 500f / targetPaceSec : 0f;
    }

    protected String crewName(int i) {
        return "PACE BOAT";
    }

    protected String crewLabel(int i) {
        if (paceLabelText == null || paceLabelFor != targetPaceSec) {
            paceLabelFor = targetPaceSec;
            paceLabelText = "PACE BOAT  " + PersonalBests.formatPace(targetPaceSec);
        }
        return paceLabelText;
    }

    private String paceLabelText;
    private float paceLabelFor;

    protected int crewColor(int i) {
        return BLUE;
    }

    /** A recording replays a race already rowed: drawn translucent, and today's water does not move it. */
    protected boolean crewIsRecording(int i) {
        return false;
    }

    /** A crew with a personality: drawn with its colours flying. Presentation only. */
    protected boolean crewIsRival(int i) {
        return false;
    }

    protected float crewStrokeRate(int i) {
        return (float) profile.typicalRate();
    }

    /** A line for this crew to say about {@code event}, or null to stay quiet. */
    protected String taunt(int i, int event) {
        return null;
    }

    /** Where the crew is: its own metres, the water it has felt, and the handicap it started with. */
    protected final double crewDistance(int i) {
        return crewMeters(i) + crewWater[i] + handicap();
    }

    /** When the crew crossed (or will cross) the line. Recordings override with the recorded time. */
    protected double crewFinishTime(int i) {
        if (crewFinish[i] >= 0) {
            return crewFinish[i];
        }
        double left = raceMeters - crewDistance(i);
        return raceTime() + Math.max(0, left) / Math.max(0.5, crewSpeed(i));
    }

    protected String winText() {
        return crewCount() > 1 ? "YOU WON THE RACE" : "YOU BEAT THE PACE BOAT";
    }

    protected String loseText() {
        return "THE PACE BOAT WON";
    }

    protected String rightHudValue() {
        if (targetPaceText == null || targetPaceFor != targetPaceSec) {
            targetPaceFor = targetPaceSec;
            targetPaceText = PersonalBests.formatPace(targetPaceSec);
        }
        return targetPaceText;
    }

    private String targetPaceText;
    private float targetPaceFor;

    /** {@link #pace(double)} kept per whole second, for subclasses that show a crew's pace each frame. */
    protected final String paceText(double mps) {
        return paceC(mps);
    }

    protected String rightHudCaption() {
        return "TARGET /500";
    }

    /** Called every frame while racing, for subclasses that record the run or move their crews. */
    protected void onRaceTick(double time, double meters) {
    }

    /** Called once when the finish line is crossed. */
    protected void onRaceFinished(double time, boolean won) {
    }

    /** The crew furthest down the course: the one the HUD gap is measured to. */
    protected final int leadingCrew() {
        int best = 0;
        for (int i = 1; i < crewCount(); i++) {
            if (crewDistance(i) > crewDistance(best)) {
                best = i;
            }
        }
        return best;
    }

    /* ---------- water ---------- */

    private float laneCurrent(int l) {
        return CURRENT_MAX * currentAmp[l] * (float) Math.sin(sessionSeconds * (2 * Math.PI / 75.0) + currentSeed[l]);
    }

    private float laneWind(int l) {
        // One gust band drifting across the lanes: the 1.1 rad offset per lane is what makes it sweep.
        return WIND_MAX * (float) Math.sin(sessionSeconds * (2 * Math.PI / 38.0) + windSeed + l * 1.1);
    }

    private float laneBoost(int l) {
        return laneCurrent(l) + laneWind(l);
    }

    /** Boost at a lane position part-way through a lane change. */
    private float boostAt(float lanePos) {
        int a = Math.max(0, Math.min(LANES - 1, (int) Math.floor(lanePos)));
        int b = Math.min(LANES - 1, a + 1);
        float f = Math.max(0f, Math.min(1f, lanePos - a));
        return laneBoost(a) + (laneBoost(b) - laneBoost(a)) * f;
    }

    private static String boostText(float boost) {
        int tenths = Math.round(boost * 1000f);
        return BOOST_TEXT[Math.max(0, Math.min(100, tenths + 50))];
    }

    private float laneY(float lanePos, float waterTop, float waterBottom) {
        return waterTop + (waterBottom - waterTop) * (LANE_FIRST + LANE_STEP * lanePos);
    }

    /**
     * The water runs from under the HUD band to the near bank's crowd, which took over the flat
     * grass that used to fill the bottom third. Touch reads the same numbers, so a tap lands in
     * the lane it is drawn in.
     */
    private void layout(float h) {
        layTop = h * 0.30f;
        layBottom = Math.max(h * 0.62f, h - dp(118f));
    }

    /** Move into {@code lane}; a crew already there takes the one you left. */
    private void changeLane(int lane) {
        lane = Math.max(0, Math.min(LANES - 1, lane));
        if (lane == youLane || state == State.FINISHED) {
            return;
        }
        for (int i = 0; i < crewCount(); i++) {
            if (crewLane[i] == lane) {
                crewLane[i] = youLane;
                say(i, SAY_LANE, false);
            }
        }
        youLane = lane;
    }

    /* ---------- taunts ---------- */

    /** Shows a crew's line in a bubble over its boat. Passes may cut in; chatter waits its turn. */
    private void say(int crew, int event, boolean urgent) {
        if (crew < 0 || crew >= crewCount()) {
            return;
        }
        String line = taunt(crew, event);
        if (line == null) {
            return;
        }
        boolean busy = sessionSeconds < bubbleUntil;
        if (busy && !(urgent && sessionSeconds - lastTauntAt > 1.2)) {
            return;
        }
        if (!urgent && sessionSeconds - lastTauntAt < 5) {
            return;
        }
        bubble = line;
        bubbleCrew = crew;
        bubbleUntil = sessionSeconds + 2.8;
        lastTauntAt = sessionSeconds;
    }

    /* ---------- splits ---------- */

    private int splitCount() {
        return Math.min(MAX_SPLITS, raceMeters / 500);
    }

    /** Fastest crew time through marker k, or -1 if none has crossed it. */
    private double fastestCrewSplit(int k, int[] who) {
        double best = -1;
        for (int i = 0; i < crewCount(); i++) {
            double t = crewSplit[i][k];
            if (t >= 0 && (best < 0 || t < best)) {
                best = t;
                if (who != null) {
                    who[0] = i;
                }
            }
        }
        return best;
    }

    private final int[] whoScratch = new int[1];

    /** Rebuilds the text for split k after you or a crew crossed its marker. */
    private void rebuildSplit(int k) {
        if (k < 1 || k > splitCount() || youSplit[k] < 0) {
            return;
        }
        double seg = youSplit[k] - (k > 1 ? youSplit[k - 1] : 0);
        double crew = fastestCrewSplit(k, whoScratch);
        String delta;
        int color;
        if (crew < 0) {
            // No crew time here is one of two different things: you are genuinely first through the
            // marker, or the field started past it and never raced this one.
            boolean headStart = k < fieldFirstSplit;
            delta = headStart ? "HEAD START" : "LEAD";
            color = headStart ? DIM : ACCENT;
        } else {
            double d = youSplit[k] - crew;
            delta = String.format(java.util.Locale.US, "%s%.1f s", d <= 0 ? "−" : "+", Math.abs(d));
            color = d <= 0 ? ACCENT : BAD;
        }
        splitRows[k] = String.format(java.util.Locale.US, "%5d m   %s   %s", k * 500,
                PersonalBests.formatPace((float) seg), delta);
        splitRowColor[k] = color;
        if (k == splitBannerSplit && sessionSeconds < splitBannerUntil) {
            splitBannerSub = crew < 0
                    ? (k < fieldFirstSplit ? "THE FIELD STARTED PAST THIS MARKER" : "FIRST THROUGH THE MARKER")
                    : (youSplit[k] <= crew ? "AHEAD OF " : "BEHIND ") + crewName(whoScratch[0]) + " BY "
                    + String.format(java.util.Locale.US, "%.1f s", Math.abs(youSplit[k] - crew));
        }
    }

    /* ---------- input ---------- */

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            if (state == State.FINISHED) {
                // First tap opens the split-by-split page, the second starts the next race.
                if (finishPage == 0 && splitCount() >= 1) {
                    finishPage = 1;
                    analysisT = 0f;
                    replayT = 0;
                } else {
                    start();
                }
                page.hudNow();
                return true;
            }
            if (page.covers()) {
                return tapOverPage(event.getX(), event.getY()) || super.onTouchEvent(event);
            }
            // The handicap chip: tap to race level, tap again to put the stagger back.
            if (event.getY() < dp(42f) && Math.abs(event.getX() - getWidth() * 0.42f) < dp(80f)) {
                handicapOn = !handicapOn;
                // A recording's finish is solved from the head start, so it has to be solved again.
                syncHandicap();
                return true;
            }
            layout(getHeight());
            float waterTop = layTop;
            float waterBottom = layBottom;
            float y = event.getY();
            if (y > waterTop && y < waterBottom) {
                float pos = ((y - waterTop) / (waterBottom - waterTop) - LANE_FIRST) / LANE_STEP;
                changeLane(Math.round(pos));
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    /* ---------- the frame ---------- */

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        stepFrame(w, h, dt);
        if (page.covers()) {
            page.step();
            if (page.feedDue()) {
                page.feed(sceneState());
            }
            return;
        }
        drawFlat(c, w, h, dt);
    }

    /**
     * Everything the race does in one frame, in the order it has always been done, with nothing drawn:
     * it runs the same whether the 3D page or the old flat picture is on the screen. The flat picture's
     * own camera and strokes are stepped here too, so it can take over in any frame.
     */
    private void stepFrame(float w, float h, float dt) {
        // The race logic keeps the frame's own dt, exactly as before; only the drawing is clamped.
        float vdt = Math.min(Math.max(dt, 0f), 0.05f);
        int crews = Math.min(MAX_CREWS, crewCount());
        float speed = boat.value();
        ensureCourseLabels();

        // The handle sensor steers across lanes: a firm tilt moves one lane, then re-arms at centre.
        if (hasSteering()) {
            float s = steering();
            if (steerArmed && Math.abs(s) > 0.55f) {
                changeLane(youLane + (s > 0 ? 1 : -1));
                steerArmed = false;
            } else if (Math.abs(s) < 0.25f) {
                steerArmed = true;
            }
        }
        youLanePos += (youLane - youLanePos) * Math.min(1f, 3f * dt);
        for (int i = 0; i < crews; i++) {
            crewLanePos[i] += (crewLane[i] - crewLanePos[i]) * Math.min(1f, 3f * dt);
        }

        if (state == State.RACING) {
            stepRace(dt, crews, speed);
        }

        layout(h);
        float waterTop = layTop;
        float waterBottom = layBottom;
        double you = raceDistance();
        int lead = leadingCrew();
        double gap = raceDistance() - crewDistance(lead);

        // The line: a flash, a punch-in, the crowd up on its feet - and the result card waits a
        // beat so the crossing itself is seen.
        if (lastState == State.RACING && state == State.FINISHED) {
            finishShownAt = sessionSeconds + 1.1;
            flash = 1f;
            punchV += 2.2f;
            shake.kick(dp(9f));
            cheerBoost = 1f;
            callout = resultWon ? "WINNER!" : placeText(finishPlace) + " PLACE";
            calloutColor = resultWon ? WARN : BAD;
            calloutUntil = sessionSeconds + 1.2;
            page.event("line", finishPlace, resultWon ? 1 : 0);
            if (resultWon) {
                crowdConfetti(w, waterBottom, 70, youDrawX);
            }
        }
        lastState = state;
        if (calloutUntil != calloutShownUntil) {
            calloutShownUntil = calloutUntil;
            calloutAt = sessionSeconds;
        }

        updateCamera(w, vdt, crews, you, speed);
        float ppm = camPpm * (1f + punch);
        float L = BOAT_M * ppm;
        boatPx = L;
        float flowing = state == State.READY ? 0f : speed;
        streamPx = flowing * ppm;
        shake.step(vdt);
        flash = Math.max(0f, flash - vdt * 1.6f);
        cheerBoost = Math.max(0f, cheerBoost - vdt * 0.35f);
        leadPop = Math.max(0f, leadPop - vdt * 1.4f);
        for (int i = 0; i < crews; i++) {
            passPop[i] = Math.max(0f, passPop[i] - vdt * 1.6f);
        }

        // ---- Your stroke, as the boat feels it ----
        float ph = strokePhase();
        float moving = Math.min(1f, flowing / 2f);
        float wattsNow = status == null ? 0f : status.watts;
        float effortRaw = (float) Math.min(1.6, wattsNow / Math.max(1.0, profile.typicalWatts()));
        youDriveFx += (effortRaw - youDriveFx) * Math.min(1f, vdt * 2f);
        boolean drive = ph > lastPhase + 0.0005f || (ph >= 0.999f && inDrive);
        float laneYou = laneY(youLanePos, waterTop, waterBottom);
        float bowX = (float) (w * 0.5 + (you - camCentre) * ppm);
        // Forward on the drive, checked on the recovery: the boat moves against the water that the
        // camera holds steady, so the run of the boat is something you watch.
        youSurge += (L * SURGE * (ph - 0.4f) * moving - youSurge) * Math.min(1f, vdt * 14f);
        youTilt += (-3.2f * ph * moving - youTilt) * Math.min(1f, vdt * 10f);
        youDrawX = bowX + youSurge - L / 2f;
        youDrawY = laneYou + (float) Math.sin(sessionSeconds * 2.1) * dp(1.2f);
        lastYouX = youDrawX;
        lastYouY = youDrawY;
        if (drive && !inDrive && moving > 0.2f) {
            lastCatchAt = sessionSeconds;
            catchSplash(youDrawX, youDrawY, L, 0.7f + 0.6f * Math.min(1f, youDriveFx), 0xEEDDF2FF);
            page.event("catch", pullRatio());
        }
        if (!drive && inDrive && moving > 0.2f) {
            leavePuddles(you, youLanePos, 1f);
            page.event("release", pullRatio());
        }
        if (drive && moving > 0.2f && state != State.FINISHED) {
            bladeSpray(youDrawX, youDrawY, L, ph, vdt * 34f * (0.4f + Math.min(1.2f, youDriveFx)));
        }
        inDrive = drive;
        lastPhase = ph;
        if (youLanePrev >= 0f && Math.abs(youLanePrev - youLanePos) > 0.02f) {
            // Cutting across the water: spray off the side you are moving toward.
            float dir = youLane > youLanePos ? 1f : -1f;
            if (Math.random() < vdt * 30) {
                fx.spawn(youDrawX + (float) (Math.random() - 0.3) * L * 0.5f, youDrawY + dir * L * 0.08f,
                        -streamPx * 0.8f, dir * dp(60f) - dp(30f), 0.5f, dp(2.6f), 0xCCDDF2FF, true);
            }
        }
        youLanePrev = youLanePos;
        trailTick(MAX_CREWS, you, youLanePos, flowing, vdt);

        // ---- The crews, each rowing to its own rhythm ----
        for (int i = 0; i < crews; i++) {
            float cs = crewSpeed(i);
            float prevF = (float) frac(crewStrokeAngle[i] / (2 * Math.PI));
            if (cs > 0.3f) {
                crewStrokeAngle[i] += dt * 2 * Math.PI * crewStrokeRate(i) / 60.0;
            }
            float f = (float) frac(crewStrokeAngle[i] / (2 * Math.PI));
            float cph = crewPhase(f);
            crewPhasePrev[i] = cph;
            double d = crewDistance(i);
            float cbow = (float) (w * 0.5 + (d - camCentre) * ppm);
            float cmove = Math.min(1f, cs / 2f);
            crewSurge[i] += (L * SURGE * (cph - 0.4f) * cmove - crewSurge[i]) * Math.min(1f, vdt * 14f);
            crewX[i] = cbow + crewSurge[i] - L / 2f;
            float laneC = laneY(crewLanePos[i], waterTop, waterBottom);
            crewDrawY[i] = crewIsRecording(i)
                    ? laneC + (float) Math.sin(sessionSeconds * 1.6 + i * 2.0) * dp(1.4f)
                    : laneC + (float) Math.sin(sessionSeconds * 2.1 + i * 1.3) * dp(1.2f);
            boolean onScreen = crewX[i] > -L * 0.6f && crewX[i] < w + L * 0.6f;
            if (cs > 0.3f && onScreen && !crewIsRecording(i)) {
                if (f < prevF) {
                    catchSplash(crewX[i], crewDrawY[i], L, 0.7f, 0xCCDDF2FF);
                }
                if (prevF < 0.33f && f >= 0.33f) {
                    leavePuddles(d, crewLanePos[i], 0.85f);
                }
                if (f < 0.33f) {
                    bladeSpray(crewX[i], crewDrawY[i], L, cph, vdt * 16f);
                }
            }
            if (!crewIsRecording(i)) {
                trailTick(i, d, crewLanePos[i], cs, vdt);
            }
        }

        // ---- Who leads, and the moment that changes hands ----
        int leader = state != State.RACING ? 0 : gap >= 0 ? 1 : -1;
        if (state == State.RACING && lastLeader != 0 && leader != lastLeader && Math.abs(gap) > 0.5) {
            callout = leader > 0 ? "YOU TAKE THE LEAD!" : "YOU'VE BEEN PASSED";
            calloutColor = leader > 0 ? ACCENT : BAD;
            calloutUntil = sessionSeconds + 1.8;
            page.event("lead", leader);
            if (leader > 0) {
                fx.burst(youDrawX + L * 0.3f, youDrawY, 34, dp(220f), 0.9f, dp(3.4f), 0xFFF5C518, true);
                punchV += 1.4f;
                shake.kick(dp(5f));
                cheerBoost = 1f;
                leadPop = 1f;
                crowdConfetti(w, waterBottom, 34, youDrawX);
            } else {
                punchV -= 0.8f;
                shake.kick(dp(3.5f));
            }
        }
        if (state == State.RACING && Math.abs(gap) > 0.5) {
            lastLeader = leader;
        }
        float cheerTarget = sprinting ? 1f : state == State.RACING ? (gap >= 0 ? 1f : 0.25f)
                : state == State.FINISHED && resultWon ? 1f : 0.1f;
        cheer += (cheerTarget - cheer) * Math.min(1f, 2f * dt);
        fx.step(vdt, dp(260f));
        settleHud(dt);
    }

    /**
     * What drawing the panels used to move along the way: the hint about a faster lane, the sprint's
     * flash, the head start running up or down, the clocks of the two finish pages. The panels are drawn
     * a few times a second over the 3D page, so none of this can wait for them.
     */
    private void settleHud(float dt) {
        if (state != State.FINISHED) {
            stepLaneHint();
            handicapShown += (handicap() - handicapShown) * Math.min(1f, 4f * dt);
        }
        if (sprinting && state == State.RACING) {
            sprintFlash = Math.max(0f, sprintFlash - 0.02f);
        }
        boolean moving = sessionSeconds - calloutAt < 0.4 || sessionSeconds < calloutUntil;
        if (state == State.FINISHED && sessionSeconds >= finishShownAt) {
            moving = sessionSeconds - finishShownAt < 0.5;
            if (finishPage == 1) {
                moving = true;
                analysisT += dt;
                double total = Math.max(finishTime, analysisCrew >= 0 ? resultTime[analysisCrew] : finishTime);
                replayT += dt * 12.0;
                if (replayT > total + 1.6) {
                    replayT = 0;
                }
            } else if (recruited != null) {
                moving |= recruitAnim < 1;
                recruitAnim = Math.min(1.0, recruitAnim + dt * 0.7);
            }
        } else if (state != State.FINISHED) {
            lastLeader = state == State.READY ? 0 : lastLeader;
        }
        boolean live = sprinting || pushCrew >= 0 || laneHintSince >= 0;
        page.hudEvery(moving ? 50 : live ? 110 : 200);
    }

    /** Faster water than yours for three seconds: say so once a race. */
    private void stepLaneHint() {
        bestLane = 0;
        for (int l = 1; l < LANES; l++) {
            if (laneBoost(l) > laneBoost(bestLane)) {
                bestLane = l;
            }
        }
        bestWorthIt = bestLane != youLane && laneBoost(bestLane) - laneBoost(youLane) > 0.02f;
        if (bestWorthIt) {
            if (laneHintSince < 0) {
                laneHintSince = sessionSeconds;
            }
            if (!laneHintShown && sessionSeconds - laneHintSince > 3 && sessionSeconds > calloutUntil) {
                laneHintShown = true;
                callout = "FASTER WATER IN LANE " + (bestLane + 1) + " - TAP IT";
                calloutColor = ACCENT;
                calloutUntil = sessionSeconds + 2.6;
            }
        } else {
            laneHintSince = -1;
        }
    }

    /** The picture as it was before the 3D page, and still is if the page cannot run. */
    private void drawFlat(Canvas c, float w, float h, float dt) {
        float vdt = Math.min(Math.max(dt, 0f), 0.05f);
        int crews = Math.min(MAX_CREWS, crewCount());
        float speed = boat.value();
        float hudH = h * 0.30f;
        float waterTop = layTop;
        float waterBottom = layBottom;
        float bankTop = waterTop - dp(46f);
        double you = raceDistance();
        int lead = leadingCrew();
        double gap = raceDistance() - crewDistance(lead);
        float ppm = camPpm * (1f + punch);
        float L = boatPx;
        double leftM = camCentre - (w * 0.5) / ppm;
        float flowing = state == State.READY ? 0f : speed;
        float ph = lastPhase;
        float moving = Math.min(1f, flowing / 2f);
        float laneYou = laneY(youLanePos, waterTop, waterBottom);
        float crowdUp = Math.min(1f, cheer + cheerBoost);

        // ---- The world, under one camera ----
        c.drawColor(0xFF0A1522);
        c.save();
        c.translate(shake.dx, shake.dy);
        drawSky(c, w, bankTop, leftM, ppm);
        river.advance(flowing, dt, ppm);
        river.drawWater(c, waterTop, waterBottom, w);
        // The far bank streams a little faster than strict parallax would give it, so the speed
        // reads in the crowd and the trees as well as in the water.
        scenery.drawBank(c, w, bankTop, waterTop, leftM * 1.25, ppm, sessionSeconds, crowdUp);
        drawWaterLight(c, w, waterTop, waterBottom, laneYou);
        for (int b = 0; b < LANES; b++) {
            drawBuoyLine(c, w, laneY(b + 0.5f, waterTop, waterBottom), leftM, ppm);
        }
        scenery.drawWaterLife(c, w, waterTop, waterBottom, leftM, ppm, sessionSeconds);
        drawLaneWater(c, w, waterTop, waterBottom, leftM, ppm, dt);
        drawWakeTrails(c, w, L, waterTop, waterBottom, vdt);
        drawPuddles(c, w, L, waterTop, waterBottom, vdt);
        drawCourse(c, w, waterTop, waterBottom, ppm);

        int target = gapTarget(crews, you, w, L);
        if (target >= 0) {
            drawGapLines(c, target, L, waterTop, waterBottom);
        }

        // Boats far lane first, so a nearer boat's oars pass over a farther one's.
        int n = 0;
        for (int i = 0; i < crews; i++) {
            drawOrder[n++] = i;
        }
        drawOrder[n++] = -1;
        for (int a = 1; a < n; a++) {
            int v = drawOrder[a];
            float key = v < 0 ? youLanePos : crewLanePos[v];
            int b = a - 1;
            while (b >= 0 && (drawOrder[b] < 0 ? youLanePos : crewLanePos[drawOrder[b]]) > key) {
                drawOrder[b + 1] = drawOrder[b];
                b--;
            }
            drawOrder[b + 1] = v;
        }
        for (int k = 0; k < n; k++) {
            int i = drawOrder[k];
            if (i < 0) {
                drawBoatAt(c, -1, youDrawX, youDrawY, L, youTilt, 1f + 0.05f * ph * moving, ph, ACCENT,
                        flowing, false, vdt, gap >= 0 && state == State.RACING);
                continue;
            }
            if (crewX[i] < -L * 0.6f || crewX[i] > w + L * 0.6f) {
                continue;
            }
            float cs = crewSpeed(i);
            float cph = crewPhasePrev[i];
            float cm = Math.min(1f, cs / 2f);
            drawBoatAt(c, i, crewX[i], crewDrawY[i], L, -2.6f * cph * cm, 1f + 0.04f * cph * cm, cph,
                    crewColor(i), cs, crewIsRecording(i), vdt, false);
        }
        // Everything a label must keep off: each hull with its full oar sweep and bow wave.
        obN = 0;
        for (int i = 0; i < crews; i++) {
            addBoatObstacle(crewX[i], crewDrawY[i], L);
        }
        addBoatObstacle(youDrawX, youDrawY, L);
        drawLaunch(c, w, L, you, flowing, vdt, waterTop, waterBottom);
        river.bowSpray(youDrawX + L / 2f, youDrawY, flowing, dt);
        river.drawSpray(c);
        drawNearShore(c, w, h, waterBottom, leftM, ppm, youDrawX, crowdUp);
        fx.draw(c);
        if (target >= 0) {
            drawGapLabel(c, target, you, L, w, waterTop, waterBottom, vdt);
        }

        // Name plates trail each boat on its own lane line, like a broadcast tracker: clear of the
        // lanes either side, and never on top of the hull they name.
        float youTagY = youDrawY + dp(6f);
        float youWant = plateX(youDrawX, youTagY, L, youLabelW, w);
        youPlateAt = youPlateAt < -9000f || Math.abs(youWant - youPlateAt) > L * 1.5f
                ? youWant : youPlateAt + (youWant - youPlateAt) * Math.min(1f, vdt * 12f);
        float youTagX = youPlateAt;
        if (leadPop > 0f) {
            float s = 1f + 0.4f * leadPop;
            c.save();
            c.scale(s, s, youTagX, youTagY - dp(5f));
        }
        namePlate(c, youTagX, youTagY, youLabelW, 0xF00A1A1E, ACCENT, false);
        bold(c, "YOU", youTagX, youTagY, 13f, ACCENT, Paint.Align.CENTER);
        youLabelW = textPaint.measureText("YOU");
        if (leadPop > 0f) {
            c.restore();
        }
        addObstacle(youTagX - youLabelW / 2f - dp(10f), youTagY - dp(15f), youTagX + youLabelW / 2f + dp(10f),
                youTagY + dp(5f));
        for (int i = 0; i < crews; i++) {
            String tagText = crewLabel(i);
            float ly = crewDrawY[i] + dp(6f);
            float want = plateX(crewX[i], ly, L, crewLabelW[i], w);
            plateAt[i] = plateAt[i] < -9000f || Math.abs(want - plateAt[i]) > L * 1.5f
                    ? want : plateAt[i] + (want - plateAt[i]) * Math.min(1f, vdt * 12f);
            float lx = plateAt[i];
            int col = crewColor(i);
            boolean ghost = crewIsRecording(i);
            boolean pop = passPop[i] > 0f;
            if (pop) {
                float s = 1f + 0.35f * passPop[i];
                c.save();
                c.scale(s, s, lx, ly - dp(5f));
            }
            if (ghost) {
                // A recording's plate is see-through with a broken edge, like the boat it names.
                namePlate(c, lx, ly, crewLabelW[i], (0x2E << 24) | (col & 0x00FFFFFF), col, true);
            } else {
                namePlate(c, lx, ly, crewLabelW[i], 0xF00A111C, pop ? (passGood[i] ? ACCENT : BAD) : col, false);
            }
            label(c, tagText, lx, ly, 11f, ghost ? ghostInk(col) : col, Paint.Align.CENTER);
            crewLabelW[i] = dimPaint.measureText(tagText);
            if (pop) {
                c.restore();
            }
            addObstacle(lx - crewLabelW[i] / 2f - dp(10f), ly - dp(15f), lx + crewLabelW[i] / 2f + dp(10f), ly + dp(5f));
            float laneC = crewDrawY[i];
            if (crewX[i] + L / 2f < 0f || crewX[i] - L / 2f > w) {
                // Off the edge: an arrow says which way and how far.
                boolean right = crewX[i] > w;
                bold(c, arrow(right, Math.abs(crewDistance(i) - you)), right ? w - dp(14f) : dp(74f),
                        laneC - dp(22f), 14f, col, right ? Paint.Align.RIGHT : Paint.Align.LEFT);
            }
        }
        drawBubble(c, w, waterTop, waterBottom);
        drawMateBubble(c, youDrawX, youDrawY);
        c.restore();

        if (flash > 0f) {
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(((int) (150 * flash * flash) << 24) | 0x00FFFFFF);
            c.drawRect(0, waterTop - dp(60f), w, waterBottom, scenePaint);
        }
        drawLaneTags(c, waterTop, waterBottom);
        if (sessionSeconds < calloutUntil) {
            drawCallout(c, w, waterTop, waterBottom, vdt);
        }
        if (sprinting && state == State.RACING) {
            drawSprintWater(c, w, waterTop, waterBottom, speed);
        }

        drawHud(c, w, h, hudH, speed, gap, lead);
        drawRaceChips(c, w, dt);
        // Last in the HUD band, so nothing draws over a live push call.
        drawPush(c, w, hudH);

        // Progress bar along the top of the water.
        float pct = Math.max(0f, Math.min(1f, (float) (raceDistance() / raceMeters)));
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x66000000);
        c.drawRect(0, waterTop - dp(2f), w, waterTop + dp(2f), scenePaint);
        scenePaint.setColor(ACCENT);
        c.drawRect(0, waterTop - dp(2f), w * pct, waterTop + dp(2f), scenePaint);
        scenePaint.setColor(0x70FFFFFF);
        c.drawRect(0, waterTop - dp(2f), w * pct, waterTop - dp(1f), scenePaint);
        if (pct > 0f) {
            Fx.glow(c, w * pct, waterTop, dp(16f), 0xA035D0BA);
            scenePaint.setColor(0xFFE8FFFA);
            c.drawCircle(w * pct, waterTop, dp(3.5f), scenePaint);
        }

        if (state == State.FINISHED && sessionSeconds >= finishShownAt) {
            float in = (float) Math.min(1.0, (sessionSeconds - finishShownAt) / 0.45);
            float ease = 1f - (1f - in) * (1f - in) * (1f - in);
            overlayAlpha = (int) (255 * ease);
            if (finishPage == 1) {
                overlayAlpha = 255;
                drawSplitAnalysis(c, w, h, dt);
            } else {
                // The card drops in from above and settles.
                c.save();
                c.translate(0f, -(1f - ease) * h * 0.25f);
                drawFinish(c, w, h, dt);
                c.restore();
            }
            if (resultWon && finishPage == 0) {
                if (Math.random() < 0.8) {
                    fx.spawn((float) Math.random() * w, -dp(10f), (float) (Math.random() - 0.5) * dp(80f),
                            dp(40f), 3f, dp(3.5f), CONFETTI[(int) (Math.random() * CONFETTI.length)], true);
                }
                fx.draw(c);
            }
        }
    }

    /* ---------- what the 3D page is told (3.40) ---------- */

    private final StringBuilder sb = new StringBuilder(700);
    private int nameTurn;

    /** A number with at most {@code places} decimals, no garbage. */
    private StringBuilder num(double v, int places) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return sb.append('0');
        }
        long scale = 1;
        for (int i = 0; i < places; i++) {
            scale *= 10;
        }
        long n = Math.round(Math.abs(v) * scale);
        if (n == 0) {
            return sb.append('0');
        }
        if (v < 0) {
            sb.append('-');
        }
        sb.append(n / scale);
        long part = n % scale;
        if (part != 0) {
            sb.append('.');
            while (scale > 10 && part < scale / 10) {
                sb.append('0');
                scale /= 10;
            }
            while (part % 10 == 0) {
                part /= 10;
            }
            sb.append(part);
        }
        return sb;
    }

    private StringBuilder num(String key, double v, int places) {
        sb.append(",\"").append(key).append("\":");
        return num(v, places);
    }

    /** A line of speech or a name, safe inside the message. */
    private StringBuilder quoted(String s) {
        sb.append('"');
        for (int i = 0; i < s.length() && i < 60; i++) {
            char ch = s.charAt(i);
            if (ch == '"') {
                sb.append('\'');
            } else if (ch >= ' ' && ch != '\\') {
                sb.append(ch);
            }
        }
        return sb.append('"');
    }

    /**
     * One message to the page, about twenty a second: where every boat is, how fast it goes and where it is
     * in its stroke, the water of each lane, and what the race is doing. Names take turns, one a message, so
     * a page that has just opened knows them all in a few tenths of a second.
     */
    private CharSequence sceneState() {
        int crews = Math.min(MAX_CREWS, crewCount());
        double you = raceDistance();
        float flowing = state == State.READY ? 0f : boat.value();
        sb.setLength(0);
        sb.append("{\"m\":0");
        num("id", raceId, 0);
        num("R", raceMeters, 0);
        num("st", state == State.READY ? 0 : state == State.RACING ? 1 : 2, 0);
        num("s", sessionSeconds, 2);
        sb.append(",\"y\":[");
        num(you, 2).append(',');
        num(flowing, 2).append(',');
        num(youLanePos, 3).append(',');
        num(lastPhase, 3).append(',').append(pulling() ? 1 : 0).append(',');
        num(pullRatio(), 2).append(',').append(mates.size()).append(']');
        for (int i = 0; i < crews; i++) {
            float cs = crewSpeed(i);
            sb.append(i == 0 ? ",\"c\":[[" : ",[");
            num(crewDistance(i), 2).append(',');
            num(cs, 2).append(',');
            num(crewLanePos[i], 3).append(',');
            num(frac(crewStrokeAngle[i] / (2 * Math.PI)), 3).append(',');
            num(cs > 0.3f ? crewStrokeRate(i) : 0, 1).append(',').append(crewColor(i) & 0xFFFFFF).append(',');
            sb.append((crewIsRecording(i) ? 1 : 0) + (crewIsRival(i) ? 2 : 0) + (pushCrew == i ? 4 : 0)
                    + (crewFinish[i] >= 0 ? 8 : 0)).append(']');
        }
        sb.append(crews > 0 ? "]" : "").append(",\"w\":[");
        for (int l = 0; l < LANES; l++) {
            sb.append(l == 0 ? "" : ",");
            num(laneCurrent(l) * 1000, 0).append(',');
            num(laneWind(l) * 1000, 0);
        }
        sb.append(']');
        num("h", Math.min(1f, cheer + cheerBoost), 2);
        if (sprinting && state == State.RACING) {
            sb.append(",\"sp\":1");
        }
        if (state == State.FINISHED) {
            num("f", sessionSeconds < finishShownAt ? 0 : finishPage + 1, 0);
            num("pl", resultWon ? 1 : finishPlace, 0);
        }
        if (crews > 0) {
            nameTurn = (nameTurn + 1) % crews;
            sb.append(",\"n\":[").append(nameTurn).append(',');
            quoted(crewLabel(nameTurn)).append(']');
        }
        if (bubbleCrew >= 0 && bubbleCrew < crews && sessionSeconds < bubbleUntil && state != State.FINISHED) {
            sb.append(",\"b\":[").append(bubbleCrew).append(',');
            quoted(bubble).append(']');
        }
        if (!mates.isEmpty() && sessionSeconds < mateBubbleUntil && state != State.FINISHED) {
            sb.append(",\"o\":");
            quoted(mateBubble);
        }
        return sb.append('}');
    }

    /* ---------- the panels over the 3D page (3.40) ---------- */

    /*
     * Few, opaque and along the edges: the middle and the foot of the picture belong to the race. Nothing on
     * them is set under SMALL, which is 21 px on the tablet's 1896.
     */
    private static final float SMALL = 17f;
    private static final int PLATE = 0xE60D131D;
    /** The lane keys, bottom left: left, top, width of one, height, step, dp. */
    private static final float KEY_L = 12f;
    private static final float KEY_W = 98f;
    private static final float KEY_H = 92f;
    private static final float KEY_STEP = 104f;
    private static final float KEY_FOOT = 12f;
    /** The head-start key, right, under the standings and above the camera button. */
    private static final float HCP_R = 1896f - 1826f;
    private static final float HCP_W = 298f;
    private static final float HCP_T = 226f;
    private static final float HCP_H = 62f;
    private static final float FIELD_W = 356f;
    private final Paint plate = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String gapWords = "";
    private int gapWordsQ = -1;
    private String gapWordsWho = "";
    private boolean gapWordsAhead;

    /** A tap while the 3D page is the picture: the same two choices as on the flat one, on bigger keys. */
    private boolean tapOverPage(float x, float y) {
        float h = getHeight();
        if (y > h - dp(KEY_FOOT + KEY_H + 12f) && x < dp(KEY_L + KEY_STEP * LANES + 8f)) {
            changeLane((int) Math.floor((x - dp(KEY_L - 3f)) / dp(KEY_STEP)));
            page.hudNow();
            return true;
        }
        float hr = getWidth() - dp(HCP_R);
        if (x > hr - dp(HCP_W + 8f) && x < hr + dp(8f) && y > dp(HCP_T - 4f) && y < dp(HCP_T + HCP_H + 4f)) {
            handicapOn = !handicapOn;
            // A recording's finish is solved from the head start, so it has to be solved again.
            syncHandicap();
            page.hudNow();
            return true;
        }
        return false;
    }

    private void drawOverlay(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (state == State.FINISHED && sessionSeconds >= finishShownAt) {
            float in = (float) Math.min(1.0, (sessionSeconds - finishShownAt) / 0.35);
            float s = 0.86f + 0.14f * (1f - (1f - in) * (1f - in) * (1f - in));
            c.save();
            if (finishPage == 0 && in < 1f) {
                c.scale(s, s, dp(400f), h * 0.5f);
            }
            if (finishPage == 1) {
                overSplits(c, h);
            } else {
                overResult(c, h);
            }
            c.restore();
            return;
        }
        double you = raceDistance();
        int crews = Math.min(MAX_CREWS, crewCount());
        overPlace(c, you, crews);
        overCourse(c, you, crews);
        overField(c, w, you, crews);
        if (state != State.FINISHED) {
            overHeadStart(c, w);
            overLanes(c, h, crews);
        }
        overCalls(c, w);
    }

    /** The plate everything stands on: one dark, opaque, rounded rectangle with a thin edge. */
    private void plate(Canvas c, float l, float t, float r, float b, int fill, int edge, float stroke) {
        prect.set(l, t, r, b);
        plate.setStyle(Paint.Style.FILL);
        plate.setColor(fill);
        c.drawRoundRect(prect, dp(12f), dp(12f), plate);
        if (edge != 0) {
            plate.setStyle(Paint.Style.STROKE);
            plate.setStrokeWidth(dp(stroke));
            plate.setColor(edge);
            c.drawRoundRect(prect, dp(12f), dp(12f), plate);
            plate.setStyle(Paint.Style.FILL);
        }
    }

    /** Bold text no wider than {@code max}: shrunk a step at a time, never under SMALL. */
    private void boldFit(Canvas c, String s, float x, float y, float size, int color, Paint.Align align, float max) {
        while (true) {
            bold(c, "", x, y, size, color, align);
            if (size <= SMALL || textPaint.measureText(s) <= max) {
                break;
            }
            size -= 1f;
        }
        bold(c, s, x, y, size, color, align);
    }

    private void labelFit(Canvas c, String s, float x, float y, float size, int color, Paint.Align align, float max) {
        while (true) {
            label(c, "", x, y, size, color, align);
            if (size <= 14f || dimPaint.measureText(s) <= max) {
                break;
            }
            size -= 1f;
        }
        label(c, s, x, y, size, color, align);
    }

    /** Your place, the gap to the boat that matters, and that gap in boat lengths. */
    private void overPlace(Canvas c, double you, int crews) {
        float l = dp(12f);
        float r = dp(412f);
        if (state == State.READY) {
            boolean crew = !mateStrip.isEmpty();
            plate(c, l, dp(12f), r, dp(crew ? 142f : 114f), PLATE, 0, 0f);
            bold(c, "TAKE A STROKE", l + dp(18f), dp(60f), 32f, TEXT, Paint.Align.LEFT);
            label(c, "THE CLOCK STARTS WHEN YOU DO", l + dp(18f), dp(94f), SMALL, DIM, Paint.Align.LEFT);
            if (crew) {
                labelFit(c, mateStrip, l + dp(18f), dp(124f), SMALL, ACCENT, Paint.Align.LEFT, dp(364f));
            }
            return;
        }
        int place = 1;
        for (int i = 0; i < crews; i++) {
            if (crewDistance(i) > you) {
                place++;
            }
        }
        int lead = leadingCrew();
        double gap = you - crewDistance(lead);
        int col = gap >= 0 ? ACCENT : BAD;
        plate(c, l, dp(12f), r, dp(138f), PLATE, 0, 0f);
        plate.setColor(col);
        prect.set(l, dp(26f), l + dp(6f), dp(124f));
        c.drawRoundRect(prect, dp(3f), dp(3f), plate);
        bold(c, placeText(place), l + dp(22f), dp(76f), 54f, TEXT, Paint.Align.LEFT);
        boldFit(c, signedM(gap), r - dp(16f), dp(72f), 44f, col, Paint.Align.RIGHT, dp(210f));
        int q = (int) Math.min(LENGTHS.length - 1, Math.round(Math.abs(gap) / BOAT_M * 4));
        String who = crewName(lead);
        if (q != gapWordsQ || gapWordsWho != who || gapWordsAhead != gap >= 0) {
            gapWordsQ = q;
            gapWordsWho = who;
            gapWordsAhead = gap >= 0;
            gapWords = q == 0 ? "LEVEL WITH " + who
                    : LENGTHS[q] + (q == LENGTHS.length - 1 ? "+" : "") + (gap >= 0 ? " AHEAD OF " : " BEHIND ") + who;
        }
        labelFit(c, gapWords, l + dp(22f), dp(116f), 19f, TEXT, Paint.Align.LEFT, dp(366f));
    }

    /** The course as a line with every boat on it, what is left of it, and the race clock; then the sprint. */
    private void overCourse(Canvas c, double you, int crews) {
        float l = dp(430f);
        float r = dp(1200f);
        boolean sprint = sprinting && state == State.RACING;
        float foot = dp(sprint ? 128f : 68f);
        plate(c, l, dp(12f), r, foot, PLATE, sprint ? 0xFFF5C518 : 0, 3f);
        double left = Math.max(0, raceMeters - you);
        bold(c, plainM(left), l + dp(18f), dp(50f), 26f, sprint ? WARN : TEXT, Paint.Align.LEFT);
        label(c, "TO GO", l + dp(118f), dp(49f), SMALL, DIM, Paint.Align.LEFT);
        bold(c, clockC(raceTime()), r - dp(18f), dp(50f), 26f, TEXT, Paint.Align.RIGHT);
        float x0 = l + dp(206f);
        float x1 = r - dp(112f);
        float y = dp(40f);
        plate.setColor(0xFF31425A);
        prect.set(x0, y - dp(3f), x1, y + dp(3f));
        c.drawRoundRect(prect, dp(3f), dp(3f), plate);
        for (int k = 1; k * 500 < raceMeters; k++) {
            float x = x0 + (x1 - x0) * k * 500f / raceMeters;
            plate.setColor(0xFF8FA2BC);
            c.drawRect(x - dp(1.5f), y - dp(9f), x + dp(1.5f), y + dp(9f), plate);
        }
        plate.setColor(0xFFF5C518);
        c.drawRect(x1 - dp(2f), y - dp(16f), x1 + dp(2f), y + dp(16f), plate);
        for (int i = 0; i < crews; i++) {
            mark(c, x0 + (x1 - x0) * (float) Math.max(0, Math.min(1, crewDistance(i) / raceMeters)), y, dp(7f),
                    crewColor(i));
        }
        mark(c, x0 + (x1 - x0) * (float) Math.max(0, Math.min(1, you / raceMeters)), y, dp(10f), ACCENT);
        if (sprint) {
            float speed = boat.value();
            double lo = profile.typicalSpeed();
            double hi = profile.highSpeed() * 1.03;
            float fill = (float) Math.max(0, Math.min(1, (speed - lo) / Math.max(0.1, hi - lo)));
            meter(c, l + dp(18f), dp(84f), l + dp(300f), dp(108f), fill,
                    fill >= 1f ? 0xFFF5C518 : fill > 0.5f ? 0xFF35D0BA : 0xFF6F8CFF);
            boldFit(c, sprintAim(fill, hi), l + dp(318f), dp(105f), 24f, TEXT, Paint.Align.LEFT, r - l - dp(334f));
        }
    }

    private void mark(Canvas c, float x, float y, float r, int color) {
        plate.setColor(0xFF0D131D);
        c.drawCircle(x, y, r + dp(2.5f), plate);
        plate.setColor(color);
        c.drawCircle(x, y, r, plate);
    }

    private void meter(Canvas c, float l, float t, float r, float b, float fill, int color) {
        float rad = (b - t) / 2f;
        plate.setColor(0xFF2A394E);
        prect.set(l, t, r, b);
        c.drawRoundRect(prect, rad, rad, plate);
        if (fill > 0.02f) {
            plate.setColor(color);
            prect.set(l, t, l + Math.max(2 * rad, (r - l) * fill), b);
            c.drawRoundRect(prect, rad, rad, plate);
        }
    }

    /** The one boat in reach over the last 250 m, or your own top speed to go past. */
    private String sprintAim(float fill, double hi) {
        double you = raceDistance();
        int ahead = -1;
        int behind = -1;
        for (int i = 0; i < crewCount(); i++) {
            double g = crewDistance(i) - you;
            if (g >= 0 && crewFinish[i] < 0 && (ahead < 0 || g < crewDistance(ahead) - you)) {
                ahead = i;
            } else if (g < 0 && (behind < 0 || g > crewDistance(behind) - you)) {
                behind = i;
            }
        }
        if (ahead >= 0 && crewDistance(ahead) - you < 40) {
            return sprintTarget(ahead, true, crewDistance(ahead) - you);
        }
        if (ahead < 0 && behind >= 0 && you - crewDistance(behind) < 30) {
            return sprintTarget(behind, false, you - crewDistance(behind));
        }
        return fill >= 1f ? "FLAT OUT!" : pushPast(hi);
    }

    /** The field in order with each gap to you, the pace to beat, and your last two splits against the fastest. */
    private void overField(Canvas c, float w, double you, int crews) {
        float l = w - dp(12f + FIELD_W);
        float r = w - dp(12f);
        for (int i = 0; i < crews; i++) {
            order[i] = i;
        }
        for (int i = 1; i < crews; i++) {
            int v = order[i];
            int j = i - 1;
            while (j >= 0 && crewDistance(order[j]) < crewDistance(v)) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = v;
        }
        int splits = state == State.READY ? 0 : Math.min(2, Math.min(youNextSplit - 1, splitCount()));
        boolean pips = state == State.READY;
        float rows = 30f * (crews + 1);
        float foot = 12f + 8f + rows + 28f + (pips ? 56f : splits * 26f) + 8f;
        plate(c, l, dp(12f), r, dp(foot), PLATE, 0, 0f);
        int row = 1;
        boolean youDrawn = false;
        for (int k = 0; k <= crews; k++) {
            float y = dp(12f + 2f + 30f * row);
            if (!youDrawn && (k == crews || you >= crewDistance(order[k]))) {
                plate.setColor(0x5035D0BA);
                prect.set(l + dp(6f), y - dp(23f), r - dp(6f), y + dp(6f));
                c.drawRoundRect(prect, dp(6f), dp(6f), plate);
                bold(c, YOU_ROW[Math.min(YOU_ROW.length - 1, row - 1)], l + dp(16f), y, 19f, TEXT, Paint.Align.LEFT);
                youDrawn = true;
                row++;
                k--;
                continue;
            }
            if (k == crews) {
                break;
            }
            int i = order[k];
            double g = crewDistance(i) - you;
            boldFit(c, standRow(row, i), l + dp(16f), y, 19f, crewColor(i), Paint.Align.LEFT, dp(225f));
            bold(c, signedM(g), r - dp(16f), y, 19f, TEXT, Paint.Align.RIGHT);
            row++;
        }
        float y = dp(12f + 6f + rows + 24f);
        labelFit(c, rightHudCaption(), l + dp(16f), y, SMALL, DIM, Paint.Align.LEFT, dp(230f));
        bold(c, rightHudValue(), r - dp(16f), y, 18f, TEXT, Paint.Align.RIGHT);
        if (pips) {
            drawPips(c, (l + r) / 2f, y + dp(26f), dp(7f), dp(20f), SMALL);
            labelFit(c, seriesLine, (l + r) / 2f, y + dp(56f), SMALL,
                    seriesDecided ? (seriesYou >= 2 ? ACCENT : BAD) : TEXT, Paint.Align.CENTER, dp(FIELD_W - 24f));
        }
        for (int k = 0; k < splits; k++) {
            int s = youNextSplit - splits + k;
            if (splitRows[s] != null) {
                labelFit(c, splitRows[s].trim(), l + dp(16f), y + dp(26f * (k + 1)), SMALL,
                        splitRowColor[s] == DIM ? TEXT : splitRowColor[s], Paint.Align.LEFT, dp(FIELD_W - 32f));
            }
        }
    }

    /** YOU, three pips each, FIELD. */
    private void drawPips(Canvas c, float cx, float y, float rad, float step, float size) {
        label(c, "YOU", cx - step * 3.4f, y + rad, size, TEXT, Paint.Align.RIGHT);
        label(c, "FIELD", cx + step * 3.4f, y + rad, size, TEXT, Paint.Align.LEFT);
        for (int k = 0; k < 3; k++) {
            for (int side = 0; side < 2; side++) {
                boolean won = side == 0 ? k < seriesYou : k < seriesThem;
                boolean pop = state == State.FINISHED && seriesPipPop == k && (side == 0) == seriesPipMine && won;
                plate.setColor(won ? side == 0 ? ACCENT : BAD : 0xFF3A4A60);
                c.drawCircle(cx + (side == 0 ? -1 : 1) * (dp(12f) + step * (side == 0 ? 2 - k : k)), y,
                        pop ? rad * 1.35f : rad, plate);
            }
        }
    }

    private void overHeadStart(Canvas c, float w) {
        float r = w - dp(HCP_R);
        float l = r - dp(HCP_W);
        plate(c, l, dp(HCP_T), r, dp(HCP_T + HCP_H), handicapOn ? 0xF0123A3E : PLATE,
                handicapOn ? 0xFF35D0BA : 0xFF66788F, 2f);
        String v = !handicapOn ? "LEVEL" : signedM(handicapShown);
        boldFit(c, v, l + dp(14f), dp(HCP_T + 41f), 27f, TEXT, Paint.Align.LEFT, dp(106f));
        label(c, handicapOn ? handicap() >= 0 ? "FIELD'S START" : "FIELD BEHIND" : "START", l + dp(128f), dp(HCP_T + 26f),
                16f, TEXT, Paint.Align.LEFT);
        label(c, handicapOn ? "TAP FOR LEVEL" : "TAP TO CHANGE", l + dp(128f), dp(HCP_T + 51f), 16f, 0xFFB9C7D8,
                Paint.Align.LEFT);
    }

    /** Four keys, left to right as the lanes lie ahead of you: each lane's water, and whose lane it is. */
    private void overLanes(Canvas c, float h, int crews) {
        float t = h - dp(KEY_FOOT + KEY_H);
        for (int l = 0; l < LANES; l++) {
            float x = dp(KEY_L + KEY_STEP * l);
            boolean mine = l == youLane;
            boolean best = bestWorthIt && l == bestLane;
            boolean beat = best && Math.sin(sessionSeconds * 7) > -0.2;
            plate(c, x, t, x + dp(KEY_W), t + dp(KEY_H), mine ? 0xF0123A3E : PLATE,
                    beat ? 0xFFF5C518 : mine ? 0xFF35D0BA : 0xFF3A4A60, best ? 5f : mine ? 3f : 2f);
            float b = laneBoost(l);
            label(c, LANE_NAME[l], x + dp(KEY_W / 2f), t + dp(29f), 16f, TEXT, Paint.Align.CENTER);
            bold(c, boostText(b), x + dp(KEY_W / 2f), t + dp(61f), 22f, b >= 0 ? 0xFF5FE8D2 : 0xFFFF8A80,
                    Paint.Align.CENTER);
            int who = 0;
            for (int i = 0; i < crews; i++) {
                if (crewLane[i] == l) {
                    who = crewColor(i);
                }
            }
            if (mine || who != 0) {
                plate.setColor(mine ? ACCENT : who);
                prect.set(x + dp(14f), t + dp(74f), x + dp(KEY_W - 14f), t + dp(81f));
                c.drawRoundRect(prect, dp(3.5f), dp(3.5f), plate);
            }
        }
    }

    /** One place for everything the race calls out, under the course: the call itself, then the push or the split. */
    private void overCalls(Canvas c, float w) {
        float cx = w / 2f;
        float y = dp(sprinting && state == State.RACING ? 142f : 82f);
        if (sessionSeconds < calloutUntil) {
            float age = (float) Math.max(0, sessionSeconds - calloutAt);
            float s = 1f + 0.35f * (float) Math.exp(-age * 9f);
            bold(c, "", 0f, 0f, 34f, calloutColor, Paint.Align.CENTER);
            float half = textPaint.measureText(callout) / 2f + dp(26f);
            c.save();
            c.scale(s, s, cx, y + dp(30f));
            plate(c, cx - half, y, cx + half, y + dp(60f), 0xF20D131D, calloutColor, 3f);
            bold(c, callout, cx, y + dp(43f), 34f, calloutColor == BAD ? 0xFFFF8A80 : calloutColor, Paint.Align.CENTER);
            c.restore();
            y += dp(70f);
        }
        if (state != State.RACING) {
            return;
        }
        if (pushCrew >= 0) {
            int crew = Math.min(pushCrew, crewCount() - 1);
            float left = (float) Math.max(0, pushUntil - sessionSeconds);
            float avg = pushTime > 0.3 ? (float) (pushSum / pushTime) : 0f;
            float fill = Math.max(0f, Math.min(1f, (float) ((avg / pushBase - 1.0) / 0.04)));
            float half = dp(270f);
            plate(c, cx - half, y, cx + half, y + dp(98f), 0xF20D131D, crewColor(crew), 3f);
            boldFit(c, pushTitle, cx, y + dp(31f), 22f, TEXT, Paint.Align.CENTER, half * 2f - dp(30f));
            meter(c, cx - half + dp(24f), y + dp(43f), cx + half - dp(24f), y + dp(63f), fill,
                    fill >= 1f ? 0xFF35D0BA : fill > 0.4f ? 0xFFF5C518 : 0xFFF0655D);
            label(c, fill >= 1f ? "THAT'S IT - HOLD IT" : liftText(Math.round(left)), cx, y + dp(88f), SMALL, TEXT,
                    Paint.Align.CENTER);
        } else if (sessionSeconds < pushResultUntil) {
            pill(c, pushResult, cx, y, 24f, pushResultGood ? ACCENT : 0xFFFF8A80);
        } else if (sessionSeconds < splitBannerUntil && !sprinting) {
            float half = dp(300f);
            plate(c, cx - half, y, cx + half, y + dp(76f), 0xF20D131D, 0xFFF5C518, 2f);
            boldFit(c, splitBanner, cx, y + dp(35f), 26f, WARN, Paint.Align.CENTER, half * 2f - dp(30f));
            labelFit(c, splitBannerSub, cx, y + dp(63f), SMALL, TEXT, Paint.Align.CENTER, half * 2f - dp(30f));
        }
    }

    private void pill(Canvas c, String s, float cx, float y, float size, int color) {
        bold(c, "", 0f, 0f, size, color, Paint.Align.CENTER);
        float half = textPaint.measureText(s) / 2f + dp(22f);
        plate(c, cx - half, y, cx + half, y + dp(50f), 0xF20D131D, color, 2f);
        bold(c, s, cx, y + dp(35f), size, color, Paint.Align.CENTER);
    }

    /** The result on the left; the boats, the bank and the confetti keep the right. */
    private void overResult(Canvas c, float h) {
        float l = dp(24f);
        float r = dp(800f);
        float cx = (l + r) / 2f;
        float max = r - l - dp(48f);
        int crews = Math.min(MAX_CREWS, crewCount());
        int col = resultWon ? ACCENT : BAD;
        plate(c, l, dp(20f), r, h - dp(20f), 0xF20D131D, col, 3f);
        boldFit(c, resultTitle, cx, dp(74f), 32f, resultWon ? ACCENT : 0xFFFF8A80, Paint.Align.CENTER, max);
        bold(c, clockC(finishTime), cx, dp(150f), 68f, TEXT, Paint.Align.CENTER);
        labelFit(c, resultMargin, cx, dp(186f), 18f, 0xFFB9C7D8, Paint.Align.CENTER, max);
        float y = dp(222f);
        for (int i = 0; i < crews && crews > 1; i++) {
            labelFit(c, resultRows[i], cx, y, 19f, crewColor(i), Paint.Align.CENTER, max);
            y += dp(30f);
        }
        if (!resultSplits.isEmpty()) {
            labelFit(c, resultSplits, cx, y + dp(4f), 18f, WARN, Paint.Align.CENTER, max);
            y += dp(34f);
        }
        if (newBest) {
            bold(c, "NEW PERSONAL BEST", cx, y + dp(6f), 24f, WARN, Paint.Align.CENTER);
            y += dp(36f);
        } else if (!finishBest.isEmpty()) {
            label(c, finishBest, cx, y + dp(4f), 18f, 0xFFB9C7D8, Paint.Align.CENTER);
            y += dp(32f);
        }
        if (!resultQuote.isEmpty()) {
            labelFit(c, resultQuote, cx, y + dp(4f), 18f, TEXT, Paint.Align.CENTER, max);
        }
        float sy = h - dp(306f);
        plate.setColor(0xFF31425A);
        c.drawRect(l + dp(60f), sy - dp(26f), r - dp(60f), sy - dp(24f), plate);
        drawPips(c, cx, sy + dp(4f), dp(11f), dp(30f), 20f);
        boldFit(c, seriesLine, cx, sy + dp(50f), seriesJustDecided() ? 26f : 21f,
                seriesDecided ? (seriesYou >= 2 ? ACCENT : 0xFFFF8A80) : WARN, Paint.Align.CENTER, max);
        nextRaceText();
        labelFit(c, finishHcp, cx, sy + dp(88f), 18f, TEXT, Paint.Align.CENTER, max);
        if (pushesCalled > 0) {
            label(c, finishPushes, cx, sy + dp(120f), 18f, pushesAnswered * 2 >= pushesCalled ? ACCENT : 0xFFFF8A80,
                    Paint.Align.CENTER);
        }
        if (recruited != null) {
            float ease = (float) (1 - Math.pow(1 - recruitAnim, 3));
            bold(c, "", 0f, 0f, 25f, ACCENT, Paint.Align.CENTER);
            float half = textPaint.measureText(finishRecruit) / 2f;
            plate.setColor(MATE_COLORS[(mates.size() - 1) % MATE_COLORS.length]);
            c.drawCircle(cx - half - dp(24f) - dp(120f) * (1f - ease),
                    sy + dp(170f) - (float) Math.abs(Math.sin(recruitAnim * Math.PI)) * dp(26f), dp(13f), plate);
            bold(c, finishRecruit, cx, sy + dp(179f), 25f, ACCENT, Paint.Align.CENTER);
        }
        bold(c, splitCount() >= 1 ? "TAP FOR THE SPLIT-BY-SPLIT" : "TAP TO ROW AGAIN", cx, h - dp(44f), 20f, 0xFFB9C7D8,
                Paint.Align.CENTER);
    }

    /** Every 500 m against the reference crew, and the replay under it. */
    private void overSplits(Canvas c, float h) {
        float l = dp(24f);
        float r = dp(1180f);
        float cx = (l + r) / 2f;
        plate(c, l, dp(20f), r, h - dp(20f), 0xF20D131D, 0xFF3A4A60, 2f);
        String who = analysisCrew >= 0 ? crewName(analysisCrew) : "THE FIELD";
        boldFit(c, "SPLIT BY SPLIT  vs  " + who, cx, dp(66f), 28f, ACCENT, Paint.Align.CENTER, r - l - dp(60f));
        labelFit(c, String.format(java.util.Locale.US, "%d m  ·  %s  ·  yours %s, theirs %s", raceMeters,
                        handicapOn ? "head start " + Math.round(handicap()) + " m" : "level start",
                        clockC(finishTime), analysisCrew >= 0 ? clockC(resultTime[analysisCrew]) : "--:--"),
                cx, dp(98f), 18f, 0xFFB9C7D8, Paint.Align.CENTER, r - l - dp(60f));
        int n = splitCount();
        float top = dp(136f);
        float rowH = Math.min(dp(66f), dp(360f) / Math.max(1, n));
        float mid = l + dp(800f);
        float yoursX = l + dp(270f);
        float theirsX = l + dp(450f);
        label(c, "YOURS", yoursX, top, 16f, 0xFFB9C7D8, Paint.Align.RIGHT);
        label(c, "THEIRS", theirsX, top, 16f, 0xFFB9C7D8, Paint.Align.RIGHT);
        label(c, "LOST", mid - dp(40f), top, 16f, 0xFFB9C7D8, Paint.Align.RIGHT);
        label(c, "TAKEN", mid + dp(40f), top, 16f, 0xFFB9C7D8, Paint.Align.LEFT);
        plate.setColor(0xFF4A5C76);
        c.drawRect(mid - dp(1f), top + dp(12f), mid + dp(1f), top + rowH * n + dp(12f), plate);
        for (int k = 1; k <= n; k++) {
            float reveal = Math.max(0f, Math.min(1f, (analysisT - 0.13f * (k - 1)) * 3.5f));
            if (reveal <= 0f) {
                continue;
            }
            float y = top + rowH * k + dp(2f);
            double yours = youSplit[k] >= 0 ? youSplit[k] - (k > 1 ? youSplit[k - 1] : 0) : -1;
            double theirs = analysisCrew >= 0 && !analysisPreStart[k]
                    ? analysisSplit[k] - (k > 1 ? analysisSplit[k - 1] : 0) : -1;
            label(c, plainM(k * 500), l + dp(130f), y, 18f, 0xFFB9C7D8, Paint.Align.RIGHT);
            bold(c, yours > 0 ? PersonalBests.formatPace((float) yours) : "--:--", yoursX, y, 21f, TEXT,
                    Paint.Align.RIGHT);
            String their = analysisCrew < 0 ? "--:--" : analysisPreStart[k] ? "HEAD START"
                    : theirs > 0 ? PersonalBests.formatPace((float) theirs) + (analysisProjected[k] ? "~" : "") : "--:--";
            label(c, their, theirsX, y, analysisPreStart[k] ? 16f : 20f,
                    analysisCrew >= 0 && !analysisPreStart[k] ? crewColor(analysisCrew) : 0xFFB9C7D8, Paint.Align.RIGHT);
            if (yours <= 0 || theirs <= 0) {
                continue;
            }
            float d = (float) (theirs - yours);            // positive: you took time out of them
            float len = Math.min(dp(210f), Math.abs(d) * dp(34f)) * reveal;
            plate.setColor(d >= 0 ? 0xFF35D0BA : 0xFFF0655D);
            prect.set(d >= 0 ? mid : mid - len, y - dp(17f), d >= 0 ? mid + len : mid, y + dp(1f));
            c.drawRect(prect, plate);
            if (reveal > 0.6f) {
                label(c, String.format(java.util.Locale.US, "%s%.1f s", d >= 0 ? "+" : "−", Math.abs(d)),
                        d >= 0 ? mid + len + dp(10f) : mid - len - dp(10f), y, 18f, d >= 0 ? ACCENT : 0xFFFF8A80,
                        d >= 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
            }
        }
        float y = top + rowH * n + dp(42f);
        labelFit(c, analysisWon, cx, y, 18f, ACCENT, Paint.Align.CENTER, r - l - dp(60f));
        labelFit(c, analysisLost, cx, y + dp(28f), 18f, 0xFFFF8A80, Paint.Align.CENTER, r - l - dp(60f));

        // The two boats down the course again, twelve times faster.
        float ry = h - dp(118f);
        float x0 = l + dp(50f);
        float x1 = r - dp(50f);
        double crewT = analysisCrew >= 0 ? resultTime[analysisCrew] : finishTime;
        double youM = replayMetres(youSplit, 0, finishTime, replayT);
        double crewM = analysisCrew >= 0 ? replayMetres(analysisSplit, handicap(), crewT, replayT) : 0;
        label(c, "REPLAY  12x", x0, ry - dp(40f), 16f, 0xFFB9C7D8, Paint.Align.LEFT);
        bold(c, String.format(java.util.Locale.US, "%s   %s", clockC(replayT), signedM(youM - crewM)), x1, ry - dp(40f), 20f,
                youM >= crewM ? ACCENT : 0xFFFF8A80, Paint.Align.RIGHT);
        plate.setColor(0xFF31425A);
        prect.set(x0, ry - dp(3f), x1, ry + dp(3f));
        c.drawRoundRect(prect, dp(3f), dp(3f), plate);
        for (int k = 1; k <= n; k++) {
            float x = x0 + (x1 - x0) * (k * 500f / raceMeters);
            plate.setColor(k * 500 == raceMeters ? 0xFFF5C518 : 0xFF8FA2BC);
            c.drawRect(x - dp(1.5f), ry - dp(12f), x + dp(1.5f), ry + dp(12f), plate);
        }
        if (analysisCrew >= 0) {
            mark(c, x0 + (x1 - x0) * (float) Math.min(1, crewM / raceMeters), ry, dp(9f), crewColor(analysisCrew));
        }
        mark(c, x0 + (x1 - x0) * (float) Math.min(1, youM / raceMeters), ry, dp(12f), ACCENT);
        bold(c, "TAP TO ROW AGAIN", cx, h - dp(44f), 20f, 0xFFB9C7D8, Paint.Align.CENTER);
    }

    /* ---------- the 3.27.0 camera and the motion on the water ---------- */

    /**
     * A broadcast camera: frames you and every crew within {@link #FRAME_METRES}, zooming in while
     * the race is tight and out when someone breaks away, with a little look-ahead at speed. It is
     * held as an offset from your bow so following you never lags; only the framing eases. Purely
     * visual - nothing in the race reads it.
     */
    private void updateCamera(float w, float dt, int crews, double you, float speed) {
        double lo = you - BOAT_M;
        double hi = you;
        for (int i = 0; i < crews; i++) {
            double d = crewDistance(i);
            if (Math.abs(d - you) < FRAME_METRES) {
                lo = Math.min(lo, d - BOAT_M);
                hi = Math.max(hi, d);
            }
        }
        double spanM = hi - lo + 12.0;
        float max = dp(PPM_MAX) * (sprinting ? 1.06f : 1f);
        float target = (float) Math.max(dp(PPM_MIN), Math.min(max, w * 0.92 / spanM));
        double centre = (lo + hi) * 0.5 + Math.min(2.5, speed * 0.5);
        double room = w * 0.5 / target * 0.62;
        double youMid = you - BOAT_M * 0.5;
        centre = Math.max(youMid - room, Math.min(youMid + room, centre));
        double off = centre - you;
        if (camPpm <= 0f || w != w0) {
            w0 = w;
            camPpm = target;
            camOff = off;
        }
        camOff += (off - camOff) * Math.min(1.0, dt * 1.2);
        camPpm += (target - camPpm) * Math.min(1f, dt * 0.9f);
        // The punch: a damped spring, so an event zooms in, overshoots a touch and settles.
        float acc = -70f * punch - 11f * punchV;
        punchV += acc * dt;
        punch += punchV * dt;
        punch = Math.max(-0.12f, Math.min(0.25f, punch));
        camCentre = you + camOff;
    }

    private float sxM(double metres, float w, float ppm) {
        return (float) (w * 0.5 + (metres - camCentre) * ppm);
    }

    /** A rival's stroke from its own clock: a third of the cycle driving, two thirds recovering. */
    private static float crewPhase(float f) {
        if (f < 0.33f) {
            float u = f / 0.33f;
            return u * u * (3f - 2f * u);
        }
        float u = (f - 0.33f) / 0.67f;
        return 1f - u * u * (3f - 2f * u);
    }

    /** Where a blade tip is, in boat space, at stroke {@code s}: RiverRenderer's own oar geometry. */
    private static float tipX(float s, float len) {
        double a = Math.toRadians(55 - 95 * s);
        return -len * 0.025f + (float) Math.sin(a) * len * 0.46f;
    }

    private static float tipY(float s, float len) {
        double a = Math.toRadians(55 - 95 * s);
        return (len * 0.121f + (float) Math.cos(a) * 0.55f * len * 0.46f) * SQUASH;
    }

    /** White water thrown up as both blades go in. */
    private void catchSplash(float cx, float cy, float len, float power, int col) {
        float tx = cx + tipX(0.02f, len);
        float ty = tipY(0.02f, len);
        int count = (int) (7 + 8 * power);
        for (int side = -1; side <= 1; side += 2) {
            for (int k = 0; k < count; k++) {
                fx.spawn(tx + (float) (Math.random() - 0.5) * len * 0.06f, cy + side * ty,
                        -streamPx * 0.85f + (float) (Math.random() - 0.5) * dp(70f),
                        -dp(50f) - (float) Math.random() * dp(90f) * power, 0.75f,
                        dp(2.4f) + (float) Math.random() * dp(2f), col, true);
            }
        }
    }

    /** Spray off the blades as they are pulled through, thicker the harder the drive. */
    private void bladeSpray(float cx, float cy, float len, float s, float expected) {
        int count = (int) expected + (Math.random() < expected - (int) expected ? 1 : 0);
        for (int k = 0; k < count; k++) {
            int side = (k & 1) == 0 ? 1 : -1;
            fx.spawn(cx + tipX(s, len) + (float) (Math.random() - 0.5) * len * 0.04f,
                    cy + side * tipY(s, len), -streamPx * 0.9f - dp(40f) - (float) Math.random() * dp(60f),
                    -dp(30f) - (float) Math.random() * dp(50f), 0.55f, dp(2f) + (float) Math.random() * dp(1.5f),
                    0xBFDCEBF7, true);
        }
    }

    /** The two swirls the blades leave where they come out, anchored to the course. */
    private void leavePuddles(double bowMetres, float lanePos, float size) {
        double m = bowMetres - BOAT_M * (0.5 + 0.32);
        for (int side = -1; side <= 1; side += 2) {
            int k = pudNext;
            pudNext = (pudNext + 1) % PUDDLES;
            pudM[k] = m;
            pudLane[k] = lanePos;
            pudSide[k] = side * 0.22f;
            pudAge[k] = 0f;
            pudSize[k] = size;
        }
    }

    private void drawPuddles(Canvas c, float w, float len, float top, float bottom, float dt) {
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        for (int k = 0; k < PUDDLES; k++) {
            if (pudAge[k] < 0f) {
                continue;
            }
            pudAge[k] += dt;
            float life = pudAge[k] / 7f;
            if (life >= 1f) {
                pudAge[k] = -1f;
                continue;
            }
            float x = sxM(pudM[k], w, camPpm * (1f + punch));
            if (x < -len * 0.3f || x > w + len * 0.3f) {
                continue;
            }
            float y = laneY(pudLane[k], top, bottom) + pudSide[k] * len;
            float r = len * pudSize[k] * (0.035f + 0.05f * (float) Math.sqrt(life));
            float fade = 1f - life;
            // A dark swirl where the blade turned the water over, and a white rim spreading from it.
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(((int) (70 * fade) << 24) | 0x00061524);
            c.drawOval(x - r * 0.7f, y - r * 0.3f, x + r * 0.7f, y + r * 0.3f, scenePaint);
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setStrokeWidth(Math.max(dp(1.4f), len * 0.009f));
            scenePaint.setColor(((int) (170 * fade) << 24) | 0x00DCEBF7);
            c.drawOval(x - r, y - r * 0.42f, x + r, y + r * 0.42f, scenePaint);
            if (life < 0.4f) {
                scenePaint.setColor(((int) (200 * (1f - life / 0.4f)) << 24) | 0x00FFFFFF);
                c.drawOval(x - r * 0.45f, y - r * 0.2f, x + r * 0.45f, y + r * 0.2f, scenePaint);
            }
        }
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /** Drops a puff of wake at a boat's stern every tenth of a second; it stays where it was made. */
    private void trailTick(int slot, double bowMetres, float lanePos, float speed, float dt) {
        if (speed < 0.6f) {
            return;
        }
        trailClock[slot] += dt;
        float every = slot == MAX_CREWS ? 0.09f : 0.14f;
        if (trailClock[slot] < every) {
            return;
        }
        trailClock[slot] = 0f;
        int k = trNext;
        trNext = (trNext + 1) % TRAILS;
        trM[k] = bowMetres - BOAT_M * 0.93;
        trLane[k] = lanePos;
        trAge[k] = 0f;
        trPower[k] = Math.min(1f, speed / 4f);
    }

    private void drawWakeTrails(Canvas c, float w, float len, float top, float bottom, float dt) {
        scenePaint.setStyle(Paint.Style.STROKE);
        // Square caps: a rectangle each instead of a tessellated path (up to ~250 dashes a frame).
        scenePaint.setStrokeCap(Paint.Cap.SQUARE);
        float ppm = camPpm * (1f + punch);
        for (int k = 0; k < TRAILS; k++) {
            if (trAge[k] < 0f) {
                continue;
            }
            trAge[k] += dt;
            float life = trAge[k] / 2.6f;
            if (life >= 1f) {
                trAge[k] = -1f;
                continue;
            }
            float x = sxM(trM[k], w, ppm);
            if (x < -len || x > w + len) {
                continue;
            }
            float y = laneY(trLane[k], top, bottom);
            float spread = len * (0.05f + 0.17f * (float) Math.sqrt(life)) * SQUASH;
            int a = (int) (150 * trPower[k] * (1f - life));
            scenePaint.setColor((a << 24) | 0x00CFE4F5);
            scenePaint.setStrokeWidth(Math.max(dp(1.5f), len * 0.012f * (1f - life * 0.5f)));
            float seg = len * 0.07f;
            c.drawLine(x, y - spread, x - seg, y - spread - seg * 0.25f, scenePaint);
            c.drawLine(x, y + spread, x - seg, y + spread + seg * 0.25f, scenePaint);
            if (life < 0.35f) {
                scenePaint.setColor(((int) (110 * trPower[k] * (1f - life / 0.35f)) << 24) | 0x00EAF4FB);
                c.drawLine(x, y, x - seg * 1.2f, y, scenePaint);
            }
        }
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /**
     * One boat at its place on the course, flattened to the camera's angle, tilting bow-up and
     * stretching a little on the drive. {@code i} is the crew, or -1 for you.
     */
    private void drawBoatAt(Canvas c, int i, float cx, float cy, float len, float tilt, float stretch, float phase,
                            int color, float speed, boolean ghost, float dt, boolean leading) {
        c.save();
        c.translate(cx, cy);
        c.rotate(tilt);
        c.scale(stretch, SQUASH);
        if (i >= 0) {
            drawCrewUnder(c, i, len, speed, dt, cx, cy);
        } else {
            // The hero: an accent pool on the water, gold while you lead.
            Fx.glow(c, 0f, 0f, qr(len * 0.42f), 0x2635D0BA);
            if (leading) {
                Fx.glow(c, 0f, 0f, qr(len * 0.46f), 0x38F5C518);
            }
        }
        drawBowWave(c, len, speed, phase, ghost ? 0.4f : 1f);
        river.setStrokePhase(phase);
        river.drawBoat(c, 0f, 0f, len, color, speed, ghost);
        if (i >= 0) {
            drawCrewOver(c, i, len, speed);
        } else {
            drawMates(c, len, phase);
        }
        c.restore();
    }

    /** Glow radii in steps, so a zooming camera reuses Fx's cached gradients instead of making new ones. */
    private float qr(float r) {
        float step = dp(8f);
        return Math.max(step, Math.round(r / step) * step);
    }

    /** The bow wave: a white moustache off the stem, rising with speed and kicked up on the drive. */
    private void drawBowWave(Canvas c, float len, float speed, float phase, float alpha) {
        float s = Math.min(1f, speed / 4f);
        if (s < 0.1f) {
            return;
        }
        float half = len / 2f;
        float kick = 0.6f + 0.6f * phase;
        scenePaint.setStyle(Paint.Style.STROKE);
        // Square caps: under the boat's rotate-and-squash a square-capped line is still one rectangle.
        scenePaint.setStrokeCap(Paint.Cap.SQUARE);
        scenePaint.setStrokeWidth(Math.max(dp(1.6f), len * 0.014f));
        scenePaint.setColor(((int) (200 * s * alpha) << 24) | 0x00EAF4FB);
        float back = len * (0.10f + 0.10f * s * kick);
        float out = len * (0.07f + 0.08f * s * kick);
        c.drawLine(half * 0.96f, 0f, half * 0.96f - back, -out, scenePaint);
        c.drawLine(half * 0.96f, 0f, half * 0.96f - back, out, scenePaint);
        scenePaint.setColor(((int) (120 * s * alpha) << 24) | 0x00EAF4FB);
        c.drawLine(half * 0.80f, -len * 0.055f, half * 0.80f - back * 1.3f, -out * 1.5f, scenePaint);
        c.drawLine(half * 0.80f, len * 0.055f, half * 0.80f - back * 1.3f, out * 1.5f, scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /** A buoy line, drawn at 1.7x so the balls read from the seat; their spacing stays true. */
    private void drawBuoyLine(Canvas c, float w, float y, double leftM, float ppm) {
        float s = 1.7f;
        c.save();
        c.translate(0f, y);
        c.scale(s, s);
        scenery.drawBuoys(c, w / s, 0f, leftM, ppm / s, sessionSeconds, 10f);
        c.restore();
    }

    /** The 250 m boards, 500 m timing lines, 50 m marker posts and the finish, all on the course. */
    private void drawCourse(Canvas c, float w, float waterTop, float waterBottom, float ppm) {
        for (int mark = 250; mark < raceMeters; mark += 250) {
            float mx = sxM(mark, w, ppm);
            if (mx > -dp(80f) && mx < w + dp(80f)) {
                if (mark % 500 == 0) {
                    // A split marker: a gold timing line across every lane.
                    scenePaint.setColor(0x80F5C518);
                    scenePaint.setStrokeWidth(dp(3f));
                    for (float y = waterTop; y < waterBottom; y += dp(16f)) {
                        c.drawLine(mx, y, mx, Math.min(waterBottom, y + dp(9f)), scenePaint);
                    }
                }
                c.save();
                c.translate(mx, waterTop);
                c.scale(1.35f, 1.35f);
                scenery.drawBoard(c, 0f, 0f, boardLabels[mark / 250], boardText);
                c.restore();
            }
        }
        // Marker posts every 50 m at the near edge of the course, counting down: big, close and
        // passing at the boat's true speed, about one every thirteen seconds.
        double leftM = camCentre - (w * 0.5) / ppm;
        int first = (int) Math.max(1, Math.ceil(leftM / 50.0));
        float py = laneY(3.5f, waterTop, waterBottom);
        for (int k = first; k * 50 < raceMeters; k++) {
            float x = sxM(k * 50.0, w, ppm);
            if (x > w + dp(60f)) {
                break;
            }
            if (k * 50 % 250 == 0) {
                continue;
            }
            float bob = (float) Math.sin(sessionSeconds * 2.4 + k) * dp(1.5f);
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(0x50000000);
            c.drawOval(x - dp(13f), py + dp(3f), x + dp(13f), py + dp(9f), scenePaint);
            scenePaint.setColor(0xFFC99A10);
            c.drawCircle(x, py + bob, dp(10f), scenePaint);
            scenePaint.setColor(0xFFF5C518);
            c.drawCircle(x - dp(1f), py + bob - dp(1.2f), dp(8.5f), scenePaint);
            scenePaint.setColor(0xC0FFFFFF);
            c.drawCircle(x - dp(3f), py + bob - dp(3.5f), dp(3f), scenePaint);
            rect.set(x - dp(21f), py + bob + dp(12f), x + dp(21f), py + bob + dp(32f));
            scenePaint.setColor(0xF0101820);
            c.drawRoundRect(rect, dp(5f), dp(5f), scenePaint);
            bold(c, markerLabels[k], x, py + bob + dp(28f), 11f, 0xFFF5C518, Paint.Align.CENTER);
        }
        float finishX = sxM(raceMeters, w, ppm);
        if (finishX > -dp(80f) && finishX < w + dp(80f)) {
            c.save();
            c.translate(finishX, 0f);
            c.scale(1.6f, 1f);
            scenery.drawFinishLine(c, 0f, waterTop, waterBottom, sessionSeconds);
            c.restore();
            if (state == State.FINISHED && flash > 0f) {
                Fx.glow(c, finishX, (waterTop + waterBottom) * 0.5f, dp(200f), ((int) (0x90 * flash) << 24) | 0x00FFFFFF);
            }
        }
    }

    /** The crew the gap is drawn to: the nearest one ahead in frame, else the nearest behind. */
    private int gapTarget(int crews, double you, float w, float len) {
        if (state == State.FINISHED) {
            return -1;
        }
        int best = -1;
        double bestScore = Double.MAX_VALUE;
        for (int i = 0; i < crews; i++) {
            double g = crewDistance(i) - you;
            if (Math.abs(g) > FRAME_METRES || crewX[i] < -len * 0.3f || crewX[i] > w + len * 0.3f) {
                continue;
            }
            double score = g >= 0 ? g : -g * 1.5;
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    /**
     * The gap, drawn on the water the way a broadcast draws it: a line at each bow, the water between
     * them shaded in the colour of who is ahead, and a tick at every boat length.
     */
    private void drawGapLines(Canvas c, int i, float len, float top, float bottom) {
        float yourBow = youDrawX + len / 2f;
        float theirBow = crewX[i] + len / 2f;
        float yA = youDrawY;
        float yB = crewDrawY[i];
        float y0 = Math.min(yA, yB) - len * 0.18f;
        float y1 = Math.max(yA, yB) + len * 0.18f;
        boolean ahead = yourBow >= theirBow;
        int rgb = (ahead ? ACCENT : BAD) & 0x00FFFFFF;
        float l = Math.min(yourBow, theirBow);
        float r = Math.max(yourBow, theirBow);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor((0x24 << 24) | rgb);
        c.drawRect(l, y0, r, y1, scenePaint);
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        scenePaint.setStrokeWidth(dp(3f));
        scenePaint.setColor(0xD0000000 | (crewColor(i) & 0x00FFFFFF));
        c.drawLine(theirBow, y0, theirBow, y1, scenePaint);
        scenePaint.setColor(0xD035D0BA);
        c.drawLine(yourBow, y0, yourBow, y1, scenePaint);
        // Lengths: a tick every boat back from the leading bow.
        float yMid = (yA + yB) * 0.5f;
        scenePaint.setStrokeWidth(dp(4f));
        scenePaint.setColor((0xC0 << 24) | rgb);
        c.drawLine(l, yMid, r, yMid, scenePaint);
        scenePaint.setStrokeWidth(dp(3f));
        for (float x = r - len; x > l + dp(4f); x -= len) {
            c.drawLine(x, yMid - dp(9f), x, yMid + dp(9f), scenePaint);
        }
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /* ---------- keeping words off the boats (round 2) ---------- */

    /** A hull with the whole sweep of its oars and its bow wave: nothing is written over this. */
    private void addBoatObstacle(float cx, float cy, float len) {
        addObstacle(cx - len * 0.52f, cy - len * 0.29f, cx + len * 0.64f, cy + len * 0.29f);
    }

    private void addObstacle(float l, float t, float r, float b) {
        if (obN >= OBSTACLES) {
            return;
        }
        obL[obN] = l;
        obT[obN] = t;
        obR[obN] = r;
        obB[obN] = b;
        obN++;
    }

    /** How much of a box lies over the obstacles, in px squared. */
    private float covered(float l, float t, float r, float b) {
        float sum = 0f;
        for (int k = 0; k < obN; k++) {
            float ow = Math.min(r, obR[k]) - Math.max(l, obL[k]);
            float oh = Math.min(b, obB[k]) - Math.max(t, obT[k]);
            if (ow > 0f && oh > 0f) {
                sum += ow * oh;
            }
        }
        return sum;
    }

    /** The first obstacle a box touches, or -1. */
    private int firstHit(float l, float t, float r, float b) {
        for (int k = 0; k < obN; k++) {
            if (Math.min(r, obR[k]) > Math.max(l, obL[k]) && Math.min(b, obB[k]) > Math.max(t, obT[k])) {
                return k;
            }
        }
        return -1;
    }

    /**
     * Where a boat's name plate goes on its own lane line: behind its stern, slid further back past
     * any neighbour's oars that reach across, else ahead of its bow wave, else whichever is least
     * covered. Centre x of the plate.
     */
    private float plateX(float cx, float ly, float len, float textW, float w) {
        float half = Math.max(textW, dp(30f)) / 2f + dp(14f);
        float lo = half + dp(70f);
        float hi = w - half - dp(12f);
        float t = ly - dp(17f);
        float b = ly + dp(7f);
        float behind = Math.max(lo, Math.min(hi, cx - len * 0.52f - dp(8f) - half));
        float x = behind;
        for (int k = 0; k < 4; k++) {
            int hit = firstHit(x - half, t, x + half, b);
            if (hit < 0) {
                return x;
            }
            float next = obL[hit] - dp(8f) - half;
            if (next < lo) {
                break;
            }
            x = next;
        }
        float ahead = Math.max(lo, Math.min(hi, cx + len * 0.64f + dp(8f) + half));
        if (firstHit(ahead - half, t, ahead + half, b) < 0) {
            return ahead;
        }
        return covered(behind - half, t, behind + half, b) <= covered(ahead - half, t, ahead + half, b)
                ? behind : ahead;
    }

    /**
     * The gap's figure, in clear water: ahead of the leading bow on the line between the two lanes,
     * else behind the trailing stern, else above or below - with a leader back to the bracket. It
     * then becomes an obstacle itself, so a callout will not land on it.
     */
    private void drawGapLabel(Canvas c, int i, double you, float len, float w, float top, float bottom,
                              float dt) {
        double g = you - crewDistance(i);
        float yourBow = youDrawX + len / 2f;
        float theirBow = crewX[i] + len / 2f;
        float l = Math.min(yourBow, theirBow);
        float r = Math.max(yourBow, theirBow);
        float yMid = (youDrawY + crewDrawY[i]) * 0.5f;
        float step = (bottom - top) * LANE_STEP;
        int q = (int) Math.min(LENGTHS.length - 1, Math.round(Math.abs(g) / (BOAT_M / 4f)));
        String m = plainM(Math.abs(g));
        String lens = LENGTHS[q];
        int col = g >= 0 ? ACCENT : BAD;
        float half = Math.max(gapLabelW, dp(60f)) / 2f + dp(12f);
        float up = dp(24f);
        float down = dp(20f);
        float lo = half + dp(70f);
        float hi = w - half - dp(12f);

        float bestX = 0f;
        float bestY = 0f;
        float bestCover = Float.MAX_VALUE;
        for (int k = 0; k < 5; k++) {
            float x;
            float y;
            switch (k) {
                case 0:
                    x = r + len * 0.16f + half;
                    y = yMid;
                    break;
                case 1:
                    x = l - len * 1.05f - half;
                    y = yMid;
                    break;
                case 2:
                    x = r + len * 0.16f + half;
                    y = yMid - step;
                    break;
                case 3:
                    x = r + len * 0.16f + half;
                    y = yMid + step;
                    break;
                default:
                    x = (l + r) * 0.5f;
                    y = yMid;
                    break;
            }
            x = Math.max(lo, Math.min(hi, x));
            y = Math.max(top + up + dp(4f), Math.min(bottom - down - dp(4f), y));
            float cov = covered(x - half, y - up, x + half, y + down);
            if (cov < bestCover - 1f) {
                bestCover = cov;
                bestX = x;
                bestY = y;
            }
            if (cov <= 0f) {
                break;
            }
        }
        if (gapLabelFor != i || gapLabelX < -9000f || Math.abs(bestX - gapLabelX) > len * 2f) {
            gapLabelFor = i;
            gapLabelX = bestX;
            gapLabelY = bestY;
        } else {
            float k = Math.min(1f, dt * 10f);
            gapLabelX += (bestX - gapLabelX) * k;
            gapLabelY += (bestY - gapLabelY) * k;
        }
        float x = gapLabelX;
        float y = gapLabelY;

        // The leader: from the bracket to the nearest edge of the label.
        float ax = Math.max(l, Math.min(r, x));
        float ex = x < l ? x + half : x > r ? x - half : x;
        float ey = y < yMid - up ? y + down : y > yMid + down ? y - up : y;
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        scenePaint.setStrokeWidth(dp(2.5f));
        scenePaint.setColor((0xC0 << 24) | (col & 0x00FFFFFF));
        c.drawLine(ax, yMid, ex, ey, scenePaint);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);

        prect.set(x - half, y - up, x + half, y + down);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x50000000);
        prect.offset(0f, dp(3f));
        c.drawRoundRect(prect, dp(11f), dp(11f), scenePaint);
        prect.offset(0f, -dp(3f));
        scenePaint.setColor(0xF50A111C);
        c.drawRoundRect(prect, dp(11f), dp(11f), scenePaint);
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeWidth(dp(2f));
        scenePaint.setColor(col);
        c.drawRoundRect(prect, dp(11f), dp(11f), scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        bold(c, m, x, y + dp(1f), 17f, col, Paint.Align.CENTER);
        float wm = textPaint.measureText(m);
        label(c, lens, x, y + dp(15f), 9f, TEXT, Paint.Align.CENTER);
        gapLabelW = Math.max(wm, dimPaint.measureText(lens));
        addObstacle(x - half, y - up, x + half, y + down);
    }

    /**
     * A callout on an opaque pill, in the clearest water there is - or, when the boats fill the
     * water, over the far bank above the lanes. Placed when it appears and only moved if a boat rows
     * into it. Pops in large and settles; never faded, so it reads from the first frame.
     */
    private void drawCallout(Canvas c, float w, float top, float bottom, float dt) {
        if (calloutUntil != calloutShownUntil) {
            // Set this frame (the lane hint is raised while the lane tags draw): it starts now.
            calloutShownUntil = calloutUntil;
            calloutAt = sessionSeconds;
        }
        float age = (float) (sessionSeconds - calloutAt);
        float pop = 1f + 0.45f * (float) Math.exp(-age * 7f);
        float half = Math.max(calloutW, dp(160f)) / 2f + dp(22f);
        float up = dp(40f);
        float down = dp(16f);
        float lo = half + dp(72f);
        float hi = w - half - dp(14f);
        boolean fresh = calloutPlacedAt != calloutAt;
        boolean blocked = !fresh && firstHit(calloutX - half, calloutY - up, calloutX + half, calloutY + down) >= 0;
        if (fresh || blocked) {
            float bestX = 0f;
            float bestY = 0f;
            float bestCover = Float.MAX_VALUE;
            search:
            for (int yi = 0; yi < CALLOUT_LANES.length; yi++) {
                for (int xi = 0; xi < CALLOUT_XS.length; xi++) {
                    float x = Math.max(lo, Math.min(hi, w * CALLOUT_XS[xi]));
                    float y = laneY(CALLOUT_LANES[yi], top, bottom) + dp(12f);
                    float cov = covered(x - half, y - up, x + half, y + down);
                    if (cov < bestCover) {
                        bestCover = cov;
                        bestX = x;
                        bestY = y;
                    }
                    if (cov <= 0f) {
                        break search;
                    }
                }
            }
            if (bestCover > 0f) {
                // The water is full: the band above the lanes, clear of the gap card and push call.
                bestX = Math.max(lo, Math.min(hi, w * 0.27f));
                bestY = top - dp(18f);
            }
            if (fresh) {
                calloutX = bestX;
                calloutY = bestY;
                calloutPlacedAt = calloutAt;
            } else {
                calloutTargetX = bestX;
                calloutTargetY = bestY;
            }
            if (fresh) {
                calloutTargetX = bestX;
                calloutTargetY = bestY;
            }
        }
        float k = Math.min(1f, dt * 8f);
        calloutX += (calloutTargetX - calloutX) * k;
        calloutY += (calloutTargetY - calloutY) * k;
        float x = calloutX;
        float y = calloutY;
        c.save();
        c.scale(pop, pop, x, y - dp(12f));
        rect.set(x - half, y - up, x + half, y + down);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x60000000);
        rect.offset(0f, dp(4f));
        c.drawRoundRect(rect, dp(16f), dp(16f), scenePaint);
        rect.offset(0f, -dp(4f));
        scenePaint.setColor(0xF50A111C);
        c.drawRoundRect(rect, dp(16f), dp(16f), scenePaint);
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeWidth(dp(2.5f));
        scenePaint.setColor(calloutColor);
        c.drawRoundRect(rect, dp(16f), dp(16f), scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        bold(c, callout, x, y, 30f, calloutColor, Paint.Align.CENTER);
        calloutW = textPaint.measureText(callout);
        c.restore();
    }

    /**
     * The coach's launch, running outside lane 4 a couple of lengths behind you. It follows your
     * metres with a lag rather than your stroke, so your surge and check show against it.
     */
    private void drawLaunch(Canvas c, float w, float len, double you, float speed, float dt, float top,
                            float bottom) {
        double want = you - BOAT_M * 1.55;
        if (Double.isNaN(launchM)) {
            launchM = want;
        }
        launchM += (want - launchM) * Math.min(1.0, dt * 0.7);
        float ppm = camPpm * (1f + punch);
        float L = len * 0.62f;
        float bow = sxM(launchM, w, ppm);
        float x = bow - L / 2f;
        if (x < -L * 1.5f || x > w + L) {
            return;
        }
        float y = laneY(LAUNCH_LANE, top, bottom) + (float) Math.sin(sessionSeconds * 1.7) * dp(1.6f);
        addObstacle(x - L * 0.55f, y - L * 0.36f, x + L * 0.62f, y + L * 0.2f);
        ensureLaunch();
        float s = Math.min(1f, speed / 4f);
        double t = sessionSeconds;
        c.save();
        c.translate(x, y);
        c.scale(L, L * SQUASH);
        // Wake: a broad V of white water off the transom, with foam running back through it.
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        scenePaint.setStrokeWidth(0.035f);
        for (int k = 0; k < 6; k++) {
            float f0 = k / 6f;
            float f1 = (k + 1) / 6f;
            scenePaint.setColor(((int) (170 * s * (1f - f0)) << 24) | 0x00DCEBF7);
            c.drawLine(-0.48f - 1.8f * f0, 0.12f + 0.55f * f0, -0.48f - 1.8f * f1, 0.12f + 0.55f * f1, scenePaint);
            c.drawLine(-0.48f - 1.8f * f0, -0.12f - 0.55f * f0, -0.48f - 1.8f * f1, -0.12f - 0.55f * f1, scenePaint);
        }
        scenePaint.setStrokeWidth(0.05f);
        for (int k = 0; k < 4; k++) {
            float f = (float) frac(k / 4.0 + t * (0.4 + speed * 0.12));
            scenePaint.setColor(((int) (140 * s * (1f - f)) << 24) | 0x00EAF4FB);
            c.drawLine(-0.5f - 1.4f * f, ((k & 1) == 0 ? 0.08f : -0.08f), -0.62f - 1.4f * f,
                    ((k & 1) == 0 ? 0.08f : -0.08f), scenePaint);
        }
        // Prop wash right behind the transom.
        scenePaint.setStrokeWidth(0.16f);
        scenePaint.setColor(((int) (110 * s) << 24) | 0x00EAF4FB);
        c.drawLine(-0.52f, 0f, -0.75f - 0.2f * s, 0f, scenePaint);
        // Bow wave.
        scenePaint.setStrokeWidth(0.035f);
        scenePaint.setColor(((int) (210 * s) << 24) | 0x00EAF4FB);
        c.drawLine(0.5f, 0f, 0.34f, -0.24f - 0.1f * s, scenePaint);
        c.drawLine(0.5f, 0f, 0.34f, 0.24f + 0.1f * s, scenePaint);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
        scenePaint.setStyle(Paint.Style.FILL);
        // Shadow, hull, deck, a red rubbing strake and the console.
        scenePaint.setColor(0x55020A12);
        c.save();
        c.translate(0.02f, 0.08f);
        c.drawPath(launchHull, scenePaint);
        c.restore();
        scenePaint.setColor(0xFFDCE3EA);
        c.drawPath(launchHull, scenePaint);
        scenePaint.setColor(0xFFF4F7FA);
        c.drawPath(launchDeck, scenePaint);
        scenePaint.setColor(0xFFF0655D);
        c.drawRect(-0.44f, 0.15f, 0.30f, 0.2f, scenePaint);
        scenePaint.setColor(0xFF2A3442);
        c.drawRect(-0.05f, -0.1f, 0.12f, 0.1f, scenePaint);
        scenePaint.setColor(0xFF7FB6D9);
        c.drawRect(0.08f, -0.08f, 0.12f, 0.08f, scenePaint);
        c.restore();

        // The coach, standing at the console in a red jacket, megaphone up when there is a call.
        boolean calling = state == State.RACING && (pushCrew >= 0 || sprinting
                || sessionSeconds < mateBubbleUntil || sessionSeconds < calloutUntil);
        float cx = x - L * 0.06f;
        float base = y - L * 0.02f;
        float body = L * 0.17f;
        float lean = calling ? (float) Math.sin(t * 9) * dp(1.5f) : 0f;
        scenePaint.setColor(0xFF1C2633);
        rect.set(cx - L * 0.045f, base - body * 0.45f, cx + L * 0.045f, base);
        c.drawRoundRect(rect, dp(3f), dp(3f), scenePaint);
        scenePaint.setColor(0xFFD9453C);
        rect.set(cx - L * 0.05f + lean, base - body, cx + L * 0.05f + lean, base - body * 0.4f);
        c.drawRoundRect(rect, dp(4f), dp(4f), scenePaint);
        float hx = cx + lean;
        float hy = base - body - L * 0.04f;
        scenePaint.setColor(0xFFE2B27E);
        c.drawCircle(hx, hy, L * 0.04f, scenePaint);
        scenePaint.setColor(0xFF1E2A3A);
        rect.set(hx - L * 0.045f, hy - L * 0.05f, hx + L * 0.045f, hy - L * 0.012f);
        c.drawRoundRect(rect, dp(3f), dp(3f), scenePaint);
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        scenePaint.setStrokeWidth(Math.max(dp(3f), L * 0.022f));
        scenePaint.setColor(0xFFD9453C);
        float sx = hx + L * 0.04f;
        float sy = base - body * 0.85f;
        float mx = calling ? hx + L * 0.10f : hx + L * 0.07f;
        float my = calling ? hy - L * 0.01f : base - body * 0.4f;
        c.drawLine(sx, sy, mx, my, scenePaint);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
        scenePaint.setStyle(Paint.Style.FILL);
        if (calling) {
            // The megaphone, and the call going out from it toward you.
            float mw = L * 0.06f;
            scenePaint.setColor(0xFFF4F6F8);
            c.drawRect(mx, my - mw * 0.35f, mx + mw, my + mw * 0.35f, scenePaint);
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setStrokeWidth(dp(2.4f));
            for (int k = 0; k < 3; k++) {
                float f = (float) frac(t * 1.8 + k / 3.0);
                float rr = mw * (1.2f + 2.6f * f);
                scenePaint.setColor(((int) (220 * (1f - f)) << 24) | 0x00F5C518);
                rect.set(mx + mw - rr * 0.4f, my - rr, mx + mw + rr, my + rr);
                c.drawArc(rect, -40f, 80f, false, scenePaint);
            }
            scenePaint.setStyle(Paint.Style.FILL);
        }
    }

    /** The launch outline in unit space, bow at +0.5: a square transom and a full bow. */
    private void ensureLaunch() {
        if (launchBuilt) {
            return;
        }
        launchBuilt = true;
        launchHull.rewind();
        launchHull.moveTo(0.5f, 0f);
        launchHull.quadTo(0.42f, -0.22f, 0.18f, -0.24f);
        launchHull.lineTo(-0.5f, -0.22f);
        launchHull.lineTo(-0.5f, 0.22f);
        launchHull.lineTo(0.18f, 0.24f);
        launchHull.quadTo(0.42f, 0.22f, 0.5f, 0f);
        launchHull.close();
        launchDeck.rewind();
        launchDeck.moveTo(0.44f, 0f);
        launchDeck.quadTo(0.38f, -0.15f, 0.18f, -0.17f);
        launchDeck.lineTo(-0.44f, -0.15f);
        launchDeck.lineTo(-0.44f, 0.12f);
        launchDeck.lineTo(0.18f, 0.12f);
        launchDeck.quadTo(0.38f, 0.1f, 0.44f, 0f);
        launchDeck.close();
    }

    /** Confetti thrown up by the near-bank crowd around screen x {@code around}. */
    private void crowdConfetti(float w, float waterBottom, int n, float around) {
        for (int k = 0; k < n; k++) {
            float x = Math.max(0f, Math.min(w, around + (float) (Math.random() - 0.5) * dp(700f)));
            fx.spawn(x, waterBottom + dp(14f), (float) (Math.random() - 0.5) * dp(140f),
                    -dp(260f) - (float) Math.random() * dp(220f), 1.8f, dp(3.4f),
                    CONFETTI[(int) (Math.random() * CONFETTI.length)], true);
        }
    }

    /** Everything that moves the race on by one frame: water, markers, passes, the sprint, the line. */
    private void stepRace(float dt, int crews, float speed) {
        onRaceTick(raceTime(), raceDistance());
        double t = raceTime();
        // The water: a share of each boat's own speed, so a stopped boat does not drift home.
        youWater += boostAt(youLanePos) * speed * dt;
        for (int i = 0; i < crews; i++) {
            if (!crewIsRecording(i) && crewDistance(i) < raceMeters) {
                crewWater[i] += boostAt(crewLanePos[i]) * crewSpeed(i) * dt;
            }
        }

        double you = raceDistance();
        int splits = splitCount();
        // Crews through markers and the line.
        for (int i = 0; i < crews; i++) {
            double d = crewDistance(i);
            while (crewNextSplit[i] <= splits && d >= crewNextSplit[i] * 500.0) {
                crewSplit[i][crewNextSplit[i]] = t;
                rebuildSplit(crewNextSplit[i]);
                if (youSplit[crewNextSplit[i]] < 0 && crewNextSplit[i] < splits) {
                    say(i, SAY_SPLIT, false);
                }
                crewNextSplit[i]++;
            }
            if (crewFinish[i] < 0 && d >= raceMeters) {
                crewFinish[i] = t;
            }
        }
        // You through a marker: a banner with the split and the margin to the fastest crew.
        while (youNextSplit <= splits && you >= youNextSplit * 500.0) {
            int k = youNextSplit;
            youSplit[k] = t;
            if (k < splits) {
                double seg = t - (k > 1 ? youSplit[k - 1] : 0);
                splitBanner = (k * 500) + " m   ·   SPLIT " + PersonalBests.formatPace((float) seg);
                splitBannerSplit = k;
                splitBannerUntil = sessionSeconds + 4.5;
                fx.burst(lastYouX, lastYouY, 18, dp(140f), 0.8f, dp(2.6f), 0xFFF5C518, true);
            }
            rebuildSplit(k);
            youNextSplit++;
        }
        // The last 250 m.
        if (!sprinting && raceMeters > SPRINT_METRES && you >= raceMeters - SPRINT_METRES) {
            sprinting = true;
            sprintFlash = 1f;
            callout = "SPRINT!  250 TO GO";
            calloutColor = WARN;
            calloutUntil = sessionSeconds + 2.4;
            fx.burst(lastYouX, lastYouY, 40, dp(220f), 1f, dp(3f), 0xFFF5C518, true);
            punchV += 1.1f;
            shake.kick(dp(4f));
            cheerBoost = 1f;
            int near = nearestCrew(you);
            if (near >= 0) {
                say(near, SAY_SPRINT, true);
            }
            sayMate(3);
        }
        stepPushes(dt, crews, speed, you);
        // Passes, one crew at a time, with hysteresis so a boat sitting level does not chatter.
        for (int i = 0; i < crews; i++) {
            double g = you - crewDistance(i);
            int side = g > 1 ? 1 : g < -1 ? -1 : crewSide[i];
            if (crewSide[i] != 0 && side != crewSide[i]) {
                say(i, side < 0 ? SAY_PASSED_YOU : SAY_YOU_PASSED, true);
                // Presentation only: the plate pops and the camera answers the pass.
                passPop[i] = 1f;
                passGood[i] = side > 0;
                if (side > 0) {
                    punchV += 0.7f;
                } else {
                    shake.kick(dp(3f));
                }
            }
            crewSide[i] = side;
        }
        // A quiet stretch: the nearest crew fills it.
        if (sessionSeconds - lastTauntAt > 18) {
            say(nearestCrew(you), SAY_CHATTER, false);
        }
        // The finish.
        if (you >= raceMeters) {
            finishTime = t;
            newBest = bests.recordLowest("time." + raceMeters, (float) finishTime);
            // Built while still RACING: the unfinished crews' estimates need their live speeds.
            buildResults(crews);
            state = State.FINISHED;
            onRaceFinished(finishTime, resultWon);
        }
    }

    /**
     * A crew making a move, and whether you answer it.
     *
     * <p>A move is a crew holding 5% above its own eight-second average for more than a second -
     * measured against itself, so a fast crew does not read as permanently attacking. The window is
     * 18 s and is scored on your own speed over it against your twelve-second average at the moment
     * it opened, which is the only fair comparison when every rower's numbers are different.
     */
    private void stepPushes(float dt, int crews, float speed, double you) {
        yourSpeedAvg += (speed - yourSpeedAvg) * Math.min(1.0, dt / 12.0);
        for (int i = 0; i < crews; i++) {
            double cs = crewSpeed(i);
            if (crewSpeedAvg[i] <= 0) {
                crewSpeedAvg[i] = cs;
            }
            crewSpeedAvg[i] += (cs - crewSpeedAvg[i]) * Math.min(1.0, dt / 8.0);
            boolean moving = cs > 0.5 && cs > crewSpeedAvg[i] * 1.05 && crewFinish[i] < 0;
            // Capped: without it a crew that has been lifting through a long cooldown fires a push
            // the instant the cooldown lapses, however long ago the move actually was.
            crewMoveFor[i] = moving ? Math.min(3.0, crewMoveFor[i] + dt) : Math.max(0, crewMoveFor[i] - dt * 2);
            if (pushCrew < 0 && crewMoveFor[i] > 1.2 && sessionSeconds > pushCooldownUntil
                    && !sprinting && you > 60 && raceMeters - you > 150) {
                startPush(i);
            }
        }
        if (pushCrew >= 0) {
            pushSum += speed * dt;
            pushTime += dt;
            if (sessionSeconds >= pushUntil || sprinting || crewFinish[pushCrew] >= 0) {
                endPush();
            }
        }
    }

    private void startPush(int crew) {
        pushCrew = crew;
        pushUntil = sessionSeconds + PUSH_SECONDS;
        pushBase = Math.max(0.8, yourSpeedAvg);
        pushSum = 0;
        pushTime = 0;
        pushesCalled++;
        crewMoveFor[crew] = 0;
        pushResultUntil = 0;
        pushTitle = crewName(crew) + " ARE MOVING  -  PUSH!";
        say(crew, SAY_MOVE, true);
        sayMate(pushesCalled);
        if (crewX[crew] > 0f && crewX[crew] < getWidth()) {
            fx.burst(crewX[crew], crewDrawY[crew], 24, dp(170f), 0.8f, dp(3f), crewColor(crew), true);
        }
    }

    private void endPush() {
        // Cut short by the sprint or by the crew finishing: too little of the window to judge, so it
        // is withdrawn rather than scored as a miss.
        if (pushTime < 4.0) {
            pushCrew = -1;
            pushesCalled = Math.max(0, pushesCalled - 1);
            pushCooldownUntil = sessionSeconds + 10;
            return;
        }
        double avg = pushSum / pushTime;
        pushResultGood = avg >= pushBase * 1.02;
        if (pushResultGood) {
            pushesAnswered++;
            pushResult = "PUSH ANSWERED  ·  " + pace(avg);
            fx.burst(lastYouX, lastYouY, 26, dp(180f), 0.9f, dp(3f), 0xFF35D0BA, true);
            sayMate(pushesAnswered + 2);
        } else {
            pushResult = "THE MOVE WENT UNANSWERED";
        }
        pushResultUntil = sessionSeconds + 2.8;
        pushCooldownUntil = sessionSeconds + 22;
        pushCrew = -1;
    }

    /** One of your own crew shouting from your boat. Never talks over itself. */
    private void sayMate(int seed) {
        if (mates.isEmpty() || sessionSeconds < mateBubbleUntil) {
            return;
        }
        mateBubble = MATE_LINES[Math.abs(seed * 7 + mates.size() * 3) % MATE_LINES.length];
        mateBubbleUntil = sessionSeconds + 2.2;
    }

    private int nearestCrew(double you) {
        int best = -1;
        double bestGap = Double.MAX_VALUE;
        for (int i = 0; i < crewCount(); i++) {
            double g = Math.abs(crewDistance(i) - you);
            if (g < bestGap) {
                bestGap = g;
                best = i;
            }
        }
        return best;
    }

    /* ---------- scenery (3.25.0) ---------- */

    /**
     * A dusk sky over the course: a six-stop gradient warming to the horizon, a few stars still up,
     * a low sun with its halo, lit-from-below clouds and birds drifting across, then two hazy ranges
     * scrolling at their own depths behind the bank's ridge. All gradients and the hill outlines are built once per size and drawn by translation.
     */
    private void drawSky(Canvas c, float w, float bankTop, double you, float ppm) {
        if (skyShader == null || skyHeight != bankTop) {
            skyHeight = bankTop;
            skyShader = new android.graphics.LinearGradient(0, 0, 0, bankTop, SKY_COLORS, SKY_STOPS,
                    android.graphics.Shader.TileMode.CLAMP);
        }
        if (hillW != w) {
            buildHills(w);
        }
        double t = sessionSeconds;
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0xFFFFFFFF);
        scenePaint.setShader(skyShader);
        c.drawRect(0, 0, w, bankTop, scenePaint);
        scenePaint.setShader(null);

        // Stars in the darkest band, twinkling on their own clocks.
        for (int s = 0; s < 26; s++) {
            float sx = (float) frac(s * 0.6180339 + 0.11) * w;
            float sy = (float) frac(s * 0.4142136 + 0.37) * bankTop * 0.40f;
            float tw = 0.5f + 0.5f * (float) Math.sin(t * (1.1 + (s % 5) * 0.35) + s * 1.7);
            scenePaint.setColor(((int) (35 + 120 * tw) << 24) | 0x00E9F0FF);
            c.drawCircle(sx, sy, s % 7 == 0 ? dp(1.7f) : dp(1.1f), scenePaint);
        }

        // The sun, low over the hills; the ranges drawn next set it behind them.
        float sunX = w * 0.20f;
        float sunY = bankTop - dp(58f);
        Fx.glow(c, sunX, sunY, dp(190f), 0x38FFA66A);
        Fx.glow(c, sunX, sunY, dp(70f), 0x80FFD49A);
        scenePaint.setColor(0xFFFFE6B8);
        c.drawCircle(sunX, sunY, dp(19f), scenePaint);
        scenePaint.setColor(0xFFFFF6E2);
        c.drawCircle(sunX - dp(3f), sunY - dp(3f), dp(12f), scenePaint);

        // Clouds: a cool body with a warm underside, lit by the low sun. They drift on their own and
        // slide a touch with your metres, slower than anything on the ground.
        float cloudSpan = w + dp(360f);
        for (int k = 0; k < 5; k++) {
            double travel = k * 0.37 * cloudSpan + t * dp(5f + k * 2f) + you * ppm * 0.03;
            float cx = cloudSpan - (float) (travel % cloudSpan) - dp(180f);
            float cy = bankTop * (0.14f + 0.12f * ((k * 3) % 5));
            float cw = dp(110f + 36f * (k % 3));
            float ch = dp(13f + 4f * (k % 2));
            scenePaint.setColor(0x24B4C2E4);
            c.drawOval(cx - cw * 0.5f, cy - ch * 0.5f, cx + cw * 0.5f, cy + ch * 0.5f, scenePaint);
            c.drawOval(cx - cw * 0.28f, cy - ch * 1.15f, cx + cw * 0.18f, cy + ch * 0.2f, scenePaint);
            c.drawOval(cx + cw * 0.02f, cy - ch * 0.9f, cx + cw * 0.40f, cy + ch * 0.3f, scenePaint);
            scenePaint.setColor(0x2CFFB58C);
            c.drawOval(cx - cw * 0.44f, cy + ch * 0.05f, cx + cw * 0.44f, cy + ch * 0.62f, scenePaint);
        }

        // Three birds heading upstream.
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        scenePaint.setStrokeWidth(dp(1.8f));
        scenePaint.setColor(0xB0141C2C);
        float birdSpan = w + dp(200f);
        for (int b = 0; b < 3; b++) {
            float bx = (float) ((t * dp(38f) + b * dp(46f) + 0.6 * w) % birdSpan) - dp(100f);
            float by = bankTop * 0.5f + b * dp(9f) + (float) Math.sin(t * 0.7 + b) * dp(5f);
            float flap = (float) Math.sin(t * 7.5 + b * 1.3) * dp(4f);
            c.drawLine(bx - dp(8f), by - flap, bx, by, scenePaint);
            c.drawLine(bx, by, bx + dp(8f), by - flap, scenePaint);
        }
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
        scenePaint.setStyle(Paint.Style.FILL);

        // Two ranges behind the bank's own ridge, palest and slowest first, so the haze deepens with
        // distance. RiverScenery paints the nearer ridge and treeline (up to ~20dp above the bank),
        // and these rise well above it. Each outline repeats exactly every screen width.
        if (ensureHillBitmaps(w, bankTop)) {
            blitRange(c, hillFarBmp, hillFarTop, w, you * ppm * 0.015);
            blitRange(c, hillMidBmp, hillMidTop, w, you * ppm * 0.035);
        } else {
            drawRange(c, hillFar, hillFarShader, w, bankTop, you * ppm * 0.015);
            drawRange(c, hillMid, hillMidShader, w, bankTop, you * ppm * 0.035);
        }
        // A few lit windows high on the mid range: someone is home.
        double midOff = (you * ppm * 0.035) % w;
        for (int j = 0; j < 9; j++) {
            float hx = (float) frac(j * 0.7310 + 0.05) * w;
            float top = midHill(hx, w);
            if (top > -dp(30f)) {
                continue;       // too low: the bank's ridge would cover it
            }
            float x = (float) (((hx - midOff) % w + w) % w);
            float y = bankTop + top + dp(7f);
            float blink = (j % 3 == 0) ? 0.6f + 0.4f * (float) Math.sin(t * 0.9 + j) : 1f;
            scenePaint.setColor(((int) (190 * blink) << 24) | 0x00FFD58A);
            c.drawRect(x - dp(1.5f), y - dp(1.5f), x + dp(1.5f), y + dp(1.5f), scenePaint);
        }
    }

    /** The baked range at the same scroll as {@link #drawRange}: two copies, one screen apart. */
    private void blitRange(Canvas c, android.graphics.Bitmap bmp, int top, float w, double scroll) {
        float off = (float) (scroll % w);
        float bw = bmp.getWidth();
        float bh = bmp.getHeight();
        hillDst.set(-off, top, -off + bw, top + bh);
        c.drawBitmap(bmp, null, hillDst, hillBlit);
        hillDst.offset(w, 0f);
        c.drawBitmap(bmp, null, hillDst, hillBlit);
    }

    /**
     * Bakes both ranges, gradient and all, at the bank's sub-pixel height so a strip drawn at a whole
     * row is the path it replaces. False (draw the paths) if the strips cannot be made.
     */
    private boolean ensureHillBitmaps(float w, float base) {
        if (hillBakeFailed) {
            return false;
        }
        if (hillFarBmp != null && hillBmpW == w && hillBmpBase == base) {
            return true;
        }
        try {
            int tw = Math.max(1, (int) Math.ceil(w));
            int bottom = (int) Math.ceil(base + dp(6f));
            hillFarTop = (int) Math.floor(base - dp(70f));
            hillMidTop = (int) Math.floor(base - dp(48f));
            android.graphics.Bitmap far = android.graphics.Bitmap.createBitmap(tw, Math.max(1, bottom - hillFarTop),
                    android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Bitmap mid = android.graphics.Bitmap.createBitmap(tw, Math.max(1, bottom - hillMidTop),
                    android.graphics.Bitmap.Config.ARGB_8888);
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(0xFFFFFFFF);
            Canvas bc = new Canvas(far);
            bc.translate(0f, base - hillFarTop);
            scenePaint.setShader(hillFarShader);
            bc.drawPath(hillFar, scenePaint);
            bc = new Canvas(mid);
            bc.translate(0f, base - hillMidTop);
            scenePaint.setShader(hillMidShader);
            bc.drawPath(hillMid, scenePaint);
            scenePaint.setShader(null);
            hillFarBmp = far;
            hillMidBmp = mid;
            hillBmpW = w;
            hillBmpBase = base;
            return true;
        } catch (OutOfMemoryError | RuntimeException e) {
            scenePaint.setShader(null);
            hillBakeFailed = true;
            hillFarBmp = null;
            hillMidBmp = null;
            return false;
        }
    }

    private void drawRange(Canvas c, android.graphics.Path p, android.graphics.LinearGradient g, float w,
                           float base, double scroll) {
        float off = (float) (scroll % w);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0xFFFFFFFF);
        scenePaint.setShader(g);
        c.save();
        c.translate(-off, base);
        c.drawPath(p, scenePaint);
        c.translate(w, 0);
        c.drawPath(p, scenePaint);
        c.restore();
        scenePaint.setShader(null);
    }

    private float farHill(float x, float w) {
        double a = 2 * Math.PI * x / w;
        return -dp(64f) * (float) (0.6 + 0.2 * Math.sin(2 * a + 0.7) + 0.15 * Math.sin(5 * a + 2.1)
                + 0.08 * Math.sin(13 * a + 0.3));
    }

    private float midHill(float x, float w) {
        double a = 2 * Math.PI * x / w;
        return -dp(44f) * (float) (0.62 + 0.2 * Math.sin(3 * a + 1.9) + 0.12 * Math.sin(7 * a + 0.4)
                + 0.06 * Math.sin(17 * a + 2.6));
    }

    /** Builds the two outlines and their haze gradients, in coordinates with the bank top at y = 0. */
    private void buildHills(float w) {
        hillW = w;
        float step = dp(8f);
        hillFar.rewind();
        hillMid.rewind();
        hillFar.moveTo(0, dp(4f));
        hillMid.moveTo(0, dp(4f));
        for (float x = 0; x <= w + 0.5f; x += step) {
            hillFar.lineTo(x, farHill(x, w));
            hillMid.lineTo(x, midHill(x, w));
        }
        hillFar.lineTo(w, dp(4f));
        hillMid.lineTo(w, dp(4f));
        hillFar.close();
        hillMid.close();
        // Atmospheric perspective: the far range nearly the colour of the dusk haze, the mid range a
        // step bluer, both paler at the foot where the mist lies - and both paler than the bank's
        // own ridge in front of them.
        hillFarShader = new android.graphics.LinearGradient(0, -dp(64f), 0, 0, 0xFF7A7FA6, 0xFFB09AA6,
                android.graphics.Shader.TileMode.CLAMP);
        hillMidShader = new android.graphics.LinearGradient(0, -dp(44f), 0, 0, 0xFF5E6E94, 0xFF8792AA,
                android.graphics.Shader.TileMode.CLAMP);
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    /**
     * Light on the water: the sun's reflection as a column of glints under it on the far water, and a
     * faint carpet down your own lane so the eye finds the hero first.
     */
    private void drawWaterLight(Canvas c, float w, float waterTop, float waterBottom, float laneYou) {
        double t = sessionSeconds;
        float span = waterBottom - waterTop;
        float sunX = w * 0.20f;
        scenePaint.setStyle(Paint.Style.FILL);
        for (int j = 0; j < 14; j++) {
            float f = j / 14f;
            float y = waterTop + dp(5f) + span * 0.55f * f * f + dp(6f) * f;
            float hw = dp(9f) + dp(46f) * f;
            float flick = 0.45f + 0.55f * (float) Math.abs(Math.sin(t * (2.3 + (j % 4) * 0.6) + j * 2.1));
            float jitter = (float) Math.sin(t * 1.3 + j * 0.9) * dp(7f) * (0.3f + f);
            int a = (int) ((1f - f) * 120 * flick);
            scenePaint.setColor((a << 24) | 0x00FFD9A0);
            c.drawRect(sunX - hw + jitter, y, sunX + hw * 0.6f + jitter, y + dp(1.6f) + dp(1.6f) * f, scenePaint);
        }
        // Your lane: a soft accent band with brighter edges.
        scenePaint.setColor(0x0F35D0BA);
        c.drawRect(0, laneYou - dp(36f), w, laneYou + dp(36f), scenePaint);
        scenePaint.setColor(0x1C35D0BA);
        c.drawRect(0, laneYou - dp(36f), w, laneYou - dp(35f), scenePaint);
        c.drawRect(0, laneYou + dp(35f), w, laneYou + dp(36f), scenePaint);
    }

    /**
     * The near bank, which used to be a slope of flat grass filling the bottom third: now the closest
     * thing to the camera, a rail and a crowd standing along it. They stream past faster than
     * anything on the water, they are on their feet while you lead, and the stretch of bank you are
     * passing jumps and waves as you go by - a wave of people that travels with your boat.
     */
    private void drawNearShore(Canvas c, float w, float h, float waterBottom, double leftM, float ppm, float youX,
                               float up) {
        if (shoreShader == null || shoreTop != waterBottom || shoreBottom != h) {
            shoreTop = waterBottom;
            shoreBottom = h;
            shoreShader = new android.graphics.LinearGradient(0, waterBottom, 0, h,
                    new int[] {0xFF3F7D3E, 0xFF285A2E, 0xFF0F2216}, new float[] {0f, 0.3f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
        }
        double t = sessionSeconds;
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0xFFFFFFFF);
        scenePaint.setShader(shoreShader);
        c.drawRect(0, waterBottom, w, h, scenePaint);
        scenePaint.setShader(null);
        // Mud lip and the wet glint where the water meets it.
        scenePaint.setColor(0xFF22301F);
        c.drawRect(0, waterBottom, w, waterBottom + dp(5f), scenePaint);
        scenePaint.setColor(0x55CFE6FF);
        c.drawRect(0, waterBottom - dp(1.5f), w, waterBottom, scenePaint);

        // Reeds at the waterline.
        float reedGap = dp(26f);
        double reedScroll = leftM * ppm * 1.15;
        float reedOff = (float) (reedScroll % reedGap);
        scenePaint.setStrokeCap(Paint.Cap.ROUND);
        scenePaint.setStrokeWidth(dp(3f));
        for (float rx = -reedOff - reedGap; rx < w + reedGap; rx += reedGap) {
            int k = (int) Math.floor((rx + reedScroll) / reedGap + 0.5);
            if (Math.abs(k * 7) % 3 == 0) {
                continue;
            }
            float tall = dp(12f) + (Math.abs(k * 7) % 4) * dp(4f);
            float sway = (float) Math.sin(t * 2 + k) * dp(3f);
            float baseY = waterBottom + dp(6f);
            scenePaint.setColor((k & 1) == 0 ? 0xFF4E8F4F : 0xFF6BAA5C);
            opaqueRoundLine(c, rx, baseY, rx + sway, baseY - tall);
        }

        // The rail: white posts and a top bar, streaming at the crowd's speed.
        double scroll = leftM * ppm * 1.35;
        float railY = waterBottom + dp(30f);
        scenePaint.setColor(0xFFE8ECEF);
        c.drawRect(0, railY - dp(2f), w, railY + dp(2f), scenePaint);
        float postGap = dp(70f);
        float postOff = (float) (((scroll % postGap) + postGap) % postGap);
        scenePaint.setStrokeWidth(dp(4f));
        for (float x = -postOff; x < w + postGap; x += postGap) {
            opaqueRoundLine(c, x, railY, x, railY + dp(22f));
        }

        // The crowd. Every figure is about 60 px tall: the nearest people in the picture.
        float gapP = dp(31f);
        float off = (float) (((scroll % gapP) + gapP) % gapP);
        float base = waterBottom + dp(70f);
        float near = dp(330f);
        for (float x = -off - gapP; x < w + gapP; x += gapP) {
            int k = (int) Math.floor((x + scroll) / gapP + 0.5);
            int hsh = Math.abs(k * 2654435 + 977) % 1000;
            if (hsh % 9 == 0) {
                continue;       // a gap in the crowd
            }
            float px = x + (hsh % 9 - 4) * dp(1.6f);
            float d = (px - youX) / near;
            float passing = (float) Math.exp(-d * d);
            float excite = Math.min(1f, up * 0.45f + passing * (0.45f + 0.55f * up));
            float hop = (float) Math.abs(Math.sin(t * (6.5 + (hsh % 3)) + k * 1.3));
            float jump = excite * hop * dp(13f);
            float tall = dp(46f) + (hsh % 5) * dp(3.5f);
            float feet = base - jump;
            float top = feet - tall;
            int shirt = CROWD_SHIRTS[hsh % CROWD_SHIRTS.length];
            // Arms: up and waving when excited, at the sides otherwise.
            float sh = top + dp(19f);
            scenePaint.setStrokeWidth(dp(4.5f));
            scenePaint.setColor(CROWD_SKIN[hsh % CROWD_SKIN.length]);
            if (excite * hop > 0.3f) {
                float wave = (float) Math.sin(t * 11 + k) * dp(4f);
                opaqueRoundLine(c, px - dp(6f), sh, px - dp(13f) + wave, sh - dp(19f));
                opaqueRoundLine(c, px + dp(6f), sh, px + dp(13f) - wave, sh - dp(19f));
            } else {
                opaqueRoundLine(c, px - dp(8f), sh + dp(2f), px - dp(10f), sh + dp(17f));
                opaqueRoundLine(c, px + dp(8f), sh + dp(2f), px + dp(10f), sh + dp(17f));
            }
            scenePaint.setColor(shirt);
            rect.set(px - dp(9f), sh - dp(3f), px + dp(9f), feet);
            c.drawRoundRect(rect, dp(6f), dp(6f), scenePaint);
            scenePaint.setColor(CROWD_SKIN[hsh % CROWD_SKIN.length]);
            c.drawCircle(px, top + dp(8f), dp(8f), scenePaint);
            if (hsh % 4 == 1) {
                scenePaint.setColor(0xFF2A2018);
                c.drawCircle(px, top + dp(5f), dp(7.5f), scenePaint);
            } else if (hsh % 7 == 3) {
                // A boater.
                scenePaint.setColor(0xFFEFE2B8);
                c.drawRect(px - dp(11f), top + dp(1f), px + dp(11f), top + dp(3.5f), scenePaint);
                c.drawRect(px - dp(6.5f), top - dp(4f), px + dp(6.5f), top + dp(2f), scenePaint);
            }
            if (hsh % 6 == 2) {
                // A flag on a stick, flying harder the louder the bank.
                float fx0 = px + dp(13f);
                float ftop = top - dp(24f) - jump * 0.3f;
                scenePaint.setColor(0xFFD9D9D9);
                scenePaint.setStrokeWidth(dp(2.5f));
                opaqueRoundLine(c, fx0, top + dp(20f), fx0, ftop);
                float flap = (float) Math.sin(t * (5 + 7 * excite) + k) * dp(4f) * (0.4f + excite);
                flagPath.rewind();
                flagPath.moveTo(fx0, ftop);
                flagPath.lineTo(fx0 + dp(26f), ftop + dp(5f) + flap);
                flagPath.lineTo(fx0, ftop + dp(15f));
                flagPath.close();
                scenePaint.setColor(CROWD_FLAGS[hsh % CROWD_FLAGS.length]);
                c.drawPath(flagPath, scenePaint);
            }
        }
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /**
     * A round-capped line in an OPAQUE colour, drawn as a butt-capped line and a disc at each end -
     * the same shape, but a rectangle and two circles for the GPU instead of a path tessellated on
     * the CPU. Only for opaque colours: a translucent one would double up where the pieces overlap.
     */
    private void opaqueRoundLine(Canvas c, float x0, float y0, float x1, float y1) {
        Paint.Style style = scenePaint.getStyle();
        Paint.Cap cap = scenePaint.getStrokeCap();
        float r = scenePaint.getStrokeWidth() * 0.5f;
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
        c.drawLine(x0, y0, x1, y1, scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        c.drawCircle(x0, y0, r, scenePaint);
        c.drawCircle(x1, y1, r, scenePaint);
        scenePaint.setStyle(style);
        scenePaint.setStrokeCap(cap);
    }

    /** The hull outline at the origin; drawn by translation so its rasterised mask is reused. */
    private void ensureHull(float len) {
        if (hullShapeLen == len) {
            return;
        }
        hullShapeLen = len;
        float half = len / 2f;
        float beam = len * 0.11f;
        hullShape.rewind();
        hullShape.moveTo(half, 0);
        hullShape.quadTo(half * 0.55f, -beam, -half * 0.2f, -beam);
        hullShape.lineTo(-half * 0.8f, -beam * 0.6f);
        hullShape.quadTo(-half, 0, -half * 0.8f, beam * 0.6f);
        hullShape.lineTo(-half * 0.2f, beam);
        hullShape.quadTo(half * 0.55f, beam, half, 0);
        hullShape.close();
    }

    /**
     * Under a crew's hull, in boat space (the canvas is at the hull's centre, flattened to the
     * camera). A recording gets a cold aura and afterimages trailing behind it, so it reads as a
     * ghost before you read its name. A rival gets its team colour glowing on the water, hot and
     * pulsing while it is making a move, with streaks off its stern. {@code sx, sy} is the hull's
     * centre on screen, for the particles, which live in screen space.
     */
    private void drawCrewUnder(Canvas c, int i, float len, float cs, float dt, float sx, float sy) {
        int rgb = crewColor(i) & 0x00FFFFFF;
        double t = sessionSeconds;
        float half = len / 2f;
        if (crewIsRecording(i)) {
            ensureHull(len);
            float breathe = 0.5f + 0.5f * (float) Math.sin(t * 2.2 + i * 1.9);
            Fx.glow(c, 0f, 0f, qr(len * 0.44f), ((int) (0x1C + 0x20 * breathe) << 24) | rgb);
            float trail = len * 0.07f * (0.45f + Math.min(1f, cs / 4f));
            scenePaint.setStyle(Paint.Style.FILL);
            for (int k = 3; k >= 1; k--) {
                float ex = -k * trail;
                float ey = (float) Math.sin(t * 3.1 + k * 1.3 + i) * len * 0.012f;
                scenePaint.setColor(((0x44 - k * 0x10) << 24) | rgb);
                c.save();
                c.translate(ex, ey);
                c.drawPath(hullShape, scenePaint);
                c.restore();
            }
            // Wisps lifting off it and falling behind, a few a second.
            ghostWisp[i] += dt * 7f;
            while (ghostWisp[i] >= 1f) {
                ghostWisp[i] -= 1f;
                fx.spawn(sx - half * 0.8f + (float) Math.random() * len * 0.9f,
                        sy + (float) (Math.random() - 0.5) * len * 0.05f,
                        -streamPx * 0.7f - dp(25f) - (float) Math.random() * dp(25f),
                        -dp(14f) - (float) Math.random() * dp(18f), 1.3f, dp(3f), 0x70000000 | rgb, false);
            }
            return;
        }
        if (crewIsRival(i)) {
            boolean moving = pushCrew == i && state == State.RACING;
            float pulse = 0.5f + 0.5f * (float) Math.sin(t * (moving ? 10 : 2.0) + i);
            int a = moving ? (int) (0x40 + 0x50 * pulse) : (int) (0x22 + 0x10 * pulse);
            Fx.glow(c, 0f, 0f, qr(len * 0.40f), (a << 24) | rgb);
            if (moving) {
                scenePaint.setStyle(Paint.Style.STROKE);
                scenePaint.setStrokeCap(Paint.Cap.ROUND);
                scenePaint.setStrokeWidth(Math.max(dp(2.2f), len * 0.012f));
                float run = (float) ((t * len * 1.8) % (len * 0.5));
                for (int k = -2; k <= 2; k++) {
                    float y = k * len * 0.07f;
                    float x0 = -half - len * 0.05f - run - Math.abs(k) * len * 0.08f;
                    scenePaint.setColor((0x90 << 24) | rgb);
                    c.drawLine(x0, y, x0 - len * 0.24f, y, scenePaint);
                }
                scenePaint.setStrokeCap(Paint.Cap.BUTT);
                scenePaint.setStyle(Paint.Style.FILL);
            }
        }
    }

    /**
     * Over a crew's hull, in boat space. A recording shimmers: a flickering outline, scanlines across
     * the hull and a light sweeping stern to bow. A rival flies its pennant from the stern and wears a
     * chevron on its bow deck. The plain pace boat carries a blinking pacer light on its bow.
     */
    private void drawCrewOver(Canvas c, int i, float len, float cs) {
        int col = crewColor(i);
        double t = sessionSeconds;
        float half = len / 2f;
        float beam = len * 0.11f;
        float k1 = len / dp(140f);
        if (crewIsRecording(i)) {
            ensureHull(len);
            float flick = 0.5f + 0.5f * (float) Math.sin(t * 6.3 + i * 2.0);
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setStrokeWidth(dp(2f));
            scenePaint.setColor(((int) (70 + 110 * flick) << 24) | (ghostInk(col) & 0x00FFFFFF));
            c.drawPath(hullShape, scenePaint);
            // Scanlines across the hull, each flickering on its own.
            scenePaint.setStrokeWidth(dp(1.4f));
            for (int k = 0; k < 4; k++) {
                float dy = beam * (-0.72f + 0.48f * k);
                float r = dy / beam;
                float hl = half * 0.78f * (float) Math.sqrt(Math.max(0f, 1f - r * r));
                float jit = (float) Math.sin(t * 11 + k * 1.9 + i) * len * 0.02f;
                int a = (int) (35 + 70 * (0.5f + 0.5f * (float) Math.sin(t * 9 + k * 2.4 + i)));
                scenePaint.setColor((a << 24) | 0x00FFFFFF);
                c.drawLine(-hl + jit, dy, hl * 0.9f + jit, dy, scenePaint);
            }
            scenePaint.setStyle(Paint.Style.FILL);
            float sweep = (float) frac(t * 0.55 + i * 0.33);
            Fx.glow(c, -half * 0.85f + sweep * half * 1.8f, 0f, qr(len * 0.12f), 0x60FFFFFF);
            return;
        }
        if (crewIsRival(i)) {
            int dark = 0xFF000000 | ((col >>> 1) & 0x007F7F7F);
            // Team chevron on the bow deck.
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setStrokeCap(Paint.Cap.ROUND);
            scenePaint.setStrokeWidth(dp(2.6f) * k1);
            scenePaint.setColor(dark);
            c.drawLine(half * 0.38f, -beam * 0.55f, half * 0.6f, 0f, scenePaint);
            c.drawLine(half * 0.6f, 0f, half * 0.38f, beam * 0.55f, scenePaint);
            // Pennant on a staff at the stern, streaming back harder the faster the crew rows.
            float sx = -half * 0.74f;
            float top = -dp(30f) * k1;
            scenePaint.setStrokeWidth(dp(1.8f) * k1);
            scenePaint.setColor(0xFFE6EDF7);
            c.drawLine(sx, -beam * 0.2f, sx, top, scenePaint);
            scenePaint.setStrokeCap(Paint.Cap.BUTT);
            float stream = 0.5f + Math.min(1f, cs / 4f) * 0.5f;
            float wave = (float) Math.sin(t * 8 + i * 1.7) * dp(3f) * k1;
            float u = dp(1f) * k1;
            flagPath.rewind();
            flagPath.moveTo(sx, top);
            flagPath.quadTo(sx - 12f * u * stream, top + u - wave, sx - 24f * u * stream, top + 6f * u + wave);
            flagPath.quadTo(sx - 12f * u * stream, top + 10f * u - wave * 0.5f, sx, top + 12f * u);
            flagPath.close();
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(col);
            c.drawPath(flagPath, scenePaint);
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setStrokeWidth(dp(1f));
            scenePaint.setColor(dark);
            c.drawPath(flagPath, scenePaint);
            scenePaint.setStyle(Paint.Style.FILL);
            return;
        }
        // The pace boat: a strobe on the bow, two quick flashes a second.
        float ph = (float) frac(t * 1.0);
        boolean lit = ph < 0.08f || (ph > 0.18f && ph < 0.26f);
        float bx = half * 0.9f;
        if (lit) {
            Fx.glow(c, bx, 0f, qr(len * 0.16f), 0xC0FFFFFF);
        }
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(lit ? 0xFFFFFFFF : 0xFF8FA6FF);
        c.drawCircle(bx, 0f, dp(3.5f) * k1, scenePaint);
    }
    /** A recording's label ink: its colour washed halfway to white, then made translucent. */
    private static int ghostInk(int col) {
        int r = (((col >> 16) & 0xFF) + 255) / 2;
        int g = (((col >> 8) & 0xFF) + 255) / 2;
        int b = ((col & 0xFF) + 255) / 2;
        return 0xD0000000 | (r << 16) | (g << 8) | b;
    }

    /** The pill under a boat's name. {@code textW} is the label's width from the last frame. */
    private void namePlate(Canvas c, float cx, float baseline, float textW, int fill, int edge, boolean dashed) {
        if (textW <= 0f) {
            return;
        }
        float half = textW / 2f + dp(10f);
        prect.set(cx - half, baseline - dp(15f), cx + half, baseline + dp(5f));
        float r = dp(10f);
        scenePaint.setStyle(Paint.Style.FILL);
        if (!dashed) {
            scenePaint.setColor(0x40000000);
            prect.offset(0, dp(2f));
            c.drawRoundRect(prect, r, r, scenePaint);
            prect.offset(0, -dp(2f));
        }
        scenePaint.setColor(fill);
        c.drawRoundRect(prect, r, r, scenePaint);
        if (dashed) {
            dashPaint.setColor((0xA0 << 24) | (edge & 0x00FFFFFF));
            c.drawRoundRect(prect, r, r, dashPaint);
        } else {
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setStrokeWidth(dp(1.5f));
            scenePaint.setColor((0xC0 << 24) | (edge & 0x00FFFFFF));
            c.drawRoundRect(prect, r, r, scenePaint);
            scenePaint.setStyle(Paint.Style.FILL);
        }
    }

    /* ---------- HUD furniture (3.25.0) ---------- */

    /**
     * A glass panel: drop shadow, a vertical gradient cached per slot, a hairline border and a lighter
     * top edge. Slots exist so every panel's gradient is built once for its position, not per frame.
     */
    private void panel(Canvas c, int slot, float l, float t, float r, float b, float radius, int top, int bottom,
                       int edge) {
        android.graphics.LinearGradient g = panelShader[slot];
        if (g == null || panelT[slot] != t || panelB[slot] != b || panelC0[slot] != top || panelC1[slot] != bottom) {
            g = new android.graphics.LinearGradient(0, t, 0, b, top, bottom, android.graphics.Shader.TileMode.CLAMP);
            panelShader[slot] = g;
            panelT[slot] = t;
            panelB[slot] = b;
            panelC0[slot] = top;
            panelC1[slot] = bottom;
        }
        panelPaint.setShader(null);
        panelPaint.setStyle(Paint.Style.FILL);
        panelPaint.setColor(0x3A000000);
        prect.set(l, t + dp(3f), r, b + dp(3f));
        c.drawRoundRect(prect, radius, radius, panelPaint);
        prect.set(l, t, r, b);
        panelPaint.setColor(0xFFFFFFFF);
        panelPaint.setShader(g);
        c.drawRoundRect(prect, radius, radius, panelPaint);
        panelPaint.setShader(null);
        panelPaint.setStyle(Paint.Style.STROKE);
        panelPaint.setStrokeWidth(dp(1f));
        panelPaint.setColor(edge);
        c.drawRoundRect(prect, radius, radius, panelPaint);
        panelPaint.setColor(0x2EFFFFFF);
        c.drawLine(l + radius, t + dp(1f), r - radius, t + dp(1f), panelPaint);
        panelPaint.setStyle(Paint.Style.FILL);
    }

    private void glass(Canvas c, int slot, float l, float t, float r, float b) {
        panel(c, slot, l, t, r, b, dp(10f), GLASS_TOP, GLASS_BOT, GLASS_EDGE);
    }

    /** A rounded track with a glossy fill: the bars in the push, sprint and analysis panels. */
    private void bar(Canvas c, float l, float t, float r, float b, float fill, int color) {
        float rad = (b - t) / 2f;
        panelPaint.setShader(null);
        panelPaint.setStyle(Paint.Style.FILL);
        prect.set(l, t, r, b);
        panelPaint.setColor(0x66000000);
        c.drawRoundRect(prect, rad, rad, panelPaint);
        panelPaint.setStyle(Paint.Style.STROKE);
        panelPaint.setStrokeWidth(dp(1f));
        panelPaint.setColor(0x30FFFFFF);
        c.drawRoundRect(prect, rad, rad, panelPaint);
        panelPaint.setStyle(Paint.Style.FILL);
        fill = Math.max(0f, Math.min(1f, fill));
        if (fill <= 0f) {
            return;
        }
        float fr = l + (r - l) * fill;
        float fRad = Math.min(rad, (fr - l) / 2f);
        prect.set(l, t, fr, b);
        panelPaint.setColor(color);
        c.drawRoundRect(prect, fRad, fRad, panelPaint);
        prect.set(l + fRad * 0.5f, t + dp(1f), fr - fRad * 0.5f, t + (b - t) * 0.48f);
        if (prect.right > prect.left) {
            panelPaint.setColor(0x55FFFFFF);
            c.drawRoundRect(prect, fRad * 0.5f, fRad * 0.5f, panelPaint);
        }
    }

    /** A horizontal gain/loss bar from {@code x0} to {@code x1} (either order), rounded and glossy. */
    private void slab(Canvas c, float x0, float x1, float t, float b, int color) {
        float l = Math.min(x0, x1);
        float r = Math.max(x0, x1);
        if (r - l < 0.5f) {
            return;
        }
        float rad = Math.min((b - t) / 2f, (r - l) / 2f);
        panelPaint.setShader(null);
        panelPaint.setStyle(Paint.Style.FILL);
        prect.set(l, t, r, b);
        panelPaint.setColor(color);
        c.drawRoundRect(prect, rad, rad, panelPaint);
        prect.set(l + rad * 0.5f, t + dp(1f), r - rad * 0.5f, t + (b - t) * 0.45f);
        if (prect.right > prect.left) {
            panelPaint.setColor(0x50FFFFFF);
            c.drawRoundRect(prect, rad * 0.5f, rad * 0.5f, panelPaint);
        }
    }

    /** A full-screen dimming for the finish pages, darker at the foot; cached per height. */
    private void finishOverlay(Canvas c, float w, float h) {
        if (overlayShader == null || overlayH != h) {
            overlayH = h;
            overlayShader = new android.graphics.LinearGradient(0, 0, 0, h,
                    new int[] {0xD8081020, 0xE6060B12, 0xF4040810}, new float[] {0f, 0.5f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
        }
        panelPaint.setStyle(Paint.Style.FILL);
        panelPaint.setColor(0xFFFFFFFF);
        // A shader draws at the paint's alpha: used on purpose, so the dimming fades in at the line.
        panelPaint.setAlpha(Math.max(0, Math.min(255, overlayAlpha)));
        panelPaint.setShader(overlayShader);
        c.drawRect(0, 0, w, h, panelPaint);
        panelPaint.setShader(null);
        panelPaint.setAlpha(255);
    }

    /** Current chevrons and wind streaks in each lane: the water you are choosing between. */
    private void drawLaneWater(Canvas c, float w, float waterTop, float waterBottom, double you, float ppm, float dt) {
        // Square caps, not round: a round-capped sloped line is tessellated on the CPU as a path, a
        // square-capped one is a single rectangle - and at 2 px the ends look the same. ~350 a frame.
        scenePaint.setStrokeCap(Paint.Cap.SQUARE);
        float step = dp(90f);
        double scroll = you * ppm;
        for (int l = 0; l < LANES; l++) {
            float y = laneY(l, waterTop, waterBottom);
            float cur = laneCurrent(l);
            float strength = Math.min(1f, Math.abs(cur) / CURRENT_MAX);
            // The chevrons drift with the current relative to the water, fast enough to read.
            chevronDrift[l] += (cur / CURRENT_MAX) * dp(70f) * dt;
            float off = (float) (((scroll - chevronDrift[l]) % step + step) % step);
            int alpha = (int) (30 + 110 * strength);
            scenePaint.setColor((alpha << 24) | (cur >= 0 ? 0x0035D0BA : 0x00F0655D));
            scenePaint.setStrokeWidth(dp(2.2f));
            float dir = cur >= 0 ? 1f : -1f;
            float arm = dp(6f);
            for (float x = -off; x < w + step; x += step) {
                for (int row = -1; row <= 1; row += 2) {
                    float cy = y + row * dp(46f);
                    c.drawLine(x - dir * arm, cy - arm * 0.8f, x, cy, scenePaint);
                    c.drawLine(x - dir * arm, cy + arm * 0.8f, x, cy, scenePaint);
                }
            }
            // Wind: streaks racing across the lane in its direction, brighter as it blows harder.
            float wind = laneWind(l);
            float ws = Math.min(1f, Math.abs(wind) / WIND_MAX);
            if (ws > 0.15f) {
                scenePaint.setColor(((int) (90 * ws) << 24) | 0x00E6EDF7);
                scenePaint.setStrokeWidth(dp(1.3f));
                float len = dp(26f) + dp(30f) * ws;
                for (int k = 0; k < 4; k++) {
                    double travel = sessionSeconds * dp(420f) * (0.5 + 0.5 * ws) + k * w * 0.29 + l * dp(173f);
                    float x = (float) (travel % (w + len));
                    if (wind < 0) {
                        x = w - x;
                    }
                    float sy = y + (k - 1.5f) * dp(16f) + (float) Math.sin(sessionSeconds * 3 + k + l) * dp(3f);
                    c.drawLine(x, sy, x - Math.signum(wind) * len, sy, scenePaint);
                }
            }
        }
        scenePaint.setStrokeCap(Paint.Cap.BUTT);
    }

    /** The lane's water on the left: current plus wind as one figure, with a nudge toward the best lane. */
    private void drawLaneTags(Canvas c, float waterTop, float waterBottom) {
        if (state == State.FINISHED) {
            return;
        }
        for (int l = 0; l < LANES; l++) {
            float y = laneY(l, waterTop, waterBottom);
            float b = laneBoost(l);
            // A glass tag tall enough to hold its LANE caption, which used to sit on the box's edge.
            boolean mine = l == youLane;
            panel(c, P_LANE + l, dp(6f), y - dp(27f), dp(64f), y + dp(12f), dp(8f),
                    mine ? 0xD8153A3A : 0xC0172234, mine ? 0xE00A2224 : 0xC80A0E14,
                    mine ? 0x9935D0BA : GLASS_EDGE);
            if (mine) {
                scenePaint.setStyle(Paint.Style.FILL);
                scenePaint.setColor(ACCENT);
                rect.set(dp(6f), y - dp(19f), dp(9f), y + dp(4f));
                c.drawRoundRect(rect, dp(1.5f), dp(1.5f), scenePaint);
            }
            rect.set(dp(6f), y - dp(27f), dp(64f), y + dp(12f));
            scenePaint.setStyle(Paint.Style.FILL);
            if (bestWorthIt && l == bestLane) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 8);
                scenePaint.setStyle(Paint.Style.STROKE);
                scenePaint.setStrokeWidth(dp(2f));
                scenePaint.setColor(((int) (120 + 135 * pulse) << 24) | 0x00F5C518);
                rect.inset(-dp(2f), -dp(2f));
                c.drawRoundRect(rect, dp(10f), dp(10f), scenePaint);
                scenePaint.setStyle(Paint.Style.FILL);
                bold(c, "TAP", dp(70f), y + dp(4f), 10f, WARN, Paint.Align.LEFT);
            }
            bold(c, boostText(b), dp(35f), y + dp(4f), 11f, b >= 0 ? ACCENT : BAD, Paint.Align.CENTER);
            label(c, LANE_NAME[l], dp(35f), y - dp(15f), 8f, DIM, Paint.Align.CENTER);
        }
    }

    private void drawBubble(Canvas c, float w, float waterTop, float waterBottom) {
        if (bubbleCrew < 0 || bubbleCrew >= crewCount() || sessionSeconds >= bubbleUntil || state == State.FINISHED) {
            return;
        }
        float cxw = crewX[bubbleCrew];
        float x = Math.max(dp(150f), Math.min(w - dp(150f), cxw));
        float y = Math.max(waterTop + dp(16f), crewDrawY[bubbleCrew] - boatPx * 0.30f - dp(22f));
        float half = bubblePaint.measureText(bubble) / 2f + dp(10f);
        float life = (float) (bubbleUntil - sessionSeconds);
        float pop = Math.min(1f, (2.8f - life) * 8f);
        int col = crewColor(bubbleCrew);
        rect.set(x - half * pop, y - dp(24f), x + half * pop, y);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x50000000);
        rect.offset(dp(2f), dp(3f));
        c.drawRoundRect(rect, dp(9f), dp(9f), scenePaint);
        rect.offset(-dp(2f), -dp(3f));
        scenePaint.setColor(0xFFF4F4F4);
        c.drawRoundRect(rect, dp(9f), dp(9f), scenePaint);
        c.drawCircle(cxw < x - dp(20f) ? x - dp(12f) : x + dp(8f), y + dp(4f), dp(4f), scenePaint);
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeWidth(dp(2f));
        scenePaint.setColor(col);
        c.drawRoundRect(rect, dp(9f), dp(9f), scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        if (pop >= 1f) {
            bubblePaint.setColor(0xFF111111);
            c.drawText(bubble, x, y - dp(8f), bubblePaint);
        }
    }

    /**
     * The crews that have joined you, rowing behind you in your own boat, in boat space. They swing
     * with your stroke: forward on the drive, sliding back up the slide on the recovery.
     */
    private void drawMates(Canvas c, float len, float ph) {
        int n = mates.size();
        if (n == 0) {
            return;
        }
        scenePaint.setStyle(Paint.Style.FILL);
        float r = len * 0.032f;
        for (int m = 0; m < n; m++) {
            float mx = -len * 0.22f - m * len * 0.095f + ph * len * 0.03f;
            float my = (float) Math.sin(sessionSeconds * 3 + m) * len * 0.004f;
            // The oars first, so the rower sits over them.
            double a = Math.PI * (0.22 + 0.48 * ph);
            scenePaint.setStrokeWidth(Math.max(dp(2f), len * 0.012f));
            scenePaint.setStyle(Paint.Style.STROKE);
            scenePaint.setColor(0xCCE6EDF7);
            float ox = (float) Math.cos(a) * len * 0.13f;
            float oy = (float) Math.sin(a) * len * 0.13f;
            c.drawLine(mx, my, mx - ox, my + oy, scenePaint);
            c.drawLine(mx, my, mx - ox, my - oy, scenePaint);
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(0xFF0B1322);
            c.drawCircle(mx, my, r * 1.3f, scenePaint);
            scenePaint.setColor(MATE_COLORS[m % MATE_COLORS.length]);
            c.drawCircle(mx, my, r, scenePaint);
        }
    }
    /** A shout from your own boat: your crew, at the pushes and the sprint. */
    private void drawMateBubble(Canvas c, float x, float y) {
        if (mates.isEmpty() || sessionSeconds >= mateBubbleUntil || state == State.FINISHED) {
            return;
        }
        float bx = x - dp(40f);
        float by = y - dp(46f);
        float half = bubblePaint.measureText(mateBubble) / 2f + dp(9f);
        scenePaint.setStyle(Paint.Style.FILL);
        rect.set(bx - half, by - dp(22f), bx + half, by);
        scenePaint.setColor(0x50000000);
        rect.offset(dp(2f), dp(3f));
        c.drawRoundRect(rect, dp(9f), dp(9f), scenePaint);
        rect.offset(-dp(2f), -dp(3f));
        scenePaint.setColor(0xF2E8FBF6);
        c.drawRoundRect(rect, dp(9f), dp(9f), scenePaint);
        c.drawCircle(bx + dp(10f), by + dp(4f), dp(4f), scenePaint);
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeWidth(dp(2f));
        scenePaint.setColor(ACCENT);
        c.drawRoundRect(rect, dp(9f), dp(9f), scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        bubblePaint.setColor(0xFF10312A);
        c.drawText(mateBubble, bx, by - dp(7f), bubblePaint);
    }

    /**
     * The push prompt: a crew is making a move, and you have eighteen seconds to answer it. The bar
     * fills from your own average at the moment it opened to four percent above it.
     */
    private void drawPush(Canvas c, float w, float hudH) {
        if (state != State.RACING) {
            return;
        }
        float cx = w / 2f;
        // Sits in the band between the gap figure and the water, clear of the boats.
        float y = hudH - dp(58f);
        if (pushCrew < 0) {
            if (sessionSeconds < pushResultUntil) {
                bold(c, pushResult, cx + dp(1.5f), y + dp(22f), 16f, 0xB0000000, Paint.Align.CENTER);
                bold(c, pushResult, cx, y + dp(20f), 16f, pushResultGood ? ACCENT : BAD, Paint.Align.CENTER);
            }
            return;
        }
        int crew = Math.min(pushCrew, crewCount() - 1);
        float left = (float) Math.max(0, pushUntil - sessionSeconds);
        float avg = pushTime > 0.3 ? (float) (pushSum / pushTime) : 0f;
        float fill = Math.max(0f, Math.min(1f, (float) ((avg / pushBase - 1.0) / 0.04)));
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 9);
        int crewRgb = crewColor(crew) & 0x00FFFFFF;
        float halfW = Math.max(dp(165f), pushW / 2f + dp(18f));
        // The crew's colour bleeds into the glass while its move is live.
        Fx.glow(c, cx, y + dp(27f), dp(200f), ((int) (0x20 + 0x30 * pulse) << 24) | crewRgb);
        panel(c, P_PUSH, cx - halfW, y, cx + halfW, y + dp(54f), dp(12f), GLASS_TOP, GLASS_BOT,
                (((int) (130 + 120 * pulse)) << 24) | crewRgb);
        scenePaint.setStyle(Paint.Style.STROKE);
        scenePaint.setStrokeWidth(dp(2f));
        scenePaint.setColor((((int) (130 + 120 * pulse)) << 24) | crewRgb);
        rect.set(cx - halfW, y, cx + halfW, y + dp(54f));
        c.drawRoundRect(rect, dp(12f), dp(12f), scenePaint);
        scenePaint.setStyle(Paint.Style.FILL);
        bold(c, pushTitle, cx, y + dp(17f), 15f * (1f + 0.03f * pulse), crewColor(crew), Paint.Align.CENTER);
        pushW = textPaint.measureText(pushTitle);
        float bw = dp(290f);
        float bx = cx - bw / 2f;
        float by = y + dp(25f);
        bar(c, bx, by, bx + bw, by + dp(8f), fill, fill >= 1f ? 0xFF35D0BA : fill > 0.4f ? 0xFFF5C518 : 0xFFF0655D);
        // The window running out, under the response bar.
        scenePaint.setColor(0x66FFFFFF);
        float run = bw * (left / PUSH_SECONDS);
        if (run > dp(2f)) {
            rect.set(bx, by + dp(11f), bx + run, by + dp(13f));
            c.drawRoundRect(rect, dp(1f), dp(1f), scenePaint);
        }
        label(c, fill >= 1f ? "THAT'S IT - HOLD IT" : liftText(Math.round(left)),
              cx, y + dp(49f), 9.5f, TEXT, Paint.Align.CENTER);
    }

    /** The handicap chip, the week's series pips and the crew strip, across the top of the HUD. */
    private void drawRaceChips(Canvas c, float w, float dt) {
        if (state == State.FINISHED) {
            return;
        }
        float cx = w * 0.42f;
        float y0 = dp(8f);
        panel(c, P_CHIP, cx - dp(78f), y0, cx + dp(78f), y0 + dp(30f), dp(9f),
                handicapOn ? 0xD8173A44 : 0xC0202634, handicapOn ? 0xE00A1E26 : 0xC8121620,
                handicapOn ? 0x9935D0BA : 0x664A5568);
        String v = !handicapOn ? "LEVEL" : signedM(handicapShown);
        bold(c, v, cx, y0 + dp(15f), 13f, handicapOn ? (handicap() >= 0 ? WARN : ACCENT) : DIM, Paint.Align.CENTER);
        label(c, handicapOn ? "FIELD'S HANDICAP  ·  TAP" : "HANDICAP OFF  ·  TAP", cx, y0 + dp(26f), 8f,
                FAINT, Paint.Align.CENTER);

        // Best of three, this week.
        float sx = w * 0.58f;
        drawSeriesPips(c, sx, y0 + dp(13f), false);
        label(c, seriesLine, sx, y0 + dp(26f), 8f, seriesDecided ? (seriesYou >= 2 ? ACCENT : BAD) : FAINT,
                Paint.Align.CENTER);
        if (!mateStrip.isEmpty()) {
            label(c, mateStrip, cx, y0 + dp(38f), 8.5f, ACCENT, Paint.Align.CENTER);
        }
    }

    /** YOU ●●○ against THEM ●○○, with the pip just won popping at the finish. */
    private void drawSeriesPips(Canvas c, float cx, float y, boolean big) {
        float r = big ? dp(8f) : dp(4.5f);
        float step = big ? dp(22f) : dp(12f);
        float inset = big ? dp(46f) : dp(26f);
        label(c, "YOU", cx - inset - step * 2.6f, y + r * 0.6f, big ? 12f : 8f, DIM, Paint.Align.RIGHT);
        label(c, "FIELD", cx + inset + step * 2.6f, y + r * 0.6f, big ? 12f : 8f, DIM, Paint.Align.LEFT);
        scenePaint.setStyle(Paint.Style.FILL);
        for (int k = 0; k < 3; k++) {
            for (int side = 0; side < 2; side++) {
                boolean won = side == 0 ? k < seriesYou : k < seriesThem;
                float x = side == 0 ? cx - inset - step * (2 - k) : cx + inset + step * k;
                boolean pop = state == State.FINISHED && seriesPipPop == k && (side == 0) == seriesPipMine
                        && won;
                float rr = pop ? r * (1f + 0.35f * (float) Math.abs(Math.sin(sessionSeconds * 6))) : r;
                scenePaint.setColor(won ? (side == 0 ? ACCENT : BAD) : 0x33FFFFFF);
                c.drawCircle(x, y, rr, scenePaint);
                if (!won) {
                    scenePaint.setStyle(Paint.Style.STROKE);
                    scenePaint.setStrokeWidth(dp(1.2f));
                    scenePaint.setColor(0x55FFFFFF);
                    c.drawCircle(x, y, rr, scenePaint);
                    scenePaint.setStyle(Paint.Style.FILL);
                } else {
                    // A glint on a won pip, so it reads as a medal rather than a dot.
                    scenePaint.setColor(0x80FFFFFF);
                    c.drawCircle(x - rr * 0.3f, y - rr * 0.32f, rr * 0.36f, scenePaint);
                }
            }
        }
    }

    /** The last 250 m: gold pulses at the lane edges and speed lines once you are pushing. */
    private void drawSprintWater(Canvas c, float w, float waterTop, float waterBottom, float speed) {
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6);
        int a = (int) (70 + 100 * pulse + 80 * sprintFlash);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor((Math.min(255, a) << 24) | 0x00F5C518);
        c.drawRect(0, waterTop, w, waterTop + dp(5f), scenePaint);
        c.drawRect(0, waterBottom - dp(5f), w, waterBottom, scenePaint);
        if (speed > profile.typicalSpeed()) {
            c.save();
            c.clipRect(0, waterTop, w, waterBottom);
            Fx.speedLines(c, scenePaint, w, waterBottom, speed + 0.8f, sessionSeconds, dp(1f));
            c.restore();
        }
    }

    private void drawHud(Canvas c, float w, float h, float hudH, float speed, double gap, int lead) {
        String gapText;
        int gapColor;
        if (state == State.READY) {
            gapText = "TAKE A STROKE";
            gapColor = DIM;
        } else {
            gapText = signedM(gap);
            gapColor = gap >= 0 ? ACCENT : BAD;
        }
        String under;
        if (state == State.READY) {
            under = "the clock starts when you do  ·  tap a lane to choose your water";
        } else if (crewCount() > 1) {
            under = gap >= 0 ? "LEADING THE FIELD" : behindText(lead);
        } else {
            under = gap >= 0 ? "AHEAD" : "BEHIND";
        }
        boolean sprintHud = sprinting && state == State.RACING;
        boolean bannerHud = !sprintHud && sessionSeconds < splitBannerUntil && state == State.RACING
                // The push panel is drawn last and lands in this same band: a live call owns it.
                && pushCrew < 0 && sessionSeconds >= pushResultUntil;

        // The gap card: one glass panel that grows to hold the split banner or the sprint call, edged
        // and lit in the colour of the gap so it reads from the seat before the number does.
        float gy = hudH * 0.55f;
        float cardW = Math.max(dp(170f), gapPanelW + dp(44f));
        float cardBottom = sprintHud ? gy + dp(82f) : bannerHud ? gy + dp(70f) : gy + dp(28f);
        int gapRgb = gapColor & 0x00FFFFFF;
        panel(c, sprintHud ? P_GAP_SPRINT : bannerHud ? P_GAP_BANNER : P_GAP, w / 2f - cardW / 2f, gy - dp(48f),
                w / 2f + cardW / 2f, cardBottom, dp(14f), GLASS_TOP, GLASS_BOT, (0x88 << 24) | gapRgb);
        if (state != State.READY) {
            Fx.glow(c, w / 2f, gy - dp(16f), dp(90f), 0x30000000 | gapRgb);
            // A coloured bar under the top edge: green when you lead, red when you trail.
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor((0xC0 << 24) | gapRgb);
            rect.set(w / 2f - cardW * 0.3f, gy - dp(48f), w / 2f + cardW * 0.3f, gy - dp(45f));
            c.drawRoundRect(rect, dp(1.5f), dp(1.5f), scenePaint);
        }
        float gapSize = state == State.READY ? 22f : 44f;
        bold(c, gapText, w / 2f + dp(2f), gy + dp(3f), gapSize, 0x90000000, Paint.Align.CENTER);
        bold(c, gapText, w / 2f, gy, gapSize, gapColor, Paint.Align.CENTER);
        float widest = textPaint.measureText(gapText);
        label(c, under, w / 2f, gy + dp(20f), 10f, DIM, Paint.Align.CENTER);
        widest = Math.max(widest, dimPaint.measureText(under));

        if (sprintHud) {
            widest = Math.max(widest, drawSprintHud(c, w, hudH, speed));
        } else if (bannerHud) {
            bold(c, splitBanner, w / 2f, gy + dp(46f), 16f, WARN, Paint.Align.CENTER);
            widest = Math.max(widest, textPaint.measureText(splitBanner));
            label(c, splitBannerSub, w / 2f, gy + dp(62f), 10f, TEXT, Paint.Align.CENTER);
            widest = Math.max(widest, dimPaint.measureText(splitBannerSub));
        }
        gapPanelW = widest;

        // Your pace on the left, the field's on the right, each on its own card.
        float py = hudH * 0.5f;
        String yourPace = paceC(speed);
        glass(c, P_PACE_L, dp(6f), py - dp(30f), dp(16f) + Math.max(dp(80f), paceLW) + dp(12f), py + dp(23f));
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(ACCENT);
        rect.set(dp(6f), py - dp(20f), dp(9f), py + dp(13f));
        c.drawRoundRect(rect, dp(1.5f), dp(1.5f), scenePaint);
        bold(c, yourPace, dp(16f), py, 22f, TEXT, Paint.Align.LEFT);
        float lw = textPaint.measureText(yourPace);
        label(c, "YOUR PACE /500", dp(16f), py + dp(16f), 9f, DIM, Paint.Align.LEFT);
        paceLW = Math.max(lw, dimPaint.measureText("YOUR PACE /500"));
        String rv = rightHudValue();
        String rc = rightHudCaption();
        glass(c, P_PACE_R, w - dp(16f) - Math.max(dp(80f), paceRW) - dp(12f), py - dp(30f), w - dp(6f), py + dp(23f));
        scenePaint.setColor(BLUE);
        rect.set(w - dp(9f), py - dp(20f), w - dp(6f), py + dp(13f));
        c.drawRoundRect(rect, dp(1.5f), dp(1.5f), scenePaint);
        bold(c, rv, w - dp(16f), py, 22f, BLUE, Paint.Align.RIGHT);
        float rw = textPaint.measureText(rv);
        label(c, rc, w - dp(16f), py + dp(16f), 9f, DIM, Paint.Align.RIGHT);
        paceRW = Math.max(rw, dimPaint.measureText(rc));

        drawSplitTable(c, w, hudH);
        if (crewCount() > 1) {
            drawStandings(c, w, hudH);
        }

        // Footer stats, on a glass strip with dividers between the figures.
        float fy = h - dp(14f);
        float col = w / 5f;
        // Opaque: the near-bank crowd stands right behind it.
        panel(c, P_FOOTER, dp(10f), h - dp(56f), w - dp(10f), h - dp(4f), dp(10f), 0xF81A2638, 0xFC0A111C,
                GLASS_EDGE);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x22FFFFFF);
        for (int k = 1; k < 5; k++) {
            c.drawRect(col * k - dp(0.5f), h - dp(46f), col * k + dp(0.5f), h - dp(14f), scenePaint);
        }
        stat(c, col * 0.5f, fy, intStr(Math.max(0, Math.round(raceDistance()))), ofText);
        stat(c, col * 1.5f, fy, clockC(raceTime()), "TIME");
        stat(c, col * 2.5f, fy, status == null ? "0" : intStr(status.strokeRate), "SPM");
        stat(c, col * 3.5f, fy, status == null ? "0" : intStr(status.watts), "WATTS");
        stat(c, col * 4.5f, fy, boostText(boostAt(youLanePos)), LANE_WATER[youLane]);
    }

    /** Countdown, how hard you are pushing against your own range, and the one boat in reach. */
    private float drawSprintHud(Canvas c, float w, float hudH, float speed) {
        float left = (float) Math.max(0, raceMeters - raceDistance());
        float y = hudH * 0.55f + dp(46f);
        float pulse = 1f + 0.06f * (float) Math.sin(sessionSeconds * 8);
        String head = sprintHead(left);
        bold(c, head, w / 2f, y, 17f * pulse, WARN, Paint.Align.CENTER);
        float widest = textPaint.measureText(head);
        // The bar fills from your usual speed to a little past your top end.
        double lo = profile.typicalSpeed();
        double hi = profile.highSpeed() * 1.03;
        float fill = (float) Math.max(0, Math.min(1, (speed - lo) / Math.max(0.1, hi - lo)));
        float bw = dp(220f);
        float bx = w / 2f - bw / 2f;
        float by = y + dp(8f);
        bar(c, bx, by, bx + bw, by + dp(7f), fill, fill >= 1f ? 0xFFF5C518 : fill > 0.5f ? 0xFF35D0BA : 0xFF6F8CFF);
        // The target: the nearest crew ahead to catch, else the nearest behind to hold off.
        double you = raceDistance();
        int ahead = -1;
        int behind = -1;
        for (int i = 0; i < crewCount(); i++) {
            double g = crewDistance(i) - you;
            if (g >= 0 && crewFinish[i] < 0 && (ahead < 0 || g < crewDistance(ahead) - you)) {
                ahead = i;
            } else if (g < 0 && (behind < 0 || g > crewDistance(behind) - you)) {
                behind = i;
            }
        }
        String target = fill >= 1f ? "FLAT OUT!" : pushPast(hi);
        if (ahead >= 0 && crewDistance(ahead) - you < 40) {
            target = sprintTarget(ahead, true, crewDistance(ahead) - you);
        } else if (ahead < 0 && behind >= 0 && you - crewDistance(behind) < 30) {
            target = sprintTarget(behind, false, you - crewDistance(behind));
        }
        label(c, target, w / 2f, by + dp(20f), 10f, TEXT, Paint.Align.CENTER);
        return Math.max(widest, Math.max(bw, dimPaint.measureText(target)));
    }

    private void drawSplitTable(Canvas c, float w, float hudH) {
        int n = splitCount();
        if (n < 2) {
            return;
        }
        float x = w * 0.14f;
        float y = dp(22f);
        // Six rows ending at the marker you are rowing toward, so the live 'to go' row is always shown.
        int first = Math.max(1, Math.min(youNextSplit, n) - 5);
        int rows = Math.min(6, n - first + 1);
        glass(c, P_SPLITS, x - dp(12f), y - dp(16f), x + Math.max(dp(150f), splitsW) + dp(14f),
                y + dp(16f) * rows + dp(8f));
        label(c, "SPLITS  /500   vs FASTEST", x, y, 9f, DIM, Paint.Align.LEFT);
        float widest = dimPaint.measureText("SPLITS  /500   vs FASTEST");
        int shown = 0;
        for (int k = first; k <= n && shown < 6; k++, shown++) {
            float ry = y + dp(16f) * (shown + 1);
            String row;
            if (splitRows[k] != null) {
                row = splitRows[k];
                label(c, row, x, ry, 11f, splitRowColor[k], Paint.Align.LEFT);
            } else if (k == youNextSplit && state == State.RACING) {
                double toGo = k * 500.0 - raceDistance();
                // The live row: a faint accent bar marks the 500 you are rowing.
                scenePaint.setStyle(Paint.Style.FILL);
                scenePaint.setColor(0x1C35D0BA);
                rect.set(x - dp(6f), ry - dp(12f), x + Math.max(dp(150f), splitsW) + dp(6f), ry + dp(4f));
                c.drawRoundRect(rect, dp(4f), dp(4f), scenePaint);
                int tg = (int) Math.round(toGo);
                if (k != liveRowK || tg != liveRowToGo) {
                    liveRowK = k;
                    liveRowToGo = tg;
                    liveRow = String.format(java.util.Locale.US, "%5d m   %d m to go", k * 500, tg);
                }
                row = liveRow;
                label(c, row, x, ry, 11f, DIM, Paint.Align.LEFT);
            } else {
                row = splitRowEmpty[k];
                label(c, row, x, ry, 11f, FAINT, Paint.Align.LEFT);
            }
            widest = Math.max(widest, dimPaint.measureText(row));
        }
        splitsW = widest;
    }

    /** The field in order, with each crew's gap to you. */
    private void drawStandings(Canvas c, float w, float hudH) {
        int n = Math.min(MAX_CREWS, crewCount());
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        for (int i = 1; i < n; i++) {
            int v = order[i];
            int j = i - 1;
            while (j >= 0 && crewDistance(order[j]) < crewDistance(v)) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = v;
        }
        double you = raceDistance();
        float x = w * 0.68f;
        float y = dp(22f);
        float right = x + dp(150f) + Math.max(dp(40f), standGapW) + dp(14f);
        glass(c, P_STANDINGS, x - dp(12f), y - dp(16f), right, y + dp(17f) * (n + 1) + dp(8f));
        label(c, "STANDINGS", x, y, 9f, DIM, Paint.Align.LEFT);
        float gapW = 0f;
        int row = 1;
        boolean youDrawn = false;
        for (int r = 0; r <= n; r++) {
            float ry = y + dp(17f) * row;
            if (!youDrawn && (r == n || you >= crewDistance(order[r]))) {
                // Your row carries a highlight, so your place reads at a glance.
                scenePaint.setStyle(Paint.Style.FILL);
                scenePaint.setColor(0x2635D0BA);
                rect.set(x - dp(6f), ry - dp(13f), right - dp(6f), ry + dp(4f));
                c.drawRoundRect(rect, dp(4f), dp(4f), scenePaint);
                bold(c, YOU_ROW[Math.min(YOU_ROW.length - 1, row - 1)], x, ry, 12f, ACCENT, Paint.Align.LEFT);
                youDrawn = true;
                row++;
                r--;
                continue;
            }
            if (r == n) {
                break;
            }
            int i = order[r];
            double g = crewDistance(i) - you;
            bold(c, standRow(row, i), x, ry, 12f, crewColor(i), Paint.Align.LEFT);
            String gs = signedM(g);
            label(c, gs, x + dp(150f), ry, 11f, g >= 0 ? BAD : DIM, Paint.Align.LEFT);
            gapW = Math.max(gapW, dimPaint.measureText(gs));
            row++;
        }
        standGapW = gapW;
    }

    private void stat(Canvas c, float x, float y, String value, String caption) {
        bold(c, value, x, y - dp(12f), 18f, TEXT, Paint.Align.CENTER);
        label(c, caption, x, y + dp(2f), 8.5f, DIM, Paint.Align.CENTER);
    }

    private void nextRaceText() {
        if (finishHcpFor != nextFieldMetres || finishHcpOn != handicapOn) {
            finishHcpFor = nextFieldMetres;
            finishHcpOn = handicapOn;
            finishHcp = String.format(java.util.Locale.US, "NEXT RACE: THE FIELD STARTS %.0f m %s%s",
                    Math.abs(nextFieldMetres), nextFieldMetres >= 0 ? "UP" : "BACK",
                    handicapOn ? "" : "  (HANDICAP OFF)");
        }
    }

    /** Places, margins, splits and a last word from the field - worked out once, drawn every frame. */
    private void buildResults(int crews) {
        finishPlace = 1;
        int lead = -1;
        int beaten = -1;
        for (int i = 0; i < crews; i++) {
            resultTime[i] = crewFinishTime(i);
            if (resultTime[i] < finishTime) {
                finishPlace++;
                if (lead < 0 || resultTime[i] < resultTime[lead]) {
                    lead = i;
                }
            } else if (beaten < 0 || resultTime[i] < resultTime[beaten]) {
                beaten = i;
            }
        }
        resultWon = finishPlace == 1;
        resultTitle = resultWon ? winText() : loseText();
        if (crews > 1 && !resultWon) {
            resultTitle = placeText(finishPlace) + " OF " + (crews + 1) + "  ·  " + resultTitle;
        }
        int ref = lead >= 0 ? lead : beaten;
        double margin = ref >= 0 ? finishTime - resultTime[ref] : 0;
        resultMargin = String.format(java.util.Locale.US, "%s %s by %.1f s   ·   %s /500 average",
                margin <= 0 ? "ahead of" : "behind", ref >= 0 ? crewName(ref) : "", Math.abs(margin),
                PersonalBests.formatPace((float) (finishTime / (raceMeters / 500.0))));
        for (int i = 0; i < crews; i++) {
            double d = resultTime[i] - finishTime;
            resultRows[i] = String.format(java.util.Locale.US, "%s   %s   (%s%.1f s)", crewName(i),
                    clock(resultTime[i]), d >= 0 ? "+" : "−", Math.abs(d));
        }
        StringBuilder sb = new StringBuilder();
        for (int k = 1; k <= splitCount(); k++) {
            if (youSplit[k] >= 0) {
                if (sb.length() > 0) {
                    sb.append("  ·  ");
                }
                sb.append(PersonalBests.formatPace((float) (youSplit[k] - (k > 1 ? youSplit[k - 1] : 0))));
            }
        }
        resultSplits = sb.length() > 0 && splitCount() > 1 ? "SPLITS  " + sb : "";
        // The crew that beat you gloats; if nobody did, the closest one concedes.
        resultQuote = "";
        int speaker = lead >= 0 ? lead : beaten;
        if (speaker >= 0) {
            String line = taunt(speaker, lead >= 0 ? SAY_WON : SAY_LOST);
            if (line != null) {
                resultQuote = crewName(speaker) + ":  \"" + line + "\"";
            }
        }
        if (pushCrew >= 0) {
            endPush();
        }
        scoreSeries();
        adjustHandicap(crews);
        recruit(crews);
        // What the field will start with next time: the learned stagger plus the crew, the new mate
        // included. mateMetres itself is left alone so this race's positions and replay do not move.
        nextFieldMetres = handicapNext + mates.size() * MATE_METRES;
        buildAnalysis(crews);
        // The finish card's lines, worked out here once rather than in every frame it is shown.
        finishPushes = "PUSHES ANSWERED  " + pushesAnswered + " OF " + pushesCalled;
        finishBest = bests.has("time." + raceMeters) ? "best " + clock(bests.get("time." + raceMeters, 0)) : "";
        finishRecruit = recruited == null ? "" : recruited + " JOIN YOUR CREW";
        finishHcpFor = Float.NaN;
    }

    /* ---------- the week's best-of-three ---------- */

    private void scoreSeries() {
        if (seriesDecided) {
            return;
        }
        if (resultWon) {
            seriesYou++;
            seriesPipPop = seriesYou - 1;
            seriesPipMine = true;
        } else {
            seriesThem++;
            seriesPipPop = seriesThem - 1;
            seriesPipMine = false;
        }
        bests.putString(seriesKey(), seriesWeek + "|" + seriesYou + "|" + seriesThem);
        seriesDecided = seriesYou >= 2 || seriesThem >= 2;
        if (seriesDecided) {
            if (seriesYou >= 2) {
                bests.putFloat("race.series.wins", bests.get("race.series.wins", 0f) + 1f);
                seriesLine = "SERIES WON  " + seriesYou + " - " + seriesThem;
            } else {
                seriesLine = "SERIES LOST  " + seriesYou + " - " + seriesThem;
            }
        } else {
            seriesLine = "SERIES  " + seriesYou + " - " + seriesThem + "  ·  RACE "
                    + Math.min(3, seriesYou + seriesThem + 1) + " OF 3";
        }
    }

    /** True while the last race decided the week, for the finish screen's banner. */
    private boolean seriesJustDecided() {
        return seriesDecided && seriesPipPop >= 0;
    }

    /* ---------- the learning handicap ---------- */

    /**
     * Moves the stagger by 60% of the margin of this race, converted to metres at the speed you
     * actually rowed. Winning by ten seconds hands the field about six seconds of it back next time,
     * so the race converges on a finish you can see rather than on a procession either way.
     */
    private void adjustHandicap(int crews) {
        // A race run level measured the raw gap, not the gap the stagger leaves. Feeding that margin
        // into a stagger it was not rowed against would move it by the whole handicap twice over.
        if (!handicapOn) {
            handicapNext = handicapMetres;
            return;
        }
        double best = -1;
        for (int i = 0; i < crews; i++) {
            if (best < 0 || resultTime[i] < best) {
                best = resultTime[i];
            }
        }
        if (best < 0 || finishTime <= 0) {
            handicapNext = handicapMetres;
            return;
        }
        double yourSpeed = raceMeters / finishTime;
        handicapNext = clampHandicap((float) (handicapMetres + 0.6 * (best - finishTime) * yourSpeed));
        bests.putFloat(handicapKey(), handicapNext);
    }

    /* ---------- the crew ---------- */

    private void recruit(int crews) {
        recruited = null;
        recruitAnim = 0;
        if (mates.size() >= MAX_MATES) {
            return;
        }
        // One at a time: a joining is a moment, not a list.
        for (int i = 0; i < crews; i++) {
            if (crewRecruitable(i) && resultTime[i] > finishTime && !mates.contains(crewName(i))) {
                mates.add(crewName(i));
                recruited = crewName(i);
                saveMates();
                return;
            }
        }
    }

    /* ---------- the split-by-split page ---------- */

    /**
     * The reference crew and its 500 m times. A recording is preferred - that is the boat you are
     * really measuring yourself against - otherwise the fastest crew. Markers a crew had not reached
     * when you finished are projected from where it was and how fast it was going, and flagged.
     */
    private void buildAnalysis(int crews) {
        analysisCrew = -1;
        for (int i = 0; i < crews; i++) {
            if (crewIsRecording(i)) {
                analysisCrew = i;
                break;
            }
        }
        if (analysisCrew < 0) {
            for (int i = 0; i < crews; i++) {
                if (analysisCrew < 0 || resultTime[i] < resultTime[analysisCrew]) {
                    analysisCrew = i;
                }
            }
        }
        analysisWon = "";
        analysisLost = "";
        if (analysisCrew < 0) {
            return;
        }
        int n = splitCount();
        double now = finishTime;
        double dNow = crewDistance(analysisCrew);
        double sNow = Math.max(0.5, crewSpeed(analysisCrew));
        float fieldStart = Math.max(0f, handicap());
        for (int k = 1; k <= n; k++) {
            // Segment k runs from (k-1)*500 to k*500. If it starts behind the field's start line the
            // crew never rowed it, so it is not a segment either boat can be judged on.
            analysisPreStart[k] = (k - 1) * 500.0 < fieldStart;
            double t = crewSplit[analysisCrew][k];
            if (t >= 0) {
                analysisSplit[k] = t;
                analysisProjected[k] = false;
            } else if (k * 500.0 <= fieldStart) {
                analysisSplit[k] = 0;             // already past it at the gun
                analysisProjected[k] = false;
            } else {
                analysisSplit[k] = now + (k * 500.0 - dNow) / sNow;
                analysisProjected[k] = true;
            }
        }
        // Where the race turned: the segment you took most out of them, and the one that cost most.
        double bestGain = 0;
        double worstLoss = 0;
        for (int k = 1; k <= n; k++) {
            if (youSplit[k] < 0 || analysisPreStart[k]) {
                continue;
            }
            double yours = youSplit[k] - (k > 1 ? youSplit[k - 1] : 0);
            double theirs = analysisSplit[k] - (k > 1 ? analysisSplit[k - 1] : 0);
            double d = theirs - yours;
            if (d > bestGain) {
                bestGain = d;
                analysisWon = String.format(java.util.Locale.US, "BEST 500: %d–%d m, %.1f s taken",
                        (k - 1) * 500, k * 500, d);
            }
            if (-d > worstLoss) {
                worstLoss = -d;
                analysisLost = String.format(java.util.Locale.US, "WORST 500: %d–%d m, %.1f s lost",
                        (k - 1) * 500, k * 500, -d);
            }
        }
    }

    private void drawFinish(Canvas c, float w, float h, float dt) {
        finishOverlay(c, w, h);
        accentPaint.setColor(ACCENT);
        int crews = Math.min(MAX_CREWS, crewCount());
        int resultCol = resultWon ? ACCENT : BAD;
        int resultRgb = resultCol & 0x00FFFFFF;
        // The result card: glass, edged in the result's colour, with a lit band across its head.
        float sy = h * 0.70f;
        float cardW = Math.max(w * 0.44f, finishW + dp(64f));
        float cardTop = h * 0.20f - dp(44f);
        float cardBottom = sy + (pushesCalled > 0 ? dp(78f) : dp(62f));
        Fx.glow(c, w / 2f, h * 0.20f - dp(8f), dp(220f), 0x30000000 | resultRgb);
        panel(c, P_FINISH, w / 2f - cardW / 2f, cardTop, w / 2f + cardW / 2f, cardBottom, dp(18f),
                0xE41A2638, 0xF00A111C, (0x99 << 24) | resultRgb);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor((0xD0 << 24) | resultRgb);
        rect.set(w / 2f - cardW * 0.32f, cardTop, w / 2f + cardW * 0.32f, cardTop + dp(4f));
        c.drawRoundRect(rect, dp(2f), dp(2f), scenePaint);
        // A divider between the race and the week.
        scenePaint.setColor(0x24FFFFFF);
        c.drawRect(w / 2f - cardW * 0.38f, sy - dp(24f), w / 2f + cardW * 0.38f, sy - dp(23f), scenePaint);

        bold(c, resultTitle, w / 2f + dp(2f), h * 0.20f + dp(2f), 24f, 0x90000000, Paint.Align.CENTER);
        bold(c, resultTitle, w / 2f, h * 0.20f, 24f, resultCol, Paint.Align.CENTER);
        float widest = textPaint.measureText(resultTitle);
        bold(c, clock(finishTime), w / 2f, h * 0.32f, 46f, TEXT, Paint.Align.CENTER);
        label(c, resultMargin, w / 2f, h * 0.32f + dp(24f), 12f, DIM, Paint.Align.CENTER);
        widest = Math.max(widest, dimPaint.measureText(resultMargin));
        float y = h * 0.32f + dp(52f);
        if (crews > 1) {
            for (int i = 0; i < crews; i++) {
                label(c, resultRows[i], w / 2f, y, 12f, crewColor(i), Paint.Align.CENTER);
                widest = Math.max(widest, dimPaint.measureText(resultRows[i]));
                y += dp(18f);
            }
        }
        if (!resultSplits.isEmpty()) {
            label(c, resultSplits, w / 2f, y + dp(8f), 12f, WARN, Paint.Align.CENTER);
            widest = Math.max(widest, dimPaint.measureText(resultSplits));
            y += dp(26f);
        }
        if (newBest) {
            bold(c, "NEW PERSONAL BEST", w / 2f, y + dp(18f), 16f, WARN, Paint.Align.CENTER);
        } else if (!finishBest.isEmpty()) {
            label(c, finishBest, w / 2f, y + dp(18f), 12f,
                    FAINT, Paint.Align.CENTER);
        }
        if (!resultQuote.isEmpty()) {
            label(c, resultQuote, w / 2f, y + dp(44f), 13f, TEXT, Paint.Align.CENTER);
            widest = Math.max(widest, dimPaint.measureText(resultQuote));
        }

        // The week's series, then the handicap the next race will carry.
        drawSeriesPips(c, w / 2f, sy, true);
        bold(c, seriesLine, w / 2f, sy + dp(30f), seriesJustDecided() ? 20f : 14f,
                seriesDecided ? (seriesYou >= 2 ? ACCENT : BAD) : WARN, Paint.Align.CENTER);
        nextRaceText();
        String hcp = finishHcp;
        label(c, hcp, w / 2f, sy + dp(48f), 11f, DIM, Paint.Align.CENTER);
        finishW = Math.max(widest, dimPaint.measureText(hcp));
        if (pushesCalled > 0) {
            label(c, finishPushes, w / 2f, sy + dp(64f), 11f,
                    pushesAnswered * 2 >= pushesCalled ? ACCENT : BAD, Paint.Align.CENTER);
        }

        // A crew joining: their boat pulls alongside and the rower comes aboard.
        if (recruited != null) {
            float ry = h * 0.885f;
            float ease = (float) (1 - Math.pow(1 - recruitAnim, 3));
            float mx = w / 2f - dp(150f) + dp(120f) * ease;
            accentPaint.setColor(ACCENT);
            Fx.glow(c, mx, ry, dp(34f), 0x5535D0BA);
            scenePaint.setStyle(Paint.Style.FILL);
            scenePaint.setColor(MATE_COLORS[(mates.size() - 1) % MATE_COLORS.length]);
            c.drawCircle(mx, ry - (float) Math.abs(Math.sin(recruitAnim * Math.PI)) * dp(22f), dp(7f), scenePaint);
            bold(c, finishRecruit, w / 2f + dp(30f), ry + dp(5f), 17f, ACCENT, Paint.Align.LEFT);
        }
        label(c, splitCount() >= 1 ? "tap for the split-by-split" : "tap to row again", w / 2f, h * 0.955f,
                11f, FAINT, Paint.Align.CENTER);
    }

    /* ---------- page two: split by split, and a replay ---------- */

    /**
     * Every 500 m against the reference crew, with a bar for the seconds taken or lost, the segment
     * that won it and the segment that cost it, and a 12x replay of the two boats down the course.
     */
    private void drawSplitAnalysis(Canvas c, float w, float h, float dt) {
        finishOverlay(c, w, h);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x60040810);
        c.drawRect(0, 0, w, h, scenePaint);
        String who = analysisCrew >= 0 ? crewName(analysisCrew) : "THE FIELD";
        bold(c, "SPLIT BY SPLIT  vs  " + who, w / 2f, h * 0.085f, 21f, ACCENT, Paint.Align.CENTER);
        label(c, String.format(java.util.Locale.US, "%s  ·  %s   your %s, theirs %s", raceMeters + " m",
                        handicapOn ? "handicap " + Math.round(handicap()) + " m" : "level start",
                        clock(finishTime), analysisCrew >= 0 ? clock(resultTime[analysisCrew]) : "--:--"),
                w / 2f, h * 0.085f + dp(18f), 11f, DIM, Paint.Align.CENTER);

        int n = splitCount();
        float top = h * 0.20f;
        float rowH = Math.min(dp(30f), (h * 0.46f) / Math.max(1, n));
        float midX = w * 0.64f;
        float perSecond = dp(26f);      // a second of margin is 26dp of bar
        glass(c, P_ANALYSIS, w * 0.08f, top - dp(24f), w * 0.92f, top + rowH * n + dp(62f));
        // Alternate rows lightly banded, so a row reads straight across at arm's length.
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x0CFFFFFF);
        for (int k = 1; k <= n; k += 2) {
            float y = top + rowH * k + dp(8f);
            c.drawRect(w * 0.08f + dp(8f), y - rowH * 0.5f - dp(4f), w * 0.92f - dp(8f), y + rowH * 0.5f - dp(4f),
                    scenePaint);
        }
        label(c, "YOURS", w * 0.30f, top, 9f, FAINT, Paint.Align.RIGHT);
        label(c, "THEIRS", w * 0.42f, top, 9f, FAINT, Paint.Align.RIGHT);
        label(c, "LOST", midX - dp(40f), top, 9f, FAINT, Paint.Align.RIGHT);
        label(c, "TAKEN", midX + dp(40f), top, 9f, FAINT, Paint.Align.LEFT);
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x33FFFFFF);
        c.drawRect(midX - dp(0.5f), top + dp(6f), midX + dp(0.5f), top + rowH * n + dp(14f), scenePaint);

        for (int k = 1; k <= n; k++) {
            float reveal = Math.max(0f, Math.min(1f, (analysisT - 0.13f * (k - 1)) * 3.5f));
            if (reveal <= 0f) {
                continue;
            }
            float y = top + rowH * k + dp(8f);
            double yours = youSplit[k] >= 0 ? youSplit[k] - (k > 1 ? youSplit[k - 1] : 0) : -1;
            double theirs = analysisCrew >= 0 && !analysisPreStart[k]
                    ? analysisSplit[k] - (k > 1 ? analysisSplit[k - 1] : 0) : -1;
            label(c, (k * 500) + " m", w * 0.18f, y, 11f, FAINT, Paint.Align.RIGHT);
            bold(c, yours > 0 ? PersonalBests.formatPace((float) yours) : "--:--", w * 0.30f, y, 13f, TEXT,
                    Paint.Align.RIGHT);
            String theirsText = analysisCrew < 0 ? "--:--"
                    : analysisPreStart[k] ? "HEAD START"
                    : theirs > 0 ? PersonalBests.formatPace((float) theirs) + (analysisProjected[k] ? "~" : "")
                    : "--:--";
            label(c, theirsText, w * 0.42f, y, 12f,
                    analysisCrew >= 0 && !analysisPreStart[k] ? crewColor(analysisCrew) : DIM, Paint.Align.RIGHT);
            if (yours <= 0 || theirs <= 0) {
                continue;
            }
            float d = (float) (theirs - yours);            // positive: you took time out of them
            float len = Math.min(w * 0.30f, Math.abs(d) * perSecond) * reveal;
            slab(c, midX, d >= 0 ? midX + len : midX - len, y - dp(10f), y, d >= 0 ? 0xFF35D0BA : 0xFFF0655D);
            if (reveal > 0.6f) {
                label(c, String.format(java.util.Locale.US, "%s%.1f s", d >= 0 ? "+" : "−", Math.abs(d)),
                        d >= 0 ? midX + len + dp(6f) : midX - len - dp(6f), y, 10f, d >= 0 ? ACCENT : BAD,
                        d >= 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
            }
        }

        float sy = top + rowH * n + dp(34f);
        if (!analysisWon.isEmpty()) {
            label(c, analysisWon, w / 2f, sy, 12f, ACCENT, Paint.Align.CENTER);
        }
        if (!analysisLost.isEmpty()) {
            label(c, analysisLost, w / 2f, sy + dp(16f), 12f, BAD, Paint.Align.CENTER);
        }

        drawReplay(c, w, h, dt);
        label(c, "tap to row again", w / 2f, h * 0.965f, 11f, FAINT, Paint.Align.CENTER);
    }

    /** The two boats replayed along the course from the split times, twelve times faster. */
    private void drawReplay(Canvas c, float w, float h, float dt) {
        float ry = h * 0.855f;
        float x0 = w * 0.12f;
        float x1 = w * 0.88f;
        double crewFinishT = analysisCrew >= 0 ? resultTime[analysisCrew] : finishTime;
        glass(c, P_REPLAY, x0 - dp(20f), ry - dp(48f), x1 + dp(20f),
                ry + dp(30f));
        label(c, "REPLAY  ·  12x", x0, ry - dp(30f), 9f, DIM, Paint.Align.LEFT);
        bar(c, x0, ry - dp(2.5f), x1, ry + dp(2.5f), 0f, 0);
        // 500 m marks and the finish post.
        for (int k = 1; k <= splitCount(); k++) {
            float mx = x0 + (x1 - x0) * (k * 500f / raceMeters);
            scenePaint.setColor(k * 500 == raceMeters ? 0xAAF5C518 : 0x44FFFFFF);
            c.drawRect(mx - dp(1f), ry - dp(9f), mx + dp(1f), ry + dp(9f), scenePaint);
        }
        double youM = replayMetres(youSplit, 0, finishTime, replayT);
        double crewM = analysisCrew >= 0 ? replayMetres(analysisSplit, handicap(), crewFinishT, replayT) : 0;
        float yx = x0 + (x1 - x0) * (float) Math.min(1, youM / raceMeters);
        float cxp = x0 + (x1 - x0) * (float) Math.min(1, crewM / raceMeters);
        // Your boat above the line, theirs below, each with a small wake.
        drawReplayBoat(c, yx, ry - dp(13f), ACCENT, "YOU");
        if (analysisCrew >= 0) {
            drawReplayBoat(c, cxp, ry + dp(13f), crewColor(analysisCrew), crewName(analysisCrew));
        }
        double leadM = youM - crewM;
        label(c, String.format(java.util.Locale.US, "%s   %s%.0f m", clock(replayT), leadM >= 0 ? "+" : "−",
                Math.abs(leadM)), x1, ry - dp(30f), 10f, leadM >= 0 ? ACCENT : BAD, Paint.Align.RIGHT);
    }

    private void drawReplayBoat(Canvas c, float x, float y, int color, String tag) {
        Fx.glow(c, x, y, dp(22f), 0x50000000 | (color & 0x00FFFFFF));
        scenePaint.setStyle(Paint.Style.FILL);
        scenePaint.setColor(0x44FFFFFF);
        c.drawRect(x - dp(22f), y - dp(1f), x, y + dp(1f), scenePaint);
        scenePaint.setColor(color);
        rect.set(x - dp(11f), y - dp(3.5f), x + dp(11f), y + dp(3.5f));
        c.drawRoundRect(rect, dp(3.5f), dp(3.5f), scenePaint);
        label(c, tag, x, y - dp(8f), 8f, color, Paint.Align.CENTER);
    }

    /**
     * Where a boat was at {@code t}, interpolated between its 500 m times - the only positions the
     * race actually recorded, so the replay is the race rather than an animation of it.
     */
    private double replayMetres(double[] splits, double startM, double finish, double t) {
        int n = splitCount();
        double prevT = 0;
        double prevM = startM;
        for (int k = 1; k <= n; k++) {
            double m = k * 500.0;
            if (m <= startM) {
                continue;       // behind this boat's start line: it never passed through here
            }
            double st = splits[k];
            if (st < 0) {
                break;
            }
            if (t <= st) {
                return prevM + (m - prevM) * (t - prevT) / Math.max(0.01, st - prevT);
            }
            prevT = st;
            prevM = m;
        }
        if (t < finish && finish > prevT) {
            return prevM + (raceMeters - prevM) * (t - prevT) / (finish - prevT);
        }
        return raceMeters;
    }

    private static String placeText(int place) {
        switch (place) {
            case 1:
                return "1ST";
            case 2:
                return "2ND";
            case 3:
                return "3RD";
            default:
                return place + "TH";
        }
    }
}
