package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * FIRE BRIGADE - you are the pump.
 *
 * <p>The rower's ask was "build fire brigade, make awesome, very good graphics", right after saying
 * STARSHIP is fun because "it is fun to see it shooting". So this is built on STARSHIP's drive: every
 * drive fires one fat jet of water from the engine's cannon, half way through the pull, so the water
 * leaves while the rower is still pulling. {@link #liveK()} is STARSHIP's; {@link #stepDrive()} finds
 * the drive as a rise off the phase's low point instead of the fixed re-arm at 0.25 STARSHIP had, which
 * a 31 spm recovery never gets back down to (the demo surge fired 2 shots in 6 strokes; now 6).
 * STARSHIP took this detector and {@link #shotK()} back in 3.35.1.
 *
 * <p><b>Power sets height.</b> That stroke's power over the rower's own typical ({@code k}) decides how
 * high the jet reaches: an easy stroke reaches the ground floor, a typical one about two thirds of
 * the way up, ~1.3x the roof. After the first three strokes {@code k} is the measured strokes
 * ({@link #heightK}) times how much harder this pull is than the last at mid-drive ({@link #shotK()}),
 * so a sustained surge reads as one from its first stroke. The cannon aims itself at the most urgent
 * fire it can reach, so the only decision is how hard to pull. The gauge beside the building shows
 * the water climbing with the drive, where the last stroke reached and where the worst fire is.
 *
 * <p><b>The water</b> is one stream per stroke, not a bead per shot: pressure builds through the drive
 * and the stream climbs the wall toward where this stroke will reach, the shot drives it onto the
 * fire, it pours, tails off and dribbles through the recovery - water is on screen ~60% of a stroke.
 * Drawn as a rope ({@link #rope}): an added mist sheath, an opaque capsule core laid along the tangent,
 * a fan of spray where it breaks up.
 *
 * <p><b>The fire</b> lives in the windows: each has heat that grows and spreads to its neighbours -
 * upward fastest, because fire climbs. Rowing at the rower's typical keeps up; easing off lets it
 * climb out of reach. Every ~10 s a resident (a person or a pet) waves from a window near the flames
 * with a countdown ring: douse every fire on their floor in time and they jump into the crew's net.
 * If the ring runs out they go up to the roof and the helicopter lifts them off. Nobody is ever hurt
 * and there is no game over: a building with every fire out is SAVED, one left long enough unrowed
 * burns out and is LOST, and either way the engine rolls on to the next, taller building.
 *
 * <p><b>Resting</b> slows the fire hard after 8 s without a stroke, so a rest between pieces never
 * comes back to a burnt-out building. Records count the moment the water lands (game logic, a fixed
 * {@link #T_TRAVEL} after the shot), never when an animation finishes.
 *
 * <p><b>Graphics</b> - the point of the ask - with the tablet's GPU as the wall: everything that does
 * not move is baked ({@link FireBrigadeArt}); per frame it is sprites of a few shared bitmaps (flame
 * frames, smoke, steam, water, glow), with firelight added by a plain ADD blend and the smoke tinted
 * by eight colour filters made once. No paths, blurs, layers or shaders are built per frame and
 * render() allocates nothing.
 *
 * <p><b>Many fires.</b> Burning windows side by side on a floor are one fire mass ({@link #computeRuns}):
 * one spread of flame tongues across its width (each tongue its own size, speed, mirror and lean in
 * the wind; a mature mass's crown climbs to the next floor), one glow, one smoke column, one soot
 * streak. And a level of detail by windows alight - 0 to 6 / 7 to 11 / 12 to 17 / 18 and up:
 * tongues per window 2.0 / 1.6 / 1.2 / 0.9; flames inside the rooms in every window / every window /
 * the hot ones / none (the lit window has flames baked in); live smoke-column billows 56 / 44 / 34 /
 * 26 at end size 1 / 0.92 / 0.82 / 0.72 and spawn rate 1 / 0.85 / 0.7 / 0.55; sparks 1 / 0.6 / 0.4 /
 * 0.28; mass glow radius 1 / 1 / 0.9 / 0.8. The plume (its own 16 billows) and the big firelight are
 * never cut. Counted from the code, not measured: SUMMIT TOWER with 22 fires (~11 masses) went from
 * ~540 draws and ~15 M pixels filled (about 9.5 screens, 7 M of it window smoke) to ~360 draws and
 * ~9.5 M (6 screens); a typical frame on the first buildings is ~330 draws.
 *
 * <p><b>Cut first if the tablet stutters</b>, cheapest loss first: the level-of-detail steps sooner
 * ({@code LOD_FIRES} 6/11/17 -> 4/8/12 - everything above follows it); the plume's end size 440 -> 300
 * units and its slots 16 -> 12 (now the biggest overdraw); column billows per level 56/44/34/26 ->
 * 40/32/24/18; embers 80 -> 56 and the plume embers; flames inside the rooms from level 1 up; the
 * four foreground firelight sprites ({@link #drawForeLight}); the neighbour wall and smoke-belly glows;
 * the jet's sheath pass (7 draws a stream) and the two splash-back fans; spray drops 90 -> 60; the
 * dribble between strokes; the soot streaks; the roofline overlay (draw it in the facade and let the
 * smoke cover it).
 */
final class FireBrigadeGame extends GameView {

    /** Most residents rescued in one visit. */
    static final String K_BEST = "fire.best";
    /** Lifetime buildings saved. */
    static final String K_BUILDINGS = "fire.buildings";

    private static final int S_PLAY = 0;
    private static final int S_SAVED = 1;
    private static final int S_LOST = 2;
    private static final int S_PAN = 3;
    private static final float T_STAMP = 3.2f;
    private static final float T_PAN = 2.6f;

    /* The jet: its head reaches the target, the stream pours, then the tail falls in. */
    private static final float T_TRAVEL = 0.30f;
    private static final float T_POUR = 0.42f;
    private static final float T_DROP = 0.30f;
    private static final float JET_LIFE = T_TRAVEL + T_POUR + T_DROP;

    /* The fire. Heat 0 is out; 1 is a room alight; up to 1.5 is fully involved (two typical shots). */
    private static final float HEAT_MAX = 1.5f;
    private static final float GROWTH = 0.085f;
    private static final float SPREAD_UP = 0.075f;
    private static final float SPREAD_SIDE = 0.036f;
    private static final float SPREAD_DIAG = 0.022f;
    private static final float SPREAD_DOWN = 0.012f;
    private static final float BIG_K = 1.25f;
    /** How far the boom can be run out for a rower who keeps falling short, as a fraction of the building. */
    private static final float ASSIST_MAX = 0.45f;
    /** Seconds without a stroke before the fire slows, and how slow it gets. */
    private static final float REST_AFTER = 8f;
    private static final float REST_RATE = 0.08f;

    private static final int MAXW = 64;
    /** The wind, toward the left (over the empty sky, away from the helicopter): units per second squared. */
    private static final float WIND = -36f;
    private static final int FLAME_FRAMES = 8;

    private final PersonalBests bests;
    private final java.util.Random rnd = new java.util.Random();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    /** Alpha-only sprites tinted by the colour, blended normally (soot, beams). */
    private final Paint tintP = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Firelight: alpha-only glow sprites ADDED to what is under them. One blend, no layer. */
    private final Paint addP = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF rf = new RectF();
    private final Rect src = new Rect();
    private final Fx.Shake shake = new Fx.Shake();

    /* ---- art ---- */
    private int vw;
    private int vh;
    private float u = 1f;
    private float dens = 1f;
    private float groundY;
    private float streetTop;
    private float centreX;
    private float engX;
    private float engY;
    private float pivX;
    private float pivY;
    private Bitmap skyBmp;
    private Bitmap skylineBmp;
    private Bitmap neighBmp;
    private FireBrigadeArt.Signs neighSigns;
    private Bitmap streetBmp;
    private Bitmap glowBmp;
    private Bitmap flameBmp;
    private Bitmap smokeBmp;
    private Bitmap smoke2Bmp;
    private Bitmap steamBmp;
    private Bitmap blobBmp;
    private Bitmap dropBmp;
    private Bitmap coneBmp;
    private Bitmap engineBmp;
    private Bitmap wheelBmp;
    private Bitmap boomBaseBmp;
    private Bitmap boomFlyBmp;
    private Bitmap basketBmp;
    private Bitmap fighterBmp;
    private Bitmap pumperBmp;
    private Bitmap nozzleBmp;
    private Bitmap netBmp;
    private Bitmap resBmp;
    private Bitmap heliBmp;
    private Bitmap crowdBackBmp;
    private Bitmap crowdBackCheerBmp;
    private Bitmap crowdFrontBmp;
    private Bitmap crowdFrontCheerBmp;
    private Bitmap barrierBmp;
    private int flameW;
    private int flameH;

    /* ---- the street of buildings ---- */
    private FireBrigadeArt.Building bld;
    private FireBrigadeArt.Building oldBld;
    private volatile FireBrigadeArt.Building nextBld;
    private volatile int bakingCall = -1;
    /** Which call this is in the visit, 0-based. Building {@code call} stands at world x = call * width. */
    private int call;
    private double camX;
    private int state = S_PLAY;
    private double stateAt;
    private boolean needInit = true;
    private float wheelAng;

    /* ---- fire, per window ---- */
    private final float[] heat = new float[MAXW];
    private final float[] expo = new float[MAXW];
    private final float[] wet = new float[MAXW];
    private final float[] scorch = new float[MAXW];
    private final float[] oldScorch = new float[MAXW];
    private final double[] outAt = new double[MAXW];
    private final float[] winPh = new float[MAXW];
    private final float[] smokeAcc = new float[MAXW];
    private final float[] emberAcc = new float[MAXW];
    private final int[] resWin = new int[MAXW];

    /*
     * Fire masses: burning windows side by side on one floor are drawn, lit and smoked as one wider fire
     * (rebuilt every frame by computeRuns). And a level of detail by how many windows are alight, so
     * SUMMIT TOWER with twenty fires costs no more than a few: per-fire extras thin out as the count
     * climbs, the plume and the big firelight never do.
     */
    private final int[] runF = new int[MAXW];
    private final int[] runC0 = new int[MAXW];
    private final int[] runLen = new int[MAXW];
    private final float[] runHeat = new float[MAXW];
    private final float[] runScorch = new float[MAXW];
    private int runs;
    /** 0 up to 6 windows alight, 1 up to 11, 2 up to 17, 3 above. */
    private int lod;
    private static final int[] LOD_FIRES = {6, 11, 17};
    /** Flame tongues per window of a fire mass (a lone window gets at least one). */
    private static final float[] LOD_TONGUES = {2.0f, 1.6f, 1.2f, 0.9f};
    /** Live smoke-column billows allowed (the plume's 16 are separate and never cut). */
    private static final int[] LOD_COLUMN_SLOTS = {56, 44, 34, 26};
    private static final float[] LOD_COLUMN_SIZE = {1f, 0.92f, 0.82f, 0.72f};
    private static final float[] LOD_SMOKE_RATE = {1f, 0.85f, 0.7f, 0.55f};
    private static final float[] LOD_EMBERS = {1f, 0.6f, 0.4f, 0.28f};
    private static final float[] LOD_GLOW = {1f, 1f, 0.9f, 0.8f};
    private boolean oldLost;
    private float integ = 1f;
    private float spreadMult = 1f;
    private float burnSum;
    private int burnCount;
    private float fireCx;
    private float fireCy;
    /** The fire's pace: 1 while rowing, easing to REST_RATE once the rower has rested 8 s. */
    private float act = REST_RATE;

    /* ---- residents ---- */
    private static final int RMAX = 8;
    private static final int R_NONE = 0;
    private static final int R_WAIT = 1;
    private static final int R_DOUSED = 2;
    private static final int R_JUMP = 3;
    private static final int R_RUN = 4;
    private static final int R_TO_ROOF = 5;
    private static final int R_ROOF = 6;
    private static final int R_LIFT = 7;
    private final int[] rState = new int[RMAX];
    private final int[] rKind = new int[RMAX];
    private final int[] rWin = new int[RMAX];
    private final int[] rFloor = new int[RMAX];
    private final float[] rT = new float[RMAX];
    private final float[] rT0 = new float[RMAX];
    private final double[] rAt = new double[RMAX];
    private final float[] rX = new float[RMAX];
    private final float[] rY = new float[RMAX];
    private final float[] rVy = new float[RMAX];
    private final int[] rBounce = new int[RMAX];
    private final float[] floorUrg = new float[16];
    private float spawnTimer;
    private int nextKind;

    /* ---- the net crew ---- */
    private float netX;
    private boolean netRunning;
    private float netSquash;

    /* ---- the helicopter ---- */
    private static final int H_OFF = 0;
    private static final int H_AMBIENT = 1;
    private static final int H_RESCUE = 2;
    private static final int H_HOVER = 3;
    private static final int H_LEAVE = 4;
    private int hState;
    private float hX;
    private float hY;
    private float hVx;
    private float hVy;
    private int hTarget = -1;
    private double hPhaseAt;
    private double nextAmbientAt;

    /* ---- crowd ---- */
    private double cheerUntil;

    /* ---- the rower's numbers (as STARSHIP) ---- */
    private double peakWatts;
    private int lastMeterStroke = -1;
    private boolean meterPowered;
    private boolean judgedByCounter;
    private float powerK;
    private double lastStrokeAt = -100;
    private int strokesSeen;

    /* ---- the drive: catch and fire from the paddle ---- */
    private float lastPhase;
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
    private float sessionK = 1f;
    private float lastFireK = 1f;
    /** The last few strokes' measured power over typical, weighted to the newest: what sets the height. */
    private float heightK = 1f;
    /**
     * This shot's paddle speed at mid-drive against the last shots' ({@link #kRate}), cubed: how much
     * harder or easier this pull is than the strokes {@link #heightK} measured. 0 when the meter cannot say.
     */
    private float lastKr;
    /** Paddle speed at mid-drive, mostly the last shot's (weight 0.65 to the newest, as heightK). */
    private double kRate;

    /* ---- reach, the gauge, the boom ---- */
    private float lastReach = -1f;
    private double lastReachAt = -100;
    private float fill;
    private float assist;
    private int shortRun;
    private double lastShortSayAt = -100;
    private int planWin = -1;
    private float boomAng = 30f;
    private float boomExt;
    private float recoil;
    private float brace;
    private double catchAt = -100;

    /* ---- jets ---- */
    private static final int JMAX = 3;
    private final boolean[] jLive = new boolean[JMAX];
    private final boolean[] jApplied = new boolean[JMAX];
    private final double[] jAt = new double[JMAX];
    private final float[] jK = new float[JMAX];
    private final boolean[] jBig = new boolean[JMAX];
    private final int[] jWin = new int[JMAX];
    private final boolean[] jVictory = new boolean[JMAX];
    private final float[] jEx = new float[JMAX];
    private final float[] jEy = new float[JMAX];
    private final float[] jCx = new float[JMAX];
    private final float[] jCy = new float[JMAX];
    private final float[] jIx = new float[JMAX];
    private final float[] jIy = new float[JMAX];
    private final float[] jW = new float[JMAX];
    /** Where the water was landing when the shot left (the drive's build-up), and where it lands this frame. */
    private final float[] jSx = new float[JMAX];
    private final float[] jSy = new float[JMAX];
    private final float[] jLx = new float[JMAX];
    private final float[] jLy = new float[JMAX];
    private int jNext;

    /* ---- the stream as drawn: pressure builds through the drive, the shot punches it home, it tails off ---- */
    /** The column this drive's water climbs, chosen at the catch so it does not hop between windows. */
    private int driveCol = -1;
    private boolean buildOn;
    private float buildLx;
    private float buildLy;
    private float buildW;
    private float buildDq;
    /** Last frame's arc control point: the cannon aims along it. NaN when no water is flowing. */
    private float streamCx = Float.NaN;
    private float streamCy;
    private float arcCx;
    private float arcCy;
    private float tx0;
    private float ty0;
    /** The stream's width at the nozzle for a typical stroke. */
    private float baseW = 16f;
    private Bitmap ropeBmp;
    private Bitmap sheathBmp;
    private Bitmap fanBmp;

    /* ---- particles, in WORLD coordinates (screen x + camX) so they scroll with the street ---- */
    private static final int EMAX = 80;
    private final float[] eX = new float[EMAX];
    private final float[] eY = new float[EMAX];
    private final float[] eVx = new float[EMAX];
    private final float[] eVy = new float[EMAX];
    private final float[] eT = new float[EMAX];
    private final float[] eL = new float[EMAX];
    private final float[] eS = new float[EMAX];
    private final int[] eC = new int[EMAX];
    private int eNext;
    private static final int DMAX = 90;
    private final float[] dX = new float[DMAX];
    private final float[] dY = new float[DMAX];
    private final float[] dVx = new float[DMAX];
    private final float[] dVy = new float[DMAX];
    private final float[] dT = new float[DMAX];
    private final float[] dL = new float[DMAX];
    private final float[] dS = new float[DMAX];
    private int dNext;
    private static final int SMAX = 72;
    /** Smoke kinds: a window's column, the merged plume over the roof, the thin grey after a window is out. */
    private static final int K_COLUMN = 0;
    private static final int K_PLUME = 1;
    private static final int K_THIN = 2;
    private static final int PLUME_SLOTS = 16;
    private static final int[] TINT_FROM = {0, 2, 5};
    private final int[] sK = new int[SMAX];
    /** Warm brown (low, by the fire) to blue-grey (high, against the sky), made once. */
    private final LightingColorFilter[] smokeTint = new LightingColorFilter[8];
    private float plumeAcc;
    private float plumeEmberAcc;
    /** How much the fire lights the night, eased: it swells as fires catch and dims as they go out. */
    private float fireAmt;
    private final float[] sX = new float[SMAX];
    private final float[] sY = new float[SMAX];
    private final float[] sVx = new float[SMAX];
    private final float[] sVy = new float[SMAX];
    private final float[] sT = new float[SMAX];
    private final float[] sL = new float[SMAX];
    private final float[] sS0 = new float[SMAX];
    private final float[] sS1 = new float[SMAX];
    private final float[] sA = new float[SMAX];
    private static final int TMAX = 28;
    private final float[] tX = new float[TMAX];
    private final float[] tY = new float[TMAX];
    private final float[] tVx = new float[TMAX];
    private final float[] tVy = new float[TMAX];
    private final float[] tT = new float[TMAX];
    private final float[] tL = new float[TMAX];
    private final float[] tS0 = new float[TMAX];
    private final float[] tS1 = new float[TMAX];
    private final float[] tA = new float[TMAX];
    private static final int FMAX = 10;
    private final float[] fX = new float[FMAX];
    private final float[] fY = new float[FMAX];
    private final float[] fR = new float[FMAX];
    private final float[] fT = new float[FMAX];
    private final float[] fL = new float[FMAX];
    private final int[] fC = new int[FMAX];
    private int fNext;

    /* ---- the visit's tally ---- */
    private int savedVisit;
    private int buildingsVisit;
    private int lifetimeBuildings;
    private int streak;
    private int airlifted;
    private int outWord;
    private double lastOutSayAt = -100;
    private double lastWhooshAt = -100;

    /* ---- HUD text, built when a building starts (never per frame) ---- */
    private String callStr = "CALL 1";
    private String callLine = "";
    private String currentFloors = "";
    private String[] pullFire = new String[0];
    private String[] pullRes = new String[0];
    private final char[] chars = new char[48];

    /* ---- banner ---- */
    private static final int B_NONE = 0;
    private static final int B_INTRO = 1;
    private static final int B_CALL = 2;
    private static final int B_FIRE = 3;
    private static final int B_RES = 4;
    private int bannerKind;
    private int bannerFloor;
    private double bannerAt = -100;
    private double bannerSeenAt = -100;
    private String bannerText;

    /* ---- callouts: outlined, placed clear of each other and of the panels (STARSHIP's pass) ---- */
    private static final int FLY = 10;
    private static final int FLY_LIVE = 4;
    private static final float FLY_LIFE = 1.4f;
    private static final float FLY_RISE = 40f;
    private final float[] flyX = new float[FLY];
    private final float[] flyY = new float[FLY];
    private final float[] flyT = new float[FLY];
    private final float[] flyZ = new float[FLY];
    private final float[] flyHW = new float[FLY];
    private final float[] flyUp = new float[FLY];
    private final float[] flyDn = new float[FLY];
    private final int[] flyC = new int[FLY];
    private final String[] flyS = new String[FLY];
    private final float[] zone = new float[4 * 6];
    private int zoneN;

    private static final String[] OUT_WORDS = {"OUT!", "DOUSED!", "OUT!", "SOAKED!", "OUT!", "FIZZLED!"};
    private static final String[] STREAK_WORDS = new String[101];

    /* ---- testing ---- */
    private boolean debugPending;
    private int debugCall;
    private float debugProgress;

    public FireBrigadeGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        addP.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        // render() paints every pixel (the baked backdrop first), so the view's own background is waste.
        setBackground(null);
        java.util.Arrays.fill(resWin, -1);
        for (int i = 0; i < smokeTint.length; i++) {
            float f = i / (smokeTint.length - 1f);
            smokeTint[i] = new LightingColorFilter(mix(0xA06848, 0x5A6272, f), mix(0x1C0C02, 0x06080E, f));
        }
    }

    private static int mix(int a, int b, float f) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * f);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * f);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * f);
        return (r << 16) | (g << 8) | bl;
    }

    /* ================================================================ public hooks ===== */

    /**
     * Opens at call {@code building} (0-based: 0 MAPLE COURT, 1 THE LANTERN HOTEL, 2 BELLWAY OFFICES,
     * 3 SKYREACH TOWER, ... 7 SUMMIT TOWER) with {@code progress01} of it already ablaze, for filming.
     */
    void debugJump(int building, float progress01) {
        debugCall = Math.max(0, Math.min(40, building));
        debugProgress = Math.max(0f, Math.min(1f, progress01));
        debugPending = true;
        needInit = true;
    }

    /** The home card's line. */
    static String cardLine(PersonalBests b) {
        int saved = Math.round(b.get(K_BUILDINGS, 0f));
        int best = Math.round(b.get(K_BEST, 0f));
        if (saved <= 0 && best <= 0) {
            return "NEW";
        }
        return saved + " SAVED";
    }

    /* ================================================================ lifecycle ===== */

    @Override
    protected void onStart() {
        lifetimeBuildings = Math.max(0, Math.round(bests.get(K_BUILDINGS, 0f)));
        peakWatts = 0;
        lastMeterStroke = -1;
        meterPowered = false;
        judgedByCounter = false;
        powerK = 0;
        lastStrokeAt = -100;
        strokesSeen = 0;
        lastPhase = 0;
        driving = false;
        trough = 0;
        drivePeak = 0;
        fireAtPh = 0.5f;
        fireArmed = false;
        heightK = 1f;
        lastKr = 0;
        kRate = 0;
        driveCol = -1;
        buildOn = false;
        streamCx = Float.NaN;
        fireAmt = 0;
        plumeAcc = 0;
        plumeEmberAcc = 0;
        lastFireAt = -100;
        lastPhaseFireAt = -100;
        fireRateMean = 0;
        fireCount = 0;
        sessionK = 1f;
        lastFireK = 1f;
        lastReach = -1f;
        lastReachAt = -100;
        fill = 0;
        recoil = 0;
        brace = 0;
        act = REST_RATE;
        savedVisit = 0;
        buildingsVisit = 0;
        streak = 0;
        airlifted = 0;
        call = 0;
        camX = 0;
        state = S_PLAY;
        stateAt = 0;
        oldBld = null;
        needInit = true;
        bannerKind = B_INTRO;
        bannerAt = 0;
        bannerSeenAt = 0;
        bannerText = "EVERY DRIVE FIRES  -  PULL HARDER TO REACH HIGHER";
        hState = H_OFF;
        nextAmbientAt = 16;
        cheerUntil = 0;
        for (int i = 0; i < JMAX; i++) {
            jLive[i] = false;
        }
        java.util.Arrays.fill(eT, 0);
        java.util.Arrays.fill(dT, 0);
        java.util.Arrays.fill(sT, 0);
        java.util.Arrays.fill(tT, 0);
        java.util.Arrays.fill(fT, 0);
        java.util.Arrays.fill(flyT, 0);
        java.util.Arrays.fill(rState, R_NONE);
    }

    @Override
    protected void onStop() {
        // Banked the moment a building is saved too; this is the Skyline-style save on the way out.
        if (lifetimeBuildings > 0) {
            bests.putFloat(K_BUILDINGS, lifetimeBuildings);
        }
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

    /* ================================================================ the drive (STARSHIP's) ===== */

    /**
     * The catch and the shot, from the paddle's real acceleration ({@link #strokePhase()}): the catch
     * arms on the recovery and braces the crew as the drive begins; the jet fires half way through the
     * drive, so the water leaves while the rower is pulling, not a second later.
     */
    private void stepDrive() {
        float ph = strokePhase();
        if (!driving) {
            // Recovery: follow the phase down. A rise off the lowest point is the next drive, wherever
            // that low point was: at 31 spm the recovery is too short for the phase to get back near 0,
            // so arming at a fixed low phase (STARSHIP's 0.25 before 3.35.1) skipped every surge stroke.
            if (ph < trough) {
                trough = ph;
            }
            if (ph > trough + 0.05f) {
                driving = true;
                drivePeak = ph;
                fireAtPh = Math.min(0.95f, trough + 0.47f);
                fireArmed = true;
                driveCol = -1;
                onCatch();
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
        lastPhase = ph;
    }

    /** How far this drive is from its catch to its shot, 0..1, or -1 outside a drive that will fire. */
    private float driveProgress() {
        if (!driving || !fireArmed) {
            return -1f;
        }
        if (livePaddle()) {
            return pullProgress();
        }
        float span = Math.max(0.05f, fireAtPh - trough);
        return Math.max(0f, Math.min(1f, (strokePhase() - trough) / span));
    }

    /**
     * The shot's power over typical. For the first strokes STARSHIP's live estimate; after that the
     * measured strokes set the level ({@link #heightK}, mostly the last one) and the paddle's speed at
     * mid-drive only says whether this pull is harder or easier than those. A sustained surge reads as
     * a surge: three strokes at 1.7x put the jet on the roof, where the session-averaged live estimate
     * had it falling short.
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
     * This stroke's power over typical, while it is still being pulled (STARSHIP's estimate): the
     * paddle's speed at mid-drive against its own running mean, cubed, scaled by the session level and
     * blended with the measured strokes so a noisy reading cannot run away.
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

    /** {@link #liveK()} without its side effects, for the gauge's rising water during the drive. */
    private float previewK() {
        if (livePaddle()) {
            // Until this pull is read, its best guess is the last few strokes.
            float level = strokesSeen >= 3 ? Math.min(1.9f, heightK)
                    : strokesSeen > 0 && powerK > 0.3f ? Math.min(1.8f, powerK) : 1f;
            return Math.max(0.4f, level);
        }
        double rate = status != null ? status.meter.paddleRate : 0;
        float kr = -1f;
        if (rate > 5 && fireRateMean > 0 && fireCount > 3) {
            double r = rate / fireRateMean;
            kr = (float) Math.max(0.4, Math.min(2.2, r * r * r));
        }
        float k;
        if (strokesSeen >= 3) {
            k = Math.min(1.9f, heightK);
            if (rate > 5 && kRate > 0) {
                double q = rate / kRate;
                k *= (float) Math.max(0.6, Math.min(1.6, q * q * q));
            }
        } else {
            k = strokesSeen > 0 && powerK > 0.3f ? Math.min(1.8f, powerK) : 1f;
            if (kr > 0f) {
                k = 0.6f * kr * sessionK + 0.4f * k;
            }
        }
        return Math.max(0.4f, Math.min(2.0f, k));
    }

    /** How high a stroke of power {@code k} reaches, as a fraction of the building: k=1 two thirds, k=1.3 the roof. */
    private static float reachOf(float k) {
        return Math.max(0.06f, Math.min(1.12f, 0.68f + (k - 1f) * 1.07f));
    }

    private void onCatch() {
        catchAt = sessionSeconds;
        brace = 1f;
    }

    /* ================================================================ firing ===== */

    private void fire(float k) {
        double now = sessionSeconds;
        if (BuildConfig.SCREENSHOT_UPLOAD) {
            android.util.Log.d("WAKE-SHOT", "hose shot t " + Math.round(now * 10) / 10.0 + " k "
                    + Math.round(k * 100) / 100.0 + " strokes " + strokesSeen);
        }
        lastFireAt = now;
        lastFireK = k;
        boolean big = k >= BIG_K;
        recoil = 1f;
        if (bld == null || vw == 0) {
            return;
        }
        cannonPivot();
        int j = jNext;
        jNext = (jNext + 1) % JMAX;
        jLive[j] = true;
        jApplied[j] = false;
        jAt[j] = now;
        jK[j] = k;
        jBig[j] = big;
        jWin[j] = -1;
        jVictory[j] = state != S_PLAY;
        jW[j] = (10f + 6f * Math.min(1.6f, k)) * u * (big ? 1.25f : 1f);
        float bx = bldScreenX(bld);
        float by = groundY - bld.fh;
        if (state != S_PLAY) {
            // Between buildings the crew salutes: a high arc onto the street ahead.
            aim(ncx + 180f * u, vh * 0.06f);
            jEx[j] = exX;
            jEy[j] = exY;
            jIx[j] = exX + 420f * u;
            jIy[j] = groundY + 40f * u;
            jCx[j] = exX + 180f * u;
            jCy[j] = vh * 0.06f;
            jSx[j] = exX + (jIx[j] - exX) * 0.15f;
            jSy[j] = exY + (jIy[j] - exY) * 0.15f;
            jLx[j] = jSx[j];
            jLy[j] = jSy[j];
            flash(exX, exY, 46f * u, 0.16f, 0xFFDDF2FF);
            shake.kick(3f * u);
            return;
        }
        // Never so weak it cannot reach the ground floor.
        float reach = Math.max(reachOf(k) + assist, 0.5f / bld.floors + 0.02f);
        lastReach = reach;
        lastReachAt = now;
        fill = Math.max(fill, reach);
        int t = pickTarget(reach);
        if (t >= 0) {
            jWin[j] = t;
            jIx[j] = bx + bld.wx[t] + bld.ww * (0.5f + (rnd.nextFloat() - 0.5f) * 0.25f);
            jIy[j] = by + bld.wy[t] + bld.wh * (0.45f + (rnd.nextFloat() - 0.5f) * 0.2f);
        } else {
            // Nothing burning within reach: the jet hits the wall at its height, under the worst fire.
            int worst = topFireWindow();
            float x = worst >= 0 ? bx + bld.wx[worst] + bld.ww * 0.5f : bx + bld.bw * 0.5f;
            jIx[j] = x;
            jIy[j] = groundY - Math.min(1.02f, reach) * bld.bodyH();
        }
        // The arc: aim from the cannon's pivot, then again from the muzzle that aim puts it at.
        exX = ncx;
        exY = ncy;
        for (int pass = 0; pass < 2; pass++) {
            float dx = jIx[j] - exX;
            float rise = Math.max(0f, exY - jIy[j]);
            jCx[j] = exX + dx * 0.42f;
            jCy[j] = Math.min(exY, jIy[j]) - (0.16f * Math.abs(dx) + 30f * u + rise * 0.18f);
            aim(jCx[j], jCy[j]);
        }
        jEx[j] = exX;
        jEy[j] = exY;
        if (buildOn) {
            // The build-up already has the water on the wall: the shot drives it from there to the fire.
            jSx[j] = buildLx;
            jSy[j] = buildLy;
        } else {
            jSx[j] = exX + (jCx[j] - exX) * 0.5f;
            jSy[j] = exY + (jCy[j] - exY) * 0.5f;
        }
        jLx[j] = jSx[j];
        jLy[j] = jSy[j];
        flash(exX, exY, (big ? 70f : 44f) * u, 0.16f, 0xFFDDF2FF);
        for (int i = 0; i < (big ? 10 : 5); i++) {
            spawnSteam(exX + camXf(), exY, (rnd.nextFloat() - 0.2f) * 90f * u, -(20f + rnd.nextFloat() * 50f) * u,
                    0.5f + rnd.nextFloat() * 0.3f, 10f * u, 46f * u, 0.45f);
        }
        shake.kick((big ? 9f : 3f) * u);
    }

    /** The most urgent burning window the jet can reach, or -1. */
    private int pickTarget(float reach) {
        FireBrigadeArt.Building b = bld;
        int n = b.floors * b.cols;
        int best = -1;
        float bestU = -1;
        for (int i = 0; i < n; i++) {
            if (heat[i] <= 0) {
                continue;
            }
            int f = i / b.cols;
            if ((f + 0.5f) / b.floors > reach) {
                continue;
            }
            float urg = heat[i] + 0.45f * f / b.floors + floorUrg[f];
            if (urg > bestU) {
                bestU = urg;
                best = i;
            }
        }
        return best;
    }

    /** The burning window highest up the building (hottest on that floor), or -1. */
    private int topFireWindow() {
        FireBrigadeArt.Building b = bld;
        int n = b.floors * b.cols;
        int best = -1;
        for (int i = 0; i < n; i++) {
            if (heat[i] > 0 && (best < 0 || i / b.cols > best / b.cols
                    || (i / b.cols == best / b.cols && heat[i] > heat[best]))) {
                best = i;
            }
        }
        return best;
    }

    private void stepJets(float dt) {
        double now = sessionSeconds;
        for (int j = 0; j < JMAX; j++) {
            if (!jLive[j]) {
                continue;
            }
            float age = (float) (now - jAt[j]);
            if (age > JET_LIFE) {
                jLive[j] = false;
                continue;
            }
            float cx = camXf();
            if (!jApplied[j] && age >= T_TRAVEL) {
                jApplied[j] = true;
                if (jVictory[j]) {
                    splash(jIx[j], jIy[j], 14, 0.6f, false);
                } else if (state == S_PLAY) {
                    land(j);
                }
            }
            // While pouring: spray off the impact, and steam if it is still hitting fire.
            if (age >= T_TRAVEL && age < T_TRAVEL + T_POUR) {
                if (rnd.nextFloat() < dt * 50f) {
                    float a = (float) (Math.PI * (0.9f + rnd.nextFloat() * 0.9f));
                    float sp = (120f + rnd.nextFloat() * 220f) * u;
                    spawnDrop(jIx[j] + cx, jIy[j], (float) Math.cos(a) * sp, (float) Math.sin(a) * sp * 0.8f - 60f * u,
                            0.9f + rnd.nextFloat() * 0.5f, (2f + rnd.nextFloat() * 2.5f) * u);
                }
                if (jWin[j] >= 0 && !jVictory[j] && rnd.nextFloat() < dt * 14f) {
                    spawnSteam(jIx[j] + cx, jIy[j] - 10f * u, (rnd.nextFloat() - 0.3f) * 60f * u,
                            -(40f + rnd.nextFloat() * 50f) * u, 1.1f + rnd.nextFloat() * 0.5f, 18f * u, 70f * u, 0.55f);
                }
            }
        }
    }

    /** The water lands: the hit is counted now, whatever the animation is doing. */
    private void land(int j) {
        FireBrigadeArt.Building b = bld;
        int t = jWin[j];
        float k = jK[j];
        boolean big = jBig[j];
        if (t < 0) {
            // Short: it wets the wall where it hit, which slows the climb a little, and nothing more.
            streak = 0;
            shortRun++;
            splash(jIx[j], jIy[j], 12, 0.7f, false);
            float by = groundY - b.fh;
            for (int i = 0; i < b.floors * b.cols; i++) {
                float cy = by + b.wy[i] + b.wh * 0.5f;
                float cxw = bldScreenX(b) + b.wx[i] + b.ww * 0.5f;
                if (Math.abs(cy - jIy[j]) < b.floorH * 0.9f && Math.abs(cxw - jIx[j]) < b.pitch * 1.1f) {
                    wet[i] = Math.max(wet[i], 0.7f);
                    expo[i] *= 0.6f;
                }
            }
            if (sessionSeconds - lastShortSayAt > 3.0) {
                lastShortSayAt = sessionSeconds;
                fly("TOO SHORT", jIx[j], jIy[j] - 20f * u, 24f, 0xFFFF9A6A);
            }
            if (shortRun >= 3 && assist < ASSIST_MAX) {
                // The crew will not leave a rower stuck: the boom runs out about a floor.
                shortRun = 0;
                assist = Math.min(ASSIST_MAX, assist + 0.08f);
                fly("BOOM UP!", pivX + 120f * u, pivY - 260f * u, 26f, 0xFFFFD27A);
            }
            return;
        }
        shortRun = 0;
        // If that fire went out on the way, the jet takes the nearest still burning beside it.
        if (heat[t] <= 0) {
            t = nearestBurning(t);
        }
        if (t < 0) {
            splash(jIx[j], jIy[j], 12, 0.7f, true);
            return;
        }
        float dmg = 0.35f + 0.65f * Math.min(1.6f, k);
        if (big) {
            dmg *= 1.1f;
        }
        boolean out = douse(t, dmg, 1f);
        int cols = b.cols;
        int f = t / cols;
        int c = t % cols;
        float sp = big ? 0.4f : 0.25f;
        if (c > 0) {
            out |= douse(t - 1, dmg * sp, 0.6f);
        }
        if (c + 1 < cols) {
            out |= douse(t + 1, dmg * sp, 0.6f);
        }
        if (f + 1 < b.floors) {
            out |= douse(t + cols, dmg * sp, 0.6f);
        }
        if (f > 0) {
            out |= douse(t - cols, dmg * sp, 0.6f);
        }
        if (big) {
            if (f + 1 < b.floors && c > 0) {
                out |= douse(t + cols - 1, dmg * 0.2f, 0.4f);
            }
            if (f + 1 < b.floors && c + 1 < cols) {
                out |= douse(t + cols + 1, dmg * 0.2f, 0.4f);
            }
        }
        streak++;
        float hx = jIx[j];
        float hy = jIy[j];
        splash(hx, hy, big ? 26 : 14, big ? 1.3f : 0.9f, true);
        for (int i = 0; i < (big ? 9 : 6); i++) {
            spawnSteam(hx + camXf() + (rnd.nextFloat() - 0.5f) * b.ww, hy - rnd.nextFloat() * b.wh * 0.5f,
                    (rnd.nextFloat() - 0.4f) * 90f * u, -(50f + rnd.nextFloat() * 80f) * u,
                    1.2f + rnd.nextFloat() * 0.6f, b.ww * 0.4f, b.ww * (big ? 2.4f : 1.8f), 0.75f);
        }
        flash(hx, hy, b.ww * (big ? 2.2f : 1.5f), 0.26f, 0xFFF2FAFF);
        shake.kick((big ? 12f : 4f) * u);
        if (big) {
            fly("BIG GUN!", hx, hy - b.wh, 32f, 0xFF7FD8FF);
        } else if (out && sessionSeconds - lastOutSayAt > 0.5) {
            lastOutSayAt = sessionSeconds;
            fly(OUT_WORDS[outWord++ % OUT_WORDS.length], hx, hy - b.wh * 0.6f, 28f, 0xFFCFF2FF);
        }
        if (streak == 3 || streak == 5 || (streak >= 10 && streak % 5 == 0)) {
            fly(streakWord(streak), hx + b.ww * 1.4f, hy - b.wh * 1.3f, 26f, 0xFFFFD27A);
        }
    }

    /** Takes {@code dmg} heat off window {@code i}; true if that put it out. */
    private boolean douse(int i, float dmg, float wetness) {
        wet[i] = Math.max(wet[i], wetness);
        expo[i] *= 0.4f;
        if (heat[i] <= 0) {
            return false;
        }
        heat[i] -= dmg;
        if (heat[i] <= 0) {
            heat[i] = 0;
            outAt[i] = sessionSeconds;
            scorch[i] = Math.max(scorch[i], 0.35f);
            return true;
        }
        return false;
    }

    private int nearestBurning(int t) {
        FireBrigadeArt.Building b = bld;
        int f = t / b.cols;
        int c = t % b.cols;
        int best = -1;
        int bestD = 99;
        for (int i = 0; i < b.floors * b.cols; i++) {
            if (heat[i] <= 0) {
                continue;
            }
            int d = Math.abs(i / b.cols - f) + Math.abs(i % b.cols - c);
            if (d <= 1 && d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private static String streakWord(int n) {
        int i = Math.min(100, n);
        if (STREAK_WORDS[i] == null) {
            STREAK_WORDS[i] = "STREAK x" + i;
        }
        return STREAK_WORDS[i];
    }

    /* ================================================================ the fire ===== */

    private void initBuilding(int c, float prog) {
        FireBrigadeArt.Building b = bld;
        int n = b.floors * b.cols;
        java.util.Arrays.fill(heat, 0);
        java.util.Arrays.fill(expo, 0);
        java.util.Arrays.fill(wet, 0);
        java.util.Arrays.fill(scorch, 0);
        java.util.Arrays.fill(outAt, -100);
        java.util.Arrays.fill(resWin, -1);
        java.util.Arrays.fill(rState, R_NONE);
        java.util.Arrays.fill(floorUrg, 0);
        java.util.Random r = new java.util.Random(c * 7919L + 17);
        for (int i = 0; i < n; i++) {
            winPh[i] = r.nextFloat() * 6.283f;
            smokeAcc[i] = r.nextFloat();
            emberAcc[i] = r.nextFloat();
        }
        integ = 1f - 0.45f * prog;
        spreadMult = 1f + 0.03f * Math.min(c, 12);
        assist = 0;
        shortRun = 0;
        streak = 0;
        planWin = -1;
        if (c == 0 && prog <= 0f && b.cols == 4) {
            // MAPLE COURT opens with a fire on the first three floors: a resident in a few seconds, and
            // the top floor about to catch - the first PULL HARDER is never far away.
            heat[1] = 1.2f;
            heat[0] = 0.9f;
            heat[5] = 1.0f;
            heat[6] = 0.8f;
            heat[10] = 0.6f;
            heat[11] = 0.45f;
            expo[14] = 0.55f;
        } else {
            int count = Math.min(n * 2 / 3, 5 + Math.min(c, 8) / 2 + Math.round(prog * n * 0.45f));
            int placed = 0;
            for (int tries = 0; tries < 200 && placed < count; tries++) {
                int f;
                if (placed == 1 && b.floors > 3) {
                    f = b.floors * 2 / 3 + r.nextInt(Math.max(1, b.floors - b.floors * 2 / 3));
                } else {
                    f = (int) (Math.pow(r.nextFloat(), 1.3) * b.floors * (0.7f + 0.3f * prog));
                }
                f = Math.max(0, Math.min(b.floors - 1, f));
                int i = f * b.cols + r.nextInt(b.cols);
                if (heat[i] > 0) {
                    continue;
                }
                heat[i] = 0.45f + r.nextFloat() * 0.85f + prog * 0.3f;
                placed++;
            }
        }
        for (int i = 0; i < n; i++) {
            if (heat[i] > 0) {
                scorch[i] = 0.25f + 0.4f * prog;
            }
        }
        spawnTimer = c == 0 ? 3.5f : 4.5f;
        nextKind = c % FireBrigadeArt.RES_KINDS;
        callStr = "CALL " + (c + 1);
        callLine = "CALL " + (c + 1) + "  -  " + b.spec.name + "  -  " + b.floors + " FLOORS";
        pullFire = new String[b.floors];
        pullRes = new String[b.floors];
        for (int f = 0; f < b.floors; f++) {
            pullFire[f] = "PULL HARDER  -  FIRE ON FLOOR " + (f + 1);
            pullRes[f] = "PULL HARDER  -  RESIDENT ON FLOOR " + (f + 1);
        }
        currentFloors = b.floors + " FLOORS  -  " + (b.floors >= 7 ? "PULL HARD FOR THE TOP" : "THE FIRE IS CLIMBING");
        netX = bld.side - 110f * u;
        netSquash = 0;
        countFire();
    }

    private void countFire() {
        FireBrigadeArt.Building b = bld;
        int n = b.floors * b.cols;
        burnSum = 0;
        burnCount = 0;
        float sx = 0;
        float sy = 0;
        float bx = bldScreenX(b);
        float by = groundY - b.fh;
        for (int i = 0; i < n; i++) {
            if (heat[i] > 0) {
                burnCount++;
                burnSum += heat[i];
                sx += heat[i] * (bx + b.wx[i] + b.ww * 0.5f);
                sy += heat[i] * (by + b.wy[i] + b.wh * 0.5f);
            }
        }
        if (burnSum > 0) {
            fireCx = sx / burnSum;
            fireCy = sy / burnSum;
        }
    }

    /** Groups this frame's burning windows into fire masses and picks the level of detail. */
    private void computeRuns() {
        FireBrigadeArt.Building b = bld;
        runs = 0;
        for (int f = 0; f < b.floors; f++) {
            int col = 0;
            while (col < b.cols) {
                if (heat[f * b.cols + col] <= 0) {
                    col++;
                    continue;
                }
                int c0 = col;
                float mx = 0;
                float sc = 0;
                while (col < b.cols && heat[f * b.cols + col] > 0) {
                    mx = Math.max(mx, heat[f * b.cols + col]);
                    sc = Math.max(sc, scorch[f * b.cols + col]);
                    col++;
                }
                runF[runs] = f;
                runC0[runs] = c0;
                runLen[runs] = col - c0;
                runHeat[runs] = mx;
                runScorch[runs] = sc;
                runs++;
            }
        }
        int n = burnCount;
        lod = n <= LOD_FIRES[0] ? 0 : n <= LOD_FIRES[1] ? 1 : n <= LOD_FIRES[2] ? 2 : 3;
    }

    private void stepFire(float gdt) {
        FireBrigadeArt.Building b = bld;
        int cols = b.cols;
        int floors = b.floors;
        int n = cols * floors;
        for (int i = 0; i < n; i++) {
            if (heat[i] <= 0) {
                expo[i] = Math.max(0f, expo[i] - 0.02f * gdt);
            }
            wet[i] = Math.max(0f, wet[i] - 0.085f * gdt);
        }
        float m = spreadMult * gdt;
        for (int i = 0; i < n; i++) {
            float hh = heat[i];
            if (hh <= 0) {
                continue;
            }
            heat[i] = Math.min(HEAT_MAX, hh + GROWTH * gdt * (1f - 0.75f * wet[i]));
            scorch[i] = Math.min(1f, scorch[i] + 0.07f * gdt * hh);
            if (hh < 0.3f) {
                continue;
            }
            int f = i / cols;
            int c = i % cols;
            float k = hh * m;
            if (f + 1 < floors) {
                expose(i + cols, SPREAD_UP * k);
                if (c > 0) {
                    expose(i + cols - 1, SPREAD_DIAG * k);
                }
                if (c + 1 < cols) {
                    expose(i + cols + 1, SPREAD_DIAG * k);
                }
            }
            if (f > 0) {
                expose(i - cols, SPREAD_DOWN * k);
            }
            if (c > 0) {
                expose(i - 1, SPREAD_SIDE * k);
            }
            if (c + 1 < cols) {
                expose(i + 1, SPREAD_SIDE * k);
            }
        }
        for (int i = 0; i < n; i++) {
            if (heat[i] <= 0 && expo[i] >= 1f) {
                if (resWin[i] >= 0) {
                    expo[i] = 0.99f;    // a resident's own window holds until they are out
                } else {
                    ignite(i);
                }
            }
        }
        countFire();
        float frac = burnSum / n;
        integ -= 0.011f * (float) Math.pow(frac, 1.2) * gdt;
    }

    private void expose(int j, float amt) {
        if (heat[j] > 0) {
            return;
        }
        expo[j] += amt * (1f - 0.9f * wet[j]);
    }

    private void ignite(int i) {
        FireBrigadeArt.Building b = bld;
        heat[i] = 0.22f;
        expo[i] = 0;
        float x = bldScreenX(b) + b.wx[i] + b.ww * 0.5f;
        float y = groundY - b.fh + b.wy[i] + b.wh * 0.5f;
        float cx = camXf();
        // The window goes: glass falls, sparks fly, a flash of flame.
        for (int k = 0; k < 8; k++) {
            spawnDrop(x + cx + (rnd.nextFloat() - 0.5f) * b.ww, y, (rnd.nextFloat() - 0.5f) * 140f * u,
                    -(rnd.nextFloat() * 120f) * u, 0.9f, 1.6f * u);
        }
        for (int k = 0; k < 10; k++) {
            spawnEmber(x + cx, y, (rnd.nextFloat() - 0.5f) * 220f * u, -(60f + rnd.nextFloat() * 200f) * u,
                    0.8f + rnd.nextFloat() * 0.8f, (2f + rnd.nextFloat() * 2f) * u);
        }
        flash(x, y, b.ww * 1.6f, 0.3f, 0xFFFFA040);
        if (sessionSeconds - lastWhooshAt > 9.0 && state == S_PLAY) {
            lastWhooshAt = sessionSeconds;
            fly("WHOOSH!", x, y - b.wh, 24f, 0xFFFF9A4A);
        }
    }

    private boolean floorClear(int f) {
        FireBrigadeArt.Building b = bld;
        for (int c = 0; c < b.cols; c++) {
            if (heat[f * b.cols + c] > 0) {
                return false;
            }
        }
        return true;
    }

    /* ================================================================ residents ===== */

    private void stepResidents(float gdt) {
        FireBrigadeArt.Building b = bld;
        java.util.Arrays.fill(floorUrg, 0);
        spawnTimer -= gdt;
        if (spawnTimer <= 0) {
            spawnTimer = 9f + rnd.nextFloat() * 4f;
            if (waiting() < 3) {
                spawnResident();
            }
        }
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] != R_WAIT) {
                continue;
            }
            rT[r] -= gdt;
            if (floorClear(rFloor[r])) {
                rescue(r);
            } else if (rT[r] <= 0) {
                toRoof(r);
            } else {
                int f = rFloor[r];
                floorUrg[f] = Math.max(floorUrg[f], 2f + 1.5f * (1f - rT[r] / rT0[r]));
            }
        }
    }

    private int waiting() {
        int n = 0;
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] == R_WAIT) {
                n++;
            }
        }
        return n;
    }

    private void spawnResident() {
        FireBrigadeArt.Building b = bld;
        int slot = -1;
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] == R_NONE) {
                slot = r;
                break;
            }
        }
        if (slot < 0) {
            return;
        }
        int best = -1;
        float bestS = -1;
        for (int i = 0; i < b.floors * b.cols; i++) {
            int f = i / b.cols;
            if (f == 0 || heat[i] > 0 || resWin[i] >= 0 || floorClear(f)) {
                continue;
            }
            int c = i % b.cols;
            boolean near = (c > 0 && heat[i - 1] > 0) || (c + 1 < b.cols && heat[i + 1] > 0)
                    || heat[i - b.cols] > 0;
            float s = rnd.nextFloat() + (near ? 0.8f : 0f) + 0.3f * f / b.floors;
            if (s > bestS) {
                bestS = s;
                best = i;
            }
        }
        if (best < 0) {
            return;
        }
        int f = best / b.cols;
        rState[slot] = R_WAIT;
        rKind[slot] = nextKind;
        nextKind = (nextKind + 1 + rnd.nextInt(2)) % FireBrigadeArt.RES_KINDS;
        rWin[slot] = best;
        rFloor[slot] = f;
        rT0[slot] = 17f + 9f * f / b.floors;
        rT[slot] = rT0[slot];
        rAt[slot] = sessionSeconds;
        resWin[best] = slot;
    }

    private void rescue(int r) {
        FireBrigadeArt.Building b = bld;
        savedVisit++;
        bests.recordHighest(K_BEST, savedVisit);
        cheerUntil = sessionSeconds + 2.4;
        int w = rWin[r];
        float x = bldScreenX(b) + b.wx[w] + b.ww * 0.5f;
        float y = groundY - b.fh + b.wy[w];
        fly("SAVED!", x, y - 6f * u, 30f, 0xFF6CF09A);
        rAt[r] = sessionSeconds;
        if (rFloor[r] == 0) {
            resWin[w] = -1;
            rState[r] = R_RUN;
            rX[r] = x;
            rY[r] = groundY + 14f * u;
        } else {
            rState[r] = R_DOUSED;
        }
    }

    private void toRoof(int r) {
        FireBrigadeArt.Building b = bld;
        int w = rWin[r];
        resWin[w] = -1;
        rState[r] = R_TO_ROOF;
        rAt[r] = sessionSeconds;
        float x = bldScreenX(b) + b.wx[w] + b.ww * 0.5f;
        fly("TO THE ROOF!", x, groundY - b.fh + b.wy[w] - 6f * u, 22f, 0xFFFFC870);
        rX[r] = Math.max(bldScreenX(b) + 26f * u, Math.min(bldScreenX(b) + b.bw - 26f * u, x));
        rY[r] = roofY() - bld.parapet * 0.35f;
    }

    private float roofY() {
        return groundY - bld.bodyH();
    }

    /** Animations that do not touch the score: the net, the jump, the run, the roof, the airlift. */
    private void stepActors(float dt) {
        FireBrigadeArt.Building b = bld;
        float bx = bldScreenX(b);
        float feet = groundY + 16f * u;
        float netY = feet - 46f * u;
        // The net crew serves whoever has waited longest.
        int want = -1;
        boolean jumping = false;
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] == R_JUMP) {
                jumping = true;
            }
            if (rState[r] == R_DOUSED && (want < 0 || rAt[r] < rAt[want])) {
                want = r;
            }
        }
        float idle = b.side - 110f * u;
        float target = jumping ? netX : want >= 0 ? b.wx[rWin[want]] + b.ww * 0.5f : idle;
        float d = target - netX;
        float step = 620f * u * dt;
        netRunning = Math.abs(d) > 2f * u;
        netX += Math.abs(d) <= step ? d : Math.signum(d) * step;
        netSquash = Math.max(0f, netSquash - dt * 4f);
        if (want >= 0 && !jumping && Math.abs(target - netX) < 3f * u) {
            int r = want;
            int w = rWin[r];
            resWin[w] = -1;
            rState[r] = R_JUMP;
            rX[r] = bx + b.wx[w] + b.ww * 0.5f;
            rY[r] = groundY - b.fh + b.wy[w] + b.wh;
            rVy[r] = -260f * u;
            rBounce[r] = 0;
        }
        float crowdL = bx + b.bw + 120f * u;
        for (int r = 0; r < RMAX; r++) {
            switch (rState[r]) {
                case R_JUMP:
                    rVy[r] += 1800f * u * dt;
                    rY[r] += rVy[r] * dt;
                    rX[r] += (bx + netX - rX[r]) * Math.min(1f, dt * 8f);
                    if (rY[r] >= netY && rVy[r] > 0) {
                        if (rBounce[r] == 0) {
                            rBounce[r] = 1;
                            rVy[r] = -430f * u;
                            netSquash = 1f;
                            splash(rX[r], netY, 6, 0.3f, false);
                        } else {
                            rState[r] = R_RUN;
                            rY[r] = feet;
                            rAt[r] = sessionSeconds;
                        }
                    }
                    break;
                case R_RUN:
                    rX[r] += 330f * u * dt;
                    if (rX[r] > crowdL + 90f * u) {
                        rState[r] = R_NONE;
                        cheerUntil = Math.max(cheerUntil, sessionSeconds + 1.2);
                    }
                    break;
                case R_TO_ROOF:
                    if (sessionSeconds - rAt[r] > 1.2) {
                        rState[r] = R_ROOF;
                        rAt[r] = sessionSeconds;
                    }
                    break;
                default:
                    break;
            }
        }
        stepHeli(dt);
    }

    /* ================================================================ the helicopter ===== */

    private int roofWaiting() {
        int best = -1;
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] == R_ROOF && (best < 0 || rAt[r] < rAt[best])) {
                best = r;
            }
        }
        return best;
    }

    private void stepHeli(float dt) {
        double now = sessionSeconds;
        int roof = roofWaiting();
        if (roof >= 0 && (hState == H_OFF || hState == H_AMBIENT)) {
            if (hState == H_OFF) {
                hX = vw + 140f * u;
                hY = vh * 0.10f;
                hVx = 0;
                hVy = 0;
            }
            hState = H_RESCUE;
            hTarget = roof;
        }
        switch (hState) {
            case H_OFF:
                if (now > nextAmbientAt && state == S_PLAY) {
                    hState = H_AMBIENT;
                    hX = vw + 140f * u;
                    hY = vh * (0.09f + rnd.nextFloat() * 0.05f);
                    hVx = -115f * u;
                    hVy = 0;
                }
                break;
            case H_AMBIENT:
                hX += hVx * dt;
                hY += (float) Math.sin(now * 0.9) * 6f * u * dt;
                if (hX < -260f * u) {
                    hState = H_OFF;
                    nextAmbientAt = now + 32 + rnd.nextFloat() * 22;
                }
                break;
            case H_RESCUE: {
                if (hTarget < 0 || rState[hTarget] != R_ROOF) {
                    hTarget = roofWaiting();
                    if (hTarget < 0) {
                        hState = H_LEAVE;
                        break;
                    }
                }
                // The winch straight above whoever is waiting.
                float tx = rX[hTarget] - FireBrigadeArt.HELI_WINCH_X * u;
                float ty = rY[hTarget] - 132f * u;
                ty = Math.max(-8f * u, ty);
                float ax = (tx - hX) * 3f - hVx * 2.4f;
                float ay = (ty - hY) * 3f - hVy * 2.4f;
                hVx += ax * dt;
                hVy += ay * dt;
                float sp = (float) Math.hypot(hVx, hVy);
                float max = 420f * u;
                if (sp > max) {
                    hVx *= max / sp;
                    hVy *= max / sp;
                }
                hX += hVx * dt;
                hY += hVy * dt;
                if (Math.abs(tx - hX) < 6f * u && Math.abs(ty - hY) < 6f * u) {
                    hState = H_HOVER;
                    hPhaseAt = now;
                    rState[hTarget] = R_LIFT;
                    rAt[hTarget] = now;
                }
                break;
            }
            case H_HOVER: {
                hX += (float) Math.sin(now * 2.1) * 4f * u * dt;
                double age = now - hPhaseAt;
                if (age > 1.9 && hTarget >= 0) {
                    rState[hTarget] = R_NONE;
                    airlifted++;
                    fly("AIRLIFTED!", hX + FireBrigadeArt.HELI_W * 0.5f * u, hY + 110f * u, 22f, 0xFFB8D0FF);
                    cheerUntil = Math.max(cheerUntil, now + 1.0);
                    hTarget = roofWaiting();
                    if (hTarget >= 0) {
                        hState = H_RESCUE;
                    } else {
                        hState = H_LEAVE;
                    }
                }
                break;
            }
            case H_LEAVE:
                hVx += (-260f * u - hVx) * Math.min(1f, dt * 1.5f);
                hVy += (-90f * u - hVy) * Math.min(1f, dt * 1.5f);
                hX += hVx * dt;
                hY += hVy * dt;
                if (hX < -300f * u || hY < -150f * u) {
                    hState = H_OFF;
                    nextAmbientAt = now + 30 + rnd.nextFloat() * 20;
                }
                break;
            default:
                break;
        }
    }

    /* ================================================================ outcomes and the street ===== */

    private void saved() {
        state = S_SAVED;
        stateAt = sessionSeconds;
        buildingsVisit++;
        lifetimeBuildings++;
        bests.putFloat(K_BUILDINGS, lifetimeBuildings);
        cheerUntil = sessionSeconds + T_STAMP + 0.6;
        shake.kick(12f * u);
        // A salute: the cannon throws a fountain over the street.
        nozzleExit();
        for (int i = 0; i < 46; i++) {
            float a = (float) (-Math.PI / 2 + (rnd.nextFloat() - 0.3f) * 0.9f);
            float sp = (420f + rnd.nextFloat() * 380f) * u;
            spawnDrop(exX + camXf(), exY, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp,
                    1.6f + rnd.nextFloat() * 0.8f, (2.2f + rnd.nextFloat() * 2.5f) * u);
        }
    }

    private void lost() {
        state = S_LOST;
        stateAt = sessionSeconds;
        // Everyone still inside goes up to the roof for the helicopter. Nobody is left behind.
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] == R_WAIT) {
                toRoof(r);
            }
        }
    }

    private void stepState(float dt) {
        double now = sessionSeconds;
        double age = now - stateAt;
        if (state == S_LOST) {
            // The crews contain it: what is left dies down to char and smoke.
            float k = (float) Math.exp(-dt * 0.9f);
            for (int i = 0; i < bld.floors * bld.cols; i++) {
                if (heat[i] > 0) {
                    heat[i] *= k;
                    scorch[i] = Math.min(1f, scorch[i] + dt * 0.4f);
                }
            }
            countFire();
        }
        if ((state == S_SAVED || state == S_LOST) && age >= T_STAMP
                && (!anyoneInside() || age >= T_STAMP + 9.0)) {
            startPan();
        } else if (state == S_PAN) {
            float t = (float) Math.min(1.0, age / T_PAN);
            float e = t * t * (3f - 2f * t);
            double prev = camX;
            camX = (call - 1) * (double) vw + vw * e;
            wheelAng += (float) ((camX - prev) / (FireBrigadeArt.WHEEL_R * u) * 57.2958);
            if (t >= 1f) {
                camX = call * (double) vw;
                state = S_PLAY;
                stateAt = now;
                oldBld = null;
                bannerKind = B_CALL;
                bannerText = callLine;
                bannerAt = now;
                bannerSeenAt = now;
            }
        } else if (state == S_PLAY) {
            camX = call * (double) vw;
        }
    }

    /** True while a resident is still jumping, running, on the roof or waiting for the net. */
    private boolean anyoneInside() {
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] != R_NONE && rState[r] != R_WAIT) {
                return true;
            }
        }
        return false;
    }

    private void startPan() {
        oldLost = state == S_LOST;
        int n = bld.floors * bld.cols;
        for (int i = 0; i < n; i++) {
            oldScorch[i] = heat[i] > 0 ? 1f : scorch[i];
        }
        FireBrigadeArt.Building nb = nextBld;
        if (nb == null || nb.call != call + 1) {
            nb = bakeBuilding(call + 1);
        }
        nextBld = null;
        oldBld = bld;
        oldBld.backdrop = null;
        bld = nb;
        call++;
        state = S_PAN;
        stateAt = sessionSeconds;
        if (hState != H_OFF) {
            hState = H_LEAVE;
        }
        initBuilding(call, 0f);
        prebake(call + 1);
    }

    private float bldScreenX(FireBrigadeArt.Building b) {
        return (float) (b.call * (double) vw + centreX - b.bw / 2f - camX);
    }

    private float camXf() {
        return (float) camX;
    }

    /* ================================================================ art ===== */

    private void ensureArt(int w, int h) {
        if (skyBmp != null && w == vw && h == vh) {
            return;
        }
        vw = w;
        vh = h;
        dens = getResources().getDisplayMetrics().density;
        u = Math.max(0.5f, Math.min(w / 1896f, h / 830f));
        groundY = Math.round(h * 0.80f);
        streetTop = groundY - h * 0.30f;
        centreX = w * 0.585f;
        engX = 18f * u;
        engY = h - 6f * u - FireBrigadeArt.ENGINE_H * u;
        pivX = engX + FireBrigadeArt.PIVOT_X * u;
        pivY = engY + FireBrigadeArt.PIVOT_Y * u;
        skyBmp = FireBrigadeArt.sky(Math.max(2, w / 2), Math.max(2, h / 2), groundY / 2f);
        skylineBmp = FireBrigadeArt.skyline(w, Math.round(groundY * 0.52f), u);
        neighSigns = new FireBrigadeArt.Signs();
        neighBmp = FireBrigadeArt.neighbours(w, Math.round(groundY * 0.58f), u, neighSigns);
        streetBmp = FireBrigadeArt.street(w, h, groundY, streetTop, u);
        glowBmp = FireBrigadeArt.glow(64);
        flameW = 56;
        flameH = 132;
        flameBmp = FireBrigadeArt.flameSheet(flameW, flameH, FLAME_FRAMES);
        int pn = Math.max(32, Math.round(110f * u));
        int sn = Math.max(48, Math.round(128f * u));
        smokeBmp = FireBrigadeArt.smokePuff(sn, 3);
        smoke2Bmp = FireBrigadeArt.smokePuff(sn, 8);
        steamBmp = FireBrigadeArt.puff(pn, true, 5);
        blobBmp = FireBrigadeArt.blob(Math.max(16, Math.round(40f * u)));
        ropeBmp = FireBrigadeArt.rope(96, 28);
        sheathBmp = FireBrigadeArt.sheath(64, 32);
        fanBmp = FireBrigadeArt.fan(Math.max(32, Math.round(120f * u)), Math.max(24, Math.round(84f * u)), 7);
        baseW = 16f * u;
        dropBmp = FireBrigadeArt.droplet(Math.max(8, Math.round(14f * u)));
        coneBmp = FireBrigadeArt.cone(Math.round(560f * u), Math.round(200f * u));
        engineBmp = FireBrigadeArt.engine(u);
        wheelBmp = FireBrigadeArt.wheel(u);
        boomBaseBmp = FireBrigadeArt.boomSection(u, 165f, 22f);
        boomFlyBmp = FireBrigadeArt.boomSection(u, 150f, 16f);
        basketBmp = FireBrigadeArt.basket(u);
        fighterBmp = FireBrigadeArt.basketFighter(u);
        pumperBmp = FireBrigadeArt.pumper(u);
        nozzleBmp = FireBrigadeArt.nozzle(u);
        netBmp = FireBrigadeArt.netCrew(u);
        resBmp = FireBrigadeArt.residents();
        heliBmp = FireBrigadeArt.heli(u);
        crowdBackBmp = FireBrigadeArt.crowd(u, true, false);
        crowdBackCheerBmp = FireBrigadeArt.crowd(u, true, true);
        crowdFrontBmp = FireBrigadeArt.crowd(u, false, false);
        crowdFrontCheerBmp = FireBrigadeArt.crowd(u, false, true);
        barrierBmp = FireBrigadeArt.barrier(u);
        nextBld = null;
        bakingCall = -1;
        bld = null;
        oldBld = null;
        needInit = true;
    }

    private FireBrigadeArt.Building bakeBuilding(int c) {
        FireBrigadeArt.Spec s = FireBrigadeArt.SPECS[c % FireBrigadeArt.SPECS.length];
        FireBrigadeArt.Building b = FireBrigadeArt.layout(s, groundY, u);
        b.call = c;
        FireBrigadeArt.bake(b, u, dens);
        // Where something tall stands at the kerb once the camera stops: the crowd right of the building,
        // the net crew at its post left of it. No shop sign is lettered behind them.
        float bx = centreX - b.bw / 2f;
        float crowdL = bx + b.bw + 120f * u;
        float netC = bx + b.side - 110f * u;
        float[] keepOut = {crowdL - 4f * u, crowdL + 456f * u, netC - 84f * u, netC + 84f * u};
        b.backdrop = FireBrigadeArt.backdrop(vw, vh, groundY, skyBmp, skylineBmp, neighBmp, streetBmp, streetTop,
                c * (double) vw, neighSigns, keepOut, u);
        return b;
    }

    /** Bakes the next building on a background thread while this one burns (software canvases only). */
    private void prebake(final int c) {
        if (bakingCall == c) {
            return;
        }
        bakingCall = c;
        nextBld = null;
        final int w = vw;
        Thread th = new Thread(() -> {
            FireBrigadeArt.Building b = bakeBuilding(c);
            if (bakingCall == c && vw == w) {
                nextBld = b;
            }
        }, "fire-brigade-bake");
        th.setPriority(Thread.MIN_PRIORITY);
        th.start();
    }

    private void applyInit() {
        needInit = false;
        int c = 0;
        float prog = 0f;
        if (debugPending) {
            debugPending = false;
            c = debugCall;
            prog = debugProgress;
        }
        call = c;
        camX = c * (double) vw;
        state = S_PLAY;
        stateAt = sessionSeconds;
        oldBld = null;
        bld = bakeBuilding(c);
        initBuilding(c, prog);
        prebake(c + 1);
        if (c > 0) {
            bannerKind = B_CALL;
            bannerText = callLine;
            bannerAt = sessionSeconds;
            bannerSeenAt = sessionSeconds;
        }
    }

    /* ================================================================ frame ===== */

    private float exX;
    private float exY;
    private float tipX;
    private float tipY;
    private float nozAng;

    private float ncx;
    private float ncy;

    /** Where the boom's tip and the cannon's pivot are this frame. */
    private void cannonPivot() {
        float a = (float) Math.toRadians(boomAng);
        float len = 250f * u + boomExt;
        tipX = pivX + (float) Math.cos(a) * len;
        tipY = pivY - (float) Math.sin(a) * len;
        ncx = tipX + 44f * u - recoil * 5f * u;
        ncy = tipY - 4f * u;
    }

    /** Points the cannon at (tx, ty) and puts its muzzle in {@link #exX}, {@link #exY}. */
    private void aim(float tx, float ty) {
        nozAng = (float) Math.atan2(ty - ncy, tx - ncx);
        nozAng = (float) Math.max(-1.45, Math.min(0.35, nozAng));
        exX = ncx + (float) Math.cos(nozAng) * 40f * u;
        exY = ncy + (float) Math.sin(nozAng) * 40f * u;
    }

    /** The cannon this frame: along the live jet's first stretch, else at the planned target. */
    private void nozzleExit() {
        cannonPivot();
        if (!Float.isNaN(streamCx)) {
            aim(streamCx, streamCy);
        } else if (bld != null && planWin >= 0 && state == S_PLAY) {
            float ix = bldScreenX(bld) + bld.wx[planWin] + bld.ww * 0.5f;
            float iy = groundY - bld.fh + bld.wy[planWin] + bld.wh * 0.5f;
            aim(ncx + (ix - ncx) * 0.42f, Math.min(ncy, iy) - (0.16f * Math.abs(ix - ncx) + 30f * u));
        } else {
            aim(ncx + 200f * u, ncy - 120f * u);
        }
    }

    /** The control point of the arc from (ex, ey) to (lx, ly), in {@link #arcCx}, {@link #arcCy}. */
    private void arcThrough(float ex, float ey, float lx, float ly, float lift) {
        float dx = lx - ex;
        float rise = Math.max(0f, ey - ly);
        arcCx = ex + dx * 0.42f;
        arcCy = Math.min(ey, ly) - (0.16f * Math.abs(dx) + 30f * u + rise * 0.18f) * lift;
    }

    /**
     * A point on the water's way up to (px, py) at fraction {@code s}: along the foot of the wall from its
     * corner (clear of the net crew on the pavement), then up it. Into {@link #tx0}, {@link #ty0}.
     */
    private void climbPoint(float px, float py, float s) {
        float foot = groundY - 3f * u;
        float x0 = bldScreenX(bld) + bld.side * 0.5f;
        if (s < 0.2f) {
            tx0 = x0 + (px - x0) * (s / 0.2f);
            ty0 = foot;
        } else {
            tx0 = px;
            ty0 = foot + (py - foot) * ((s - 0.2f) / 0.8f);
        }
    }

    /**
     * The water this frame, visual only (hits are counted in {@link #land}): through the drive the
     * pressure builds and the stream climbs the wall toward where this stroke will reach; the shot
     * drives it onto the fire; it pours, then tails off and drips into the recovery.
     */
    private void stepStream(float dt) {
        // The cannon swings to the live arc smoothly, never snapping at a catch.
        float was = nozAng;
        nozzleExit();
        float want = nozAng;
        nozAng = was + (want - was) * Math.min(1f, dt * 16f);
        exX = ncx + (float) Math.cos(nozAng) * 40f * u;
        exY = ncy + (float) Math.sin(nozAng) * 40f * u;
        FireBrigadeArt.Building b = bld;
        float cx = camXf();
        int live = -1;
        for (int j = 0; j < JMAX; j++) {
            if (jLive[j] && (live < 0 || jAt[j] > jAt[live])) {
                live = j;
            }
        }
        double now = sessionSeconds;
        // Every live jet: its landing point walks from where the build-up had it to the target.
        for (int j = 0; j < JMAX; j++) {
            if (!jLive[j]) {
                continue;
            }
            float age = (float) (now - jAt[j]);
            if (age < T_TRAVEL) {
                float q = age / T_TRAVEL;
                q = 1f - (1f - q) * (1f - q);
                jLx[j] = jSx[j] + (jIx[j] - jSx[j]) * q;
                jLy[j] = jSy[j] + (jIy[j] - jSy[j]) * q;
            } else {
                jLx[j] = jIx[j] + (float) Math.sin(age * 23.0 + j) * 2.5f * u;
                jLy[j] = jIy[j] + (float) Math.sin(age * 17.0 + j * 2) * 3f * u;
            }
            arcThrough(exX, exY, jLx[j], jLy[j], 1f);
            jCx[j] = arcCx;
            jCy[j] = arcCy;
        }
        boolean pouring = live >= 0 && now - jAt[live] < T_TRAVEL + T_POUR;
        float dq = state == S_PLAY && b != null ? driveProgress() : -1f;
        buildOn = false;
        if (dq >= 0f && !pouring) {
            if (driveCol < 0) {
                int w = planWin >= 0 ? planWin : topFireWindow();
                driveCol = w >= 0 ? w % b.cols : b.cols / 2;
            }
            float reach = Math.min(1.04f, reachOf(previewK()) + assist);
            float px = bldScreenX(b) + b.side + (driveCol + 0.5f) * b.pitch;
            float py = groundY - reach * b.bodyH();
            climbPoint(px, py, 0.62f * (float) Math.pow(dq, 0.85));
            buildLx = tx0;
            buildLy = ty0;
            buildDq = dq;
            buildW = baseW * (0.4f + 0.6f * dq);
            buildOn = true;
            arcThrough(exX, exY, buildLx, buildLy, 0.55f + 0.45f * dq);
            streamCx = arcCx;
            streamCy = arcCy;
        } else if (live >= 0 && now - jAt[live] < T_TRAVEL + T_POUR + T_DROP * 0.5f) {
            streamCx = jCx[live];
            streamCy = jCy[live];
        } else {
            streamCx = Float.NaN;
        }
        // Spray peeling off the stream, and the build-up's water hitting the wall.
        float sx0 = exX;
        float sy0 = exY;
        float scx;
        float scy;
        float slx;
        float sly;
        float sw;
        float rate;
        if (buildOn) {
            scx = streamCx;
            scy = streamCy;
            slx = buildLx;
            sly = buildLy;
            sw = buildW;
            rate = 22f;
        } else if (pouring) {
            scx = jCx[live];
            scy = jCy[live];
            slx = jLx[live];
            sly = jLy[live];
            sw = jW[live];
            rate = 40f;
        } else {
            return;
        }
        float n = dt * rate * (sw / baseW);
        while (n > 0f) {
            if (n < 1f && rnd.nextFloat() > n) {
                break;
            }
            n -= 1f;
            float tt = 0.15f + rnd.nextFloat() * 0.85f;
            float x = bez(sx0, scx, slx, tt);
            float y = bez(sy0, scy, sly, tt);
            float dx = 2f * (1f - tt) * (scx - sx0) + 2f * tt * (slx - scx);
            float dy = 2f * (1f - tt) * (scy - sy0) + 2f * tt * (sly - scy);
            float dl = (float) Math.sqrt(dx * dx + dy * dy) + 0.001f;
            float sp = (140f + rnd.nextFloat() * 260f) * u;
            float side = (rnd.nextFloat() - 0.5f) * 140f * u;
            spawnDrop(x + cx, y, dx / dl * sp - dy / dl * side, dy / dl * sp + dx / dl * side,
                    0.7f + rnd.nextFloat() * 0.6f, (1.4f + rnd.nextFloat() * 2.0f) * u);
        }
        if (buildOn && rnd.nextFloat() < dt * 30f) {
            float a = (float) (Math.PI * (0.95f + rnd.nextFloat() * 0.8f));
            float sp = (90f + rnd.nextFloat() * 180f) * u;
            spawnDrop(buildLx + cx, buildLy, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp * 0.8f - 40f * u,
                    0.8f + rnd.nextFloat() * 0.4f, (1.8f + rnd.nextFloat() * 2f) * u);
        }
    }

    private void stepBoom(float dt) {
        FireBrigadeArt.Building b = bld;
        float plan = Math.max(lastReach, reachOf(Math.max(0.8f, strokesSeen >= 3 ? heightK : sessionK)) + assist);
        planWin = state == S_PLAY ? pickTarget(plan) : -1;
        float tx;
        float ty;
        int aim = planWin >= 0 ? planWin : state == S_PLAY ? topFireWindow() : -1;
        if (aim >= 0) {
            tx = bldScreenX(b) + b.wx[aim] + b.ww * 0.5f;
            ty = groundY - b.fh + b.wy[aim] + b.wh * 0.5f;
        } else {
            tx = pivX + 400f * u;
            ty = pivY - 300f * u;
        }
        float want = (float) Math.toDegrees(Math.atan2(pivY - ty, tx - pivX)) * 0.8f + 12f;
        want = Math.max(20f, Math.min(64f, want));
        float d = want - boomAng;
        float step = 70f * dt;
        boomAng += Math.abs(d) <= step ? d : Math.signum(d) * step;
        // Shown, not measured: the fly section slides out up to 60 units, never off its base.
        float extWant = Math.min(1f, assist / 0.3f) * 60f * u;
        boomExt += (extWant - boomExt) * Math.min(1f, dt * 2f);
        recoil = Math.max(0f, recoil - dt * 5f);
        brace = Math.max(0f, brace - dt * 1.6f);
        // The gauge: the water climbs with the drive toward this stroke's reach, then drains.
        float dq = driveProgress();
        if (state == S_PLAY && dq >= 0f) {
            float tgt = reachOf(previewK()) + assist;
            fill = Math.max(fill, tgt * dq);
        } else {
            fill = Math.max(0f, fill - dt * (0.22f + fill * 0.8f));
        }
    }

    @Override
    protected void render(Canvas c, float dt) {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        ensureArt(w, h);
        if (needInit || bld == null) {
            applyInit();
        }
        if (sessionSeconds - lastStrokeAt > 3.5) {
            powerK *= (float) Math.exp(-dt / 3.0);
        }
        stepState(dt);
        stepBoom(dt);
        stepDrive();
        stepJets(dt);
        stepStream(dt);
        double since = sessionSeconds - Math.max(lastStrokeAt, lastFireAt);
        float actTarget = since < REST_AFTER ? 1f : REST_RATE;
        act += (actTarget - act) * Math.min(1f, dt * (actTarget > act ? 3f : 0.6f));
        if (state == S_PLAY) {
            float gdt = dt * act;
            stepFire(gdt);
            stepResidents(gdt);
            countFire();
            if (burnCount == 0) {
                saved();
            } else if (integ <= 0f) {
                integ = 0f;
                lost();
            }
        }
        if (state != S_PLAY) {
            countFire();
        }
        computeRuns();
        float amtWant = Math.min(1f, burnSum / 5f);
        fireAmt += (amtWant - fireAmt) * Math.min(1f, dt * (amtWant > fireAmt ? 2.5f : 1.2f));
        stepActors(dt);
        stepParticles(dt);
        shake.step(dt);
        stepBanner();

        double t = sessionSeconds;
        boolean pan = state == S_PAN;
        bp.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        // The whole world shakes, backdrop included, so a BIG GUN never lifts the building off its street.
        float sx = shake.dx;
        float sy = shake.dy;
        c.save();
        c.translate(sx, sy);
        if (!pan && bld.backdrop != null) {
            c.drawBitmap(bld.backdrop, 0, 0, bp);
        } else {
            FireBrigadeArt.drawSkyLayers(c, bp, rf, vw, vh, groundY, skyBmp, skylineBmp, neighBmp, camX);
            FireBrigadeArt.drawStreetLayer(c, bp, vw, streetBmp, streetTop, camX);
        }
        if (pan && oldBld != null) {
            drawBuilding(c, oldBld, false);
        }
        drawBuilding(c, bld, true);
        drawFireLight(c, t);
        drawSmoke(c);
        drawSmokeLight(c, t);
        drawRoofline(c, t);
        drawFlames(c, t);
        drawSteam(c);
        drawResidents(c, t);
        drawHeli(c, t);
        drawReflections(c, t);
        if (!pan) {
            drawGauge(c, t);
        }
        drawCrowd(c, t, bld);
        if (pan && oldBld != null) {
            drawCrowd(c, t, oldBld);
        }
        drawNetCrew(c, t);
        drawJets(c, t);
        drawEngine(c, t);
        drawForeLight(c, t);
        drawDrops(c);
        drawEmbersAndFlashes(c, t);
        c.restore();
        // Cover the sliver of screen the shake uncovered (only while shaking).
        if (sx != 0f || sy != 0f) {
            p.setColor(0xFF06080D);
            if (sx > 0f) {
                c.drawRect(0, 0, sx, vh, p);
            } else if (sx < 0f) {
                c.drawRect(vw + sx, 0, vw, vh, p);
            }
            if (sy > 0f) {
                c.drawRect(0, 0, vw, sy, p);
            } else if (sy < 0f) {
                c.drawRect(0, vh + sy, vw, vh, p);
            }
        }

        drawHud(c);
        drawBanner(c);
        drawStamp(c);
        drawNextCard(c);
        drawFlying(c, dt);
    }

    /* ================================================================ drawing: the building ===== */

    private void drawBuilding(Canvas c, FireBrigadeArt.Building b, boolean current) {
        float bx = bldScreenX(b);
        if (bx > vw || bx + b.bw < 0) {
            return;
        }
        float by = groundY - b.fh;
        bp.setAlpha(255);
        c.drawBitmap(b.facade, bx, by, bp);
        int n = b.floors * b.cols;
        float[] sc = current ? scorch : oldScorch;
        double t = sessionSeconds;
        // Window interiors: a burning room, or a gutted one.
        for (int i = 0; i < n; i++) {
            rf.set(bx + b.wx[i], by + b.wy[i], bx + b.wx[i] + b.ww, by + b.wy[i] + b.wh);
            if (current && heat[i] > 0) {
                float fl = flick(t, winPh[i]);
                bp.setAlpha(Math.min(255, (int) (150 + 105 * Math.min(1f, heat[i]) * fl)));
                c.drawBitmap(b.lit, null, rf, bp);
            } else if (sc[i] > 0.12f) {
                bp.setAlpha(Math.min(255, (int) (255 * Math.min(1f, sc[i] * 1.5f))));
                c.drawBitmap(b.charred, null, rf, bp);
            }
        }
        // Soot streaking up the wall above every window that has burned - one streak across neighbours
        // that burned together, climbing higher the longer the fire ran (a mature fire's reaches past
        // the next floor's sill).
        for (int f = 0; f < b.floors; f++) {
            int col = 0;
            while (col < b.cols) {
                if (sc[f * b.cols + col] < 0.05f) {
                    col++;
                    continue;
                }
                int c0 = col;
                float mx = 0;
                while (col < b.cols && sc[f * b.cols + col] >= 0.05f) {
                    mx = Math.max(mx, sc[f * b.cols + col]);
                    col++;
                }
                int i0 = f * b.cols + c0;
                int i1 = f * b.cols + col - 1;
                float m = Math.min(1f, mx);
                float sh = b.wh * 0.4f + b.floorH * (0.55f + 0.65f * m);
                float bot = by + b.wy[i0] + b.wh * 0.4f;
                rf.set(bx + b.wx[i0] - b.ww * 0.25f, bot - sh, bx + b.wx[i1] + b.ww * 1.25f, bot);
                tintP.setColor(((int) (200 * m) << 24));
                c.drawBitmap(b.soot, null, rf, tintP);
            }
        }
        bp.setAlpha(255);
        if (!current && oldLost) {
            p.setColor(0x60000000);
            c.drawRect(bx, by + b.roofY - b.parapet, bx + b.bw, groundY, p);
        }
    }

    private static float flick(double t, float ph) {
        return 0.82f + 0.12f * (float) Math.sin(t * 11.0 + ph * 6f) + 0.06f * (float) Math.sin(t * 23.0 + ph * 13f);
    }

    /** Firelight, ADDED: a wash over the building, street and sky, and each window's glow on its bricks. */
    private void drawFireLight(Canvas c, double t) {
        FireBrigadeArt.Building b = bld;
        float amt = fireAmt;
        if (burnSum <= 0 && amt < 0.02f) {
            return;
        }
        float g = 0.84f + 0.10f * (float) Math.sin(t * 7.3) + 0.06f * (float) Math.sin(t * 17.1);
        float bx = bldScreenX(b);
        float body = b.bodyH();
        // The night sky and the face of the building.
        float r = vh * (0.30f + 0.22f * amt);
        addGlow(c, fireCx, fireCy, r, (int) ((30 + 70 * amt) * g), 0xFF7A3A10);
        // A pool of firelight on the pavement and the wet road in front.
        addGlowE(c, bx + b.bw * 0.5f, groundY + 30f * u, b.bw * 0.85f + 140f * u, (70f + 50f * amt) * u,
                (int) ((24 + 105 * amt) * g), 0xFF9A4414);
        // The neighbours' near walls, brighter on the side the fire is.
        float side = Math.max(0f, Math.min(1f, (fireCx - bx) / Math.max(1f, b.bw)));
        float wy = (fireCy + groundY) * 0.5f;
        float ry = body * 0.5f + 70f * u;
        addGlowE(c, bx - 26f * u, wy, 200f * u, ry, (int) ((14 + 85 * amt * (1.15f - side)) * g), 0xFF8A3A12);
        addGlowE(c, bx + b.bw + 26f * u, wy, 200f * u, ry, (int) ((14 + 85 * amt * (0.15f + side)) * g), 0xFF8A3A12);
        float by = groundY - b.fh;
        // One glow per fire mass, as wide as the mass (not one per window: twenty overlapping window
        // glows washed a whole facade out and were the second-biggest overdraw on SUMMIT TOWER).
        float md = Math.max(b.wh, Math.min(b.ww, b.pitch * 0.62f));
        float lg = LOD_GLOW[lod];
        for (int k = 0; k < runs; k++) {
            int i0 = runF[k] * b.cols + runC0[k];
            int nw = runLen[k];
            float hk = Math.min(1f, runHeat[k]);
            float fl = flick(t, winPh[i0]);
            float x0 = bx + b.wx[i0];
            float x1 = bx + b.wx[i0 + nw - 1] + b.ww;
            float rr = md * (1.05f + 0.55f * hk) * lg;
            float rx = (x1 - x0) * 0.5f - b.ww * 0.5f + rr;
            int a = (int) ((50 + 80 * hk) * (1f + 0.12f * (nw - 1)) * fl);
            addGlowE(c, (x0 + x1) * 0.5f, by + b.wy[i0] + b.wh * 0.3f, rx, rr, a, 0xFFFF6A1A);
        }
    }

    /** The smoke's belly lit from the windows below it, and the plume's base over a burning top floor. */
    private void drawSmokeLight(Canvas c, double t) {
        FireBrigadeArt.Building b = bld;
        float amt = fireAmt;
        if (amt < 0.02f || state == S_PAN) {
            return;
        }
        float g = 0.84f + 0.10f * (float) Math.sin(t * 6.1 + 1.0) + 0.06f * (float) Math.sin(t * 15.3);
        int top = topFireWindow();
        float by = groundY - b.fh;
        float ty = top >= 0 ? by + b.wy[top] : fireCy;
        addGlowE(c, fireCx, ty - 70f * u, b.bw * 0.55f + 60f * u, (150f + 60f * amt) * u,
                (int) ((20 + 70 * amt) * g), 0xFFB4561C);
    }

    /**
     * The roof's clutter in front of the plume - water tower, plant, masts as silhouettes - and, when the
     * top floors burn, the glow from below that lights their undersides and the smoke behind them.
     */
    private void drawRoofline(Canvas c, double t) {
        FireBrigadeArt.Building b = bld;
        float bx = bldScreenX(b);
        float by = groundY - b.fh;
        if (b.roof != null) {
            bp.setAlpha(255);
            c.drawBitmap(b.roof, bx, by, bp);
        }
        if (state == S_PAN) {
            return;
        }
        float tk = 0f;
        int f0 = Math.max(0, b.floors - 2);
        for (int i = f0 * b.cols; i < b.floors * b.cols; i++) {
            tk += Math.min(1f, heat[i]);
        }
        tk = Math.min(1f, tk / b.cols);
        if (tk > 0.04f) {
            float g = 0.84f + 0.10f * (float) Math.sin(t * 6.1 + 1.0) + 0.06f * (float) Math.sin(t * 15.3);
            float roofS = by + b.roofY - b.parapet;
            addGlowE(c, fireCx, roofS, b.bw * 0.5f + 80f * u, 130f * u, (int) (90 * tk * g), 0xFFB4561C);
        }
    }

    /** Firelight on what stands in front of it: the engine's flank, the boom crew, the net crew, the crowd. */
    private void drawForeLight(Canvas c, double t) {
        float amt = fireAmt;
        if (amt < 0.02f || state == S_PAN) {
            return;
        }
        FireBrigadeArt.Building b = bld;
        float g = 0.84f + 0.10f * (float) Math.sin(t * 7.3) + 0.06f * (float) Math.sin(t * 17.1);
        float bx = bldScreenX(b);
        addGlowE(c, engX + 370f * u, engY + 90f * u, 210f * u, 115f * u, (int) (64 * amt * g), 0xFFA04A18);
        addGlow(c, tipX + 24f * u, tipY, 95f * u, (int) (56 * amt * g), 0xFFA04A18);
        addGlowE(c, bx + netX, groundY - 34f * u, 125f * u, 80f * u, (int) (66 * amt * g), 0xFFA04A18);
        addGlowE(c, bx + b.bw + 300f * u, groundY - 26f * u, 240f * u, 90f * u, (int) (46 * amt * g), 0xFFA04A18);
    }

    private void addGlowE(Canvas c, float x, float y, float rx, float ry, int a, int rgb) {
        if (a <= 0 || rx <= 0 || ry <= 0) {
            return;
        }
        addP.setColor((Math.min(255, a) << 24) | (rgb & 0xFFFFFF));
        rf.set(x - rx, y - ry, x + rx, y + ry);
        c.drawBitmap(glowBmp, null, rf, addP);
    }

    private void addGlow(Canvas c, float x, float y, float r, int a, int rgb) {
        if (a <= 0 || r <= 0) {
            return;
        }
        addP.setColor((Math.min(255, a) << 24) | (rgb & 0xFFFFFF));
        rf.set(x - r, y - r, x + r, y + r);
        c.drawBitmap(glowBmp, null, rf, addP);
    }

    /**
     * The flames, one fire mass at a time. Inside each room a low blaze sized by that room's heat; out of
     * the top of the mass, tongues spread across its width - more of them the wider it is, taller in the
     * middle, each with its own size, speed, mirror and a lean in the wind - so twenty fires read as
     * fires, not one stamp repeated. A new fire stays a flicker inside its window; a mature one pours
     * out and its crown climbs the wall to the next floor.
     */
    private void drawFlames(Canvas c, double t) {
        if (runs == 0) {
            return;
        }
        FireBrigadeArt.Building b = bld;
        float bx = bldScreenX(b);
        float by = groundY - b.fh;
        float tpw = LOD_TONGUES[lod];
        // The wind that leans the smoke leans the flames: a steady lean to the left that gusts.
        float gust = 0.07f * (float) Math.sin(t * 0.9) + 0.04f * (float) Math.sin(t * 2.3 + 1.0);
        for (int k = 0; k < runs; k++) {
            int i0 = runF[k] * b.cols + runC0[k];
            int nw = runLen[k];
            float x0 = bx + b.wx[i0];
            float x1 = bx + b.wx[i0 + nw - 1] + b.ww;
            float wy = by + b.wy[i0];
            float hot = runHeat[k];
            float hk = Math.min(1f, hot / 1.2f);
            // Inside the rooms (dropped at the top level of detail: the lit window has flames baked in).
            if (lod < 3) {
                for (int j = 0; j < nw; j++) {
                    int i = i0 + j;
                    float hj = heat[i];
                    if (lod == 2 && hj < 0.6f) {
                        continue;
                    }
                    float kj = Math.min(1f, hj / 1.2f);
                    float ph = winPh[i];
                    // Width capped by the window's height: a glass tower's wide, short panes squashed it flat.
                    flame(c, (int) (t * (11.0 + ph * 0.6) + ph * 8), bx + b.wx[i] + b.ww * 0.5f, wy + b.wh,
                            Math.min(b.ww * (0.34f + 0.30f * kj), b.wh * (0.30f + 0.55f * kj)),
                            b.wh * (0.32f + 0.58f * kj), 230);
                }
            }
            if (hot < 0.32f) {
                continue;   // just caught: a flicker in the room, nothing out of the window yet
            }
            float span = x1 - x0;
            int n = Math.max(1, Math.min(7, Math.round(nw * tpw * (0.55f + 0.45f * hk))));
            float slot = span / n;
            float ph0 = winPh[i0];
            float mature = Math.max(0f, Math.min(1f, (hot - 0.9f) / 0.5f)) * Math.min(1f, runScorch[k] * 1.6f);
            float lean = 0.12f + 0.10f * hk + gust;
            float tw0 = Math.max(b.ww * 0.42f, Math.min(b.ww * 0.95f, slot * 1.45f));
            float th0 = b.wh * (0.55f + 1.55f * hk) * (1f + 0.10f * Math.min(3, nw - 1));
            int crown = n / 2;
            for (int j = 0; j < n; j++) {
                float h1 = hash01(ph0, j);
                float h2 = hash01(ph0 + 3.1f, j);
                float mid = n == 1 ? 1f : 1f - Math.abs(2f * (j + 0.5f) / n - 1f);
                float fx = x0 + slot * (j + 0.5f) + (h1 - 0.5f) * slot * 0.35f;
                float tw = tw0 * (0.8f + 0.4f * h2);
                float th = th0 * (0.72f + 0.5f * h1) * (0.85f + 0.3f * mid)
                        * (1f + 0.13f * (float) Math.sin(t * (7.0 + 3.0 * h2) + ph0 + j * 2.1));
                if (j == crown) {
                    th += b.floorH * 0.8f * mature;
                }
                tw = Math.min(tw, th * 0.8f);   // never squat: wide glass panes flattened them
                flameLean(c, (int) (t * (12.0 + 5.0 * h1) + ph0 * 8 + j * 3), fx, wy + b.wh * 0.62f, tw, th,
                        lean * (0.75f + 0.5f * h2), (j & 1) == 1, 255);
            }
        }
    }

    /** 0..1 from a window's phase and an index: fixed per tongue, different between tongues. */
    private static float hash01(float ph, int j) {
        double v = Math.sin(ph * 12.9898 + j * 78.233) * 43758.5453;
        return (float) (v - Math.floor(v));
    }

    private void flame(Canvas c, int frame, float cx, float base, float w, float h, int a) {
        int f = ((frame % FLAME_FRAMES) + FLAME_FRAMES) % FLAME_FRAMES;
        src.set(f * flameW, 0, f * flameW + flameW, flameH);
        rf.set(cx - w / 2f, base - h, cx + w / 2f, base);
        bp.setAlpha(a);
        c.drawBitmap(flameBmp, src, rf, bp);
    }

    /** A tongue leaning with the wind (a skew about its base; positive leans left), optionally mirrored. */
    private void flameLean(Canvas c, int frame, float cx, float base, float w, float h, float lean, boolean flip, int a) {
        int f = ((frame % FLAME_FRAMES) + FLAME_FRAMES) % FLAME_FRAMES;
        src.set(f * flameW, 0, f * flameW + flameW, flameH);
        c.save();
        c.translate(cx, base);
        c.skew(lean, 0f);
        if (flip) {
            c.scale(-1f, 1f);
        }
        rf.set(-w / 2f, -h, w / 2f, 0f);
        bp.setAlpha(a);
        c.drawBitmap(flameBmp, src, rf, bp);
        c.restore();
    }

    /* ================================================================ drawing: residents ===== */

    private void drawResidents(Canvas c, double t) {
        FireBrigadeArt.Building b = bld;
        float bx = bldScreenX(b);
        float by = groundY - b.fh;
        bp.setAlpha(255);
        for (int r = 0; r < RMAX; r++) {
            int st = rState[r];
            if (st == R_NONE) {
                continue;
            }
            int frame = ((int) (t * 4 + r)) % 2;
            if (st == R_WAIT || st == R_DOUSED) {
                int w = rWin[r];
                float wx = bx + b.wx[w];
                float wy = by + b.wy[w];
                float rh = b.wh * 0.94f;
                float rw = rh * FireBrigadeArt.RES_W / FireBrigadeArt.RES_H;
                // Pop in at the window, opaque, with a little bounce.
                float age = (float) (t - rAt[r]);
                float pop = st == R_WAIT && age < 0.3f ? 0.6f + 0.4f * (age / 0.3f) + 0.15f * (float) Math.sin(age / 0.3f * Math.PI) : 1f;
                float cx = wx + b.ww * 0.5f;
                float bot = wy + b.wh;
                resSprite(c, rKind[r], st == R_DOUSED ? (int) (t * 8) % 2 : frame, cx, bot, rw * pop, rh * pop);
                if (st == R_WAIT) {
                    ring(c, wx + b.ww, wy, rT[r] / rT0[r], b, t);
                } else {
                    // Doused: a green tick while they wait for the net.
                    float rr = Math.max(10f * u, Math.min(17f * u, b.wh * 0.24f));
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xF0102018);
                    c.drawCircle(wx + b.ww, wy, rr, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3.5f * u);
                    p.setStrokeCap(Paint.Cap.BUTT);
                    p.setColor(0xFF6CF09A);
                    c.drawLine(wx + b.ww - rr * 0.45f, wy, wx + b.ww - rr * 0.1f, wy + rr * 0.38f, p);
                    c.drawLine(wx + b.ww - rr * 0.1f, wy + rr * 0.38f, wx + b.ww + rr * 0.5f, wy - rr * 0.4f, p);
                    p.setStyle(Paint.Style.FILL);
                }
                if (st == R_WAIT && (age < 3f || age % 5f < 1.3f || rT[r] < 5f)) {
                    // Big, outlined, and it pops: a jump in on arrival, then a bounce every few seconds.
                    boolean hurry = rT[r] < 5f;
                    String s = hurry ? "HURRY!" : "HELP!";
                    float since = age < 3f ? age : age % 5f;
                    float hp = since < 0.32f
                            ? 0.55f + 0.45f * (since / 0.32f) + 0.32f * (float) Math.sin(since / 0.32f * Math.PI)
                            : 1f + 0.07f * (float) Math.abs(Math.sin(t * (hurry ? 9.0 : 5.0) + r));
                    float ringR = Math.max(11f * u, Math.min(18f * u, b.wh * 0.26f));
                    outlined(c, s, cx - b.ww * 0.1f, wy - ringR - 7f * u, dp(textDp(hurry ? 26f : 24f)) * hp,
                            hurry ? 0xFFFF8A6A : 0xFFFFF4D0, 255);
                }
            } else if (st == R_JUMP || st == R_RUN) {
                float rh = 58f * u;
                float rw = rh * FireBrigadeArt.RES_W / FireBrigadeArt.RES_H;
                float bob = st == R_RUN ? Math.abs((float) Math.sin(t * 16)) * 4f * u : 0f;
                resSprite(c, rKind[r], st == R_JUMP ? 0 : frame, rX[r], rY[r] - bob, rw, rh);
            } else if (st == R_ROOF || st == R_LIFT) {
                float rh = Math.min(58f * u, b.floorH * 0.8f);
                float rw = rh * FireBrigadeArt.RES_W / FireBrigadeArt.RES_H;
                float x = rX[r];
                float y = rY[r];
                if (st == R_LIFT) {
                    // The line comes down, then they go up it.
                    float wx = hX + FireBrigadeArt.HELI_WINCH_X * u;
                    float wy = hY + FireBrigadeArt.HELI_WINCH_Y * u;
                    float age = (float) (t - rAt[r]);
                    float down = Math.min(1f, age / 0.6f);
                    float up = age < 0.7f ? 0f : Math.min(1f, (age - 0.7f) / 1.1f);
                    float lineEnd = wy + (y - rh - wy) * down;
                    x = wx;
                    y = y + (wy + rh * 0.9f - y) * up;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFE6EDF7);
                    c.drawRect(wx - 1.2f * u, wy, wx + 1.2f * u, up > 0 ? y - rh : lineEnd, p);
                    if (up <= 0) {
                        x = rX[r];
                        y = rY[r];
                    }
                }
                resSprite(c, rKind[r], frame, x, y, rw, rh);
            }
        }
    }

    private void resSprite(Canvas c, int kind, int frame, float cx, float bottom, float w, float h) {
        int i = kind * 2 + frame;
        src.set(i * FireBrigadeArt.RES_W, 0, i * FireBrigadeArt.RES_W + FireBrigadeArt.RES_W, FireBrigadeArt.RES_H);
        rf.set(cx - w / 2f, bottom - h, cx + w / 2f, bottom);
        bp.setAlpha(255);
        c.drawBitmap(resBmp, src, rf, bp);
    }

    /** A resident's countdown: a ring that empties, green to amber to red, on the window's corner. */
    private void ring(Canvas c, float x, float y, float left, FireBrigadeArt.Building b, double t) {
        float r = Math.max(11f * u, Math.min(18f * u, b.wh * 0.26f));
        float pulse = left < 0.3f ? 1f + 0.12f * (float) Math.abs(Math.sin(t * 9)) : 1f;
        r *= pulse;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF0101620);
        c.drawCircle(x, y, r + 3f * u, p);
        int col = left > 0.55f ? 0xFF6CF09A : left > 0.28f ? 0xFFFFC94A : 0xFFFF5A4A;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5f * u);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(col);
        rf.set(x - r + 2f * u, y - r + 2f * u, x + r - 2f * u, y + r - 2f * u);
        c.drawArc(rf, -90f, 360f * Math.max(0f, left), false, p);
        p.setStyle(Paint.Style.FILL);
    }

    /* ================================================================ drawing: smoke, steam, sparks ===== */

    private void drawSmoke(Canvas c) {
        float cx = camXf();
        for (int i = 0; i < SMAX; i++) {
            if (sT[i] <= 0) {
                continue;
            }
            float age = 1f - sT[i] / sL[i];
            float a = sA[i] * Math.min(1f, age * 4f) * (float) Math.pow(1f - age, 1.2);
            if (a <= 0.01f) {
                continue;
            }
            float r = (sS0[i] + (sS1[i] - sS0[i]) * (float) Math.sqrt(age)) * 0.5f;
            rf.set(sX[i] - cx - r, sY[i] - r, sX[i] - cx + r, sY[i] + r);
            if (rf.right < 0 || rf.left > vw || rf.bottom < 0) {
                continue;
            }
            bp.setColorFilter(smokeTint[Math.min(smokeTint.length - 1, TINT_FROM[sK[i]] + (int) (age * 8.5f))]);
            bp.setAlpha((int) (255 * Math.min(1f, a)));
            c.drawBitmap((i & 1) == 0 ? smokeBmp : smoke2Bmp, null, rf, bp);
        }
        bp.setColorFilter(null);
        bp.setAlpha(255);
    }

    private void drawSteam(Canvas c) {
        float cx = camXf();
        for (int i = 0; i < TMAX; i++) {
            if (tT[i] <= 0) {
                continue;
            }
            float age = 1f - tT[i] / tL[i];
            float a = tA[i] * Math.min(1f, age * 8f) * (1f - age) * (1f - age);
            if (a <= 0.01f) {
                continue;
            }
            float r = (tS0[i] + (tS1[i] - tS0[i]) * (float) Math.sqrt(age)) * 0.5f;
            rf.set(tX[i] - cx - r, tY[i] - r, tX[i] - cx + r, tY[i] + r);
            bp.setAlpha((int) (255 * a));
            c.drawBitmap(steamBmp, null, rf, bp);
        }
        bp.setAlpha(255);
    }

    private void drawDrops(Canvas c) {
        float cx = camXf();
        for (int i = 0; i < DMAX; i++) {
            if (dT[i] <= 0) {
                continue;
            }
            float a = Math.min(1f, dT[i] / dL[i] * 2.5f);
            float r = dS[i];
            rf.set(dX[i] - cx - r, dY[i] - r, dX[i] - cx + r, dY[i] + r);
            bp.setAlpha((int) (235 * a));
            c.drawBitmap(dropBmp, null, rf, bp);
        }
        bp.setAlpha(255);
    }

    private void drawEmbersAndFlashes(Canvas c, double t) {
        float cx = camXf();
        for (int i = 0; i < EMAX; i++) {
            if (eT[i] <= 0) {
                continue;
            }
            float life = eT[i] / eL[i];
            float tw = 0.65f + 0.35f * (float) Math.sin(t * 19 + i * 1.7);
            int a = (int) (255 * Math.min(1f, life * 1.6f) * tw);
            addGlow(c, eX[i] - cx, eY[i], eS[i] * 2.6f, a, life > 0.5f ? 0xFFFFD27A : 0xFFFF7A2A);
        }
        for (int i = 0; i < FMAX; i++) {
            if (fT[i] <= 0) {
                continue;
            }
            float k = fT[i] / fL[i];
            addGlow(c, fX[i], fY[i], fR[i] * (1.2f - 0.4f * k), (int) (230 * k), fC[i]);
        }
        // The engine's light bar: red and blue, alternating in pairs, with a wash on the street.
        int phase = (int) (t * 6.0) % 4;
        float ly = engY + FireBrigadeArt.LIGHTBAR_Y * u;
        float span = (FireBrigadeArt.LIGHTBAR_X1 - FireBrigadeArt.LIGHTBAR_X0) * u;
        for (int k = 0; k < 4; k++) {
            boolean on = (phase < 2) == (k % 2 == 0);
            if (!on) {
                continue;
            }
            float lx = engX + FireBrigadeArt.LIGHTBAR_X0 * u + span * (k + 0.5f) / 4f;
            int col = k % 2 == 0 ? 0xFFFF2A2A : 0xFF3A6AFF;
            addGlow(c, lx, ly, 44f * u, 255, col);
        }
        boolean red = phase < 2;
        addGlow(c, engX + 200f * u, groundY + 20f * u, 300f * u, 34, red ? 0xFFFF2020 : 0xFF2040FF);
    }

    /** The fire and the engine's lights in the wet road. */
    private void drawReflections(Canvas c, double t) {
        FireBrigadeArt.Building b = bld;
        float bx = bldScreenX(b);
        float top = groundY + 34f * u;
        for (int col = 0; col < b.cols; col++) {
            float sum = 0;
            for (int f = 0; f < b.floors; f++) {
                sum += heat[f * b.cols + col] * (1f - 0.5f * f / b.floors);
            }
            if (sum <= 0.05f) {
                continue;
            }
            float k = Math.min(1f, sum / 1.8f);
            float g = 0.8f + 0.2f * (float) Math.sin(t * 9 + col * 2.3);
            float cx = bx + b.side + (col + 0.5f) * b.pitch;
            float hw = b.pitch * 0.30f;
            float len = (90f + 90f * k) * u;
            addP.setColor(((int) (150 * k * g) << 24) | 0xFF7A2A);
            rf.set(cx - hw, top - len * 0.25f, cx + hw, top + len);
            c.drawBitmap(glowBmp, null, rf, addP);
        }
        int phase = (int) (t * 6.0) % 4;
        float lx = engX + 70f * u;
        addP.setColor(phase < 2 ? 0x60FF2A2A : 0x603A6AFF);
        rf.set(lx - 30f * u, top - 10f * u, lx + 30f * u, vh);
        c.drawBitmap(glowBmp, null, rf, addP);
    }

    /* ================================================================ drawing: the engine ===== */

    private void drawEngine(Canvas c, double t) {
        bp.setAlpha(255);
        // Boom first, behind the body: two telescoping sections rotated about the turntable.
        // (Aimed this frame by stepStream.)
        c.save();
        c.rotate(-boomAng, pivX, pivY);
        float bh = boomBaseBmp.getHeight();
        c.drawBitmap(boomBaseBmp, pivX, pivY - bh / 2f, bp);
        float fhh = boomFlyBmp.getHeight();
        c.drawBitmap(boomFlyBmp, pivX + 100f * u + boomExt, pivY - fhh / 2f, bp);
        c.restore();
        // The pulse riding the hose and the boom while the rower drives: the rower IS the pump.
        float ph = strokePhase();
        float dq0 = driveProgress();
        if (state != S_PAN && dq0 >= 0f) {
            float q = dq0;
            float x0 = engX + FireBrigadeArt.HOSE_X0 * u;
            float y0 = engY + FireBrigadeArt.HOSE_Y0 * u;
            float x1 = engX + FireBrigadeArt.HOSE_X1 * u;
            float y1 = engY + FireBrigadeArt.HOSE_Y1 * u;
            float px;
            float py;
            if (q < 0.35f) {
                float k = q / 0.35f;
                px = x0 + (x1 - x0) * k;
                py = y0 + (y1 - y0) * k;
            } else {
                float k = (q - 0.35f) / 0.65f;
                px = pivX + (tipX - pivX) * k;
                py = pivY + (tipY - pivY) * k;
            }
            float r = (8f + 6f * q) * u;
            rf.set(px - r, py - r, px + r, py + r);
            bp.setAlpha(230);
            c.drawBitmap(blobBmp, null, rf, bp);
            bp.setAlpha(255);
            addGlow(c, px, py, r * 2.4f, 120, 0xFF6AB8FF);
        }
        // Body and wheels.
        c.drawBitmap(engineBmp, engX, engY, bp);
        float wr = wheelBmp.getWidth() / 2f;
        for (float wxu : FireBrigadeArt.WHEEL_X) {
            float wx = engX + wxu * u;
            float wy = engY + FireBrigadeArt.WHEEL_Y * u;
            c.save();
            c.rotate(wheelAng, wx, wy);
            c.drawBitmap(wheelBmp, wx - wr, wy - wr, bp);
            c.restore();
        }
        // The light bar's lamps (their glow is added later).
        int phase = (int) (t * 6.0) % 4;
        float ly = engY + FireBrigadeArt.LIGHTBAR_Y * u;
        float span = (FireBrigadeArt.LIGHTBAR_X1 - FireBrigadeArt.LIGHTBAR_X0) * u;
        for (int k = 0; k < 4; k++) {
            boolean on = (phase < 2) == (k % 2 == 0);
            float l = engX + FireBrigadeArt.LIGHTBAR_X0 * u + span * k / 4f;
            p.setColor(k % 2 == 0 ? (on ? 0xFFFF6A5A : 0xFF6A1A16) : (on ? 0xFF8AB0FF : 0xFF16245A));
            c.drawRect(l + 1.5f * u, ly - 3f * u, l + span / 4f - 1.5f * u, ly + 4f * u, p);
        }
        // The pump operator works his lever with the rower's stroke.
        float lvx = engX + FireBrigadeArt.LEVER_X * u;
        float lvy = engY + FireBrigadeArt.LEVER_Y * u;
        float la = (float) Math.toRadians(-110 + 70 * ph);
        float hx = lvx + (float) Math.cos(la) * 30f * u;
        float hy = lvy + (float) Math.sin(la) * 30f * u;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeWidth(5f * u);
        p.setColor(0xFF2A2E36);
        c.drawLine(lvx, lvy, hx, hy, p);
        float pmx = engX + 214f * u;
        float pmy = vh - 2f * u;
        c.drawBitmap(pumperBmp, pmx - 18f * u, pmy - pumperBmp.getHeight(), bp);
        p.setStrokeWidth(7f * u);
        p.setColor(0xFF2A3348);
        c.drawLine(pmx + 6f * u, pmy - 62f * u, hx, hy, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFE2A982);
        c.drawCircle(hx, hy, 4f * u, p);
        // Basket, crew member and cannon at the tip. He braces at the catch and rocks back on the shot.
        float bx = tipX - 8f * u;
        float by = tipY - 9f * u;
        float lean = brace * 7f + recoil * 9f;
        float fx = tipX + 18f * u - recoil * 4f * u;
        float fy = tipY + 18f * u;
        c.save();
        c.rotate(-lean, fx, fy);
        c.drawBitmap(fighterBmp, fx - 16f * u, fy - fighterBmp.getHeight(), bp);
        c.restore();
        float nx = tipX + 44f * u - recoil * 5f * u;
        float ny = tipY - 4f * u;
        c.save();
        c.rotate((float) Math.toDegrees(nozAng), nx, ny);
        c.drawBitmap(nozzleBmp, nx - 8f * u, ny - nozzleBmp.getHeight() / 2f, bp);
        c.restore();
        c.drawBitmap(basketBmp, bx, by, bp);
    }

    /* ================================================================ drawing: the jet ===== */

    private static float bez(float a, float b, float c, float t) {
        float m = 1f - t;
        return m * m * a + 2f * m * t * b + t * t * c;
    }

    private void drawJets(Canvas c, double now) {
        // Older jets first (a tail still falling), then the build-up, the newest jet on top.
        for (int pass = 0; pass < 2; pass++) {
            for (int j = 0; j < JMAX; j++) {
                if (!jLive[j]) {
                    continue;
                }
                boolean newest = true;
                for (int k = 0; k < JMAX; k++) {
                    if (k != j && jLive[k] && jAt[k] > jAt[j]) {
                        newest = false;
                    }
                }
                if (newest != (pass == 1)) {
                    continue;
                }
                float age = (float) (now - jAt[j]);
                float tail = age <= T_TRAVEL + T_POUR ? 0f : Math.min(1f, (age - T_TRAVEL - T_POUR) / T_DROP);
                if (tail >= 0.98f) {
                    continue;
                }
                // The punch: a little fatter while it is being driven home.
                float punch = age < T_TRAVEL ? 1.12f - 0.12f * age / T_TRAVEL : 1f;
                boolean hitting = age >= T_TRAVEL * 0.7f && tail < 0.35f;
                rope(c, exX, exY, jCx[j], jCy[j], jLx[j], jLy[j], tail * tail, jW[j] * punch * (1f - 0.45f * tail),
                        tail, hitting, (float) now, j);
            }
            if (pass == 0 && buildOn) {
                rope(c, exX, exY, streamCx, streamCy, buildLx, buildLy, 0f, buildW, 0f, buildDq > 0.25f, (float) now, 5);
            }
        }
        // Between strokes, while rowing: a thin dribble off the cannon.
        boolean any = buildOn;
        for (int j = 0; j < JMAX && !any; j++) {
            any = jLive[j] && now - jAt[j] < T_TRAVEL + T_POUR + T_DROP * 0.6f;
        }
        if (!any && state == S_PLAY && now - lastStrokeAt < 4.0) {
            float dx = (float) Math.cos(nozAng);
            float dy = (float) Math.sin(nozAng);
            float lx = exX + dx * 30f * u + 26f * u;
            float ly = exY + 120f * u;
            rope(c, exX, exY, exX + dx * 34f * u, exY + dy * 34f * u, lx, ly, 0f, baseW * 0.28f, 0.5f, false,
                    (float) now, 6);
        }
        bp.setAlpha(255);
    }

    /**
     * One stream along the quadratic (ex,ey)-(cx,cy)-(lx,ly), from parameter {@code t0} (above 0 once the
     * pour has stopped and the tail has left the nozzle) to the landing point. Three passes of sprites
     * laid along the tangent: a mist sheath added (its tents overlap by half, so it sums flat - no beads),
     * an opaque capsule core that tapers to half, and a fan of spray where it breaks up at the end.
     */
    private void rope(Canvas c, float ex, float ey, float cx, float cy, float lx, float ly, float t0, float w0,
                      float fall, boolean hitting, float now, int seed) {
        float span = 1f - t0;
        if (span <= 0.02f || w0 <= 0.5f) {
            return;
        }
        float droop = fall * fall * 70f * u;
        float fade = 1f - 0.6f * fall;
        // 1. The mist sheath.
        int ns = 7;
        addP.setColor(((int) (78 * fade) << 24) | 0xA8D2FF);
        for (int i = 0; i < ns; i++) {
            float ta = t0 + span * i / ns;
            float tb = t0 + span * (i + 1) / ns;
            float xa = bez(ex, cx, lx, ta);
            float ya = bez(ey, cy, ly, ta) + droop * (1f - ta);
            float xb = bez(ex, cx, lx, tb);
            float yb = bez(ey, cy, ly, tb) + droop * (1f - tb);
            float tm = (ta + tb) * 0.5f;
            float w = w0 * (1.9f + 2.0f * tm);
            float dx = xb - xa;
            float dy = yb - ya;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 0.5f) {
                continue;
            }
            c.save();
            c.rotate((float) Math.toDegrees(Math.atan2(dy, dx)), (xa + xb) * 0.5f, (ya + yb) * 0.5f);
            rf.set((xa + xb) * 0.5f - len, (ya + yb) * 0.5f - w * 0.5f, (xa + xb) * 0.5f + len, (ya + yb) * 0.5f + w * 0.5f);
            c.drawBitmap(sheathBmp, null, rf, addP);
            c.restore();
        }
        // 2. The core: solid, white along its middle, tapering from the nozzle. Always opaque - a faded
        // core shows its joins as beads; a stream that is stopping gets thinner instead.
        int nc = 13;
        bp.setAlpha(250);
        float lastDx = 1f;
        float lastDy = 0f;
        for (int i = 0; i < nc; i++) {
            float ta = t0 + span * i / nc;
            float tb = t0 + span * (i + 1) / nc;
            float xa = bez(ex, cx, lx, ta);
            float ya = bez(ey, cy, ly, ta) + droop * (1f - ta);
            float xb = bez(ex, cx, lx, tb);
            float yb = bez(ey, cy, ly, tb) + droop * (1f - tb);
            float tm = (ta + tb) * 0.5f;
            float w = w0 * (1f - 0.5f * tm) * (1f + 0.07f * (float) Math.sin(tm * 29f + now * 31f + seed));
            float dx = xb - xa;
            float dy = yb - ya;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len < 0.5f) {
                continue;
            }
            lastDx = dx / len;
            lastDy = dy / len;
            c.save();
            c.rotate((float) Math.toDegrees(Math.atan2(dy, dx)), (xa + xb) * 0.5f, (ya + yb) * 0.5f);
            float hl = len * 0.5f + w * 0.8f;
            rf.set((xa + xb) * 0.5f - hl, (ya + yb) * 0.5f - w * 0.5f, (xa + xb) * 0.5f + hl, (ya + yb) * 0.5f + w * 0.5f);
            c.drawBitmap(ropeBmp, null, rf, bp);
            c.restore();
        }
        // 3. Where it breaks up: a fan of spray off the end, and spray thrown back off whatever it hits.
        float endX = lx;
        float endY = ly + 0f;
        float ang = (float) Math.toDegrees(Math.atan2(lastDy, lastDx));
        float fl = w0 * (5.5f + 1.5f * (float) Math.sin(now * 13f + seed));
        float fw = w0 * 3.6f;
        bp.setAlpha((int) (200 * fade));
        c.save();
        c.rotate(ang, endX, endY);
        rf.set(endX - fl * 0.55f, endY - fw * 0.5f, endX + fl * 0.45f, endY + fw * 0.5f);
        c.drawBitmap(fanBmp, null, rf, bp);
        c.restore();
        if (hitting) {
            float flick = 0.75f + 0.25f * (float) Math.sin(now * 37f + seed);
            for (int k = 0; k < 2; k++) {
                float a = ang + 180f + (k == 0 ? -38f : 34f) + 8f * (float) Math.sin(now * 11f + k * 2f);
                float l = w0 * (k == 0 ? 6.5f : 4.5f) * flick;
                c.save();
                c.rotate(a, endX, endY);
                rf.set(endX - l * 0.05f, endY - l * 0.36f, endX + l, endY + l * 0.36f);
                bp.setAlpha((int) (190 * fade * flick));
                c.drawBitmap(fanBmp, null, rf, bp);
                c.restore();
            }
            addGlow(c, endX, endY, w0 * 3.2f, (int) (70 * fade), 0xFFCFEAFF);
        }
        bp.setAlpha(255);
    }

    /* ================================================================ drawing: crowd, net, gauge, heli ===== */

    private void drawCrowd(Canvas c, double t, FireBrigadeArt.Building b) {
        float bx = bldScreenX(b);
        float l = bx + b.bw + 120f * u;
        if (l > vw) {
            return;
        }
        boolean cheer = t < cheerUntil && b == bld;
        float bob = cheer ? Math.abs((float) Math.sin(t * 9)) * 7f * u : (float) Math.sin(t * 1.3) * 1.5f * u;
        float bob2 = cheer ? Math.abs((float) Math.sin(t * 9 + 1.2)) * 8f * u : (float) Math.sin(t * 1.1 + 2) * 1.5f * u;
        float feet = groundY + 22f * u;
        bp.setAlpha(255);
        Bitmap back = cheer ? crowdBackCheerBmp : crowdBackBmp;
        Bitmap front = cheer ? crowdFrontCheerBmp : crowdFrontBmp;
        c.drawBitmap(back, l + 10f * u, feet - back.getHeight() - 10f * u - bob2, bp);
        c.drawBitmap(front, l, feet - front.getHeight() - bob, bp);
        c.drawBitmap(barrierBmp, l, feet - barrierBmp.getHeight() + 6f * u, bp);
        if (!cheer && b == bld) {
            // Phones held up, catching the fire.
            for (int k = 0; k < FireBrigadeArt.PHONE_X.length; k++) {
                float on = (float) Math.sin(t * 0.9 + k * 2.4);
                if (on > 0.55f) {
                    float px = l + front.getWidth() * FireBrigadeArt.PHONE_X[k];
                    float py = feet - front.getHeight() + front.getHeight() * FireBrigadeArt.PHONE_Y[k] - bob;
                    addGlow(c, px, py, 14f * u, (int) (300 * (on - 0.55f)), 0xFFE8F0FF);
                }
            }
        }
    }

    private void drawNetCrew(Canvas c, double t) {
        if (state == S_PAN) {
            return;
        }
        FireBrigadeArt.Building b = bld;
        float x = bldScreenX(b) + netX;
        float feet = groundY + 16f * u;
        int fw = netBmp.getWidth() / 2;
        int fh = netBmp.getHeight();
        int f = netRunning && ((int) (t * 8) % 2 == 0) ? 1 : 0;
        src.set(f * fw, 0, f * fw + fw, fh);
        float sq = netSquash * 6f * u;
        rf.set(x - fw / 2f, feet - fh + sq, x + fw / 2f, feet);
        bp.setAlpha(255);
        c.drawBitmap(netBmp, src, rf, bp);
    }

    private void drawGauge(Canvas c, double t) {
        FireBrigadeArt.Building b = bld;
        float gx = bldScreenX(b) + b.bw + 22f * u;
        float bot = groundY;
        float top = groundY - b.bodyH();
        bp.setAlpha(255);
        c.drawBitmap(b.gauge, gx, bot - b.gauge.getHeight() + 2f * u, bp);
        float hgt = b.bodyH();
        // Water climbing the tube with the drive.
        if (fill > 0.005f) {
            float fy = bot - Math.min(1.04f, fill) * hgt;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xE04AA8FF);
            c.drawRect(gx + 7f * u, Math.max(top - 4f * u, fy), gx + 21f * u, bot - 3f * u, p);
            p.setColor(0xFFDDF2FF);
            c.drawRect(gx + 7f * u, Math.max(top - 4f * u, fy) - 1.5f * u, gx + 21f * u, Math.max(top - 4f * u, fy) + 1.5f * u, p);
        }
        // Where the last stroke reached.
        if (lastReach > 0 && state == S_PLAY) {
            float a = (float) Math.max(0.4, 1.0 - (t - lastReachAt) / 6.0);
            float ry = bot - Math.min(1.04f, lastReach) * hgt;
            p.setColor(((int) (255 * a) << 24) | 0xFFFFFF);
            c.drawRect(gx - 4f * u, ry - 2f * u, gx + 30f * u, ry + 2f * u, p);
        }
        // Residents waiting, by floor.
        for (int r = 0; r < RMAX; r++) {
            if (rState[r] != R_WAIT) {
                continue;
            }
            float cy = bot - (rFloor[r] + 0.5f) * b.floorH;
            float ih = Math.min(24f * u, b.floorH * 0.7f);
            resSprite(c, rKind[r], 0, gx - 10f * u, cy + ih / 2f, ih * 0.74f, ih);
        }
        // The worst fire: red if it is above what the last stroke reached.
        int top0 = topFireWindow();
        if (top0 >= 0 && state == S_PLAY) {
            int f = top0 / b.cols;
            float cy = bot - (f + 0.5f) * b.floorH;
            boolean above = lastReach > 0 && (f + 0.5f) / b.floors > lastReach + 0.001f;
            float pulse = above ? 1f + 0.18f * (float) Math.abs(Math.sin(t * 6)) : 1f;
            float fhh = Math.min(34f * u, b.floorH * 0.9f) * pulse;
            flame(c, (int) (t * 12), gx + 72f * u, cy + fhh * 0.45f, fhh * 0.5f, fhh, 255);
            if (above) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3f * u);
                p.setColor(0xFFFF5A4A);
                c.drawCircle(gx + 44f * u, cy, Math.min(16f * u, b.floorH * 0.46f) * pulse, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    private void drawHeli(Canvas c, double t) {
        if (hState == H_OFF) {
            return;
        }
        float w = FireBrigadeArt.HELI_W * u;
        float lx = hX + FireBrigadeArt.HELI_LIGHT_X * u;
        float ly = hY + FireBrigadeArt.HELI_LIGHT_Y * u;
        // The searchlight: swept over the building on a pass, pointed down at the roof on a rescue.
        float ang;
        if (hState == H_HOVER || hState == H_RESCUE) {
            ang = 96f;
        } else {
            float tx = bldScreenX(bld) + bld.bw * (0.5f + 0.35f * (float) Math.sin(t * 0.6));
            float ty = groundY - bld.bodyH() * (0.5f + 0.3f * (float) Math.sin(t * 0.43));
            ang = (float) Math.toDegrees(Math.atan2(ty - ly, tx - lx));
        }
        c.save();
        c.rotate(ang, lx, ly);
        int ch = coneBmp.getHeight();
        addP.setColor(0x58FFF2D0);
        rf.set(lx, ly - ch / 2f, lx + coneBmp.getWidth(), ly + ch / 2f);
        c.drawBitmap(coneBmp, null, rf, addP);
        c.restore();
        // Nose down into the direction of travel (it faces left).
        float tilt = Math.max(-10f, Math.min(10f, hVx / u * 0.03f));
        c.save();
        c.rotate(tilt, hX + w / 2f, hY + 40f * u);
        bp.setAlpha(255);
        c.drawBitmap(heliBmp, hX, hY, bp);
        // Rotor: a blurred disc and one blade catching the light.
        float hubX = hX + FireBrigadeArt.HELI_HUB_X * u;
        float hubY = hY + FireBrigadeArt.HELI_HUB_Y * u;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x40C8D0DC);
        rf.set(hubX - 112f * u, hubY - 5f * u, hubX + 112f * u, hubY + 3f * u);
        c.drawOval(rf, p);
        float bl = 112f * u * (float) Math.cos(t * 41.0);
        p.setColor(0xC0303640);
        c.drawRect(hubX - Math.abs(bl), hubY - 2f * u, hubX + Math.abs(bl), hubY + 1f * u, p);
        float trx = hX + FireBrigadeArt.HELI_TAIL_X * u;
        float tryy = hY + FireBrigadeArt.HELI_TAIL_Y * u;
        p.setColor(0x50C8D0DC);
        c.drawCircle(trx, tryy, 13f * u, p);
        c.restore();
        boolean blink = (int) (t * 2.2) % 2 == 0;
        if (blink) {
            addGlow(c, hX + 200f * u, hY + 12f * u, 16f * u, 255, 0xFFFF3020);
        } else {
            addGlow(c, hX + 20f * u, hY + 60f * u, 14f * u, 255, 0xFF30FF60);
        }
        addGlow(c, lx, ly, 22f * u, 220, 0xFFFFF2D0);
    }

    /* ================================================================ particles ===== */

    private void stepParticles(float dt) {
        FireBrigadeArt.Building b = bld;
        float bx = bldScreenX(b) + camXf();
        float by = groundY - b.fh;
        double now = sessionSeconds;
        // A billowing column out of the top of each fire mass, growing as it climbs, and its sparks. A
        // wider mass smokes harder, not once per window; more fires mean thinner, smaller columns (the
        // plume over the roof carries the smoke then). Column width follows the bay, not the glass, so a
        // glass tower's wide panes do not make its columns half the screen.
        float colW = Math.min(b.ww, b.pitch * 0.62f);
        float rate = LOD_SMOKE_RATE[lod];
        float size = LOD_COLUMN_SIZE[lod];
        float sparks = LOD_EMBERS[lod];
        for (int k = 0; k < runs; k++) {
            int i0 = runF[k] * b.cols + runC0[k];
            int nw = runLen[k];
            float x0 = bx + b.wx[i0];
            float span = b.wx[i0 + nw - 1] + b.ww - b.wx[i0];
            float y = by + b.wy[i0];
            float hk = Math.min(1f, runHeat[k]);
            smokeAcc[i0] += dt * (0.55f + 0.95f * hk) * (0.65f + 0.35f * nw) * rate;
            if (smokeAcc[i0] >= 1f) {
                smokeAcc[i0] -= 1f;
                spawnSmoke(x0 + span * (0.2f + 0.6f * rnd.nextFloat()), y + b.wh * 0.1f,
                        (rnd.nextFloat() - 0.6f) * 16f * u, -(50f + rnd.nextFloat() * 40f) * u,
                        5.0f + rnd.nextFloat() * 2.0f, colW * 0.85f,
                        (colW * 2.7f + 120f * u) * size * (nw > 1 ? 1.15f : 1f), 0.46f + 0.24f * hk, K_COLUMN);
            }
            emberAcc[i0] += dt * (3f + 5f * hk) * (0.6f + 0.4f * nw) * sparks;
            if (emberAcc[i0] >= 1f) {
                emberAcc[i0] -= 1f;
                boolean big = rnd.nextInt(10) == 0;
                spawnEmber(x0 + span * rnd.nextFloat(), y + rnd.nextFloat() * b.wh * 0.3f,
                        (rnd.nextFloat() - 0.45f) * 50f * u, -(70f + rnd.nextFloat() * 130f) * u,
                        big ? 2.8f + rnd.nextFloat() * 1.4f : 1.2f + rnd.nextFloat() * 1.5f,
                        big ? (3.8f + rnd.nextFloat() * 2.2f) * u : (1.6f + rnd.nextFloat() * 1.8f) * u);
            }
        }
        // Steam, then thin smoke, from the freshly doused windows.
        for (int i = 0; i < b.floors * b.cols; i++) {
            float x = bx + b.wx[i] + b.ww * 0.5f;
            float y = by + b.wy[i];
            if (heat[i] > 0) {
                continue;
            }
            if (now - outAt[i] < 9.0) {
                float since = (float) (now - outAt[i]);
                if (since < 1.8f) {
                    // Doused: a white puff of steam first...
                    smokeAcc[i] += dt * 4f * (1f - since / 1.8f);
                    if (smokeAcc[i] >= 1f) {
                        smokeAcc[i] -= 1f;
                        spawnSteam(x + (rnd.nextFloat() - 0.5f) * b.ww * 0.5f, y + b.wh * 0.3f,
                                (rnd.nextFloat() - 0.6f) * 14f * u, -(40f + rnd.nextFloat() * 24f) * u,
                                1.8f + rnd.nextFloat() * 0.6f, colW * 0.6f, colW * 1.9f, 0.5f);
                    }
                } else {
                    // ...then a thin grey smoke that peters out.
                    smokeAcc[i] += dt * 0.9f * (1f - (since - 1.8f) / 7.2f);
                    if (smokeAcc[i] >= 1f) {
                        smokeAcc[i] -= 1f;
                        spawnSmoke(x + (rnd.nextFloat() - 0.5f) * b.ww * 0.4f, y + b.wh * 0.15f,
                                (rnd.nextFloat() - 0.6f) * 10f * u, -(34f + rnd.nextFloat() * 20f) * u,
                                4.0f + rnd.nextFloat() * 1.5f, colW * 0.5f, colW * 1.8f + 40f * u, 0.24f, K_THIN);
                    }
                }
            }
        }
        // The plume: the columns merge over the roof into one big lean of smoke, with embers riding it.
        float roofS = groundY - b.fh + b.roofY - b.parapet;
        if (burnSum > 0f && state != S_PAN) {
            float amt = Math.min(1f, burnSum / 5f);
            float topY = Math.min(fireCy - b.floorH, roofS + 10f * u);
            plumeAcc += dt * (0.8f + 1.8f * amt);
            if (plumeAcc >= 1f) {
                plumeAcc -= 1f;
                spawnSmoke(fireCx + camXf() + (rnd.nextFloat() - 0.5f) * b.bw * 0.4f, topY - rnd.nextFloat() * 30f * u,
                        -(14f + rnd.nextFloat() * 22f) * u, -(60f + rnd.nextFloat() * 40f) * u,
                        6.5f + rnd.nextFloat() * 2.0f, 110f * u, (300f + 140f * amt) * u, 0.45f + 0.2f * amt, K_PLUME);
            }
            plumeEmberAcc += dt * (3f + 7f * amt);
            while (plumeEmberAcc >= 1f) {
                plumeEmberAcc -= 1f;
                boolean big = rnd.nextInt(7) == 0;
                spawnEmber(fireCx + camXf() + (rnd.nextFloat() - 0.5f) * b.bw * 0.35f, topY,
                        -(10f + rnd.nextFloat() * 40f) * u, -(120f + rnd.nextFloat() * 130f) * u,
                        big ? 3.2f + rnd.nextFloat() * 1.6f : 2.2f + rnd.nextFloat() * 1.6f,
                        big ? (4f + rnd.nextFloat() * 2.4f) * u : (1.5f + rnd.nextFloat() * 1.6f) * u);
            }
        }
        for (int i = 0; i < EMAX; i++) {
            if (eT[i] <= 0) {
                continue;
            }
            eT[i] -= dt;
            eVx[i] += ((float) Math.sin(now * 3.0 + i) * 40f + (eY[i] < roofS ? WIND * 0.7f : 0f)) * u * dt;
            eX[i] += eVx[i] * dt;
            eY[i] += eVy[i] * dt;
            eVy[i] *= 1f - 0.4f * dt;
        }
        for (int i = 0; i < DMAX; i++) {
            if (dT[i] <= 0) {
                continue;
            }
            dT[i] -= dt;
            dVy[i] += 1300f * u * dt;
            dX[i] += dVx[i] * dt;
            dY[i] += dVy[i] * dt;
            if (dY[i] > vh + 20f * u) {
                dT[i] = 0;
            }
        }
        for (int i = 0; i < SMAX; i++) {
            if (sT[i] <= 0) {
                continue;
            }
            sT[i] -= dt;
            sX[i] += sVx[i] * dt;
            sY[i] += sVy[i] * dt;
            // Buoyant, and leaning with the wind - hard once it clears the roof.
            sVx[i] = Math.max(-150f * u, sVx[i] + WIND * (sY[i] < roofS ? 1f : 0.3f) * u * dt);
            sVy[i] = Math.max(-140f * u, sVy[i] - 9f * u * dt);
        }
        for (int i = 0; i < TMAX; i++) {
            if (tT[i] <= 0) {
                continue;
            }
            tT[i] -= dt;
            tX[i] += tVx[i] * dt;
            tY[i] += tVy[i] * dt;
            tVx[i] *= 1f - 1.2f * dt;
            tVy[i] *= 1f - 0.8f * dt;
        }
        for (int i = 0; i < FMAX; i++) {
            if (fT[i] > 0) {
                fT[i] -= dt;
            }
        }
    }

    private void spawnEmber(float x, float y, float vx, float vy, float life, float size) {
        int i = eNext;
        eNext = (eNext + 1) % EMAX;
        eX[i] = x;
        eY[i] = y;
        eVx[i] = vx;
        eVy[i] = vy;
        eT[i] = life;
        eL[i] = life;
        eS[i] = size;
    }

    private void spawnDrop(float x, float y, float vx, float vy, float life, float size) {
        int i = dNext;
        dNext = (dNext + 1) % DMAX;
        dX[i] = x;
        dY[i] = y;
        dVx[i] = vx;
        dVy[i] = vy;
        dT[i] = life;
        dL[i] = life;
        dS[i] = size;
    }

    /**
     * Smoke takes a free slot or none: overwriting a live billow would make it pop. The plume has its own
     * 16 slots so a dozen burning windows cannot crowd it out.
     */
    private void spawnSmoke(float x, float y, float vx, float vy, float life, float s0, float s1, float a, int kind) {
        int from = kind == K_PLUME ? 0 : PLUME_SLOTS;
        int to = kind == K_PLUME ? PLUME_SLOTS : kind == K_COLUMN ? PLUME_SLOTS + LOD_COLUMN_SLOTS[lod] : SMAX;
        for (int i = from; i < to; i++) {
            if (sT[i] <= 0) {
                sK[i] = kind;
                sX[i] = x;
                sY[i] = y;
                sVx[i] = vx;
                sVy[i] = vy;
                sT[i] = life;
                sL[i] = life;
                sS0[i] = s0;
                sS1[i] = s1;
                sA[i] = a;
                return;
            }
        }
    }

    private void spawnSteam(float x, float y, float vx, float vy, float life, float s0, float s1, float a) {
        for (int i = 0; i < TMAX; i++) {
            if (tT[i] <= 0) {
                tX[i] = x;
                tY[i] = y;
                tVx[i] = vx;
                tVy[i] = vy;
                tT[i] = life;
                tL[i] = life;
                tS0[i] = s0;
                tS1[i] = s1;
                tA[i] = a;
                return;
            }
        }
    }

    /** Screen-space flash of light (added). */
    private void flash(float x, float y, float r, float len, int colour) {
        int i = fNext;
        fNext = (fNext + 1) % FMAX;
        fX[i] = x;
        fY[i] = y;
        fR[i] = r;
        fT[i] = len;
        fL[i] = len;
        fC[i] = colour;
    }

    /** Water thrown off an impact (screen x, y). */
    private void splash(float x, float y, int n, float power, boolean back) {
        float cx = camXf();
        for (int k = 0; k < n; k++) {
            float a = back ? (float) (Math.PI * (0.75f + rnd.nextFloat() * 1.1f)) : (float) (rnd.nextFloat() * Math.PI * 2);
            float sp = (140f + rnd.nextFloat() * 260f) * u * power;
            spawnDrop(x + cx, y, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp - 120f * u * power,
                    0.9f + rnd.nextFloat() * 0.6f, (2f + rnd.nextFloat() * 2.6f) * u);
        }
    }

    /* ================================================================ HUD ===== */

    private float hudL() {
        return 14f * dens;
    }

    private float hudT() {
        return 12f * dens;
    }

    private float hudW() {
        return 520f * dens;
    }

    private float hudH() {
        return 116f * dens;
    }

    private void drawHud(Canvas c) {
        float l = hudL();
        float t = hudT();
        float w = hudW();
        float h = hudH();
        panel(c, l, t, l + w, t + h, 0xF40B1018, 0xFFFF8A3A);
        float pad = 16f * dens;
        float y1 = t + 36f * dens;
        bold(c, callStr, l + pad, y1, 15f, 0xFFFF9A4A, Paint.Align.LEFT);
        textPaint.setTextSize(dens * textDp(15f));
        float cw = textPaint.measureText(callStr);
        bold(c, bld.spec.name, l + pad + cw + 14f * dens, y1, 18f, 0xFFF4F6FA, Paint.Align.LEFT);
        // Structure bar.
        float y2 = t + 64f * dens;
        label(c, "STRUCTURE", l + pad, y2 + 6f * dens, 12f, 0xFF8D9BB0, Paint.Align.LEFT);
        dimPaint.setTextSize(dens * textDp(12f));
        float lw = dimPaint.measureText("STRUCTURE") + 12f * dens;
        float bl = l + pad + lw;
        float br = l + w - pad - 58f * dens;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1E2633);
        rf.set(bl, y2 - 6f * dens, br, y2 + 8f * dens);
        c.drawRoundRect(rf, 4f * dens, 4f * dens, p);
        float k = Math.max(0f, Math.min(1f, integ));
        p.setColor(k > 0.6f ? 0xFF6CF09A : k > 0.3f ? 0xFFFFC94A : 0xFFFF5A4A);
        rf.set(bl, y2 - 6f * dens, bl + (br - bl) * k, y2 + 8f * dens);
        c.drawRoundRect(rf, 4f * dens, 4f * dens, p);
        int n = putInt(chars, 0, Math.round(k * 100));
        n = putString(chars, n, "%");
        drawChars(c, n, l + w - pad, y2 + 7f * dens, 15f, 0xFFE6EDF7, Paint.Align.RIGHT);
        // Fires left, residents saved, streak.
        float y3 = t + 100f * dens;
        float x = l + pad;
        n = putString(chars, 0, "FIRES ");
        n = putInt(chars, n, burnCount);
        x += drawChars(c, n, x, y3, 16f, 0xFFFF9A4A, Paint.Align.LEFT) + 26f * dens;
        n = putString(chars, 0, "SAVED ");
        n = putInt(chars, n, savedVisit);
        x += drawChars(c, n, x, y3, 16f, 0xFF6CF09A, Paint.Align.LEFT) + 26f * dens;
        if (streak >= 2) {
            n = putString(chars, 0, "STREAK x");
            n = putInt(chars, n, streak);
            drawChars(c, n, x, y3, 16f, 0xFFFFD27A, Paint.Align.LEFT);
        } else if (buildingsVisit > 0) {
            n = putString(chars, 0, "BUILDINGS ");
            n = putInt(chars, n, buildingsVisit);
            drawChars(c, n, x, y3, 16f, 0xFF8D9BB0, Paint.Align.LEFT);
        }
    }

    private void stepBanner() {
        double now = sessionSeconds;
        if (bannerKind == B_INTRO && now - bannerAt < 8.0) {
            return;
        }
        if (bannerKind == B_CALL && now - bannerAt < 4.5) {
            return;
        }
        int kind = B_NONE;
        int floor = -1;
        if (state == S_PLAY && lastReach > 0) {
            FireBrigadeArt.Building b = bld;
            float reach = lastReach;
            // A resident above the reach comes first; otherwise the highest fire above it.
            for (int r = 0; r < RMAX; r++) {
                if (rState[r] == R_WAIT && (rFloor[r] + 0.5f) / b.floors > reach && rFloor[r] > floor) {
                    floor = rFloor[r];
                    kind = B_RES;
                }
            }
            if (kind == B_NONE) {
                int tw = topFireWindow();
                if (tw >= 0 && (tw / b.cols + 0.5f) / b.floors > reach + 0.001f) {
                    kind = B_FIRE;
                    floor = tw / b.cols;
                }
            }
        }
        if (kind != B_NONE) {
            if (kind != bannerKind || floor != bannerFloor) {
                bannerKind = kind;
                bannerFloor = floor;
                bannerAt = now;
                bannerText = kind == B_RES ? pullRes[floor] : pullFire[floor];
            }
            bannerSeenAt = now;
        } else if (bannerKind != B_NONE && now - bannerSeenAt > 1.5) {
            bannerKind = B_NONE;
        }
    }

    private float bannerH() {
        return 54f * dens;
    }

    private void drawBanner(Canvas c) {
        if (bannerKind == B_NONE || bannerText == null) {
            return;
        }
        double age = sessionSeconds - bannerAt;
        float pop = age < 0.25 ? 0.7f + 0.3f * (float) (age / 0.25) + 0.1f * (float) Math.sin(age / 0.25 * Math.PI) : 1f;
        float l = hudL();
        float t = hudT() + hudH() + 10f * dens;
        float size = 19f;
        textPaint.setTextSize(dens * textDp(size));
        float tw = textPaint.measureText(bannerText);
        float w = tw + 40f * dens;
        float h = bannerH();
        boolean urgent = bannerKind == B_FIRE || bannerKind == B_RES;
        c.save();
        c.scale(pop, pop, l, t);
        panel(c, l, t, l + w, t + h, 0xF6120C0C, urgent ? 0xFFFF5A4A : 0xFF35D0BA);
        bold(c, bannerText, l + 20f * dens, t + h * 0.5f + dens * textDp(size) * 0.36f, size,
                urgent ? 0xFFFFD0C0 : 0xFFE6EDF7, Paint.Align.LEFT);
        c.restore();
    }

    private void drawStamp(Canvas c) {
        if (state != S_SAVED && state != S_LOST) {
            return;
        }
        float age = (float) (sessionSeconds - stateAt);
        float s;
        if (age < 0.22f) {
            float k = age / 0.22f;
            s = 1.9f - 0.9f * k + 0.12f * (float) Math.sin(k * Math.PI);
        } else {
            s = 1f;
        }
        s = Math.round(s * 16f) / 16f;
        if (s <= 0.02f) {
            return;
        }
        boolean ok = state == S_SAVED;
        String word = ok ? "SAVED!" : "LOST";
        String sub = ok ? bld.spec.name : "EVERYONE GOT OUT";
        int col = ok ? 0xFF6CF09A : 0xFFFF6A5A;
        float cx = bldScreenX(bld) + bld.bw / 2f;
        float cy = groundY - bld.bodyH() * 0.55f;
        textPaint.setTextSize(dens * textDp(56f));
        float tw = textPaint.measureText(word);
        textPaint.setTextSize(dens * textDp(18f));
        tw = Math.max(tw, textPaint.measureText(sub));
        float w = tw + 70f * dens;
        float h = 136f * dens;
        c.save();
        c.rotate(-7f, cx, cy);
        c.scale(s, s, cx, cy);
        panel(c, cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, 0xFA0E1410, col);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3f * dens);
        p.setColor(col);
        rf.set(cx - w / 2f + 8f * dens, cy - h / 2f + 8f * dens, cx + w / 2f - 8f * dens, cy + h / 2f - 8f * dens);
        c.drawRoundRect(rf, 8f * dens, 8f * dens, p);
        p.setStyle(Paint.Style.FILL);
        bold(c, word, cx, cy + 12f * dens, 56f, col, Paint.Align.CENTER);
        bold(c, sub, cx, cy + 46f * dens, 18f, 0xFFE6EDF7, Paint.Align.CENTER);
        c.restore();
    }

    private void drawNextCard(Canvas c) {
        if (state != S_PAN) {
            return;
        }
        float age = (float) (sessionSeconds - stateAt);
        float s = age < 0.25f ? 0.7f + 0.3f * age / 0.25f + 0.1f * (float) Math.sin(age / 0.25f * Math.PI) : 1f;
        if (age > T_PAN - 0.25f) {
            s = Math.max(0f, (T_PAN - age) / 0.25f);
        }
        s = Math.round(s * 16f) / 16f;
        if (s <= 0.02f) {
            return;
        }
        float cx = vw * 0.5f;
        float cy = vh * 0.30f;
        textPaint.setTextSize(dens * textDp(36f));
        float tw = textPaint.measureText(bld.spec.name);
        textPaint.setTextSize(dens * textDp(16f));
        tw = Math.max(tw, textPaint.measureText(nextFloorsNow()));
        float w = tw + 70f * dens;
        float h = 140f * dens;
        c.save();
        c.scale(s, s, cx, cy);
        panel(c, cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, 0xF60B1018, 0xFFFF8A3A);
        bold(c, "NEXT CALL", cx, cy - 32f * dens, 15f, 0xFFFF9A4A, Paint.Align.CENTER);
        bold(c, bld.spec.name, cx, cy + 14f * dens, 36f, 0xFFF4F6FA, Paint.Align.CENTER);
        bold(c, nextFloorsNow(), cx, cy + 48f * dens, 16f, 0xFFC8D4E6, Paint.Align.CENTER);
        c.restore();
    }

    /** The current building's floors line, built in initBuilding (no allocation now). */
    private String nextFloorsNow() {
        return currentFloors;
    }

    /* ================================================================ callouts ===== */

    private void fly(String text, float x, float y, float sizeDp, int colour) {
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
        flyC[slot] = colour;
        flyZ[slot] = sizeDp;
        flyT[slot] = FLY_LIFE;
        float ts = dens * textDp(sizeDp);
        textPaint.setTextSize(ts);
        float tw = textPaint.measureText(text);
        float edge = ts * 0.11f + 5f * dens;
        flyHW[slot] = tw / 2f + edge;
        flyUp[slot] = ts * 0.76f + edge;
        flyDn[slot] = ts * 0.12f + edge;
        place(slot, x, y);
    }

    /** Moves callout {@code i} to the nearest spot to (rx, ry) clear of the live callouts and the panels. */
    private void place(int i, float rx, float ry) {
        float hw = flyHW[i];
        float up = flyUp[i];
        float dn = flyDn[i];
        float rise = dens * FLY_RISE * FLY_LIFE;
        float minX = hw + 8f * dens;
        float maxX = Math.max(minX, vw - 90f * dens - hw);
        float minY = 8f * dens + up + rise;
        float maxY = Math.max(minY, vh - 8f * dens - dn);
        rx = Math.max(minX, Math.min(maxX, rx));
        ry = Math.max(minY, Math.min(maxY, ry));
        buildZones();
        float bestX = rx;
        float bestY = ry;
        float bestD = Float.MAX_VALUE;
        for (int k = 0; k < 3; k++) {
            float cx = k == 0 ? rx : k == 1 ? rx - 2 * hw - 16f * dens : rx + 2 * hw + 16f * dens;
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
            if (bestD < 90f * dens) {
                break;
            }
        }
        if (bestD == Float.MAX_VALUE) {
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

    private float settle(int self, float cx, float cy, int dir, float hw, float up, float dn, float rise,
                         float minY, float maxY) {
        float gap = 4f * dens;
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

    private void buildZones() {
        zoneN = 0;
        addZone(0, 0, hudL() + hudW() + 10f * dens, hudT() + hudH() + 8f * dens);
        if (bannerKind != B_NONE && bannerText != null) {
            textPaint.setTextSize(dens * textDp(19f));
            float w = textPaint.measureText(bannerText) + 40f * dens;
            float t = hudT() + hudH() + 10f * dens;
            addZone(0, t - 4f * dens, hudL() + w + 10f * dens, t + bannerH() + 8f * dens);
        }
        if (bld != null && state == S_PLAY) {
            float gx = bldScreenX(bld) + bld.bw + 22f * u;
            addZone(gx - 24f * u, groundY - bld.bodyH() - 6f * u, gx + 92f * u, groundY);
        }
        if (bld != null && (state == S_SAVED || state == S_LOST)) {
            float cx = bldScreenX(bld) + bld.bw / 2f;
            float cy = groundY - bld.bodyH() * 0.55f;
            addZone(cx - 260f * dens, cy - 100f * dens, cx + 260f * dens, cy + 100f * dens);
        }
    }

    private void drawFlying(Canvas c, float dt) {
        float rise = dens * FLY_RISE * dt;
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
            // Pops in at 1.25x, settles, and shrinks away at the end - always opaque, never faded
            // (half-faded outlined text turns to mud over fire). Stepped, so the glyph cache sees a
            // few sizes rather than a new one every frame.
            float s = k > 0.86f ? 1f + (k - 0.86f) * 1.8f : k < 0.14f ? k / 0.14f : 1f;
            s = Math.round(s * 16f) / 16f;
            if (s <= 0.05f) {
                continue;
            }
            outlined(c, flyS[i], flyX[i], flyY[i], dens * textDp(flyZ[i]) * s, flyC[i], 255);
            any = true;
        }
        if (any) {
            textPaint.setStyle(Paint.Style.FILL);
            textPaint.setStrokeWidth(0f);
        }
    }

    /** Bright text on a thick near-black outline: reads over fire, smoke and night sky alike. */
    private void outlined(Canvas c, String s, float x, float y, float ts, int colour, int a) {
        textPaint.setTextSize(ts);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setStyle(Paint.Style.STROKE);
        textPaint.setStrokeJoin(Paint.Join.ROUND);
        textPaint.setStrokeWidth(Math.max(4f * dens, ts * 0.2f));
        textPaint.setColor(((a * 235 / 255) << 24) | 0x04060B);
        c.drawText(s, x, y, textPaint);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setStrokeWidth(0f);
        textPaint.setColor((a << 24) | (colour & 0x00FFFFFF));
        c.drawText(s, x, y, textPaint);
    }

    private void panel(Canvas c, float l, float t, float r, float b, int fill, int edge) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        rf.set(l, t, r, b);
        c.drawRoundRect(rf, 12f * dens, 12f * dens, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * dens);
        p.setColor(edge);
        c.drawRoundRect(rf, 12f * dens, 12f * dens, p);
        p.setStyle(Paint.Style.FILL);
    }

    /* ================================================================ char buffers ===== */

    private float drawChars(Canvas c, int n, float x, float y, float sizeDp, int colour, Paint.Align align) {
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setColor(colour);
        textPaint.setTextSize(dens * textDp(sizeDp));
        textPaint.setTextAlign(align);
        c.drawText(chars, 0, n, x, y, textPaint);
        return textPaint.measureText(chars, 0, n);
    }

    private static int putString(char[] b, int n, String s) {
        for (int i = 0; i < s.length() && n < b.length; i++) {
            b[n++] = s.charAt(i);
        }
        return n;
    }

    private static int putInt(char[] b, int n, int v) {
        if (v < 0) {
            if (n < b.length) {
                b[n++] = '-';
            }
            v = -v;
        }
        int start = n;
        do {
            if (n >= b.length) {
                break;
            }
            b[n++] = (char) ('0' + v % 10);
            v /= 10;
        } while (v > 0);
        for (int i = start, j = n - 1; i < j; i++, j--) {
            char tmp = b[i];
            b[i] = b[j];
            b[j] = tmp;
        }
        return n;
    }
}
