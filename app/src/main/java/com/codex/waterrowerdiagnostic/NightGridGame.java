package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;

/**
 * NIGHT GRID: a valley town after dark, lit by your power.
 *
 * <p>A water wheel at the river turns with the boat and feeds the grid. Stay above the town's demand
 * and street by street the lights come on, nearest the wheel first; fall below it and the town goes
 * dark from the edges in. Demand is set from the rower's typical power and swells in the evening
 * peak, so holding a steady effort is what keeps the lights on - stopping has a visible cost.
 *
 * <p>The town grows across sessions, like Skyline: one new house for every 20 kJ ever rowed here,
 * then second storeys once every plot is built, and four landmarks (church, water tower, town hall,
 * lighthouse) at lifetime milestones. Saved in {@link #onStop()}.
 *
 * <p>Events run on the rowing clock, so resting does not skip them: a STORM, in which every surge
 * (a stroke clearly harder than your recent ones) is a lightning strike on the mast that charges
 * the battery bank; a PEAK DEMAND hour, in which the whole valley switches on at once and the
 * demand line swells by half for half a minute; then a BLACKOUT, in which you must hold power
 * above the line or the reserve drains and the grid goes down.
 *
 * <p>3.23.0 added the five the rower asked for:
 * <ul>
 *   <li><b>Neighbouring towns.</b> Three hamlets on the far ridge - Riverside, Pine Hollow, East
 *       Harbour - unlock at lifetime energy milestones and are wired in by <i>spending</i> half the
 *       battery on their CONNECT chip. Each adds fourteen homes to light and 18% to demand for
 *       ever, and its spur line carries current up from the valley.
 *   <li><b>Contracts.</b> A standing order to deliver a set number of kilojoules inside a
 *       three-and-a-half-minute window of the rowing clock, sized from the rower's own typical
 *       power. Deliver it for a charge and a festival; let it lapse and the next one is easier.
 *   <li><b>Peak demand.</b> A mid-cycle swell to 1.45x demand. Cover it for 55% of the window and
 *       the battery gains a quarter; fall short and the towns brown out, visibly, while you watch.
 *   <li><b>A battery bank you spend.</b> It persists across sessions ({@code grid.battery}) and is
 *       no longer spent for you: the DISCHARGE switch under the bank dumps it into the grid at
 *       120% of typical power for eight seconds - enough to carry a blackout or a peak - and it is
 *       also the currency that connects a new town. Surplus supply trickles back in.
 *   <li><b>A festival of lights</b> at every milestone: bunting strung over the rooftops, a lantern
 *       parade along the valley road, fireworks, and every window full of people waving.
 * </ul>
 *
 * <p>Decorations follow the real season (tap the season chip, top right, to preview the others).
 */
final class NightGridGame extends GameView {

    private static final int MAX_HOUSES = 140;
    private static final double JOULES_PER_HOUSE = 20000;
    private static final int START_HOUSES = 24;

    /** Neighbouring towns on the far ridge: unlocked by lifetime energy, connected by battery. */
    private static final String[] NEIGHBOUR = {"RIVERSIDE", "PINE HOLLOW", "EAST HARBOUR"};
    private static final double[] NEIGHBOUR_J = {150e3, 450e3, 1000e3};
    private static final float[] NEIGHBOUR_X = {0.30f, 0.56f, 0.82f};
    private static final int NEIGH_HOUSES = 14;
    /** Share of the battery a new town costs to wire in. */
    private static final float CONNECT_COST = 0.5f;
    /** Each connected town adds this share of the home town's demand, for ever. */
    private static final float TOWN_DEMAND = 0.18f;

    /** Seconds of the rowing clock a contract allows, and the share of typical power it asks for. */
    private static final double CONTRACT_SECONDS = 210;
    private static final double CONTRACT_SHARE = 0.7;
    /** How far demand swells at the top of the peak hour. */
    private static final float PEAK_SWELL = 1.45f;
    /** Share of the peak window you must cover to bank the reward. */
    private static final double PEAK_COVER = 0.55;
    /** Seconds a discharge lasts, and what it adds as a multiple of typical power. */
    private static final float DISCHARGE_SECONDS = 8f;
    private static final double DISCHARGE_GAIN = 1.2;
    /** Share of the bank a full discharge spends. Its own constant: it is not the connect price. */
    private static final float DISCHARGE_DRAIN = 0.5f;

    /** Landmarks, built at lifetime energy milestones and lit once enough of the town is lit. */
    private static final String[] LANDMARK = {"CHURCH", "WATER TOWER", "TOWN HALL", "LIGHTHOUSE"};
    private static final double[] LANDMARK_J = {300e3, 800e3, 1500e3, 2500e3};
    private static final float[] LANDMARK_LIT = {0.25f, 0.45f, 0.65f, 0.15f};

    /* Event cycle, in seconds of the rowing clock. */
    private static final double CYCLE = 170;
    private static final double STORM_START = 40;
    private static final double STORM_END = 68;
    private static final double PEAK_START = 80;
    private static final double PEAK_END = 106;
    private static final double WARN_START = 125;
    private static final double BLACKOUT_START = 128;
    private static final double BLACKOUT_END = 143;
    private static final int CALM = 0;
    private static final int STORM = 1;
    private static final int WARNING = 2;
    private static final int BLACKOUT = 3;
    private static final int PEAK = 4;

    private static final int WINTER = 0;
    private static final int SPRING = 1;
    private static final int SUMMER = 2;
    private static final int AUTUMN = 3;
    private static final String[] SEASON = {"WINTER", "SPRING", "SUMMER", "AUTUMN"};

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float[] houseX = new float[MAX_HOUSES];
    private final float[] houseY = new float[MAX_HOUSES];
    private final float[] houseS = new float[MAX_HOUSES];
    private final int[] order = new int[MAX_HOUSES];
    /** rank[i]: where house i comes in the lighting order. Built once. */
    private final int[] rank = new int[MAX_HOUSES];
    private final boolean[] on = new boolean[MAX_HOUSES];
    /** Session time a house was built this session, for its rise-out-of-the-ground; -1 otherwise. */
    private final float[] bornAt = new float[MAX_HOUSES];
    private final Fx.Particles fx = new Fx.Particles();
    private final float[] bolt = new float[24];
    private final java.util.Random rnd = new java.util.Random();
    private final RectF seasonHit = new RectF();

    /* Neighbouring towns: a cluster of small houses per town, laid out once on the far ridge. */
    private final float[] nhDX = new float[NEIGHBOUR.length * NEIGH_HOUSES];
    private final float[] nhDY = new float[NEIGHBOUR.length * NEIGH_HOUSES];
    private final float[] nhS = new float[NEIGHBOUR.length * NEIGH_HOUSES];
    private final RectF[] connectHit = new RectF[NEIGHBOUR.length];
    private final RectF dischargeHit = new RectF();

    private LinearGradient sky;
    private float skyH;

    /* 3.25.0 graphics pass: cached gradients and geometry, rebuilt only when the view size changes. */
    private static final float GLOW_R = 100f;
    private static final int PULSES = 12;
    private static final int REFL_BINS = 40;
    private static final float JOIN_FLASH = 2.5f;
    /** Pylons along the valley line, as a share of the width. The first is the old corner. */
    private static final float[] PYLON_X = {0.26f, 0.40f, 0.545f, 0.685f, 0.815f, 0.955f};
    /* House palettes: three wall finishes and three roofs, front face and the receding side. */
    private static final int[] WALL_LIT = {0xFF3A3F52, 0xFF4A3F3C, 0xFF46506A};
    private static final int[] WALL_DARK = {0xFF2A3346, 0xFF2D2B38, 0xFF283247};
    private static final int[] SIDE_LIT = {0xFF262A38, 0xFF322A28, 0xFF2E3548};
    private static final int[] SIDE_DARK = {0xFF1C2232, 0xFF1F1D27, 0xFF1B2232};
    private static final int[] ROOF_LIT = {0xFF5A3A36, 0xFF34405A, 0xFF4A3424};
    private static final int[] ROOF_DARK = {0xFF3A2E33, 0xFF262E40, 0xFF2E2628};
    private static final int[] ROOFSIDE_LIT = {0xFF452C2A, 0xFF283146, 0xFF38281C};
    private static final int[] ROOFSIDE_DARK = {0xFF2C2328, 0xFF1D2331, 0xFF231D1F};
    private static final int[] WINDOW_LIT = {0xFFFFE08A, 0xFFFFD070, 0xFFFFEBB0, 0xFFFFC862};

    /** Own paint for the cached soft glows, so a shader never rides along on {@code paint}. */
    private final Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RadialGradient warmG;
    private RadialGradient hotG;
    private RadialGradient coolG;
    private RadialGradient redG;
    private LinearGradient farG;
    private LinearGradient hillG;
    private LinearGradient waterG;
    private LinearGradient panelG;
    private float sceneW = -1f;
    private float sceneH = -1f;
    private final Path pylonPath = new Path();
    private final Path wirePath = new Path();
    private final Path earthPath = new Path();
    private final Path treePath = new Path();
    private final Path reedPath = new Path();
    private final RectF arcR = new RectF();
    /** The power route: generator insulator, then each pylon, then off the right edge. */
    private final float[] rX = new float[PYLON_X.length + 2];
    private final float[] rY = new float[PYLON_X.length + 2];
    private final float[] rSag = new float[PYLON_X.length + 2];
    private final float[] rCum = new float[PYLON_X.length + 3];
    private int rN;
    private float ptX;
    private float ptY;
    private float genX0;
    private float genX1;
    private float genWallTop;
    private float genPeakY;
    private float genGround;
    private float insX;
    private float insY;
    private final float[] reflBin = new float[REFL_BINS];
    /** Per-house variety, from a hash of the index: width, roof pitch and a palette/feature word. */
    private final float[] houseWide = new float[MAX_HOUSES];
    private final float[] housePitch = new float[MAX_HOUSES];
    private final int[] houseVar = new int[MAX_HOUSES];
    /** A town's moment of joining the grid: a flare that fades over JOIN_FLASH seconds. */
    private final float[] joinFlash = new float[3];

    private double lifetimeJoules;
    private double lastWork = -1;
    private int houses;
    private int storeys;
    private float lit;          // houses lit, eased
    private float supply;
    private double litSeconds;
    private double runSeconds;
    private float wheel;
    private float flow;
    private float turbine;

    // Events.
    private double eventClock;
    private int phase = CALM;
    private float stormAmt;
    private float reserve = 1f;
    private float battery;
    private boolean blackoutFailed;
    private float darkTimer;
    private float cheer;
    private float fireworks;
    private float fireworkNext;
    private int heldTotal;
    private int heldSession;
    private int lostSession;
    private float boltLife;
    private float flash;
    private double ambientNext;
    private boolean boltCharges;
    private int lastStrokeIndex = -1;
    private double basePower;
    private double baseRate;
    private int baseCount;
    private int strikes;

    // Neighbouring towns, contracts, the peak hour and the battery you spend.
    private int townsConnected;
    private float townFlow;
    private int contractTier;
    private int contractsDone;
    private boolean contractActive;
    private double contractTarget;
    private double contractDone;
    private double contractLeft;
    private float peakFactor = 1f;
    private double peakHeld;
    private int peaksCovered;
    private float dischargeLeft;
    private float boostW;
    private float gridSupply;
    private float festival;
    private int festivals;

    private String banner;
    private int bannerColor;
    private float bannerTime;

    /* ---- 3.27.0 motion pass: everything below is visual state, never read by the game rules. ---- */
    /** Surges of current launched from the generator at every catch, racing down the line. */
    private static final int MAX_PACKETS = 6;
    private final float[] pkU = new float[MAX_PACKETS];      // distance along the route, px
    private final float[] pkStr = new float[MAX_PACKETS];    // strength; 0 = free slot
    private final float[] pkX = new float[MAX_PACKETS];      // head x this frame, for the town
    private final boolean[] pkShort = new boolean[MAX_PACKETS];
    private final boolean[] pkBank = new boolean[MAX_PACKETS];
    private float pkSpeed;
    private float pkDecay;
    private float lineY0;
    private float lastStrokePhase;
    /** Whether the stroke phase was rising last frame, and when the last catch fired. */
    private boolean phaseRising;
    private double lastCatchAt = -10;
    /** 1 at the catch, falling over ~0.4 s: the generator's flare. */
    private float genKick;
    /** The grid's visible voltage: ~1 when supply meets demand, sagging through the recovery when short. */
    private float volt;
    /** Brownout: the chance a lit window drops out this instant. */
    private float brownP;
    /** Water wheel speed, rev/s, from the paddle's real rate against this rower's typical rate. */
    private static final float WHEEL_REV = 0.42f;
    private float wheelRate;
    private float paddleTypical;
    private float churnAcc;
    /** The storm as the sky shows it: builds for half a minute before the storm, not just during. */
    private float stormVis;
    private float cloudFlash;
    private int cloudFlashIdx;
    private double cloudFlashNext;
    private float trainPos;
    private float trainSpeed;
    private float carPos;
    private float carSpeed;
    private float signChase;
    /** When each house last came on (rooms light one by one) and last went off. */
    private final float[] houseOnAt = new float[MAX_HOUSES];
    private final float[] houseOffAt = new float[MAX_HOUSES];
    /** Per-house state handed to drawWindow for the house being drawn. */
    private int curWin;
    private final Fx.Shake shake = new Fx.Shake();
    /* Hero mill and bank geometry, set in ensureScene. */
    private float wheelX;
    private float wheelY;
    private float wheelR;
    private float dynX;
    private float dynY;
    private float mastX;
    private float mastTop;
    private float batX0;
    private float batTop;
    private float portalX;
    private final Path trackPath = new Path();
    private final Path catPath = new Path();
    private final Path conePath = new Path();
    private static final String[] SIGN = {"N", "I", "G", "H", "T", "", "G", "R", "I", "D"};

    private int monthSeason;
    private int seasonOverride = -1;
    private long tzOffsetMs;

    NightGridGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        java.util.Random r = new java.util.Random(404);
        for (int i = 0; i < MAX_HOUSES; i++) {
            float row = r.nextFloat();
            houseY[i] = 0.52f + row * 0.36f;
            houseX[i] = 0.24f + r.nextFloat() * 0.74f;
            houseS[i] = 1.0f + row * 1.1f;   // bigger than first shipped: dark houses were invisible
        }
        // Lit in order of distance from the wheel at the bottom left.
        Integer[] idx = new Integer[MAX_HOUSES];
        for (int i = 0; i < MAX_HOUSES; i++) {
            idx[i] = i;
        }
        java.util.Arrays.sort(idx, (a, b) -> Float.compare(dist(a), dist(b)));
        for (int i = 0; i < MAX_HOUSES; i++) {
            order[i] = idx[i];
            rank[idx[i]] = i;
        }
        // Neighbouring hamlets: two rows of small houses either side of the town centre.
        java.util.Random n = new java.util.Random(707);
        for (int k = 0; k < NEIGHBOUR.length; k++) {
            for (int j = 0; j < NEIGH_HOUSES; j++) {
                int i = k * NEIGH_HOUSES + j;
                int row = j % 2;
                nhDX[i] = (j / 2 - 3.2f) * 0.0145f + (n.nextFloat() - 0.5f) * 0.006f;
                nhDY[i] = row == 0 ? 5f : 18f;      // dp, added to the ridge line at draw time
                nhS[i] = (row == 0 ? 13f : 17f) + n.nextFloat() * 4f;
            }
            connectHit[k] = new RectF();
        }
        // Visual variety only, from a hash so the town's layout (Random 404 above) is untouched.
        for (int i = 0; i < MAX_HOUSES; i++) {
            int v = mix(i + 17);
            houseVar[i] = v;
            houseWide[i] = 0.9f + ((v >>> 4) & 15) / 15f * 0.35f;
            housePitch[i] = 0.34f + ((v >>> 8) & 15) / 15f * 0.18f;
        }
    }

    /** Integer hash for deterministic per-object detail; never Random per frame. */
    private static int mix(int x) {
        x *= 0x9E3779B1;
        x ^= x >>> 15;
        x *= 0x85EBCA6B;
        x ^= x >>> 13;
        return x & 0x7FFFFFFF;
    }

    private static int mixColor(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int r = (int) (((a >> 16) & 255) + (((b >> 16) & 255) - ((a >> 16) & 255)) * f);
        int g = (int) (((a >> 8) & 255) + (((b >> 8) & 255) - ((a >> 8) & 255)) * f);
        int bl = (int) ((a & 255) + ((b & 255) - (a & 255)) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private static int alpha(float a, int rgb) {
        return (((int) (255 * Math.max(0f, Math.min(1f, a)))) << 24) | (rgb & 0xFFFFFF);
    }

    private float dist(int i) {
        float dx = houseX[i] - 0.14f;
        float dy = houseY[i] - 0.84f;
        return dx * dx + dy * dy;
    }

    @Override
    protected void onStart() {
        lifetimeJoules = bests.get("grid.joules", 0f);
        houses = housesFor(lifetimeJoules);
        storeys = storeysFor(lifetimeJoules);
        heldTotal = Math.round(bests.get("grid.held", 0f));
        battery = Math.max(0f, Math.min(1f, bests.get("grid.battery", 0f)));
        lit = 0f;
        supply = 0f;
        litSeconds = 0;
        runSeconds = 0;
        lastWork = -1;
        eventClock = 0;
        phase = CALM;
        stormAmt = 0f;
        reserve = 1f;
        blackoutFailed = false;
        darkTimer = 0f;
        cheer = 0f;
        fireworks = 0f;
        heldSession = 0;
        lostSession = 0;
        boltLife = 0f;
        flash = 0f;
        lastStrokeIndex = -1;
        baseCount = 0;
        strikes = 0;
        banner = null;
        townsConnected = Math.max(0, Math.min(NEIGHBOUR.length, Math.round(bests.get("grid.towns", 0f))));
        contractsDone = Math.max(0, Math.round(bests.get("grid.contracts", 0f)));
        peaksCovered = Math.max(0, Math.round(bests.get("grid.peaks", 0f)));
        festivals = Math.max(0, Math.round(bests.get("grid.festivals", 0f)));
        contractTier = Math.min(6, contractsDone);
        peakFactor = 1f;
        peakHeld = 0;
        dischargeLeft = 0f;
        boostW = 0f;
        gridSupply = 0f;
        festival = 0f;
        townFlow = 0f;
        newContract();
        java.util.Arrays.fill(bornAt, -1f);
        java.util.Arrays.fill(houseOnAt, -1f);
        java.util.Arrays.fill(houseOffAt, -1f);
        java.util.Arrays.fill(on, false);
        java.util.Arrays.fill(pkStr, 0f);
        genKick = 0f;
        volt = 0f;
        brownP = 0f;
        wheelRate = 0f;
        stormVis = 0f;
        cloudFlash = 0f;
        phaseRising = false;
        lastCatchAt = -10;
        lastStrokePhase = 0f;
        long now = System.currentTimeMillis();
        tzOffsetMs = java.util.TimeZone.getDefault().getOffset(now);
        int month = java.util.Calendar.getInstance().get(java.util.Calendar.MONTH); // 0 = January
        monthSeason = month == 11 || month <= 1 ? WINTER : month <= 4 ? SPRING : month <= 7 ? SUMMER : AUTUMN;
    }

    @Override
    protected void onStop() {
        bests.putFloat("grid.joules", (float) lifetimeJoules);
        bests.recordHighest("grid.houses", houses);
        bests.putFloat("grid.held", heldTotal);
        bests.putFloat("grid.battery", battery);
        bests.putFloat("grid.towns", townsConnected);
        bests.recordHighest("grid.contracts", contractsDone);
        bests.recordHighest("grid.peaks", peaksCovered);
        bests.recordHighest("grid.festivals", festivals);
        if (runSeconds > 120) {
            bests.recordHighest("grid.percent", (float) (100 * litSeconds / runSeconds));
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_DOWN) {
            return super.onTouchEvent(e);
        }
        float x = e.getX();
        float y = e.getY();
        if (dischargeHit.contains(x, y)) {
            spendBattery();
            return true;
        }
        int next = townsConnected;
        if (next < NEIGHBOUR.length && lifetimeJoules >= NEIGHBOUR_J[next]
                && connectHit[next].contains(x, y)) {
            connectTown(next);
            return true;
        }
        if (seasonHit.contains(x, y)) {
            seasonOverride = (season() + 1) % 4;
            return true;
        }
        return super.onTouchEvent(e);
    }

    /** DISCHARGE: dump the bank into the grid for eight seconds. The rower's call, not the game's. */
    private void spendBattery() {
        if (dischargeLeft > 0f) {
            return;
        }
        if (battery < 0.05f) {
            say("THE BANK IS EMPTY - SURGE IN A STORM TO CHARGE IT", BAD);
            return;
        }
        dischargeLeft = DISCHARGE_SECONDS;
        say("DISCHARGING THE BANK", 0xFF6FD8FF);
    }

    /** Wire a neighbouring town into the grid, paid for out of the battery bank. */
    private void connectTown(int k) {
        if (k != townsConnected || k >= NEIGHBOUR.length || lifetimeJoules < NEIGHBOUR_J[k]) {
            return;
        }
        if (battery < CONNECT_COST) {
            say("NEED " + Math.round(CONNECT_COST * 100) + "% BATTERY TO RUN THE LINE", BAD);
            return;
        }
        battery -= CONNECT_COST;
        joinFlash[k] = JOIN_FLASH;
        townsConnected++;
        startFestival(NEIGHBOUR[k] + " JOINS THE GRID");
    }

    /** Total homes on the grid: the home town plus every connected neighbour. */
    private int totalHomes() {
        return houses + townsConnected * NEIGH_HOUSES;
    }

    private int season() {
        return seasonOverride >= 0 ? seasonOverride : monthSeason;
    }

    private static int housesFor(double joules) {
        return (int) Math.min(MAX_HOUSES, START_HOUSES + joules / JOULES_PER_HOUSE);
    }

    /** Once every plot is built, each further 20 kJ adds a second storey, nearest the wheel first. */
    private static int storeysFor(double joules) {
        double beyond = START_HOUSES + joules / JOULES_PER_HOUSE - MAX_HOUSES;
        return (int) Math.max(0, Math.min(MAX_HOUSES, beyond));
    }

    /** What the home town alone asks for: 60% of typical power, breathing by a tenth. */
    private float homeDemand() {
        // Was 80%, and on the tablet an easy 32 W row against 106 W demand lit nothing at all - it
        // looked dead.
        return (float) Math.max(10.0, profile.typicalWatts() * 0.6 * (1 + 0.1 * Math.sin(sessionSeconds / 45.0)));
    }

    /** The whole grid's demand: every connected town, and the peak hour's swell on top. */
    private float demand() {
        return homeDemand() * (1f + TOWN_DEMAND * townsConnected) * peakFactor;
    }

    /** The line a blackout asks you to hold: a quarter above ordinary demand, ~75% of typical. */
    private float blackoutNeed() {
        return demand() * 1.25f;
    }

    private float hillY(float x, float h) {
        return h * 0.50f + (float) Math.sin(x / dp(160f)) * dp(26f);
    }

    /**
     * Glow with its radius rounded to 4 dp. 140 houses each with their own radius was more distinct
     * gradients than Fx's cache holds, so every frame rebuilt them; bucketed, they all stay cached.
     */
    private void glow(Canvas c, float x, float y, float r, int argb) {
        float step = dp(4f);
        Fx.glow(c, x, y, Math.max(step, Math.round(r / step) * step), argb);
    }

    private void say(String text, int color) {
        banner = text;
        bannerColor = color;
        bannerTime = 2.4f;
    }

    /* ---------------- contracts ---------------- */

    /**
     * A standing order for energy, sized from the rower's own typical power rather than a constant:
     * 70% of typical held across the window. Each delivered contract raises the tier by a fifth;
     * a lapsed one drops it back, so it settles where this rower actually is.
     */
    private void newContract() {
        double base = Math.max(40.0, profile.typicalWatts()) * CONTRACT_SHARE * CONTRACT_SECONDS;
        contractTarget = base * Math.pow(1.12, Math.min(6, contractTier));
        contractDone = 0;
        contractLeft = CONTRACT_SECONDS;
        contractActive = true;
    }

    private void stepContract(float dt, boolean rowing) {
        if (!contractActive) {
            return;
        }
        if (contractDone >= contractTarget) {
            contractsDone++;
            contractTier = Math.min(6, contractTier + 1);
            battery = Math.min(1f, battery + 0.3f);
            startFestival("CONTRACT " + contractsDone + " DELIVERED");
            newContract();
            return;
        }
        if (rowing) {
            contractLeft -= dt;
        }
        if (contractLeft <= 0) {
            contractTier = Math.max(0, contractTier - 1);
            say("CONTRACT LAPSED - A LIGHTER ONE IS ON THE WIRE", BAD);
            newContract();
        }
    }

    /**
     * A festival of lights: bunting over the rooftops, a lantern parade along the valley road,
     * fireworks and every window full of people. Fired at every milestone the town reaches.
     */
    private void startFestival(String why) {
        festival = Math.max(festival, 18f);
        fireworks = Math.max(fireworks, 6f);
        fireworkNext = 0f;
        cheer = Math.max(cheer, 6f);
        festivals++;
        say("FESTIVAL OF LIGHTS - " + why, 0xFFFFD27A);
    }

    /* ---------------- events ---------------- */

    private int phaseAt(double clock) {
        double p = clock % CYCLE;
        if (p >= STORM_START && p < STORM_END) {
            return STORM;
        }
        if (p >= PEAK_START && p < PEAK_END) {
            return PEAK;
        }
        if (p >= WARN_START && p < BLACKOUT_START) {
            return WARNING;
        }
        if (p >= BLACKOUT_START && p < BLACKOUT_END) {
            return BLACKOUT;
        }
        return CALM;
    }

    private void stepEvents(float dt, boolean rowing, float w, float h) {
        if (rowing) {
            eventClock += dt;
        }
        int now = phaseAt(eventClock);
        if (now != phase) {
            // Leaving a phase: bank what was held.
            if (phase == BLACKOUT && !blackoutFailed) {
                heldSession++;
                heldTotal++;
                startFestival("THE LIGHTS HELD");
            }
            if (phase == PEAK) {
                if (peakHeld >= (PEAK_END - PEAK_START) * PEAK_COVER) {
                    peaksCovered++;
                    battery = Math.min(1f, battery + 0.25f);
                    cheer = Math.max(cheer, 4f);
                    fireworks = Math.max(fireworks, 2.5f);
                    say("PEAK COVERED - +25% CHARGE", ACCENT);
                } else {
                    say("PEAK MISSED - THE VALLEY BROWNED OUT", BAD);
                }
            }
            if (now == STORM) {
                say("STORM - SURGE TO CHARGE THE BATTERY", BLUE);
                ambientNext = sessionSeconds + 2;
            } else if (now == PEAK) {
                peakHeld = 0;
                say("PEAK DEMAND - THE WHOLE VALLEY SWITCHES ON", WARN_COLOR);
            } else if (now == WARNING) {
                blackoutFailed = false;
                say("BLACKOUT COMING - GET ON IT", BAD);
            } else if (now == BLACKOUT) {
                reserve = 1f;
            }
            phase = now;
        }
        stormAmt += ((phase == STORM ? 1f : 0f) - stormAmt) * Math.min(1f, dt / 2.5f);

        // The peak hour: demand swells to PEAK_SWELL and back across the window, so the demand
        // marker visibly sweeps out and returns. Hold the line for most of it and the bank gains.
        float peakTarget = 1f;
        if (phase == PEAK) {
            double f = ((eventClock % CYCLE) - PEAK_START) / (PEAK_END - PEAK_START);
            peakTarget = 1f + (PEAK_SWELL - 1f) * (float) Math.sin(Math.PI * Math.max(0, Math.min(1, f)));
        }
        peakFactor += (peakTarget - peakFactor) * Math.min(1f, dt / 0.6f);
        if (phase == PEAK && gridSupply >= demand()) {
            peakHeld += dt;
        }

        if (phase == BLACKOUT && !blackoutFailed) {
            // The bank is no longer spent for you: hit DISCHARGE, which is already in gridSupply.
            float need = blackoutNeed();
            float deficit = Math.max(0f, need - gridSupply) / Math.max(1f, need);
            reserve -= deficit * dt / 3f;
            if (deficit <= 0f) {
                reserve = Math.min(1f, reserve + dt * 0.04f);
            }
            if (reserve <= 0f) {
                reserve = 0f;
                blackoutFailed = true;
                lostSession++;
                darkTimer = 10f;
                say("GRID DOWN - THE TOWN WENT DARK", BAD);
            }
        }
        if (darkTimer > 0f) {
            darkTimer = Math.max(0f, darkTimer - dt);
        }
        cheer = Math.max(0f, cheer - dt);

        // Surplus supply trickles back into the bank, so the battery is earned by rowing well and
        // not only by surging in a storm.
        if (rowing && phase != BLACKOUT) {
            float d = demand();
            if (gridSupply > d * 1.02f) {
                battery = Math.min(1f, battery
                        + dt * 0.02f * Math.min(1f, (gridSupply - d) / Math.max(20f, d)));
            }
        }
        if (festival > 0f) {
            festival = Math.max(0f, festival - dt);
            cheer = Math.max(cheer, 0.5f);
            fireworks = Math.max(fireworks, Math.min(festival, 1.5f));
        }
        townFlow += dt * (0.3f + gridSupply / 200f);

        // Surges, judged per stroke against your own recent strokes (never read in onStroke: power
        // has collapsed by the time the counter ticks). Average drive power when the meter has
        // energy, else peak paddle rate; power goes as rate cubed, so 15% power ~ 5% rate.
        PulseMeter.Stroke s = status == null ? null : status.meter.lastStroke;
        if (s != null && s.index != lastStrokeIndex) {
            boolean usePower = !Double.isNaN(s.averagePowerW) && s.averagePowerW > 0;
            double v = usePower ? s.averagePowerW : s.peakRate;
            double base = usePower ? basePower : baseRate;
            boolean surge = baseCount >= 3 && base > 0 && v > base * (usePower ? 1.15 : 1.05);
            if (lastStrokeIndex >= 0) {
                if (surge && phase == STORM) {
                    battery = Math.min(1f, battery + 0.2f);
                    strikes++;
                    strike(w, h, true);
                    say("SURGE! +20% CHARGE", WARN_COLOR);
                }
                if (usePower) {
                    basePower = basePower <= 0 ? v : basePower + (v - basePower) * 0.25;
                } else {
                    baseRate = baseRate <= 0 ? v : baseRate + (v - baseRate) * 0.25;
                }
                baseCount++;
            }
            lastStrokeIndex = s.index;
        }
        if (phase == STORM && sessionSeconds > ambientNext) {
            strike(w, h, false);
            ambientNext = sessionSeconds + 3 + rnd.nextFloat() * 4;
        }
        boltLife = Math.max(0f, boltLife - dt);
        flash = Math.max(0f, flash - dt * 3f);

        if (fireworks > 0f) {
            fireworks -= dt;
            fireworkNext -= dt;
            if (fireworkNext <= 0f) {
                fireworkNext = 0.3f;
                int[] cols = FIREWORK;
                fx.burst(w * (0.3f + rnd.nextFloat() * 0.65f), h * (0.12f + rnd.nextFloat() * 0.22f),
                        26, dp(160f), 1.4f, dp(2.6f), cols[rnd.nextInt(cols.length)], true);
            }
        }
    }

    private static final int WARN_COLOR = 0xFFF0B132;
    private static final int[] FIREWORK = {0xFFFFD27A, 0xFF7FE6C8, 0xFFFF7A9C, 0xFF9FB8FF, 0xFFFFFFFF};

    /** A lightning bolt: onto the battery mast when {@code charges}, else into the far hills. */
    private void strike(float w, float h, boolean charges) {
        float tx;
        float ty;
        if (charges) {
            // The tip of the lightning mast over the battery bank (3.27.0: the bank moved up the hill).
            tx = mastX;
            ty = mastTop;
        } else {
            tx = w * (0.3f + rnd.nextFloat() * 0.65f);
            ty = hillY(tx, h) + dp(6f);
        }
        float x = tx + (rnd.nextFloat() - 0.5f) * dp(160f);
        int n = bolt.length / 2;
        for (int k = 0; k < n; k++) {
            float f = k / (float) (n - 1);
            float jitter = k == 0 || k == n - 1 ? 0f : (rnd.nextFloat() - 0.5f) * dp(46f);
            bolt[k * 2] = x + (tx - x) * f + jitter;
            bolt[k * 2 + 1] = f * ty;
        }
        boltLife = charges ? 0.45f : 0.3f;
        boltCharges = charges;
        flash = charges ? 1f : 0.55f;
        if (charges) {
            fx.burst(tx, ty, 30, dp(200f), 0.9f, dp(3f), 0xFFBFE4FF, true);
            fx.burst(batX0 + dp(66f), batTop + dp(25f), 16, dp(120f), 0.6f, dp(2.4f), 0xFF6FD8FF, true);
            shake.kick(dp(7f));
        }
    }

    /* ---------------- scenery ---------------- */

    /** 3.19.5: shooting stars and a slow cloud over the moon, so the big sky moves. */
    private void drawNightSky(Canvas c, float w, float h) {
        double t = sessionSeconds;
        double star = (t % 7) / 7;
        if (star < 0.1 && stormVis < 0.3f) {
            float f = (float) (star / 0.1);
            float sx = w * (0.15f + 0.4f * (float) ((Math.floor(t / 7) * 0.37) % 1.0)) + f * w * 0.25f;
            float sy = h * 0.05f + f * h * 0.12f;
            paint.setStrokeWidth(dp(2.2f));
            paint.setColor(((int) (255 * (1 - f)) << 24) | 0xFFFFFF);
            c.drawLine(sx - dp(70f), sy - dp(26f), sx, sy, paint);
        }
        float span = w + dp(500f);
        for (int i = 0; i < 3; i++) {
            float cx = (float) (((i * 613) + t * dp(8f + i * 3f)) % span) - dp(250f);
            float cy = h * (0.12f + i * 0.07f);
            paint.setColor(0x55223350);
            c.drawOval(cx - dp(110f), cy - dp(14f), cx + dp(110f), cy + dp(14f), paint);
            c.drawOval(cx - dp(50f), cy - dp(30f), cx + dp(56f), cy + dp(6f), paint);
        }
    }

    private static final int STORM_PUFFS = 11;

    /**
     * 3.27.0: the storm is weather you can watch coming. Half a minute out, a cloud bank starts
     * rolling in from the right, flickering with lightning inside it; it covers the moon, the wind
     * picks up, and by the time STORM starts it has the whole sky and the rain is on. The front's
     * position is {@link #stormVis}, so it moves on the rowing clock like the event itself.
     */
    private void drawStormSky(Canvas c, float w, float h) {
        if (stormVis < 0.02f) {
            return;
        }
        double t = sessionSeconds;
        float flick = cloudFlash * (((int) (cloudFlash * 11)) % 2 == 0 ? 1f : 0.45f);
        int veil = alpha(0.55f * stormVis, 0x04070E);
        if (flick > 0.02f) {
            // 3.29.0: the flicker's light composited onto the darkening here, so the upper half
            // of the screen is filled once rather than twice.
            veil = over(veil, alpha(0.10f * flick, 0xBFD4FF));
        }
        paint.setColor(veil);
        c.drawRect(0, 0, w, h * 0.52f, paint);
        float front = w * (1.08f - 1.4f * stormVis);
        float span = w * 1.7f;
        float wind = dp(22f + 80f * stormVis);
        for (int i = 0; i < STORM_PUFFS; i++) {
            float x = (float) (((i * span / STORM_PUFFS) - t * wind) % span);
            if (x < 0) {
                x += span;
            }
            x -= w * 0.3f;
            if (x < front - dp(80f) || x > w + dp(260f)) {
                continue;
            }
            // Clouds pop in at full opacity as the front reaches them, growing from 55% to full
            // size: an alpha fade made a flat translucent grey disc (round 1 read it as a UFO).
            float a = Math.min(1f, (x - front + dp(80f)) / dp(280f)) * Math.min(1f, stormVis * 1.8f);
            float grow = 0.55f + 0.45f * a;
            float cy = h * (0.07f + (i % 3) * 0.075f) + (float) Math.sin(t * 0.3 + i) * dp(6f);
            float rw = dp(190f + (i % 4) * 30f) * grow;
            float rh = dp(56f + (i % 2) * 14f) * grow;
            boolean litUp = flick > 0.02f && cloudFlashIdx == i;
            int body = i % 2 == 0 ? 0xFF1A2232 : 0xFF1E273A;
            int top = i % 2 == 0 ? 0xFF2A3550 : 0xFF2E3A56;
            int edge = 0xFF080B13;
            if (litUp) {
                body = mixColor(body, 0xFF8FA4C8, flick);
                top = mixColor(top, 0xFFD8E4FF, flick);
                soft(c, coolG, x, cy - rh * 0.4f, rw * 1.3f, rh * 2.4f, flick * 0.9f);
            }
            // Three passes over the same lobes: a dark rim, the body, then moonlit crowns.
            for (int pass = 0; pass < 3; pass++) {
                float grow2 = pass == 0 ? dp(5f) : 0f;
                paint.setColor(pass == 0 ? edge : pass == 1 ? body : top);
                if (pass < 2) {
                    // Flat-bottomed base the lobes sit on, darker underneath.
                    c.drawRoundRect(x - rw - grow2, cy - rh * 0.35f - grow2, x + rw + grow2, cy + rh * 0.45f + grow2,
                            rh * 0.4f, rh * 0.4f, paint);
                }
                for (int k = 0; k < 7; k++) {
                    int v = mix(i * 13 + k);
                    float f = (k + 0.5f) / 7f;
                    float arch = (float) Math.sin(Math.PI * f);
                    float r = rh * (0.42f + 0.5f * arch) * (0.85f + ((v >>> 4) & 15) / 15f * 0.3f);
                    float lx = x - rw * 0.82f + f * rw * 1.64f + (((v >>> 9) & 15) - 7.5f) * dp(1.5f);
                    float ly = cy - rh * 0.15f - arch * rh * 0.55f;
                    if (pass == 2) {
                        c.drawCircle(lx - r * 0.18f, ly - r * 0.22f, r * 0.62f, paint);
                    } else {
                        c.drawCircle(lx, ly, r + grow2, paint);
                    }
                }
                if (pass == 1) {
                    // Shadowed underside.
                    paint.setColor(0xFF111724);
                    c.drawRoundRect(x - rw * 0.92f, cy + rh * 0.12f, x + rw * 0.92f, cy + rh * 0.45f,
                            rh * 0.2f, rh * 0.2f, paint);
                }
            }
            // Dark rain curtains hanging under the bank once it is raining.
            float rain = Math.max(0f, Math.min(1f, (stormVis - 0.4f) / 0.6f));
            if (rain > 0.02f) {
                paint.setColor(alpha(0.16f * rain * a, 0x6A80A8));
                path.rewind();
                path.moveTo(x - rw * 0.7f, cy + rh * 0.5f);
                path.lineTo(x + rw * 0.6f, cy + rh * 0.5f);
                path.lineTo(x + rw * 0.4f - dp(60f), h * 0.5f);
                path.lineTo(x - rw * 0.8f - dp(60f), h * 0.5f);
                path.close();
                c.drawPath(path, paint);
            }
        }
    }

    /** Rail level behind the town, rising gently to the right, out of a tunnel by the mill. */
    private float trackY(float x, float w, float h) {
        return h * 0.588f + x / Math.max(1f, w) * dp(10f);
    }

    /** The middle of the valley road at {@code x}; it falls 26 dp from right to left. */
    private float roadCY(float x, float w, float h) {
        return h * 0.80f + dp(26f) * (1f - x / Math.max(1f, w));
    }

    /**
     * 3.27.0: an electric night train that runs on YOUR power. It comes out of a tunnel by the mill
     * and crosses the valley at a speed set by supply against demand - it crawls when the grid is
     * short and stands dark when you stop - with its windows on the grid's voltage, a flash down
     * the carriages and a spark at the pantograph as each surge passes over it.
     */
    private void drawTrain(Canvas c, float w, float h, float level) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xFF2A3448);
        c.drawPath(trackPath, paint);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(0xFF2E3A52);
        c.drawPath(catPath, paint);
        paint.setStyle(Paint.Style.FILL);
        float py = trackY(portalX, w, h);
        paint.setColor(0xFF2A3040);
        c.drawRoundRect(portalX - dp(30f), py - dp(54f), portalX + dp(18f), py + dp(4f), dp(22f), dp(22f), paint);
        paint.setColor(0xFF05080E);
        c.drawRoundRect(portalX - dp(22f), py - dp(46f), portalX + dp(10f), py + dp(2f), dp(16f), dp(16f), paint);

        float carL = dp(104f);
        float carH = dp(30f);
        float gap = dp(7f);
        int cars = 5;
        float len = cars * (carL + gap);
        float span = w - portalX + len + dp(700f);
        float head = portalX + (trainPos % span);
        if (head - len > w) {
            return; // between runs
        }
        float b = Math.max(0f, Math.min(1.1f, volt)) * Math.min(1f, level * 3f);
        int slice = (int) (sessionSeconds * 12);
        c.save();
        c.clipRect(portalX, 0, w + dp(300f), h);
        for (int j = 0; j < cars; j++) {
            float x1 = head - j * (carL + gap);
            float x0 = x1 - carL;
            if (x1 < portalX || x0 > w + dp(220f)) {
                continue;
            }
            float mid = (x0 + x1) / 2f;
            float ty = trackY(mid, w, h);
            float kick = kickAt(mid, ty - dp(50f));
            float roof = ty - carH - dp(4f);
            if (b > 0.05f) {
                soft(c, warmG, mid, ty - carH * 0.55f, carL * 0.7f, carH * 1.2f, 0.22f * b + 0.25f * Math.min(1f, kick));
            }
            paint.setColor(0xFF1E2A40);
            c.drawRoundRect(x0, roof, x1, ty - dp(4f), j == 0 ? dp(14f) : dp(5f), j == 0 ? dp(14f) : dp(5f), paint);
            paint.setColor(0x30A8C4E8); // moon along the roof
            c.drawRect(x0 + dp(6f), roof + dp(1f), x1 - dp(6f), roof + dp(3f), paint);
            paint.setColor(alpha(0.4f + 0.6f * b, 0x35D0BA));
            c.drawRect(x0 + dp(4f), ty - dp(12f), x1 - dp(4f), ty - dp(9f), paint);
            int win = mixColor(0xFF4A3A22, 0xFFFFE6A0, b);
            win = mixColor(win, 0xFFFFFCF0, kick * 0.8f);
            for (int k = 0; k < 6; k++) {
                float wx = x0 + dp(9f) + k * dp(15.5f);
                boolean drop = brownP > 0f && (mix(j * 16 + k + slice * 131) & 255) < brownP * 256;
                paint.setColor(b < 0.05f ? 0xFF141A26 : drop ? 0xFF3A2E1E : win);
                c.drawRect(wx, roof + dp(6f), wx + dp(10f), roof + dp(17f), paint);
            }
            paint.setColor(0xFF0B1018);
            c.drawCircle(x0 + dp(14f), ty - dp(3f), dp(4.5f), paint);
            c.drawCircle(x0 + dp(26f), ty - dp(3f), dp(4.5f), paint);
            c.drawCircle(x1 - dp(26f), ty - dp(3f), dp(4.5f), paint);
            c.drawCircle(x1 - dp(14f), ty - dp(3f), dp(4.5f), paint);
            if (j == 0) {
                // The pantograph up to the wire, sparking as a surge goes by.
                float pxm = x1 - dp(44f);
                float catY = ty - dp(52f);
                paint.setStrokeWidth(dp(2f));
                paint.setColor(0xFF4A5468);
                c.drawLine(pxm - dp(10f), roof, pxm, roof - dp(9f), paint);
                c.drawLine(pxm, roof - dp(9f), pxm - dp(8f), catY, paint);
                c.drawLine(pxm - dp(16f), catY, pxm, catY, paint);
                if (kick > 0.15f) {
                    soft(c, coolG, pxm - dp(8f), catY, dp(10f) + dp(26f) * kick, dp(10f) + dp(26f) * kick, kick);
                    paint.setColor(0xFFF4FAFF);
                    c.drawCircle(pxm - dp(8f), catY, dp(2.5f) + dp(2f) * kick, paint);
                }
                // Headlamp and its beam down the line.
                if (b > 0.05f) {
                    conePath.rewind();
                    conePath.moveTo(x1, ty - dp(16f));
                    conePath.lineTo(x1 + dp(220f), ty - dp(40f));
                    conePath.lineTo(x1 + dp(220f), ty + dp(6f));
                    conePath.close();
                    paint.setColor(alpha(0.13f * b, 0xFFF1B0));
                    c.drawPath(conePath, paint);
                    soft(c, hotG, x1 - dp(2f), ty - dp(16f), dp(22f), dp(18f), 0.9f * b);
                }
                paint.setColor(b > 0.05f ? 0xFFFFF6D8 : 0xFF3A4254);
                c.drawCircle(x1 - dp(4f), ty - dp(16f), dp(3.2f), paint);
            }
        }
        c.restore();
    }

    private static final int[] CAR_COL = {0xFFB8C2D4, 0xFFB04A40, 0xFF3F6A9A, 0xFFD8B04A};

    /**
     * 3.27.0: the valley road. Street lamps come on from the mill outward as the town lights, sit on
     * the grid's voltage (flickering in a brownout) and flare one after another as a surge passes,
     * so every stroke is seen crossing the whole screen. Traffic thickens as the town lights up and
     * moves at a pace set by supply.
     */
    private void drawRoad(Canvas c, float w, float h, float level, float share) {
        float roadY = h * 0.80f;
        paint.setColor(0xFF1B2433);
        path.rewind();
        path.moveTo(-dp(4f), roadY + dp(12f));
        path.lineTo(w + dp(4f), roadY - dp(14f));
        path.lineTo(w + dp(4f), roadY + dp(14f));
        path.lineTo(-dp(4f), roadY + dp(40f));
        path.close();
        c.drawPath(path, paint);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(0x26A8C4E8);
        c.drawLine(-dp(4f), roadY + dp(12f), w + dp(4f), roadY - dp(14f), paint);
        paint.setColor(0x33FFF1B0);
        for (float rx = -dp(20f); rx < w; rx += dp(70f)) {
            float ry = roadCY(rx, w, h);
            c.drawRect(rx, ry - dp(1.5f), rx + dp(30f), ry + dp(1.5f), paint);
        }
        int slice = (int) (sessionSeconds * 12);
        float b = Math.max(0f, Math.min(1.1f, volt));
        int n = 13;
        for (int k = 0; k < n; k++) {
            float lx = w * 0.25f + k * (w * 0.74f) / (n - 1);
            float base = roadCY(lx, w, h) - dp(15f);
            float lampY = base - dp(48f);
            paint.setColor(0xFF2E3848);
            c.drawRect(lx - dp(1.6f), lampY, lx + dp(1.6f), base, paint);
            c.drawRect(lx, lampY - dp(1.5f), lx + dp(12f), lampY + dp(1.5f), paint);
            boolean litL = level > 0.03f && share >= (k + 1f) / (n + 1f) * 0.98f;
            boolean drop = brownP > 0f && (mix(k * 37 + slice * 977) & 255) < brownP * 256;
            if (litL && !drop) {
                float kick = kickAt(lx, lampY);
                kick = Math.min(1f, kick);
                soft(c, warmG, lx + dp(10f), roadCY(lx, w, h) - dp(4f), dp(54f), dp(12f), 0.3f * b + 0.2f * kick);
                soft(c, warmG, lx + dp(10f), lampY + dp(3f), dp(30f) + dp(16f) * kick, dp(30f) + dp(16f) * kick,
                        0.45f * b + 0.3f * kick);
                paint.setColor(mixColor(0xFFFFE08A, 0xFFFFFFFF, kick));
            } else {
                paint.setColor(0xFF3A4254);
            }
            c.drawCircle(lx + dp(10f), lampY + dp(3f), dp(3.4f), paint);
        }
        int nCars = 2 + Math.round(3 * share);
        float spanC = w + dp(320f);
        for (int i = 0; i < nCars; i++) {
            boolean east = i % 2 == 0;
            float x = ((carPos * (1f + 0.09f * (i % 3)) + i * spanC * 0.37f) % spanC) - dp(160f);
            if (!east) {
                x = w - x;
            }
            float dir = east ? 1f : -1f;
            float cy = roadCY(x, w, h) + (east ? -dp(6f) : dp(7f));
            conePath.rewind();
            conePath.moveTo(x + dir * dp(26f), cy - dp(5f));
            conePath.lineTo(x + dir * dp(170f), cy - dp(18f));
            conePath.lineTo(x + dir * dp(170f), cy + dp(9f));
            conePath.close();
            paint.setColor(0x24FFF1B0);
            c.drawPath(conePath, paint);
            soft(c, hotG, x + dir * dp(27f), cy - dp(5f), dp(20f), dp(13f), 0.85f);
            paint.setColor(CAR_COL[i % CAR_COL.length]);
            c.drawRoundRect(x - dp(26f), cy - dp(11f), x + dp(26f), cy + dp(2f), dp(4f), dp(4f), paint);
            c.drawRoundRect(x - dp(13f) - dir * dp(3f), cy - dp(20f), x + dp(11f) - dir * dp(3f), cy - dp(8f),
                    dp(5f), dp(5f), paint);
            paint.setColor(0xFF2A3446);
            c.drawRect(x - dp(10f) - dir * dp(3f), cy - dp(17f), x + dp(8f) - dir * dp(3f), cy - dp(10f), paint);
            paint.setColor(0xFF0B1018);
            c.drawCircle(x - dp(15f), cy + dp(2f), dp(4.5f), paint);
            c.drawCircle(x + dp(15f), cy + dp(2f), dp(4.5f), paint);
            paint.setColor(0xFFFFF6D8);
            c.drawRect(x + dir * dp(22f) - dp(2f), cy - dp(8f), x + dir * dp(22f) + dp(2f), cy - dp(3f), paint);
            paint.setColor(0xFFFF5A5A);
            c.drawRect(x - dir * dp(24f) - dp(2f), cy - dp(8f), x - dir * dp(24f) + dp(2f), cy - dp(4f), paint);
        }
    }

    /**
     * 3.27.0: a bulb-lit NIGHT GRID sign on the right of the valley. Its letters come on left to
     * right with the town, the border bulbs chase round at a pace set by supply, letters drop out in
     * a brownout, and it flares as each surge reaches it.
     */
    private void drawSign(Canvas c, float w, float h, float level, float share) {
        float cx = w * 0.80f;
        float top = h * 0.645f;
        float sw = dp(178f);
        float sh = dp(70f);
        float x0 = cx - sw;
        float x1 = cx + sw;
        float y1 = top + sh;
        float ground = roadCY(cx, w, h) - dp(16f);
        paint.setColor(0xFF2A3446);
        c.drawRect(x0 + dp(34f), y1, x0 + dp(43f), ground, paint);
        c.drawRect(x1 - dp(43f), y1, x1 - dp(34f), ground, paint);
        boolean powered = level > 0.03f && share > 0.02f;
        float kick = powered ? kickAt(cx, top) : 0f;
        float b = powered ? Math.max(0.3f, Math.min(1.1f, volt)) : 0f;
        if (powered) {
            soft(c, warmG, cx, top + sh * 0.5f, sw * 1.5f, sh * 1.7f, 0.2f * b + 0.25f * kick);
        }
        paint.setColor(0xFF111724);
        c.drawRoundRect(x0, top, x1, y1, dp(10f), dp(10f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xFF3A4458);
        c.drawRoundRect(x0, top, x1, y1, dp(10f), dp(10f), paint);
        paint.setStyle(Paint.Style.FILL);
        int slice = (int) (sessionSeconds * 12);
        int chase = (int) signChase;
        int bulbOn = mixColor(0xFFFFD27A, 0xFFFFFFFF, kick);
        // 16 along the top, 3 down the right, 16 back along the bottom, 3 up the left: clockwise.
        for (int q = 0; q < 38; q++) {
            float bx;
            float by;
            if (q < 16) {
                bx = x0 + dp(12f) + q * (2 * sw - dp(24f)) / 15f;
                by = top + dp(7f);
            } else if (q < 19) {
                bx = x1 - dp(7f);
                by = top + dp(7f) + (q - 15) * (sh - dp(14f)) / 4f;
            } else if (q < 35) {
                bx = x1 - dp(12f) - (q - 19) * (2 * sw - dp(24f)) / 15f;
                by = y1 - dp(7f);
            } else {
                bx = x0 + dp(7f);
                by = y1 - dp(7f) - (q - 34) * (sh - dp(14f)) / 4f;
            }
            boolean lit = powered && (q + chase) % 3 != 0
                    && !(brownP > 0f && (mix(q * 19 + slice * 311) & 255) < brownP * 256);
            paint.setColor(lit ? bulbOn : 0xFF3A3445);
            c.drawCircle(bx, by, dp(2.6f), paint);
        }
        float adv = dp(31f);
        float lx0 = cx - adv * (SIGN.length - 1) / 2f;
        int neon = mixColor(mixColor(0xFF2E7A70, 0xFF8FFFE6, b), 0xFFFFFFFF, kick * 0.7f);
        for (int j = 0; j < SIGN.length; j++) {
            if (SIGN[j].isEmpty()) {
                continue;
            }
            float lx = lx0 + j * adv;
            boolean lit = powered && share >= (j + 0.5f) / SIGN.length * 0.98f
                    && !(brownP > 0f && (mix(j * 53 + slice * 613) & 255) < brownP * 200);
            if (lit) {
                soft(c, coolG, lx, top + sh * 0.56f, dp(24f), dp(28f), 0.3f * b + 0.35f * kick);
            }
            bold(c, SIGN[j], lx, top + dp(47f), 24f, lit ? neon : 0xFF2A3040, Paint.Align.CENTER);
        }
    }

    /**
     * Turbines that turn with your stroke rate, a lit road across the valley, and an aurora that
     * comes out once the whole town is lit - the right half of the screen had nothing in it.
     */
    private void drawValleyLife(Canvas c, float w, float h, float share) {
        double t = sessionSeconds;
        // Aurora above the hills once the town is lit.
        if (share > 0.6f && stormVis < 0.5f) {
            // 3.29.0: each ribbon is baked once and slid: sin(x / 220 dp + phase) is one shape
            // moving at a fixed speed, so sliding the strip by phase x 220 dp is the same ribbon.
            ensureAurora();
            for (int i = 0; i < 3; i++) {
                // Wide and faint: hard ribbons looked pasted over the stars on the tablet.
                int col = (((int) (14 * (share - 0.6f) / 0.4f * (1 - stormVis))) << 24) | (i == 1 ? 0x7FE6C8 : 0x6FD8FF);
                if ((col >>> 24) == 0) {
                    continue;
                }
                drawStrip(c, aurora[i], (t * 0.4 + i) * dp(220f), h * (0.22f + i * 0.04f), col,
                        -dp(40f), w + dp(40f));
            }
        }
        // Wind farm on the ridge to the right: blades turn with the rate you are pulling, and race
        // in a storm.
        for (int i = 0; i < 3; i++) {
            float tx = w * (0.62f + i * 0.13f);
            float base = h * 0.50f + (float) Math.sin(tx / dp(160f)) * dp(26f) + dp(30f);
            float hubY = base - dp(64f) - i * dp(8f);
            paint.setColor(0xFF2A3446);
            c.drawRect(tx - dp(2.5f), hubY, tx + dp(2.5f), base, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3f));
            paint.setColor(0xFF3E4A60);
            for (int b = 0; b < 3; b++) {
                double a = turbine * 0.6 + b * Math.PI * 2 / 3 + i;
                c.drawLine(tx, hubY, tx + (float) Math.cos(a) * dp(26f), hubY + (float) Math.sin(a) * dp(26f), paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFFF4A4A);
            if (((int) (t * 1.5 + i)) % 2 == 0) {
                c.drawCircle(tx, hubY - dp(3f), dp(2f), paint);
            }
        }
    }

    /** Fireflies over the bank and the moon broken up in the river. */
    private void drawRiverLife(Canvas c, float w, float h) {
        double t = sessionSeconds;
        for (int i = 0; i < 8; i++) {
            float ry = h * 0.915f + (i % 4) * dp(5f);
            float len = dp(30f) + (float) Math.abs(Math.sin(t * 1.5 + i)) * dp(30f);
            float rx = w * 0.82f + (float) Math.sin(t * 0.8 + i * 1.3) * dp(12f);
            paint.setColor(0x66E9EEF5);
            c.drawRect(rx - len / 2f, ry, rx + len / 2f, ry + dp(1.5f), paint);
        }
        if (season() == WINTER || stormVis > 0.5f) {
            return; // no fireflies in the snow or the rain
        }
        int n = season() == SUMMER ? 26 : 14;
        for (int i = 0; i < n; i++) {
            float fx = (float) ((i * 0.13 + Math.sin(t * 0.3 + i) * 0.03) % 1.0) * w;
            float fy = h * 0.84f + (float) Math.sin(t * 0.9 + i * 2) * dp(18f);
            float glow = 0.5f + 0.5f * (float) Math.sin(t * 3 + i * 1.7);
            if (glow > 0.3f) {
                Fx.glow(c, fx, fy, dp(10f), ((int) (glow * 150) << 24) | 0xDFFF7A);
                paint.setColor(0xFFF4FFB0);
                c.drawCircle(fx, fy, dp(1.8f), paint);
            }
        }
    }

    /**
     * The battery bank and its lightning mast, on the hill above the mill (3.27.0: bigger, and up
     * where the storm can be seen hitting it). The mast tip glows as a storm builds - that is where
     * a surge strikes - and the cable to the generator house carries the bank's current while it
     * discharges.
     */
    private void drawBattery(Canvas c, float w, float h) {
        double t = sessionSeconds;
        float x0 = batX0;
        float top = batTop;
        float cellW = dp(28f);
        float cellH = dp(50f);
        float gap = dp(7f);
        float bankR = x0 + 4 * (cellW + gap) - gap;
        float mastBase = Math.max(top + cellH, hillY(mastX, h) + dp(6f));
        // Mast: a tapering lattice from the hillside up to the strike ball.
        paint.setColor(0xFF4A5468);
        paint.setStrokeWidth(dp(2.4f));
        c.drawLine(mastX - dp(9f), mastBase, mastX - dp(1.5f), mastTop + dp(6f), paint);
        c.drawLine(mastX + dp(9f), mastBase, mastX + dp(1.5f), mastTop + dp(6f), paint);
        paint.setStrokeWidth(dp(1.3f));
        for (int k = 0; k < 6; k++) {
            float f0 = k / 6f;
            float f1 = (k + 1) / 6f;
            float y0 = mastBase + (mastTop - mastBase) * f0;
            float y1 = mastBase + (mastTop - mastBase) * f1;
            float h0 = dp(9f) - dp(7.5f) * f0;
            float h1 = dp(9f) - dp(7.5f) * f1;
            c.drawLine(mastX - h0, y0, mastX + h1, y1, paint);
            c.drawLine(mastX + h0, y0, mastX - h1, y1, paint);
        }
        boolean hit = boltLife > 0 && boltCharges;
        // St Elmo's fire on the tip as the storm builds: this is where to aim a surge.
        if (stormVis > 0.05f) {
            float fl = 0.75f + 0.25f * (float) Math.sin(t * 11);
            soft(c, coolG, mastX, mastTop, dp(16f) + dp(40f) * stormVis, dp(16f) + dp(40f) * stormVis,
                    0.5f * stormVis * fl);
        }
        if (hit) {
            soft(c, hotG, mastX, mastTop, dp(90f), dp(90f), Math.min(1f, boltLife / 0.3f));
        }
        paint.setColor(hit ? 0xFFF4FAFF : stormVis > 0.3f ? 0xFFBFE4FF : 0xFF8A93A6);
        c.drawCircle(mastX, mastTop, dp(5f), paint);
        // The cable down to the generator house, cyan current running it while the bank discharges.
        float cx0 = bankR;
        float cy0 = top + cellH * 0.55f;
        float cx1 = (genX0 + genX1) / 2f - dp(30f);
        float cy1 = genPeakY + dp(20f);
        paint.setStrokeWidth(dp(2.4f));
        paint.setColor(0xFF2A3648);
        c.drawLine(cx0, cy0, cx1, cy1, paint);
        if (boostW > 1f) {
            float a = Math.min(1f, boostW / 40f);
            for (int d = 0; d < 4; d++) {
                float f = (float) ((t * 1.4 + d / 4.0) % 1.0);
                float px = cx0 + (cx1 - cx0) * f;
                float py = cy0 + (cy1 - cy0) * f;
                soft(c, coolG, px, py, dp(16f), dp(16f), a);
                paint.setColor(0xFFE0F8FF);
                c.drawCircle(px, py, dp(3f), paint);
            }
        }
        // Concrete pad, then the four cells.
        paint.setColor(0xFF1A2130);
        c.drawRect(x0 - dp(6f), top + cellH, bankR + dp(6f), top + cellH + dp(8f), paint);
        int fillCol = phase == BLACKOUT && !blackoutFailed ? 0xFFF0B132 : 0xFF6FD8FF;
        if (hit) {
            fillCol = mixColor(fillCol, 0xFFFFFFFF, Math.min(1f, boltLife / 0.3f));
        }
        for (int k = 0; k < 4; k++) {
            float cx = x0 + k * (cellW + gap);
            paint.setColor(0xFF1E2636);
            c.drawRoundRect(cx, top, cx + cellW, top + cellH, dp(4f), dp(4f), paint);
            paint.setColor(0x22A8C4E8); // moonlit edge of the case
            c.drawRect(cx + cellW - dp(3f), top + dp(2f), cx + cellW - dp(1f), top + cellH - dp(2f), paint);
            paint.setColor(0xFF4A5468);
            c.drawRect(cx + cellW * 0.3f, top - dp(5f), cx + cellW * 0.7f, top, paint);
            float fill = Math.max(0f, Math.min(1f, battery * 4 - k));
            if (fill > 0) {
                float ft = top + cellH - dp(4f) - (cellH - dp(8f)) * fill;
                paint.setColor(fillCol);
                c.drawRect(cx + dp(4f), ft, cx + cellW - dp(4f), top + cellH - dp(4f), paint);
                paint.setColor(0x40FFFFFF); // glass highlight down the left of the charge
                c.drawRect(cx + dp(5f), ft, cx + dp(9f), top + cellH - dp(4f), paint);
                if (boostW > 1f) {
                    // Draining: bubbles of charge rising out of the cell.
                    float f = (float) ((t * 1.8 + k * 0.3) % 1.0);
                    paint.setColor(0xAAFFFFFF);
                    c.drawCircle(cx + cellW * 0.6f, top + cellH - dp(6f) - f * (cellH - dp(12f)) * fill, dp(2f), paint);
                }
            }
        }
        if (battery > 0.02f) {
            soft(c, coolG, (x0 + bankR) / 2f, top + cellH * 0.5f, dp(110f), dp(70f), 0.12f + 0.25f * battery);
        }
        label(c, "BATTERY " + Math.round(battery * 100) + "%", x0, top + cellH + dp(22f), 10f,
                battery > 0 ? 0xFF9FD8FF : FAINT, Paint.Align.LEFT);
    }

    /**
     * The DISCHARGE switch under the bank. This is the whole point of the battery: it is yours to
     * spend, on carrying a peak or a blackout, or on wiring in a neighbouring town.
     */
    private void drawDischarge(Canvas c, float w, float h) {
        float x0 = batX0;
        float y0 = batTop + dp(50f) + dp(30f);
        float bw = dp(134f);
        float bh = dp(32f);
        dischargeHit.set(x0, y0, x0 + bw, y0 + bh);
        boolean live = dischargeLeft > 0f;
        boolean ready = !live && battery > 0.05f;
        if (ready) {
            // A pulse so it reads as a control, not a readout.
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 3.2);
            soft(c, coolG, dischargeHit.centerX(), dischargeHit.centerY(), dp(80f), dp(36f), 0.2f + 0.3f * pulse);
        }
        paint.setColor(live ? 0xF21E3A4A : ready ? 0xF216283C : 0xE6202838);
        c.drawRoundRect(dischargeHit, dp(8f), dp(8f), paint);
        gloss(c, dischargeHit.left, dischargeHit.top, dischargeHit.right, dischargeHit.bottom, dp(7f));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(live ? 0xFFF0B132 : ready ? 0xFF6FD8FF : 0xFF3A4254);
        c.drawRoundRect(dischargeHit, dp(8f), dp(8f), paint);
        paint.setStyle(Paint.Style.FILL);
        if (live) {
            // The switch is thrown: a draining bar across the button.
            float f = Math.max(0f, dischargeLeft / DISCHARGE_SECONDS);
            paint.setColor(0x55F0B132);
            c.drawRect(x0 + dp(2f), y0 + bh - dp(5f), x0 + dp(2f) + (bw - dp(4f)) * f, y0 + bh - dp(2f), paint);
            label(c, "DISCHARGING " + (int) Math.ceil(dischargeLeft) + "s", dischargeHit.centerX(),
                    y0 + dp(21f), 10f, 0xFFF0B132, Paint.Align.CENTER);
        } else {
            label(c, ready ? "DISCHARGE  +" + Math.round(profile.typicalWatts() * DISCHARGE_GAIN) + " W" : "BANK EMPTY",
                    dischargeHit.centerX(), y0 + dp(21f), 10f, ready ? 0xFF9FD8FF : FAINT, Paint.Align.CENTER);
        }
    }

    /** The far ridge across the valley, where the neighbouring towns sit. */
    private float farHillY(float x, float h) {
        return h * 0.425f + (float) Math.sin(x / dp(210f) + 1.7) * dp(13f);
    }

    private void drawFarRidge(Canvas c, float w, float h) {
        // Hazier and bluer at the crest than below it: the far side of the valley sits in air.
        // 3.29.0: the crest and its moonlight are baked (paintFarRidge, once per size); under the
        // band the ridge is solid, so the rest of it is the same gradient as a rect.
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(farG);
        c.drawRect(0, farFillTop, w + dp(50f), h * 0.62f, paint);
        paint.setShader(null);
        drawBaked(c, farBand, bmpPaint);
        paint.setStrokeWidth(dp(1.4f)); // as the live crest left it
    }

    /**
     * A neighbouring town: a hamlet on the far ridge among pines, its windows lit from whatever the
     * home town does not take. Once wired in it throws a warm glow into the sky above it that swells
     * as its homes come on, and flares the moment it joins. Its spur line is {@link #drawSpurs}.
     */
    private void drawNeighbourTown(Canvas c, float w, float h, int k, int litHere, boolean connected) {
        double t = sessionSeconds;
        float cx = w * NEIGHBOUR_X[k];
        float ridge = farHillY(cx, h);
        float litF = litHere / (float) NEIGH_HOUSES;
        if (litHere > 0) {
            soft(c, warmG, cx, ridge + dp(2f), dp(200f), dp(74f), 0.18f + 0.55f * litF);
        }
        if (joinFlash[k] > 0f) {
            float f = joinFlash[k] / JOIN_FLASH;
            soft(c, hotG, cx, ridge, dp(150f) + dp(170f) * (1f - f), dp(70f) + dp(60f) * (1f - f), f * 0.9f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3f));
            paint.setColor(alpha(f * 0.8f, 0xFFE6A8));
            c.drawCircle(cx, ridge, dp(30f) + dp(160f) * (1f - f), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        // Pines either side of the hamlet, in the ridge's haze. 3.29.0: one triangle per draw, so
        // each is convex and filled on the GPU (four in one path was a CPU mask every frame).
        paint.setColor(0xFF142040);
        for (int p = 0; p < 4; p++) {
            float px = cx + w * (p < 2 ? -0.064f + p * 0.009f : 0.056f + (p - 2) * 0.011f);
            float base = farHillY(px, h) + dp(16f);
            float ht = dp(17f) + (p % 2) * dp(6f);
            path.rewind();
            path.moveTo(px, base - ht);
            path.lineTo(px + ht * 0.32f, base);
            path.lineTo(px - ht * 0.32f, base);
            path.close();
            c.drawPath(path, paint);
        }
        for (int j = 0; j < NEIGH_HOUSES; j++) {
            int i = k * NEIGH_HOUSES + j;
            float hx = cx + nhDX[i] * w;
            float hy = farHillY(hx, h) + dp(nhDY[i]);
            float s = dp(nhS[i]) * 1.2f;
            int v = mix(i + 331);
            // Not named `on`: that is the home town's lit array, and a local of the same name
            // shadowing it is one edit away from a bug that still compiles.
            boolean alight = j < litHere;
            paint.setColor(alight ? ((v & 1) == 0 ? 0xFF3C3C52 : 0xFF443A40) : 0xFF1F2B46);
            c.drawRect(hx - s * 0.5f, hy - s * 0.62f, hx + s * 0.5f, hy, paint);
            path.rewind();
            path.moveTo(hx - s * 0.6f, hy - s * 0.62f);
            path.lineTo(hx, hy - s * 1.0f);
            path.lineTo(hx + s * 0.6f, hy - s * 0.62f);
            path.close();
            paint.setColor(alight ? ((v & 2) == 0 ? 0xFF5A3A36 : 0xFF38445E) : 0xFF26304C);
            c.drawPath(path, paint);
            paint.setStrokeWidth(dp(1.2f));
            paint.setColor(0x40A8C4E8); // the moon on the right-hand slope
            c.drawLine(hx, hy - s, hx + s * 0.6f, hy - s * 0.62f, paint);
            if (alight) {
                float flicker = 0.8f + 0.2f * (float) Math.sin(t * 2.6 + i * 1.7);
                glow(c, hx, hy - s * 0.35f, s * 1.5f, (((int) (0x55 * flicker)) << 24) | 0xFFD37A);
                paint.setColor(WINDOW_LIT[v & 3]);
            } else {
                paint.setColor(0xFF121926);
            }
            c.drawRect(hx - s * 0.22f, hy - s * 0.46f, hx + s * 0.06f, hy - s * 0.18f, paint);
        }
        String tag = connected ? "  " + litHere + "/" + NEIGH_HOUSES
                : lifetimeJoules < NEIGHBOUR_J[k]
                        ? "  " + Math.round((NEIGHBOUR_J[k] - lifetimeJoules) / 1000) + " kJ AWAY"
                        : "";
        label(c, NEIGHBOUR[k] + tag, cx, farHillY(cx, h) - dp(26f), 9f,
                connected ? (litHere > 0 ? 0xFFBFD4F0 : FAINT) : FAINT, Paint.Align.CENTER);
    }

    /**
     * The CONNECT chip under the next town you can wire in. Drawn late, over the hills, so the
     * ridge cannot swallow a control.
     */
    private void drawConnectChip(Canvas c, float w, float h) {
        int k = townsConnected;
        if (k >= NEIGHBOUR.length) {
            return;
        }
        float cx = w * NEIGHBOUR_X[k];
        if (lifetimeJoules < NEIGHBOUR_J[k]) {
            connectHit[k].setEmpty();
            return;
        }
        float cw = dp(176f);
        float ch = dp(28f);
        float y0 = farHillY(cx, h) + dp(30f);
        connectHit[k].set(cx - cw / 2f, y0, cx + cw / 2f, y0 + ch);
        boolean can = battery >= CONNECT_COST;
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 2.6);
        if (can) {
            glow(c, cx, y0 + ch / 2f, dp(76f), (((int) (30 + 50 * pulse)) << 24) | 0x35D0BA);
        }
        paint.setColor(can ? 0xEE13312B : 0xCC1A2030);
        c.drawRoundRect(connectHit[k], dp(14f), dp(14f), paint);
        gloss(c, connectHit[k].left, connectHit[k].top, connectHit[k].right, connectHit[k].bottom, dp(12f));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(can ? ACCENT : 0xFF3A4254);
        c.drawRoundRect(connectHit[k], dp(14f), dp(14f), paint);
        paint.setStyle(Paint.Style.FILL);
        label(c, can ? "CONNECT " + NEIGHBOUR[k] + "  ·  " + Math.round(CONNECT_COST * 100) + "%"
                        : NEIGHBOUR[k] + " NEEDS " + Math.round(CONNECT_COST * 100) + "% BATTERY",
                cx, y0 + dp(18f), 10f, can ? ACCENT : FAINT, Paint.Align.CENTER);
    }

    /**
     * The festival: bunting strung over the rooftops and a lantern parade walking the valley road.
     * The fireworks and the waving people come from {@link #startFestival} setting cheer.
     */
    private void drawFestival(Canvas c, float w, float h) {
        if (festival <= 0f) {
            return;
        }
        double t = sessionSeconds;
        float a = Math.min(1f, festival / 1.5f);
        // Bunting: four strings sagging across the town, flags swinging with the string.
        for (int s = 0; s < 4; s++) {
            float x0 = w * (0.24f + s * 0.185f);
            float x1 = x0 + w * 0.175f;
            float y0 = h * (0.575f + (s % 2) * 0.07f);
            float sway = (float) Math.sin(t * 1.6 + s) * dp(3f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.2f));
            paint.setColor((((int) (170 * a)) << 24) | 0x8A93A6);
            float px = x0;
            float py = y0;
            for (int q = 1; q <= 12; q++) {
                float f = q / 12f;
                float x = x0 + (x1 - x0) * f;
                float y = y0 + (float) Math.sin(f * Math.PI) * dp(24f) + sway * f;
                c.drawLine(px, py, x, y, paint);
                px = x;
                py = y;
            }
            paint.setStyle(Paint.Style.FILL);
            for (int q = 0; q < 12; q++) {
                float f = (q + 0.5f) / 12f;
                float x = x0 + (x1 - x0) * f;
                float y = y0 + (float) Math.sin(f * Math.PI) * dp(24f) + sway * f;
                float tilt = (float) Math.sin(t * 3 + q + s) * dp(3f);
                int col = q % 4 == 0 ? 0xFFFF7A9C : q % 4 == 1 ? 0xFFFFD27A
                        : q % 4 == 2 ? 0xFF7FE6C8 : 0xFF9FB8FF;
                paint.setColor((((int) (235 * a)) << 24) | (col & 0xFFFFFF));
                path.reset();
                path.moveTo(x - dp(5f), y);
                path.lineTo(x + dp(5f), y);
                path.lineTo(x + tilt, y + dp(13f));
                path.close();
                c.drawPath(path, paint);
            }
        }
        // Lantern parade along the valley road, walking with the crowd.
        float roadY = h * 0.80f;
        for (int p = 0; p < 8; p++) {
            float px = (float) (((t * dp(46f)) + p * dp(64f)) % (w + dp(160f))) - dp(80f);
            float py = roadY + dp(24f) - (px / w) * dp(26f);
            float bob = (float) Math.abs(Math.sin(t * 4 + p)) * dp(3f);
            float top = py - dp(20f) - bob;
            glow(c, px + dp(10f), top + dp(2f), dp(24f), (((int) (150 * a)) << 24) | 0xFFD27A);
            paint.setColor((((int) (255 * a)) << 24) | 0x121A2A);
            c.drawCircle(px, top, dp(3.4f), paint);
            c.drawRoundRect(px - dp(3.4f), top + dp(3f), px + dp(3.4f), py - dp(4f) - bob, dp(3f), dp(3f), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.6f));
            float step = (float) Math.sin(t * 8 + p) * dp(3.5f);
            c.drawLine(px, py - dp(5f) - bob, px - step, py - bob, paint);
            c.drawLine(px, py - dp(5f) - bob, px + step, py - bob, paint);
            c.drawLine(px + dp(2f), top + dp(5f), px + dp(10f), top + dp(2f), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((((int) (255 * a)) << 24) | 0xFFE08A);
            c.drawCircle(px + dp(10f), top + dp(2f), dp(3.2f), paint);
        }
    }

    /** The standing order: kilojoules to deliver, and the window left to do it in. */
    private void drawContractPanel(Canvas c, float w, float h) {
        if (!contractActive) {
            return;
        }
        float pw = dp(214f);
        float x0 = w - pw - dp(12f);
        float y0 = dp(66f);
        float ph = dp(58f);
        boolean urgent = contractLeft < 30;
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(panelG);
        c.drawRoundRect(x0, y0, x0 + pw, y0 + ph, dp(10f), dp(10f), paint);
        paint.setShader(null);
        paint.setColor(0x33FFFFFF); // lit top edge
        c.drawRect(x0 + dp(10f), y0 + dp(0.6f), x0 + pw - dp(10f), y0 + dp(1.6f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 5);
        paint.setColor(urgent ? ((((int) (120 + 135 * pulse)) << 24) | (BAD & 0xFFFFFF)) : 0x33FFFFFF);
        c.drawRoundRect(x0, y0, x0 + pw, y0 + ph, dp(10f), dp(10f), paint);
        paint.setStyle(Paint.Style.FILL);
        label(c, "CONTRACT " + (contractTier + 1) + "  ·  " + contractsDone + " delivered",
                x0 + dp(10f), y0 + dp(16f), 9f, FAINT, Paint.Align.LEFT);
        double left = Math.max(0, contractTarget - contractDone);
        bold(c, (left < 1000 ? String.format(java.util.Locale.US, "%.1f", left / 1000.0)
                        : String.valueOf(Math.round(left / 1000.0))) + " kJ TO GO",
                x0 + dp(10f), y0 + dp(34f), 15f, left <= 0 ? ACCENT : TEXT, Paint.Align.LEFT);
        label(c, clock(Math.max(0, contractLeft)) + " left", x0 + pw - dp(10f), y0 + dp(34f), 11f,
                urgent ? BAD : DIM, Paint.Align.RIGHT);
        float f = (float) Math.max(0, Math.min(1, contractDone / contractTarget));
        float by = y0 + dp(44f);
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(x0 + dp(10f), by, x0 + pw - dp(10f), by + dp(8f), dp(4f), dp(4f), paint);
        paint.setColor(f > 0.66f ? ACCENT : f > 0.33f ? WARN : BLUE);
        c.drawRoundRect(x0 + dp(10f), by, x0 + dp(10f) + (pw - dp(20f)) * f, by + dp(8f), dp(4f), dp(4f), paint);
        gloss(c, x0 + dp(10f), by, x0 + dp(10f) + (pw - dp(20f)) * f, by + dp(8f), dp(3f));
    }

    /** Landmarks on the hill, built at lifetime energy milestones. */
    private void drawLandmarks(Canvas c, float w, float h, int litEff) {
        double t = sessionSeconds;
        for (int k = 0; k < LANDMARK.length; k++) {
            if (lifetimeJoules < LANDMARK_J[k]) {
                continue;
            }
            boolean lamp = litEff > 0 && litEff >= houses * LANDMARK_LIT[k];
            int wall = lamp ? 0xFF3A3F52 : 0xFF263045;
            int glowCol = 0xFFFFE08A;
            if (k == 0) {
                // Church: nave, tower, spire, cross, a glowing rose window.
                float x = w * 0.31f;
                float b = hillY(x, h) + dp(18f);
                paint.setColor(wall);
                c.drawRect(x - dp(26f), b - dp(40f), x + dp(22f), b, paint);
                c.drawRect(x + dp(10f), b - dp(70f), x + dp(30f), b, paint);
                path.reset();
                path.moveTo(x + dp(8f), b - dp(70f));
                path.lineTo(x + dp(20f), b - dp(104f));
                path.lineTo(x + dp(32f), b - dp(70f));
                path.close();
                c.drawPath(path, paint);
                path.reset();
                path.moveTo(x - dp(30f), b - dp(40f));
                path.lineTo(x - dp(4f), b - dp(58f));
                path.lineTo(x + dp(22f), b - dp(40f));
                path.close();
                paint.setColor(lamp ? 0xFF5A3A36 : 0xFF3A2E33);
                c.drawPath(path, paint);
                paint.setColor(0xFF8A93A6);
                c.drawRect(x + dp(19f), b - dp(116f), x + dp(21f), b - dp(102f), paint);
                c.drawRect(x + dp(15f), b - dp(112f), x + dp(25f), b - dp(110f), paint);
                if (lamp) {
                    glow(c, x - dp(4f), b - dp(24f), dp(40f), 0x66FFD37A);
                    paint.setColor(glowCol);
                    c.drawCircle(x - dp(4f), b - dp(26f), dp(7f), paint);
                    c.drawRect(x + dp(16f), b - dp(60f), x + dp(24f), b - dp(48f), paint);
                } else {
                    paint.setColor(0xFF141A26);
                    c.drawCircle(x - dp(4f), b - dp(26f), dp(7f), paint);
                }
            } else if (k == 1) {
                // Water tower: legs, tank, a ring of bulbs.
                float x = w * 0.44f;
                float b = hillY(x, h) + dp(16f);
                paint.setColor(0xFF4A5468);
                paint.setStrokeWidth(dp(3f));
                c.drawLine(x - dp(20f), b, x - dp(14f), b - dp(62f), paint);
                c.drawLine(x + dp(20f), b, x + dp(14f), b - dp(62f), paint);
                c.drawLine(x - dp(17f), b - dp(30f), x + dp(17f), b - dp(30f), paint);
                paint.setColor(wall);
                c.drawRoundRect(x - dp(28f), b - dp(92f), x + dp(28f), b - dp(60f), dp(8f), dp(8f), paint);
                path.reset();
                path.moveTo(x - dp(30f), b - dp(92f));
                path.lineTo(x, b - dp(110f));
                path.lineTo(x + dp(30f), b - dp(92f));
                path.close();
                c.drawPath(path, paint);
                if (lamp) {
                    glow(c, x, b - dp(76f), dp(56f), 0x44FFD37A);
                    for (int bulb = 0; bulb < 7; bulb++) {
                        boolean twinkle = ((int) (t * 3) + bulb) % 4 != 0;
                        paint.setColor(twinkle ? glowCol : 0xFFB08A40);
                        c.drawCircle(x - dp(24f) + bulb * dp(8f), b - dp(76f), dp(2.2f), paint);
                    }
                }
            } else if (k == 2) {
                // Town hall: columns, pediment, and a clock showing the real time.
                float x = w * 0.535f;
                float b = hillY(x, h) + dp(18f);
                paint.setColor(wall);
                c.drawRect(x - dp(44f), b - dp(44f), x + dp(44f), b, paint);
                c.drawRect(x - dp(13f), b - dp(80f), x + dp(13f), b - dp(44f), paint);
                path.reset();
                path.moveTo(x - dp(50f), b - dp(44f));
                path.lineTo(x, b - dp(62f));
                path.lineTo(x + dp(50f), b - dp(44f));
                path.close();
                c.drawPath(path, paint);
                for (int win = 0; win < 5; win++) {
                    float wx = x - dp(36f) + win * dp(16f);
                    paint.setColor(lamp ? glowCol : 0xFF141A26);
                    c.drawRect(wx, b - dp(34f), wx + dp(8f), b - dp(14f), paint);
                }
                float cy = b - dp(64f);
                if (lamp) {
                    glow(c, x, cy, dp(30f), 0x66FFF1C0);
                }
                paint.setColor(lamp ? 0xFFFFF4D6 : 0xFF6A7488);
                c.drawCircle(x, cy, dp(9f), paint);
                long local = System.currentTimeMillis() + tzOffsetMs;
                double minutes = (local / 60000.0) % 60;
                double hours = (local / 3600000.0) % 12;
                double ma = minutes / 60 * Math.PI * 2 - Math.PI / 2;
                double ha = hours / 12 * Math.PI * 2 - Math.PI / 2;
                paint.setColor(0xFF1A2030);
                paint.setStrokeWidth(dp(1.6f));
                c.drawLine(x, cy, x + (float) Math.cos(ma) * dp(7f), cy + (float) Math.sin(ma) * dp(7f), paint);
                paint.setStrokeWidth(dp(2.2f));
                c.drawLine(x, cy, x + (float) Math.cos(ha) * dp(4.5f), cy + (float) Math.sin(ha) * dp(4.5f), paint);
            } else {
                // Lighthouse on the far point above the wheel, its beam sweeping the valley.
                float x = w * 0.205f;
                float b = hillY(x, h) + dp(22f);
                float top = b - dp(120f);
                if (lamp) {
                    double a = t * 0.9;
                    float reach = (float) Math.cos(a);
                    float len = dp(520f) * reach;
                    int alpha = (int) (60 * Math.abs(reach));
                    paint.setColor((alpha << 24) | 0xFFF1B0);
                    path.reset();
                    path.moveTo(x, top - dp(10f));
                    path.lineTo(x + len, top - dp(10f) - dp(40f));
                    path.lineTo(x + len, top - dp(10f) + dp(34f));
                    path.close();
                    c.drawPath(path, paint);
                }
                path.reset();
                path.moveTo(x - dp(13f), b);
                path.lineTo(x - dp(8f), top);
                path.lineTo(x + dp(8f), top);
                path.lineTo(x + dp(13f), b);
                path.close();
                paint.setColor(0xFFD8DCE4);
                c.drawPath(path, paint);
                paint.setColor(0xFFB23A3A);
                for (int band = 0; band < 3; band++) {
                    float y0 = b - dp(20f) - band * dp(36f);
                    float inset = dp(1.5f) + band * dp(1.5f);
                    c.drawRect(x - dp(13f) + inset + dp(1f), y0 - dp(14f), x + dp(13f) - inset - dp(1f), y0, paint);
                }
                paint.setColor(0xFF2A3446);
                c.drawRect(x - dp(10f), top - dp(18f), x + dp(10f), top, paint);
                paint.setColor(lamp ? 0xFFFFF4C0 : 0xFF3A4254);
                c.drawRect(x - dp(7f), top - dp(15f), x + dp(7f), top - dp(4f), paint);
                paint.setColor(0xFFB23A3A);
                path.reset();
                path.moveTo(x - dp(12f), top - dp(18f));
                path.lineTo(x, top - dp(30f));
                path.lineTo(x + dp(12f), top - dp(18f));
                path.close();
                c.drawPath(path, paint);
                if (lamp) {
                    glow(c, x, top - dp(10f), dp(36f), 0x88FFF1B0);
                }
            }
        }
    }

    /** A silhouette standing in a lit window; arms up when the town is cheering. */
    private void drawPerson(Canvas c, float cx, float bottom, float ww, float wh, boolean arms) {
        paint.setColor(0xDD3A2618);
        float r = wh * 0.17f;
        float headY = bottom - wh * 0.55f;
        c.drawCircle(cx, headY, r, paint);
        c.drawRoundRect(cx - ww * 0.28f, bottom - wh * 0.36f, cx + ww * 0.28f, bottom + r, r, r, paint);
        if (arms) {
            paint.setStrokeWidth(Math.max(1f, r * 0.7f));
            float wave = (float) Math.sin(sessionSeconds * 10) * r;
            c.drawLine(cx - ww * 0.24f, bottom - wh * 0.32f, cx - ww * 0.36f + wave, headY - r * 1.8f, paint);
            c.drawLine(cx + ww * 0.24f, bottom - wh * 0.32f, cx + ww * 0.36f - wave, headY - r * 1.8f, paint);
        }
    }

    /** Whether someone is standing in this window right now: people come and go every few seconds. */
    private boolean occupied(int house, int window) {
        double period = 5 + (house % 5);
        int slot = (int) ((sessionSeconds + house * 3.1 + window * 1.7) / period);
        int hash = house * 73856093 ^ slot * 19349663 ^ window * 83492791;
        return ((hash >>> 5) % 5) < 2;
    }

    private void drawWindow(Canvas c, int i, int win, float x0, float y0, float ww, float wh, boolean litHouse) {
        if (!litHouse) {
            paint.setColor(0xFF141A26);
            c.drawRect(x0, y0, x0 + ww, y0 + wh, paint);
            return;
        }
        // 3.27.0: rooms come on one at a time when a house lights, and in a brownout a window can
        // drop out for a moment. The colour (voltage, surge flare) was worked out for the house.
        float since = houseOnAt[i] >= 0f ? (float) (sessionSeconds - houseOnAt[i]) : 99f;
        if (since < 0.08f + ((mix(i * 7 + win) >>> 3) & 7) * 0.085f) {
            paint.setColor(0xFF141A26);
            c.drawRect(x0, y0, x0 + ww, y0 + wh, paint);
            return;
        }
        if (brownP > 0f && (mix(i * 8 + win * 131 + (int) (sessionSeconds * 12) * 7919) & 255) < brownP * 256) {
            paint.setColor(0xFF3A2E1E);
            c.drawRect(x0, y0, x0 + ww, y0 + wh, paint);
            return;
        }
        paint.setColor(curWin);
        c.drawRect(x0, y0, x0 + ww, y0 + wh, paint);
        boolean arms = cheer > 0f;
        if (arms || occupied(i, win)) {
            float sway = (float) Math.sin(sessionSeconds * 0.7 + i + win) * ww * 0.18f;
            c.save();
            c.clipRect(x0, y0, x0 + ww, y0 + wh);
            drawPerson(c, x0 + ww * 0.5f + sway, y0 + wh, ww, wh, arms);
            c.restore();
        }
        if (season() == SPRING) {
            // Window box of flowers under each lit window.
            paint.setColor(0xFF4A3A2A);
            c.drawRect(x0 - ww * 0.08f, y0 + wh, x0 + ww * 1.08f, y0 + wh * 1.22f, paint);
            for (int f = 0; f < 3; f++) {
                paint.setColor(f == 1 ? 0xFFFFD1E0 : 0xFFFF7A9C);
                c.drawCircle(x0 + ww * (0.15f + f * 0.35f), y0 + wh * 1.02f, ww * 0.12f, paint);
            }
        }
    }

    /** Season decorations on one house: snow and holiday bulbs, pumpkins. */
    private void decorateHouse(Canvas c, int i, float hx, float hy, float s, float wallTop,
            float eave, float pitch, boolean litHouse) {
        int season = season();
        if (season == WINTER) {
            paint.setColor(0xFFE8EEF8);
            // 3.29.0: the snow cap as its two slopes, each convex so the GPU fills it directly;
            // the one chevron was concave, a CPU mask on every house every frame all winter. The
            // left slope reaches a pixel past the ridge along both of the cap's edges, so the
            // halves overlap (the snow is opaque) and no seam shows under the ridge.
            float ov = 1f;
            path.rewind();
            path.moveTo(hx - eave, wallTop);
            path.lineTo(hx, wallTop - pitch);
            path.lineTo(hx + ov, wallTop - pitch + ov * pitch / eave);
            path.lineTo(hx + ov, wallTop - pitch * 0.81f + ov * (pitch * 0.81f - s * 0.04f) / (eave * 0.78f));
            path.lineTo(hx - eave * 0.78f, wallTop - s * 0.04f);
            path.close();
            c.drawPath(path, paint);
            path.rewind();
            path.moveTo(hx, wallTop - pitch);
            path.lineTo(hx + eave, wallTop);
            path.lineTo(hx + eave * 0.78f, wallTop - s * 0.04f);
            path.lineTo(hx, wallTop - pitch * 0.81f);
            path.close();
            c.drawPath(path, paint);
            if (litHouse) {
                for (int b = 0; b < 6; b++) {
                    float f = b / 5f;
                    float bx = hx - eave * 0.94f + f * eave * 1.88f;
                    float by = wallTop - (1f - Math.abs(f - 0.5f) * 2f) * pitch * 0.95f + s * 0.02f;
                    boolean twinkle = ((int) (sessionSeconds * 2.5) + b + i) % 3 != 0;
                    paint.setColor(!twinkle ? 0xFF6A5A40 : (b % 3 == 0 ? 0xFFFF5A5A : b % 3 == 1 ? 0xFF6AE68A : 0xFFFFD27A));
                    c.drawCircle(bx, by, Math.max(dp(1.4f), s * 0.05f), paint);
                }
            }
        } else if (season == AUTUMN) {
            float px = hx - s * 0.26f;
            float pr = s * 0.11f;
            if (litHouse) {
                glow(c, px, hy - pr, s * 0.45f, 0x66FF8A1E);
            }
            paint.setColor(0xFFE0701E);
            c.drawOval(px - pr * 1.25f, hy - pr * 2f, px + pr * 1.25f, hy, paint);
            paint.setColor(0xFF4A6A2A);
            c.drawRect(px - pr * 0.15f, hy - pr * 2.5f, px + pr * 0.15f, hy - pr * 1.9f, paint);
            paint.setColor(litHouse ? 0xFFFFE08A : 0xFF7A3A10);
            c.drawCircle(px - pr * 0.45f, hy - pr * 1.2f, pr * 0.2f, paint);
            c.drawCircle(px + pr * 0.45f, hy - pr * 1.2f, pr * 0.2f, paint);
            c.drawRect(px - pr * 0.5f, hy - pr * 0.65f, px + pr * 0.5f, hy - pr * 0.45f, paint);
        }
    }

    /** Snow, blossom, or leaves drifting across the town; paper lanterns in summer. */
    private void drawSeasonAir(Canvas c, float w, float h, float share) {
        double t = sessionSeconds;
        int season = season();
        if (season == SUMMER) {
            // Strings of paper lanterns across the town, lit left to right with the town.
            for (int s = 0; s < 3; s++) {
                float x0 = w * (0.26f + s * 0.25f);
                float x1 = x0 + w * 0.22f;
                float y0 = h * (0.60f + (s % 2) * 0.08f);
                paint.setColor(0xFF4A5468);
                paint.setStrokeWidth(dp(1f));
                float px = x0;
                float py = y0;
                for (int k = 1; k <= 10; k++) {
                    float f = k / 10f;
                    float x = x0 + (x1 - x0) * f;
                    float y = y0 + (float) Math.sin(f * Math.PI) * dp(22f);
                    c.drawLine(px, py, x, y, paint);
                    px = x;
                    py = y;
                }
                for (int k = 1; k < 10; k++) {
                    float f = k / 10f;
                    float x = x0 + (x1 - x0) * f;
                    float y = y0 + (float) Math.sin(f * Math.PI) * dp(22f) + dp(6f)
                            + (float) Math.sin(t * 2 + k + s) * dp(1.5f);
                    boolean litLantern = share > (s * 9 + k) / 30f;
                    int col = k % 3 == 0 ? 0xFFFF7A5A : k % 3 == 1 ? 0xFFFFD27A : 0xFFFF9FC8;
                    if (litLantern) {
                        Fx.glow(c, x, y, dp(14f), 0x55FFD27A);
                    }
                    paint.setColor(litLantern ? col : 0xFF3A3040);
                    c.drawOval(x - dp(4f), y - dp(5f), x + dp(4f), y + dp(5f), paint);
                }
            }
            return;
        }
        int n = season == WINTER ? 70 : 28;
        for (int i = 0; i < n; i++) {
            float speed = season == WINTER ? dp(34f + (i % 5) * 6f) : dp(28f + (i % 4) * 8f);
            float y = (float) ((i * 53.7 * dp(1f) + t * speed) % (h + dp(20f))) - dp(10f);
            float drift = season == WINTER ? dp(10f) : dp(-30f);
            float x = (float) (((i * 0.1379 * w) + t * drift + Math.sin(t * 1.2 + i) * dp(14f)) % w);
            if (x < 0) {
                x += w;
            }
            if (season == WINTER) {
                paint.setColor(0xCCFFFFFF);
                c.drawCircle(x, y, dp(1.2f + (i % 3) * 0.6f), paint);
            } else {
                float tumble = (float) Math.sin(t * 3 + i) * dp(3f);
                paint.setColor(season == SPRING ? (i % 2 == 0 ? 0xDDFFC8DA : 0xDDFFE6EE)
                        : (i % 3 == 0 ? 0xFFE0701E : i % 3 == 1 ? 0xFFC9452A : 0xFFE0A92A));
                c.drawOval(x - dp(4f), y - Math.abs(tumble) - dp(1f), x + dp(4f), y + Math.abs(tumble) + dp(1f), paint);
            }
        }
    }

    private void drawRain(Canvas c, float w, float h) {
        // Rain starts as the storm front arrives, before the storm itself, and drives harder in it.
        float rain = Math.max(stormAmt, Math.min(1f, (stormVis - 0.4f) / 0.6f));
        if (rain < 0.03f) {
            return;
        }
        double t = sessionSeconds;
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(((int) (120 * rain) << 24) | 0xA8C4E8);
        int drops = (int) (40 + 110 * rain);
        float slant = dp(6f + 8f * stormVis);
        for (int i = 0; i < drops; i++) {
            float x = (float) (((i * 0.0831 * w * 7) + t * dp(120f + 120f * stormVis)) % (w + dp(80f))) - dp(40f);
            float y = (float) ((i * 91.3 + t * dp(900f + (i % 5) * 60f)) % (h + dp(40f))) - dp(20f);
            c.drawLine(x, y, x - slant, y + dp(24f), paint);
        }
    }

    private void drawBolt(Canvas c) {
        if (boltLife <= 0f) {
            return;
        }
        float a = Math.min(1f, boltLife / 0.2f);
        int n = bolt.length / 2;
        paint.setStrokeWidth(dp(9f));
        paint.setColor(((int) (70 * a) << 24) | 0x9FC8FF);
        for (int k = 1; k < n; k++) {
            c.drawLine(bolt[k * 2 - 2], bolt[k * 2 - 1], bolt[k * 2], bolt[k * 2 + 1], paint);
        }
        paint.setStrokeWidth(dp(3f));
        paint.setColor(((int) (255 * a) << 24) | 0xF4F8FF);
        for (int k = 1; k < n; k++) {
            c.drawLine(bolt[k * 2 - 2], bolt[k * 2 - 1], bolt[k * 2], bolt[k * 2 + 1], paint);
        }
    }

    /* ---------------- 3.25.0 scene: light, the mill, the line, the water ---------------- */

    private static RadialGradient radial(int col) {
        int rgb = col & 0xFFFFFF;
        return new RadialGradient(0, 0, GLOW_R,
                new int[] {col, 0x70000000 | rgb, 0x18000000 | rgb, rgb},
                new float[] {0f, 0.3f, 0.65f, 1f}, Shader.TileMode.CLAMP);
    }

    /**
     * A soft glow from one of four cached gradients, scaled to any size and squashed to an ellipse,
     * at {@code a} 0..1. Unlike Fx.glow this never allocates, whatever the radius or alpha, so it is
     * safe for glows that change every frame (the current pulses, the generator hum).
     */
    private void soft(Canvas c, RadialGradient g, float x, float y, float rx, float ry, float a) {
        if (a <= 0.01f || rx < 1f || ry < 1f) {
            return;
        }
        glowP.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        glowP.setAlpha((int) (255 * Math.min(1f, a)));
        glowP.setShader(g);
        c.save();
        c.translate(x, y);
        c.scale(rx / GLOW_R, ry / GLOW_R);
        c.drawCircle(0, 0, GLOW_R, glowP);
        c.restore();
        glowP.setShader(null);
    }

    /** The straight valley line the pylons stand on, as it always ran: 0.26w to 0.98w, falling 10dp. */
    private float lineAt(float x, float w, float h) {
        return h * 0.48f + (x - w * 0.26f) / (w * 0.72f) * dp(10f);
    }

    /** Where the sagging conductor is at {@code x}, between the pylons. */
    private float conductorY(float x, float h) {
        for (int i = 1; i < rN - 1; i++) {
            if (x >= rX[i] && x <= rX[i + 1]) {
                float t = (x - rX[i]) / Math.max(1f, rX[i + 1] - rX[i]);
                return rY[i] + (rY[i + 1] - rY[i]) * t + 4f * rSag[i] * t * (1f - t);
            }
        }
        return h * 0.48f;
    }

    /** A point {@code u} pixels along the power route, into ptX/ptY. */
    private void routePoint(float u) {
        int i = 0;
        while (i < rN - 2 && u > rCum[i + 1]) {
            i++;
        }
        float t = Math.max(0f, Math.min(1f, (u - rCum[i]) / Math.max(1f, rCum[i + 1] - rCum[i])));
        ptX = rX[i] + (rX[i + 1] - rX[i]) * t;
        ptY = rY[i] + (rY[i + 1] - rY[i]) * t + 4f * rSag[i] * t * (1f - t);
    }

    /* ---------------- 3.29.0: the still scenery, baked ---------------- */

    /*
     * The tablet (Android 9, Skia on GL) fills a big antialiased concave path by rasterising its
     * mask on the CPU and uploading it, every frame the path is rebuilt; a stroke whose width
     * changes is a new mask every frame too. Night Grid rebuilt the far ridge (fill and moonlit
     * crest) and the near hills (fill and rim) every frame, screen-wide, although neither ever
     * moves; once the town is 60% lit it added three screen-wide aurora ribbons; and through every
     * drive it re-stroked the whole valley line twice at a new width for its hum and core. Now:
     *  - the far ridge, and the near hills with their pines and rim, are painted once per view
     *    size into bands just tall enough for the crest, by the code that drew them live; the
     *    solid ground under each band is a plain gradient rect;
     *  - each aurora ribbon is a strip baked once and slid along: its sine travels at a fixed
     *    speed, so the moving ribbon was always the same shape shifted;
     *  - the line's hum and core are each baked at their resting and fully swollen widths and
     *    faded across: inside the resting width it reads at exactly the old alpha, and out to the
     *    swollen edge at the swell's share of it, so the line still breathes with the drive and
     *    carries the same light;
     *  - the hamlet pines and the winter snow caps are drawn as convex pieces, which the GPU fills
     *    directly, instead of one concave path each (a CPU mask per house, per frame, all winter).
     * Bitmaps at density 1 (1920 x 1080): far ridge ~250 KB, hills ~620 KB, line ~300 KB alpha
     * only, aurora ~410 KB alpha only and only once the town is 60% lit.
     */
    private static final int BAKE_MAX_PX = 2048;

    /** A still layer painted once, in columns no wider than BAKE_MAX_PX, drawn back where it was. */
    private static final class Baked {
        Bitmap[] cols;
        int left;
        int top;
    }

    /** One repeating band: chunks side by side make one period. */
    private static final class Strip {
        Bitmap[] chunks;
        float period;
        float chunkW;
        float top;
        float height;
    }

    private interface BakePainter {
        void paint(Canvas c);
    }

    /** Bake-time only. */
    private final Paint bakeP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** Alpha-only bitmaps take this paint's colour. */
    private final Paint maskPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF stripDst = new RectF();
    private Baked farBand;
    private float farFillTop;
    private Baked hillBand;
    private int hillBandWinter = -1;
    private float hillFillTop;
    /** The ground under the hill band; a rect unless the hill path's right edge ran diagonal. */
    private final Path hillBase = new Path();
    private boolean hillBaseIsRect = true;
    /** The line's hum and core at resting and swollen width, each as two bands: [rising span, the rest]. */
    private final Baked[] wireGlowLo = new Baked[2];
    private final Baked[] wireGlowHi = new Baked[2];
    private final Baked[] wireCoreLo = new Baked[2];
    private final Baked[] wireCoreHi = new Baked[2];
    private final Strip[] aurora = new Strip[3];

    private Baked bake(int left, int top, int right, int bottom, boolean alphaOnly, BakePainter painter) {
        Baked b = new Baked();
        b.left = left;
        b.top = top;
        int width = Math.max(1, right - left);
        int height = Math.max(1, bottom - top);
        int n = (width + BAKE_MAX_PX - 1) / BAKE_MAX_PX;
        b.cols = new Bitmap[n];
        for (int k = 0; k < n; k++) {
            int cw = Math.min(BAKE_MAX_PX, width - k * BAKE_MAX_PX);
            Bitmap bmp = Bitmap.createBitmap(cw, height,
                    alphaOnly ? Bitmap.Config.ALPHA_8 : Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bmp);
            cv.translate(-(left + k * BAKE_MAX_PX), -top);
            bakeP.reset();
            bakeP.setAntiAlias(true);
            painter.paint(cv);
            bmp.prepareToDraw();
            b.cols[k] = bmp;
        }
        return b;
    }

    /** Whole-pixel placement, so a still layer lands exactly where it was painted. */
    private void drawBaked(Canvas c, Baked b, Paint p) {
        for (int k = 0; k < b.cols.length; k++) {
            c.drawBitmap(b.cols[k], b.left + k * BAKE_MAX_PX, b.top, p);
        }
    }

    /** The far ridge exactly as drawFarRidge drew it live: gradient fill, then the moonlit crest. */
    private void paintFarRidge(Canvas cv, float w, float h) {
        Path p = new Path();
        bakeP.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        bakeP.setShader(farG);
        p.moveTo(0, farHillY(0, h));
        for (float x = dp(50f); x <= w + dp(50f); x += dp(50f)) {
            p.lineTo(x, farHillY(x, h));
        }
        p.lineTo(w + dp(50f), h * 0.62f);
        p.lineTo(0, h * 0.62f);
        p.close();
        cv.drawPath(p, bakeP);
        bakeP.setShader(null);
        bakeP.setStyle(Paint.Style.STROKE);
        bakeP.setStrokeWidth(dp(1.4f));
        bakeP.setColor(0x30A8C4E8);
        p.rewind();
        p.moveTo(0, farHillY(0, h));
        for (float x = dp(50f); x <= w + dp(50f); x += dp(50f)) {
            p.lineTo(x, farHillY(x, h));
        }
        cv.drawPath(p, bakeP);
        bakeP.setStyle(Paint.Style.FILL);
    }

    /** The near hills, their pines and the moonlit (or snowy) rim, exactly as render drew them live. */
    private void paintHills(Canvas cv, float w, float h, boolean winter) {
        Path p = new Path();
        bakeP.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        bakeP.setShader(hillG);
        p.moveTo(0, h * 0.58f);
        for (float x = 0; x <= w; x += dp(40f)) {
            p.lineTo(x, hillY(x, h));
        }
        p.lineTo(w, h);
        p.lineTo(0, h);
        p.close();
        cv.drawPath(p, bakeP);
        bakeP.setShader(null);
        bakeP.setColor(0xFF0A1322);
        cv.drawPath(treePath, bakeP);
        bakeP.setStyle(Paint.Style.STROKE);
        bakeP.setStrokeWidth(dp(winter ? 3f : 1.5f));
        bakeP.setColor(winter ? 0x66E8EEF8 : 0x2EA8C4E8);
        p.rewind();
        p.moveTo(0, hillY(0, h));
        for (float x = dp(40f); x <= w; x += dp(40f)) {
            p.lineTo(x, hillY(x, h));
        }
        cv.drawPath(p, bakeP);
        bakeP.setStyle(Paint.Style.FILL);
    }

    /** Bakes the hill band for this size and season (the rim is snow in winter). */
    private void ensureHillBand(float w, float h, boolean winter) {
        int key = winter ? 1 : 0;
        if (hillBand != null && hillBandWinter == key) {
            return;
        }
        hillBandWinter = key;
        // Pines stand up to 19 dp above the crest and 5 dp below it; the crest swings 26 dp.
        int top = (int) Math.floor(h * 0.50f - dp(45f) - 3f);
        int bottom = (int) Math.ceil(h * 0.50f + dp(31f) + 3f);
        hillBand = bake(-(int) Math.ceil(dp(24f)), top, (int) Math.ceil(w + dp(36f)) + 1, bottom, false,
                cv -> paintHills(cv, w, h, winter));
        hillFillTop = bottom - 1; // one row under the band's last (solid) row
        // The live path ran to its last sample at or before w, then straight to (w, h). At a width
        // that is a multiple of 40 dp (the tablet's) that is a vertical edge and the ground is a rect.
        float xLast = 0f;
        for (float x = 0; x <= w; x += dp(40f)) {
            xLast = x;
        }
        hillBaseIsRect = xLast >= w;
        hillBase.rewind();
        if (!hillBaseIsRect) {
            float yL = hillY(xLast, h);
            float xT = xLast + (w - xLast) * Math.max(0f, hillFillTop - yL) / Math.max(1f, h - yL);
            hillBase.moveTo(0, hillFillTop);
            hillBase.lineTo(xT, hillFillTop);
            hillBase.lineTo(w, h);
            hillBase.lineTo(0, h);
            hillBase.close();
        }
    }

    /**
     * The valley line's hum and core at their resting and swollen widths. Each is cut at the first
     * pylon into the steep span up from the mill and the long, nearly level rest, so neither
     * bitmap is mostly empty.
     */
    private void bakeWire() {
        float[] widths = {dp(7f), dp(12f), dp(1.4f), dp(2.6f)};
        float total = rCum[rN - 1];
        int split = Math.round(rX[1]);
        float near = dp(12f) + 2f;
        float aMin = Float.MAX_VALUE;
        float aMax = -Float.MAX_VALUE;
        float bMin = Float.MAX_VALUE;
        float bMax = -Float.MAX_VALUE;
        float minX = Float.MAX_VALUE;
        for (float u = 0f; ; u += 2f) {
            routePoint(Math.min(u, total));
            minX = Math.min(minX, ptX);
            if (ptX < split + near) {
                aMin = Math.min(aMin, ptY);
                aMax = Math.max(aMax, ptY);
            }
            if (ptX > split - near) {
                bMin = Math.min(bMin, ptY);
                bMax = Math.max(bMax, ptY);
            }
            if (u >= total) {
                break;
            }
        }
        for (int m = 0; m < 4; m++) {
            final float sw = widths[m];
            float pad = sw + 2f; // half the width, a miter at the pylons, and a pixel of antialiasing
            BakePainter stroke = cv -> {
                bakeP.setStyle(Paint.Style.STROKE);
                bakeP.setStrokeWidth(sw);
                bakeP.setColor(0xFF000000);
                cv.drawPath(wirePath, bakeP);
            };
            Baked a = bake((int) Math.floor(minX - pad), (int) Math.floor(aMin - pad), split,
                    (int) Math.ceil(aMax + pad), true, stroke);
            Baked b = bake(split, (int) Math.floor(bMin - pad), (int) Math.ceil(rX[rN - 1] + pad),
                    (int) Math.ceil(bMax + pad), true, stroke);
            Baked[] out = m == 0 ? wireGlowLo : m == 1 ? wireGlowHi : m == 2 ? wireCoreLo : wireCoreHi;
            out[0] = a;
            out[1] = b;
        }
    }

    /**
     * A stroke of the line whose width runs from {@code lo} (f = 0) to {@code hi} (f = 1) at alpha
     * {@code a}: the swollen band at a * f, the resting band over it brought up to exactly a inside.
     * At f = 0 or 1 this is the old stroke; between, the same light with a softer edge.
     */
    private void fadeWire(Canvas c, Baked[] lo, Baked[] hi, float a, float f, int rgb) {
        float a2 = a * f;
        float a1 = a2 >= 0.998f ? 0f : 1f - (1f - a) / (1f - a2);
        if (a2 >= 1f / 255f) {
            maskPaint.setColor(alpha(a2, rgb));
            drawBaked(c, hi[0], maskPaint);
            drawBaked(c, hi[1], maskPaint);
        }
        if (a1 >= 1f / 255f) {
            maskPaint.setColor(alpha(a1, rgb));
            drawBaked(c, lo[0], maskPaint);
            drawBaked(c, lo[1], maskPaint);
        }
    }

    /** The three aurora ribbons, baked on first sight (they only show once the town is 60% lit). */
    private void ensureAurora() {
        if (aurora[0] != null) {
            return;
        }
        // The live ribbon was sin(x / 220 dp + phase): one period is 2 pi x 220 dp.
        float period = (float) (2 * Math.PI * dp(220f));
        for (int i = 0; i < 3; i++) {
            float sw = dp(26f + i * 18f);
            float half = dp(26f) + sw / 2f + 2f;
            aurora[i] = bakeRibbon(period, -half, 2f * half, sw);
        }
    }

    /** One period of a sine ribbon, 26 dp each way, stroked at {@code sw}; y relative to its centre line. */
    private Strip bakeRibbon(float period, float top, float height, float sw) {
        Strip st = new Strip();
        st.period = period;
        st.top = top;
        st.height = height;
        int n = Math.max(1, (int) Math.ceil(Math.ceil(period) / BAKE_MAX_PX));
        st.chunkW = period / n;
        int bw = Math.max(1, (int) Math.ceil(st.chunkW));
        int bh = Math.max(1, (int) Math.ceil(height));
        st.chunks = new Bitmap[n];
        // 72 samples a period (the live one sampled every 60 dp, ~23 a period; the curves differ
        // by under a third of a pixel), carried a stroke's width past each end so the tiles meet.
        int steps = 72;
        float step = period / steps;
        int extra = (int) Math.ceil(sw / step) + 1;
        Path p = new Path();
        for (int k = -extra; k <= steps + extra; k++) {
            float y = (float) Math.sin(2 * Math.PI * k / steps) * dp(26f);
            if (k == -extra) {
                p.moveTo(k * step, y);
            } else {
                p.lineTo(k * step, y);
            }
        }
        for (int i = 0; i < n; i++) {
            Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8);
            Canvas cv = new Canvas(b);
            // Exactly one chunk's width onto exactly the bitmap, so the tiles meet without a seam.
            cv.scale(bw / st.chunkW, bh / height);
            cv.translate(-i * st.chunkW, -top);
            bakeP.reset();
            bakeP.setAntiAlias(true);
            bakeP.setStyle(Paint.Style.STROKE);
            bakeP.setStrokeWidth(sw);
            bakeP.setColor(0xFF000000);
            cv.drawPath(p, bakeP);
            b.prepareToDraw();
            st.chunks[i] = b;
        }
        return st;
    }

    /** Slides a strip so its phase-zero point sits at -offsetPx, tiled across [left, right]. */
    private void drawStrip(Canvas c, Strip st, double offsetPx, float anchorY, int colour, float left, float right) {
        float off = (float) (offsetPx % st.period);
        if (off < 0f) {
            off += st.period;
        }
        maskPaint.setColor(colour);
        float top = anchorY + st.top;
        float bottom = top + st.height;
        float x0 = -off;
        while (x0 > left) {
            x0 -= st.period;
        }
        for (; x0 < right; x0 += st.period) {
            for (int i = 0; i < st.chunks.length; i++) {
                float cx = x0 + i * st.chunkW;
                if (cx + st.chunkW < left || cx > right) {
                    continue;
                }
                stripDst.set(cx, top, cx + st.chunkW, bottom);
                c.drawBitmap(st.chunks[i], null, stripDst, maskPaint);
            }
        }
    }

    /** {@code above} composited over {@code below}, as one colour that draws the same over anything. */
    private static int over(int below, int above) {
        float a1 = (below >>> 24) / 255f;
        float a2 = (above >>> 24) / 255f;
        float a = a1 + a2 - a1 * a2;
        if (a <= 0f) {
            return 0;
        }
        float k1 = a1 * (1f - a2) / a;
        float k2 = a2 / a;
        int r = Math.round(((below >> 16) & 255) * k1 + ((above >> 16) & 255) * k2);
        int g = Math.round(((below >> 8) & 255) * k1 + ((above >> 8) & 255) * k2);
        int b = Math.round((below & 255) * k1 + (above & 255) * k2);
        return (Math.round(a * 255f) << 24) | (Math.min(255, r) << 16) | (Math.min(255, g) << 8) | Math.min(255, b);
    }

    /** Builds every gradient and every static path for this view size. Never runs per frame. */
    private void ensureScene(float w, float h) {
        if (warmG == null) {
            warmG = radial(0xFFFFC870);
            hotG = radial(0xFFFFF0C0);
            coolG = radial(0xFF8FD8FF);
            redG = radial(0xFFFF6A5A);
            panelG = new LinearGradient(0, dp(66f), 0, dp(124f), 0xF51A273C, 0xF00C1320, Shader.TileMode.CLAMP);
        }
        if (w == sceneW && h == sceneH) {
            return;
        }
        sceneW = w;
        sceneH = h;
        farG = new LinearGradient(0, h * 0.40f, 0, h * 0.62f, new int[] {0xFF1D2D50, 0xFF111C38, 0xFF0C1630},
                new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
        hillG = new LinearGradient(0, h * 0.46f, 0, h, new int[] {0xFF17253F, 0xFF0C1629, 0xFF070D1B},
                new float[] {0f, 0.3f, 1f}, Shader.TileMode.CLAMP);
        waterG = new LinearGradient(0, h * 0.90f, 0, h, new int[] {0xFF1E4466, 0xFF102B45, 0xFF061424},
                new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP);

        // 3.27.0: the mill is the hero. The wheel is ~225 dp across (it was 80) and the generator
        // house behind it has a dynamo hall you can see into; the line leaves from a pole on its roof.
        // Round 2: measured 188 px across on screen in round 1 and still read small; now ~225 px.
        wheelR = dp(106f);
        wheelX = w * 0.092f;
        wheelY = h * 0.90f - wheelR - dp(2f);
        genX0 = wheelX + wheelR * 0.3f;
        genX1 = w * 0.222f;
        genGround = h * 0.885f;
        genWallTop = h * 0.70f;
        genPeakY = h * 0.70f - dp(56f);
        float gcx = (genX0 + genX1) / 2f;
        dynX = (wheelX + wheelR + genX1) / 2f - dp(4f);
        dynY = genWallTop + (genGround - genWallTop) * 0.46f;
        insX = genX1 - dp(30f);
        float roofAtIns = genPeakY + (insX - gcx) / (genX1 + dp(8f) - gcx) * (genWallTop - genPeakY);
        insY = roofAtIns - dp(46f);
        // The battery bank on the hill above the mill, its mast beside it.
        batX0 = w * 0.018f;
        batTop = h * 0.512f - dp(50f);
        mastX = batX0 + 4 * dp(35f) + dp(14f);
        mastTop = h * 0.25f;
        lineY0 = h * 0.48f;
        pkSpeed = dp(1350f);
        pkDecay = dp(560f);
        // The railway behind the town: out of a tunnel by the mill, catenary overhead.
        portalX = w * 0.235f;
        trackPath.rewind();
        trackPath.moveTo(portalX, trackY(portalX, w, h));
        trackPath.lineTo(w + dp(4f), trackY(w + dp(4f), w, h));
        for (float x = portalX + dp(8f); x < w; x += dp(15f)) {
            float y = trackY(x, w, h);
            trackPath.moveTo(x, y - dp(1f));
            trackPath.lineTo(x - dp(2f), y + dp(4f));
        }
        catPath.rewind();
        catPath.moveTo(portalX, trackY(portalX, w, h) - dp(52f));
        catPath.lineTo(w + dp(4f), trackY(w + dp(4f), w, h) - dp(52f));
        for (float x = portalX + dp(120f); x < w; x += dp(190f)) {
            float y = trackY(x, w, h);
            catPath.moveTo(x, y + dp(2f));
            catPath.lineTo(x, y - dp(60f));
            catPath.moveTo(x - dp(12f), y - dp(52f));
            catPath.lineTo(x + dp(2f), y - dp(58f));
        }

        // The route: insulator, the pylons, then on past the right edge to the next valley.
        rN = 0;
        rX[rN] = insX;
        rY[rN++] = insY;
        for (float px : PYLON_X) {
            rX[rN] = px * w;
            rY[rN++] = lineAt(px * w, w, h);
        }
        rX[rN] = w + dp(40f);
        rY[rN++] = lineAt(w + dp(40f), w, h);
        rCum[0] = 0f;
        for (int i = 0; i < rN - 1; i++) {
            float len = (float) Math.hypot(rX[i + 1] - rX[i], rY[i + 1] - rY[i]);
            rSag[i] = len * (i == 0 ? 0.02f : 0.035f);
            rCum[i + 1] = rCum[i] + len;
        }
        wirePath.rewind();
        wirePath.moveTo(rX[0], rY[0]);
        for (int i = 0; i < rN - 1; i++) {
            wirePath.quadTo((rX[i] + rX[i + 1]) / 2f, (rY[i] + rY[i + 1]) / 2f + 2f * rSag[i], rX[i + 1], rY[i + 1]);
        }
        // Earth wire over the pylon peaks, and the lattice towers themselves.
        earthPath.rewind();
        pylonPath.rewind();
        float peakUp = dp(15f);
        earthPath.moveTo(rX[1], rY[1] - peakUp);
        for (int i = 1; i < rN - 1; i++) {
            earthPath.quadTo((rX[i] + rX[i + 1]) / 2f, (rY[i] + rY[i + 1]) / 2f - peakUp + 1.6f * rSag[i],
                    rX[i + 1], rY[i + 1] - peakUp);
        }
        for (int i = 1; i < rN - 1; i++) {
            float x = rX[i];
            float arm = rY[i];
            float peak = arm - peakUp;
            float base = Math.max(arm + dp(42f), hillY(x, h) + dp(30f));
            float wb = dp(9f);
            float wt = dp(3.5f);
            pylonPath.moveTo(x - wb, base);
            pylonPath.lineTo(x - wt, arm);
            pylonPath.lineTo(x, peak);
            pylonPath.lineTo(x + wt, arm);
            pylonPath.lineTo(x + wb, base);
            pylonPath.moveTo(x - dp(13f), arm - dp(2f));
            pylonPath.lineTo(x + dp(13f), arm - dp(2f));
            pylonPath.moveTo(x - dp(8f), peak + dp(5f));
            pylonPath.lineTo(x + dp(8f), peak + dp(5f));
            for (int p = 0; p < 3; p++) {
                float y0 = base + (arm - base) * p / 3f;
                float y1 = base + (arm - base) * (p + 1) / 3f;
                float h0 = wb + (wt - wb) * p / 3f;
                float h1 = wb + (wt - wb) * (p + 1) / 3f;
                pylonPath.moveTo(x - h0, y0);
                pylonPath.lineTo(x + h1, y1);
                pylonPath.moveTo(x + h0, y0);
                pylonPath.lineTo(x - h1, y1);
            }
        }

        // Pines along the near crest, kept clear of the hamlets on the far ridge behind it.
        treePath.rewind();
        float step = dp(21f);
        for (int n = 0; n * step < w + step; n++) {
            int v = mix(n + 977);
            if ((v & 3) == 0) {
                continue;
            }
            float x = n * step + (((v >>> 9) & 7) - 3.5f) * dp(1.5f);
            boolean clear = true;
            for (float nx : NEIGHBOUR_X) {
                if (Math.abs(x - nx * w) < w * 0.075f) {
                    clear = false;
                }
            }
            if (!clear) {
                continue;
            }
            float ht = dp(10f) + ((v >>> 4) & 15) / 15f * dp(14f);
            float base = hillY(x, h) + dp(5f);
            treePath.moveTo(x, base - ht);
            treePath.lineTo(x + ht * 0.24f, base - ht * 0.45f);
            treePath.lineTo(x - ht * 0.24f, base - ht * 0.45f);
            treePath.close();
            treePath.moveTo(x, base - ht * 0.72f);
            treePath.lineTo(x + ht * 0.36f, base);
            treePath.lineTo(x - ht * 0.36f, base);
            treePath.close();
        }

        // Reeds at the water's edge, sparse, and nowhere near the mill race.
        reedPath.rewind();
        float rstep = dp(17f);
        float by = h * 0.90f + dp(3f);
        for (int n = 0; n * rstep < w; n++) {
            int v = mix(n + 4421);
            float x = n * rstep;
            if ((v & 3) != 0 || (x > w * 0.04f && x < w * 0.22f)) {
                continue;
            }
            for (int b = -1; b <= 1; b++) {
                float lean = b * dp(3f) + (((v >>> (6 + 2 * (b + 1))) & 3) - 1.5f) * dp(1f);
                float len = dp(9f) + ((v >>> (12 + 3 * (b + 1))) & 7) * dp(1.6f);
                reedPath.moveTo(x + b * dp(2f), by);
                reedPath.lineTo(x + b * dp(2f) + lean, by - len);
            }
        }

        // 3.29.0: the still scenery for this size. The crest swings 13 dp each way of 0.425 h.
        int farTop = (int) Math.floor(h * 0.425f - dp(13f) - dp(1.4f) - 2f);
        int farBottom = (int) Math.ceil(h * 0.425f + dp(13f) + dp(1.4f) + 2f);
        farBand = bake(0, farTop, (int) Math.ceil(w + dp(50f)) + 1, farBottom, false,
                cv -> paintFarRidge(cv, w, h));
        farFillTop = farBottom - 1; // one row under the band's last (solid) row
        hillBand = null;            // baked on first draw, once the season is known
        bakeWire();
    }

    /**
     * 3.27.0: the mill is the hero of the screen, because the rower is the power station. A big
     * overshot wheel turning at the paddle's real rate (geared down so it can be read), the race
     * pouring onto it and churning out below, and the generator house behind it with a dynamo hall
     * you can see into. At every catch the dynamo flares, arcs crackle round its rotor, the
     * insulator sparks and a surge leaves on the line ({@link #launchPacket}). Its glow follows
     * supply against demand, so meeting demand looks warm and steady and a shortfall looks starved.
     */
    private void drawMill(Canvas c, float w, float h, float level, boolean discharging, float juice) {
        double t = sessionSeconds;
        float wx = wheelX;
        float wy = wheelY;
        float wr = wheelR;
        float waterTop = h * 0.90f;
        float spd = Math.max(0f, Math.min(1.3f, wheelRate / WHEEL_REV));
        float wet = Math.min(1f, 0.15f + 0.85f * spd);
        float gx0 = genX0;
        float gx1 = genX1;
        float gcx = (gx0 + gx1) / 2f;
        float power = Math.max(0f, Math.min(1.15f, level * volt));
        float sp = strokePhase();
        boolean short_ = juice < 1f;

        // The hum: a glow round the house that follows the power going out, flaring at the catch.
        soft(c, discharging ? coolG : hotG, dynX, dynY, dp(270f), dp(200f),
                0.05f + 0.26f * power + 0.5f * genKick);

        // The generator house: stone walls, courses, a slate roof.
        paint.setColor(0xFF353C4A);
        c.drawRect(gx0, genWallTop, gx1, genGround, paint);
        paint.setColor(0x26A8C4E8); // moonlit corner
        c.drawRect(gx1 - dp(6f), genWallTop, gx1, genGround, paint);
        paint.setColor(0x30000000);
        for (float y = genWallTop + dp(12f); y < genGround - dp(2f); y += dp(12f)) {
            c.drawRect(gx0, y, gx1, y + dp(1.2f), paint);
        }
        path.rewind();
        path.moveTo(gx0 - dp(8f), genWallTop);
        path.lineTo(gcx, genPeakY);
        path.lineTo(gx1 + dp(8f), genWallTop);
        path.close();
        paint.setColor(0xFF232A38);
        c.drawPath(path, paint);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0x60A8C4E8);
        c.drawLine(gcx, genPeakY, gx1 + dp(8f), genWallTop, paint);

        // The dynamo hall: a tall arched window full of light, the dynamo turning inside it.
        float hw = dp(46f);
        float wtop = dynY - dp(54f);
        float wbot = dynY + dp(50f);
        int glass = mixColor(0xFF121822, discharging ? 0xFFBFEFFF : short_ ? 0xFFE0A060 : 0xFFFFDA8A,
                0.12f + 0.8f * Math.min(1f, power));
        glass = mixColor(glass, 0xFFFFFCF0, genKick * 0.7f);
        paint.setColor(0xFF1A1E28);
        c.drawCircle(dynX, wtop + hw, hw + dp(5f), paint);
        c.drawRect(dynX - hw - dp(5f), wtop + hw, dynX + hw + dp(5f), wbot + dp(5f), paint);
        paint.setColor(glass);
        c.drawCircle(dynX, wtop + hw, hw, paint);
        c.drawRect(dynX - hw, wtop + hw, dynX + hw, wbot, paint);
        // The dynamo: stator ring, then a six-pole rotor geared up 3:1 from the wheel.
        float dcy = dynY + dp(8f);
        float dr = dp(32f);
        paint.setColor(0xFF2A2F3A);
        c.drawCircle(dynX, dcy, dr, paint);
        paint.setColor(0xFF10141C);
        c.drawCircle(dynX, dcy, dr * 0.8f, paint);
        int coil = mixColor(0xFF5A3A20, 0xFFFFB866, Math.min(1f, power + genKick * 0.6f));
        paint.setStrokeWidth(dp(7f));
        paint.setColor(coil);
        float da = wheel * 3f;
        for (int p = 0; p < 6; p++) {
            double a = da + p * Math.PI / 3;
            float ca = (float) Math.cos(a);
            float sa = (float) Math.sin(a);
            c.drawLine(dynX + ca * dr * 0.2f, dcy + sa * dr * 0.2f, dynX + ca * dr * 0.66f, dcy + sa * dr * 0.66f, paint);
        }
        paint.setColor(0xFF8A93A6);
        c.drawCircle(dynX, dcy, dp(6f), paint);
        // Arcs round the rotor through the drive, more and brighter the harder the stroke lands.
        float arcs = Math.max(sp, genKick) * Math.min(1f, 0.3f + power);
        if (arcs > 0.12f) {
            paint.setStrokeWidth(dp(2f));
            paint.setColor(alpha(Math.min(1f, arcs * 1.3f), discharging ? 0xBFEFFF : 0xF4F8FF));
            int seed = (int) (t * 24);
            int nArc = 1 + (int) (arcs * 3);
            for (int k = 0; k < nArc; k++) {
                int v = mix(seed * 7 + k);
                double a = (v & 1023) / 1023.0 * Math.PI * 2;
                float ca = (float) Math.cos(a);
                float sa = (float) Math.sin(a);
                float jx = (((v >>> 10) & 15) - 7.5f) * dp(0.8f);
                float jy = (((v >>> 14) & 15) - 7.5f) * dp(0.8f);
                float ax = dynX + ca * dr * 0.66f;
                float ay = dcy + sa * dr * 0.66f;
                float mxp = dynX + ca * dr * 0.85f + jx;
                float myp = dcy + sa * dr * 0.85f + jy;
                c.drawLine(ax, ay, mxp, myp, paint);
                c.drawLine(mxp, myp, dynX + ca * dr * 1.08f - jy, dcy + sa * dr * 1.08f + jx, paint);
            }
        }
        // Glazing bars over it all, and the light spilling out of the hall.
        paint.setColor(0xFF1A1E28);
        paint.setStrokeWidth(dp(2.4f));
        c.drawLine(dynX, wtop, dynX, wbot, paint);
        c.drawLine(dynX - hw, dynY - dp(20f), dynX + hw, dynY - dp(20f), paint);
        soft(c, discharging ? coolG : warmG, dynX, dynY, dp(96f), dp(96f), 0.15f + 0.45f * power + 0.55f * genKick);
        // The door.
        paint.setColor(0xFF1E222C);
        c.drawRect(gx1 - dp(4f) - dp(12f), genGround - dp(36f), gx1 - dp(4f), genGround, paint);

        // The pole on the roof the line leaves from, its insulators arcing at the catch and in surplus.
        float roofAtIns = insY + dp(46f);
        paint.setColor(0xFF4A5468);
        c.drawRect(insX - dp(2f), insY, insX + dp(2f), roofAtIns, paint);
        c.drawRect(insX - dp(14f), insY + dp(6f), insX + dp(14f), insY + dp(9f), paint);
        paint.setColor(0xFFB8C0CC);
        c.drawCircle(insX - dp(11f), insY + dp(4f), dp(3f), paint);
        c.drawCircle(insX + dp(11f), insY + dp(4f), dp(3f), paint);
        c.drawCircle(insX, insY, dp(3f), paint);
        if (genKick > 0.3f || (juice > 1.15f && ((int) (t * 14)) % 3 == 0)) {
            int v = mix((int) (t * 30));
            paint.setStrokeWidth(dp(2f));
            paint.setColor(discharging ? 0xFFBFEFFF : 0xFFFFF4C8);
            float ax = insX + (((v >>> 3) & 7) - 3.5f) * dp(3f);
            float ay = insY - dp(12f);
            c.drawLine(insX, insY, ax, ay, paint);
            c.drawLine(ax, ay, ax + (((v >>> 7) & 7) - 3.5f) * dp(3f), ay - dp(10f), paint);
            soft(c, hotG, insX, insY, dp(26f), dp(26f), 0.5f + 0.5f * genKick);
        }
        // A status lamp on the gable: steady green when you meet demand, flashing red when short.
        boolean blink = short_ && ((int) (t * 3)) % 2 == 0;
        int lamp = level < 0.02f ? 0xFF3A4254 : short_ ? (blink ? 0xFFFF5A4A : 0xFF5A2A28) : 0xFF6AF0A0;
        if (level >= 0.02f && (!short_ || blink)) {
            soft(c, short_ ? redG : coolG, gcx, genPeakY + dp(14f), dp(20f), dp(20f), 0.8f);
        }
        paint.setColor(lamp);
        c.drawCircle(gcx, genPeakY + dp(14f), dp(4.5f), paint);

        // Stone pier under the axle, standing in the river, and the shaft into the house.
        paint.setColor(0xFF1A202C);
        path.rewind();
        path.moveTo(wx - dp(14f), wy);
        path.lineTo(wx + dp(14f), wy);
        path.lineTo(wx + dp(24f), waterTop + dp(8f));
        path.lineTo(wx - dp(24f), waterTop + dp(8f));
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFF4A5468);
        c.drawRect(wx, wy - dp(4f), gx0 + dp(20f), wy + dp(4f), paint);

        // The flume on its trestle, carrying the race in from upstream, glinting as it runs.
        float fy = wy - wr - dp(20f);
        float fEnd = wx + dp(8f);
        paint.setColor(0xFF2A2219);
        paint.setStrokeWidth(dp(4f));
        c.drawLine(wx - wr * 0.7f, fy + dp(10f), wx - wr * 0.85f, waterTop, paint);
        c.drawLine(dp(20f), fy + dp(10f), dp(12f), waterTop, paint);
        float brace = (fy + waterTop) / 2f;
        c.drawLine(dp(16f), brace, wx - wr * 0.78f, brace, paint);
        paint.setColor(0xFF4A3A28);
        c.drawRect(-dp(2f), fy, fEnd, fy + dp(12f), paint);
        paint.setColor(alpha(0.8f * wet, 0x3C7FB0));
        c.drawRect(-dp(2f), fy - dp(4f), fEnd, fy + dp(1f), paint);
        paint.setColor(0x40FFE6B0);
        c.drawRect(-dp(2f), fy + dp(1f), fEnd, fy + dp(2.6f), paint);
        paint.setColor(alpha(0.75f * wet, 0xCFE8FF));
        float run = fEnd + dp(2f);
        for (int g = 0; g < 7; g++) {
            float gx = ((g * dp(37f) + wheel * dp(44f)) % run + run) % run;
            c.drawRect(gx, fy - dp(3.5f), gx + dp(12f), fy - dp(1.5f), paint);
        }
        // The race pouring onto the wheel, thicker the faster it runs.
        float lx = wx + wr * 0.38f;
        float ly = wy - wr * 0.93f;
        paint.setStrokeWidth(dp(5f) + dp(7f) * wet);
        paint.setColor(alpha(0.7f * wet, 0x6FB8E8));
        c.drawLine(fEnd, fy - dp(1f), lx, ly, paint);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(alpha(0.6f * wet, 0xE8F6FF));
        c.drawLine(fEnd, fy - dp(3f), lx + dp(2f), ly - dp(2f), paint);

        // The wheel: sixteen buckets, two rims, eight spokes, turning clockwise so the right side
        // falls full of water.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(9f));
        paint.setColor(0xFF4A3826);
        for (int b = 0; b < 16; b++) {
            double a = wheel + b * Math.PI / 8;
            float ca = (float) Math.cos(a);
            float sa = (float) Math.sin(a);
            c.drawLine(wx + ca * wr * 0.70f, wy + sa * wr * 0.70f, wx + ca * wr * 1.06f, wy + sa * wr * 1.06f, paint);
        }
        paint.setColor(0xFF6E5638);
        paint.setStrokeWidth(dp(7f));
        c.drawCircle(wx, wy, wr, paint);
        paint.setColor(0xFF5A4630);
        paint.setStrokeWidth(dp(5f));
        c.drawCircle(wx, wy, wr * 0.70f, paint);
        paint.setColor(0xFF6E5638);
        paint.setStrokeWidth(dp(6f));
        for (int s = 0; s < 8; s++) {
            double a = wheel + s * Math.PI / 4 + Math.PI / 16;
            c.drawLine(wx, wy, wx + (float) Math.cos(a) * wr * 0.70f, wy + (float) Math.sin(a) * wr * 0.70f, paint);
        }
        arcR.set(wx - wr, wy - wr, wx + wr, wy + wr);
        paint.setColor(0x66FFE6B0);
        paint.setStrokeWidth(dp(2.4f));
        c.drawArc(arcR, -80f, 70f, false, paint);
        // Warm light from the dynamo hall on the wheel's right-hand rim.
        if (power > 0.05f) {
            paint.setColor(alpha(0.25f * power + 0.4f * genKick, 0xFFC870));
            paint.setStrokeWidth(dp(4f));
            c.drawArc(arcR, -20f, 60f, false, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(0.85f * wet, 0x5FA8DA));
        for (int b = 0; b < 16; b++) {
            double a = wheel + b * Math.PI / 8 + Math.PI / 16;
            float ca = (float) Math.cos(a);
            float sa = (float) Math.sin(a);
            if (ca > 0.1f) {
                c.drawCircle(wx + ca * wr * 0.88f, wy + sa * wr * 0.88f, dp(5.5f), paint);
            }
        }
        paint.setColor(0xFF22262F);
        c.drawCircle(wx, wy, dp(16f), paint);
        paint.setColor(0xFF8A93A6);
        c.drawCircle(wx - dp(4f), wy - dp(4f), dp(4.5f), paint);

        // Water spilling off the right-hand buckets, the churn where it lands, and the tailrace.
        float sx = wx + wr * 0.55f;
        float sy = wy + wr * 0.6f;
        paint.setStrokeWidth(dp(3f));
        for (int k = 0; k < 6; k++) {
            float p = (float) ((t * (1.4 + 2.0 * spd) + k / 6.0) % 1.0);
            float y0 = sy + p * (waterTop - sy);
            paint.setColor(alpha(0.75f * wet * (1f - p * 0.5f), 0x9FD0F0));
            c.drawLine(sx + k * dp(5f), y0, sx + k * dp(5f) + dp(2f), Math.min(waterTop, y0 + dp(16f)), paint);
        }
        soft(c, coolG, wx + wr * 0.35f, waterTop + dp(4f), dp(120f), dp(20f), 0.3f * wet + 0.4f * genKick);
        paint.setColor(alpha(0.65f * wet, 0xE8F4FF));
        for (int k = 0; k < 6; k++) {
            float fw = dp(10f) + (float) Math.abs(Math.sin(t * (4 + 4 * spd) + k * 2)) * dp(16f) * wet;
            float fx0 = wx - wr * 0.2f + k * dp(22f);
            c.drawOval(fx0 - fw, waterTop - dp(2f), fx0 + fw, waterTop + dp(5f), paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        for (int k = 0; k < 4; k++) {
            float f = (float) ((t * (0.25 + 0.6 * spd) + k / 4.0) % 1.0);
            float rx = wx + wr * 0.6f + f * dp(300f);
            float rw = dp(20f) + f * dp(50f);
            paint.setColor(alpha(0.5f * wet * (1f - f), 0xBFE0FF));
            arcR.set(rx - rw, waterTop + dp(6f) + f * dp(10f), rx + rw, waterTop + dp(14f) + f * dp(14f));
            c.drawOval(arcR, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * The valley line: lattice pylons, an earth wire, and the conductor carrying current from the
     * generator to the town as bright pulses. Speed and brightness follow your supply; they run red
     * when you are under demand, and cyan pulses are the bank's share while it discharges.
     */
    private void drawPowerLine(Canvas c, float level, boolean shortfall, float juice) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0xFF36445F);
        paint.setStrokeWidth(dp(1.7f));
        c.drawPath(pylonPath, paint);
        paint.setColor(0xFF2A364E);
        paint.setStrokeWidth(dp(1.2f));
        c.drawPath(earthPath, paint);
        paint.setColor(0xFF34405A);
        paint.setStrokeWidth(dp(2.2f));
        c.drawPath(wirePath, paint);
        int rgb = shortfall ? 0xF0655D : 0xF5C518;
        if (level > 0.03f) {
            // The line itself hums: a faint wide glow and a brighter core, both with your watts,
            // and both swelling through the drive (3.27.0) so the whole line breathes with you.
            // 3.29.0: both are baked at their resting and swollen widths and faded across
            // (fadeWire), where the whole route used to be re-stroked at a new width each frame.
            float drive = Math.max(strokePhase(), genKick);
            float swell = Math.max(0f, Math.min(1f, drive));
            fadeWire(c, wireGlowLo, wireGlowHi, Math.max(0f, Math.min(1f, (0.12f + 0.12f * drive) * level)),
                    swell, rgb);
            fadeWire(c, wireCoreLo, wireCoreHi, Math.max(0f, Math.min(1f, (0.5f + 0.4f * drive) * level)),
                    swell, rgb);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF8A93A6);
        for (int i = 1; i < rN - 1; i++) {
            c.drawCircle(rX[i] - dp(13f), rY[i] - dp(1f), dp(1.8f), paint);
            c.drawCircle(rX[i] + dp(13f), rY[i] - dp(1f), dp(1.8f), paint);
        }

        float total = rCum[rN - 1];
        float bankShare = gridSupply > 1f ? Math.min(1f, boostW / gridSupply) : 0f;
        float a = 0.18f + 0.82f * level;
        float surplus = Math.max(0f, Math.min(1f, juice - 1f));
        float r = dp(11f) * (1f + 0.6f * surplus);
        double base = flow * 0.07;
        paint.setStrokeWidth(dp(3f));
        for (int d = 0; d < PULSES; d++) {
            float u = (float) ((((base + d / (double) PULSES) % 1.0) + 1.0) % 1.0) * total;
            boolean fromBank = !shortfall && ((d * 5) % PULSES) < bankShare * PULSES;
            RadialGradient g = shortfall ? redG : fromBank ? coolG : hotG;
            int core = shortfall ? 0xFFB0A8 : fromBank ? 0xD8F6FF : 0xFFF6D8;
            routePoint(Math.max(0f, u - dp(38f)));
            float tx = ptX;
            float ty = ptY;
            routePoint(u);
            paint.setColor(alpha(0.55f * a, core));
            c.drawLine(tx, ty, ptX, ptY, paint);
            soft(c, g, ptX, ptY, r, r, a * 0.8f);
            paint.setColor(alpha(a, core));
            c.drawCircle(ptX, ptY, dp(2.4f), paint);
        }

        // The surges: one leaves the mill at every catch and races the length of the line, a
        // bright head with a tail behind it, sized by supply against demand.
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int p = 0; p < MAX_PACKETS; p++) {
            float str = pkStr[p];
            float u = pkU[p];
            if (str <= 0f || u > total) {
                continue;
            }
            RadialGradient g = pkShort[p] ? redG : pkBank[p] ? coolG : hotG;
            int core = pkShort[p] ? 0xFFC8C0 : pkBank[p] ? 0xE0F8FF : 0xFFFAE6;
            routePoint(u);
            float hx = ptX;
            float hy = ptY;
            float px = hx;
            float py = hy;
            for (int k = 1; k <= 8; k++) {
                float uu = u - k * dp(20f);
                if (uu <= 0f) {
                    break;
                }
                routePoint(uu);
                float f = 1f - k / 9f;
                paint.setStrokeWidth((dp(3f) + dp(5f) * str) * f);
                paint.setColor(alpha(Math.min(1f, 0.85f * str) * f, core));
                c.drawLine(px, py, ptX, ptY, paint);
                px = ptX;
                py = ptY;
            }
            float rr = dp(18f) + dp(30f) * str;
            soft(c, g, hx, hy, rr, rr, Math.min(1f, 0.6f + 0.4f * str));
            soft(c, hotG, hx, hy, rr * 0.45f, rr * 0.45f, Math.min(1f, str));
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(hx, hy, dp(3f) + dp(2.5f) * str, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    /** A surge leaves the generator: at every catch, sized by what you are supplying against demand. */
    private void launchPacket(float str, boolean isShort, boolean isBank) {
        int slot = 0;
        float far = -1f;
        for (int p = 0; p < MAX_PACKETS; p++) {
            if (pkStr[p] <= 0f) {
                slot = p;
                far = Float.MAX_VALUE;
                break;
            }
            if (pkU[p] > far) {
                far = pkU[p];
                slot = p;
            }
        }
        pkStr[slot] = str;
        pkU[slot] = 0f;
        pkX[slot] = insX;
        pkShort[slot] = isShort;
        pkBank[slot] = isBank;
    }

    /** Advances the surges and records where each head is, for the town to light up behind it. */
    private void stepPackets(float dt, float w) {
        float total = rCum[rN - 1];
        for (int p = 0; p < MAX_PACKETS; p++) {
            if (pkStr[p] <= 0f) {
                continue;
            }
            pkU[p] += pkSpeed * dt;
            if (pkShort[p]) {
                pkStr[p] *= (float) Math.exp(-dt * 0.9); // a weak surge runs out along the line
            }
            if (pkU[p] <= total) {
                routePoint(pkU[p]);
                pkX[p] = ptX;
            } else {
                pkX[p] = rX[rN - 1] + (pkU[p] - total);
            }
            if (pkX[p] > w + pkDecay * 3f || pkStr[p] < 0.03f) {
                pkStr[p] = 0f;
            }
        }
    }

    /**
     * How hard the surges are lighting the point (x, y) right now: each one flares a point once its
     * head has passed it (lower in the valley a little later, so the light cascades down the
     * streets), fading over ~0.4 s.
     */
    private float kickAt(float x, float y) {
        float trig = x + Math.max(0f, y - lineY0) * 0.45f;
        float k = 0f;
        for (int p = 0; p < MAX_PACKETS; p++) {
            float str = pkStr[p];
            if (str <= 0f) {
                continue;
            }
            float d = pkX[p] - trig;
            if (d > 0f && d < pkDecay * 3f) {
                k = Math.max(k, str * (float) Math.exp(-d / pkDecay));
            }
        }
        return Math.min(1.2f, k);
    }

    /** Spur lines from the valley line up to every connected town, current climbing them. */
    private void drawSpurs(Canvas c, float w, float h, int spill, float level) {
        for (int k = 0; k < townsConnected; k++) {
            int litHere = Math.max(0, Math.min(NEIGH_HOUSES, spill - k * NEIGH_HOUSES));
            float cx = w * NEIGHBOUR_X[k];
            float baseY = farHillY(cx, h) + dp(20f);
            float lineY = conductorY(cx, h);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xFF34405A);
            paint.setStrokeWidth(dp(1.8f));
            c.drawLine(cx, baseY, cx, lineY, paint);
            paint.setStrokeWidth(dp(1.6f));
            paint.setColor(0xFF36445F);
            c.drawLine(cx - dp(7f), lineY, cx, lineY - dp(16f), paint);
            c.drawLine(cx + dp(7f), lineY, cx, lineY - dp(16f), paint);
            c.drawLine(cx - dp(5f), baseY + dp(10f), cx, baseY - dp(2f), paint);
            c.drawLine(cx + dp(5f), baseY + dp(10f), cx, baseY - dp(2f), paint);
            paint.setStyle(Paint.Style.FILL);
            float a = litHere > 0 ? Math.min(1f, 0.3f + 0.6f * level + 0.5f * kickAt(cx, lineY)) : 0.2f;
            for (int d = 0; d < 4; d++) {
                float f = (float) (((townFlow + d / 4f) % 1.0 + 1.0) % 1.0);
                float py = lineY - f * (lineY - baseY);
                if (litHere > 0) {
                    soft(c, hotG, cx, py, dp(9f), dp(9f), a);
                }
                paint.setColor(litHere > 0 ? alpha(a + 0.1f, 0xFFF0C0) : 0xFF6A7488);
                c.drawCircle(cx, py, dp(2f), paint);
            }
        }
    }

    /** The lit town, the mill window and the moon, broken up in the river. */
    private void drawReflections(Canvas c, float w, float h, float share, float level) {
        double t = sessionSeconds;
        float top = h * 0.90f;
        soft(c, coolG, w * 0.82f, top + dp(16f), dp(96f), dp(14f), 0.22f * (1f - stormVis * 0.7f));
        if (share > 0.01f) {
            soft(c, warmG, w * 0.6f, top + dp(8f), w * 0.36f, dp(26f), 0.28f * share);
        }
        java.util.Arrays.fill(reflBin, 0f);
        for (int i = 0; i < MAX_HOUSES; i++) {
            if (on[i] && rank[i] < houses) {
                int b = Math.min(REFL_BINS - 1, Math.max(0, (int) (houseX[i] * REFL_BINS)));
                reflBin[b] += 0.4f + (houseY[i] - 0.52f) * 2.2f;
            }
        }
        int gb = Math.min(REFL_BINS - 1, Math.max(0, (int) ((genX0 + genX1) / 2f / w * REFL_BINS)));
        reflBin[gb] += level * 1.5f;
        float bw = w / REFL_BINS;
        for (int b = 0; b < REFL_BINS; b++) {
            float v = reflBin[b];
            if (v < 0.05f) {
                continue;
            }
            float a = Math.min(1f, v / 2.5f);
            float x = (b + 0.5f) * bw;
            float lift = Math.min(1f, 0.3f + 0.7f * volt + 0.6f * kickAt(x, top));
            for (int k = 0; k < 4; k++) {
                float y = top + dp(7f) + k * dp(9f);
                float wob = (float) Math.sin(t * 1.7 + b * 1.3 + k * 2.1) * dp(4f);
                float len = (dp(10f) + dp(12f) * a) * (1f - k * 0.16f);
                float shimmer = 0.7f + 0.3f * (float) Math.sin(t * 3.1 + b * 0.7 + k);
                paint.setColor(alpha(0.8f * a * (1f - k * 0.2f) * shimmer * lift, 0xFFD27A));
                c.drawRect(x + wob - len / 2f, y, x + wob + len / 2f, y + dp(2.2f), paint);
            }
        }
    }

    /** A glossy top half on a filled bar or chip, so it reads as a lit surface, not a debug box. */
    private void gloss(Canvas c, float l, float t, float r, float b, float radius) {
        if (r - l < dp(6f)) {
            return;
        }
        paint.setColor(0x2EFFFFFF);
        c.drawRoundRect(l + dp(1f), t + dp(1f), r - dp(1f), t + (b - t) * 0.48f, radius, radius, paint);
    }

    /* ---------------- frame ---------------- */

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        ensureScene(w, h);
        int watts = status == null ? 0 : status.watts;
        supply += (watts - supply) * Math.min(1f, dt / 4f);
        // The bank, spent on the rower's own word. It drains DISCHARGE_DRAIN over DISCHARGE_SECONDS
        // and adds DISCHARGE_GAIN x typical power to the grid while it lasts.
        float boostTarget = 0f;
        if (dischargeLeft > 0f) {
            float take = Math.min(battery, dt * (DISCHARGE_DRAIN / DISCHARGE_SECONDS));
            battery -= take;
            dischargeLeft -= dt;
            if (battery <= 0.0005f) {
                battery = 0f;
                dischargeLeft = 0f;
            } else {
                boostTarget = (float) (profile.typicalWatts() * DISCHARGE_GAIN);
            }
        }
        boostW += (boostTarget - boostW) * Math.min(1f, dt / 0.5f);
        gridSupply = supply + boostW;
        double work = status == null ? -1 : status.meter.workJoules;
        if (lastWork >= 0 && work > lastWork) {
            double before = lifetimeJoules;
            double delta = work - lastWork;
            lifetimeJoules += delta;
            contractDone += delta;
            int grown = housesFor(lifetimeJoules);
            while (grown > houses) {
                int i = order[houses];
                bornAt[i] = (float) sessionSeconds;
                houses++;
                fx.burst(houseX[i] * w, houseY[i] * h - dp(10f), 18, dp(110f), 1.0f, dp(2.4f), 0xFFFFD27A, true);
                if (houses % 20 == 0) {
                    startFestival("THE TOWN REACHES " + houses + " HOMES");
                } else {
                    say("NEW HOUSE - THE TOWN HAS " + houses, 0xFFFFD27A);
                }
            }
            int up = storeysFor(lifetimeJoules);
            if (up > storeys) {
                storeys = up;
                say("A HOUSE GAINED A STOREY", 0xFFFFD27A);
            }
            for (int k = 0; k < LANDMARK_J.length; k++) {
                if (before < LANDMARK_J[k] && lifetimeJoules >= LANDMARK_J[k]) {
                    startFestival("NEW LANDMARK: " + LANDMARK[k]);
                }
            }
            for (int k = 0; k < NEIGHBOUR_J.length; k++) {
                if (before < NEIGHBOUR_J[k] && lifetimeJoules >= NEIGHBOUR_J[k]) {
                    say(NEIGHBOUR[k] + " IS ASKING TO JOIN THE GRID", BLUE);
                }
            }
        }
        lastWork = work;
        boolean rowing = isClockRunning();
        stepEvents(dt, rowing, w, h);
        stepContract(dt, rowing);
        float demand = demand();
        int homes = totalHomes();
        // The share of the grid lit follows supply over demand, so easy rowing lights part of it
        // and meeting demand lights it all. (Was all-or-nothing around the demand line.) The home
        // town fills first; whatever is left over runs out along the spur lines.
        float targetShare = Math.max(0f, Math.min(1f, gridSupply / demand));
        if (!rowing && gridSupply < 5) {
            targetShare = 0f;
        }
        if (darkTimer > 0f) {
            targetShare = 0f;
        }
        lit += (targetShare * homes - lit) * Math.min(1f, dt * (darkTimer > 0f ? 3f : 0.5f));
        // In a blackout the reserve decides how much of the lit town survives; the warning flickers,
        // and a peak you are not covering browns the whole valley out.
        float factor = 1f;
        if (phase == BLACKOUT && !blackoutFailed) {
            factor = 0.2f + 0.8f * reserve;
        } else if (phase == WARNING) {
            factor = ((int) (sessionSeconds * 9)) % 3 == 0 ? 0.6f : 1f;
        } else if (phase == PEAK && gridSupply < demand * 0.9f) {
            factor = ((int) (sessionSeconds * 7)) % 4 == 0 ? 0.6f : 1f;
        }
        int litCount = Math.round(lit * factor);
        int homeLit = Math.min(litCount, houses);
        if (rowing) {
            runSeconds += dt;
            litSeconds += dt * (litCount / (float) Math.max(1, homes));
        }
        // What the line is carrying: supply against the line it must hold right now.
        float need = phase == BLACKOUT || phase == WARNING ? blackoutNeed() : demand;
        float juice = gridSupply / Math.max(1f, need);
        float level = Math.max(0f, Math.min(1f, juice));
        boolean shortfall = gridSupply < need;
        boolean discharging = boostW > 1f;
        // 3.27.0: the wheel, the surges, the voltage, the weather and the traffic. Visual only.
        stepMotion(dt, w, h, rowing, juice, shortfall, discharging);
        flow += (gridSupply / 40f) * dt;
        turbine += dt * (status == null ? 6 : 6 + status.strokeRate * 1.2f) * (1 + stormVis * 1.5f);
        fx.step(dt, dp(60f));
        shake.step(dt);
        bannerTime = Math.max(0f, bannerTime - dt);
        float share = homes > 0 ? litCount / (float) homes : 0f;

        // Night sky, moon and stars.
        if (sky == null || skyH != h) {
            sky = new LinearGradient(0, 0, 0, h, 0xFF050B1E, 0xFF14213D, Shader.TileMode.CLAMP);
            skyH = h;
        }
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(sky);
        c.drawRect(0, 0, w, h, paint);
        paint.setShader(null);
        // The world shakes when lightning hits the mast; the HUD never does.
        c.save();
        c.translate(shake.dx, shake.dy);
        paint.setColor(0xCCFFFFFF);
        int starW = Math.max(1, (int) w);
        int starH = Math.max(1, (int) (h * 0.45f));
        for (int i = 0; i < 70; i++) {
            float twinkle = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 2 + i);
            paint.setAlpha((int) ((80 + 120 * twinkle) * (1 - stormVis)));
            c.drawCircle((i * 197) % starW, (i * 89) % starH, dp(1.1f), paint);
        }
        paint.setAlpha(255);
        // The moon: a wide cool halo, the old glow, and a few maria so it is not a flat disc.
        float mx = w * 0.82f;
        float my = h * 0.14f;
        soft(c, coolG, mx, my, dp(200f), dp(200f), 0.10f * (1f - stormVis));
        Fx.glow(c, mx, my, dp(80f), 0x44E9EEF5);
        paint.setColor(0xFFE9EEF5);
        c.drawCircle(mx, my, dp(26f), paint);
        paint.setColor(0x223A4A66);
        c.drawCircle(mx - dp(8f), my - dp(5f), dp(7f), paint);
        c.drawCircle(mx + dp(7f), my + dp(7f), dp(5f), paint);
        c.drawCircle(mx + dp(9f), my - dp(10f), dp(3.5f), paint);
        c.drawCircle(mx - dp(3f), my + dp(13f), dp(3f), paint);
        drawNightSky(c, w, h);
        drawStormSky(c, w, h);

        // The far ridge and the neighbouring towns on it, behind everything in the valley.
        drawFarRidge(c, w, h);
        int spill = Math.max(0, litCount - houses);
        for (int k = 0; k < NEIGHBOUR.length; k++) {
            boolean connected = k < townsConnected;
            // Every hamlet is drawn from the first session, dark and unwired. Hiding the locked
            // ones left the whole far ridge empty until 150 kJ of lifetime energy, so the feature
            // was invisible exactly when the rower needed a reason to row toward it.
            int litHere = connected
                    ? Math.max(0, Math.min(NEIGH_HOUSES, spill - k * NEIGH_HOUSES)) : 0;
            drawNeighbourTown(c, w, h, k, litHere, connected);
            joinFlash[k] = Math.max(0f, joinFlash[k] - dt);
        }
        // Mist lying in the valley between the ridges.
        soft(c, coolG, w * 0.5f, h * 0.475f, w * 0.62f, dp(34f), 0.12f);

        // Hills: lit at the crest by the moon, falling into shadow toward the river, with pines on
        // the crest and a moonlit rim along it, or in winter a dusting of snow. 3.29.0: crest,
        // pines and rim are baked (paintHills); under the band the hill is solid gradient.
        boolean winter = season() == WINTER;
        ensureHillBand(w, h, winter);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(hillG);
        if (hillBaseIsRect) {
            c.drawRect(0, hillFillTop, w, h, paint);
        } else {
            c.drawPath(hillBase, paint);
        }
        paint.setShader(null);
        drawBaked(c, hillBand, bmpPaint);
        paint.setStrokeWidth(dp(winter ? 3f : 1.5f)); // as the live rim left it
        drawLandmarks(c, w, h, homeLit);
        // 3.19.6: the right half of the tablet screen was bare. A wind farm turning with your rate
        // and an aurora when the town is fully lit; 3.27.0 added a train, a lit sign and traffic
        // that all run on the power you make.
        drawValleyLife(c, w, h, share);
        drawTrain(c, w, h, level);
        drawSign(c, w, h, level, share);
        drawRoad(c, w, h, level, share);

        // Which houses are lit, needed by the river's reflections before the houses are drawn.
        // A house exists once the town has grown to its place in the lighting order. When one comes
        // on (and was not just flickering) its rooms light one at a time.
        for (int i = 0; i < MAX_HOUSES; i++) {
            boolean nowOn = rank[i] < homeLit;
            if (nowOn && !on[i]) {
                if (houseOffAt[i] < 0f || sessionSeconds - houseOffAt[i] > 0.6) {
                    houseOnAt[i] = (float) sessionSeconds;
                }
            } else if (!nowOn && on[i]) {
                houseOffAt[i] = (float) sessionSeconds;
            }
            on[i] = nowOn;
        }

        // River: deep at the bottom, holding the sky's light at the bank, the town shining in it.
        float waterTop = h * 0.90f;
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(waterG);
        c.drawRect(0, waterTop, w, h, paint);
        paint.setShader(null);
        drawReflections(c, w, h, share, level);
        drawRiverLife(c, w, h);
        paint.setColor(0xFF09121D);
        c.drawRect(0, waterTop - dp(3f), w, waterTop + dp(1f), paint);
        paint.setColor(0x40A8C4E8);
        c.drawRect(0, waterTop + dp(1f), w, waterTop + dp(2f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xFF1E3240);
        c.drawPath(reedPath, paint);
        paint.setStyle(Paint.Style.FILL);
        drawMill(c, w, h, level, discharging, juice);
        drawBattery(c, w, h);
        drawDischarge(c, w, h);

        // The power line from the generator to the town, current pulsing along it.
        drawPowerLine(c, level, shortfall, juice);
        drawSpurs(c, w, h, spill, level);

        // Houses, far rows first.
        int season = season();
        for (int pass = 0; pass < MAX_HOUSES; pass++) {
            int i = order[MAX_HOUSES - 1 - pass];
            if (rank[i] >= houses) {
                continue;
            }
            float hx = houseX[i] * w;
            float hy = houseY[i] * h;
            float s = houseS[i] * dp(22f);
            boolean tall = rank[i] < storeys;
            int v = houseVar[i];
            float half = s * 0.5f * houseWide[i];
            float eave = half + s * 0.12f;
            float pitch = s * housePitch[i];
            float dx = -s * 0.34f;          // the side wall recedes up and to the left
            float dy = -s * 0.15f;
            float grow = bornAt[i] >= 0 ? Math.min(1f, (float) (sessionSeconds - bornAt[i]) / 1.2f) : 1f;
            // 3.27.0: a lit house sits on the grid's voltage and flares as each surge reaches it.
            float kick = 0f;
            float bright = 0f;
            if (on[i]) {
                // Capped at 1: round 1's 1.2-1.4 surges bloomed the whole town into one haze.
                kick = Math.min(1f, kickAt(hx, hy));
                float ramp = houseOnAt[i] >= 0f ? Math.min(1f, (float) (sessionSeconds - houseOnAt[i]) / 0.7f) : 1f;
                bright = Math.max(0.25f, Math.min(1.12f, volt)) * ramp;
                int wc = mixColor(0xFF8A6A30, WINDOW_LIT[v & 3], Math.min(1f, (bright - 0.25f) / 0.7f));
                curWin = mixColor(wc, 0xFFFFFFF4, kick);
            }
            // On the ground: a soft contact shadow and, when lit, a pool of window light.
            paint.setColor(0x50020610);
            c.drawOval(hx - half + dx - s * 0.1f, hy - s * 0.07f, hx + half + s * 0.18f, hy + s * 0.11f, paint);
            if (on[i]) {
                soft(c, warmG, hx, hy + s * 0.04f, s * 1.5f, s * 0.32f, 0.45f * bright + 0.15f * kick);
            }
            if (grow < 1f) {
                c.save();
                c.scale(1f, grow * (2f - grow), hx, hy); // rises out of the ground, easing in
            }
            float wallTop = hy - s * (tall ? 1.0f : 0.6f);
            float peakY = wallTop - pitch;
            int wallC = (on[i] ? WALL_LIT : WALL_DARK)[v % 3];
            int sideC = (on[i] ? SIDE_LIT : SIDE_DARK)[v % 3];
            int roofC = (on[i] ? ROOF_LIT : ROOF_DARK)[(v >>> 2) % 3];
            if (kick > 0.02f) {
                // The surge lights the house itself, not a haze round it, so each house stays legible.
                wallC = mixColor(wallC, 0xFF8C7458, 0.55f * kick);
                sideC = mixColor(sideC, 0xFF5A4A3A, 0.4f * kick);
                roofC = mixColor(roofC, 0xFF8A5A44, 0.35f * kick);
            }
            int roofSideC = winter ? (on[i] ? 0xFF98A3B8 : 0xFF7C879C)
                    : (on[i] ? ROOFSIDE_LIT : ROOFSIDE_DARK)[(v >>> 2) % 3];
            // The side wall, in shadow, then the long roof over it.
            path.rewind();
            path.moveTo(hx - half, hy);
            path.lineTo(hx - half, wallTop);
            path.lineTo(hx - half + dx, wallTop + dy);
            path.lineTo(hx - half + dx, hy + dy);
            path.close();
            paint.setColor(sideC);
            c.drawPath(path, paint);
            path.rewind();
            path.moveTo(hx, peakY);
            path.lineTo(hx - eave, wallTop + s * 0.02f);
            path.lineTo(hx - eave + dx, wallTop + s * 0.02f + dy);
            path.lineTo(hx + dx, peakY + dy);
            path.close();
            paint.setColor(roofSideC);
            c.drawPath(path, paint);
            if ((v & 16) != 0) {
                // A chimney through the long roof, smoking when someone is home and it is cold.
                float chx = hx - eave * 0.45f + dx * 0.5f;
                float chb = peakY + pitch * 0.45f + dy * 0.5f;
                paint.setColor(sideC);
                c.drawRect(chx - s * 0.06f, chb - pitch * 0.85f, chx + s * 0.06f, chb, paint);
                if (on[i] && season != SUMMER && (v & 32) != 0) {
                    for (int p = 0; p < 2; p++) {
                        float f = (float) (((sessionSeconds * 0.35 + i * 0.137 + p * 0.5) % 1.0));
                        paint.setColor(alpha(0.22f * (1f - f), 0x8A93A6));
                        c.drawCircle(chx + f * s * 0.5f, chb - pitch * 0.85f - f * s * 0.9f,
                                s * (0.07f + 0.12f * f), paint);
                    }
                }
            }
            // The gable end, facing the moon.
            paint.setColor(wallC);
            c.drawRect(hx - half, wallTop, hx + half, hy, paint);
            path.rewind();
            path.moveTo(hx - eave, wallTop);
            path.lineTo(hx, peakY);
            path.lineTo(hx + eave, wallTop);
            path.close();
            paint.setColor(roofC);
            c.drawPath(path, paint);
            paint.setStrokeWidth(Math.max(1f, s * 0.05f));
            paint.setColor(0x50A8C4E8); // moonlight on the right-hand slope and along the ridge
            c.drawLine(hx, peakY, hx + eave, wallTop, paint);
            paint.setColor(0x36A8C4E8);
            c.drawLine(hx, peakY, hx + dx, peakY + dy, paint);
            paint.setColor(on[i] ? 0xFF6A4A30 : 0xFF1A2030);
            c.drawRect(hx - s * 0.08f, hy - s * 0.28f, hx + s * 0.08f, hy, paint);   // door
            if (on[i]) {
                float flicker = 0.88f + 0.12f * (float) Math.sin(sessionSeconds * 3 + i);
                soft(c, warmG, hx, hy - s * 0.3f, s * 1.7f, s * 1.7f, (0.62f * bright + 0.12f * kick) * flicker);
            }
            float ww = s * 0.28f;
            float wh = s * 0.26f;
            float lx = hx - half + s * 0.08f;
            float rx = hx + half - s * 0.08f - ww;
            drawWindow(c, i, 0, lx, hy - s * 0.54f, ww, wh, on[i]);
            drawWindow(c, i, 1, rx, hy - s * 0.54f, ww, wh, on[i]);
            if (tall) {
                drawWindow(c, i, 2, lx, hy - s * 0.92f, ww, wh, on[i]);
                drawWindow(c, i, 3, rx, hy - s * 0.92f, ww, wh, on[i]);
            }
            if (on[i]) {
                // A street lamp beside every lit house, on the same supply as the house.
                float lampX = hx + eave + s * 0.12f;
                paint.setColor(0xFF8A93A6);
                c.drawRect(lampX - s * 0.02f, hy - s * 0.9f, lampX + s * 0.02f, hy, paint);
                soft(c, warmG, lampX, hy - s * 0.92f, s * 0.6f, s * 0.6f, 0.55f * bright + 0.2f * kick);
                paint.setColor(mixColor(0xFFB09060, 0xFFFFF2C0, Math.min(1f, bright + kick)));
                c.drawCircle(lampX, hy - s * 0.92f, s * 0.07f, paint);
            }
            decorateHouse(c, i, hx, hy, s, wallTop, eave, pitch, on[i]);
            if (grow < 1f) {
                c.restore();
            }
        }
        drawSeasonAir(c, w, h, share);
        drawFestival(c, w, h);
        drawConnectChip(c, w, h);
        drawRain(c, w, h);
        drawBolt(c);
        fx.draw(c);
        c.restore();
        if (flash > 0f) {
            paint.setColor(((int) (120 * flash) << 24) | 0xDDE8FF);
            c.drawRect(0, 0, w, h, paint);
        }
        if (phase == BLACKOUT && !blackoutFailed) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6);
            Fx.vignette(c, w, h, 0.35f + 0.35f * (1 - reserve) * pulse, 0x400505);
        } else if (darkTimer > 0f || (gridSupply < demand * 0.8f && rowing)) {
            Fx.vignette(c, w, h, 0.5f, 0x050510);
        }

        // HUD: supply against demand. The battery's contribution rides on top of your own watts.
        bold(c, Math.round(share * 100) + "% LIT", dp(18f), dp(40f), 30f, share > 0.8f ? ACCENT : share > 0.4f ? WARN : BAD, Paint.Align.LEFT);
        label(c, litCount + " of " + homes + " homes"
                        + (townsConnected > 0 ? " in " + (townsConnected + 1) + " towns" : "")
                        + "  ·  " + growthLine(),
                dp(18f), dp(58f), 10f, FAINT, Paint.Align.LEFT);
        float bx = w * 0.5f;
        float bw = w * 0.33f;
        float by = dp(26f);
        // Scale the bar off the STEADY demand, never off `need`. Scaling off need pinned the marker
        // at a fixed need/(need*1.6) = 62.5% of the bar, so the peak hour rescaled the bar under the
        // marker and the marker itself never moved - the one thing the peak is supposed to show.
        // Held steady, it sweeps out to ~90% at the top of the peak and comes back.
        float steady = homeDemand() * (1f + TOWN_DEMAND * townsConnected)
                * (phase == BLACKOUT || phase == WARNING ? 1.25f : 1f);
        float max = Math.max(steady * 1.6f, gridSupply * 1.1f);
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(bx, by, bx + bw, by + dp(14f), dp(7f), dp(7f), paint);
        if (boostW > 1f) {
            paint.setColor(0xFF6FD8FF);
            c.drawRoundRect(bx, by, bx + bw * Math.min(1f, gridSupply / max), by + dp(14f), dp(7f), dp(7f), paint);
        }
        paint.setColor(gridSupply >= need ? ACCENT : BAD);
        c.drawRoundRect(bx, by, bx + bw * Math.min(1f, supply / max), by + dp(14f), dp(7f), dp(7f), paint);
        gloss(c, bx, by, bx + bw * Math.min(1f, Math.max(supply, gridSupply) / max), by + dp(14f), dp(6f));
        float dx = bx + bw * Math.min(1f, need / max);
        paint.setColor(phase == BLACKOUT || phase == WARNING || phase == PEAK ? BAD : TEXT);
        c.drawRect(dx - dp(2f), by - dp(6f), dx + dp(2f), by + dp(20f), paint);
        label(c, Math.round(supply) + " W SUPPLY" + (boostW > 1f ? "  +" + Math.round(boostW) + " W BANK" : ""),
                bx, by + dp(32f), 10f, boostW > 1f ? 0xFF9FD8FF : TEXT, Paint.Align.LEFT);
        label(c, (phase == BLACKOUT || phase == WARNING ? "HOLD " : phase == PEAK ? "PEAK " : "DEMAND ")
                        + Math.round(need) + " W", dx, by - dp(10f), 9f,
                phase == BLACKOUT || phase == WARNING || phase == PEAK ? BAD : FAINT, Paint.Align.CENTER);

        // Season chip, top right: tap to preview the other seasons.
        float cw = dp(92f);
        seasonHit.set(w - cw - dp(12f), dp(14f), w - dp(12f), dp(42f));
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(seasonHit, dp(14f), dp(14f), paint);
        gloss(c, seasonHit.left, seasonHit.top, seasonHit.right, seasonHit.bottom, dp(12f));
        label(c, SEASON[season()] + (seasonOverride >= 0 ? " *" : ""), seasonHit.centerX(), seasonHit.centerY() + dp(4f), 11f, TEXT, Paint.Align.CENTER);
        label(c, heldTotal + " blackouts held", seasonHit.centerX(), seasonHit.bottom + dp(14f), 9f, FAINT, Paint.Align.CENTER);

        drawEventPanel(c, w, h, rowing);
        drawContractPanel(c, w, h);
        label(c, peaksCovered + " peaks covered  ·  " + festivals + " festivals",
                w - dp(20f), dp(138f), 9f, FAINT, Paint.Align.RIGHT);
        if (festival > 0f) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 4);
            bold(c, "FESTIVAL OF LIGHTS", w / 2f, h * 0.31f, 16f,
                    ((int) (120 + 135 * pulse) << 24) | 0xFFD27A, Paint.Align.CENTER);
        }

        if (bannerTime > 0f && banner != null) {
            int a = (int) (255 * Math.min(1f, bannerTime / 0.5f));
            bold(c, banner, w / 2f, h * 0.44f, 22f, (a << 24) | (bannerColor & 0xFFFFFF), Paint.Align.CENTER);
        }
        if (!rowing) {
            bold(c, "THE TOWN IS DARK - ROW TO LIGHT IT", w / 2f, h * 0.36f, 20f, WARN, Paint.Align.CENTER);
        }
    }

    /**
     * 3.27.0: everything that moves with the rower, stepped once a frame. None of it is read by the
     * game rules - lit share, demand, events, contracts and records are all computed before this.
     */
    private void stepMotion(float dt, float w, float h, boolean rowing, float juice, boolean shortfall,
            boolean discharging) {
        // The wheel turns at the paddle's real rate against this rower's own typical rate, geared
        // down to WHEEL_REV at typical so it can be read, and the drive-recovery swing exaggerated
        // (rate^1.8) so each stroke visibly drives it. It coasts down exactly as the paddle does.
        double pr = status == null ? 0 : status.meter.paddleRate;
        if (Double.isNaN(pr) || pr < 0) {
            pr = 0;
        }
        if (rowing && pr > 40) {
            paddleTypical = paddleTypical <= 0f ? (float) pr
                    : paddleTypical + ((float) pr - paddleTypical) * Math.min(1f, dt / 20f);
        }
        float ratio = paddleTypical > 0f ? (float) (pr / paddleTypical)
                : boat.value() / (float) Math.max(2.5, profile.typicalSpeed());
        ratio = Math.max(0f, Math.min(1.6f, ratio));
        float target = WHEEL_REV * (float) Math.pow(ratio, 1.8);
        wheelRate += (target - wheelRate) * Math.min(1f, dt / 0.15f);
        wheel += wheelRate * dt * (float) (Math.PI * 2);

        // The catch: a surge leaves the generator within a frame of the paddle starting to drive.
        // The phase turning upward is the catch, wherever the last recovery left it: at a high
        // rate the recovery never gets back to 0 before the next drive starts.
        float sp = strokePhase();
        boolean rising = sp > lastStrokePhase + 1e-4f;
        float waterTop = h * 0.90f;
        if (rising && !phaseRising && sessionSeconds - lastCatchAt > 0.9) {
            lastCatchAt = sessionSeconds;
            if (rowing || gridSupply > 2f) {
                float str = Math.max(0.3f, Math.min(1.4f, 0.25f + 0.85f * juice));
                launchPacket(str, shortfall, discharging && !shortfall);
                genKick = 1f;
                int n = 8 + (int) (10 * str);
                for (int k = 0; k < n; k++) {
                    fx.spawn(wheelX + wheelR * (0.1f + 0.7f * rnd.nextFloat()), waterTop - dp(3f),
                            dp(-30f + 160f * rnd.nextFloat()), -dp(120f + 200f * rnd.nextFloat()) * str,
                            0.6f + 0.3f * rnd.nextFloat(), dp(2f + 2f * rnd.nextFloat()), 0xDDDDF0FF, true);
                }
                fx.burst(insX, insY, 6 + (int) (8 * str), dp(130f), 0.45f, dp(2.2f),
                        shortfall ? 0xFFFFB0A0 : discharging ? 0xFFBFEFFF : 0xFFFFF4C8, true);
            }
        }
        lastStrokePhase = sp;
        phaseRising = rising;
        genKick = Math.max(0f, genKick - dt / 0.45f);
        stepPackets(dt, w);

        // Spray thrown up continuously where the wheel meets the river, with its speed.
        float spd = Math.min(1.3f, wheelRate / WHEEL_REV);
        churnAcc += dt * 16f * spd;
        while (churnAcc >= 1f) {
            churnAcc -= 1f;
            fx.spawn(wheelX + wheelR * (0.05f + 0.7f * rnd.nextFloat()), waterTop - dp(2f),
                    dp(10f + 90f * rnd.nextFloat()), -dp(40f + 120f * rnd.nextFloat()) * spd,
                    0.45f + 0.3f * rnd.nextFloat(), dp(1.6f + 1.4f * rnd.nextFloat()), 0xBBDDF0FF, true);
        }

        // The grid's voltage: steady and warm when you meet demand; when you are short it holds up
        // through the drive and sags through the recovery, and the sag is what flickers the town.
        float base = 0.55f + 0.45f * Math.min(1f, juice);
        float swing = juice >= 1f ? 0.07f : 0.07f + 0.45f * Math.min(1f, 1f - juice);
        float vT = base + swing * (sp - 0.4f) + 0.08f * genKick;
        if (!rowing && gridSupply < 5f) {
            vT = 0.35f;
        }
        volt += (vT - volt) * Math.min(1f, dt / 0.1f);
        brownP = Math.max(0f, Math.min(0.55f, (0.93f - volt) * 2.2f));
        if (phase == WARNING) {
            brownP = Math.max(brownP, 0.15f);
        }

        // The storm as weather: half a minute out the front starts rolling in.
        double pcl = eventClock % CYCLE;
        float approach = 0f;
        if (phase == STORM) {
            approach = 1f;
        } else {
            double toStorm = pcl < STORM_START ? STORM_START - pcl : CYCLE - pcl + STORM_START;
            if (toStorm < 30) {
                approach = 0.8f * (float) Math.pow(1 - toStorm / 30.0, 1.4);
            }
        }
        float sv = Math.max(stormAmt, approach);
        stormVis += (sv - stormVis) * Math.min(1f, dt / 1.2f);
        if (stormVis > 0.25f && sessionSeconds > cloudFlashNext) {
            cloudFlash = 1f;
            cloudFlashIdx = rnd.nextInt(STORM_PUFFS);
            cloudFlashNext = sessionSeconds + 0.8 + rnd.nextFloat() * (5.0 - 3.5 * stormVis);
        }
        cloudFlash = Math.max(0f, cloudFlash - dt * 3f);

        // Traffic on your power: the train crawls when short and stands when the grid is dead.
        float level = Math.max(0f, Math.min(1f, juice));
        trainSpeed += ((level > 0.04f ? dp(25f + 240f * level) : 0f) - trainSpeed) * Math.min(1f, dt / 1.5f);
        trainPos += trainSpeed * dt;
        carSpeed += (dp(55f + 110f * level) - carSpeed) * Math.min(1f, dt);
        carPos += carSpeed * dt;
        signChase += dt * (1.5f + 9f * level);
    }

    private String growthLine() {
        if (townsConnected < NEIGHBOUR.length) {
            int k = townsConnected;
            if (lifetimeJoules < NEIGHBOUR_J[k]) {
                return NEIGHBOUR[k] + " joins the grid in "
                        + Math.round((NEIGHBOUR_J[k] - lifetimeJoules) / 1000) + " kJ";
            }
            return NEIGHBOUR[k] + " is waiting on " + Math.round(CONNECT_COST * 100) + "% battery";
        }
        for (int k = 0; k < LANDMARK_J.length; k++) {
            if (lifetimeJoules < LANDMARK_J[k]) {
                return "next landmark: " + LANDMARK[k] + " in " + Math.round((LANDMARK_J[k] - lifetimeJoules) / 1000) + " kJ";
            }
        }
        if (houses < MAX_HOUSES) {
            return "a new house every 20 kJ";
        }
        return storeys < MAX_HOUSES ? storeys + " two-storey homes, one more every 20 kJ" : "the town is complete";
    }

    /** What is coming, and what is at stake right now. */
    private void drawEventPanel(Canvas c, float w, float h, boolean rowing) {
        float cx = w * 0.5f;
        float y = dp(96f);
        double p = eventClock % CYCLE;
        if (phase == STORM) {
            int left = (int) Math.ceil(STORM_END - p);
            bold(c, "STORM  " + left + "s", cx, y, 20f, BLUE, Paint.Align.CENTER);
            label(c, "surge - pull a stroke harder than the last few - to strike the mast (+20% battery)  ·  "
                    + strikes + " strikes", cx, y + dp(18f), 10f, TEXT, Paint.Align.CENTER);
        } else if (phase == PEAK) {
            int left = (int) Math.ceil(PEAK_END - p);
            float need = demand();
            boolean covering = gridSupply >= need;
            bold(c, "PEAK DEMAND - " + Math.round(need) + " W  " + left + "s", cx, y, 20f,
                    covering ? ACCENT : WARN_COLOR, Paint.Align.CENTER);
            float bw = w * 0.30f;
            float bx = cx - bw / 2f;
            float by = y + dp(10f);
            float f = (float) Math.min(1.0, peakHeld / ((PEAK_END - PEAK_START) * PEAK_COVER));
            paint.setColor(0x33FFFFFF);
            c.drawRoundRect(bx, by, bx + bw, by + dp(12f), dp(6f), dp(6f), paint);
            paint.setColor(f >= 1f ? ACCENT : WARN_COLOR);
            c.drawRoundRect(bx, by, bx + bw * f, by + dp(12f), dp(6f), dp(6f), paint);
            gloss(c, bx, by, bx + bw * f, by + dp(12f), dp(5f));
            label(c, f >= 1f ? "PEAK IN THE BAG - KEEP IT LIT"
                            : covering ? "covering the peak - hold it" : "short - row harder or DISCHARGE the bank",
                    cx, by + dp(26f), 10f, covering ? TEXT : BAD, Paint.Align.CENTER);
        } else if (phase == WARNING) {
            int left = (int) Math.ceil(BLACKOUT_START - p);
            bold(c, "BLACKOUT IN " + left, cx, y, 22f, BAD, Paint.Align.CENTER);
            label(c, "hold " + Math.round(blackoutNeed()) + " W for 15 s  ·  DISCHARGE the bank to cover it",
                    cx, y + dp(18f), 10f, TEXT, Paint.Align.CENTER);
        } else if (phase == BLACKOUT) {
            if (blackoutFailed) {
                bold(c, "GRID DOWN", cx, y, 22f, BAD, Paint.Align.CENTER);
                label(c, darkTimer > 0 ? "restarting the grid..." : "keep rowing to relight the town",
                        cx, y + dp(18f), 10f, TEXT, Paint.Align.CENTER);
                return;
            }
            int left = (int) Math.ceil(BLACKOUT_END - p);
            bold(c, "BLACKOUT - HOLD " + Math.round(blackoutNeed()) + " W  " + left + "s", cx, y, 22f, BAD, Paint.Align.CENTER);
            float bw = w * 0.30f;
            float bx = cx - bw / 2f;
            float by = y + dp(10f);
            paint.setColor(0x33FFFFFF);
            c.drawRoundRect(bx, by, bx + bw, by + dp(12f), dp(6f), dp(6f), paint);
            paint.setColor(reserve > 0.5f ? ACCENT : reserve > 0.25f ? WARN : BAD);
            c.drawRoundRect(bx, by, bx + bw * reserve, by + dp(12f), dp(6f), dp(6f), paint);
            gloss(c, bx, by, bx + bw * reserve, by + dp(12f), dp(5f));
            label(c, "GRID RESERVE" + (boostW > 1f ? "  ·  the bank is covering you"
                            : battery > 0.05f && gridSupply < blackoutNeed() ? "  ·  DISCHARGE the bank" : ""),
                    cx, by + dp(26f), 10f, boostW > 1f ? 0xFF9FD8FF : TEXT, Paint.Align.CENTER);
        } else if (rowing) {
            double toStorm = p < STORM_START ? STORM_START - p : CYCLE - p + STORM_START;
            double toPeak = p < PEAK_START ? PEAK_START - p : CYCLE - p + PEAK_START;
            double toBlackout = p < WARN_START ? WARN_START - p : CYCLE - p + WARN_START;
            String next;
            int colour;
            if (toStorm <= toPeak && toStorm <= toBlackout) {
                next = "storm in " + (int) Math.ceil(toStorm) + "s - get ready to surge";
                colour = 0xFF9FB8FF;
            } else if (toPeak <= toBlackout) {
                next = "peak demand in " + (int) Math.ceil(toPeak) + "s - "
                        + Math.round(homeDemand() * (1f + TOWN_DEMAND * townsConnected) * PEAK_SWELL) + " W at the top";
                colour = WARN_COLOR;
            } else {
                next = "blackout in " + (int) Math.ceil(toBlackout) + "s"
                        + (battery < 0.2f ? " - the bank is low" : " - bank at " + Math.round(battery * 100) + "%");
                colour = 0xFFF0A09A;
            }
            label(c, next, cx, y, 12f, colour, Paint.Align.CENTER);
        }
    }
}
