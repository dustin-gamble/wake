package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.Matrix;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;

/**
 * RIVER EXPLORER: row up a river that never ends, seen over your own bow, with a map that fills in.
 *
 * <p>The rower asked for "a game which simulates you actually rowing, first person view, with a mini
 * map, match row with speed". The river is generated, but deterministically: every stretch is
 * seeded by the choices that led to it, so the same branch is the same river next week. Every
 * {@link #SEGS_PER_FORK} stretches of {@link #SEG_LEN} metres it forks - tap a side (or lean the
 * handle sensor) to choose, and an unexplored branch is picked by default so rowing on discovers.
 *
 * <p>Persistent: the route taken, how far along it you are, and every stretch ever explored (drawn
 * on the minimap) are kept, so the journey spans sessions. Replaces the Journey card.
 *
 * <p>The view is a classic scanline projection: each horizontal strip of the screen is a distance
 * ahead, the river's centre at that distance comes from integrating the curvature, and banks, trees
 * and landmarks are placed on that frame. No 3D engine, so it runs on the tablet's Canvas.
 *
 * <p>3.20 additions, all at the rower's request:
 * <ul>
 *   <li>Wildlife at landmarks: the heron takes off as you close on it, the otters dive and surface
 *       and scatter when the boat gets near.</li>
 *   <li>Light and weather move with the rowing clock: a session starts in the morning, reaches
 *       golden hour and sunset around half an hour, night with stars and fireflies after 50 minutes,
 *       and dawn again at an hour. Cloud, rain and mist roll through in six-minute spells.</li>
 *   <li>Rapids on some stretches: six rocks, and the boat holds the safe line only while your stroke
 *       rate stays in a band around your typical rate. Drift out of it and the current carries you
 *       onto a rock, which hangs you up for a moment.</li>
 *   <li>A postcard album: every landmark found becomes a postcard, in the light you found it in.
 *       Tap ALBUM to leaf through; the row of eight shows which kinds you still lack.</li>
 *   <li>Kayaks, rowboats and scullers share the river. Most you will catch; a sculler rows near
 *       your own typical pace and gets away if you ease off.</li>
 * </ul>
 *
 * <p>3.23 additions, again at the rower's request:
 * <ul>
 *   <li><b>A map that fills in.</b> Tap the minimap for the whole surveyed river - every branch
 *       within {@link #MAP_FORKS} forks of the source, the ones you have rowed drawn solid and the
 *       rest as faint stubs showing where there is still river to find, with a percent explored.</li>
 *   <li><b>Expeditions that span sessions.</b> "Reach the lake, 3 km upstream": a named destination
 *       placed a rowing-time's worth of river ahead, drawn on the water as you close on it, and
 *       kept in the prefs so it is still waiting next week. Arriving offers the cruise home or
 *       pressing on to the next one.</li>
 *   <li><b>A weir portage.</b> A stone sill across the river stops the boat dead. The only way over
 *       is a short burst above your own typical rate - {@link #WEIR_SECONDS} seconds of it - and
 *       the charge bleeds back the moment you drop off.</li>
 *   <li><b>Seasons.</b> The real calendar month sets the river: spring runs in flood and costs you
 *       a metre a second, summer is low and slow, and the valley is coloured to match. See
 *       {@link RiverExplorerSeason}.</li>
 *   <li><b>The return cruise.</b> Turn downstream at a destination and the current carries you:
 *       no forks to judge, no rapids, no weirs, the river running the other way past the bow.</li>
 * </ul>
 */
final class RiverExplorerGame extends GameView {

    static final float SEG_LEN = 400f;
    static final int SEGS_PER_FORK = 3;
    private static final float HALF_WIDTH = 15f;
    private static final int LOOK = 300;
    private static final float CAM_H = 2.4f;
    private static final float TREE_STEP = 16f;
    private static final int MAX_EXPLORED = 1500;
    private static final float FORK_ANGLE = 0.45f;

    /* Rapids: six rocks 22 m apart inside a 152 m stretch. */
    private static final int ROCKS = 6;
    private static final float ROCK_FIRST = 20f;
    private static final float ROCK_GAP = 22f;
    private static final float RAPIDS_LEN = ROCK_FIRST + ROCKS * ROCK_GAP;
    /** How close (metres, sideways) the boat may pass a rock before it strikes it. */
    private static final float ROCK_HIT = 3.2f;
    /** Where the safe line runs, metres from the centre on the side away from the rock. */
    private static final float SAFE_LINE = 5f;

    /* Light: one day every hour of rowing. Minutes of the rowing clock at each keyframe. */
    private static final float DAY_MINUTES = 60f;
    private static final float[] KF_MIN = {0f, 14f, 28f, 38f, 45f, 50f, 57f, 60f};
    private static final int[] KF_TOP = {
            0xFF4A86C0, 0xFF2F6FB8, 0xFF3A6EA5, 0xFF3B3F78, 0xFF1B2146, 0xFF060A1A, 0xFF2E3A6A, 0xFF4A86C0};
    private static final int[] KF_BOT = {
            0xFFCFE3EE, 0xFFBFDDF2, 0xFFF2C39A, 0xFFF08A5A, 0xFF6A4E7A, 0xFF1A2440, 0xFFE8A88A, 0xFFCFE3EE};
    private static final float[] KF_LIGHT = {1.0f, 1.0f, 0.92f, 0.72f, 0.45f, 0.24f, 0.6f, 1.0f};
    private static final String[] KF_NAME = {
            "MORNING", "MIDDAY", "GOLDEN HOUR", "SUNSET", "DUSK", "NIGHT", "DAWN", "MORNING"};
    private static final int NIGHT_TINT = 0xFF081226;
    /* Weather spells: clear, overcast, rain, mist. */
    private static final float WEATHER_SPELL_S = 360f;
    private static final float[][] WEATHER = {
            {0.1f, 0f, 0f}, {0.85f, 0f, 0.05f}, {1f, 1f, 0.2f}, {0.4f, 0f, 1f}};

    private static final int TRAFFIC = 4;
    private static final int KAYAK = 0;
    private static final int ROWBOAT = 1;
    private static final int SCULL = 2;
    private static final String[] TRAFFIC_NAME = {"KAYAK", "ROWBOAT", "SCULLER"};
    private static final int[] HULLS = {0xFFF5C518, 0xFFE8573C, 0xFF35D0BA, 0xFF6F8CFF};

    private static final String[] LANDMARKS = {
            "HERON", "STONE BRIDGE", "WATERFALL", "LIGHTHOUSE", "WINDMILL", "OTTERS", "BOATHOUSE", "OLD MILL"};
    private static final String[] NAME_A = {
            "Heron", "Willow", "Mill", "Kingfisher", "Otter", "Alder", "Reed", "Swan", "Fern", "Bramble", "Lantern", "Salmon"};
    private static final String[] NAME_B = {
            "Reach", "Bend", "Run", "Cut", "Water", "Narrows", "Pool", "Stream", "Channel", "Race"};
    private static final int MAX_POSTCARDS = 80;
    private static final int CARDS_PER_PAGE = 8;

    /* Weir: a sill across the river that only a burst above your own rate will get you over. */
    /** How long the burst has to be held, at exactly the target rate. */
    private static final float WEIR_SECONDS = 5f;
    /** Metres short of the sill the boat is stopped. */
    private static final float WEIR_STOP = 14f;
    /**
     * How far above the rower's own typical rate the burst has to sit. Deliberately +2 and not
     * more: this machine's measured envelope is a p50 of 25 spm with a p90 of 26 and a max of 27,
     * so a target of 27 is a real lift that is still inside what the rower has actually produced.
     * Anything at +4 would be Rocket Launch's 130 W hover all over again - a wall, not a challenge.
     */
    private static final float WEIR_RATE_OVER = 2f;
    /** Rating well above the target gets over faster; this is the cap on that. */
    private static final float WEIR_MAX_GAIN = 1.6f;
    /** Seconds for a full charge to bleed away once the rate drops. */
    private static final float WEIR_DECAY_SECONDS = 8f;
    /**
     * Seconds held at a sill before the target eases by a beat. A weir is the only thing in the
     * game that stops the boat, and upstream there is nowhere to go round it, so a rower who cannot
     * reach the target would be stuck on the water with no way out. After a minute of being held
     * the demand has come back to their own typical rate, which they are by definition able to row.
     */
    private static final float WEIR_MERCY_SECONDS = 25f;

    /* The surveyed map: every branch within this many forks of the source. */
    private static final int MAP_FORKS = 5;
    /** 3 stretches per branch, 2^f branches at fork level f, levels 0..MAP_FORKS. */
    private static final int MAP_SEGS = SEGS_PER_FORK * ((1 << (MAP_FORKS + 1)) - 1);

    /* Expeditions: a named place a rowing-time's worth of river upstream. */
    private static final String[] DEST_NAME = {
            "SILVER LAKE", "THE HIGH FALLS", "RAVEN GORGE", "MOONLIT TARN", "THUNDER FALLS",
            "THE NARROWS", "LAKE ALDER", "KINGFISHER FALLS", "STONE GORGE"};
    private static final int DEST_LAKE = 0;
    private static final int DEST_FALLS = 1;
    private static final int DEST_GORGE = 2;
    /** Minutes of rowing the first expedition is meant to take; each one after is longer. */
    private static final float EXP_FIRST_MINUTES = 14f;
    private static final float EXP_STEP_MINUTES = 4f;
    private static final float EXP_MAX_MINUTES = 40f;
    /** The current may push you back this far below your furthest point, and no further. */
    private static final float DRIFT_LIMIT = 80f;

    /** One stretch of river: where it starts, how it bends, and what stands beside it. */
    private static final class Seg {
        final String prefix;
        final int index;
        final long seed;
        final float h0;
        final float curvA;
        final float curvB;
        final int landmark;
        final float landmarkAt;
        final boolean landmarkLeft;
        final boolean rapids;
        final float rapidsAt;
        final boolean weir;
        final float weirAt;
        /** Sideways position of each rock, metres from the river's centre. */
        final float[] rocks = new float[ROCKS];
        final float[] xs = new float[21];
        final float[] ys = new float[21];
        float h1;
        private String key;

        /** "prefix:index", the stretch's key in the explored set; built once. */
        String key() {
            if (key == null) {
                key = prefix + ":" + index;
            }
            return key;
        }

        Seg(String prefix, int index, long seed, float x0, float y0, float h0) {
            this.prefix = prefix;
            this.index = index;
            this.seed = seed;
            this.h0 = h0;
            java.util.Random r = new java.util.Random(seed);
            curvA = (r.nextFloat() - 0.5f) * 0.005f;
            curvB = (r.nextFloat() - 0.5f) * 0.004f;
            landmark = r.nextFloat() < 0.55f ? r.nextInt(LANDMARKS.length) : -1;
            landmarkAt = 80f + r.nextFloat() * (SEG_LEN - 160f);
            landmarkLeft = r.nextBoolean();
            // Rapids come from their own stream so every river rowed before 3.20 keeps its bends and
            // its landmarks exactly where they were.
            java.util.Random rr = new java.util.Random(seed * 0x9E3779B97F4A7C15L + 7);
            rapids = index > 0 && index % SEGS_PER_FORK != 0 && rr.nextFloat() < 0.4f;
            rapidsAt = 40f + rr.nextFloat() * (SEG_LEN - RAPIDS_LEN - 60f);
            float side = rr.nextBoolean() ? 1f : -1f;
            for (int k = 0; k < ROCKS; k++) {
                rocks[k] = side * (3.5f + rr.nextFloat() * 2.5f);
                if (rr.nextFloat() < 0.7f) {
                    side = -side;
                }
            }
            // The weir gets its own stream again, for the same reason: a river rowed before 3.23
            // keeps every bend, landmark and rock exactly where it was, and simply gains a sill.
            java.util.Random rw = new java.util.Random(seed * 0x2545F4914F6CDD1DL + 13);
            weir = index > 0 && !rapids && rw.nextFloat() < 0.28f;
            weirAt = 130f + rw.nextFloat() * (SEG_LEN - 240f);
            float x = x0;
            float y = y0;
            float h = h0;
            xs[0] = x;
            ys[0] = y;
            for (int i = 1; i <= 20; i++) {
                float s = (i - 0.5f) * 20f;
                h += curvature(s) * 20f;
                x += (float) Math.sin(h) * 20f;
                y += (float) Math.cos(h) * 20f;
                xs[i] = x;
                ys[i] = y;
            }
            h1 = h;
        }

        float curvature(float s) {
            return curvA * (float) Math.sin(Math.PI * s / SEG_LEN) + curvB * (float) Math.sin(2 * Math.PI * s / SEG_LEN);
        }
    }

    /** A landmark found, kept as a postcard in the album. */
    private static final class Postcard {
        final int type;
        final String reach;
        final long when;
        final float km;
        /** Index into the light keyframes: the time of day it was found in. */
        final int phase;
        final String caption;

        Postcard(int type, String reach, long when, float km, int phase) {
            this.type = type;
            this.reach = reach;
            this.when = when;
            this.km = km;
            this.phase = phase;
            String date = when > 0
                    ? new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.US).format(new java.util.Date(when))
                    : "an earlier row";
            this.caption = String.format(java.util.Locale.US, "Found %s  ·  %.1f km up", date, km);
        }

        String encode() {
            return type + "|" + reach + "|" + when + "|" + km + "|" + phase;
        }
    }

    /** Another boat on the river. Preallocated; never created in the frame loop. */
    /** A string rebuilt only when what it shows changes: the panels drew a new one every frame. */
    private static final class Txt {
        long key = Long.MIN_VALUE;
        String s = "";

        boolean stale(long k) {
            if (k == key) {
                return false;
            }
            key = k;
            return true;
        }
    }

    private final Txt txWeirTitle = new Txt();
    private final Txt txWeirBurst = new Txt();
    private final Txt txWeirRate = new Txt();
    private final Txt txWeirSecs = new Txt();
    private final Txt txRapTitle = new Txt();
    private final Txt txRapHold = new Txt();
    private final Txt txRapRate = new Txt();
    private final Txt txArrTitle = new Txt();
    private final Txt txArrCruise = new Txt();
    private final Txt txArrNext = new Txt();
    private final Txt txForkHead = new Txt();
    private final Txt txForkNames = new Txt();
    private String forkLt = "";
    private String forkRt = "";
    private String forkRoute;

    private static final class Traffic {
        final Txt tag = new Txt();
        boolean active;
        boolean passed;
        int kind;
        double pos;
        float lane;
        float speed;
        float phase;
        int colour;
    }

    /** The river itself: a 3D page under the panels ({@code assets/river/}), or, failing that, {@link #drawFlat}. */
    private final ScenePage page = new ScenePage(getContext(), "river", "RIVER EXPLORER", "river/river.html", this, this::drawOverlay);
    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    /** The spray: Fx.Particles' physics, drawn into the batch instead of a circle op apiece. */
    private final Spray fx = new Spray();
    private final Fx.Shake shake = new Fx.Shake();
    private final java.util.HashMap<String, Seg> cache = new java.util.HashMap<>();
    private final java.util.LinkedHashSet<String> explored = new java.util.LinkedHashSet<>();
    private final float[] offsets = new float[LOOK + 2];
    private final float[] angles = new float[LOOK + 2];
    private final java.util.ArrayList<Postcard> album = new java.util.ArrayList<>();
    private final boolean[] kindsFound = new boolean[LANDMARKS.length];
    private final Traffic[] traffic = new Traffic[TRAFFIC];

    private String route = "";
    private double along;
    private double prevAlong;
    private int landmarksFound;
    private char pendingChoice;
    private float lateral;
    private float oarPhase = 2f;
    private PulseMeter.Stroke lastStrokeSeen;
    private double lastMeters = -1;
    private String banner = "";
    private double bannerUntil;
    private String toast = "";
    private int toastColour = TEXT;
    private double toastUntil;
    private double lastSaveAt;
    private boolean started;

    /* Light and weather, recomputed each frame from the rowing clock. */
    private int skyTop;
    private int skyBot;
    private int fogColour;
    private float light = 1f;
    private float litLevel = 1f;
    private int dayPhase;
    private float dayMinute;
    private float cloud = 0.1f;
    private float rain;
    private float mist;
    private long weatherSeed;
    private LinearGradient skyShader;
    private int skyShaderKey;
    private float skyShaderHorizon;

    /*
     * 3.25 graphics pass. The ground loop now records each strip's river geometry so the water and
     * the banks can be drawn as smooth polygons (the per-strip rectangles stepped 19 px at a time
     * near the boat) and the water can carry a gradient. All preallocated; grown only on a resize.
     */
    private float[] stripY = new float[0];
    private float[] stripTop = new float[0];
    private float[] stripCx = new float[0];
    private float[] stripHalf = new float[0];
    private float[] stripSpread = new float[0];
    private float[] stripFog = new float[0];
    private int[] stripFoam = new int[0];
    private float[] stripSplit = new float[0];
    private int[] stripColL = new int[0];
    private int[] stripColR = new int[0];
    private int stripCount;
    /** Strips [0, stripMain) are the main channel; beyond it the fork's two branches. */
    private int stripMain;
    private final Path path2 = new Path();
    /** Where the sun (or the moon) is, for its glitter path on the water and the scene's shading. */
    private float glintX;
    private float glintA;
    private int glintCol = 0xFFFFF4D0;
    /** -1 lit from the left, +1 from the right, 0 from straight ahead. */
    private float lightSide = -0.6f;
    private static final float RIPPLE_ROW = 3f;
    private static final int G_WATER = 0;
    private static final int G_BANK = 1;
    private static final int G_REFL = 2;
    private static final int G_HAZE = 3;
    private static final int G_HILL = 4; // 4, 5, 6
    private static final int G_HULL = 7;
    private static final int G_DECK = 8;
    private static final int G_SLOTS = 9;
    private final LinearGradient[] grads = new LinearGradient[G_SLOTS];
    private final long[] gradKeys = new long[G_SLOTS];
    private final int[] cols2 = new int[2];
    private final float[] pos2 = {0f, 1f};
    private final int[] cols3 = new int[3];
    private final float[] pos3 = new float[3];
    private final int[] cols5 = new int[5];
    private final float[] pos5 = new float[5];

    /* Wildlife. */
    private Seg heronSeg;
    private double heronStart;
    private boolean heronSplashed;
    private Seg otterSeg;
    private double otterStart;
    private boolean otterSplashed;

    /* Rapids. */
    private Seg rapSeg;
    private double rapBase;
    private float rhythm = 0.6f;
    private boolean inRapids;
    private int runCleared;
    private int runHits;
    /** Bit k set when rock k of this run was struck. */
    private int runHitMask;
    private int dodgeStreak;
    private float hitFlash;
    private float hitStall;
    private int rateLo;
    private int rateHi;
    private float rateNow;

    /* Traffic. */
    private double nextSpawnAt = 8;
    private int passedToday;
    private float passedLifetime;

    /* Postcards. */
    private boolean albumOpen;
    private int albumPage;
    private Postcard flyIn;
    private double flyInAt;
    private float albumBtnL;
    private float albumBtnT;
    private float albumBtnR;
    private float albumBtnB;

    /* Direction of travel: +1 rowing up the river, -1 the cruise home. */
    private int dir = 1;
    /** The furthest up the river this route has ever been. Expeditions are scored against it. */
    private double frontier;
    /** The furthest point of the current push upstream, which the drift floor is measured from. */
    private double pushHigh;
    private double cruiseFrom;
    private double cruiseHome;
    private float cruiseKm;

    /* The expedition. */
    private int expNumber;
    private double expStart;
    private double expTarget;
    private String expName = DEST_NAME[0];
    private int expKind;
    private boolean expArrived;
    private double arrivedAt;
    /* The place just reached, kept while the arrival panel is up: arriving sets the NEXT target at
     * once, so without these the lake or the falls would blink out of the river the instant you got
     * there and the panel would be sitting over plain water. */
    private double arrivedTarget;
    private int arrivedKind;
    private String arrivedName = DEST_NAME[0];
    private float cruiseBtnL;
    private float cruiseBtnT;
    private float cruiseBtnR;
    private float cruiseBtnB;
    private float pressBtnL;
    private float pressBtnT;
    private float pressBtnR;
    private float pressBtnB;
    private float turnBtnL;
    private float turnBtnT;
    private float turnBtnR;
    private float turnBtnB;

    /* The weir. */
    private final java.util.LinkedHashSet<String> weirsDone = new java.util.LinkedHashSet<>();
    private Seg weirSeg;
    private double weirBase;
    private String weirKey = "";
    private boolean weirBlocking;
    private float weirCharge;
    private float weirLift;
    private int weirTargetRate = 29;
    private int weirsThisSession;
    /** Seconds this sill has held the boat, which is what eases its target rate. */
    private float weirHeld;
    private String weirHeldKey = "";

    /* The season. */
    private RiverExplorerSeason season = RiverExplorerSeason.forMonth(0);
    /** Metres per second the river runs, already scaled to this rower. */
    private float current;

    private Bitmap map;
    private int mapExploredCount = -1;
    private boolean mapOpen;
    private Bitmap bigMap;
    private int bigMapCount = -1;
    private int bigMapW;
    private int bigMapH;
    private float bigMapMinX;
    private float bigMapMinY;
    private float bigMapScale;
    private float explorePct;
    private String mapCaption = "";
    private double hudTextAt = -1;
    private String hudReach = "";
    private String hudStats = "";
    private String expTitle = "";
    private String expLine = "";
    private String albumLabel = "ALBUM";
    private float mapBtnL;
    private float mapBtnT;
    private float mapBtnR;
    private float mapBtnB;
    private float mapMinX;
    private float mapMaxX;
    private float mapMinY;
    private float mapMaxY;
    private float mapScale;
    private int mapW;
    private int mapH;

    /*
     * 3.26 motion pass. The rower's complaint, seen in a filmstrip: the oars swept, but the world
     * barely moved in a stroke and the boat had no surge. A real boat lunges on the drive and runs
     * out through the recovery - the run of the boat is the feedback this app exists to give - so
     * the camera now rides the stroke: it is checked at the catch, lunges forward and the bow lifts
     * through the drive, and it settles back as the boat glides. Purely visual: the game's world,
     * its distances and every trigger still run on {@link #along}; the camera only draws the same
     * world from a metre or two further on.
     */
    /** Oar angle on screen at the catch (blades forward) and the finish (blades back past you). */
    private static final float OAR_CATCH_DEG = -56f;
    /*
     * Round 2: the finish was +4 deg from a pivot on the bottom edge, which laid the shafts flat
     * along the bottom and sent both blades off the lower corners for a third of every stroke -
     * exactly while the rower is pulling hardest. From a pivot pulled up and in, -14 deg keeps the
     * whole blade, its churn and its lifted recovery inside the frame (checked at 1896 x 830: the
     * finish blade's tip sits at x 1851, its lowest point at y 737).
     */
    private static final float OAR_FINISH_DEG = -14f;
    /** Spring that carries the camera: stiff enough to follow a 0.8 s drive, a touch underdamped. */
    private static final float CAM_K = 55f;
    private static final float CAM_DAMP = 10.5f;
    /** Rows of foam flecks near the boat, metres apart. */
    private static final float FLECK_ROW = 1.2f;
    /** Rows of things floating on the river, metres apart. */
    private static final float FLOAT_ROW = 3.2f;
    private static final int SWIRLS = 48;
    /** Metres the camera rides ahead of the boat; follows the stroke through a spring. */
    private float camSurge;
    private float camSurgeVel;
    /** -0.35..1: the bow lifting on the drive and settling on the recovery. */
    private float bowLift;
    private float camPitch;
    private float camRoll;
    private float camZoom = 1f;
    /** The boat layer's own vertical offset: the bow rising. */
    private float bowDy;
    /** The speed the camera is moving at, which is what everything that flows past is drawn at. */
    private float vApp;
    /** Metres travelled by the camera: drives the hull foam and the air rushing past. */
    private double foamMeters;
    /** The stroke as the oars see it: {@link #strokePhase()}, or a timed fallback without pulses. */
    private float phaseNow;
    private float rawPhaseLast;
    private float phaseTrough;
    private float phasePeak;
    /** True from the catch to the finish: the blades are in the water. */
    private boolean rising;
    private double lastPhaseMoveAt = -99;
    private float sinceCatch = 9f;
    private float sinceFinish = 9f;
    /** 0 in the water, 1 lifted clear on the recovery. */
    private float bladeLift;
    /** 1 squared (face across the water), 0 feathered flat. */
    private float bladeSquare;
    /** A decaying peak of the monitor's watts, and that against this rower's typical power. */
    private float effortW;
    private float effort = 1f;
    private float churnClock;
    private float dripClock;
    private float ringClock;
    private float lastHitFlash;
    private float camHorizon;
    private float camFocal;
    private float camW;
    /** Where each blade meets the water, and its tip, in the boat layer's coordinates. */
    private final float[] bladeWaterX = new float[2];
    private final float[] bladeWaterY = new float[2];
    private final float[] bladeTipX = new float[2];
    private final float[] bladeTipY = new float[2];
    private final float[] bladeTipWaterY = new float[2];
    /*
     * Puddles and drip rings left on the river by the blades. Each is pinned to a point of the
     * water (metres along the river and across it) so it is left behind as the boat runs on, and
     * spins and spreads as it goes. A fixed ring buffer: nothing is allocated while rowing.
     */
    private final double[] swS = new double[SWIRLS];
    private final float[] swX = new float[SWIRLS];
    private final float[] swAge = new float[SWIRLS];
    private final float[] swLife = new float[SWIRLS];
    private final float[] swSize = new float[SWIRLS];
    private final float[] swSpin = new float[SWIRLS];
    private final boolean[] swRing = new boolean[SWIRLS];
    private int swNext;
    /** Swans: one pair per this many metres at most, and the last few pairs startled. */
    private static final float SWAN_STEP = 180f;
    private static final int SWAN_SLOTS = 3;
    private final long[] swanId = {Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
    private final double[] swanT0 = {-1e9, -1e9, -1e9};

    RiverExplorerGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        // render() paints every pixel (sky to below the bottom edge, past both sides), so a view
        // background would be one more full-screen fill underneath it for nothing.
        setBackground(null);
        for (int i = 0; i < TRAFFIC; i++) {
            traffic[i] = new Traffic();
        }
    }

    @Override
    protected void onStart() {
        String saved = bests.getString("river.route");
        route = saved == null ? "" : saved;
        along = bests.get("river.along", 0f);
        landmarksFound = Math.round(bests.get("river.landmarks", 0f));
        passedLifetime = bests.get("river.passed", 0f);
        explored.clear();
        exploredVersion++;
        mapIncremental = false;
        mapFoundCount = 0;
        String keys = bests.getString("river.explored");
        if (keys != null && !keys.isEmpty()) {
            for (String k : keys.split(",")) {
                if (!k.isEmpty()) {
                    explored.add(k);
                }
            }
        }
        // A saved position beyond the choices made (an older save) is pulled back to the last fork.
        int maxIndex = (route.length() + 1) * SEGS_PER_FORK - 1;
        along = Math.min(along, (maxIndex + 1) * SEG_LEN - 1);
        prevAlong = along;
        frontier = Math.max(along, bests.get("river.frontier", (float) along));
        dir = bests.get("river.dir", 1f) < 0 ? -1 : 1;
        cruiseHome = bests.get("river.home", 0f);
        cruiseFrom = along;
        cruiseKm = 0f;
        pushHigh = along;
        expArrived = false;
        season = RiverExplorerSeason.at(System.currentTimeMillis());
        // The flood is set against the rower, not against a constant: a metre a second matters very
        // differently to someone holding 3.0 than to someone holding 4.2.
        double typicalSpeed = profile.typicalSpeed() > 1 ? profile.typicalSpeed() : 3.85;
        current = (float) (season.current * typicalSpeed / 3.85);
        loadExpedition();
        weirsDone.clear();
        weirsVersion++;
        savedRoute = null;
        savedExploredV = -1;
        savedWeirsV = -1;
        java.util.Arrays.fill(savedF, Float.NaN);
        String done = bests.getString("river.weirs.done");
        if (done != null) {
            for (String k : done.split(",")) {
                if (!k.isEmpty()) {
                    weirsDone.add(k);
                }
            }
        }
        weirSeg = null;
        weirBlocking = false;
        weirCharge = 0f;
        weirLift = 0f;
        weirHeld = 0f;
        weirHeldKey = "";
        weirKey = "";
        weirsThisSession = 0;
        mapOpen = false;
        bigMapCount = -1;
        pendingChoice = 0;
        lastMeters = -1;
        started = false;
        mapExploredCount = -1;
        markExplored(segIndex(along));
        loadAlbum();
        weatherSeed = System.currentTimeMillis() / 1000L;
        cloud = 0.1f;
        rain = 0f;
        mist = 0f;
        heronSeg = null;
        otterSeg = null;
        rapSeg = null;
        inRapids = false;
        rhythm = 0.6f;
        runCleared = 0;
        runHits = 0;
        runHitMask = 0;
        hitFlash = 0f;
        hitStall = 0f;
        lateral = 0f;
        dodgeStreak = 0;
        passedToday = 0;
        nextSpawnAt = 8;
        albumOpen = false;
        flyIn = null;
        for (Traffic t : traffic) {
            t.active = false;
        }
        sceneIdx = -1;
        page.open();
    }

    @Override
    protected void onResume() {
        super.onResume();
        page.open();
    }

    @Override
    protected void onStop() {
        save();
        page.close();
    }

    @Override
    android.view.View pageView() {
        return page;
    }

    /** The card under ALBUM; the boss between the fork's card and the map. */
    @Override
    float[] shuffleSpots() {
        return page.covers() ? SHUFFLE_SPOTS : null;
    }

    private static final float[] SHUFFLE_SPOTS = {8f, 168f, 429f, 240f};

    @Override
    protected boolean coveredByPage() {
        return page.covers();
    }

    /*
     * save() runs every 10 s of rowing, on the UI thread. It used to join up to 1500 explored keys
     * into one string and make a dozen SharedPreferences apply() calls each time - every apply()
     * copies the whole preferences map while a write is in flight. A value is now written only when
     * it differs from what this session last wrote (reset on entry, so nothing is ever skipped that
     * was not already stored). What ends up on disk is unchanged.
     */
    private String savedRoute;
    private int savedExploredV = -1;
    private int savedWeirsV = -1;
    private int weirsVersion;
    private final float[] savedF = {Float.NaN, Float.NaN, Float.NaN, Float.NaN, Float.NaN};

    private void putIfChanged(int slot, String key, float value) {
        if (Float.compare(savedF[slot], value) != 0) {
            savedF[slot] = value;
            bests.putFloat(key, value);
        }
    }

    private void save() {
        if (savedRoute != route) {
            bests.putString("river.route", route);
            savedRoute = route;
        }
        bests.putFloat("river.along", (float) along);
        if (savedExploredV != exploredVersion) {
            StringBuilder sb = new StringBuilder();
            for (String k : explored) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(k);
            }
            bests.putString("river.explored", sb.toString());
            savedExploredV = exploredVersion;
        }
        putIfChanged(0, "river.landmarks", landmarksFound);
        putIfChanged(1, "river.passed", passedLifetime);
        bests.recordHighest("river.km", explored.size() * SEG_LEN / 1000f);
        putIfChanged(2, "river.frontier", (float) frontier);
        putIfChanged(3, "river.dir", dir);
        putIfChanged(4, "river.home", (float) cruiseHome);
        saveExpedition();
        if (savedWeirsV != weirsVersion) {
            StringBuilder wb = new StringBuilder();
            for (String k : weirsDone) {
                if (wb.length() > 0) {
                    wb.append(',');
                }
                wb.append(k);
            }
            bests.putString("river.weirs.done", wb.toString());
            savedWeirsV = weirsVersion;
        }
        if (explorePct > 0) {
            bests.recordHighest("river.pct", explorePct);
        }
    }

    /* ---------- expeditions ---------- */

    private void loadExpedition() {
        expNumber = Math.round(bests.get("river.exp", 0f));
        String name = bests.getString("river.exp.name");
        expStart = bests.get("river.exp.start", -1f);
        expTarget = bests.get("river.exp.target", -1f);
        if (name == null || expTarget <= expStart || expStart < 0) {
            newExpedition();
            return;
        }
        expName = name;
        expKind = Math.round(bests.get("river.exp.kind", 0f)) % 3;
        // A save from a route that has since been pulled back cannot have a goal behind it.
        if (expTarget <= frontier) {
            newExpedition();
        }
    }

    private void saveExpedition() {
        bests.putFloat("river.exp", expNumber);
        bests.putString("river.exp.name", expName);
        bests.putFloat("river.exp.start", (float) expStart);
        bests.putFloat("river.exp.target", (float) expTarget);
        bests.putFloat("river.exp.kind", expKind);
    }

    /**
     * Sets the next destination: a place named for the rower to aim at, placed a rowing-time's worth
     * of river above their furthest point. The span is net of the season's current and of the
     * rower's own typical speed, so "reach the lake" is about the same piece of work whoever rows it
     * and whatever the river is doing.
     */
    private void newExpedition() {
        double typical = profile.typicalSpeed() > 1 ? profile.typicalSpeed() : 3.85;
        double net = Math.max(0.9, typical - current);
        float minutes = Math.min(EXP_MAX_MINUTES, EXP_FIRST_MINUTES + EXP_STEP_MINUTES * expNumber);
        double span = net * minutes * 60.0;
        // Rounded to a tidy 100 m so the HUD reads "3.0 km" rather than "2.87 km".
        span = Math.max(1200, Math.round(span / 100.0) * 100.0);
        expStart = Math.max(0, frontier);
        expTarget = expStart + span;
        int pick = expNumber % DEST_NAME.length;
        expName = expNumber < DEST_NAME.length
                ? DEST_NAME[pick]
                : DEST_NAME[pick] + " " + (expNumber / DEST_NAME.length + 1);
        expKind = pick % 3;
        expArrived = false;
        saveExpedition();
    }

    /** How far along the expedition the rower is, 0..1, scored on the frontier so a cruise home keeps it. */
    private float expProgress() {
        double span = expTarget - expStart;
        if (span <= 0) {
            return 0f;
        }
        return (float) Math.max(0, Math.min(1, (frontier - expStart) / span));
    }

    private void arriveAtDestination() {
        expArrived = true;
        page.event("arrive", expKind);
        arrivedAt = sessionSeconds;
        arrivedTarget = expTarget;
        arrivedKind = expKind;
        arrivedName = expName;
        expNumber++;
        bests.recordHighest("river.exped", expNumber);
        showBanner("ARRIVED  ·  " + expName);
        fx.burst(getWidth() * 0.5f, getHeight() * 0.42f, 70, dp(320f), 1.4f, dp(4f), 0xFFF5C518, true);
        fx.burst(getWidth() * 0.5f, getHeight() * 0.42f, 40, dp(240f), 1.2f, dp(3.5f), 0xFF35D0BA, true);
        shake.kick(dp(10f));
        cruiseHome = expStart;
        // The next one is set at once, from here, so the progress bar never goes blank.
        newExpedition();
        // It clears the flag for the one it sets up. Until 3.39 that also closed this arrival's card on the
        // frame it opened, so nobody could ever choose to cruise home.
        expArrived = true;
    }

    private void beginCruise() {
        dir = -1;
        expArrived = false;
        cruiseFrom = along;
        weirBlocking = false;
        weirSeg = null;
        rapSeg = null;
        inRapids = false;
        lateral = 0f;
        for (Traffic t : traffic) {
            t.active = false;
        }
        showBanner("TURNING FOR HOME  ·  THE CURRENT IS WITH YOU");
        save();
    }

    private void turnUpstream(String why) {
        if (dir > 0) {
            return;
        }
        cruiseKm += (float) Math.max(0, cruiseFrom - along) / 1000f;
        bests.recordHighest("river.cruise", cruiseKm);
        dir = 1;
        // A fresh push upstream: the drift floor starts again from here, not from the frontier.
        pushHigh = along;
        // Banked above, so the next cruise measures from where it actually starts. Without this a
        // second cruise would count the first one's metres all over again.
        cruiseFrom = along;
        for (Traffic t : traffic) {
            t.active = false;
        }
        lateral = 0f;
        showBanner(why);
        save();
    }

    /* ---------- the album ---------- */

    private void loadAlbum() {
        album.clear();
        java.util.Arrays.fill(kindsFound, false);
        String saved = bests.getString("river.album");
        if (saved != null) {
            for (String e : saved.split(";")) {
                String[] f = e.split("\\|");
                if (f.length < 5) {
                    continue;
                }
                try {
                    int type = Integer.parseInt(f[0]);
                    if (type < 0 || type >= LANDMARKS.length) {
                        continue;
                    }
                    album.add(new Postcard(type, f[1], Long.parseLong(f[2]), Float.parseFloat(f[3]),
                            Math.max(0, Math.min(KF_NAME.length - 1, Integer.parseInt(f[4])))));
                } catch (NumberFormatException ignored) {
                    // a damaged entry is skipped rather than losing the album
                }
            }
        } else {
            // First run of the album: every landmark found before it existed gets its card back.
            for (String key : bests.all().keySet()) {
                if (!key.startsWith("river.found.")) {
                    continue;
                }
                String k = key.substring("river.found.".length());
                int colon = k.lastIndexOf(':');
                if (colon < 0) {
                    continue;
                }
                try {
                    int index = Integer.parseInt(k.substring(colon + 1));
                    String prefix = k.substring(0, colon);
                    Seg s = geom(prefix, index);
                    if (s.landmark >= 0) {
                        album.add(new Postcard(s.landmark, reachName(prefix, index), 0L,
                                (index * SEG_LEN + s.landmarkAt) / 1000f, 2));
                    }
                } catch (RuntimeException ignored) {
                    // a malformed key from an older save is skipped
                }
            }
            if (!album.isEmpty()) {
                saveAlbum();
            }
        }
        for (Postcard p : album) {
            kindsFound[p.type] = true;
        }
    }

    private void saveAlbum() {
        while (album.size() > MAX_POSTCARDS) {
            album.remove(0);
        }
        StringBuilder sb = new StringBuilder();
        for (Postcard p : album) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(p.encode());
        }
        bests.putString("river.album", sb.toString());
    }

    /* ---------- the river as data ---------- */

    private static int segIndex(double s) {
        return (int) Math.floor(Math.max(0, s) / SEG_LEN);
    }

    /** The fork choices governing a stretch, using the pending choice for the next fork. */
    private String prefixFor(int index) {
        int forks = index / SEGS_PER_FORK;
        StringBuilder p = new StringBuilder(route.length() >= forks ? route.substring(0, forks) : route);
        while (p.length() < forks) {
            p.append(p.length() == route.length() ? choiceForNextFork() : 'L');
        }
        return p.toString();
    }

    private static long seedFor(String prefix, int index) {
        long h = 1125899906842597L;
        for (int i = 0; i < prefix.length(); i++) {
            h = 31 * h + prefix.charAt(i);
        }
        h = 31 * h + index;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        return h;
    }

    private Seg geom(String prefix, int index) {
        String key = prefix + ":" + index;
        Seg s = cache.get(key);
        if (s != null) {
            return s;
        }
        if (index == 0) {
            s = new Seg(prefix, 0, seedFor(prefix, 0), 0f, 0f, 0f);
        } else if (index % SEGS_PER_FORK == 0) {
            Seg parent = geom(prefix.substring(0, prefix.length() - 1), index - 1);
            float turn = prefix.charAt(prefix.length() - 1) == 'L' ? -FORK_ANGLE : FORK_ANGLE;
            s = new Seg(prefix, index, seedFor(prefix, index), parent.xs[20], parent.ys[20], parent.h1 + turn);
        } else {
            Seg parent = geom(prefix, index - 1);
            s = new Seg(prefix, index, seedFor(prefix, index), parent.xs[20], parent.ys[20], parent.h1);
        }
        if (cache.size() > 4000) {
            cache.clear();
        }
        cache.put(key, s);
        return s;
    }

    /** The stretch at an index, clamped at the source so the cruise home cannot run off the end. */
    private Seg segAt(int index) {
        int i = Math.max(0, index);
        // prefixFor() builds strings and geom() hashes one: called a dozen times a frame, that was
        // steady garbage. Everything prefixFor() reads is the route (a new String whenever it
        // changes), the pending choice and the explored set (versioned), so those key the cache.
        for (int k = 0; k < SEG_SLOTS; k++) {
            if (segVal[k] != null && segIdx[k] == i && segRoute[k] == route && segPend[k] == pendingChoice
                    && segExpV[k] == exploredVersion) {
                return segVal[k];
            }
        }
        Seg s = geom(prefixFor(i), i);
        int k = segNext;
        segNext = (segNext + 1) % SEG_SLOTS;
        segIdx[k] = i;
        segRoute[k] = route;
        segPend[k] = pendingChoice;
        segExpV[k] = exploredVersion;
        segVal[k] = s;
        return s;
    }

    private static final int SEG_SLOTS = 6;
    private final int[] segIdx = new int[SEG_SLOTS];
    private final String[] segRoute = new String[SEG_SLOTS];
    private final char[] segPend = new char[SEG_SLOTS];
    private final int[] segExpV = new int[SEG_SLOTS];
    private final Seg[] segVal = new Seg[SEG_SLOTS];
    private int segNext;
    /** Bumped whenever the explored set changes, which can change the default fork choice. */
    private int exploredVersion;

    /** Default for the next fork: a branch not yet explored, else keep left. */
    private char choiceForNextFork() {
        if (pendingChoice != 0) {
            return pendingChoice;
        }
        int nextIndex = (route.length() + 1) * SEGS_PER_FORK;
        String left = route + "L:" + nextIndex;
        String right = route + "R:" + nextIndex;
        if (!explored.contains(left)) {
            return 'L';
        }
        if (!explored.contains(right)) {
            return 'R';
        }
        return 'L';
    }

    private String reachName(String prefix, int index) {
        long seed = seedFor(prefix, (index / SEGS_PER_FORK) * SEGS_PER_FORK);
        int a = (int) ((seed >>> 8) & 0x7fffffff) % NAME_A.length;
        int b = (int) ((seed >>> 24) & 0x7fffffff) % NAME_B.length;
        return NAME_A[a] + " " + NAME_B[b];
    }

    /** @return true when this stretch had never been rowed before */
    private boolean markExplored(int index) {
        String key = prefixFor(index) + ":" + index;
        if (explored.contains(key)) {
            return false;
        }
        if (explored.size() >= MAX_EXPLORED) {
            java.util.Iterator<String> it = explored.iterator();
            it.next();
            it.remove();
        }
        explored.add(key);
        exploredVersion++;
        mapNewKey = key;
        return true;
    }

    /* ---------- live ---------- */

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (!started && driving && boat.value() > 0.3f) {
            started = true;
        }
        PulseMeter.Stroke stroke = s.meter.lastStroke;
        if (stroke != null && stroke != lastStrokeSeen) {
            lastStrokeSeen = stroke;
            oarPhase = 0f;
        }
    }

    @Override
    protected void onStroke(int watts) {
        if (status != null && status.meter.strokes == 0) {
            oarPhase = 0f;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            float x = e.getX();
            float y = e.getY();
            float w = getWidth();
            float h = getHeight();
            if (albumOpen) {
                int pages = Math.max(1, (album.size() + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE);
                if (y > h - dp(64f) && x < w / 3f) {
                    albumPage = (albumPage + pages - 1) % pages;
                } else if (y > h - dp(64f) && x > w * 2f / 3f) {
                    albumPage = (albumPage + 1) % pages;
                } else {
                    albumOpen = false;
                }
            } else if (mapOpen) {
                mapOpen = false;
            } else if (expArrived && cruiseBtnR > 0 && hit(x, y, cruiseBtnL, cruiseBtnT, cruiseBtnR, cruiseBtnB)) {
                beginCruise();
            } else if (expArrived && pressBtnR > 0 && hit(x, y, pressBtnL, pressBtnT, pressBtnR, pressBtnB)) {
                expArrived = false;
                showBanner("PRESSING ON  ·  " + expName);
            } else if (dir < 0 && turnBtnR > 0 && hit(x, y, turnBtnL, turnBtnT, turnBtnR, turnBtnB)) {
                turnUpstream("TURNED UPSTREAM  ·  "
                        + String.format(java.util.Locale.US, "%.1f km cruised", cruiseKmSoFar()));
            } else if (hit(x, y, albumBtnL, albumBtnT, albumBtnR, albumBtnB)) {
                albumOpen = true;
                albumPage = 0;
            } else if (mapBtnR > 0 && hit(x, y, mapBtnL, mapBtnT, mapBtnR, mapBtnB)) {
                mapOpen = true;
            } else if (distanceToFork() < 450f) {
                pendingChoice = x < w / 2f ? 'L' : 'R';
            }
            if (page.covers()) {
                page.hudNow();
            } else {
                postInvalidateOnAnimation();
            }
        }
        super.onTouchEvent(e);
        return true;
    }

    /** A tap inside a drawn control, with a finger-sized margin round it. */
    private boolean hit(float x, float y, float l, float t, float r, float b) {
        float m = dp(8f);
        return x >= l - m && x <= r + m && y >= t - m && y <= b + m;
    }

    private double distanceToFork() {
        if (dir < 0) {
            // Downstream the branches merge behind you; there is nothing to choose.
            return Double.MAX_VALUE;
        }
        double forkAt = (route.length() + 1) * SEGS_PER_FORK * SEG_LEN;
        return forkAt - along;
    }

    private void advance(float dt) {
        if (lastMeters < 0) {
            lastMeters = sessionMeters;
        }
        double moved = Math.max(0, sessionMeters - lastMeters);
        lastMeters = sessionMeters;
        if (!started) {
            return;
        }
        // Hung up on a rock: the boat barely makes way until it slides off.
        if (hitStall > 0) {
            moved *= 0.25;
        }
        if (dir < 0) {
            cruiseDownstream(moved, dt);
            return;
        }
        // Upstream: the river runs against you, so a rest loses ground. Not much - the drift stops
        // DRIFT_LIMIT below the furthest point of THIS push upstream - but enough that easing off
        // is felt. Measured against pushHigh rather than the lifetime frontier, or a boat that had
        // cruised home would be shoved back up the river the instant it stopped rowing.
        double step = moved - current * dt + (weirLift > 0 ? 15.0 * dt : 0.0);
        double alongBefore = along;
        int before = segIndex(along);
        along += step;
        pushHigh = Math.max(pushHigh, along);
        double floor = pushHigh - DRIFT_LIMIT;
        // The branch you are in must not unwind underneath you - but only once THIS push is above
        // its start. After a cruise home the boat sits far below the branch start, and an
        // unconditional branch floor shoved it straight back up the river on the first frame after
        // turning upstream, undoing the whole run home in one jump. Capping the floor at pushHigh
        // makes it impossible for the floor to move the boat forwards under any circumstances.
        double branchStart = route.length() * (double) SEGS_PER_FORK * SEG_LEN;
        if (pushHigh >= branchStart) {
            floor = Math.max(floor, branchStart);
        }
        floor = Math.min(floor, pushHigh);
        along = Math.max(Math.max(0, floor), along);
        // The weir stops the boat. Not stone dead, though: the charge claws the bow up the face and
        // losing it slides you back down, so the stake is visible on the water rather than only on
        // a bar. A frozen scene reads as a hung app.
        if (weirBlocking && weirLift <= 0) {
            along = Math.min(along, weirBase - WEIR_STOP + weirCharge * 9f);
        }
        frontier = Math.max(frontier, along);
        if (!expArrived && frontier >= expTarget - 0.5) {
            arriveAtDestination();
        } else if (expArrived && frontier > arrivedAtPoint() + 150) {
            // Rowed on without picking: pressing on is the obvious reading of that.
            expArrived = false;
        }
        int after = segIndex(along);
        // What the boat ACTUALLY made, after the drift floor and the weir: the clamps mean the
        // intended step and the real one are not the same thing.
        double advanced = along - alongBefore;
        if (advanced <= 0) {
            return;
        }
        for (int idx = before + 1; idx <= after; idx++) {
            if (idx % SEGS_PER_FORK == 0 && idx / SEGS_PER_FORK > route.length()) {
                char choice = choiceForNextFork();
                route += choice;
                pendingChoice = 0;
                showBanner("ENTERING " + reachName(route, idx).toUpperCase(java.util.Locale.US));
            }
            markExplored(idx);
        }
        // Landmarks are found the first time a stretch is rowed past them.
        int idx = segIndex(along);
        Seg seg = segAt(idx);
        double inSeg = along - idx * SEG_LEN;
        // The key is only built on the frame the landmark is passed, not every frame.
        String foundKey = seg.landmark >= 0 && inSeg >= seg.landmarkAt && inSeg - advanced < seg.landmarkAt
                ? "river.found." + seg.prefix + ":" + idx : null;
        if (foundKey != null && bests.getString(foundKey) == null) {
            bests.putString(foundKey, "1");
            landmarksFound++;
            if (mapFoundCount < mapFound.length) {
                mapFound[mapFoundCount] = seg;
            }
            mapFoundCount++;
            String reach = reachName(seg.prefix, idx);
            boolean newKind = !kindsFound[seg.landmark];
            showBanner((newKind ? "NEW POSTCARD  " : "DISCOVERED  ") + LANDMARKS[seg.landmark] + "  ·  "
                    + reach.toUpperCase(java.util.Locale.US));
            Postcard card = new Postcard(seg.landmark, reach, System.currentTimeMillis(), (float) (along / 1000.0), dayPhase);
            album.add(card);
            kindsFound[seg.landmark] = true;
            saveAlbum();
            flyIn = card;
            flyInAt = sessionSeconds;
            page.event("found", seg.landmark);
            fx.burst(getWidth() * 0.5f, getHeight() * 0.45f, 40, dp(220f), 1.0f, dp(3.5f), 0xFFF5C518, true);
        }
        if (sessionSeconds - lastSaveAt > 10) {
            lastSaveAt = sessionSeconds;
            save();
        }
    }

    /**
     * The reward leg. Downstream the current is with you rather than against you, there are no
     * forks to judge and the hazards are switched off - the point is the river going past. Every
     * metre banks toward {@code river.cruise}.
     */
    private void cruiseDownstream(double moved, float dt) {
        double step = moved + current * dt;
        along -= step;
        if (along <= cruiseHome) {
            along = Math.max(0, cruiseHome);
            turnUpstream("HOME  ·  " + String.format(java.util.Locale.US, "%.1f km cruised", cruiseKmSoFar()));
        }
        if (sessionSeconds - lastSaveAt > 10) {
            lastSaveAt = sessionSeconds;
            save();
        }
    }

    private float cruiseKmSoFar() {
        return cruiseKm + (float) Math.max(0, cruiseFrom - along) / 1000f;
    }

    /**
     * Where the boat was when the destination was reached. {@link #arriveAtDestination()} sets the
     * next expedition's start to exactly that point, so this is it - used for the "rowed straight
     * on without picking" auto-choice.
     */
    private double arrivedAtPoint() {
        return expStart;
    }

    private void showBanner(String text) {
        banner = text;
        bannerUntil = sessionSeconds + 4;
    }

    private void showToast(String text, int colour) {
        toast = text;
        toastColour = colour;
        toastUntil = sessionSeconds + 3;
    }

    /* ---------- light and weather ---------- */

    /**
     * Time of day from the rowing clock (so resting does not burn daylight), and weather spells that
     * ease in over half a minute. Sets the sky colours, the fog colour and how lit the world is.
     */
    private void updateSky(float dt) {
        dayMinute = (float) ((activeSeconds / 60.0) % DAY_MINUTES);
        int k = 0;
        while (k < KF_MIN.length - 2 && dayMinute >= KF_MIN[k + 1]) {
            k++;
        }
        dayPhase = k;
        float f = (dayMinute - KF_MIN[k]) / (KF_MIN[k + 1] - KF_MIN[k]);
        // Ease across each keyframe so the light lingers at golden hour rather than sliding through.
        f = f * f * (3 - 2 * f);
        int top = blend(KF_TOP[k], KF_TOP[k + 1], f);
        int bot = blend(KF_BOT[k], KF_BOT[k + 1], f);
        float baseLight = KF_LIGHT[k] + (KF_LIGHT[k + 1] - KF_LIGHT[k]) * f;

        // The first spell of a session is always fair; later ones are dealt from this session's seed.
        int spell = (int) (activeSeconds / WEATHER_SPELL_S);
        int kind = 0;
        if (spell > 0) {
            long hsh = (weatherSeed + spell * 0x9E3779B97F4A7C15L) * 0xff51afd7ed558ccdL;
            int roll = (int) ((hsh >>> 40) % 100);
            kind = roll < 40 ? 0 : roll < 65 ? 1 : roll < 85 ? 2 : 3;
        }
        float ease = Math.min(1f, dt / 30f);
        cloud += (WEATHER[kind][0] - cloud) * ease;
        rain += (WEATHER[kind][1] - rain) * ease;
        mist += (WEATHER[kind][2] - mist) * ease;

        float dark = 1f - baseLight;
        int grey = blend(0xFF8A949E, 0xFF10141A, dark);
        skyTop = blend(top, grey, cloud * 0.55f);
        skyBot = blend(bot, grey, cloud * 0.45f);
        light = baseLight * (1f - 0.18f * cloud - 0.08f * rain);
        litLevel = light;
        fogColour = blend(blend(skyBot, 0xFFB9C7B0, 0.4f * light), blend(0xFFC4CCD0, NIGHT_TINT, dark), mist * 0.6f);
    }

    /** A colour as the current light shows it: toward a blue-black as the day goes. */
    private int lit(int colour) {
        if (litLevel >= 0.999f) {
            return colour;
        }
        int a = colour & 0xFF000000;
        return a | (blend(colour, NIGHT_TINT, (1f - litLevel) * 0.85f) & 0x00FFFFFF);
    }

    /** A world colour: lit, then faded into the distance haze. */
    private int world(int colour, float fog) {
        return blend(lit(colour), fogColour, fog);
    }

    /* ---------- the weir ---------- */

    /**
     * A stone sill across the river. The boat cannot make way past it at all: the only way over is
     * {@link #WEIR_SECONDS} seconds of rating above the rower's own typical cadence, and the charge
     * bleeds back at once when the rate drops, so it has to be one burst rather than a dozen
     * half-hearted ones. Switched off on the cruise home - downstream you simply shoot it.
     */
    private void updateWeir(Seg near, Seg far, int firstIdx, float dt) {
        weirLift = Math.max(0f, weirLift - dt);
        if (dir < 0) {
            weirSeg = null;
            weirBlocking = false;
            weirCharge = 0f;
            return;
        }
        weirSeg = null;
        double nearStart = firstIdx * SEG_LEN;
        if (near.weir && nearStart + near.weirAt > along - 30) {
            weirSeg = near;
            weirBase = nearStart + near.weirAt;
            weirKey = near.key();
        } else if (far.weir) {
            weirSeg = far;
            weirBase = nearStart + SEG_LEN + far.weirAt;
            weirKey = far.key();
        }
        boolean open = weirSeg == null || weirsDone.contains(weirKey);
        boolean wasBlocking = weirBlocking;
        weirBlocking = !open && weirLift <= 0 && along >= weirBase - WEIR_STOP - 2f;
        // The rate to beat comes from the rower's own cadence, never a constant - and it eases by a
        // beat every WEIR_MERCY_SECONDS of being held, down to that cadence, so a sill can never be
        // a dead end. Held time is per sill, so a weir cleared quickly leaves the next one full.
        double centre = profile.typicalRate() > 10 ? profile.typicalRate() : 25.0;
        if (!weirKey.equals(weirHeldKey)) {
            weirHeldKey = weirKey;
            weirHeld = 0f;
        }
        if (weirBlocking) {
            weirHeld += dt;
        }
        float eased = Math.min(WEIR_RATE_OVER, weirHeld / WEIR_MERCY_SECONDS);
        weirTargetRate = Math.max(14, (int) Math.round(centre + WEIR_RATE_OVER - eased));
        if (weirBlocking && !wasBlocking) {
            showToast("WEIR!  BURST ABOVE " + weirTargetRate + " spm TO GET OVER", WARN);
        }
        if (!weirBlocking) {
            weirCharge = Math.max(0f, weirCharge - dt * 0.6f);
            return;
        }
        boolean hard = driving && rateNow >= weirTargetRate;
        if (hard) {
            // Rating well over the target gets the boat up faster, so a big lift is rewarded
            // rather than merely tolerated.
            float gain = Math.min(WEIR_MAX_GAIN, 1f + (rateNow - weirTargetRate) / 5f);
            weirCharge += gain * dt / WEIR_SECONDS;
        } else {
            weirCharge -= dt / WEIR_DECAY_SECONDS;
        }
        weirCharge = Math.max(0f, Math.min(1f, weirCharge));
        if (hard) {
            // Spray off the sill while the boat is being driven at it.
            if (Math.random() < 0.35) {
                fx.burst(getWidth() * (0.35f + (float) Math.random() * 0.3f), getHeight() * 0.62f,
                        4, dp(150f), 0.5f, dp(3f), 0xCCD8ECF2, true);
            }
        }
        if (weirCharge >= 1f) {
            weirsDone.add(weirKey);
            weirsVersion++;
            while (weirsDone.size() > 60) {
                java.util.Iterator<String> it = weirsDone.iterator();
                it.next();
                it.remove();
            }
            weirBlocking = false;
            weirCharge = 0f;
            weirHeld = 0f;
            weirLift = 1.6f;
            page.event("over");
            weirsThisSession++;
            bests.recordHighest("river.weirs", weirsThisSession);
            shake.kick(dp(14f));
            fx.burst(getWidth() * 0.5f, getHeight() * 0.66f, 46, dp(300f), 1.0f, dp(4f), 0xEEFFFFFF, true);
            showBanner("OVER THE WEIR!  ·  " + weirsThisSession + " THIS ROW");
        }
    }

    /* ---------- rapids ---------- */

    /** The rate the rapids and the weir are both judged against, read once a frame. */
    private void updateRate() {
        rateNow = status == null ? 0f
                : (float) (status.strokeRatePrecise > 0 ? status.strokeRatePrecise : status.strokeRate);
    }

    /** Picks the rapids in play, scores rocks crossed this frame, and steers the boat's line. */
    private void updateRapids(Seg near, Seg far, int firstIdx, float dt) {
        hitFlash = Math.max(0f, hitFlash - dt * 1.5f);
        hitStall = Math.max(0f, hitStall - dt);
        if (dir < 0) {
            // Nothing is at stake on the cruise home: the rapids are simply not run.
            rapSeg = null;
            inRapids = false;
            return;
        }
        double nearStart = firstIdx * SEG_LEN;
        rapSeg = null;
        if (near.rapids && prevAlong < nearStart + near.rapidsAt + RAPIDS_LEN) {
            rapSeg = near;
            rapBase = nearStart + near.rapidsAt;
        } else if (far.rapids) {
            rapSeg = far;
            rapBase = nearStart + SEG_LEN + far.rapidsAt;
        }
        double center = profile.typicalRate() > 10 ? profile.typicalRate() : 25.0;
        rateLo = (int) Math.floor(center - 2);
        rateHi = (int) Math.ceil(center + 2);
        boolean inBand = driving && rateNow >= rateLo && rateNow <= rateHi;
        rhythm += inBand ? dt / 1.2f : -dt / 3.5f;
        rhythm = Math.max(0f, Math.min(1f, rhythm));

        inRapids = false;
        if (rapSeg == null) {
            return;
        }
        double end = rapBase + RAPIDS_LEN;
        if (prevAlong < rapBase && along >= rapBase) {
            runCleared = 0;
            runHits = 0;
            runHitMask = 0;
            showToast("RAPIDS!  HOLD " + rateLo + "-" + rateHi + " spm", WARN);
        }
        inRapids = along >= rapBase && along < end;
        for (int k = 0; k < ROCKS; k++) {
            double rockAt = rapBase + ROCK_FIRST + k * ROCK_GAP;
            if (prevAlong < rockAt && along >= rockAt) {
                if (Math.abs(lateral - rapSeg.rocks[k]) < ROCK_HIT) {
                    runHits++;
                    runHitMask |= 1 << k;
                    dodgeStreak = 0;
                    hitFlash = 1f;
                    hitStall = 1.5f;
                    page.event("hit", k);
                    shake.kick(dp(16f));
                    fx.burst(getWidth() * 0.5f, getHeight() * 0.72f, 30, dp(260f), 0.8f, dp(4f), 0xEEFFFFFF, true);
                    showToast("CRUNCH!  BACK TO " + rateLo + "-" + rateHi + " spm", BAD);
                } else {
                    runCleared++;
                    dodgeStreak++;
                    bests.recordHighest("river.rapids", dodgeStreak);
                    page.event("clear", k);
                    fx.burst(getWidth() * (rapSeg.rocks[k] < lateral ? 0.3f : 0.7f), getHeight() * 0.6f,
                            12, dp(140f), 0.5f, dp(3f), 0xCCBFE3FF, true);
                }
            }
        }
        if (prevAlong < end && along >= end) {
            if (runHits == 0) {
                showBanner("CLEAN RUN  ·  " + ROCKS + " OF " + ROCKS + " ROCKS");
                fx.burst(getWidth() * 0.5f, getHeight() * 0.4f, 50, dp(260f), 1.1f, dp(3.5f), 0xFF35D0BA, true);
            } else {
                showBanner("THROUGH THE RAPIDS  ·  " + runCleared + " OF " + ROCKS + " CLEAN");
            }
        }
    }

    /** Where the current puts the boat: on the safe line while the rate holds, onto the rock if not. */
    private float rapidsTarget() {
        if (rapSeg == null) {
            return 0f;
        }
        for (int k = 0; k < ROCKS; k++) {
            double rockAt = rapBase + ROCK_FIRST + k * ROCK_GAP;
            if (rockAt > along && rockAt - along < ROCK_GAP + 8f) {
                float rock = rapSeg.rocks[k];
                float safe = rock > 0 ? -SAFE_LINE : SAFE_LINE;
                return rock + (safe - rock) * rhythm;
            }
        }
        return 0f;
    }

    /* ---------- traffic ---------- */

    private void updateTraffic(float dt) {
        double typical = profile.typicalSpeed() > 1 ? profile.typicalSpeed() : 3.85;
        int active = 0;
        for (Traffic t : traffic) {
            if (!t.active) {
                continue;
            }
            t.pos += t.speed * dt;
            t.phase += dt * (t.kind == KAYAK ? 2.4f : t.kind == SCULL ? 1.7f : 1.3f);
            double z = (t.pos - along) * dir;
            if (!t.passed && z < 0) {
                t.passed = true;
                passedToday++;
                passedLifetime++;
                showToast((dir > 0 ? "OVERTOOK A " : "PASSED A ") + TRAFFIC_NAME[t.kind] + "  ·  "
                        + passedToday + " THIS ROW", ACCENT);
                fx.burst(getWidth() * (t.lane < lateral ? 0.12f : 0.88f), getHeight() * 0.7f, 18, dp(160f),
                        0.7f, dp(3f), 0xFFF5C518, true);
            }
            if (z < -12) {
                t.active = false;
            } else if (z > (t.kind == SCULL ? 160 : LOOK + 30)) {
                t.active = false;
                if (!t.passed) {
                    showToast("THE " + TRAFFIC_NAME[t.kind] + " GOT AWAY", BAD);
                }
            } else {
                active++;
            }
        }
        boolean rapidsNear = rapSeg != null && rapBase + RAPIDS_LEN > along - 20 && rapBase - along < LOOK + 60;
        boolean weirNear = weirSeg != null && weirBase - along < LOOK + 60 && weirBase > along - 20;
        if (!started || rapidsNear || weirNear || active >= 2 || sessionSeconds < nextSpawnAt
                || boat.value() < 1f) {
            return;
        }
        for (Traffic t : traffic) {
            if (t.active) {
                continue;
            }
            double roll = Math.random();
            t.kind = roll < 0.45 ? KAYAK : roll < 0.8 ? ROWBOAT : SCULL;
            // Kayaks and rowboats are caught in a couple of minutes at any honest pace. The sculler
            // sits at 80-90% of your typical speed, 90 m up: hold your pace and you reel it in, ease
            // off to your low end and it pulls away.
            double frac = t.kind == KAYAK ? 0.55 + Math.random() * 0.2
                    : t.kind == ROWBOAT ? 0.45 + Math.random() * 0.15
                    : 0.8 + Math.random() * 0.1;
            t.speed = (float) (typical * frac);
            t.pos = along + dir * (t.kind == SCULL ? 90 : LOOK * 0.6);
            t.lane = (Math.random() < 0.5 ? -1f : 1f) * (6f + (float) Math.random() * 4f);
            t.phase = (float) (Math.random() * 6);
            t.passed = false;
            t.colour = HULLS[(int) (Math.random() * HULLS.length)];
            t.active = true;
            break;
        }
        nextSpawnAt = sessionSeconds + 10 + Math.random() * 12;
    }

    /* ---------- drawing ---------- */

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        stepRules(dt, w, h);
        if (page.covers()) {
            page.step();
            if (page.feedDue()) {
                page.feed(sceneState());
            }
            return;
        }
        drawFlat(c, dt, w, h);
    }

    /**
     * Everything the river does in one frame, in the order it has always been done, with nothing
     * drawn: it runs the same whether the 3D page or the old flat picture is on the screen.
     */
    private void stepRules(float dt, float w, float h) {
        prevAlong = along;
        fx.mute = page.covers();
        advance(dt);
        fx.step(dt, dp(300f));
        shake.step(dt);
        updateSky(dt);
        float speed = boat.value();

        // Curvature ahead, integrated to a centre-line offset relative to where the boat points.
        // The view spans at most two stretches (LOOK < SEG_LEN), so look each up once per frame. The
        // first version called curvatureAt() for every metre - 300 string keys and map lookups a
        // frame, thousands of short-lived objects a second on a tablet that stutters on garbage.
        angles[0] = 0f;
        offsets[0] = 0f;
        int firstIdx = segIndex(along);
        Seg near = segAt(firstIdx);
        Seg far = segAt(firstIdx + dir);
        double nearStart = firstIdx * (double) SEG_LEN;
        double nearEnd = nearStart + SEG_LEN;
        double farStart = Math.max(0, firstIdx + dir) * (double) SEG_LEN;
        for (int i = 0; i <= LOOK; i++) {
            // Downstream the boat's heading is reversed, so the bend at a given point reads the
            // other way round: the curvature is sampled behind the boat and negated.
            double s = along + dir * i;
            float k;
            if (s >= nearStart && s < nearEnd) {
                k = near.curvature((float) (s - nearStart));
            } else {
                k = far.curvature((float) Math.max(0, Math.min(SEG_LEN, s - farStart)));
            }
            k *= dir;
            angles[i + 1] = angles[i] + k;
            offsets[i + 1] = offsets[i] + (float) Math.sin(angles[i]);
        }
        updateRate();
        updateRapids(near, far, firstIdx, dt);
        updateWeir(near, far, firstIdx, dt);
        updateTraffic(dt);
        if (inRapids || (rapSeg != null && rapBase - along < ROCK_FIRST && rapBase - along > 0)) {
            lateral += (rapidsTarget() - lateral) * Math.min(1f, dt * 1.4f);
            lateral += steering() * 7f * dt;
        } else if (hasSteering()) {
            lateral += steering() * 7f * dt;
        } else {
            lateral += (0f - lateral) * Math.min(1f, dt);
        }
        lateral = Math.max(-HALF_WIDTH * 0.7f, Math.min(HALF_WIDTH * 0.7f, lateral));
        // 3.26: the camera rides the stroke. Everything drawn is game logic's world seen through a
        // camera that lunges on the drive and settles on the recovery; none of it feeds back into
        // the game. In the flat picture the pitch, zoom and roll are canvas transforms rather than a
        // moved horizon or focal length, so not one cached gradient has to be rebuilt as it pitches.
        updateCamera(dt, speed, w, h, h * 0.40f, h * 0.9f);
        settlePanels(w, h);
    }

    /**
     * What drawing the panels used to settle along the way: where the buttons are for a tap, how much
     * of the river is surveyed, when the postcard has landed. The panels are drawn a few times a second
     * over the 3D page, so it cannot wait for them.
     */
    private void settlePanels(float w, float h) {
        layMinimap(w, h);
        albumBtnL = dp(8f);
        albumBtnT = dp(PLATE_B + 8f);
        albumBtnR = dp(192f);
        albumBtnB = dp(PLATE_B + 54f);
        if (distanceToFork() < 450f && hasSteering() && Math.abs(steering()) > 0.6f) {
            pendingChoice = steering() < 0 ? 'L' : 'R';
        }
        if (dir < 0) {
            turnBtnL = dp(204f);
            turnBtnT = albumBtnT;
            turnBtnR = plateRight(w);
            turnBtnB = albumBtnB;
        } else {
            turnBtnR = -1f;
        }
        if (expArrived) {
            float left = w / 2f - dp(ARR_W) / 2f;
            float by = arrivalTop(h) + dp(94f);
            float bh = dp(84f);
            cruiseBtnL = left + dp(20f);
            cruiseBtnT = by;
            cruiseBtnR = w / 2f - dp(12f);
            cruiseBtnB = by + bh;
            pressBtnL = w / 2f + dp(12f);
            pressBtnT = by;
            pressBtnR = left + dp(ARR_W) - dp(20f);
            pressBtnB = by + bh;
        } else {
            cruiseBtnR = -1f;
            pressBtnR = -1f;
        }
        if (flyIn != null && ((float) (sessionSeconds - flyInAt) > 4.4f || albumOpen)) {
            flyIn = null;
        }
        if (albumOpen) {
            albumPage = Math.min(albumPage, Math.max(1, (album.size() + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE) - 1);
        }
        boolean moving = flyIn != null || inRapids || weirBlocking || weirLift > 0f
                || (expArrived && sessionSeconds - arrivedAt < 0.5);
        page.hudEvery(moving ? 60 : 200);
    }

    /** The arrival panel rises into place over its first third of a second. */
    private float arrivalTop(float h) {
        float pop = Math.min(1f, (float) (sessionSeconds - arrivedAt) / 0.35f);
        // Low, over the boat: the place you have rowed to stays in view above it.
        return h - dp(ARR_H) - dp(12f) + (1f - pop) * dp(40f);
    }

    /*
     * The panels are read from a rowing seat. Nothing on them is set smaller than SMALL (22 px on the tablet's
     * 1896), and what did not fit at that size has gone rather than shrunk.
     */
    private static final float SMALL = 18f;
    /** The foot of the plate top left, and the size of the arrival card, dp. */
    private static final float PLATE_B = 106f;
    private static final float ARR_W = 780f;
    private static final float ARR_H = 194f;

    private float plateRight(float w) {
        return Math.min(w * 0.46f, dp(540f));
    }

    /* ---------- what the 3D page is told ---------- */

    /** Stretches the page may need at once: three on our way, both arms of a fork, the arms we did not take. */
    private static final int SCENE_SEGS = 12;
    private final Seg[] sceneSeg = new Seg[SCENE_SEGS];
    private final Seg[] sceneParent = new Seg[SCENE_SEGS];
    private final int[] sceneTurn = new int[SCENE_SEGS];
    private int sceneCount;
    private int sceneNext;
    private int sceneIdx = -1;
    private int sceneDir;
    private String sceneRoute;
    private double sceneAlong;
    private long sceneAt;
    private float sceneRate;
    private final StringBuilder sb = new StringBuilder(800);

    /** What the page knows a stretch by: the same for the same river, every row. */
    private static int idOf(Seg s) {
        return (int) ((s.seed ^ (s.seed >>> 31)) & 0x7FFFFFFF);
    }

    private void addScene(String prefix, int index) {
        if (index < 0 || sceneCount >= SCENE_SEGS) {
            return;
        }
        Seg s = geom(prefix, index);
        for (int i = 0; i < sceneCount; i++) {
            if (sceneSeg[i] == s) {
                return;
            }
        }
        boolean first = index > 0 && index % SEGS_PER_FORK == 0;
        String up = first ? prefix.substring(0, prefix.length() - 1) : prefix;
        sceneSeg[sceneCount] = s;
        sceneParent[sceneCount] = index > 0 ? geom(up, index - 1) : null;
        sceneTurn[sceneCount] = !first ? 0 : prefix.charAt(prefix.length() - 1) == 'L' ? -1 : 1;
        sceneCount++;
    }

    /** The stretches round the boat, nearest first: our own way, then both arms of every fork in sight. */
    private void listScene(int idx) {
        sceneCount = 0;
        sceneNext = 0;
        int last = (route.length() + 1) * SEGS_PER_FORK - 1;    // the last stretch before an open choice
        addScene(prefixOf(idx), idx);
        for (int step = 1; step <= 2; step++) {
            for (int way = 1; way >= -1; way -= 2) {
                if (way < 0 && step > 1 && dir > 0) {
                    continue;       // two stretches back is out of sight
                }
                int i = idx + dir * way * step;
                if (i < 0) {
                    continue;
                }
                if (i <= last) {
                    addScene(prefixOf(i), i);
                    addOtherArm(i);
                } else {
                    addScene(route + 'L', i);
                    addScene(route + 'R', i);
                }
            }
        }
        addOtherArm(idx);
    }

    /** At a fork already taken, the arm that was not. */
    private void addOtherArm(int i) {
        int f = i / SEGS_PER_FORK;
        if (f < 1 || f > route.length() || i % SEGS_PER_FORK > 1) {
            return;
        }
        addScene(route.substring(0, f - 1) + (route.charAt(f - 1) == 'L' ? 'R' : 'L'), i);
    }

    /** The route as rowed, which never guesses at an open fork. */
    private String prefixOf(int index) {
        return route.substring(0, Math.min(route.length(), index / SEGS_PER_FORK));
    }

    private StringBuilder num(String key, double v, int places) {
        sb.append(",\"").append(key).append("\":");
        return num(v, places);
    }

    /** A number with a fixed number of places and no garbage: this runs forty times a message. */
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

    /**
     * One message to the page, about twenty a second: where the boat is and how it moves, the light
     * and weather, the other boats, the hazard in play, and the figures of ONE stretch of river. The
     * stretches take turns, so a page that has just opened knows them all within half a second and
     * nothing is lost if it missed one.
     */
    private CharSequence sceneState() {
        long now = System.currentTimeMillis();
        int idx = segIndex(along);
        if (idx != sceneIdx || dir != sceneDir || route != sceneRoute) {
            sceneIdx = idx;
            sceneDir = dir;
            sceneRoute = route;
            listScene(idx);
        }
        double gap = (now - sceneAt) / 1000.0;
        if (sceneAt > 0 && gap > 0.02 && gap < 0.5) {
            sceneRate = (float) ((along - sceneAlong) / gap);
        } else {
            sceneRate = dir * boat.value() - current;
        }
        sceneAt = now;
        sceneAlong = along;
        sb.setLength(0);
        sb.append("{\"d\":").append(dir);
        num("a", along, 3);
        num("v", sceneRate, 2);
        num("u", boat.value(), 2);
        num("w", current, 2);
        num("l", lateral, 2);
        num("c", camSurge, 3);
        num("cv", camSurgeVel, 2);
        num("b", bowLift, 3);
        num("r", camRoll, 2);
        num("o", camW > 0 ? (camPitch - bowLift * dp(22f)) / dp(1f) : 0, 2);
        num("p", phaseNow, 3);
        num("q", rising ? 1 : 0, 0);
        num("f", bladeLift, 2);
        num("s", bladeSquare, 2);
        num("e", effort, 2);
        num("m", dayMinute, 3);
        num("k", cloud, 2);
        num("n", rain, 2);
        num("i", mist, 2);
        num("t", season.index, 0);
        num("go", started ? 1 : 0, 0);
        num("on", idOf(segAt(idx)), 0);
        num("nx", idOf(segAt(idx + dir)), 0);
        if (hitFlash > 0f) {
            num("h", hitFlash, 2);
        }
        if (rapSeg != null) {
            num("ry", rhythm, 2);
        }
        if (weirSeg != null) {
            sb.append(",\"W\":[");
            num(weirCharge, 3).append(',');
            num(weirLift, 2).append(',').append(weirBlocking ? 1 : 0).append(',').append(weirsDone.contains(weirKey) ? 1 : 0)
                    .append(',').append(idOf(weirSeg)).append(']');
        }
        String sep = ",\"T\":[";
        for (int i = 0; i < TRAFFIC; i++) {
            Traffic t = traffic[i];
            if (!t.active) {
                continue;
            }
            int hull = 0;
            while (hull < HULLS.length - 1 && HULLS[hull] != t.colour) {
                hull++;
            }
            sb.append(sep).append('[').append(i).append(',').append(t.kind).append(',');
            num(t.pos, 2).append(',');
            num(dir * t.lane, 2).append(',');
            num(t.speed, 2).append(',');
            num(t.phase, 2).append(',').append(hull).append(',').append(t.passed ? 1 : 0).append(']');
            sep = ",";
        }
        if (sep.length() == 1) {
            sb.append(']');
        }
        if (dir > 0) {
            double point = expArrived ? arrivedTarget : expTarget;
            if (point - along < 1000 && point - along > -200) {
                sb.append(",\"D\":[");
                num(point, 1).append(',').append(expArrived ? arrivedKind : expKind).append(",\"")
                        .append(expArrived ? arrivedName : expName).append("\"]");
            }
        }
        if (sceneCount > 0) {
            Seg g = sceneSeg[sceneNext];
            Seg up = sceneParent[sceneNext];
            num("z", sceneCount, 0);
            sb.append(",\"g\":[").append(idOf(g)).append(',').append(up == null ? 0 : idOf(up)).append(',')
                    .append(g.index).append(',').append(sceneTurn[sceneNext]).append(',');
            num(g.curvA * 1e4, 4).append(',');
            num(g.curvB * 1e4, 4).append(',').append(g.landmark).append(',');
            num(g.landmarkAt, 1).append(',').append(g.landmarkLeft ? -1 : 1).append(',');
            num(g.rapids ? g.rapidsAt : -1, 1).append(',');
            num(g.weir ? g.weirAt : -1, 1).append(',').append(g.weir && weirsDone.contains(g.key()) ? 1 : 0);
            for (int k = 0; g.rapids && k < ROCKS; k++) {
                sb.append(',');
                num(g.rocks[k], 2);
            }
            sb.append(']');
            sceneNext = (sceneNext + 1) % sceneCount;
        }
        return sb.append('}');
    }

    /** The picture as it was before the 3D page, and still is if the page cannot run. */
    private void drawFlat(Canvas c, float dt, float w, float h) {
        bRows = 0; // nothing left over from a frame that threw
        updateFogFilters();
        float speed = boat.value();
        float yaw = angles[25] * 0.6f;
        float horizon = h * 0.40f;
        float focal = h * 0.9f;
        // Heading of this stretch where it began: enough to slide the far hills as the river turns.
        float worldHeading = segAt(segIndex(along)).h0;
        float ext = dp(48f);
        c.save();
        c.translate(0f, camPitch);
        c.rotate(camRoll, w / 2f, horizon);
        c.scale(camZoom, camZoom, w / 2f, horizon);

        // Sky, rebuilt only when its colours have moved: a shader per frame is garbage on the tablet.
        int key = (skyTop & 0xFFF8F8F8) * 31 + (skyBot & 0xFFF8F8F8);
        if (skyShader == null || key != skyShaderKey || skyShaderHorizon != horizon) {
            skyShader = new LinearGradient(0, 0, 0, horizon, skyTop, skyBot, Shader.TileMode.CLAMP);
            skyShaderKey = key;
            skyShaderHorizon = horizon;
        }
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(skyShader);
        c.drawRect(-ext, -ext, w + ext, horizon + 1, paint);
        paint.setShader(null);
        drawSunMoonStars(c, w, horizon);
        float hillShift = (float) ((worldHeading + yaw) * w * 0.8f);
        // 3.25: the clouds sit behind the hills, and the hills are three layers deep.
        drawSkyLife(c, w, horizon, hillShift);
        drawHills(c, w, horizon, hillShift);

        double forkDist = distanceToFork();
        char choice = choiceForNextFork();
        float fogReach = LOOK * (1f - 0.55f * mist);
        // The hard black line across the horizon: the strips start LOOK metres out, which is ~7 px
        // below the horizon, and the sky and hills stop 1 px below it, so the view's own black
        // background showed through. Fill that band with the farthest meadow colour - outside the
        // shake, so a jolt cannot open the gap again.
        paint.setColor(world(blend(season.grassA, season.grassB, 0.5f), 0.7f * Math.min(1f, LOOK / fogReach)));
        c.drawRect(-ext, horizon, w + ext, horizon + dp(16f), paint);

        c.save();
        c.translate(shake.dx, shake.dy);
        // The dolly: the scenery is drawn from where the camera is, a metre or two ahead of (or
        // behind) where the boat really is. Restored in finally, so nothing after this - the HUD,
        // the minimap, the next frame's logic - ever sees the shifted value.
        double alongTrue = along;
        along = alongTrue + dir * camSurge;
        // The fork is the same place in the world, so it is that much nearer the camera.
        double forkSeen = forkDist - camSurge;
        try {
            drawGround(c, w, h, horizon, focal, yaw, forkSeen, choice, fogReach);
            drawFlecks(c, w, h, horizon, focal, yaw, forkSeen);
            drawFloaters(c, w, h, horizon, focal, yaw, forkSeen, fogReach);
            drawSwirls(c, w, h, horizon, focal, yaw);
            drawBankLife(c, w, horizon, focal, yaw, forkSeen, fogReach);
            drawTrees(c, w, horizon, focal, yaw, fogReach);
            drawLandmarks(c, w, horizon, focal);
            // Far to near: the destination closes the river off at the top of the reach, and a weir
            // can stand between you and it.
            drawDestination(c, w, horizon, focal, yaw);
            drawWeir(c, w, horizon, focal, yaw);
            drawRocks(c, w, horizon, focal, yaw);
            drawTraffic(c, w, horizon, focal, yaw);
            drawSwans(c, w, h, horizon, focal, yaw, fogReach);
            drawRainRings(c, w, h, horizon);
            bFlush(c);
        } finally {
            along = alongTrue;
        }
        c.restore();
        drawNearAir(c, w, h, horizon, focal);
        drawFireflies(c, w, h);
        c.restore();

        drawSeasonAir(c, w, h, horizon);
        drawRain(c, w, h);
        c.save();
        c.translate(shake.dx * 0.4f, bowDy + shake.dy * 0.4f);
        drawBow(c, w, h, speed, dt);
        c.restore();
        if (hitFlash > 0) {
            paint.setColor(((int) (hitFlash * 90) << 24) | 0x00F0655D);
            c.drawRect(0, 0, w, h, paint);
        }
        if (dir < 0) {
            // Running with the river: speed lines sell the free ride home.
            Fx.speedLines(c, paint, w, h, speed + current, sessionSeconds, dp(1f));
        }
        fx.draw(this, c);
        bFlush(c);
        drawPanels(c, w, h);
    }

    /** The panels over the 3D page: the same ones, drawn on a clear view of their own. */
    private void drawOverlay(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w > 0 && h > 0) {
            drawPanels(c, w, h);
        }
    }

    private void drawPanels(Canvas c, float w, float h) {
        if (albumOpen) {
            drawAlbum(c, w, h);
            return;
        }
        if (mapOpen) {
            drawBigMap(c, w, h);
            return;
        }
        drawMinimap(c, w, h);
        drawHud(c, w, h, boat.value(), distanceToFork(), choiceForNextFork());
        drawRapidsPanel(c, w);
        drawWeirPanel(c, w, h);
        drawArrivalPanel(c, w, h);
        drawFlyIn(c, w, h);
    }

    /* ---------- 3.26 motion: the camera, the stroke and what the blades leave behind ---------- */

    /**
     * Steps the camera and the oars once a frame, from the real stroke. The drive is read from
     * {@link #strokePhase()} with a little hysteresis so a flicker in the pulse meter mid-drive
     * cannot fake a second catch. Without pulses (a dropout) the oars fall back to the timed stroke
     * the stroke counter starts, as they did before 3.26.
     */
    private void updateCamera(float dt, float speed, float w, float h, float horizon, float focal) {
        camHorizon = horizon;
        camFocal = focal;
        camW = w;
        float d = Math.min(dt, 0.05f);
        if (d <= 0f) {
            return;
        }
        float ph = strokePhase();
        if (Math.abs(ph - rawPhaseLast) > 1e-4f) {
            lastPhaseMoveAt = sessionSeconds;
        }
        rawPhaseLast = ph;
        oarPhase = Math.min(2f, oarPhase + d / (oarPhase < 1f ? 0.8f : 1.6f));
        if (sessionSeconds - lastPhaseMoveAt > 4.0 && oarPhase < 2f) {
            ph = oarPhase < 1f ? oarPhase : 2f - oarPhase;
        }
        sinceCatch += d;
        sinceFinish += d;
        if (!rising) {
            phaseTrough = Math.min(phaseTrough, ph);
            if (ph > phaseTrough + 0.025f) {
                rising = true;
                phasePeak = ph;
                onCatch();
            }
        } else {
            phasePeak = Math.max(phasePeak, ph);
            if (ph < phasePeak - 0.025f) {
                rising = false;
                phaseTrough = ph;
                onFinish();
            }
        }
        phaseNow = ph;

        // How hard this rower is pulling, against their own typical power - never a constant.
        float typical = profile.typicalWatts() > 30 ? (float) profile.typicalWatts() : 129f;
        float wNow = status != null ? status.watts : 0f;
        effortW = Math.max(effortW * (float) Math.exp(-d / 2.5f), wNow);
        effort = Math.max(0.3f, Math.min(1.7f, effortW / typical));

        // The surge: how far the camera lunges ahead of the boat through a drive. Bigger for a
        // harder stroke, small while the boat is barely moving, and cut short on a rock.
        float pace = Math.max(0f, Math.min(1f, speed / 2.6f));
        float amp = started ? (0.55f + 0.85f * effort) * pace : 0f;
        if (hitStall > 0f) {
            amp *= 0.35f;
        }
        float s = ph * ph * (3f - 2f * ph);
        camSurgeVel += (CAM_K * (amp * s - camSurge) - CAM_DAMP * camSurgeVel) * d;
        camSurge += camSurgeVel * d;
        if (hitFlash > lastHitFlash + 0.5f) {
            // Struck a rock: the boat stops dead and the camera lurches.
            camSurgeVel -= 3f;
        }
        lastHitFlash = hitFlash;
        float liftTarget = Math.max(-0.35f, Math.min(1f, camSurgeVel / 2.2f));
        if (weirBlocking) {
            // Held at the sill, every drive shoves the bow up the face.
            liftTarget = Math.max(liftTarget, 0.6f * ph);
        }
        bowLift += (liftTarget - bowLift) * Math.min(1f, d * (liftTarget > bowLift ? 12f : 7f));
        vApp = Math.max(0f, speed + camSurgeVel);
        foamMeters += vApp * d;

        // At rest the boat rocks on the water; under way only a little.
        float rest = 1f - Math.max(0f, Math.min(1f, speed / 1.5f));
        double t = sessionSeconds;
        float bob = (float) Math.sin(t * 1.25) * dp(3.5f) * (0.3f + 0.7f * rest);
        camRoll = (float) Math.sin(t * 0.83 + 1.1) * (0.2f + 0.6f * rest);
        // Round 2: the drive has to read from the seat. About 30 px of relative motion between the
        // horizon and the bow over a 2.4 s stroke, plus a 4.5% push in: unmistakable, and slow and
        // smooth enough (one swell per stroke, eased both ways) not to swim.
        camPitch = bowLift * dp(22f) + bob;
        camZoom = 1f + 0.045f * Math.max(0f, bowLift);
        bowDy = -bowLift * dp(14f) + bob * 0.5f;

        // The blades: buried on the drive, popped out and feathered at the finish, carried forward
        // clear of the water, then rolled square and lowered just before the catch.
        float lift;
        float square;
        boolean idle = !rising && ph <= 0.001f && sinceFinish > 2.5f;
        if (rising) {
            lift = 0f;
            square = 1f;
        } else if (idle) {
            lift = 0f;
            square = 0f;
        } else if (ph < 0.2f) {
            lift = 0.25f;
            square = 1f;
        } else {
            lift = 1f;
            square = sinceFinish < 0.12f ? 1f : 0f;
        }
        bladeLift += (lift - bladeLift) * Math.min(1f, d * (rising ? 22f : 9f));
        bladeSquare += (square - bladeSquare) * Math.min(1f, d * 11f);

        // What the blades leave on the river.
        if (rising && bladeLift < 0.3f) {
            churnClock += d;
            if (churnClock > 0.12f) {
                churnClock = 0f;
                for (int k = 0; k < 2; k++) {
                    float side = k == 0 ? -1f : 1f;
                    spawnSwirl(bladeWaterX[k], bladeWaterY[k], false, 0.42f + 0.2f * effort, 2.2f, 0f);
                    for (int i = 0; i < 2; i++) {
                        fx.spawn(bladeWaterX[k], bladeWaterY[k] + bowDy,
                                side * dp(40f + 90f * (float) Math.random()), -dp(60f + 120f * (float) Math.random()) * effort,
                                0.45f, dp(3f), 0xD8E8F6FA, true);
                    }
                }
            }
        } else if (!rising && bladeLift > 0.35f) {
            dripClock += d;
            ringClock += d;
            if (dripClock > 0.075f) {
                dripClock = 0f;
                for (int k = 0; k < 2; k++) {
                    fx.spawn(bladeTipX[k] + (float) (Math.random() - 0.5) * dp(10f), bladeTipY[k] + bowDy + dp(4f),
                            0f, dp(30f), 0.35f, dp(2.4f), 0xD0D8ECF2, true);
                }
            }
            if (ringClock > 0.22f) {
                ringClock = 0f;
                for (int k = 0; k < 2; k++) {
                    spawnSwirl(bladeTipX[k], bladeTipWaterY[k], true, 0.22f, 0.9f, 0.3f);
                }
            }
        }
        for (int i = 0; i < SWIRLS; i++) {
            if (swLife[i] > 0f) {
                swAge[i] += d;
                // Carried down the river with the current, like everything else on the water.
                swS[i] -= current * d;
                if (swAge[i] >= swLife[i]) {
                    swLife[i] = 0f;
                }
            }
        }
    }

    /** The blades go in: a check of the camera, a splash thrown up, the first puddle. */
    private void onCatch() {
        sinceCatch = 0f;
        churnClock = 0f;
        page.event("catch", effort);
        camSurgeVel -= 0.45f * effort * (started ? 1f : 0f);
        int n = 8 + (int) (6 * Math.min(1f, effort));
        for (int k = 0; k < 2; k++) {
            float side = k == 0 ? -1f : 1f;
            float x = bladeWaterX[k];
            float y = bladeWaterY[k] + bowDy;
            for (int i = 0; i < n; i++) {
                fx.spawn(x + (float) (Math.random() - 0.5) * dp(40f), y,
                        side * dp(-30f + 110f * (float) Math.random()), -dp(150f + 190f * (float) Math.random()),
                        0.6f, dp(3.2f + 1.5f * (float) Math.random()), 0xE6EEF8FB, true);
            }
            spawnSwirl(bladeWaterX[k], bladeWaterY[k], false, 0.5f, 2.4f, 0f);
        }
    }

    /** The blades come out: spray thrown back off them, and the big puddle left where they were. */
    private void onFinish() {
        sinceFinish = 0f;
        dripClock = 0f;
        page.event("finish", effort);
        ringClock = 0f;
        for (int k = 0; k < 2; k++) {
            float side = k == 0 ? -1f : 1f;
            float x = bladeWaterX[k];
            float y = bladeWaterY[k] + bowDy;
            for (int i = 0; i < 7; i++) {
                fx.spawn(x, y, side * dp(60f + 120f * (float) Math.random()), -dp(90f + 110f * (float) Math.random()),
                        0.5f, dp(2.8f), 0xD8E8F6FA, true);
            }
            spawnSwirl(bladeWaterX[k], bladeWaterY[k], false, 0.75f, 2.6f, 0f);
        }
    }

    /**
     * Pins a puddle (or a drip ring) to the water under a point of the boat layer: undoes the
     * camera's pitch and zoom, projects back to metres ahead and across, and stores it in the
     * river's own frame so it stays where it was made while the boat runs on.
     */
    private void spawnSwirl(float bx, float by, boolean ring, float size, float life, float delay) {
        float w = camW;
        float horizon = camHorizon;
        float focal = camFocal;
        if (w <= 0f || focal <= 0f) {
            return;
        }
        float yl = horizon + (by + bowDy - camPitch - horizon) / camZoom;
        float xl = w / 2f + (bx - w / 2f) / camZoom;
        if (yl - horizon < dp(6f)) {
            return;
        }
        float z = CAM_H * focal / (yl - horizon);
        if (z < 0.8f || z > 60f) {
            return;
        }
        int zi = Math.max(0, Math.min(LOOK, (int) z));
        float yaw = angles[25] * 0.6f;
        float u = focal / z;
        int i = swNext;
        swNext = (swNext + 1) % SWIRLS;
        swS[i] = along + dir * (camSurge + z);
        swX[i] = (xl - w / 2f) / u + lateral - offsets[zi] + yaw * z;
        swAge[i] = -delay;
        swLife[i] = life;
        swSize[i] = size;
        swSpin[i] = (bx < w / 2f ? -1f : 1f) * (160f + 120f * (float) Math.random());
        swRing[i] = ring;
    }

    /** The puddles: a dark eye, a white rim and two arcs spinning as they spread and fade astern. */
    private void drawSwirls(Canvas c, float w, float h, float horizon, float focal, float yaw) {
        int light2 = blend(skyBot, 0xFFFFFFFF, 0.6f) & 0x00FFFFFF;
        int deep = blend(lit(season.waterB), 0xFF02080E, 0.55f) & 0x00FFFFFF;
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < SWIRLS; i++) {
            if (swLife[i] <= 0f || swAge[i] < 0f) {
                continue;
            }
            float f = swAge[i] / swLife[i];
            float z = (float) ((swS[i] - along) * dir);
            if (z < 0.6f || z > 60f) {
                continue;
            }
            int zi = Math.max(0, Math.min(LOOK, (int) z));
            float u = focal / z;
            float x = w / 2f + (offsets[zi] + swX[i] - lateral - yaw * z) * u;
            float y = horizon + CAM_H * u;
            if (y > h + dp(80f) || x < -dp(200f) || x > w + dp(200f)) {
                continue;
            }
            float flat = Math.min(0.75f, CAM_H / z);
            float r = swSize[i] * (0.45f + 0.75f * (float) Math.sqrt(f)) * u;
            float fade = (float) Math.pow(1f - f, 1.3f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.2f, Math.min(dp(6f), 0.045f * u)));
            if (swRing[i]) {
                paint.setColor(((int) (0xB0 * fade) << 24) | light2);
                c.drawOval(x - r, y - r * flat, x + r, y + r * flat, paint);
                paint.setStyle(Paint.Style.FILL);
                continue;
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(((int) (0x70 * fade) << 24) | deep);
            c.drawOval(x - r * 0.75f, y - r * 0.75f * flat, x + r * 0.75f, y + r * 0.75f * flat, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(((int) (0x90 * fade) << 24) | light2);
            c.drawOval(x - r, y - r * flat, x + r, y + r * flat, paint);
            // The two spinning arms: stroked arcs of an ellipse are rasterised on the CPU, so they
            // go into the batch, drawn over all the swirls' rims at the end.
            int arm = ((int) (0xE0 * fade) << 24) | light2;
            float sw = Math.max(1.2f, Math.min(dp(6f), 0.045f * u));
            float start = swSpin[i] * swAge[i];
            float al = x - r * 0.55f;
            float at = y - r * 0.55f * flat;
            float ar = x + r * 0.55f;
            float ab = y + r * 0.55f * flat;
            bArc(c, al, at, ar, ab, start, 110f, sw, arm);
            bArc(c, al, at, ar, ab, start + 180f, 110f, sw, arm);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        bFlush(c);
    }

    /**
     * Foam flecks on the water close to the boat, each drawn as the streak it makes in a short
     * shutter: on the drive they stretch toward you, in the glide they shrink to dots. This is the
     * speedometer the eye reads without looking - things passing close sell speed far better than
     * the horizon does.
     */
    private void drawFlecks(Canvas c, float w, float h, float horizon, float focal, float yaw, double forkDist) {
        boolean fork = dir > 0 && forkDist < LOOK;
        double ct = current * sessionSeconds;
        float zNear = CAM_H * focal / Math.max(1f, h + dp(20f) - horizon);
        float zFar = 22f;
        double sA = along + dir * zNear;
        double sB = along + dir * zFar;
        long r0 = (long) Math.ceil((Math.min(sA, sB) + ct) / FLECK_ROW) - 1;
        long r1 = (long) Math.floor((Math.max(sA, sB) + ct) / FLECK_ROW);
        int rgb = blend(skyBot, 0xFFFFFFFF, 0.55f) & 0x00FFFFFF;
        float blur = 0.04f + vApp * 0.06f;
        for (long r = r0; r <= r1; r++) {
            long hsh = r * 0xD1B54A32D192ED03L + 0x1234567L;
            for (int k = 0; k < 3; k++) {
                hsh = hsh * 6364136223846793005L + 1442695040888963407L;
                double s = r * FLECK_ROW - ct + (((hsh >>> 52) & 0xFF) / 255f) * FLECK_ROW;
                float z = (float) ((s - along) * dir);
                if (z < zNear * 0.8f || z > zFar || (fork && z > forkDist)) {
                    continue;
                }
                float lane = ((((hsh >>> 33) & 0xFFFF) / 65535f) * 1.9f - 0.95f) * HALF_WIDTH;
                int zi = Math.max(0, Math.min(LOOK, (int) z));
                float u = focal / z;
                float x = w / 2f + (offsets[zi] + lane - lateral - yaw * z) * u;
                float y = horizon + CAM_H * u;
                float z2 = z + blur;
                float u2 = focal / z2;
                float x2 = w / 2f + (offsets[zi] + lane - lateral - yaw * z2) * u2;
                float y2 = horizon + CAM_H * u2;
                float fade = Math.min(1f, (zFar - z) / 8f);
                bCapsule(c, x, y, x2, y2, Math.max(1.2f, Math.min(dp(7f), 0.035f * u)),
                        ((int) (0x90 * fade) << 24) | rgb);
            }
        }
        bFlush(c);
    }

    /**
     * What floats on the river with the season - ice pans in winter, leaves in autumn, blossom in
     * spring, lily pads in summer - pinned to the water and carried by the current, so they slide
     * past the hull and under the oars at the boat's real speed. Big enough to read from the seat.
     */
    private void drawFloaters(Canvas c, float w, float h, float horizon, float focal, float yaw,
                              double forkDist, float fogReach) {
        boolean fork = dir > 0 && forkDist < LOOK;
        boolean pads = season.index == RiverExplorerSeason.SUMMER;
        // Lily pads are rooted; everything else drifts.
        double ct = pads ? 0.0 : current * sessionSeconds;
        float zNear = CAM_H * focal / Math.max(1f, h + dp(40f) - horizon);
        float zFar = 55f;
        double sA = along + dir * zNear;
        double sB = along + dir * zFar;
        long r0 = (long) Math.ceil((Math.min(sA, sB) + ct) / FLOAT_ROW) - 1;
        long r1 = (long) Math.floor((Math.max(sA, sB) + ct) / FLOAT_ROW);
        float occupancy = pads ? 0.35f : season.index == RiverExplorerSeason.WINTER ? 0.5f : 0.55f;
        double t = sessionSeconds;
        // Far to near, so a nearer one overlaps a further one.
        for (long r = dir > 0 ? r1 : r0; dir > 0 ? r >= r0 : r <= r1; r -= dir) {
            long hsh = (r * 0x9E3779B97F4A7C15L) ^ 0x5DEECE66DL;
            hsh *= 0xff51afd7ed558ccdL;
            hsh ^= hsh >>> 31;
            if (((hsh >>> 8) & 0xFFFF) / 65535f > occupancy) {
                continue;
            }
            double s = r * FLOAT_ROW - ct + (((hsh >>> 24) & 0xFF) / 255f) * FLOAT_ROW;
            if (whiteAt(s)) {
                continue;
            }
            float z = (float) ((s - along) * dir);
            if (z < zNear || z > zFar || (fork && z > forkDist)) {
                continue;
            }
            float lane = ((((hsh >>> 33) & 0xFFFF) / 65535f) * 1.7f - 0.85f) * HALF_WIDTH;
            int zi = Math.max(0, Math.min(LOOK, (int) z));
            float u = focal / z;
            float x = w / 2f + (offsets[zi] + lane - lateral - yaw * z) * u;
            float bob = (float) Math.sin(t * 1.7 + (hsh & 63)) * 0.03f * u;
            float y = horizon + CAM_H * u + bob;
            if (x < -dp(150f) || x > w + dp(150f)) {
                continue;
            }
            float flat = Math.min(0.8f, CAM_H / z);
            float fog = Math.min(1f, z / fogReach) * 0.7f;
            float r1f = ((hsh >>> 48) & 0xFF) / 255f;
            switch (season.index) {
                case RiverExplorerSeason.WINTER: {
                    // An ice pan: a pale top over a blue-green skirt seen through the water.
                    float half = (0.4f + 0.8f * r1f) * u;
                    float lobe = (((hsh >>> 40) & 0xFF) / 255f - 0.5f) * half;
                    float vr = half * flat;
                    paint.setColor(0x99000000 | (world(0xFF6F93A8, fog) & 0x00FFFFFF));
                    c.drawOval(x - half * 1.08f, y - vr * 0.6f, x + half * 1.08f, y + vr * 1.3f, paint);
                    paint.setColor(world(lit(0xFFE6F0F6), fog));
                    c.drawOval(x - half, y - vr, x + half, y + vr * 0.8f, paint);
                    c.drawOval(x + lobe - half * 0.6f, y - vr * 1.1f, x + lobe + half * 0.6f, y + vr * 0.5f, paint);
                    paint.setColor(0x70FFFFFF);
                    c.drawOval(x + lightSide * half * 0.2f - half * 0.5f, y - vr * 0.9f,
                            x + lightSide * half * 0.2f + half * 0.4f, y - vr * 0.2f, paint);
                    break;
                }
                case RiverExplorerSeason.AUTUMN: {
                    // A leaf turning slowly as it drifts.
                    float len = (0.22f + 0.18f * r1f) * u;
                    float ang = (float) ((hsh & 0x3FF) * 0.35 + t * (((hsh >>> 12) & 1) == 0 ? 12 : -12));
                    int col = (hsh & 3) == 0 ? 0xFFC2661F : (hsh & 3) == 1 ? 0xFFE0922B
                            : (hsh & 3) == 2 ? 0xFFB8401E : 0xFFD9B23A;
                    c.save();
                    c.translate(x, y);
                    c.scale(1f, flat);
                    c.rotate(ang);
                    paint.setColor(0x40000000);
                    c.drawOval(-len, -len * 0.42f + len * 0.15f, len, len * 0.42f + len * 0.15f, paint);
                    paint.setColor(world(lit(col), fog));
                    c.drawOval(-len, -len * 0.42f, len, len * 0.42f, paint);
                    paint.setStrokeWidth(Math.max(1f, len * 0.08f));
                    paint.setColor(world(lit(0xFF6B3A12), fog));
                    c.drawLine(-len * 1.25f, 0f, len * 0.85f, 0f, paint);
                    c.restore();
                    break;
                }
                case RiverExplorerSeason.SPRING: {
                    // A raft of blossom: five petals round a golden eye, and a stray pair beside it.
                    float pr = Math.max(1.5f, 0.07f * u);
                    float ring = 0.13f * u;
                    paint.setColor(world(lit(0xFFFFD6E8), fog));
                    for (int p = 0; p < 5; p++) {
                        double pa = p * 1.2566 + r1f * 3;
                        c.drawCircle(x + (float) Math.cos(pa) * ring, y + (float) Math.sin(pa) * ring * flat, pr, paint);
                    }
                    c.drawCircle(x + 0.45f * u, y + 0.1f * u * flat, pr * 0.8f, paint);
                    c.drawCircle(x + 0.55f * u, y - 0.08f * u * flat, pr * 0.7f, paint);
                    paint.setColor(world(lit(0xFFF5C518), fog));
                    c.drawCircle(x, y, pr * 0.8f, paint);
                    break;
                }
                default: {
                    // A lily pad with its notch, and now and then a flower standing up off it.
                    float rr = (0.35f + 0.35f * r1f) * u;
                    float notch = (hsh >>> 20 & 0xFF) * 1.4f;
                    rect.set(x - rr, y - rr * flat, x + rr, y + rr * flat);
                    // Each pad is two convex wedges overlapping by 4 degrees: one 324 degree wedge
                    // is concave, which Skia rasterises on the CPU every frame.
                    paint.setColor(world(lit(0xFF2F6B2A), fog));
                    c.drawArc(rect, notch + 18f, 164f, true, paint);
                    c.drawArc(rect, notch + 178f, 164f, true, paint);
                    rect.set(x - rr * 0.8f, y - rr * flat * 0.8f, x + rr * 0.8f, y + rr * flat * 0.8f);
                    paint.setColor(world(lit(0xFF4E8F3A), fog));
                    c.drawArc(rect, notch + 22f, 160f, true, paint);
                    c.drawArc(rect, notch + 178f, 160f, true, paint);
                    if (((hsh >>> 30) & 3) == 0) {
                        float fr = 0.12f * u;
                        paint.setColor(world(lit(0xFFFFF4F8), fog));
                        c.drawOval(x - fr * 1.4f, y - fr * 1.1f, x + fr * 1.4f, y + fr * 0.2f, paint);
                        paint.setColor(world(lit(0xFFFFC2D8), fog));
                        c.drawOval(x - fr * 0.6f, y - fr * 1.5f, x + fr * 0.6f, y - fr * 0.2f, paint);
                    }
                    break;
                }
            }
        }
    }

    /**
     * The season's air seen up close: snow, blossom, leaves or thistledown in the metres in front
     * of the bow, rushing past as the boat moves. Each flake streaks for the distance the camera
     * covers in a short shutter, so on the drive the air streams at you and in the glide it hangs.
     */
    private void drawNearAir(Canvas c, float w, float h, float horizon, float focal) {
        int n;
        float size;
        float fall;
        int colA;
        int colB;
        switch (season.airKind) {
            case RiverExplorerSeason.AIR_SNOW:
                n = 30;
                size = 0.035f;
                fall = 0.9f;
                colA = 0xEEFFFFFF;
                colB = 0xCCE8F0FF;
                break;
            case RiverExplorerSeason.AIR_BLOSSOM:
                n = 18;
                size = 0.05f;
                fall = 0.5f;
                colA = 0xEEFFD6E8;
                colB = 0xDDFFFFFF;
                break;
            case RiverExplorerSeason.AIR_LEAVES:
                n = 12;
                size = 0.08f;
                fall = 0.7f;
                colA = 0xEEE0922B;
                colB = 0xEEC2661F;
                break;
            default:
                n = 12;
                size = 0.025f;
                fall = 0.15f;
                colA = 0x99FFF8E0;
                colB = 0x77FFFFFF;
                break;
        }
        double t = sessionSeconds;
        float period = 16f;
        float blur = 0.05f + vApp * 0.045f;
        for (int i = 0; i < n; i++) {
            long hsh = (i + 101) * 0x9E3779B97F4A7C15L;
            hsh ^= hsh >>> 29;
            hsh *= 0xBF58476D1CE4E5B9L;
            hsh ^= hsh >>> 32;
            float r1 = ((hsh >>> 8) & 0xFFFF) / 65535f;
            float r2 = ((hsh >>> 24) & 0xFFFF) / 65535f;
            float r3 = ((hsh >>> 40) & 0xFFFF) / 65535f;
            float zz = (float) (((r1 * period - foamMeters - t * 0.3) % period + period) % period);
            float z = 0.7f + zz;
            float x0 = (r2 * 2f - 1f) * 6.5f + (float) Math.sin(t * (0.7 + r3) + i) * 0.35f;
            float y0 = (float) (((r3 * 3.4 - t * fall * (0.7 + 0.6 * r2)) % 3.4 + 3.4) % 3.4);
            float u = focal / z;
            float x = w / 2f + x0 * u;
            float y = horizon + (CAM_H - y0) * u;
            if (x < -dp(40f) || x > w + dp(40f) || y < -dp(40f) || y > h + dp(40f)) {
                continue;
            }
            float z2 = z + blur;
            float u2 = focal / z2;
            float x2 = w / 2f + x0 * u2;
            float y2 = horizon + (CAM_H - y0) * u2;
            float fade = Math.min(1f, Math.min((period + 0.7f - z) / 2.5f, (z - 0.7f) / 0.6f));
            if (fade <= 0f) {
                continue;
            }
            float rad = Math.min(dp(10f), Math.max(dp(1.2f), size * u));
            if (season.airKind == RiverExplorerSeason.AIR_LEAVES) {
                rad *= 0.45f + 0.55f * Math.abs((float) Math.sin(t * 3 + i));
            }
            int col = (i & 1) == 0 ? colA : colB;
            bCapsule(c, x2, y2, x, y, rad * 2f, ((int) (((col >>> 24) & 0xFF) * fade) << 24) | (col & 0x00FFFFFF));
        }
        bFlush(c);
    }

    /**
     * Swans on the water every so often, pinned to the river. Close in on a pair and they rear
     * up, run along the surface beating their wings, and lift off up the river ahead of you - big
     * enough to read from the seat, and a beat of life that only rowing toward it sets off.
     * Decoration only: nothing scores, and nothing is saved.
     */
    private void drawSwans(Canvas c, float w, float h, float horizon, float focal, float yaw, float fogReach) {
        double t = sessionSeconds;
        double sNear = along + dir * 2.0;
        double sFar = along + dir * 160.0;
        long n0 = (long) Math.floor(Math.min(sNear, sFar) / SWAN_STEP) - 1;
        long n1 = (long) Math.floor(Math.max(sNear, sFar) / SWAN_STEP);
        for (long n = dir > 0 ? n1 : n0; dir > 0 ? n >= n0 : n <= n1; n -= dir) {
            long hsh = (n * 0xC2B2AE3D27D4EB4FL) ^ 0x165667B19E3779F9L;
            hsh *= 0xff51afd7ed558ccdL;
            hsh ^= hsh >>> 33;
            if (((hsh >>> 8) & 0xFF) > 110) {
                continue;
            }
            double s0 = n * SWAN_STEP + 20.0 + ((hsh >>> 16) & 0xFF) / 255.0 * (SWAN_STEP - 40.0);
            if (whiteAt(s0)) {
                continue;
            }
            float baseZ = (float) ((s0 - along) * dir);
            // Startled once the boat is close: remember when, so they keep going if you stop.
            int slot = -1;
            for (int k = 0; k < SWAN_SLOTS; k++) {
                if (swanId[k] == n) {
                    slot = k;
                }
            }
            if (slot < 0 && started && baseZ < 30f && baseZ > 0f) {
                int oldest = 0;
                for (int k = 1; k < SWAN_SLOTS; k++) {
                    if (swanT0[k] < swanT0[oldest]) {
                        oldest = k;
                    }
                }
                swanId[oldest] = n;
                swanT0[oldest] = t;
                slot = oldest;
            }
            float e = slot >= 0 ? (float) (t - swanT0[slot]) : -1f;
            if (e > 11f) {
                continue;
            }
            float side = ((hsh >>> 24) & 1) == 0 ? -1f : 1f;
            float lane0 = side * (5f + ((hsh >>> 28) & 0xFF) / 255f * 5f);
            for (int b = 0; b < 2; b++) {
                // Each bird of the pair a beat behind the other.
                float eb = e < 0f ? -1f : Math.max(0f, e - b * 0.35f);
                float run = eb < 0.5f ? 0f : eb - 0.5f;
                float dist = run < 2f ? 2.4f * run * run : 9.6f + 9.6f * (run - 2f);
                float lift = run < 1.6f ? 0f : (run - 1.6f) * (1.2f + 0.25f * (run - 1.6f));
                float z = baseZ + b * 1.8f + dist;
                if (z < 3f || z > LOOK) {
                    continue;
                }
                float lane = lane0 + side * (b * 1.3f + run * 0.6f)
                        + (eb < 0f ? (float) Math.sin(t * 0.4 + b * 2 + (hsh & 15)) * 0.4f : 0f);
                int zi = Math.max(0, Math.min(LOOK, (int) z));
                float u = focal / z;
                float x = w / 2f + (offsets[zi] + lane - lateral - yaw * z) * u;
                float water = horizon + CAM_H * u;
                float y = water - lift * u;
                float fog = Math.min(1f, z / fogReach) * 0.7f;
                float beat = eb < 0.25f ? 0f : (float) Math.sin(eb * (lift > 0f ? 15.0 : 19.0) + b);
                drawSwan(c, x, y, water, u, fog, eb, beat, lift > 0f, (float) Math.sin(t * 2.2 + b * 1.7 + n));
            }
        }
    }

    /** One swan from behind: body, S of the neck, black-knobbed orange bill, and wings when alarmed. */
    private void drawSwan(Canvas c, float x, float y, float water, float u, float fog, float e, float beat,
                          boolean flying, float idle) {
        int white = world(lit(0xFFF6F7F2), fog);
        int shade = world(lit(0xFFC9CED2), fog);
        boolean alarmed = e >= 0f;
        if (!flying) {
            // Its reflection and the wake it pushes.
            paint.setColor(0x30000000 | (white & 0x00FFFFFF));
            c.drawOval(x - 0.55f * u, water, x + 0.55f * u, water + 0.22f * u, paint);
        }
        // Wings: raised in alarm, beating as it runs and climbs.
        if (alarmed) {
            float span = flying ? 1.15f : 0.95f;
            float up = 0.25f + 0.85f * (beat * 0.5f + 0.5f);
            paint.setColor(shade);
            for (int s = -1; s <= 1; s += 2) {
                path.rewind();
                path.moveTo(x + s * 0.15f * u, y - 0.25f * u);
                path.quadTo(x + s * span * 0.6f * u, y - (0.25f + up * 0.9f) * u,
                        x + s * span * u, y - (0.1f + up * 0.75f) * u);
                path.quadTo(x + s * span * 0.6f * u, y - 0.15f * u, x + s * 0.2f * u, y - 0.05f * u);
                path.close();
                c.drawPath(path, paint);
            }
        }
        paint.setColor(white);
        c.drawOval(x - 0.42f * u, y - 0.42f * u, x + 0.42f * u, y + 0.05f * u, paint);
        // The neck: tall and still on the water, stretched forward and low in flight.
        float sway = alarmed ? 0f : idle * 0.06f;
        float nx = x + sway * u;
        float top = flying ? 0.55f : 1.0f;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(1.5f, 0.13f * u));
        c.drawLine(x, y - 0.3f * u, nx, y - top * u, paint);
        c.drawCircle(nx, y - top * u - 0.04f * u, Math.max(1.2f, 0.11f * u), paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setColor(world(lit(0xFFE8853A), fog));
        c.drawCircle(nx, y - top * u + 0.02f * u, Math.max(1f, 0.045f * u), paint);
        if (alarmed && !flying && e > 0.4f) {
            // Running on the water: feet slapping up spray behind it.
            float slap = Math.abs(beat);
            paint.setColor(0xC8FFFFFF);
            c.drawOval(x - 0.5f * u, water - 0.12f * u * slap, x - 0.1f * u, water + 0.06f * u, paint);
            c.drawOval(x + 0.1f * u, water - 0.12f * u * (1f - slap), x + 0.5f * u, water + 0.06f * u, paint);
        }
    }

    /* ---------- 3.25 scenery: hills, ground, water, banks, trees ---------- */

    /**
     * A vertical gradient kept in slot {@code slot} and rebuilt only when its inputs move. Colours
     * are quantised to 5 bits a channel first, so a sky easing through the day rebuilds a handful of
     * shaders a minute rather than one a frame. The arrays are copied by LinearGradient.
     */
    private LinearGradient grad(int slot, float y0, float y1, int[] cols, float[] pos) {
        long key = 0x9E3779B97F4A7C15L;
        key = mixKey(key, Float.floatToIntBits(y0));
        key = mixKey(key, Float.floatToIntBits(y1));
        for (int i = 0; i < cols.length; i++) {
            cols[i] &= 0xFFF8F8F8;
            key = mixKey(key, cols[i]);
            key = mixKey(key, Float.floatToIntBits(pos[i]));
        }
        if (grads[slot] == null || gradKeys[slot] != key) {
            grads[slot] = new LinearGradient(0, y0, 0, y1, cols, pos, Shader.TileMode.CLAMP);
            gradKeys[slot] = key;
        }
        return grads[slot];
    }

    private static long mixKey(long h, int v) {
        h ^= v & 0xFFFFFFFFL;
        h *= 0xff51afd7ed558ccdL;
        return h ^ (h >>> 33);
    }

    private void ensureStrips(int n) {
        if (stripY.length >= n) {
            return;
        }
        stripY = new float[n];
        stripTop = new float[n];
        stripCx = new float[n];
        stripHalf = new float[n];
        stripSpread = new float[n];
        stripFog = new float[n];
        stripFoam = new int[n];
        stripSplit = new float[n];
        stripColL = new int[n];
        stripColR = new int[n];
    }

    /** Broken water: the rapids and the pour below a weir. Purely how it is drawn. */
    private boolean whiteAt(double s) {
        return (rapSeg != null && s > rapBase - 8 && s < rapBase + RAPIDS_LEN + 8)
                || (weirSeg != null && s > weirBase - 3 && s < weirBase + 26);
    }

    /**
     * The meadow on one bank ({@code side} -1 or +1 in world terms) at distance {@code s}: a
     * patchwork of fields 64 m long, each its own shade, some ripening toward the bank colour, with
     * a slow roll inside each so the ground recedes rather than reading as one flat card. Replaces
     * the 10 m light/dark bands, which read as stripes.
     */
    private int fieldColour(double s, int side, float fog) {
        long f = (long) Math.floor((s + (side > 0 ? 29.0 : 0.0)) / 64.0);
        long hsh = (f * 0x9E3779B97F4A7C15L) ^ (side > 0 ? 0x632BE59BD9B4E019L : 0x2545F4914F6CDD1DL);
        hsh *= 0xff51afd7ed558ccdL;
        hsh ^= hsh >>> 29;
        float shade = ((hsh >>> 40) & 0xFF) / 255f;
        int base = blend(season.grassA, season.grassB, shade);
        base = blend(base, 0xFF16300F, 0.05f + 0.16f * (((hsh >>> 24) & 0xFF) / 255f));
        if (((hsh >>> 16) & 3) == 0) {
            base = blend(base, season.bank, 0.26f);
        }
        float roll = (float) Math.sin(s * 0.11 + side * 1.7) * 0.5f + 0.5f;
        base = blend(base, 0xFF0E1E0A, roll * 0.07f);
        return world(base, fog * 0.7f);
    }

    private float chCentre(int j, int ch) {
        return stripCx[j] + ch * stripSpread[j];
    }

    private float chHalf(int j, int ch) {
        return ch == 0 ? stripHalf[j] : stripHalf[j] * 0.8f;
    }

    /**
     * A band of channel {@code ch} (0 main, -1/+1 the fork's branches) between strips from..to,
     * bounded by offsets {@code a} and {@code b} from its centre in units of its half-width: -1..1
     * is the water, 1..1.09 the right bank. Returns false when there is nothing to draw.
     */
    private boolean bandPath(Path p, int ch, int from, int to, float a, float b, float horizon) {
        p.rewind();
        if (to - from < 2) {
            return false;
        }
        for (int j = from; j < to; j++) {
            float x = chCentre(j, ch) + a * chHalf(j, ch);
            if (j == from) {
                p.moveTo(x, stripY[j]);
            } else {
                p.lineTo(x, stripY[j]);
            }
        }
        if (to == stripCount) {
            p.lineTo(chCentre(to - 1, ch) + a * chHalf(to - 1, ch), horizon + 1f);
            p.lineTo(chCentre(to - 1, ch) + b * chHalf(to - 1, ch), horizon + 1f);
        }
        for (int j = to - 1; j >= from; j--) {
            p.lineTo(chCentre(j, ch) + b * chHalf(j, ch), stripY[j]);
        }
        p.close();
        return true;
    }

    /** The line at offset {@code a} along channel {@code ch}, for stroking a bank's edge. */
    private boolean edgePath(Path p, int ch, int from, int to, float a, float horizon) {
        p.rewind();
        if (to - from < 2) {
            return false;
        }
        for (int j = from; j < to; j++) {
            float x = chCentre(j, ch) + a * chHalf(j, ch);
            if (j == from) {
                p.moveTo(x, stripY[j]);
            } else {
                p.lineTo(x, stripY[j]);
            }
        }
        if (to == stripCount) {
            p.lineTo(chCentre(to - 1, ch) + a * chHalf(to - 1, ch), horizon + 1f);
        }
        return true;
    }

    /**
     * Three ranges, far to near: blue mountains, the valley's own hills, and the far bank's woods
     * as a scalloped tree line. Each slides with the river's heading at its own rate, so the view
     * has parallax, and each fades into the haze at its foot.
     */
    private void drawHills(Canvas c, float w, float horizon, float hillShift) {
        bFlush(c);
        for (int layer = 0; layer < 3; layer++) {
            float step = dp(layer == 0 ? 120f : layer == 1 ? 72f : 30f);
            float par = layer == 0 ? 0.3f : layer == 1 ? 0.55f : 0.85f;
            float maxH = dp(layer == 0 ? 92f : layer == 1 ? 52f : 18f);
            float minH = dp(layer == 0 ? 36f : layer == 1 ? 16f : 7f);
            int colour;
            float haze;
            if (layer == 0) {
                colour = blend(0xFF7890AE, skyBot, 0.3f);
                haze = 0.32f;
            } else if (layer == 1) {
                colour = blend(0xFF4E6B5C, season.grassB, 0.45f);
                haze = 0.16f;
            } else {
                colour = blend(blend(season.foliageA, season.foliageB, 0.5f), 0xFF14201A, 0.5f);
                haze = 0.08f;
            }
            int top = blend(lit(colour), fogColour, haze + mist * 0.5f);
            int foot = blend(top, fogColour, 0.42f + mist * 0.3f);
            float period = step * 16;
            float shift = ((hillShift * par) % period + period) % period;
            int k = -(int) Math.ceil(shift / step) - 2;
            float px = k * step + shift;
            float py = horizon - hillHeight(k, layer, minH, maxH);
            // The silhouette as a polyline: the same peaks, shoulders and curves the path had, the
            // curves sampled six times each, then filled down to the horizon as one mesh.
            int nPts = 0;
            hx[nPts] = px;
            hy[nPts] = py;
            nPts++;
            float curX = px;
            float curY = py;
            while (px < w + step && nPts < HILL_PTS - 8) {
                k++;
                float nx = k * step + shift;
                float ny = horizon - hillHeight(k, layer, minH, maxH);
                if (layer == 0) {
                    // Mountains keep their peaks, with a shoulder between each pair.
                    hx[nPts] = (px + nx) / 2f + step * 0.12f;
                    hy[nPts] = Math.max(py, ny) + (horizon - Math.max(py, ny)) * 0.3f;
                    nPts++;
                    hx[nPts] = nx;
                    hy[nPts] = ny;
                    nPts++;
                    curX = nx;
                    curY = ny;
                } else {
                    float cxq;
                    float cyq;
                    float ex;
                    float ey;
                    if (layer == 1) {
                        cxq = px;
                        cyq = py;
                        ex = (px + nx) / 2f;
                        ey = (py + ny) / 2f;
                    } else {
                        // A crown per tree.
                        cxq = (px + nx) / 2f;
                        cyq = Math.min(py, ny) - step * 0.45f;
                        ex = nx;
                        ey = ny;
                    }
                    for (int q = 1; q <= 6; q++) {
                        float tq = q / 6f;
                        float a0 = (1 - tq) * (1 - tq);
                        float a1 = 2 * (1 - tq) * tq;
                        float a2 = tq * tq;
                        hx[nPts] = a0 * curX + a1 * cxq + a2 * ex;
                        hy[nPts] = a0 * curY + a1 * cyq + a2 * ey;
                        nPts++;
                    }
                    curX = ex;
                    curY = ey;
                }
                px = nx;
                py = ny;
            }
            if (nPts < 2) {
                continue;
            }
            // Three rows: a 1 px fringe above the silhouette, the silhouette, and the horizon. The
            // gradient ran top to foot over horizon-maxH..horizon, which is linear in y, so the
            // vertex colours reproduce it exactly.
            float gy0 = horizon - maxH;
            for (int i = 0; i < nPts; i++) {
                int i0 = Math.max(0, i - 1);
                int i1 = Math.min(nPts - 1, i + 1);
                float dx = hx[i1] - hx[i0];
                float sl = Math.abs(dx) < 1e-3f ? 6f : Math.min(6f, (float) Math.sqrt(1f + sq((hy[i1] - hy[i0]) / dx)));
                float fv = 0.5f * sl;
                float y0 = hy[i] - fv;
                float y1 = hy[i] + fv;
                int c1 = lerpArgb(top, foot, (y1 - gy0) / maxH);
                int v0 = i * 2;
                int v1 = (nPts + i) * 2;
                int v2 = (2 * nPts + i) * 2;
                hv[v0] = hx[i];
                hv[v0 + 1] = y0;
                hv[v1] = hx[i];
                hv[v1 + 1] = y1;
                hv[v2] = hx[i];
                hv[v2 + 1] = horizon + 1f;
                hc[i] = lerpArgb(top, foot, (y0 - gy0) / maxH) & 0x00FFFFFF;
                hc[nPts + i] = c1;
                hc[2 * nPts + i] = foot;
            }
            c.drawBitmapMesh(white(), nPts - 1, 2, hv, 0, hc, 0, meshPaint);
        }
    }

    private static float sq(float v) {
        return v * v;
    }

    private static final int HILL_PTS = 1600;
    private final float[] hx = new float[HILL_PTS];
    private final float[] hy = new float[HILL_PTS];
    private final float[] hv = new float[HILL_PTS * 6];
    private final int[] hc = new int[HILL_PTS * 3];

    private static float hillHeight(int k, int layer, float minH, float maxH) {
        int m = ((k % 16) + 16) % 16;
        long hsh = (m * 0x9E3779B97F4A7C15L + layer * 0x632BE59BD9B4E019L) * 0xff51afd7ed558ccdL;
        hsh ^= hsh >>> 31;
        return minH + (maxH - minH) * (((hsh >>> 40) & 0xFFFF) / 65535f);
    }

    /**
     * The ground, near to far, one strip per 3 px as before: each strip is a distance ahead and
     * paints the meadows. The river is then drawn over them as smooth polygons from the recorded
     * strips - water with the sky's reflection, the banks' reflections, ripples and glitter, then
     * the banks themselves - and the haze is laid along the horizon last.
     */
    private void drawGround(Canvas c, float w, float h, float horizon, float focal, float yaw,
                            double forkDist, char choice, float fogReach) {
        boolean fork = dir > 0 && forkDist < LOOK;
        // 3.26: the ground runs a little past the bottom and the sides of the view, because the
        // camera now pitches, rolls and zooms with the stroke and must never open a gap at an edge.
        float bottom = h + dp(24f);
        float ext = dp(48f);
        int cap = (int) ((bottom - horizon) / dp(3f)) + 4;
        ensureStrips(cap);
        ensureBands(cap + 2);
        double t = sessionSeconds;
        int n = 0;
        int main = -1;
        for (float y = bottom; y > horizon + 2 && n < cap; y -= dp(3f)) {
            float z = CAM_H * focal / (y - horizon);
            if (z > LOOK) {
                break;
            }
            int zi = (int) z;
            float fog = Math.min(1f, z / fogReach);
            float cx = w / 2f + (offsets[zi] - lateral - yaw * z) * focal / z;
            float half = HALF_WIDTH * focal / z;
            double s = along + dir * z;
            // The meadows are recorded, not drawn: they go into the batch as one mesh below.
            stripSplit[n] = Math.max(-ext, Math.min(w + ext, cx));
            stripColL[n] = fieldColour(s, -dir, fog);
            stripColR[n] = fieldColour(s, dir, fog);
            boolean beyond = fork && z > forkDist;
            if (beyond && main < 0) {
                main = n;
            }
            stripY[n] = n == 0 ? bottom + 2f : y - dp(1f);
            stripTop[n] = y - dp(3f);
            stripCx[n] = cx;
            stripHalf[n] = half;
            stripSpread[n] = beyond ? (float) (z - forkDist) * FORK_ANGLE * focal / z : 0f;
            stripFog[n] = fog;
            int foam = 0;
            if (!beyond && whiteAt(s)) {
                // Broken water: pale, streaked with foam that races toward the boat.
                int band = (int) Math.floor(s * 0.45 + t * 2.2) % 3;
                foam = band == 0 ? 0xB8 : band == 1 ? 0x70 : 0x38;
            }
            stripFoam[n] = foam;
            n++;
        }
        stripCount = n;
        stripMain = main < 0 ? n : main;
        if (n < 2) {
            return;
        }
        // The meadows: each strip was a pair of 3 px rectangles split at the river's centre; now a
        // row of the mesh at the strip's middle, its two colours meeting at the same split.
        {
            int m = 0;
            qy[m] = stripTop[0] + dp(3f) + 1f;
            q0[m] = -ext;
            q1[m] = stripSplit[0];
            q2[m] = w + ext;
            m++;
            for (int j = 0; j < n; j++) {
                qy[m] = stripTop[j] + dp(1.5f);
                q0[m] = -ext;
                q1[m] = stripSplit[j];
                q2[m] = w + ext;
                m++;
            }
            qy[m] = stripTop[n - 1];
            q0[m] = -ext;
            q1[m] = stripSplit[n - 1];
            q2[m] = w + ext;
            m++;
            for (int side = 0; side < 2; side++) {
                bReserve(c, m + 2);
                bPoint(side == 0 ? q0[0] : q1[0], qy[0]);
                for (int i = 0; i < m; i++) {
                    int j = Math.max(0, Math.min(n - 1, i - 1));
                    int col = side == 0 ? stripColL[j] : stripColR[j];
                    if (side == 0) {
                        bRow(q0[i], qy[i], col, q1[i], qy[i], col);
                    } else {
                        bRow(q1[i], qy[i], col, q2[i], qy[i], col);
                    }
                }
                bPoint(side == 0 ? q0[m - 1] : q1[m - 1], qy[m - 1]);
            }
        }
        int bFrom = Math.max(0, stripMain - 1);
        int channels = fork ? 3 : 1;

        // The water. Its edges are aliased on purpose - they sit under the banks' anti-aliased lips.
        waterColours(horizon, h, focal, fogReach);
        for (int k = 0; k < channels; k++) {
            int ch = k == 0 ? 0 : k == 1 ? -1 : 1;
            if (bandEdges(ch, k == 0 ? 0 : bFrom, k == 0 ? stripMain : n, -1f, 1f, horizon) > 0) {
                for (int i = 0; i < qn; i++) {
                    qc[i] = gradAt(cols5, pos5, 5, horizon, h, qy[i]);
                }
                emitBand(c, false);
            }
        }
        if (fork) {
            // The branch not taken lies in shadow.
            if (bandEdges(choice == 'L' ? 1 : -1, bFrom, n, -1f, 1f, horizon) > 0) {
                for (int i = 0; i < qn; i++) {
                    qc[i] = 0x591A2A33;
                }
                emitBand(c, true);
            }
        }
        // Broken water, narrowed to each strip's top edge so it never steps past the bank.
        for (int j = 0; j < stripMain; j++) {
            if (stripFoam[j] == 0) {
                continue;
            }
            float top = stripTop[j];
            float bot = (j == 0 ? bottom : stripTop[j - 1]) + 1f;
            float ht = stripHalf[j] * (top - horizon) / Math.max(1f, top + dp(3f) - horizon);
            int col = (stripFoam[j] << 24) | (world(0xFFE4F3F7, stripFog[j] * 0.6f) & 0x00FFFFFF);
            bReserve(c, 4);
            bPoint(stripCx[j] - ht, bot);
            bRow(stripCx[j] - ht, bot, col, stripCx[j] + ht, bot, col);
            bRow(stripCx[j] - ht, top, col, stripCx[j] + ht, top, col);
            bPoint(stripCx[j] - ht, top);
        }
        // The banks and their woods reflected along each edge of the water.
        int refl = blend(lit(blend(season.foliageA, season.foliageB, 0.5f)), 0xFF050C08, 0.62f);
        cols3[0] = 0x30000000 | (blend(refl, fogColour, 0.5f) & 0x00FFFFFF);
        cols3[1] = 0x60000000 | (refl & 0x00FFFFFF);
        cols3[2] = 0x80000000 | (refl & 0x00FFFFFF);
        pos3[0] = 0f;
        pos3[1] = 0.25f;
        pos3[2] = 1f;
        for (int k = 0; k < channels; k++) {
            int ch = k == 0 ? 0 : k == 1 ? -1 : 1;
            int from = k == 0 ? 0 : bFrom;
            int to = k == 0 ? stripMain : n;
            for (int side = -1; side <= 1; side += 2) {
                if (bandEdges(ch, from, to, side * 1f, side * 0.86f, horizon) > 0) {
                    for (int i = 0; i < qn; i++) {
                        qc[i] = gradAt(cols3, pos3, 3, horizon, h, qy[i]);
                    }
                    emitBand(c, true);
                }
            }
        }

        drawWaterMarks(c, w, h, horizon, focal, yaw, forkDist, fork, fogReach);

        // The banks: earth fading into the distance, a dark wet line at the water and a dry lip
        // where they meet the meadow.
        int bank = lit(season.bank);
        cols3[0] = blend(bank, fogColour, Math.min(1f, LOOK / fogReach) * 0.7f);
        cols3[1] = blend(bank, fogColour, Math.min(1f, 50f / fogReach) * 0.7f);
        cols3[2] = blend(bank, 0xFF000000, 0.12f);
        pos3[0] = 0f;
        pos3[1] = Math.min(0.95f, CAM_H * focal / 50f / (h - horizon));
        pos3[2] = 1f;
        for (int k = 0; k < channels; k++) {
            int ch = k == 0 ? 0 : k == 1 ? -1 : 1;
            int from = k == 0 ? 0 : bFrom;
            int to = k == 0 ? stripMain : n;
            for (int side = -1; side <= 1; side += 2) {
                if (bandEdges(ch, from, to, side * 1f, side * 1.09f, horizon) > 0) {
                    for (int i = 0; i < qn; i++) {
                        qc[i] = gradAt(cols3, pos3, 3, horizon, h, qy[i]);
                    }
                    emitBand(c, true);
                }
            }
        }
        int wet = 0x99000000 | (blend(bank, 0xFF0A1014, 0.6f) & 0x00FFFFFF);
        int lip = 0x66000000 | (blend(bank, 0xFFFFF4DC, 0.3f) & 0x00FFFFFF);
        for (int k = 0; k < channels; k++) {
            int ch = k == 0 ? 0 : k == 1 ? -1 : 1;
            int from = k == 0 ? 0 : bFrom;
            int to = k == 0 ? stripMain : n;
            for (int side = -1; side <= 1; side += 2) {
                if (bandEdges(ch, from, to, side * 1f, side * 1f, horizon) > 0) {
                    emitStroke(c, dp(2.2f), wet);
                }
                if (bandEdges(ch, from, to, side * 1.09f, side * 1.09f, horizon) > 0) {
                    emitStroke(c, dp(1.5f), lip);
                }
            }
        }
        bFlush(c);

        // Haze along the horizon, thicker in mist: it is what makes the far end of the valley far.
        int hazeA = ((int) Math.min(0xC0, 0x50 + 0x70 * mist)) & 0xF0;
        int fogRgb = fogColour & 0x00FFFFFF;
        cols3[0] = fogRgb;
        cols3[1] = (hazeA << 24) | fogRgb;
        cols3[2] = fogRgb;
        pos3[0] = 0f;
        pos3[1] = 0.6f;
        pos3[2] = 1f;
        float hazeTop = horizon - dp(48f);
        float hazeBot = horizon + dp(32f);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(grad(G_HAZE, hazeTop, hazeBot, cols3, pos3));
        c.drawRect(-dp(40f), hazeTop, w + dp(40f), hazeBot, paint);
        paint.setShader(null);
    }

    /**
     * The water's colour down the screen: near the horizon it is mostly sky, seen at a grazing
     * angle; near the boat you look down into it and it goes deep. Stops at 300, 60, 20 and 8 m.
     */
    private void waterColours(float horizon, float h, float focal, float fogReach) {
        int wA = lit(season.waterA);
        int wB = lit(season.waterB);
        float span = Math.max(1f, h - horizon);
        cols5[0] = blend(blend(wA, skyBot, 0.62f), fogColour, Math.min(1f, LOOK / fogReach) * 0.6f);
        cols5[1] = blend(blend(wA, skyBot, 0.42f), fogColour, Math.min(1f, 60f / fogReach) * 0.6f);
        cols5[2] = blend(blend(wA, skyTop, 0.18f), fogColour, Math.min(1f, 20f / fogReach) * 0.6f);
        cols5[3] = blend(wA, wB, 0.5f);
        cols5[4] = blend(wB, 0xFF04101A, 0.3f);
        pos5[0] = 0f;
        pos5[1] = Math.min(0.9f, CAM_H * focal / 60f / span);
        pos5[2] = Math.min(0.93f, CAM_H * focal / 20f / span);
        pos5[3] = Math.min(0.96f, CAM_H * focal / 8f / span);
        pos5[4] = 1f;
    }

    /**
     * Ripples: short crests (sky-coloured) over troughs (deep water), scattered on rows every
     * {@link #RIPPLE_ROW} m of the water's own frame, so they shrink and crowd toward the horizon
     * and drift downstream at the season's current - a spring flood visibly runs. In broken water
     * they become longer white foam streaks that boil. Then the sun's glitter.
     */
    private void drawWaterMarks(Canvas c, float w, float h, float horizon, float focal, float yaw,
                                double forkDist, boolean fork, float fogReach) {
        double t = sessionSeconds;
        double ct = current * t;
        float zNear = CAM_H * focal / Math.max(1f, h - horizon);
        float zFar = 110f;
        double sA = along + dir * zNear;
        double sB = along + dir * zFar;
        long r0 = (long) Math.ceil((Math.min(sA, sB) + ct) / RIPPLE_ROW) - 1;
        long r1 = (long) Math.floor((Math.max(sA, sB) + ct) / RIPPLE_ROW);
        int crest = blend(skyBot, 0xFFFFFFFF, 0.3f) & 0x00FFFFFF;
        int trough = blend(lit(season.waterB), 0xFF02080E, 0.55f) & 0x00FFFFFF;
        int foamRgb = lit(0xFFF2FAFC) & 0x00FFFFFF;
        for (long r = r0; r <= r1; r++) {
            long hsh = r * 0x9E3779B97F4A7C15L;
            for (int k = 0; k < 4; k++) {
                hsh = hsh * 6364136223846793005L + 1442695040888963407L;
                double s = r * RIPPLE_ROW - ct + (((hsh >>> 52) & 0xFF) / 255f) * RIPPLE_ROW;
                float z = (float) ((s - along) * dir);
                if (z < zNear || z > zFar || (fork && z > forkDist)) {
                    continue;
                }
                boolean white = whiteAt(s);
                if (!white && k == 3) {
                    continue;
                }
                int zi = (int) z;
                float u = focal / z;
                float y = horizon + CAM_H * u;
                float fade = Math.min(1f, (zFar - z) / 35f) * (1f - 0.75f * Math.min(1f, z / fogReach));
                float lane = ((((hsh >>> 33) & 0xFFFF) / 65535f) * 1.8f - 0.9f) * HALF_WIDTH;
                float len = 0.7f + (((hsh >>> 20) & 0xFF) / 255f) * 1.6f;
                float wob = (float) Math.sin(t * (white ? 4.0 : 1.3) + r * 0.7 + k * 2.3) * (white ? 0.6f : 0.25f);
                float x = w / 2f + (offsets[zi] + lane + wob - lateral - yaw * z) * u;
                float hl = len * 0.5f * u;
                if (white) {
                    bLine(c, x - hl * 1.3f, y, x + hl * 1.3f, y, Math.max(1.5f, 0.08f * u),
                            ((int) (0xC8 * fade) << 24) | foamRgb);
                } else {
                    float th = Math.max(1f, 0.045f * u);
                    bLine(c, x - hl, y, x + hl, y, th, ((int) (0x60 * fade) << 24) | crest);
                    bLine(c, x - hl * 0.75f, y + th, x + hl * 0.75f, y + th, th,
                            ((int) (0x48 * fade) << 24) | trough);
                }
            }
        }
        drawGlitter(c, w, h, horizon, focal, yaw, forkDist, fork, zNear);
    }

    /** The sun's (or moon's) path of glitter on the water, under it and widening toward the boat. */
    private void drawGlitter(Canvas c, float w, float h, float horizon, float focal, float yaw,
                             double forkDist, boolean fork, float zNear) {
        float a = glintA * (1f - cloud * 0.85f) * (1f - rain * 0.7f);
        if (a < 0.04f) {
            return;
        }
        double t = sessionSeconds;
        int rgb = glintCol & 0x00FFFFFF;
        for (int i = 0; i < 40; i++) {
            double cyc = t * 1.6 + i * 0.618;
            long cycle = (long) cyc;
            float ph = (float) (cyc - cycle);
            long hsh = ((i + 1) * 0x9E3779B97F4A7C15L + cycle * 0xBF58476D1CE4E5B9L) * 0x94D049BB133111EBL;
            hsh ^= hsh >>> 31;
            float r1 = ((hsh >>> 40) & 0xFFFF) / 65535f;
            float r2 = ((hsh >>> 20) & 0xFFFF) / 65535f;
            float y = horizon + dp(3f) + r1 * r1 * (h - horizon - dp(3f));
            float z = CAM_H * focal / (y - horizon);
            if (z > LOOK || z < zNear || (fork && z > forkDist)) {
                continue;
            }
            int zi = (int) z;
            float u = focal / z;
            float cx = w / 2f + (offsets[zi] - lateral - yaw * z) * u;
            float spread = dp(18f) + (y - horizon) * 0.55f;
            float x = glintX + (r2 - 0.5f) * 2f * spread;
            if (Math.abs(x - cx) > HALF_WIDTH * u * 0.9f) {
                continue;
            }
            float tw = (float) Math.sin(Math.PI * ph);
            float len = Math.min(dp(46f), dp(3f) + u * 0.6f) * (0.5f + tw * 0.5f);
            bLine(c, x - len, y, x + len, y, Math.max(1.2f, Math.min(dp(3.5f), u * 0.04f)),
                    ((int) (235 * a * tw) << 24) | rgb);
        }
    }

    /**
     * Reeds at the water's edge, with bulrush heads, and tufts and flowers up the meadow near the
     * boat. Every 5 m of bank, from its own hash. Nothing is drawn on the fork's island.
     */
    private void drawBankLife(Canvas c, float w, float horizon, float focal, float yaw,
                              double forkDist, float fogReach) {
        boolean fork = dir > 0 && forkDist < LOOK;
        float step = 5f;
        double sNear = along + dir * 3.5;
        double sFar = along + dir * 90.0;
        long a = (long) Math.ceil(Math.min(sNear, sFar) / step);
        long b = (long) Math.floor(Math.max(sNear, sFar) / step);
        boolean winter = season.index == RiverExplorerSeason.WINTER;
        int reed = winter ? 0xFFB8A27A : blend(season.grassB, 0xFF4E5A22, 0.45f);
        int head = winter ? 0xFF8A7650 : 0xFF6B4A2B;
        int tuft = blend(season.grassB, 0xFF13260F, 0.35f);
        int flower = season.index == RiverExplorerSeason.SPRING ? 0xFFFFE3EF
                : season.index == RiverExplorerSeason.SUMMER ? 0xFFF5D547 : 0;
        double t = sessionSeconds;
        for (long n = dir > 0 ? b : a; dir > 0 ? n >= a : n <= b; n -= dir) {
            float z = (float) ((n * step - along) * dir);
            if (z < 3.5f || z > 90f || (fork && z > forkDist - 4f)) {
                continue;
            }
            int zi = (int) z;
            float u = focal / z;
            float gy = horizon + CAM_H * u;
            float fog = Math.min(1f, z / fogReach) * 0.7f;
            long hsh = (n * 0xD1B54A32D192ED03L) ^ 0x2545F4914F6CDD1DL;
            hsh *= 0xff51afd7ed558ccdL;
            hsh ^= hsh >>> 29;
            float centre = offsets[zi] - lateral - yaw * z;
            for (int side = -1; side <= 1; side += 2) {
                long hs = hsh >>> (side < 0 ? 0 : 20);
                if ((hs & 3) != 0) {
                    float out = HALF_WIDTH + 0.5f + ((hs >>> 3) & 7) * 0.12f;
                    float bx = w / 2f + (centre + side * out) * u;
                    float rh = (1.1f + ((hs >>> 6) & 7) * 0.08f) * u;
                    float sway = (float) Math.sin(t * 1.4 + n * 0.9 + side) * 0.12f * u * (1f + rain);
                    float rw = Math.max(1f, 0.05f * u);
                    int rc = world(reed, fog);
                    for (int k = -2; k <= 2; k++) {
                        float tip = bx + k * 0.24f * u + sway * (1f + Math.abs(k) * 0.2f);
                        bLine(c, bx + k * 0.05f * u, gy, tip, gy - rh * (1f - Math.abs(k) * 0.14f), rw, rc);
                    }
                    if ((hs & 4) != 0) {
                        bLine(c, bx + sway, gy - rh * 1.02f, bx + sway, gy - rh * 0.8f,
                                Math.max(1.5f, 0.11f * u), world(head, fog));
                    }
                }
                if (z < 45f) {
                    float tout = HALF_WIDTH + 2.5f + ((hs >>> 9) & 31) * 0.5f;
                    float tx = w / 2f + (centre + side * tout) * u;
                    float th = 0.35f * u;
                    float tw = Math.max(1f, 0.04f * u);
                    int tc = world(tuft, fog);
                    bLine(c, tx, gy, tx - 0.15f * u, gy - th, tw, tc);
                    bLine(c, tx, gy, tx + 0.02f * u, gy - th * 1.2f, tw, tc);
                    bLine(c, tx, gy, tx + 0.16f * u, gy - th * 0.9f, tw, tc);
                    if (flower != 0 && ((hs >>> 14) & 1) != 0) {
                        bDot(c, tx + 0.02f * u, gy - th * 1.25f, Math.max(1.2f, 0.07f * u), world(flower, fog));
                    }
                }
            }
        }
        bFlush(c);
    }

    /**
     * Trees along both banks, far to near. The run of tree numbers is taken in the direction of
     * travel, so the cruise home sees the same trees. 3.25: a second, deeper row of woodland stands
     * behind the first, from its own hash, so the original row is exactly where it always was.
     */
    private void drawTrees(Canvas c, float w, float horizon, float focal, float yaw, float fogReach) {
        bFlush(c);
        if (treeSeason != season) {
            // Sprites carry the season's colours; a new season (only ever set on entry) starts over.
            treeSeason = season;
            for (int mip = 0; mip < TREE_MIPS.length; mip++) {
                for (int v = 0; v < TREE_VARIANTS; v++) {
                    treeBin[mip][v] = 0;
                }
            }
        }
        treeBudget = 4;
        // Pass 0 lays every contact shadow into the batch as one op; pass 1 stands the trees on them.
        for (int pass = 0; pass < 2; pass++) {
            long treeA = (long) Math.ceil((along + dir * 3.0) / TREE_STEP);
            long treeB = (long) Math.floor((along + dir * (LOOK - 1.0)) / TREE_STEP);
            long firstTree = Math.min(treeA, treeB);
            long lastTree = Math.max(treeA, treeB);
            for (long n = dir > 0 ? lastTree : firstTree; dir > 0 ? n >= firstTree : n <= lastTree; n -= dir) {
                float z = (float) ((n * TREE_STEP - along) * dir);
                if (z < 3f || z > LOOK) {
                    continue;
                }
                int zi = Math.max(0, Math.min(LOOK, (int) z));
                float sy = horizon + CAM_H * focal / z;
                float fog = Math.min(1f, z / fogReach);
                long back = (n * 0x9E3779B97F4A7C15L) ^ 0x632BE59BD9B4E019L;
                back *= 0xff51afd7ed558ccdL;
                back ^= back >>> 31;
                if (((back >>> 9) & 3) != 0) {
                    boolean bl = ((back >>> 7) & 1) == 0;
                    float bout = HALF_WIDTH + 22f + ((back >>> 12) & 31);
                    float bxw = offsets[zi] + dir * (bl ? -bout : bout);
                    float bsx = w / 2f + (bxw - lateral - yaw * z) * focal / z;
                    drawTree(c, bsx, sy, (9.5f + ((back >>> 40) & 7) * 0.6f) * focal / z, back,
                            Math.min(1f, fog * 1.1f), pass);
                }
                long hsh = n * 2654435761L;
                boolean left = ((hsh >>> 7) & 1) == 0;
                float out = HALF_WIDTH + 5f + ((hsh >>> 12) & 15);
                float xw = offsets[zi] + dir * (left ? -out : out);
                float sx = w / 2f + (xw - lateral - yaw * z) * focal / z;
                drawTree(c, sx, sy, 9f * focal / z, hsh, fog, pass);
            }
            if (pass == 0) {
                bFlush(c);
            }
        }
    }

    /*
     * Tree sprites. Thirty-odd trees stand on screen, each 4-11 shapes, and the near conifers were
     * two concave paths apiece - rasterised on the CPU every frame. A tree further than ~50 m is now
     * one bitmap: baked unlit and unfogged at three sizes, per kind, crown width (four widths) and
     * leaf colour, and drawn through a LightingColorFilter that applies exactly the lit-then-fog
     * blend world() does. The light side is baked in quarter steps and re-baked a few sprites a
     * frame when the sun moves into a new step; until then the old bake is drawn. The sway is a skew
     * that moves the crown by the same amount the live drawing moves it. Trees nearer than that
     * are drawn live as before, every part of them convex for the GPU.
     */
    private static final int TREE_VARIANTS = 32;
    private static final int[] TREE_MIPS = {28, 56, 128};
    /** Largest drawn size, in px, each mip serves; beyond the last a tree is drawn live. */
    private static final float[] TREE_MIP_MAX = {34f, 68f, 140f};
    private static final int[] TREE_MIP_COST = {1, 1, 4};
    private final Bitmap[][] treeSpr = new Bitmap[3][TREE_VARIANTS];
    private final Bitmap[][] treeSpare = new Bitmap[3][TREE_VARIANTS];
    private final int[][] treeBin = new int[3][TREE_VARIANTS];
    private RiverExplorerSeason treeSeason;
    private int treeBudget;
    private final Canvas bakeCanvas = new Canvas();
    private final Matrix spriteM = new Matrix();
    private final Paint spritePaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private static final int FOG_LEVELS = 32;
    private final ColorFilter[] fogFilters = new ColorFilter[FOG_LEVELS + 1];
    private int fogFilterRgb = -1;
    private int fogFilterKq = -1;

    /** Crown width of bucket {@code wb} (0-3): the middle of the four hash values it stands for. */
    private static float treeWide(int wb) {
        return 0.9f + (wb * 4 + 1.5f) / 15f * 0.3f;
    }

    /** The light side quantised to a non-zero step: -4..-1, 1..4. */
    private static int lsBin(float ls) {
        int q = Math.max(1, Math.min(4, (int) Math.ceil(Math.abs(ls) * 4f)));
        return ls >= 0f ? q : -q;
    }

    private static float lsOfBin(int bin) {
        return Math.signum(bin) * (Math.abs(bin) - 0.5f) / 4f;
    }

    /** Called once a frame after the sky: drops the cached filters when the light or haze moves. */
    private void updateFogFilters() {
        float k = litLevel >= 0.999f ? 0f : (1f - litLevel) * 0.85f;
        int kq = Math.round(k * 64f);
        int rgb = fogColour & 0x00F8F8F8;
        if (kq != fogFilterKq || rgb != fogFilterRgb) {
            fogFilterKq = kq;
            fogFilterRgb = rgb;
            for (int i = 0; i <= FOG_LEVELS; i++) {
                fogFilters[i] = null;
            }
        }
    }

    /** The filter that turns an unlit colour c into world(c, f). Null when it is the identity. */
    private ColorFilter fogFilter(float f) {
        int q = Math.round(Math.max(0f, Math.min(0.7f, f)) / 0.7f * FOG_LEVELS);
        if (q == 0 && fogFilterKq == 0) {
            return null;
        }
        ColorFilter cf = fogFilters[q];
        if (cf == null) {
            float fq = q * 0.7f / FOG_LEVELS;
            float k = fogFilterKq / 64f;
            float mul = (1f - k) * (1f - fq);
            int mc = Math.max(0, Math.min(255, Math.round(mul * 255f)));
            int add = 0;
            for (int sh = 0; sh <= 16; sh += 8) {
                float v = ((NIGHT_TINT >> sh) & 0xFF) * k * (1f - fq) + ((fogColour >> sh) & 0xFF) * fq;
                add |= Math.max(0, Math.min(255, Math.round(v))) << sh;
            }
            cf = new LightingColorFilter((mc << 16) | (mc << 8) | mc, add);
            fogFilters[q] = cf;
        }
        return cf;
    }

    private int treeLeaf(int kind, long hsh) {
        int leaf = ((hsh >>> 20) & 1) == 0 ? season.foliageA : season.foliageB;
        if (kind >= 3) {
            leaf = blend(0xFF2C5233, season.foliageA, season.index == RiverExplorerSeason.WINTER ? 0f : 0.15f);
        }
        return leaf;
    }

    /**
     * One tree standing at (sx, sy), {@code size} px tall: a broadleaf with a lobed crown, a
     * two-tone conifer or a poplar, shaded away from the light and with a soft contact shadow. In
     * winter the broadleaves are bare and snowed on. Pass 0 draws its shadow, pass 1 the tree.
     */
    private void drawTree(Canvas c, float sx, float sy, float size, long hsh, float fog, int pass) {
        long m = hsh * 0xff51afd7ed558ccdL;
        m ^= m >>> 32;
        int kind = (int) ((m >>> 8) & 0xFFFF) % 6; // 0-2 broadleaf, 3-4 conifer, 5 poplar
        // Winter strips the broadleaves and poplars; the conifers stay green under snow.
        boolean bare = season.bareness > 0.6f && (kind < 3 || kind == 5);
        if (bare) {
            kind = 0;
        }
        float ls = lightSide;
        if (pass == 0) {
            int shA = (int) (0x40 * litLevel * (1f - fog));
            if (shA > 4) {
                bOval(c, sx - size * 0.30f - ls * size * 0.14f, sy - size * 0.045f,
                        sx + size * 0.30f - ls * size * 0.14f, sy + size * 0.035f, shA << 24);
            }
            return;
        }
        float f = fog * 0.7f;
        int wb = (int) (((m >>> 28) & 15) >> 2);
        float wide = treeWide(wb);
        float sway = (float) Math.sin(sessionSeconds * (0.8 + (m & 7) * 0.05) + (m & 63)) * size * (0.012f + rain * 0.02f);
        int leafBit = (int) ((hsh >>> 20) & 1);
        int leaf = treeLeaf(kind, hsh);
        int mip = -1;
        if (size >= dp(22f)) {
            for (int i = 0; i < TREE_MIPS.length; i++) {
                if (size <= TREE_MIP_MAX[i]) {
                    mip = i;
                    break;
                }
            }
        }
        if (mip >= 0) {
            int cls = bare ? 3 : kind >= 3 ? 1 : kind == 5 ? 2 : 0;
            int v = cls * 8 + wb * 2 + (cls == 0 || cls == 2 ? leafBit : 0);
            int bin = lsBin(ls);
            if (treeBin[mip][v] != bin && treeBudget >= TREE_MIP_COST[mip]) {
                treeBudget -= TREE_MIP_COST[mip];
                bakeTree(mip, v, bin, kind, bare, wide, leaf);
            }
            Bitmap spr = treeBin[mip][v] != 0 ? treeSpr[mip][v] : null;
            if (spr != null) {
                int sz = TREE_MIPS[mip];
                float k = size / sz;
                spriteM.setTranslate(-spr.getWidth() / 2f, -(spr.getHeight() - 3));
                spriteM.postScale(k, k);
                spriteM.postSkew(-sway / (0.7f * size), 0f);
                spriteM.postTranslate(sx, sy);
                spritePaint.setColorFilter(fogFilter(f));
                c.drawBitmap(spr, spriteM, spritePaint);
                return;
            }
        }
        paintTree(c, sx, sy, size, kind, bare, wide, leaf, ls, sway, f, true);
    }

    /** Bakes one sprite: the tree drawn unlit and unfogged, still, at the light step {@code bin}. */
    private void bakeTree(int mip, int v, int bin, int kind, boolean bare, float wide, int leaf) {
        int sz = TREE_MIPS[mip];
        int bw = 2 * (int) Math.ceil(0.56f * sz + 2f);
        int oy = (int) Math.ceil(1.14f * sz) + 2;
        int bh = oy + 3;
        // Two buffers a sprite, alternated: the one just drawn may still be on its way to the GPU.
        Bitmap b = treeSpare[mip][v];
        if (b == null) {
            b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        } else {
            b.eraseColor(0);
        }
        bakeCanvas.setBitmap(b);
        float savedLit = litLevel;
        litLevel = 1f;
        try {
            paintTree(bakeCanvas, bw / 2f, oy, sz, kind, bare, wide, leaf, lsOfBin(bin), 0f, 0f, false);
        } finally {
            litLevel = savedLit;
            bakeCanvas.setBitmap(null);
        }
        b.prepareToDraw();
        treeSpare[mip][v] = treeSpr[mip][v];
        treeSpr[mip][v] = b;
        treeBin[mip][v] = bin;
    }

    /** The tree's own shapes. {@code live} when drawn straight to the screen rather than baked. */
    private void paintTree(Canvas c, float sx, float sy, float size, int kind, boolean bare, float wide,
                           int leaf, float ls, float sway, float f, boolean live) {
        int bark = world(0xFF5A3E2B, f);
        if (size < dp(22f)) {
            paint.setColor(bark);
            c.drawRect(sx - size * 0.05f, sy - size * 0.45f, sx + size * 0.05f, sy, paint);
            paint.setColor(world(bare ? season.foliageB : leaf, f));
            if (kind >= 3 && kind <= 4) {
                path2.rewind();
                path2.moveTo(sx - size * 0.24f, sy - size * 0.2f);
                path2.lineTo(sx, sy - size * 1.0f);
                path2.lineTo(sx + size * 0.24f, sy - size * 0.2f);
                path2.close();
                c.drawPath(path2, paint);
            } else {
                c.drawCircle(sx, sy - size * 0.62f, size * (bare ? 0.22f : 0.32f) * wide, paint);
            }
            return;
        }
        int barkDark = world(0xFF2E2016, f);
        int shade = world(blend(leaf, 0xFF0B140C, 0.4f), f);
        int main = world(leaf, f);
        int high = world(blend(leaf, 0xFFFFF0B8, 0.3f), f);
        float lsSign = ls >= 0f ? 1f : -1f;
        if (kind >= 3 && kind <= 4) {
            // Conifer: three tiers, the shadowed side dark and the lit side bright.
            paint.setColor(bark);
            c.drawRect(sx - size * 0.04f, sy - size * 0.22f, sx + size * 0.04f, sy, paint);
            // Each tier its own triangle: one path of three triangles is concave, and Skia
            // rasterises a concave anti-aliased path on the CPU. A triangle is convex and is not.
            paint.setColor(shade);
            for (int k = 0; k < 3; k++) {
                float base = sy - (0.16f + 0.25f * k) * size;
                float hw = (0.27f - 0.065f * k) * size * wide;
                float ax = sx + sway * (k + 1) * 0.6f;
                path2.rewind();
                path2.moveTo(sx - hw, base);
                path2.lineTo(ax, base - 0.44f * size);
                path2.lineTo(sx + hw, base);
                path2.close();
                c.drawPath(path2, paint);
            }
            paint.setColor(main);
            for (int k = 0; k < 3; k++) {
                float base = sy - (0.16f + 0.25f * k) * size;
                float hw = (0.27f - 0.065f * k) * size * wide;
                float ax = sx + sway * (k + 1) * 0.6f;
                path2.rewind();
                path2.moveTo(ax, base - 0.44f * size);
                path2.lineTo(sx + lsSign * hw, base);
                path2.lineTo(sx, base + 0.02f * size);
                path2.close();
                c.drawPath(path2, paint);
            }
            if (season.index == RiverExplorerSeason.WINTER) {
                paint.setColor(world(0xFFF2F6FA, f));
                for (int k = 0; k < 3; k++) {
                    float base = sy - (0.16f + 0.25f * k) * size;
                    float ax = sx + sway * (k + 1) * 0.6f;
                    c.drawOval(ax - size * 0.07f, base - 0.44f * size, ax + size * 0.07f, base - 0.34f * size, paint);
                }
            }
            return;
        }
        if (kind == 5) {
            // Poplar: a tall flame of a crown.
            paint.setColor(bark);
            c.drawRect(sx - size * 0.035f, sy - size * 0.3f, sx + size * 0.035f, sy, paint);
            paint.setColor(shade);
            c.drawOval(sx - size * 0.15f * wide + sway, sy - size * 1.12f, sx + size * 0.15f * wide + sway, sy - size * 0.18f, paint);
            paint.setColor(main);
            c.drawOval(sx - size * 0.12f * wide + sway + ls * size * 0.025f, sy - size * 1.1f,
                    sx + size * 0.1f * wide + sway + ls * size * 0.025f, sy - size * 0.26f, paint);
            paint.setColor(high);
            c.drawOval(sx + sway + ls * size * 0.05f - size * 0.04f, sy - size * 1.0f,
                    sx + sway + ls * size * 0.05f + size * 0.04f, sy - size * 0.55f, paint);
            return;
        }
        // Broadleaf: a trunk lit on one side, then a crown of lobes.
        paint.setColor(bark);
        c.drawRect(sx - size * 0.055f, sy - size * 0.56f, sx + size * 0.055f, sy, paint);
        paint.setColor(barkDark);
        if (lsSign > 0) {
            c.drawRect(sx - size * 0.055f, sy - size * 0.56f, sx - size * 0.01f, sy, paint);
        } else {
            c.drawRect(sx + size * 0.01f, sy - size * 0.56f, sx + size * 0.055f, sy, paint);
        }
        float cy = sy - size * 0.64f;
        if (bare) {
            float bw = Math.max(1f, size * 0.035f);
            int twig = world(season.foliageB, f);
            paint.setStrokeWidth(bw);
            paint.setColor(twig);
            for (int b = -2; b <= 2; b++) {
                float bx = sx + b * size * 0.13f * wide + sway;
                float by = sy - size * (0.86f - Math.abs(b) * 0.08f);
                if (live) {
                    bLine(c, sx, sy - size * 0.42f, bx, by, bw, twig);
                    bLine(c, bx, by, bx + b * size * 0.05f - size * 0.04f, by - size * 0.12f, bw, twig);
                } else {
                    c.drawLine(sx, sy - size * 0.42f, bx, by, paint);
                    c.drawLine(bx, by, bx + b * size * 0.05f - size * 0.04f, by - size * 0.12f, paint);
                }
            }
            if (live) {
                bFlush(c);
            }
            paint.setColor(world(0xFFF2F6FA, f));
            c.drawOval(sx - size * 0.1f, sy - size * 0.47f, sx + size * 0.1f, sy - size * 0.41f, paint);
            c.drawCircle(sx - size * 0.13f * wide + sway, sy - size * 0.79f, size * 0.035f, paint);
            c.drawCircle(sx + size * 0.13f * wide + sway, sy - size * 0.79f, size * 0.035f, paint);
            return;
        }
        float r = size * wide;
        paint.setColor(shade);
        c.drawCircle(sx + sway - ls * 0.03f * size, cy + 0.03f * size, 0.33f * r, paint);
        c.drawCircle(sx - 0.2f * r + sway * 0.6f, cy + 0.1f * size, 0.22f * r, paint);
        c.drawCircle(sx + 0.2f * r + sway * 0.6f, cy + 0.09f * size, 0.23f * r, paint);
        paint.setColor(main);
        c.drawCircle(sx + sway + ls * 0.02f * size, cy - 0.03f * size, 0.29f * r, paint);
        c.drawCircle(sx - 0.17f * r + sway * 0.6f + ls * 0.02f * size, cy + 0.05f * size, 0.18f * r, paint);
        c.drawCircle(sx + 0.17f * r + sway * 0.6f + ls * 0.02f * size, cy + 0.04f * size, 0.19f * r, paint);
        paint.setColor(high);
        c.drawCircle(sx + sway + ls * 0.11f * size, cy - 0.13f * size, 0.14f * r, paint);
        c.drawCircle(sx + sway * 0.6f + ls * 0.2f * r, cy + 0.0f * size, 0.08f * r, paint);
    }

    /** The sun's arc through the day, the moon and stars at night. */
    private void drawSunMoonStars(Canvas c, float w, float horizon) {
        double t = sessionSeconds;
        float dark = 1f - light;
        glintA = 0f;
        // Stars, dimmed by cloud.
        float starA = Math.max(0f, Math.min(1f, (dark - 0.4f) / 0.35f)) * (1f - cloud * 0.9f);
        if (starA > 0.02f) {
            for (int i = 0; i < 50; i++) {
                long hsh = (i + 1) * 2654435761L;
                float sx = ((hsh >>> 8) & 0xFFFF) / 65535f * w;
                float sy = ((hsh >>> 24) & 0xFFFF) / 65535f * horizon * 0.85f;
                float tw = 0.6f + 0.4f * (float) Math.sin(t * 2 + i * 1.7);
                bDot(c, sx, sy, dp(i % 7 == 0 ? 1.8f : 1.1f), ((int) (starA * tw * 230) << 24) | 0x00FFFFFF);
            }
            bFlush(c);
        }
        float mm = dayMinute >= 50f ? dayMinute - DAY_MINUTES : dayMinute;
        float e = (float) Math.sin(Math.PI * (mm + 4f) / 48f);
        if (mm > -4f && mm < 44f && e > 0f) {
            float sx = w * (0.1f + 0.8f * (mm + 4f) / 48f);
            float sy = horizon - e * horizon * 0.8f + dp(8f);
            int warm = blend(0xFFFFF4D0, 0xFFFF9A50, 1f - Math.min(1f, e * 2.5f));
            float a = 1f - cloud * 0.75f;
            // Colour quantised so the cached glow is reused as it warms toward evening. 3.25: a wide
            // faint halo first, so the sky round the sun is lit and not just the disc.
            Fx.glow(c, sx, sy, dp(210f), ((int) (a * 0x30) << 24) | (warm & 0x00F0F0F0));
            Fx.glow(c, sx, sy, dp(90f), ((int) (a * 0x66) << 24) | (warm & 0x00F0F0F0));
            // The glitter on the water is strongest with the sun low.
            glintX = sx;
            glintA = a * Math.min(1f, 0.55f + (1f - e) * 0.6f);
            glintCol = blend(0xFFFFF8E0, warm, 0.6f);
            paint.setColor(((int) (a * 255) << 24) | (warm & 0x00FFFFFF));
            c.drawCircle(sx, sy, dp(18f), paint);
        }
        if (dayMinute > 43f && dayMinute < 58f) {
            float p = (dayMinute - 43f) / 15f;
            float mx = w * (0.2f + 0.6f * p);
            float my = horizon * (0.55f - 0.35f * (float) Math.sin(Math.PI * p));
            float a = Math.min(1f, (float) Math.sin(Math.PI * p) * 2f) * (1f - cloud * 0.7f);
            Fx.glow(c, mx, my, dp(60f), ((int) (a * 0x44) << 24) | 0x00D0E0F0);
            paint.setColor(((int) (a * 255) << 24) | 0x00EEF2F8);
            c.drawCircle(mx, my, dp(14f), paint);
            paint.setColor(skyTop);
            c.drawCircle(mx + dp(6f), my - dp(3f), dp(12f), paint);
            if (a * 0.6f > glintA) {
                glintX = mx;
                glintA = a * 0.6f;
                glintCol = 0xFFDDE6F2;
            }
        }
        lightSide = glintA > 0.05f ? Math.max(-1f, Math.min(1f, (glintX - w / 2f) / (w * 0.3f))) : -0.6f;
    }

    /**
     * 3.19.5: a still sky read as a painting. Clouds drift and slide with the river's heading, a
     * flock crosses, and a hot-air balloon hangs over the far hills. 3.20: the cloud thickens with
     * the weather, and the balloon and birds go home at night and in the rain.
     */
    private void drawSkyLife(Canvas c, float w, float horizon, float hillShift) {
        double t = sessionSeconds;
        float span = w + dp(500f);
        int clouds = 5 + Math.round(cloud * 5f);
        int cloudColour = lit(blend(0xFFFFFFFF, 0xFF7C8591, cloud * 0.7f));
        int cloudShade = blend(cloudColour, skyTop, 0.4f);
        int cloudRim = 0x70000000 | (blend(cloudColour, glintCol, 0.35f) & 0x00FFFFFF);
        for (int i = 0; i < clouds; i++) {
            float cx = (float) ((((i * 523 + hillShift * 0.25f + t * dp(5f + i + rain * 8f)) % span) + span) % span) - dp(250f);
            float cy = horizon * (0.18f + (i % 3) * 0.17f) - (i >= 5 ? dp(20f) : 0f);
            float sc = (0.6f + (i % 3) * 0.3f) * (1f + cloud * 0.5f);
            // 3.25: a cumulus rather than two flat ovals - lit puffs over a flat base in the shadow
            // colour of the sky, and a warm rim on the side toward the sun.
            paint.setColor(cloudColour);
            c.drawCircle(cx - dp(40f) * sc, cy - dp(4f) * sc, dp(22f) * sc, paint);
            c.drawCircle(cx + dp(2f) * sc, cy - dp(14f) * sc, dp(30f) * sc, paint);
            c.drawCircle(cx + dp(42f) * sc, cy - dp(2f) * sc, dp(19f) * sc, paint);
            c.drawOval(cx - dp(84f) * sc, cy - dp(10f) * sc, cx + dp(84f) * sc, cy + dp(10f) * sc, paint);
            paint.setColor(cloudShade);
            c.drawOval(cx - dp(76f) * sc, cy + dp(1f) * sc, cx + dp(76f) * sc, cy + dp(11f) * sc, paint);
            paint.setColor(cloudRim);
            c.drawCircle(cx + dp(2f) * sc + lightSide * dp(9f) * sc, cy - dp(21f) * sc, dp(17f) * sc, paint);
        }
        if (rain > 0.3f || light < 0.5f) {
            return;
        }
        float bx = (float) ((((w * 0.3f + hillShift * 0.3f + t * dp(4f)) % span) + span) % span) - dp(250f);
        float by = horizon * 0.42f + (float) Math.sin(t * 0.4) * dp(8f);
        paint.setColor(lit(0xFFB83A26));
        c.drawOval(bx - dp(16f), by - dp(20f), bx + dp(16f), by + dp(16f), paint);
        paint.setColor(lit(0xFFE8573C));
        c.drawOval(bx - dp(14f) + lightSide * dp(2f), by - dp(19f), bx + dp(12f) + lightSide * dp(2f), by + dp(13f), paint);
        paint.setColor(lit(0xFFF5C518));
        c.drawOval(bx - dp(5f), by - dp(20f), bx + dp(5f), by + dp(16f), paint);
        paint.setColor(0x55FFFFFF);
        c.drawOval(bx + lightSide * dp(7f) - dp(3f), by - dp(15f), bx + lightSide * dp(7f) + dp(3f), by - dp(4f), paint);
        int rope = lit(0xFF6B4A2B);
        paint.setColor(rope);
        c.drawRect(bx - dp(4f), by + dp(22f), bx + dp(4f), by + dp(28f), paint);
        // Ropes and the flock go into the batch, drawn when the hills flush it.
        bLine(c, bx - dp(10f), by + dp(12f), bx - dp(4f), by + dp(22f), dp(1f), rope);
        bLine(c, bx + dp(10f), by + dp(12f), bx + dp(4f), by + dp(22f), dp(1f), rope);
        float fx = (float) (w - ((t * dp(35f)) % (w + dp(300f))));
        for (int b = 0; b < 5; b++) {
            float x0 = fx + b * dp(24f);
            float y0 = horizon * 0.30f + (b % 2) * dp(10f);
            float flap = (float) Math.sin(t * 8 + b) * dp(4f);
            bLine(c, x0 - dp(7f), y0 - flap, x0, y0, dp(2f), 0xAA2A3340);
            bLine(c, x0, y0, x0 + dp(7f), y0 - flap, dp(2f), 0xAA2A3340);
        }
    }

    /** Falling rain in screen space, slanting with the boat's speed. */
    private void drawRain(Canvas c, float w, float h) {
        if (rain < 0.05f) {
            return;
        }
        double t = sessionSeconds;
        int drops = (int) (90 * rain);
        float slant = dp(6f) + vApp * dp(4f);
        int col = ((int) (rain * 120) << 24) | 0x00D8E4F0;
        for (int i = 0; i < drops; i++) {
            long hsh = (i + 7) * 2654435761L;
            float x = ((hsh >>> 8) & 0xFFFF) / 65535f * (w + dp(60f));
            float speedY = dp(900f + ((hsh >>> 30) & 255));
            float y = (float) ((((hsh >>> 16) & 0xFFFF) + t * speedY) % (h + dp(40f))) - dp(20f);
            bLine(c, x, y, x - slant, y + dp(22f), dp(1.4f), col);
        }
        bFlush(c);
    }

    /** Rain rings spreading on the river. */
    private void drawRainRings(Canvas c, float w, float h, float horizon) {
        if (rain < 0.1f) {
            return;
        }
        double t = sessionSeconds;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        for (int i = 0; i < 16; i++) {
            long hsh = (i + 3) * 40503L * 2654435761L;
            float life = (float) ((t * 1.3 + i * 0.37) % 1.0);
            long cycle = (long) (t * 1.3 + i * 0.37);
            long hc = (hsh + cycle * 0x9E3779B9L) * 2654435761L;
            float x = w * (0.28f + 0.44f * (((hc >>> 8) & 0xFFFF) / 65535f));
            float depth = ((hc >>> 24) & 0xFFFF) / 65535f;
            float y = horizon + dp(30f) + depth * (h * 0.78f - horizon - dp(30f));
            float r = dp(4f + 16f * life) * (0.4f + depth);
            paint.setColor(((int) ((1f - life) * rain * 150) << 24) | 0x00D8ECF2);
            c.drawOval(x - r, y - r * 0.3f, x + r, y + r * 0.3f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawLandmarks(Canvas c, float w, float horizon, float focal) {
        for (int k = 1; k >= 0; k--) {
            int idx = segIndex(along) + dir * k;
            if (idx < 0) {
                continue;
            }
            Seg seg = segAt(idx);
            if (seg.landmark < 0) {
                continue;
            }
            float z = (float) ((idx * SEG_LEN + seg.landmarkAt - along) * dir);
            if (z > LOOK || z < 0) {
                continue;
            }
            // Left and right swap over when the boat is pointed the other way.
            float side = (seg.landmarkLeft ? -1f : 1f) * dir;
            if (seg.landmark == 0) {
                drawHeronLandmark(c, w, horizon, focal, seg, z, side);
                continue;
            }
            if (seg.landmark == 5) {
                drawOtterLandmark(c, w, horizon, focal, seg, z, side);
                continue;
            }
            if (z < 6f) {
                continue;
            }
            int zi = (int) z;
            float baseX = w / 2f + (offsets[zi] - lateral - (angles[25] * 0.6f) * z) * focal / z;
            float sy = horizon + CAM_H * focal / z;
            float u = focal / z;   // pixels per metre at that distance
            float bank = baseX + side * (HALF_WIDTH + 4f) * u;
            drawLandmarkShape(c, seg.landmark, bank, baseX, sy, u, side, (HALF_WIDTH + 3f) * u);
        }
    }

    /** The heron stands fishing until the boat is within 55 m, then lifts off and flies up the river. */
    private void drawHeronLandmark(Canvas c, float w, float horizon, float focal, Seg seg, float z, float side) {
        if (heronSeg != seg && z < 55f && z > 0f) {
            heronSeg = seg;
            heronStart = sessionSeconds;
            heronSplashed = false;
        }
        boolean flying = heronSeg == seg;
        float ft = flying ? (float) (sessionSeconds - heronStart) : 0f;
        if (flying && ft > 9f) {
            return;
        }
        float zf = z + (flying ? 6f * ft + 0.3f * ft * ft : 0f);
        if (zf < 4f || zf > LOOK) {
            return;
        }
        int zi = (int) zf;
        float u = focal / zf;
        float out = HALF_WIDTH + 4f + (flying ? 1.5f * ft : 0f);
        float x = w / 2f + (offsets[zi] + side * out - lateral - (angles[25] * 0.6f) * zf) * u;
        float ground = horizon + CAM_H * u;
        if (!flying) {
            // Head dips to strike at a fish every few seconds.
            float strike = (float) Math.max(0, Math.sin(sessionSeconds * 1.3) - 0.85) * 6f;
            drawHeron(c, x, ground, u, 0f, false, strike);
        } else {
            float lift = Math.min(1f, ft / 0.6f);
            float height = 1.2f * lift + 2.8f * ft;
            float flap = (float) Math.sin(ft * (ft < 1f ? 16 : 9));
            drawHeron(c, x, ground - height * u, u, flap, true, 0f);
            if (!heronSplashed) {
                // Once per take-off: at 60 fps a time window fired this on several frames.
                heronSplashed = true;
                fx.burst(x, ground, 10, dp(90f), 0.5f, dp(2.5f), 0xCCBFE3FF, true);
            }
        }
    }

    private void drawHeron(Canvas c, float x, float y, float u, float flap, boolean flying, float strike) {
        int body = lit(0xFFDDE3E8);
        int dark = lit(0xFF7C8894);
        int beak = lit(0xFFE8B83C);
        paint.setStrokeWidth(Math.max(1f, 0.08f * u));
        if (!flying) {
            paint.setColor(dark);
            c.drawLine(x - 0.1f * u, y - 0.8f * u, x - 0.1f * u, y, paint);
            c.drawLine(x + 0.1f * u, y - 0.8f * u, x + 0.15f * u, y, paint);
            paint.setColor(body);
            c.drawOval(x - 0.6f * u, y - 1.6f * u, x + 0.6f * u, y - 0.8f * u, paint);
            float hx = x + (0.3f + strike * 0.12f) * u;
            float hy = y - (2.4f - strike * 0.25f) * u;
            c.drawLine(x + 0.2f * u, y - 1.4f * u, hx, hy, paint);
            c.drawCircle(hx, hy, 0.15f * u, paint);
            paint.setColor(beak);
            c.drawLine(hx, hy, hx + 0.45f * u, hy + 0.1f * u + strike * 0.05f * u, paint);
            return;
        }
        // In flight, side on: long body, neck tucked, legs trailing, great wings beating.
        paint.setColor(dark);
        c.drawLine(x - 0.6f * u, y, x - 1.5f * u, y + 0.15f * u, paint);
        paint.setColor(lit(0xFFA9B4BE));
        path.reset();
        path.moveTo(x - 0.35f * u, y);
        path.lineTo(x + 0.35f * u, y);
        path.lineTo(x - 0.1f * u, y - 1.7f * u * flap);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(body);
        c.drawOval(x - 0.75f * u, y - 0.22f * u, x + 0.65f * u, y + 0.22f * u, paint);
        c.drawCircle(x + 0.85f * u, y - 0.2f * u, 0.16f * u, paint);
        paint.setColor(beak);
        c.drawLine(x + 0.95f * u, y - 0.2f * u, x + 1.4f * u, y - 0.12f * u, paint);
        paint.setColor(lit(0xFFC9D2DA));
        path.reset();
        path.moveTo(x - 0.3f * u, y - 0.05f * u);
        path.lineTo(x + 0.4f * u, y - 0.05f * u);
        path.lineTo(x + 0.1f * u, y - 1.9f * u * flap - 0.2f * u);
        path.close();
        c.drawPath(path, paint);
    }

    /**
     * Three otters by the bank: one floats on its back with a fish, the others dive and surface in
     * turn. When the boat is within 30 m they all duck under at once and leave rings.
     */
    private void drawOtterLandmark(Canvas c, float w, float horizon, float focal, Seg seg, float z, float side) {
        if (z < 4f) {
            return;
        }
        if (otterSeg != seg && z < 30f) {
            otterSeg = seg;
            otterStart = sessionSeconds;
            otterSplashed = false;
        }
        boolean startled = otterSeg == seg;
        float since = startled ? (float) (sessionSeconds - otterStart) : 0f;
        int zi = (int) z;
        float u = focal / z;
        float baseX = w / 2f + (offsets[zi] - lateral - (angles[25] * 0.6f) * z) * u;
        float sy = horizon + CAM_H * u;
        for (int o = 0; o < 3; o++) {
            float ox = baseX + side * (HALF_WIDTH * 0.5f + o * 1.6f) * u;
            float bob = (float) Math.sin(sessionSeconds * 3 + o) * 0.12f * u;
            float state;
            if (startled) {
                state = Math.min(1f, 0.7f + since * 0.3f + o * 0.02f);
                if (since > 0.6f) {
                    state = 0.95f;
                }
            } else {
                state = (float) ((sessionSeconds * 0.18 + o * 0.33) % 1.0);
                if (o == 1) {
                    state = 0.2f; // the one on its back stays up, eating
                }
            }
            drawOtter(c, ox, sy + bob, u, state, o == 1 && !startled, side);
        }
        if (startled && !otterSplashed) {
            otterSplashed = true;
            fx.burst(baseX + side * HALF_WIDTH * 0.6f * u, sy, 22, dp(150f), 0.6f, dp(3f), 0xDDBFE3FF, true);
        }
    }

    /** {@code state}: under 0.7 surfaced, to 0.8 diving tail-up, beyond that under with a ring. */
    private void drawOtter(Canvas c, float x, float y, float u, float state, boolean onBack, float side) {
        int fur = lit(0xFF5C4430);
        int belly = lit(0xFFB08A60);
        if (state < 0.7f) {
            if (onBack) {
                paint.setColor(belly);
                c.drawOval(x - 0.6f * u, y - 0.3f * u, x + 0.6f * u, y + 0.05f * u, paint);
                paint.setColor(fur);
                c.drawCircle(x - side * 0.65f * u, y - 0.25f * u, 0.22f * u, paint);
                // A silver fish held on its chest, tail flicking.
                paint.setColor(lit(0xFFC8D6E0));
                float flick = (float) Math.sin(sessionSeconds * 6) * 0.08f * u;
                c.drawOval(x - 0.25f * u, y - 0.45f * u, x + 0.2f * u, y - 0.3f * u, paint);
                c.drawLine(x + 0.2f * u, y - 0.38f * u, x + 0.35f * u, y - 0.45f * u + flick, paint);
                return;
            }
            paint.setColor(fur);
            c.drawOval(x - 0.5f * u, y - 0.3f * u, x + 0.3f * u, y + 0.05f * u, paint);
            float hx = x + side * -0.35f * u;
            c.drawCircle(hx, y - 0.32f * u, 0.24f * u, paint);
            paint.setColor(belly);
            c.drawCircle(hx, y - 0.24f * u, 0.12f * u, paint);
            paint.setColor(0xFF111111);
            c.drawCircle(hx - 0.08f * u, y - 0.4f * u, Math.max(1f, 0.04f * u), paint);
            c.drawCircle(hx + 0.08f * u, y - 0.4f * u, Math.max(1f, 0.04f * u), paint);
        } else if (state < 0.8f) {
            float p = (state - 0.7f) / 0.1f;
            paint.setColor(fur);
            c.drawOval(x - 0.35f * u, y - 0.3f * u * (1 - p), x + 0.35f * u, y + 0.05f * u, paint);
            paint.setStrokeWidth(Math.max(1f, 0.12f * u));
            c.drawLine(x, y - 0.1f * u, x + side * 0.2f * u, y - (0.6f - 0.4f * p) * u, paint);
        } else {
            float p = (state - 0.8f) / 0.2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, 0.05f * u));
            paint.setColor(((int) ((1f - p) * 200) << 24) | 0x00D8ECF2);
            float r = (0.3f + 0.8f * p) * u;
            c.drawOval(x - r, y - r * 0.3f, x + r, y + r * 0.3f, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** The standing landmarks, also used to paint the postcards. */
    private void drawLandmarkShape(Canvas c, int type, float bank, float baseX, float sy, float u, float side, float bridgeHalf) {
        float night = 1f - litLevel;
        float ls = lightSide;
        float shadeSide = ls >= 0f ? -1f : 1f;
        int shadeA = (int) (0x30 + 0x20 * Math.abs(ls)) << 24;
        if (type != 1 && type != 2) {
            // A soft contact shadow on the bank, thrown away from the light.
            paint.setColor(((int) (0x38 * litLevel)) << 24);
            c.drawOval(bank - 4.6f * u - ls * 1.2f * u, sy - 0.35f * u, bank + 4.6f * u - ls * 1.2f * u, sy + 0.4f * u, paint);
        }
        switch (type) {
            case 1: { // stone bridge across the river, three arches with their reflections
                float top = sy - 5f * u;
                float l = baseX - bridgeHalf - 1.2f * u;
                float r = baseX + bridgeHalf + 1.2f * u;
                float span = (r - l) / 3f;
                path.rewind();
                path.moveTo(l, top);
                path.lineTo(r, top);
                path.lineTo(r, sy);
                for (int a = 2; a >= 0; a--) {
                    float ar = l + span * (a + 1) - span * 0.13f;
                    float al = l + span * a + span * 0.13f;
                    float archH = Math.min(3.3f * u, (ar - al) * 0.5f);
                    path.lineTo(ar, sy);
                    rect.set(al, sy - archH, ar, sy + archH);
                    path.arcTo(rect, 0f, -180f, false);
                }
                path.lineTo(l, sy);
                path.close();
                // The reflection first, so the arches and their mirror images make rings.
                c.save();
                c.scale(1f, -0.7f, 0f, sy);
                paint.setColor(0x44000000 | (lit(0xFF4A453C) & 0x00FFFFFF));
                c.drawPath(path, paint);
                c.restore();
                paint.setColor(lit(0xFF8C8577));
                c.drawPath(path, paint);
                // Coping along the top, and a course line under it.
                paint.setColor(lit(0xFFA9A291));
                c.drawRect(l - 0.3f * u, top - 0.4f * u, r + 0.3f * u, top + 0.15f * u, paint);
                paint.setColor(lit(0xFF5E584D));
                c.drawRect(l, top + 0.15f * u, r, top + 0.35f * u, paint);
                paint.setStrokeWidth(Math.max(1f, 0.06f * u));
                paint.setColor(0x40000000);
                c.drawLine(l, top + 1.1f * u, r, top + 1.1f * u, paint);
                if (night > 0.4f) {
                    paint.setColor(0xFFFFD27A);
                    c.drawCircle(baseX - bridgeHalf * 0.5f, sy - 5.4f * u, 0.25f * u, paint);
                    c.drawCircle(baseX + bridgeHalf * 0.5f, sy - 5.4f * u, 0.25f * u, paint);
                }
                break;
            }
            case 2: { // waterfall on the bank
                path.rewind();
                path.moveTo(bank - 3.8f * u, sy);
                path.lineTo(bank - 3.1f * u, sy - 7.3f * u);
                path.lineTo(bank - 0.9f * u, sy - 7.9f * u);
                path.lineTo(bank + 1.4f * u, sy - 7.6f * u);
                path.lineTo(bank + 3.3f * u, sy - 7.0f * u);
                path.lineTo(bank + 3.9f * u, sy);
                path.close();
                paint.setColor(lit(0xFF5E625A));
                c.drawPath(path, paint);
                paint.setColor(shadeA);
                c.drawRect(shadeSide < 0 ? bank - 3.6f * u : bank + 1.6f * u, sy - 7.2f * u,
                        shadeSide < 0 ? bank - 1.6f * u : bank + 3.7f * u, sy, paint);
                paint.setColor(lit(blend(season.foliageA, 0xFF1C2A1E, 0.3f)));
                c.drawOval(bank - 3.3f * u, sy - 8.3f * u, bank + 3.5f * u, sy - 7.1f * u, paint);
                paint.setColor(lit(0xEEFFFFFF));
                c.drawRect(bank - 1.6f * u, sy - 7.6f * u, bank + 1.6f * u, sy, paint);
                paint.setColor(lit(0xFFBFE3FF));
                c.drawRect(bank - 0.9f * u, sy - 7.6f * u, bank - 0.3f * u, sy, paint);
                c.drawRect(bank + 0.6f * u, sy - 7.6f * u, bank + 1.0f * u, sy, paint);
                // Falling streaks so the water visibly pours.
                paint.setColor(lit(0xFFE8F6FF));
                paint.setStrokeWidth(Math.max(1f, 0.12f * u));
                for (int i = 0; i < 4; i++) {
                    float f = (float) ((sessionSeconds * 1.4 + i * 0.25) % 1.0);
                    float lx = bank - 1.2f * u + i * 0.8f * u;
                    c.drawLine(lx, sy - 7f * u + f * 6f * u, lx, sy - 7f * u + f * 6f * u + 1f * u, paint);
                }
                // Spray boiling at the foot.
                float boil = (float) Math.sin(sessionSeconds * 3.2) * 0.25f * u;
                paint.setColor(0x99FFFFFF);
                c.drawOval(bank - 2.6f * u, sy - 0.9f * u - boil, bank + 2.6f * u, sy + 0.6f * u, paint);
                paint.setColor(0x55FFFFFF);
                c.drawOval(bank - 3.6f * u, sy - 1.6f * u + boil, bank + 3.6f * u, sy + 0.2f * u, paint);
                break;
            }
            case 3: { // lighthouse: a tapered, banded tower with a lantern room and a cap
                float tall = 12f * u;
                float bw = 1.1f * u;
                float tw = 0.7f * u;
                paint.setColor(lit(0xFF8C8577));
                c.drawRect(bank - 1.9f * u, sy - 1.0f * u, bank + 1.9f * u, sy, paint);
                path.rewind();
                path.moveTo(bank - bw, sy - 0.9f * u);
                path.lineTo(bank - tw, sy - tall);
                path.lineTo(bank + tw, sy - tall);
                path.lineTo(bank + bw, sy - 0.9f * u);
                path.close();
                paint.setColor(lit(0xFFF2F2F2));
                c.drawPath(path, paint);
                // Each band its own convex path: four bands in one path made it concave, which
                // Skia rasterises on the CPU.
                paint.setColor(lit(0xFFD8453C));
                for (int b = 1; b < 12; b += 3) {
                    float y0 = sy - (b + 1.5f) * u;
                    float y1 = sy - b * u;
                    float w0 = bw + (tw - bw) * ((b + 1.5f) * u / tall);
                    float w1 = bw + (tw - bw) * (b * u / tall);
                    path2.rewind();
                    path2.moveTo(bank - w1, y1);
                    path2.lineTo(bank - w0, y0);
                    path2.lineTo(bank + w0, y0);
                    path2.lineTo(bank + w1, y1);
                    path2.close();
                    c.drawPath(path2, paint);
                }
                // The shadowed half of the tower.
                path2.rewind();
                path2.moveTo(bank, sy - 0.9f * u);
                path2.lineTo(bank, sy - tall);
                path2.lineTo(bank + shadeSide * tw, sy - tall);
                path2.lineTo(bank + shadeSide * bw, sy - 0.9f * u);
                path2.close();
                paint.setColor(shadeA);
                c.drawPath(path2, paint);
                paint.setColor(lit(0xFF2A3340));
                c.drawRect(bank - tw * 1.45f, sy - tall - 0.3f * u, bank + tw * 1.45f, sy - tall + 0.1f * u, paint);
                paint.setColor(night > 0.4f ? 0xFFFFF2A0 : lit(0xFFE8E0B0));
                c.drawRect(bank - 0.5f * u, sy - tall - 1.4f * u, bank + 0.5f * u, sy - tall - 0.3f * u, paint);
                path2.rewind();
                path2.moveTo(bank - 0.8f * u, sy - tall - 1.4f * u);
                path2.lineTo(bank, sy - tall - 2.4f * u);
                path2.lineTo(bank + 0.8f * u, sy - tall - 1.4f * u);
                path2.close();
                paint.setColor(lit(0xFFB8352E));
                c.drawPath(path2, paint);
                float lampY = sy - tall - 0.85f * u;
                Fx.glow(c, bank, lampY, 3f * u, night > 0.4f ? 0xDDFFF2A0 : 0x88FFF2A0);
                if (night > 0.4f) {
                    // A sweeping beam once the light is needed.
                    double a = sessionSeconds * 1.5;
                    paint.setColor(0x44FFF2A0);
                    path.reset();
                    path.moveTo(bank, lampY);
                    path.lineTo(bank + (float) Math.cos(a) * 40f * u, lampY - 3f * u);
                    path.lineTo(bank + (float) Math.cos(a) * 40f * u, lampY + 3f * u);
                    path.close();
                    c.drawPath(path, paint);
                }
                break;
            }
            case 4: { // windmill: a tapered tower, a cap, and four cloth sails
                path.rewind();
                path.moveTo(bank - 1.6f * u, sy);
                path.lineTo(bank - 0.95f * u, sy - 7f * u);
                path.lineTo(bank + 0.95f * u, sy - 7f * u);
                path.lineTo(bank + 1.6f * u, sy);
                path.close();
                paint.setColor(lit(0xFFC2AF92));
                c.drawPath(path, paint);
                path2.rewind();
                path2.moveTo(bank, sy);
                path2.lineTo(bank, sy - 7f * u);
                path2.lineTo(bank + shadeSide * 0.95f * u, sy - 7f * u);
                path2.lineTo(bank + shadeSide * 1.6f * u, sy);
                path2.close();
                paint.setColor(shadeA);
                c.drawPath(path2, paint);
                paint.setColor(night > 0.4f ? 0xFFFFD27A : lit(0xFF3A2A1A));
                c.drawRect(bank - 0.45f * u, sy - 1.6f * u, bank + 0.45f * u, sy, paint);
                c.drawRect(bank - 0.3f * u, sy - 4.6f * u, bank + 0.3f * u, sy - 3.9f * u, paint);
                paint.setColor(lit(0xFF5A4B3A));
                c.drawOval(bank - 1.15f * u, sy - 7.9f * u, bank + 1.15f * u, sy - 6.6f * u, paint);
                double rot = sessionSeconds * (1.2 + rain * 1.5);
                float hx = bank;
                float hy = sy - 7f * u;
                // One convex path per sail, for the same reason as the lighthouse bands.
                paint.setColor(lit(0xFFEDE3CF));
                for (int b = 0; b < 4; b++) {
                    double a = rot + b * Math.PI / 2;
                    float dx = (float) Math.cos(a);
                    float dy = (float) Math.sin(a);
                    path2.rewind();
                    path2.moveTo(hx + dx * 1.0f * u, hy + dy * 1.0f * u);
                    path2.lineTo(hx + dx * 5f * u, hy + dy * 5f * u);
                    path2.lineTo(hx + dx * 5f * u - dy * 0.9f * u, hy + dy * 5f * u + dx * 0.9f * u);
                    path2.lineTo(hx + dx * 1.4f * u - dy * 0.9f * u, hy + dy * 1.4f * u + dx * 0.9f * u);
                    path2.close();
                    c.drawPath(path2, paint);
                }
                paint.setColor(lit(0xFF5A4B3A));
                paint.setStrokeWidth(Math.max(1f, 0.3f * u));
                for (int b = 0; b < 4; b++) {
                    double a = rot + b * Math.PI / 2;
                    c.drawLine(hx, hy, hx + (float) Math.cos(a) * 5f * u, hy + (float) Math.sin(a) * 5f * u, paint);
                }
                c.drawCircle(hx, hy, 0.35f * u, paint);
                break;
            }
            case 6: { // boathouse: planked, a deep eave, a boat door and a jetty into the river
                paint.setColor(lit(0xFF7A5230));
                c.drawRect(bank - 4f * u, sy - 4f * u, bank + 4f * u, sy, paint);
                paint.setStrokeWidth(Math.max(1f, 0.07f * u));
                paint.setColor(0x40000000);
                for (int k = -4; k <= 4; k++) {
                    c.drawLine(bank + k * 0.9f * u, sy - 4f * u, bank + k * 0.9f * u, sy, paint);
                }
                paint.setColor(shadeA);
                c.drawRect(shadeSide < 0 ? bank - 4f * u : bank, sy - 4f * u, shadeSide < 0 ? bank : bank + 4f * u, sy, paint);
                paint.setColor(lit(0xFF4A2F1B));
                path.reset();
                path.moveTo(bank - 4.6f * u, sy - 3.9f * u);
                path.lineTo(bank, sy - 6.6f * u);
                path.lineTo(bank + 4.6f * u, sy - 3.9f * u);
                path.close();
                c.drawPath(path, paint);
                paint.setColor(0x55000000);
                c.drawRect(bank - 4f * u, sy - 3.9f * u, bank + 4f * u, sy - 3.5f * u, paint);
                paint.setColor(lit(0xFF24160C));
                c.drawRect(bank - 1.4f * u, sy - 2.6f * u, bank + 1.4f * u, sy, paint);
                paint.setColor(night > 0.4f ? 0xFFFFD27A : lit(0xFF2A1A10));
                c.drawRect(bank - 3.2f * u, sy - 3.2f * u, bank - 2.0f * u, sy - 2.2f * u, paint);
                c.drawRect(bank + 2.0f * u, sy - 3.2f * u, bank + 3.2f * u, sy - 2.2f * u, paint);
                // The jetty reaches toward the river, which is on the far side from the bank's.
                float j0 = bank - side * 4f * u;
                float j1 = bank - side * 7.5f * u;
                paint.setColor(lit(0xFF8A6A44));
                c.drawRect(Math.min(j0, j1), sy - 0.35f * u, Math.max(j0, j1), sy, paint);
                paint.setColor(lit(0xFF3A2A1A));
                c.drawRect(j1 - 0.15f * u, sy - 0.7f * u, j1 + 0.15f * u, sy + 0.3f * u, paint);
                break;
            }
            default: { // old mill with a roof and a turning, splashing wheel
                paint.setColor(lit(0xFFB09B7C));
                c.drawRect(bank - 3f * u, sy - 5f * u, bank + 3f * u, sy, paint);
                paint.setColor(shadeA);
                c.drawRect(shadeSide < 0 ? bank - 3f * u : bank, sy - 5f * u, shadeSide < 0 ? bank : bank + 3f * u, sy, paint);
                paint.setColor(lit(0xFF5A3A2A));
                path.rewind();
                path.moveTo(bank - 3.5f * u, sy - 4.9f * u);
                path.lineTo(bank - 2.2f * u, sy - 7f * u);
                path.lineTo(bank + 2.2f * u, sy - 7f * u);
                path.lineTo(bank + 3.5f * u, sy - 4.9f * u);
                path.close();
                c.drawPath(path, paint);
                paint.setColor(night > 0.4f ? 0xFFFFD27A : lit(0xFF3A2A1A));
                c.drawRect(bank - 1.8f * u, sy - 3.8f * u, bank - 0.8f * u, sy - 2.8f * u, paint);
                c.drawRect(bank + 0.8f * u, sy - 3.8f * u, bank + 1.8f * u, sy - 2.8f * u, paint);
                float wx = bank - side * 3.6f * u;
                float wy = sy - 1.8f * u;
                paint.setColor(0x88FFFFFF);
                float splash = (float) Math.sin(sessionSeconds * 4) * 0.2f * u;
                c.drawOval(wx - 2.3f * u, sy - 0.5f * u - splash, wx + 2.3f * u, sy + 0.4f * u, paint);
                paint.setColor(lit(0xFF4A3A2A));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, 0.25f * u));
                c.drawCircle(wx, wy, 1.8f * u, paint);
                double wr = sessionSeconds * 0.8;
                for (int b = 0; b < 4; b++) {
                    double a = wr + b * Math.PI / 4;
                    float dx = (float) Math.cos(a) * 1.8f * u;
                    float dy = (float) Math.sin(a) * 1.8f * u;
                    c.drawLine(wx - dx, wy - dy, wx + dx, wy + dy, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                break;
            }
        }
    }

    /** Rocks in the rapids, with white water breaking round them. */
    private void drawRocks(Canvas c, float w, float horizon, float focal, float yaw) {
        if (rapSeg == null) {
            return;
        }
        for (int k = ROCKS - 1; k >= 0; k--) {
            float z = (float) (rapBase + ROCK_FIRST + k * ROCK_GAP - along);
            if (z < 3f || z > LOOK) {
                continue;
            }
            int zi = (int) z;
            float u = focal / z;
            float x = w / 2f + (offsets[zi] + rapSeg.rocks[k] - lateral - yaw * z) * u;
            float y = horizon + CAM_H * u;
            float fog = Math.min(1f, z / (LOOK * (1f - 0.55f * mist)));
            float surge = (float) Math.sin(sessionSeconds * 5 + k) * 0.15f;
            float ls = lightSide;
            // 3.25: dark water in the rock's lee, the pillow of white water piled against it, the
            // stone lit from the sun's side with a wet sheen, and a V of foam peeling back at you.
            paint.setColor(0x66000000 | (world(0xFF0E2430, fog * 0.6f) & 0x00FFFFFF));
            c.drawOval(x - 1.6f * u, y - 0.05f * u, x + 1.6f * u, y + 0.6f * u, paint);
            paint.setColor(world(0xFFE8F4F8, fog * 0.6f));
            c.drawOval(x - (1.7f + surge) * u, y - 0.35f * u, x + (1.7f + surge) * u, y + 0.35f * u, paint);
            paint.setColor(world(0xFF3A3A38, fog * 0.6f));
            c.drawOval(x - 1.1f * u, y - 1.3f * u, x + 1.1f * u, y + 0.15f * u, paint);
            paint.setColor(world(0xFF5E5D58, fog * 0.6f));
            c.drawOval(x - 1.0f * u + ls * 0.15f * u, y - 1.28f * u, x + 0.95f * u + ls * 0.15f * u, y - 0.05f * u, paint);
            paint.setColor(world(0xFF83817A, fog * 0.6f));
            c.drawOval(x - 0.55f * u + ls * 0.35f * u, y - 1.25f * u, x + 0.35f * u + ls * 0.35f * u, y - 0.6f * u, paint);
            paint.setColor(0x55FFFFFF);
            c.drawOval(x - 0.2f * u + ls * 0.4f * u, y - 1.18f * u, x + 0.15f * u + ls * 0.4f * u, y - 0.98f * u, paint);
            paint.setColor(0xB0000000 | (world(0xFFF2FAFC, fog * 0.6f) & 0x00FFFFFF));
            paint.setStrokeWidth(Math.max(1f, 0.14f * u));
            for (int s = -1; s <= 1; s += 2) {
                c.drawLine(x + s * 1.2f * u, y + 0.15f * u, x + s * (2.3f + surge) * u, y + 0.6f * u, paint);
            }
            // The next rock is ringed in the colour of how things stand.
            if (inRapids || rapBase - along < ROCK_FIRST + 30) {
                double rockAt = rapBase + ROCK_FIRST + k * ROCK_GAP;
                boolean next = rockAt > along && rockAt - along < ROCK_GAP;
                if (next) {
                    boolean danger = Math.abs(rapidsTarget() - rapSeg.rocks[k]) < ROCK_HIT;
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(3f));
                    paint.setColor(danger ? BAD : ACCENT);
                    c.drawOval(x - 1.5f * u, y - 1.6f * u, x + 1.5f * u, y + 0.4f * u, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
            }
        }
    }

    /**
     * The weir: a stone sill right across the river with the water pouring over it toward you, and
     * a marker post on each bank. While the boat is held below it the sill is ringed in amber, and
     * as the burst charges a ramp of white water builds up the face.
     */
    private void drawWeir(Canvas c, float w, float horizon, float focal, float yaw) {
        if (weirSeg == null || dir < 0) {
            return;
        }
        float z = (float) (weirBase - along);
        if (z < 2f || z > LOOK) {
            return;
        }
        boolean done = weirsDone.contains(weirKey);
        int zi = Math.max(0, Math.min(LOOK, (int) z));
        float u = focal / z;
        float x = w / 2f + (offsets[zi] - lateral - yaw * z) * u;
        float y = horizon + CAM_H * u;
        float fog = Math.min(1f, z / (LOOK * (1f - 0.55f * mist)));
        float half = (HALF_WIDTH + 2f) * u;
        float sill = 1.7f * u;
        // The pour: pale water falling down the face, racing as the charge builds.
        paint.setColor(world(0xFFD8ECF2, fog * 0.6f));
        c.drawRect(x - half, y - sill, x + half, y + 0.25f * u, paint);
        paint.setColor(world(0xFF9FC8D8, fog * 0.6f));
        paint.setStrokeWidth(Math.max(1f, 0.1f * u));
        double t = sessionSeconds * (1.5 + weirCharge * 2.5);
        for (int i = 0; i < 9; i++) {
            float f = (float) ((t + i * 0.31) % 1.0);
            float lx = x - half + (i + 0.5f) * (half * 2f / 9f);
            c.drawLine(lx, y - sill + f * sill, lx, y - sill + Math.min(sill, f * sill + 0.4f * u), paint);
        }
        // The stone crest, and the coping on top.
        paint.setColor(world(0xFF6E6A60, fog * 0.6f));
        c.drawRect(x - half, y - sill - 0.45f * u, x + half, y - sill + 0.1f * u, paint);
        paint.setColor(world(0xFF8D8A80, fog * 0.6f));
        c.drawRect(x - half, y - sill - 0.45f * u, x + half, y - sill - 0.25f * u, paint);
        // Marker posts, striped, one on each bank.
        for (int s = -1; s <= 1; s += 2) {
            float px = x + s * half;
            paint.setColor(world(0xFFF2F2F2, fog * 0.6f));
            c.drawRect(px - 0.22f * u, y - sill - 3.4f * u, px + 0.22f * u, y - sill, paint);
            paint.setColor(world(done ? 0xFF35D0BA : 0xFFF0B132, fog * 0.6f));
            c.drawRect(px - 0.22f * u, y - sill - 3.0f * u, px + 0.22f * u, y - sill - 2.2f * u, paint);
            c.drawRect(px - 0.22f * u, y - sill - 1.4f * u, px + 0.22f * u, y - sill - 0.6f * u, paint);
        }
        if (!done && z < 90f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3f));
            paint.setColor(weirBlocking ? (weirCharge > 0.05f ? ACCENT : BAD) : WARN);
            c.drawRect(x - half, y - sill - 0.6f * u, x + half, y + 0.3f * u, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        // Going over: a bow-wave of white water climbing the face.
        if (weirLift > 0) {
            float p = 1f - weirLift / 1.6f;
            paint.setColor((((int) (200 * (1f - p))) << 24) | 0x00FFFFFF);
            c.drawOval(x - half * 0.7f, y - sill - p * 2f * u, x + half * 0.7f, y + 0.4f * u, paint);
        }
    }

    /**
     * The expedition's destination, drawn on the water as you close on it: a lake opening out, a
     * wall of falls, or a gorge closing in. A pair of carved posts carries the name so there is no
     * doubt what you are rowing at.
     */
    private void drawDestination(Canvas c, float w, float horizon, float focal, float yaw) {
        if (dir < 0) {
            return;
        }
        // While the arrival panel is up the place you just reached is still the one on the water;
        // the new target is kilometres away and would draw nothing.
        double point = expArrived ? arrivedTarget : expTarget;
        int kind = expArrived ? arrivedKind : expKind;
        String name = expArrived ? arrivedName : expName;
        float z = (float) (point - along);
        if (z < 4f || z > LOOK) {
            return;
        }
        int zi = Math.max(0, Math.min(LOOK, (int) z));
        float u = focal / z;
        float x = w / 2f + (offsets[zi] - lateral - yaw * z) * u;
        float y = horizon + CAM_H * u;
        float fog = Math.min(1f, z / (LOOK * (1f - 0.55f * mist)));
        float half = (HALF_WIDTH + 3f) * u;
        switch (kind) {
            case DEST_FALLS: {
                paint.setColor(world(0xFF5E6A6E, fog * 0.55f));
                c.drawRect(x - half * 1.4f, y - 13f * u, x + half * 1.4f, y, paint);
                paint.setColor(world(0xFFEFF8FC, fog * 0.5f));
                c.drawRect(x - half, y - 12.5f * u, x + half, y + 0.4f * u, paint);
                paint.setStrokeWidth(Math.max(1f, 0.12f * u));
                paint.setColor(world(0xFFBFE3FF, fog * 0.5f));
                for (int i = 0; i < 10; i++) {
                    float f = (float) ((sessionSeconds * 1.1 + i * 0.21) % 1.0);
                    float lx = x - half + (i + 0.5f) * (half * 2f / 10f);
                    c.drawLine(lx, y - 12.5f * u + f * 12f * u, lx, y - 12.5f * u + f * 12f * u + 1.4f * u, paint);
                }
                // Spray boiling at the foot.
                paint.setColor(world(0xFFFFFFFF, fog * 0.5f) & 0xAAFFFFFF);
                float boil = (float) Math.sin(sessionSeconds * 3) * 0.3f * u;
                c.drawOval(x - half * 0.9f, y - 1.2f * u - boil, x + half * 0.9f, y + 0.9f * u, paint);
                break;
            }
            case DEST_GORGE: {
                for (int s = -1; s <= 1; s += 2) {
                    paint.setColor(world(s < 0 ? 0xFF4A4038 : 0xFF3A322C, fog * 0.55f));
                    path.reset();
                    path.moveTo(x + s * half * 0.6f, y);
                    path.lineTo(x + s * half * 0.9f, y - 22f * u);
                    path.lineTo(x + s * half * 2.6f, y - 24f * u);
                    path.lineTo(x + s * half * 2.6f, y + 1f * u);
                    path.close();
                    c.drawPath(path, paint);
                }
                paint.setColor(world(0xFF11161C, fog * 0.4f));
                c.drawRect(x - half * 0.6f, y - 22f * u, x + half * 0.6f, y, paint);
                break;
            }
            default: {
                // A lake: the river opens into a broad sheet with a far shore and low hills.
                paint.setColor(world(0xFF9FC4D8, fog * 0.4f));
                c.drawRect(x - half * 4f, y - 1.2f * u, x + half * 4f, y + 0.6f * u, paint);
                paint.setColor(world(0xFF4E6B5C, fog * 0.5f));
                c.drawRect(x - half * 4f, y - 2.6f * u, x + half * 4f, y - 1.2f * u, paint);
                paint.setColor(world(0xFF5F7A88, fog * 0.5f));
                for (int i = -2; i <= 2; i++) {
                    path.reset();
                    path.moveTo(x + i * half * 1.5f - half, y - 2.4f * u);
                    path.lineTo(x + i * half * 1.5f, y - (4.5f + (i & 1) * 1.6f) * u);
                    path.lineTo(x + i * half * 1.5f + half, y - 2.4f * u);
                    path.close();
                    c.drawPath(path, paint);
                }
                // Glitter on the open water.
                paint.setColor(world(0xFFFFFFFF, fog * 0.4f) & 0x99FFFFFF);
                for (int i = 0; i < 7; i++) {
                    float gx = x + (i - 3) * half * 0.9f + (float) Math.sin(sessionSeconds * 1.3 + i) * 0.4f * u;
                    c.drawOval(gx - 0.5f * u, y - 0.25f * u, gx + 0.5f * u, y - 0.05f * u, paint);
                }
                break;
            }
        }
        // The name posts: always drawn, whatever the destination is.
        for (int s = -1; s <= 1; s += 2) {
            float px = x + s * half;
            paint.setColor(world(0xFF6B4A2B, fog * 0.5f));
            c.drawRect(px - 0.3f * u, y - 5f * u, px + 0.3f * u, y, paint);
        }
        paint.setColor(world(0xFFF5C518, fog * 0.5f));
        c.drawRect(x - half, y - 5.4f * u, x + half, y - 4.2f * u, paint);
        if (z < 160f) {
            bold(c, name, x, y - 5.9f * u, Math.min(26f, Math.max(10f, 1.4f * u / dp(1f))), 0xFFF5C518,
                    Paint.Align.CENTER);
        }
    }

    /**
     * What the season puts in the air: blossom in spring, heat shimmer and dragonflies in summer,
     * leaves in autumn, snow in winter. Screen space, no allocation, and it drifts with the boat.
     */
    private void drawSeasonAir(Canvas c, float w, float h, float horizon) {
        double t = sessionSeconds;
        int n = season.airKind == RiverExplorerSeason.AIR_SNOW ? 60
                : season.airKind == RiverExplorerSeason.AIR_SHIMMER ? 16 : 34;
        float drift = dp(30f) + boat.value() * dp(14f);
        for (int i = 0; i < n; i++) {
            long hsh = (i + 23) * 2654435761L;
            float bx = ((hsh >>> 8) & 0xFFFF) / 65535f * (w + dp(120f)) - dp(60f);
            float sway = (float) Math.sin(t * (0.6 + (i % 5) * 0.2) + i) * dp(22f);
            switch (season.airKind) {
                case RiverExplorerSeason.AIR_SNOW: {
                    float fall = dp(70f) + ((hsh >>> 26) & 63) * dp(2.2f);
                    float y = (float) (((((hsh >>> 16) & 0xFFFF) / 65535f) * h + t * fall) % h);
                    bDot(c, bx + sway, y, dp(1.4f + (i % 3) * 0.9f), 0xCCFFFFFF);
                    break;
                }
                case RiverExplorerSeason.AIR_BLOSSOM: {
                    float fall = dp(45f) + ((hsh >>> 26) & 63) * dp(1.4f);
                    float y = (float) (((((hsh >>> 16) & 0xFFFF) / 65535f) * h + t * fall) % h);
                    float sp = (float) Math.sin(t * 3 + i) * dp(3.5f);
                    bOvalAA(c, bx + sway, y, dp(3.5f), Math.abs(sp) + dp(1.5f), 0f, 0xDDFFD6E8);
                    break;
                }
                case RiverExplorerSeason.AIR_LEAVES: {
                    float fall = dp(55f) + ((hsh >>> 26) & 63) * dp(1.8f);
                    float y = (float) (((((hsh >>> 16) & 0xFFFF) / 65535f) * h + t * fall) % h);
                    float spin = (float) Math.sin(t * 2.4 + i * 1.3);
                    bOvalAA(c, bx + sway, y, dp(6f) * Math.abs(spin) + dp(1f), dp(3f), 0f,
                            (i & 1) == 0 ? 0xEEE0922B : 0xEEC2661F);
                    break;
                }
                default: {
                    // Dragonflies skimming the water in the summer heat.
                    float y = horizon + dp(40f) + (((hsh >>> 16) & 0xFF) / 255f) * (h * 0.4f);
                    // Wrapped both ways: bx starts at -60dp, and a bare % on a negative number
                    // parks the first few dragonflies permanently off the left edge.
                    float span = w + dp(120f);
                    float dx = (float) (((((bx + dp(60f)) + t * drift * (0.4f + (i % 3) * 0.3f)) % span)
                            + span) % span) - dp(60f);
                    float wing = (float) Math.sin(t * 22 + i) * dp(4f);
                    bOvalAA(c, dx, y, dp(6f), dp(1.2f), 0f, 0x9935D0BA);
                    float wt = y - dp(1f) - Math.abs(wing);
                    float wb = y + dp(1f);
                    bOvalAA(c, dx, (wt + wb) * 0.5f, dp(2f), (wb - wt) * 0.5f, 0f, 0x66E6EDF7);
                    break;
                }
            }
        }
        bFlush(c);
    }

    /** Kayaks, rowboats and scullers ahead, seen from astern as you close on them. */
    private void drawTraffic(Canvas c, float w, float horizon, float focal, float yaw) {
        Traffic nearest = null;
        for (Traffic t : traffic) {
            if (!t.active) {
                continue;
            }
            float z = (float) ((t.pos - along) * dir);
            if (z < 4f || z > LOOK) {
                continue;
            }
            if (!t.passed && (nearest == null || z < (nearest.pos - along) * dir)) {
                nearest = t;
            }
        }
        // Draw far to near: at most four boats, a tiny selection sort needs no allocation.
        float lastZ = Float.MAX_VALUE;
        for (int n = 0; n < TRAFFIC; n++) {
            Traffic pick = null;
            float pickZ = -1f;
            for (Traffic t : traffic) {
                float z = (float) ((t.pos - along) * dir);
                if (t.active && z >= 4f && z <= LOOK && z < lastZ && z > pickZ) {
                    pick = t;
                    pickZ = z;
                }
            }
            if (pick == null) {
                break;
            }
            lastZ = pickZ;
            drawOneBoat(c, w, horizon, focal, yaw, pick, pickZ, pick == nearest);
        }
    }

    private void drawOneBoat(Canvas c, float w, float horizon, float focal, float yaw, Traffic t, float z, boolean tagged) {
        int zi = (int) z;
        float u = focal / z;
        float x = w / 2f + (offsets[zi] + dir * t.lane - lateral - yaw * z) * u;
        float y = horizon + CAM_H * u;
        float fog = Math.min(1f, z / (LOOK * (1f - 0.55f * mist)));
        int hull = world(t.colour, fog * 0.6f);
        int skin = world(0xFFE0B090, fog * 0.6f);
        int shirt = world(t.kind == SCULL ? 0xFFF2F2F2 : 0xFF2A3340, fog * 0.6f);
        float hullW = t.kind == ROWBOAT ? 1.5f : t.kind == SCULL ? 0.55f : 0.75f;
        float bob = (float) Math.sin(t.phase * 1.3f) * 0.05f * u;
        // Wake trailing behind toward us.
        paint.setColor(world(0xFFBFE3FF, fog * 0.6f) & 0x99FFFFFF);
        c.drawOval(x - hullW * 1.3f * u, y - 0.05f * u, x + hullW * 1.3f * u, y + 0.35f * u, paint);
        paint.setColor(0x55000000 | (world(0xFF0A1820, fog * 0.6f) & 0x00FFFFFF));
        c.drawOval(x - hullW * 1.1f * u, y + 0.02f * u, x + hullW * 1.1f * u, y + 0.32f * u, paint);
        paint.setColor(blend(hull, 0xFF000000, 0.3f));
        c.drawOval(x - hullW * u, y - 0.35f * u + bob, x + hullW * u, y + 0.15f * u + bob, paint);
        paint.setColor(hull);
        c.drawOval(x - hullW * 0.97f * u, y - 0.36f * u + bob, x + hullW * 0.97f * u, y + 0.02f * u + bob, paint);
        paint.setStrokeWidth(Math.max(1f, 0.05f * u));
        paint.setColor(blend(hull, 0xFFFFFFFF, 0.45f));
        c.drawLine(x - hullW * 0.8f * u, y - 0.3f * u + bob, x + hullW * 0.8f * u, y - 0.3f * u + bob, paint);
        // The crew: body, head, and what they pull with.
        paint.setColor(shirt);
        c.drawRect(x - 0.25f * u, y - 1.05f * u + bob, x + 0.25f * u, y - 0.3f * u + bob, paint);
        paint.setColor(skin);
        c.drawCircle(x, y - 1.25f * u + bob, 0.2f * u, paint);
        paint.setStrokeWidth(Math.max(1f, 0.07f * u));
        paint.setColor(world(0xFFD8C39A, fog * 0.6f));
        if (t.kind == KAYAK) {
            // Double-bladed paddle rocking side to side.
            float a = (float) Math.sin(t.phase * 2f) * 0.6f;
            float dx = (float) Math.cos(a) * 1.4f * u;
            float dy = (float) Math.sin(a) * 1.4f * u;
            float cy = y - 0.7f * u + bob;
            c.drawLine(x - dx, cy - dy, x + dx, cy + dy, paint);
            paint.setColor(hull);
            c.drawOval(x - dx - 0.2f * u, cy - dy - 0.1f * u, x - dx + 0.2f * u, cy - dy + 0.1f * u, paint);
            c.drawOval(x + dx - 0.2f * u, cy + dy - 0.1f * u, x + dx + 0.2f * u, cy + dy + 0.1f * u, paint);
        } else {
            // Oars sweeping together, blades dipping on the drive.
            float sweep = (float) Math.sin(t.phase * 2f);
            float span = t.kind == SCULL ? 2.6f : 2f;
            float dip = sweep > 0 ? 0.1f : -0.3f;
            float oy = y - 0.45f * u + bob;
            for (int s = -1; s <= 1; s += 2) {
                float bx = x + s * span * u;
                float by = y + dip * u + sweep * 0.1f * u;
                c.drawLine(x + s * 0.3f * u, oy, bx, by, paint);
            }
        }
        if (tagged) {
            float gap = z;
            long tk = t.kind * 1000000L + Math.round(gap);
            if (t.tag.stale(tk)) {
                t.tag.s = TRAFFIC_NAME[t.kind] + "  " + Math.round(gap) + " m";
            }
            String tag = t.tag.s;
            float ty = y - 1.6f * u - dp(14f);
            label(c, tag, x, ty, 11f, t.kind == SCULL ? WARN : TEXT, Paint.Align.CENTER);
        }
    }

    /**
     * 3.26: the boat, drawn in the boat's own frame (the caller translates it by {@link #bowDy}, so
     * the bow rises on the drive and settles through the recovery). The hull and pennant are the
     * 3.25 drawing; the bow wave, the side foam and the oars are new. Everything here runs a little
     * past the bottom of the view because the layer moves.
     */
    private void drawBow(Canvas c, float w, float h, float speed, float dt) {
        float cx = w / 2f;
        float deckTop = h * 0.80f;
        float bottom = h + dp(34f);
        float sp = Math.max(0f, Math.min(1f, vApp / 5f));
        float push = Math.max(0f, Math.min(1f, camSurgeVel / 2f));
        float ls = lightSide;
        // The bow wave: white water peeling off the stem, flaring out and brightening on every drive
        // and falling back as the boat glides, with foam streaming past the hull at the speed the
        // camera is actually moving - so the surge shows down here as well as in the scenery.
        if (sp > 0.04f) {
            int foamA = (int) Math.min(0xE0, 0x20 + 0x78 * sp + 0x50 * push);
            paint.setColor((foamA << 24) | 0x00EAF6FA);
            float flare = w * (0.05f * sp + 0.05f * push);
            for (int side = -1; side <= 1; side += 2) {
                path.rewind();
                path.moveTo(cx + side * dp(4f), deckTop + dp(2f));
                path.quadTo(cx + side * (w * 0.10f + flare), deckTop + (h - deckTop) * 0.45f,
                        cx + side * (w * 0.17f + w * 0.11f * sp + flare * 1.6f), bottom);
                path.lineTo(cx + side * w * 0.165f, bottom);
                path.close();
                c.drawPath(path, paint);
            }
            for (int i = 0; i < 12; i++) {
                float p = (float) ((foamMeters * 0.42 + i / 12.0) % 1.0);
                float side = (i & 1) == 0 ? -1f : 1f;
                float reach = w * 0.165f + w * 0.12f * sp + flare * 1.6f;
                float x0 = cx + side * reach * p;
                float y0 = deckTop + (bottom - deckTop) * p;
                // Streak length is the distance travelled in a short shutter: it stretches on the
                // drive and shrinks to flecks as the boat runs out.
                float len = (dp(6f) + dp(30f) * p) * (0.35f + vApp * 0.22f);
                bCapsule(c, x0, y0, x0 + side * len * 0.55f, y0 + len * 0.45f, dp(2f) + dp(3f) * p,
                        ((int) Math.min(255.0, foamA * 1.7f * Math.sin(Math.PI * p)) << 24) | 0x00FFFFFF);
            }
            bFlush(c);
        }
        // The hull: dark planking under a lighter deck, both with the light falling down them.
        float hw = w * 0.17f;
        cols2[0] = lit(0xFF5A3618);
        cols2[1] = lit(0xFF8B5A2B);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(grad(G_HULL, deckTop, h, cols2, pos2));
        path.rewind();
        path.moveTo(cx, deckTop - dp(4f));
        path.quadTo(cx + hw * 0.55f, deckTop + (h - deckTop) * 0.30f, cx + hw, h + dp(2f));
        path.lineTo(cx + hw * 1.04f, bottom);
        path.lineTo(cx - hw * 1.04f, bottom);
        path.lineTo(cx - hw, h + dp(2f));
        path.quadTo(cx - hw * 0.55f, deckTop + (h - deckTop) * 0.30f, cx, deckTop - dp(4f));
        path.close();
        c.drawPath(path, paint);
        float dw = w * 0.12f;
        cols2[0] = lit(0xFFCB9C64);
        cols2[1] = lit(0xFF9A683A);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(grad(G_DECK, deckTop, h, cols2, pos2));
        path.rewind();
        path.moveTo(cx, deckTop + dp(9f));
        path.quadTo(cx + dw * 0.55f, deckTop + (h - deckTop) * 0.35f, cx + dw, h + dp(2f));
        path.lineTo(cx + dw * 1.04f, bottom);
        path.lineTo(cx - dw * 1.04f, bottom);
        path.lineTo(cx - dw, h + dp(2f));
        path.quadTo(cx - dw * 0.55f, deckTop + (h - deckTop) * 0.35f, cx, deckTop + dp(9f));
        path.close();
        c.drawPath(path, paint);
        paint.setShader(null);
        // The half of the deck turned from the light.
        float shadeSide = ls >= 0f ? -1f : 1f;
        path2.rewind();
        path2.moveTo(cx, deckTop + dp(12f));
        path2.quadTo(cx + shadeSide * dw * 0.5f, deckTop + (h - deckTop) * 0.36f, cx + shadeSide * dw * 0.97f, h + dp(2f));
        path2.lineTo(cx + shadeSide * dw, bottom);
        path2.lineTo(cx, bottom);
        path2.close();
        paint.setColor(((int) (0x18 + 0x18 * Math.abs(ls)) << 24));
        c.drawPath(path2, paint);
        // Seams converging on the stem, and the lit rim of the gunwale. The rim was a stroked path,
        // which Skia rasterises on the CPU; it is now the deck's outline stroked in the batch.
        int seam = 0x55000000 | (lit(0xFF4A2C14) & 0x00FFFFFF);
        bLine(c, cx, deckTop + dp(16f), cx, bottom, dp(1.5f), seam);
        for (int side = -1; side <= 1; side += 2) {
            bLine(c, cx + side * dp(1f), deckTop + dp(18f), cx + side * dw * 0.36f, h, dp(1.5f), seam);
            bLine(c, cx + side * dp(2f), deckTop + dp(18f), cx + side * dw * 0.7f, h, dp(1.5f), seam);
        }
        {
            int np = 0;
            float sx0 = cx;
            float sy0 = deckTop + dp(9f);
            float qcy = deckTop + (h - deckTop) * 0.35f;
            for (int i = 0; i <= 16; i++) {
                float tq = i / 16f;
                polyX[np] = (1 - tq) * (1 - tq) * sx0 + 2 * (1 - tq) * tq * (cx + dw * 0.55f) + tq * tq * (cx + dw);
                polyY[np] = (1 - tq) * (1 - tq) * sy0 + 2 * (1 - tq) * tq * qcy + tq * tq * (h + dp(2f));
                np++;
            }
            polyX[np] = cx + dw * 1.04f;
            polyY[np] = bottom;
            np++;
            polyX[np] = cx - dw * 1.04f;
            polyY[np] = bottom;
            np++;
            for (int i = 0; i < 16; i++) {
                float tq = i / 16f;
                polyX[np] = (1 - tq) * (1 - tq) * (cx - dw) + 2 * (1 - tq) * tq * (cx - dw * 0.55f) + tq * tq * sx0;
                polyY[np] = (1 - tq) * (1 - tq) * (h + dp(2f)) + 2 * (1 - tq) * tq * qcy + tq * tq * sy0;
                np++;
            }
            bPolyStroke(c, polyX, polyY, np, dp(2.5f), 0x80000000 | (lit(0xFFFFE6C0) & 0x00FFFFFF));
        }
        bFlush(c);
        // The stem post with a brass cap, and a pennant on its staff. It streams with the speed the
        // camera feels and snaps out straight on each drive.
        float staffTop = deckTop - dp(40f);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(lit(0xFF3A2A1A));
        c.drawLine(cx, deckTop + dp(2f), cx, staffTop, paint);
        float wind = Math.max(0f, Math.min(1f, sp + push * 0.4f));
        float flap = (float) Math.sin(sessionSeconds * (5 + 9 * wind)) * dp(2f + 5f * (1f - wind * 0.5f));
        float flagLen = dp(22f + 26f * wind);
        float droop = dp(10f) * (1f - wind);
        path2.rewind();
        path2.moveTo(cx, staffTop);
        path2.quadTo(cx + flagLen * 0.5f, staffTop + dp(3f) + flap + droop * 0.5f,
                cx + flagLen, staffTop + dp(6f) + flap * 1.4f + droop);
        path2.quadTo(cx + flagLen * 0.5f, staffTop + dp(10f) - flap * 0.4f + droop * 0.5f, cx, staffTop + dp(13f));
        path2.close();
        paint.setColor(lit(ACCENT));
        c.drawPath(path2, paint);
        paint.setColor(lit(0xFF4A2E16));
        rect.set(cx - dp(4f), deckTop - dp(4f), cx + dp(4f), deckTop + dp(14f));
        c.drawRoundRect(rect, dp(3f), dp(3f), paint);
        paint.setColor(lit(0xFFD9A441));
        c.drawCircle(cx, deckTop - dp(3f), dp(5.5f), paint);
        paint.setColor(0xAAFFFFFF);
        c.drawCircle(cx + ls * dp(2f), deckTop - dp(5f), dp(2f), paint);
        if (light < 0.55f) {
            // A lantern on the bow once it gets dark, swinging a little as the boat pitches.
            float a = Math.min(1f, (0.55f - light) / 0.25f);
            Fx.glow(c, cx, deckTop + dp(10f), dp(110f), ((int) (a * 0x88) << 24) | 0x00FFD27A);
            paint.setColor(0xFFFFE2A0);
            c.drawCircle(cx, deckTop + dp(12f), dp(6f), paint);
        }
        drawOars(c, w, h);
    }

    /**
     * The sculls, from the real stroke ({@link #oarPhase()}): forward and squared at the catch,
     * buried and churning white water through the drive, out and feathered flat at the finish,
     * dripping as they come forward, and rolled square again just before they go back in. The
     * blades are drawn in perspective - small out at the catch, big as they sweep past you.
     */
    private void drawOars(Canvas c, float w, float h) {
        float cx = w / 2f;
        float sweep = phaseNow * phaseNow * (3f - 2f * phaseNow);
        float a = (float) Math.toRadians(OAR_CATCH_DEG + (OAR_FINISH_DEG - OAR_CATCH_DEG) * sweep);
        float cosA = (float) Math.cos(a);
        float sinA = (float) Math.sin(a);
        int waterTint = lit(season.waterA);
        int bladeWhite = lit(0xFFF2F2F2);
        int stripe = lit(ACCENT);
        double t = sessionSeconds;
        for (int k = 0; k < 2; k++) {
            float side = k == 0 ? -1f : 1f;
            float pivotX = cx + side * w * 0.12f;
            float pivotY = h * 0.96f;
            // Where the blade meets the water, and how big it is there.
            float wx = pivotX + side * cosA * w * 0.33f;
            float wy = pivotY + sinA * h * 0.40f;
            float persp = Math.max(0.55f, Math.min(1.5f, (wy - h * 0.40f) / (h * 0.45f)));
            bladeWaterX[k] = wx;
            bladeWaterY[k] = wy;
            float liftPx = bladeLift * dp(48f) * persp;
            float by = wy - liftPx;
            float bl = dp(84f) * persp;
            float bh = dp(18f) * persp;
            // Along the loom, outward.
            float lx = wx - pivotX;
            float ly = by - pivotY;
            float len = (float) Math.sqrt(lx * lx + ly * ly);
            float ux = lx / Math.max(1f, len);
            float uy = ly / Math.max(1f, len);
            bladeTipX[k] = wx + ux * bl * 0.8f;
            bladeTipY[k] = by + uy * bl * 0.8f;
            bladeTipWaterY[k] = bladeTipY[k] + liftPx;
            boolean buried = rising && bladeLift < 0.3f;
            // A dark spot on the water under a lifted blade says how high it is.
            if (bladeLift > 0.08f) {
                paint.setColor(((int) (0x38 * Math.min(1f, bladeLift)) << 24));
                c.drawOval(wx - bl * 0.4f, wy - bh * 0.35f, wx + bl * 0.75f, wy + bh * 0.45f, paint);
            }
            // Behind a buried blade the water heaps up white and churns: the harder the drive, the
            // bigger the boil.
            if (buried) {
                float boil = 0.5f + 0.5f * Math.min(1f, effort);
                float wob = (float) Math.sin(t * 23 + k * 2) * dp(3f) * persp;
                paint.setColor(0x55000000 | (blend(waterTint, 0xFF02080E, 0.5f) & 0x00FFFFFF));
                c.drawOval(wx - bl * 0.55f, wy - bh * 0.5f, wx + bl * 0.95f, wy + bh * 1.1f, paint);
                paint.setColor(((int) (0xC8 * boil) << 24) | 0x00EEF8FB);
                c.drawOval(wx - bl * 0.5f + wob, wy - bh * 0.55f, wx + bl * 0.9f + wob, wy + bh * 0.7f, paint);
                paint.setColor(0xE6FFFFFF);
                c.drawOval(wx - bl * 0.25f - wob, wy - bh * 0.3f, wx + bl * 0.45f - wob, wy + bh * 0.25f, paint);
            }
            // The loom: a shadow under it, the wood, a highlight along the top, a leather collar.
            float rootX = wx - ux * bl * 0.2f;
            float rootY = by - uy * bl * 0.2f;
            // Round-capped lines at an angle are rasterised on the CPU; these four were the biggest
            // masks on the screen after the banks. Now capsules in the batch.
            bCapsule(c, pivotX, pivotY + dp(5f), rootX, rootY + dp(5f) + liftPx * 0.5f, dp(9f), 0x44000000);
            bCapsule(c, pivotX, pivotY, rootX, rootY, dp(8f), lit(0xFFD9BE90));
            bCapsule(c, pivotX, pivotY - dp(2f), rootX, rootY - dp(2f), dp(2f), 0x88FFFFFF);
            bCapsule(c, pivotX + ux * dp(30f), pivotY + uy * dp(30f), pivotX + ux * dp(58f), pivotY + uy * dp(58f),
                    dp(12f), lit(0xFF3A2A1A));
            bFlush(c);
            // The blade, along the loom. Squared it stands tall; feathered it lies flat and reads as
            // a thin sliver. Buried, the water greys it.
            float face = 0.22f + 0.78f * bladeSquare;
            float deg = (float) Math.toDegrees(Math.atan2(uy, ux));
            int bladeCol = buried ? blend(bladeWhite, waterTint, 0.5f) : bladeWhite;
            int stripeCol = buried ? blend(stripe, waterTint, 0.5f) : stripe;
            c.save();
            c.translate(wx, by);
            c.rotate(deg);
            c.scale(1f, face);
            rect.set(-bl * 0.2f, -bh, bl * 0.8f, bh);
            paint.setColor(bladeCol);
            c.drawRoundRect(rect, bh * 0.9f, bh * 0.9f, paint);
            rect.set(-bl * 0.16f, bh * 0.1f, bl * 0.78f, bh);
            paint.setColor(0x30000000);
            c.drawRoundRect(rect, bh * 0.8f, bh * 0.8f, paint);
            paint.setColor(stripeCol);
            c.drawRect(bl * 0.52f, -bh * 0.95f, bl * 0.64f, bh * 0.95f, paint);
            paint.setColor(0x66FFFFFF);
            c.drawRect(-bl * 0.1f, -bh * 0.75f, bl * 0.7f, -bh * 0.5f, paint);
            c.restore();
            if (buried) {
                // The waterline across the buried blade: it is IN the river, not over it.
                paint.setColor(0xB0000000 | (blend(waterTint, 0xFFFFFFFF, 0.25f) & 0x00FFFFFF));
                c.drawOval(wx - bl * 0.35f, wy - bh * 0.15f, wx + bl * 0.95f, wy + bh * 0.95f, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2.5f) * persp);
                paint.setColor(0xDDFFFFFF);
                c.drawOval(wx - bl * 0.35f, wy - bh * 0.15f, wx + bl * 0.95f, wy + bh * 0.95f, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
    }

    /** Fireflies over the banks at night: in the world layer, so they ride the camera's pitch. */
    private void drawFireflies(Canvas c, float w, float h) {
        float dark = 1f - light;
        if (dark <= 0.5f || rain >= 0.3f) {
            return;
        }
        double t = sessionSeconds;
        for (int i = 0; i < 14; i++) {
            long hsh = (i + 11) * 2654435761L;
            float fx0 = ((hsh >>> 8) & 0xFFFF) / 65535f;
            float px = (fx0 < 0.5f ? fx0 * 0.5f : 0.75f + (fx0 - 0.5f) * 0.5f) * w + (float) Math.sin(t * 0.7 + i) * dp(30f);
            float py = h * (0.46f + (((hsh >>> 24) & 0xFF) / 255f) * 0.22f) + (float) Math.cos(t * 0.9 + i * 2) * dp(14f);
            float blink = Math.max(0f, (float) Math.sin(t * 2.3 + i * 1.9));
            bDot(c, px, py, dp(2.5f), ((int) (blink * (dark - 0.5f) * 2f * 230) << 24) | 0x00E8FF8A);
        }
        bFlush(c);
    }

    /** Where the minimap goes, and the map itself brought up to date with what has been rowed. */
    private void layMinimap(float w, float h) {
        int mw = (int) Math.min(w * 0.24f, dp(280f));
        int mh = (int) Math.min(h * 0.34f, dp(190f));
        mapBtnL = w - mw - dp(12f);
        mapBtnT = dp(12f);
        mapBtnR = mapBtnL + mw;
        mapBtnB = mapBtnT + mh + dp(34f);
        if (map == null || map.getWidth() != mw || map.getHeight() != mh || mapExploredCount != explored.size()) {
            if (!(map != null && map.getWidth() == mw && map.getHeight() == mh && addToMap(mh))) {
                rebuildMap(mw, mh);
            }
            explorePct = surveyedPercent();
            mapCaption = String.format(java.util.Locale.US, "%.0f%% SURVEYED", explorePct);
        }
    }

    private void drawMinimap(Canvas c, float w, float h) {
        int mw = (int) Math.min(w * 0.24f, dp(280f));
        int mh = (int) Math.min(h * 0.34f, dp(190f));
        float left = w - mw - dp(12f);
        float top = dp(12f);
        if (map == null) {
            return;
        }
        // 3.26: an opaque card behind the map and its caption. The map bitmap is translucent, so a
        // tall bank tree close to the boat used to show straight through it - the HUD always wins.
        panel(c, left - dp(6f), top - dp(6f), left + mw + dp(6f), top + mh + dp(34f), dp(10f), 0xFF0A121C);
        c.drawBitmap(map, left, top, null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0xFF243246);
        c.drawRect(left, top, left + mw, top + mh, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x40FFFFFF);
        c.drawRect(left + dp(1f), top, left + mw - dp(1f), top + dp(1f), paint);
        // You: a dot and a heading tick.
        int idx = segIndex(along);
        Seg seg = segAt(idx);
        float f = (float) ((along - idx * SEG_LEN) / 20f);
        int i0 = Math.max(0, Math.min(19, (int) f));
        float t = Math.max(0f, Math.min(1f, f - i0));
        float wx = seg.xs[i0] + (seg.xs[i0 + 1] - seg.xs[i0]) * t;
        float wy = seg.ys[i0] + (seg.ys[i0 + 1] - seg.ys[i0]) * t;
        float px = left + dp(8f) + (wx - mapMinX) * mapScale;
        float py = top + mh - dp(8f) - (wy - mapMinY) * mapScale;
        Fx.glow(c, px, py, dp(14f), 0x8835D0BA);
        paint.setColor(dir > 0 ? ACCENT : 0xFFF5C518);
        c.drawCircle(px, py, dp(4.5f), paint);
        label(c, mapCaption, left + dp(6f), top + mh + dp(25f), SMALL, TEXT, Paint.Align.LEFT);
        // Two corners pulling apart: this opens.
        float ex = left + mw - dp(16f);
        float ey = top + mh + dp(17f);
        paint.setColor(ACCENT);
        for (int k = -1; k <= 1; k += 2) {
            c.drawRect(ex + (k > 0 ? 0f : -dp(9f)), ey + k * dp(9f) - dp(1.5f), ex + (k > 0 ? dp(9f) : 0f), ey + k * dp(9f) + dp(1.5f), paint);
            c.drawRect(ex + k * dp(9f) - dp(1.5f), ey + (k > 0 ? 0f : -dp(9f)), ex + k * dp(9f) + dp(1.5f), ey + (k > 0 ? dp(9f) : 0f), paint);
        }
    }

    /* ---------- the surveyed map ---------- */

    /**
     * How much of the river system has been rowed, as a percent. The river never ends, so the
     * denominator is the surveyed part of it: every branch within {@link #MAP_FORKS} forks of the
     * source, {@link #MAP_SEGS} stretches in all. That is a number that can actually be filled in.
     */
    private float surveyedPercent() {
        int found = 0;
        for (String key : explored) {
            int colon = key.lastIndexOf(':');
            if (colon < 0) {
                continue;
            }
            if (colon <= MAP_FORKS) {
                found++;
            }
        }
        return Math.min(100f, found * 100f / MAP_SEGS);
    }

    /**
     * The whole surveyed river, rowed branches solid and the rest as faint stubs so you can see
     * where there is still river to find. Rendered to a Bitmap and kept: 189 stretches is ~3,800
     * line segments, which is not something to draw every frame on this tablet.
     */
    private void rebuildBigMap(int mw, int mh) {
        if (bigMap == null || bigMap.getWidth() != mw || bigMap.getHeight() != mh) {
            bigMap = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888);
        }
        bigMapCount = explored.size();
        bigMapW = mw;
        bigMapH = mh;
        Canvas mc = new Canvas(bigMap);
        mc.drawColor(0xFF070C14);
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        // Two passes: measure the whole tree, then draw it. The Segs are cached after the first.
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                float spanX = Math.max(600f, maxX - minX);
                float spanY = Math.max(600f, maxY - minY);
                bigMapScale = Math.min((mw - dp(40f)) / spanX, (mh - dp(40f)) / spanY);
                bigMapMinX = minX - (spanX - (maxX - minX)) / 2f;
                bigMapMinY = minY - (spanY - (maxY - minY)) / 2f;
            }
            for (int f = 0; f <= MAP_FORKS; f++) {
                int branches = 1 << f;
                for (int b = 0; b < branches; b++) {
                    String prefix = branchPrefix(f, b);
                    for (int k = 0; k < SEGS_PER_FORK; k++) {
                        int index = f * SEGS_PER_FORK + k;
                        Seg s = geom(prefix, index);
                        if (pass == 0) {
                            for (int i = 0; i <= 20; i += 5) {
                                minX = Math.min(minX, s.xs[i]);
                                maxX = Math.max(maxX, s.xs[i]);
                                minY = Math.min(minY, s.ys[i]);
                                maxY = Math.max(maxY, s.ys[i]);
                            }
                        } else {
                            drawMapSeg(mc, s, explored.contains(prefix + ":" + index), mh);
                        }
                    }
                }
            }
        }
    }

    /** The fork choices for branch {@code b} at fork level {@code f}, bit 0 being the first fork. */
    private static String branchPrefix(int f, int b) {
        StringBuilder sb = new StringBuilder(f);
        for (int i = 0; i < f; i++) {
            sb.append(((b >> i) & 1) == 0 ? 'L' : 'R');
        }
        return sb.toString();
    }

    private final Paint mapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private void drawMapSeg(Canvas mc, Seg s, boolean known, int mh) {
        mapPaint.setStyle(Paint.Style.STROKE);
        mapPaint.setStrokeCap(Paint.Cap.ROUND);
        mapPaint.setStrokeWidth(known ? dp(5f) : dp(2f));
        mapPaint.setColor(known ? 0xFF5AA7D6 : 0x9946607A);
        int step = known ? 1 : 3;   // unexplored water is dashed: a stub, not a route
        for (int i = 0; i + step <= 20; i += step * (known ? 1 : 2)) {
            mc.drawLine(dp(20f) + (s.xs[i] - bigMapMinX) * bigMapScale,
                    mh - dp(20f) - (s.ys[i] - bigMapMinY) * bigMapScale,
                    dp(20f) + (s.xs[i + step] - bigMapMinX) * bigMapScale,
                    mh - dp(20f) - (s.ys[i + step] - bigMapMinY) * bigMapScale, mapPaint);
        }
        if (!known) {
            return;
        }
        mapPaint.setStyle(Paint.Style.FILL);
        if (s.rapids) {
            mapPaint.setColor(0xCCFFFFFF);
            int k = Math.min(20, (int) ((s.rapidsAt + RAPIDS_LEN / 2) / 20f));
            mc.drawCircle(dp(20f) + (s.xs[k] - bigMapMinX) * bigMapScale,
                    mh - dp(20f) - (s.ys[k] - bigMapMinY) * bigMapScale, dp(2.5f), mapPaint);
        }
        if (s.weir) {
            mapPaint.setColor(0xFFF0B132);
            int k = Math.min(20, (int) (s.weirAt / 20f));
            float wx = dp(20f) + (s.xs[k] - bigMapMinX) * bigMapScale;
            float wy = mh - dp(20f) - (s.ys[k] - bigMapMinY) * bigMapScale;
            mc.drawRect(wx - dp(4f), wy - dp(1.6f), wx + dp(4f), wy + dp(1.6f), mapPaint);
        }
        if (s.landmark >= 0 && bests.getString("river.found." + s.prefix + ":" + s.index) != null) {
            mapPaint.setColor(0xFFF5C518);
            int k = (int) (s.landmarkAt / 20f);
            mc.drawCircle(dp(20f) + (s.xs[k] - bigMapMinX) * bigMapScale,
                    mh - dp(20f) - (s.ys[k] - bigMapMinY) * bigMapScale, dp(3.5f), mapPaint);
        }
    }

    private void drawBigMap(Canvas c, float w, float h) {
        paint.setColor(0xF204070C);
        c.drawRect(0, 0, w, h, paint);
        int mw = (int) Math.min(w - dp(48f), dp(1100f));
        int mh = (int) Math.min(h - dp(150f), dp(640f));
        if (mw < 40 || mh < 40) {
            return;
        }
        if (bigMap == null || bigMapW != mw || bigMapH != mh || bigMapCount != explored.size()) {
            rebuildBigMap(mw, mh);
            explorePct = surveyedPercent();
        }
        float left = (w - mw) / 2f;
        float top = dp(96f);
        c.drawBitmap(bigMap, left, top, null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0xFF23303F);
        c.drawRect(left, top, left + mw, top + mh, paint);
        paint.setStyle(Paint.Style.FILL);

        // Where you are now, and where the expedition is headed.
        int idx = segIndex(along);
        Seg seg = segAt(idx);
        float f = (float) ((along - idx * SEG_LEN) / 20f);
        int i0 = Math.max(0, Math.min(19, (int) f));
        float ft = Math.max(0f, Math.min(1f, f - i0));
        float px = left + dp(20f) + (seg.xs[i0] + (seg.xs[i0 + 1] - seg.xs[i0]) * ft - bigMapMinX) * bigMapScale;
        float py = top + mh - dp(20f) - (seg.ys[i0] + (seg.ys[i0 + 1] - seg.ys[i0]) * ft - bigMapMinY) * bigMapScale;
        int tIdx = segIndex(expTarget);
        if (tIdx <= MAP_FORKS * SEGS_PER_FORK + 2) {
            Seg ts = segAt(tIdx);
            int tk = Math.min(20, (int) ((expTarget - tIdx * SEG_LEN) / 20f));
            float tx = left + dp(20f) + (ts.xs[tk] - bigMapMinX) * bigMapScale;
            float ty = top + mh - dp(20f) - (ts.ys[tk] - bigMapMinY) * bigMapScale;
            Fx.glow(c, tx, ty, dp(22f), 0x66F5C518);
            paint.setColor(0xFFF5C518);
            drawStar(c, tx, ty, dp(8f));
            label(c, expName, tx, ty - dp(14f), SMALL, 0xFFF5C518, Paint.Align.CENTER);
        }
        Fx.glow(c, px, py, dp(20f), 0x8835D0BA);
        paint.setColor(ACCENT);
        c.drawCircle(px, py, dp(6f), paint);

        bold(c, "THE RIVER", dp(30f), dp(42f), 26f, TEXT, Paint.Align.LEFT);
        bold(c, String.format(java.util.Locale.US, "%.0f%% SURVEYED", explorePct), dp(30f), dp(80f), 30f,
                0xFFF5C518, Paint.Align.LEFT);
        // The fill-in bar: the whole surveyed system, and how much of it you have rowed.
        float bl = dp(330f);
        float br = Math.min(w - dp(30f), dp(960f));
        rect.set(bl, dp(22f), br, dp(46f));
        paint.setColor(0xFF16202C);
        c.drawRoundRect(rect, dp(6f), dp(6f), paint);
        rect.set(bl, dp(22f), bl + (br - bl) * explorePct / 100f, dp(46f));
        paint.setColor(ACCENT);
        c.drawRoundRect(rect, dp(6f), dp(6f), paint);
        label(c, explored.size() + " of " + MAP_SEGS + " stretches  ·  " + landmarksFound + " landmarks",
                bl, dp(77f), SMALL, TEXT, Paint.Align.LEFT);
        // The year's wheel: what the river does in each season, with this month's one lit. The
        // rower asked for spring to run faster and summer slower - this is where that is legible.
        float cellW = Math.min(dp(170f), (w - dp(60f)) / RiverExplorerSeason.count());
        float cellsL = w - dp(30f) - cellW * RiverExplorerSeason.count();
        for (int i = 0; i < RiverExplorerSeason.count(); i++) {
            RiverExplorerSeason s = RiverExplorerSeason.byIndex(i);
            boolean now = s.index == season.index;
            rect.set(cellsL + cellW * i + dp(3f), dp(16f), cellsL + cellW * (i + 1) - dp(3f), dp(84f));
            paint.setColor(now ? 0xFF223142 : 0xFF121A24);
            c.drawRoundRect(rect, dp(6f), dp(6f), paint);
            paint.setColor(now ? ACCENT : blend(s.grassA, 0xFF121A24, 0.45f));
            c.drawRect(rect.left, dp(16f), rect.right, dp(21f), paint);
            label(c, s.name, rect.centerX(), dp(46f), SMALL, now ? TEXT : DIM, Paint.Align.CENTER);
            label(c, String.format(java.util.Locale.US, "%.2f m/s", s.current), rect.centerX(), dp(74f), SMALL,
                    now ? ACCENT : DIM, Paint.Align.CENTER);
        }
        label(c, "faint = not found yet    ● landmark    ▬ weir    ○ rapids    ·    tap to close",
                w / 2f, h - dp(18f), SMALL, DIM, Paint.Align.CENTER);
    }

    private void drawStar(Canvas c, float cx, float cy, float r) {
        path.reset();
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * i / 5 - Math.PI / 2;
            float rr = (i & 1) == 0 ? r : r * 0.45f;
            float x = cx + (float) Math.cos(a) * rr;
            float y = cy + (float) Math.sin(a) * rr;
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        c.drawPath(path, paint);
    }

    /*
     * The minimap used to be redrawn from scratch - every explored stretch, 20 lines each, on the
     * CPU, after parsing every key - each time a new stretch was entered: a 1500-stretch river is
     * 30,000 lines in one frame, a hitch every couple of minutes. When exactly one stretch has been
     * added and it lies inside the map's current bounds (so the scale is what a rebuild would pick),
     * only that stretch is drawn onto the map, plus the dots of any landmarks found since the last
     * draw. Anything else - a resize, a new session, the map growing - rebuilds as before.
     */
    private boolean mapIncremental;
    private String mapNewKey;
    private final Seg[] mapFound = new Seg[8];
    private int mapFoundCount;
    private float mapRawMinX;
    private float mapRawMaxX;
    private float mapRawMinY;
    private float mapRawMaxY;
    private final Canvas mapCanvas = new Canvas();
    private final Paint mapLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mapDot = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Seg segForKey(String key) {
        int colon = key.lastIndexOf(':');
        if (colon < 0) {
            return null;
        }
        try {
            return geom(key.substring(0, colon), Integer.parseInt(key.substring(colon + 1)));
        } catch (NumberFormatException ignored) {
            return null; // a malformed key from an older save is skipped
        }
    }

    /** @return true when the one new stretch was drawn onto the existing map */
    private boolean addToMap(int mh) {
        if (!mapIncremental || mapNewKey == null || explored.size() != mapExploredCount + 1
                || mapFoundCount > mapFound.length || !explored.contains(mapNewKey)) {
            return false;
        }
        Seg s = segForKey(mapNewKey);
        if (s == null) {
            return false;
        }
        for (int i = 0; i <= 20; i += 5) {
            if (s.xs[i] < mapRawMinX || s.xs[i] > mapRawMaxX || s.ys[i] < mapRawMinY || s.ys[i] > mapRawMaxY) {
                return false;
            }
        }
        mapExploredCount = explored.size();
        mapCanvas.setBitmap(map);
        try {
            drawMapStretch(mapCanvas, s, mh);
            for (int k = 0; k < mapFoundCount; k++) {
                drawMapLandmark(mapCanvas, mapFound[k], mh);
            }
        } finally {
            mapCanvas.setBitmap(null);
        }
        mapFoundCount = 0;
        mapNewKey = null;
        return true;
    }

    private void drawMapStretch(Canvas mc, Seg s, int mh) {
        for (int i = 0; i < 20; i++) {
            mc.drawLine(dp(8f) + (s.xs[i] - mapMinX) * mapScale, mh - dp(8f) - (s.ys[i] - mapMinY) * mapScale,
                    dp(8f) + (s.xs[i + 1] - mapMinX) * mapScale, mh - dp(8f) - (s.ys[i + 1] - mapMinY) * mapScale, mapLine);
        }
        if (s.rapids) {
            // Rapids marked in white on the map, so you know where they wait.
            mapDot.setColor(0xCCFFFFFF);
            int k = Math.min(20, (int) ((s.rapidsAt + RAPIDS_LEN / 2) / 20f));
            mc.drawCircle(dp(8f) + (s.xs[k] - mapMinX) * mapScale, mh - dp(8f) - (s.ys[k] - mapMinY) * mapScale, dp(2f), mapDot);
        }
        drawMapLandmark(mc, s, mh);
    }

    private void drawMapLandmark(Canvas mc, Seg s, int mh) {
        if (s.landmark >= 0 && bests.getString("river.found." + s.prefix + ":" + s.index) != null) {
            mapDot.setColor(0xFFF5C518);
            int k = (int) (s.landmarkAt / 20f);
            mc.drawCircle(dp(8f) + (s.xs[k] - mapMinX) * mapScale, mh - dp(8f) - (s.ys[k] - mapMinY) * mapScale, dp(3f), mapDot);
        }
    }

    private void rebuildMap(int mw, int mh) {
        if (map == null || map.getWidth() != mw || map.getHeight() != mh) {
            map = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888);
        }
        mapExploredCount = explored.size();
        mapCanvas.setBitmap(map);
        Canvas mc = mapCanvas;
        mc.drawColor(0xCC0A121C, android.graphics.PorterDuff.Mode.SRC);
        java.util.List<Seg> segs = new java.util.ArrayList<>();
        mapMinX = Float.MAX_VALUE;
        mapMaxX = -Float.MAX_VALUE;
        mapMinY = Float.MAX_VALUE;
        mapMaxY = -Float.MAX_VALUE;
        for (String key : explored) {
            Seg s = segForKey(key);
            if (s == null) {
                continue;
            }
            segs.add(s);
            for (int i = 0; i <= 20; i += 5) {
                mapMinX = Math.min(mapMinX, s.xs[i]);
                mapMaxX = Math.max(mapMaxX, s.xs[i]);
                mapMinY = Math.min(mapMinY, s.ys[i]);
                mapMaxY = Math.max(mapMaxY, s.ys[i]);
            }
        }
        if (segs.isEmpty()) {
            mapMinX = -500;
            mapMaxX = 500;
            mapMinY = -100;
            mapMaxY = 900;
        }
        mapRawMinX = mapMinX;
        mapRawMaxX = mapMaxX;
        mapRawMinY = mapMinY;
        mapRawMaxY = mapMaxY;
        float spanX = Math.max(800f, mapMaxX - mapMinX);
        float spanY = Math.max(800f, mapMaxY - mapMinY);
        mapScale = Math.min((mw - dp(16f)) / spanX, (mh - dp(16f)) / spanY);
        mapMinX -= (spanX - (mapMaxX - mapMinX)) / 2f;
        mapMinY -= (spanY - (mapMaxY - mapMinY)) / 2f;
        mapLine.setStyle(Paint.Style.STROKE);
        mapLine.setStrokeCap(Paint.Cap.ROUND);
        mapLine.setStrokeWidth(dp(2.5f));
        mapLine.setColor(0xFF5AA7D6);
        for (Seg s : segs) {
            drawMapStretch(mc, s, mh);
        }
        mapCanvas.setBitmap(null);
        // An empty map has made-up bounds; the first stretch must rebuild them.
        mapIncremental = !segs.isEmpty();
        mapFoundCount = 0;
        mapNewKey = null;
    }

    /* ---------- 3.25 HUD styling ---------- */

    /**
     * A HUD panel in the app's family: rounded, a faint sheen over its top half, a hairline border
     * and a lighter top edge. Leaves {@link #rect} set to the panel's bounds.
     */
    private void panel(Canvas c, float l, float t, float r, float b, float radius, int fill) {
        int a = fill >>> 24;
        rect.set(l, t, r, b);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        c.drawRoundRect(rect, radius, radius, paint);
        rect.set(l + dp(1f), t + dp(1f), r - dp(1f), t + (b - t) * 0.48f);
        paint.setColor(((a * 0x14 / 0xFF) << 24) | 0x00FFFFFF);
        c.drawRoundRect(rect, Math.max(0f, radius - dp(1f)), Math.max(0f, radius - dp(1f)), paint);
        rect.set(l, t, r, b);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(((a * 0xE0 / 0xFF) << 24) | 0x00243246);
        c.drawRoundRect(rect, radius, radius, paint);
        paint.setColor(((a * 0x48 / 0xFF) << 24) | 0x00FFFFFF);
        c.drawLine(l + radius, t + dp(0.5f), r - radius, t + dp(0.5f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A rounded bar track with a glossy fill to fraction {@code p}. */
    private void bar(Canvas c, float l, float t, float r, float b, float p, int colour) {
        float rad = (b - t) / 2f;
        rect.set(l, t, r, b);
        paint.setColor(0xFF24364A);
        c.drawRoundRect(rect, rad, rad, paint);
        p = Math.max(0f, Math.min(1f, p));
        if (p <= 0.001f) {
            return;
        }
        float fr = Math.max(l + (b - t), l + (r - l) * p);
        rect.set(l, t, fr, b);
        paint.setColor(colour);
        c.drawRoundRect(rect, rad, rad, paint);
        rect.set(l + rad * 0.6f, t + (b - t) * 0.16f, fr - rad * 0.6f, t + (b - t) * 0.46f);
        if (rect.right > rect.left) {
            paint.setColor(0x44FFFFFF);
            c.drawRoundRect(rect, rad * 0.3f, rad * 0.3f, paint);
        }
    }

    /**
     * 3.26: the header and expedition lines are rebuilt four times a second rather than every
     * frame. They were five String.formats and a dozen concatenations a frame - steady garbage on
     * the tablet - for figures that a rower reads at most once a second.
     */
    private void refreshHudText(float speed) {
        if (hudTextAt >= 0 && sessionSeconds - hudTextAt < 0.25 && sessionSeconds >= hudTextAt) {
            return;
        }
        hudTextAt = sessionSeconds;
        int idx = segIndex(along);
        hudReach = reachName(prefixFor(idx), idx).toUpperCase(java.util.Locale.US);
        hudStats = String.format(java.util.Locale.US, "%.1f km", along / 1000.0);
        if (dir < 0) {
            expTitle = "CRUISING HOME";
            expLine = String.format(java.util.Locale.US, "%.1f km to go", Math.max(0, along - cruiseHome) / 1000.0);
        } else {
            float togo = (float) Math.max(0, expTarget - frontier);
            expTitle = "TO " + expName;
            expLine = togo > 0 ? String.format(java.util.Locale.US, "%.1f km to go", togo / 1000f) : "ARRIVED";
        }
        albumLabel = "ALBUM " + album.size();
    }

    private void drawHud(Canvas c, float w, float h, float speed, double forkDist, char choice) {
        refreshHudText(speed);
        // One plate: where you are, where you are going, and how much of the way is done.
        float right = plateRight(w);
        panel(c, dp(8f), dp(8f), right, dp(PLATE_B), dp(10f), 0xE60A121C);
        label(c, hudStats, right - dp(14f), dp(40f), 20f, DIM, Paint.Align.RIGHT);
        float room = right - dp(48f) - dimPaint.measureText(hudStats);
        bold(c, hudReach, dp(22f), dp(40f), fit(hudReach, 25f, room), TEXT, Paint.Align.LEFT);
        drawExpedition(c, right);

        // The album button: a small postcard stack with a count.
        panel(c, albumBtnL, albumBtnT, albumBtnR, albumBtnB, dp(8f), 0xE60A121C);
        c.save();
        c.translate(dp(3f), dp(4f));
        paint.setColor(0xFFF4EBD8);
        c.save();
        c.rotate(-8f, albumBtnL + dp(20f), albumBtnT + dp(18f));
        c.drawRect(albumBtnL + dp(8f), albumBtnT + dp(8f), albumBtnL + dp(32f), albumBtnT + dp(26f), paint);
        c.restore();
        paint.setColor(0xFFE8E0CC);
        c.drawRect(albumBtnL + dp(12f), albumBtnT + dp(11f), albumBtnL + dp(36f), albumBtnT + dp(29f), paint);
        paint.setColor(0xFF5AA7D6);
        c.drawRect(albumBtnL + dp(14f), albumBtnT + dp(13f), albumBtnL + dp(34f), albumBtnT + dp(22f), paint);
        c.restore();
        bold(c, albumLabel, albumBtnL + dp(52f), albumBtnT + dp(31f), SMALL, TEXT, Paint.Align.LEFT);

        if (!started) {
            backing(c, "ROW TO SET OFF", w / 2f, h * 0.80f, 30f);
            bold(c, "ROW TO SET OFF", w / 2f, h * 0.80f, 30f, ACCENT, Paint.Align.CENTER);
        }
        // (Held at a weir there is one thing to do. The choice comes back the moment the boat is over, and there is time for it.)
        if (forkDist < 450f && !weirPanelUp()) {
            int nextIndex = (route.length() + 1) * SEGS_PER_FORK;
            // The names and NEW flags only change with the route or the explored set; they were
            // eight strings a frame for the whole last 450 m before every fork.
            if (txForkNames.stale(((long) exploredVersion << 32) | (nextIndex & 0xFFFFFFFFL)) || forkRoute != route) {
                txForkNames.key = ((long) exploredVersion << 32) | (nextIndex & 0xFFFFFFFFL);
                forkRoute = route;
                String leftName = reachName(route + "L", nextIndex);
                String rightName = reachName(route + "R", nextIndex);
                boolean leftNew = !explored.contains(route + "L:" + nextIndex);
                boolean rightNew = !explored.contains(route + "R:" + nextIndex);
                forkLt = "◀  " + leftName.toUpperCase(java.util.Locale.US) + (leftNew ? "  ·  NEW" : "");
                forkRt = rightName.toUpperCase(java.util.Locale.US) + (rightNew ? "  ·  NEW" : "") + "  ▶";
            }
            // Top centre, or under the rapids' panel when that is there. The two names sit side by
            // side on the sides they lead to, the one you are heading for lit.
            long fd = Math.max(0, Math.round(forkDist));
            if (txForkHead.stale(fd * 2 + (hasSteering() ? 1 : 0))) {
                txForkHead.s = "FORK IN " + fd + " m  ·  TAP A SIDE" + (hasSteering() ? " OR LEAN" : "");
            }
            float top = rapidsPanelUp() ? dp(PLATE_B + 8f) : dp(8f);
            float gap = dp(8f);
            float most = Math.min(w / 2f - plateRight(w), (mapBtnR > 0 ? mapBtnL : w) - w / 2f) - dp(30f);
            float size = Math.min(fit(forkLt, 22f, most - dp(44f)), fit(forkRt, 22f, most - dp(44f)));
            float chip = Math.max(dp(230f), Math.max(wide(forkLt, size), wide(forkRt, size)) + dp(36f));
            panel(c, w / 2f - chip - gap * 2f, top, w / 2f + chip + gap * 2f, top + dp(PLATE_B - 8f), dp(10f), 0xE60A121C);
            bold(c, txForkHead.s, w / 2f, top + dp(32f), 21f, WARN, Paint.Align.CENTER);
            for (int k = 0; k < 2; k++) {
                boolean mine = choice == (k == 0 ? 'L' : 'R');
                float l = k == 0 ? w / 2f - gap / 2f - chip : w / 2f + gap / 2f;
                panel(c, l, top + dp(46f), l + chip, top + dp(PLATE_B - 18f), dp(8f), mine ? 0xFF1F6F66 : 0xFF16202C);
                bold(c, k == 0 ? forkLt : forkRt, l + chip / 2f, top + dp(76f), size, mine ? 0xFFFFFFFF : DIM, Paint.Align.CENTER);
            }
        }
        if (sessionSeconds < bannerUntil) {
            // Clear of the fork card even where that hangs under the rapids' panel.
            float size = fit(banner, 23f, w - dp(700f));
            backing(c, banner, w / 2f, h * 0.325f, size);
            bold(c, banner, w / 2f, h * 0.325f, size, 0xFFF5C518, Paint.Align.CENTER);
        }
        if (sessionSeconds < toastUntil) {
            backing(c, toast, w / 2f, h * 0.40f, 19f);
            bold(c, toast, w / 2f, h * 0.40f, 19f, toastColour, Paint.Align.CENTER);
        }
    }

    /** How wide a bold line comes out at a size. */
    private float wide(String text, float size) {
        textPaint.setTextSize(dp(textDp(size)));
        return textPaint.measureText(text);
    }

    /** The size to set a bold line at so that it fits a width; names are of any length. Never under SMALL. */
    private float fit(String text, float size, float room) {
        float got = wide(text, size);
        return got <= room ? size : Math.max(SMALL, size * room / got);
    }

    /** Behind a line of text with no panel of its own: the 3D picture is too busy to read it on. */
    private void backing(Canvas c, String text, float x, float y, float size) {
        if (!page.covers() || text.isEmpty()) {
            return;
        }
        bold(c, "", 0f, 0f, size, TEXT, Paint.Align.CENTER);
        float half = textPaint.measureText(text) / 2f + dp(16f);
        float up = textPaint.getTextSize();
        panel(c, x - half, y - up * 0.98f - dp(5f), x + half, y + up * 0.30f + dp(5f), dp(10f), 0xD90A121C);
    }

    /**
     * The expedition, on the plate under the reach's name: where you are going, how far is left, and a bar that fills
     * across sessions. Scored on the frontier, so a cruise home never costs you any of it. On the cruise it turns into
     * the run home, with the way back upstream one tap away below it.
     */
    private void drawExpedition(Canvas c, float right) {
        float bl = dp(22f);
        float br = right - dp(14f);
        label(c, expLine, br, dp(70f), SMALL, expProgress() >= 1f && dir > 0 ? ACCENT : TEXT, Paint.Align.RIGHT);
        float room = br - bl - dp(16f) - dimPaint.measureText(expLine);
        bold(c, expTitle, bl, dp(70f), fit(expTitle, 19f, room), 0xFFF5C518, Paint.Align.LEFT);
        float by = dp(81f);
        float bb = dp(95f);
        if (dir < 0) {
            float p = cruiseFrom > cruiseHome
                    ? (float) ((cruiseFrom - along) / (cruiseFrom - cruiseHome)) : 1f;
            bar(c, bl, by, br, bb, Math.max(0f, Math.min(1f, p)), 0xFFF5C518);
            panel(c, turnBtnL, turnBtnT, turnBtnR, turnBtnB, dp(8f), 0xFF1B3A46);
            bold(c, "TURN UPSTREAM", (turnBtnL + turnBtnR) / 2f, turnBtnT + dp(31f), 20f, ACCENT, Paint.Align.CENTER);
            return;
        }
        float p = expProgress();
        bar(c, bl, by, br, bb, p, p >= 1f ? ACCENT : 0xFF5AA7D6);
        // The boat's own mark, which can sit behind the frontier after a cruise.
        double span = expTarget - expStart;
        if (span > 0) {
            float q = (float) Math.max(0, Math.min(1, (along - expStart) / span));
            paint.setColor(0xFFE6EDF7);
            c.drawRect(bl + (br - bl) * q - dp(2f), by - dp(3f), bl + (br - bl) * q + dp(2f), bb + dp(3f), paint);
        }
    }

    /** The two panels share the slot top centre. A weir is the nearer problem, so it goes first. */
    private boolean weirPanelUp() {
        if (weirSeg == null || dir < 0 || weirsDone.contains(weirKey)) {
            return false;
        }
        double ahead = weirBase - along;
        return weirBlocking || weirLift > 0 || (ahead > 0 && ahead < 140);
    }

    private boolean rapidsPanelUp() {
        if (rapSeg == null || (weirSeg != null && !weirsDone.contains(weirKey) && weirBase - along < 140)) {
            return false;
        }
        double ahead = rapBase - along;
        return inRapids || (ahead > 0 && ahead < 120);
    }

    /**
     * A row of the weir's or the rapids' panel: a word or a figure on the left, then room for a bar. The figure has a
     * place of its own: riding on the marker it ran into the title above.
     */
    private void rowLabel(Canvas c, String text, float left, float mid, float size, int colour) {
        bold(c, text, left, mid + dp(textDp(size)) * 0.36f, size, colour, Paint.Align.LEFT);
    }

    /**
     * The weir panel: the rate you have to hold, the rate you are holding, and the charge. It only
     * appears when there is a sill to get over, and the charge visibly bleeds back the moment the
     * rate drops - the whole point is that it has to be one burst.
     */
    private void drawWeirPanel(Canvas c, float w, float h) {
        if (!weirPanelUp()) {
            return;
        }
        double ahead = weirBase - along;
        float pw = dp(620f);
        float left = w / 2f - pw / 2f;
        float top = dp(8f);
        panel(c, left, top, left + pw, dp(PLATE_B), dp(10f), 0xE60A121C);
        long wk = weirBlocking ? -1 : weirLift > 0 ? -2 : Math.round(ahead);
        if (txWeirTitle.stale(wk)) {
            txWeirTitle.s = weirBlocking ? "HELD AT THE WEIR"
                    : weirLift > 0 ? "OVER!" : "WEIR IN " + Math.round(ahead) + " m";
        }
        float sl = left + dp(16f);
        float sr = left + pw - dp(16f);
        bold(c, txWeirTitle.s, sl, top + dp(30f), 22f, weirBlocking ? BAD : WARN, Paint.Align.LEFT);
        if (txWeirBurst.stale(weirTargetRate)) {
            txWeirBurst.s = "BURST ABOVE " + weirTargetRate;
        }
        bold(c, txWeirBurst.s, sr, top + dp(30f), 22f, TEXT, Paint.Align.RIGHT);
        // The rate scale, with everything above the target shaded as the water you want.
        float bl = sl + dp(74f);
        float br = sr - dp(70f);
        float sy = top + dp(43f);
        float lo = 14f;
        float hi = Math.max(40f, weirTargetRate + 8f);
        bar(c, bl, sy, br, sy + dp(16f), 0f, 0);
        paint.setColor(0x99F0B132);
        rect.set(bl + (br - bl) * (weirTargetRate - lo) / (hi - lo), sy, br, sy + dp(16f));
        c.drawRoundRect(rect, dp(8f), dp(8f), paint);
        float rn = Math.max(lo, Math.min(hi, rateNow));
        float nx = bl + (br - bl) * (rn - lo) / (hi - lo);
        boolean hard = rateNow >= weirTargetRate;
        paint.setColor(hard ? ACCENT : BAD);
        c.drawRect(nx - dp(3f), sy - dp(4f), nx + dp(3f), sy + dp(20f), paint);
        if (txWeirRate.stale(Math.round(rateNow * 10f))) {
            txWeirRate.s = String.format(java.util.Locale.US, "%.1f", rateNow);
        }
        rowLabel(c, txWeirRate.s, sl, sy + dp(8f), 21f, hard ? ACCENT : BAD);
        label(c, "spm", sr, sy + dp(15f), SMALL, DIM, Paint.Align.RIGHT);
        // The charge: seconds of burst banked, out of WEIR_SECONDS.
        float cy = top + dp(72f);
        rowLabel(c, "LIFT", sl, cy + dp(8f), 19f, TEXT);
        bar(c, bl, cy, br, cy + dp(16f), weirCharge, weirCharge > 0.66f ? ACCENT : weirCharge > 0.25f ? WARN : BAD);
        if (weirCharge > 0.02f && weirCharge < 1f) {
            // A pip that rides the bar's end, so a charge that is bleeding back is obvious.
            paint.setColor(0xFFE6EDF7);
            c.drawCircle(bl + (br - bl) * weirCharge, cy + dp(8f), dp(5f) + (hard ? dp(2f) : 0f), paint);
        }
        if (txWeirSecs.stale(Math.round((1f - weirCharge) * WEIR_SECONDS * 10f))) {
            txWeirSecs.s = String.format(java.util.Locale.US, "%.1f s", (1f - weirCharge) * WEIR_SECONDS);
        }
        label(c, txWeirSecs.s, sr, cy + dp(15f), SMALL, TEXT, Paint.Align.RIGHT);
    }

    /**
     * At a destination: the choice between the cruise home and pressing on. Rowing straight past it
     * counts as pressing on, so there is no way to be stuck here.
     */
    private void drawArrivalPanel(Canvas c, float w, float h) {
        if (!expArrived) {
            return;
        }
        float pop = Math.min(1f, (float) (sessionSeconds - arrivedAt) / 0.35f);
        float pw = dp(ARR_W);
        float ph = dp(ARR_H);
        float left = w / 2f - pw / 2f;
        float top = arrivalTop(h);
        panel(c, left, top, left + pw, top + ph, dp(14f), (((int) (0xE8 * pop)) << 24) | 0x000A121C);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xFFF5C518);
        c.drawRoundRect(rect, dp(14f), dp(14f), paint);
        paint.setStyle(Paint.Style.FILL);
        if (txArrTitle.stale(System.identityHashCode(arrivedName))) {
            txArrTitle.s = "YOU REACHED " + arrivedName;
        }
        bold(c, txArrTitle.s, w / 2f, top + dp(42f), 26f, 0xFFF5C518, Paint.Align.CENTER);
        label(c, "Ride home with the current, or press on?", w / 2f, top + dp(76f), 19f, TEXT, Paint.Align.CENTER);
        float by = top + dp(94f);
        panel(c, cruiseBtnL, cruiseBtnT, cruiseBtnR, cruiseBtnB, dp(10f), 0xFF12313B);
        bold(c, "CRUISE HOME", (cruiseBtnL + cruiseBtnR) / 2f, by + dp(37f), 23f, ACCENT, Paint.Align.CENTER);
        if (txArrCruise.stale(Math.round(Math.max(0, along - cruiseHome) / 100.0))) {
            txArrCruise.s = String.format(java.util.Locale.US, "%.1f km downstream", Math.max(0, along - cruiseHome) / 1000.0);
        }
        label(c, txArrCruise.s, (cruiseBtnL + cruiseBtnR) / 2f, by + dp(67f), SMALL, TEXT, Paint.Align.CENTER);
        panel(c, pressBtnL, pressBtnT, pressBtnR, pressBtnB, dp(10f), 0xFF2A2413);
        bold(c, "PRESS ON", (pressBtnL + pressBtnR) / 2f, by + dp(37f), 23f, 0xFFF5C518, Paint.Align.CENTER);
        if (txArrNext.stale(Math.round((expTarget - expStart) / 100.0) * 31 + System.identityHashCode(expName))) {
            txArrNext.s = expName + String.format(java.util.Locale.US, ", %.1f km", (expTarget - expStart) / 1000.0);
        }
        label(c, txArrNext.s, (pressBtnL + pressBtnR) / 2f, by + dp(67f), SMALL, TEXT, Paint.Align.CENTER);
    }

    /**
     * Shown from 120 m before rapids to their end: the rate band, where your rate sits in it, how
     * well the line is held, and the rocks cleared.
     */
    private void drawRapidsPanel(Canvas c, float w) {
        if (!rapidsPanelUp()) {
            return;
        }
        double ahead = rapBase - along;
        float pw = dp(620f);
        float left = w / 2f - pw / 2f;
        float top = dp(8f);
        panel(c, left, top, left + pw, dp(PLATE_B), dp(10f), 0xE60A121C);
        long rk = inRapids ? -1 - Math.min(ROCKS, runCleared + runHits + 1) : Math.round(ahead);
        if (txRapTitle.stale(rk)) {
            txRapTitle.s = inRapids
                    ? "RAPIDS  ·  ROCK " + Math.min(ROCKS, runCleared + runHits + 1) + " OF " + ROCKS
                    : "RAPIDS IN " + Math.round(ahead) + " m";
        }
        float sl = left + dp(16f);
        float sr = left + pw - dp(16f);
        bold(c, txRapTitle.s, sl, top + dp(30f), 22f, WARN, Paint.Align.LEFT);
        if (txRapHold.stale(rateLo * 1000L + rateHi)) {
            txRapHold.s = "HOLD " + rateLo + "-" + rateHi;
        }
        bold(c, txRapHold.s, sr, top + dp(30f), 22f, TEXT, Paint.Align.RIGHT);
        // Rate scale 14..36 spm with the band shaded and a needle for your rate now.
        float bl = sl + dp(74f);
        float br = sr - dp(132f);
        float sy = top + dp(43f);
        float lo = 14f;
        float hi = 36f;
        bar(c, bl, sy, br, sy + dp(16f), 0f, 0);
        paint.setColor(0x9935D0BA);
        rect.set(bl + (br - bl) * (rateLo - lo) / (hi - lo), sy, bl + (br - bl) * (rateHi - lo) / (hi - lo), sy + dp(16f));
        c.drawRoundRect(rect, dp(8f), dp(8f), paint);
        float rn = Math.max(lo, Math.min(hi, rateNow));
        float nx = bl + (br - bl) * (rn - lo) / (hi - lo);
        boolean inBand = rateNow >= rateLo && rateNow <= rateHi;
        paint.setColor(inBand ? TEXT : BAD);
        c.drawRect(nx - dp(3f), sy - dp(4f), nx + dp(3f), sy + dp(20f), paint);
        if (txRapRate.stale(Math.round(rateNow * 10f))) {
            txRapRate.s = String.format(java.util.Locale.US, "%.1f", rateNow);
        }
        rowLabel(c, txRapRate.s, sl, sy + dp(8f), 21f, inBand ? ACCENT : BAD);
        label(c, "spm", br + dp(14f), sy + dp(15f), SMALL, DIM, Paint.Align.LEFT);
        // The line: how firmly the boat holds the safe water, and the rocks so far, a hit one red.
        float ly = top + dp(72f);
        rowLabel(c, "LINE", sl, ly + dp(8f), 19f, TEXT);
        bar(c, bl, ly, br, ly + dp(16f), rhythm, rhythm > 0.5f ? ACCENT : rhythm > 0.3f ? WARN : BAD);
        for (int k = 0; k < ROCKS; k++) {
            int done = runCleared + runHits;
            paint.setColor(!inRapids || k >= done ? 0xFF46566A : (runHitMask & (1 << k)) != 0 ? BAD : ACCENT);
            c.drawCircle(br + dp(21f) + k * dp(21f), ly + dp(8f), dp(8f), paint);
        }
    }

    /** A newly found postcard sails in, pauses, and drops into the album button. */
    private void drawFlyIn(Canvas c, float w, float h) {
        if (flyIn == null) {
            return;
        }
        float t = (float) (sessionSeconds - flyInAt);
        if (t > 4.4f || albumOpen) {
            return;
        }
        float cw = dp(480f);
        float ch = dp(320f);
        float x;
        float y;
        float sc;
        float rot;
        // To the right of the bow: the river ahead stays open.
        float restX = w * 0.79f;
        float restY = h * 0.60f;
        if (t < 0.5f) {
            float p = t / 0.5f;
            p = 1 - (1 - p) * (1 - p);
            x = w + cw - (w + cw - restX) * p;
            y = restY;
            sc = 1f;
            rot = 12f * (1 - p) - 3f;
        } else if (t < 3.5f) {
            x = restX;
            y = restY;
            sc = 1f;
            rot = -3f + (float) Math.sin(t * 2) * 1f;
        } else {
            float p = (t - 3.5f) / 0.9f;
            p = p * p;
            x = restX + ((albumBtnL + albumBtnR) / 2f - restX) * p;
            y = restY + ((albumBtnT + albumBtnB) / 2f - restY) * p;
            sc = 1f - 0.9f * p;
            rot = -3f - 20f * p;
        }
        c.save();
        c.translate(x, y);
        c.rotate(rot);
        c.scale(sc, sc);
        drawPostcard(c, 0f, 0f, cw, ch, flyIn);
        c.restore();
    }

    /** The album overlay: which of the eight kinds you have, then the cards, newest first. */
    private void drawAlbum(Canvas c, float w, float h) {
        paint.setColor(0xEE05080C);
        c.drawRect(0, 0, w, h, paint);
        int kinds = 0;
        for (boolean k : kindsFound) {
            if (k) {
                kinds++;
            }
        }
        bold(c, "POSTCARD ALBUM", dp(24f), dp(40f), 24f, 0xFFF5C518, Paint.Align.LEFT);
        label(c, album.size() + " cards  ·  " + kinds + " of " + LANDMARKS.length + " landmarks",
                dp(48f) + textPaint.measureText("POSTCARD ALBUM"), dp(40f), 20f, TEXT, Paint.Align.LEFT);
        // The eight kinds, lit when collected.
        float slot = (w - dp(48f)) / LANDMARKS.length;
        for (int i = 0; i < LANDMARKS.length; i++) {
            float cx = dp(24f) + slot * (i + 0.5f);
            rect.set(cx - slot * 0.46f, dp(56f), cx + slot * 0.46f, dp(92f));
            paint.setColor(kindsFound[i] ? 0xFF3A2F12 : 0xFF141C26);
            c.drawRoundRect(rect, dp(6f), dp(6f), paint);
            label(c, kindsFound[i] ? LANDMARKS[i] : "?  " + LANDMARKS[i].charAt(0) + "...", cx, dp(82f), SMALL,
                    kindsFound[i] ? 0xFFF5C518 : DIM, Paint.Align.CENTER);
        }
        int pages = Math.max(1, (album.size() + CARDS_PER_PAGE - 1) / CARDS_PER_PAGE);
        if (album.isEmpty()) {
            bold(c, "No postcards yet - row past a landmark to find your first.", w / 2f, h * 0.5f, 22f, TEXT, Paint.Align.CENTER);
        } else {
            float gridTop = dp(100f);
            float gridBottom = h - dp(70f);
            int cols = 4;
            int rows = 2;
            float cellW = (w - dp(48f)) / cols;
            float cellH = (gridBottom - gridTop) / rows;
            float cw = Math.min(cellW * 0.9f, cellH * 0.9f * 1.5f);
            float ch = cw / 1.5f;
            for (int i = 0; i < CARDS_PER_PAGE; i++) {
                int n = album.size() - 1 - (albumPage * CARDS_PER_PAGE + i);
                if (n < 0) {
                    break;
                }
                float cx = dp(24f) + cellW * (i % cols + 0.5f);
                float cy = gridTop + cellH * (i / cols + 0.5f);
                c.save();
                c.translate(cx, cy);
                c.rotate(((n * 37) % 7) - 3f);
                drawPostcard(c, 0f, 0f, cw, ch, album.get(n));
                c.restore();
            }
        }
        float ny = h - dp(28f);
        label(c, pages > 1 ? "◀  PREV" : "", dp(40f), ny, 20f, TEXT, Paint.Align.LEFT);
        label(c, "page " + (albumPage + 1) + " of " + pages + "  ·  tap to close", w / 2f, ny, SMALL, DIM, Paint.Align.CENTER);
        label(c, pages > 1 ? "NEXT  ▶" : "", w - dp(40f), ny, 20f, TEXT, Paint.Align.RIGHT);
    }

    /** One postcard centred on (cx, cy): a painted view in the light it was found in, and a caption. */
    private void drawPostcard(Canvas c, float cx, float cy, float cw, float ch, Postcard p) {
        float l = cx - cw / 2f;
        float t = cy - ch / 2f;
        paint.setColor(0x66000000);
        c.drawRect(l + dp(4f), t + dp(5f), l + cw + dp(4f), t + ch + dp(5f), paint);
        paint.setColor(0xFFF4EBD8);
        c.drawRect(l, t, l + cw, t + ch, paint);
        float pad = cw * 0.045f;
        float pl = l + pad;
        float pt = t + pad;
        float pr = l + cw - pad;
        float pb = t + ch * 0.70f;
        int top = KF_TOP[p.phase];
        int bot = KF_BOT[p.phase];
        float horizon = pt + (pb - pt) * 0.5f;
        for (int b = 0; b < 4; b++) {
            paint.setColor(blend(top, bot, b / 3f));
            c.drawRect(pl, pt + (horizon - pt) * b / 4f, pr, pt + (horizon - pt) * (b + 1) / 4f + 1, paint);
        }
        float saved = litLevel;
        litLevel = Math.max(0.35f, KF_LIGHT[p.phase]);
        paint.setColor(lit(0xFF4E6B5C));
        c.drawRect(pl, horizon - (pb - pt) * 0.06f, pr, horizon, paint);
        paint.setColor(lit(0xFF4F8A3C));
        c.drawRect(pl, horizon, pr, pb, paint);
        paint.setColor(lit(0xFF2F6E93));
        path.reset();
        float mid = (pl + pr) / 2f;
        path.moveTo(mid - (pr - pl) * 0.08f, horizon);
        path.lineTo(mid + (pr - pl) * 0.08f, horizon);
        path.lineTo(mid + (pr - pl) * 0.45f, pb);
        path.lineTo(mid - (pr - pl) * 0.45f, pb);
        path.close();
        c.drawPath(path, paint);
        c.save();
        c.clipRect(pl, pt, pr, pb);
        float u = (pb - pt) / 14f;
        float sy = horizon + (pb - horizon) * 0.55f;
        switch (p.type) {
            case 0:
                drawHeron(c, mid + (pr - pl) * 0.18f, sy, u * 1.6f, 0f, false, 0f);
                break;
            case 5:
                for (int o = 0; o < 3; o++) {
                    drawOtter(c, mid - u * 2f + o * u * 2.2f, sy + u * 0.8f, u * 1.4f, o == 1 ? 0.2f : 0.1f + o * 0.2f, o == 1, 1f);
                }
                break;
            default:
                drawLandmarkShape(c, p.type, mid + (pr - pl) * 0.25f, mid, sy, u, -1f, (pr - pl) * 0.3f);
                break;
        }
        c.restore();
        litLevel = saved;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0xFFBFB29A);
        c.drawRect(pl, pt, pr, pb, paint);
        paint.setStyle(Paint.Style.FILL);
        // A stamp in the corner.
        paint.setColor(0xFFD8453C);
        c.drawRect(pr - cw * 0.12f, pt + dp(4f), pr - dp(4f), pt + cw * 0.12f, paint);
        float text = ch / dp(240f);
        bold(c, LANDMARKS[p.type], pl, pb + ch * 0.11f, 17f * text, 0xFF3A2A1A, Paint.Align.LEFT);
        label(c, p.reach + "  ·  " + KF_NAME[p.phase].toLowerCase(java.util.Locale.US), pl, pb + ch * 0.195f, 14f * text,
                0xFF5A4A3A, Paint.Align.LEFT);
        label(c, p.caption, pl, pb + ch * 0.275f, 14f * text, 0xFF6A5A4A, Paint.Align.LEFT);
    }

    /* ---------- the GPU batch: one drawBitmapMesh for thousands of small shapes ---------- */

    /*
     * Measured on the tablet (Android 9, Skia-GL): River Explorer ran at 28 fps with a 3 ms render().
     * The UI thread was not the problem; the render thread was. Every anti-aliased concave path -
     * the three hill ranges, the banks and their reflections, the stroked bank edges, the conifers -
     * is rasterised on the CPU into a mask and uploaded every frame, and ~1700 small draws a frame
     * each cost a display-list op. So the ground, the hills and every small line, dot and streak are
     * now triangles with per-vertex colour, drawn through drawBitmapMesh over a 1x1 white bitmap
     * (drawVertices is not hardware-accelerated before Android 10; drawBitmapMesh with colours is,
     * since API 18, and HWUI turns it into one Skia drawVertices).
     *
     * The batch is a mesh one cell wide: each "row" is a pair of vertices, and consecutive rows make
     * a quad. Separate shapes are joined by rows collapsed to a point, so the quads between them
     * have exactly zero area. Anti-aliasing is faked with a 1 px fringe of rows at alpha 0, which is
     * what Skia's own analytic AA does. Draw order is append order; flush before anything that is
     * not in the batch must sit on top of it, and before any canvas transform changes.
     */
    private static final int BATCH_ROWS = 16384; // 2 points a row; Skia's indices are 16-bit
    private final float[] bv = new float[BATCH_ROWS * 4];
    private final int[] bc = new int[BATCH_ROWS * 2];
    private int bRows;
    private final Paint meshPaint = new Paint();
    private static Bitmap whitePx;

    private static Bitmap white() {
        if (whitePx == null) {
            whitePx = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            whitePx.eraseColor(0xFFFFFFFF);
        }
        return whitePx;
    }

    private void bRow(float x0, float y0, int c0, float x1, float y1, int c1) {
        int i = bRows * 4;
        bv[i] = x0;
        bv[i + 1] = y0;
        bv[i + 2] = x1;
        bv[i + 3] = y1;
        int k = bRows * 2;
        bc[k] = c0;
        bc[k + 1] = c1;
        bRows++;
    }

    /** A row collapsed to one point: the seam between two shapes. */
    private void bPoint(float x, float y) {
        bRow(x, y, 0, x, y, 0);
    }

    private void bReserve(Canvas c, int rows) {
        if (bRows + rows > BATCH_ROWS) {
            bFlush(c);
        }
    }

    private void bFlush(Canvas c) {
        if (bRows >= 2) {
            c.drawBitmapMesh(white(), 1, bRows - 1, bv, 0, bc, 0, meshPaint);
        }
        bRows = 0;
    }

    private static int scaleAlpha(int argb, float k) {
        int a = (int) ((argb >>> 24) * Math.max(0f, Math.min(1f, k)) + 0.5f);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    /** An anti-aliased line with butt ends, like drawLine with a BUTT cap. */
    private void bLine(Canvas c, float x0, float y0, float x1, float y1, float width, int argb) {
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4f || (argb >>> 24) == 0) {
            return;
        }
        float nx = -dy / len;
        float ny = dx / len;
        float hw = Math.max(0f, width) * 0.5f;
        int clear = argb & 0x00FFFFFF;
        if (hw <= 0.75f) {
            // Thin: a tent across the line carrying the same coverage as a line this wide.
            float o = hw + 0.5f;
            int core = scaleAlpha(argb, 2f * hw / o);
            bReserve(c, 5);
            float ax = x0 - nx * o;
            float ay = y0 - ny * o;
            bPoint(ax, ay);
            bRow(ax, ay, clear, x1 - nx * o, y1 - ny * o, clear);
            bRow(x0, y0, core, x1, y1, core);
            float bx = x0 + nx * o;
            float by = y0 + ny * o;
            bRow(bx, by, clear, x1 + nx * o, y1 + ny * o, clear);
            bPoint(bx, by);
            return;
        }
        float o0 = hw + 0.5f;
        float o1 = hw - 0.5f;
        bReserve(c, 6);
        float ax = x0 - nx * o0;
        float ay = y0 - ny * o0;
        bPoint(ax, ay);
        bRow(ax, ay, clear, x1 - nx * o0, y1 - ny * o0, clear);
        bRow(x0 - nx * o1, y0 - ny * o1, argb, x1 - nx * o1, y1 - ny * o1, argb);
        bRow(x0 + nx * o1, y0 + ny * o1, argb, x1 + nx * o1, y1 + ny * o1, argb);
        float bx = x0 + nx * o0;
        float by = y0 + ny * o0;
        bRow(bx, by, clear, x1 + nx * o0, y1 + ny * o0, clear);
        bPoint(bx, by);
    }

    /**
     * An anti-aliased line with round ends (drawLine with a ROUND cap), or a dot when the two ends
     * meet. Built as rows across the capsule's long axis: the caps are approximated by the rows'
     * ends stepping in, which at the sizes drawn here (a few px) is indistinguishable from a circle.
     */
    private void bCapsule(Canvas c, float x0, float y0, float x1, float y1, float width, int argb) {
        if ((argb >>> 24) == 0) {
            return;
        }
        float r = Math.max(0.05f, width * 0.5f);
        float dx = x1 - x0;
        float dy = y1 - y0;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float ux;
        float uy;
        if (len < 1e-4f) {
            ux = 1f;
            uy = 0f;
        } else {
            ux = dx / len;
            uy = dy / len;
        }
        float nx = -uy;
        float ny = ux;
        int clear = argb & 0x00FFFFFF;
        if (r < 1.25f) {
            // Small: a tent across, ends pushed out by the radius.
            float o = r + 0.5f;
            int core = scaleAlpha(argb, Math.min(1f, (2f * r / o) * (len + 2f * r) / (len + 2f * o)));
            float ex = ux * o;
            float ey = uy * o;
            bReserve(c, 5);
            float ax = x0 - nx * o;
            float ay = y0 - ny * o;
            bPoint(ax, ay);
            bRow(ax, ay, clear, x1 - nx * o, y1 - ny * o, clear);
            bRow(x0 - ex, y0 - ey, core, x1 + ex, y1 + ey, core);
            float bx = x0 + nx * o;
            float by = y0 + ny * o;
            bRow(bx, by, clear, x1 + nx * o, y1 + ny * o, clear);
            bPoint(bx, by);
            return;
        }
        float rIn = r - 0.5f;
        float rOut = r + 0.5f;
        float eIn = (float) Math.sqrt(Math.max(0f, r * r - rIn * rIn));
        float eHalf = 0.866f * r;
        bReserve(c, 9);
        float ax = x0 - nx * rOut;
        float ay = y0 - ny * rOut;
        bPoint(ax, ay);
        bRow(ax, ay, clear, x1 - nx * rOut, y1 - ny * rOut, clear);
        bRow(x0 - nx * rIn - ux * eIn, y0 - ny * rIn - uy * eIn, argb,
                x1 - nx * rIn + ux * eIn, y1 - ny * rIn + uy * eIn, argb);
        bRow(x0 - nx * r * 0.5f - ux * eHalf, y0 - ny * r * 0.5f - uy * eHalf, argb,
                x1 - nx * r * 0.5f + ux * eHalf, y1 - ny * r * 0.5f + uy * eHalf, argb);
        bRow(x0 - ux * r, y0 - uy * r, argb, x1 + ux * r, y1 + uy * r, argb);
        bRow(x0 + nx * r * 0.5f - ux * eHalf, y0 + ny * r * 0.5f - uy * eHalf, argb,
                x1 + nx * r * 0.5f + ux * eHalf, y1 + ny * r * 0.5f + uy * eHalf, argb);
        bRow(x0 + nx * rIn - ux * eIn, y0 + ny * rIn - uy * eIn, argb,
                x1 + nx * rIn + ux * eIn, y1 + ny * rIn + uy * eIn, argb);
        float bx = x0 + nx * rOut;
        float by = y0 + ny * rOut;
        bRow(bx, by, clear, x1 + nx * rOut, y1 + ny * rOut, clear);
        bPoint(bx, by);
    }

    /** An anti-aliased dot, like drawCircle at these small radii. */
    private void bDot(Canvas c, float x, float y, float r, int argb) {
        if (r <= 2.5f) {
            bCapsule(c, x, y, x, y, r * 2f, argb);
            return;
        }
        // Bigger: horizontal chords, each with a 1 px fringe at both ends, so the sides are soft.
        if ((argb >>> 24) == 0) {
            return;
        }
        int k = Math.max(8, Math.min(28, (int) (r * 0.8f)));
        int clear = argb & 0x00FFFFFF;
        for (int pass = 0; pass < 3; pass++) {
            bReserve(c, k + 3);
            for (int i = 0; i <= k; i++) {
                double th = -Math.PI / 2 + Math.PI * i / k;
                float sn = (float) Math.sin(th);
                float cs = (float) Math.cos(th);
                float yy = y + sn * (i == 0 || i == k ? r + 0.5f : r);
                float half = i == 0 || i == k ? 0f : r * cs;
                float g = Math.min(2f, 0.5f / Math.max(0.25f, cs));
                float outer = half + g;
                float inner = Math.max(0f, half - g);
                float xa;
                float xb;
                int ca;
                int cb;
                if (pass == 0) {
                    xa = x - outer;
                    xb = x - inner;
                    ca = clear;
                    cb = argb;
                } else if (pass == 1) {
                    xa = x - inner;
                    xb = x + inner;
                    ca = argb;
                    cb = argb;
                } else {
                    xa = x + inner;
                    xb = x + outer;
                    ca = argb;
                    cb = clear;
                }
                if (i == 0 || i == k) {
                    ca = clear;
                    cb = clear;
                }
                if (i == 0) {
                    bPoint(xa, yy);
                }
                bRow(xa, yy, ca, xb, yy, cb);
                if (i == k) {
                    bPoint(xa, yy);
                }
            }
        }
    }

    /** An axis-aligned oval as a ladder of chords, soft-edged top and bottom: a contact shadow. */
    private void bOval(Canvas c, float l, float t, float r, float b, int argb) {
        float cx = (l + r) * 0.5f;
        float cy = (t + b) * 0.5f;
        float rx = (r - l) * 0.5f;
        float ry = (b - t) * 0.5f;
        if (rx <= 0f || ry <= 0f || (argb >>> 24) == 0) {
            return;
        }
        int clear = argb & 0x00FFFFFF;
        bReserve(c, 11);
        bPoint(cx, t - 0.5f);
        bRow(cx, t - 0.5f, clear, cx, t - 0.5f, clear);
        for (int i = 1; i < 8; i++) {
            float v = -1f + i * 0.25f;
            float hx = rx * (float) Math.sqrt(1f - v * v);
            bRow(cx - hx, cy + v * ry, argb, cx + hx, cy + v * ry, argb);
        }
        bRow(cx, b + 0.5f, clear, cx, b + 0.5f, clear);
        bPoint(cx, b + 0.5f);
    }

    /** A small soft oval of any rotation, as a capsule along its long axis. */
    private void bOvalAA(Canvas c, float cx, float cy, float rx, float ry, float rotDeg, int argb) {
        float rad = (float) Math.toRadians(rotDeg);
        float ca = (float) Math.cos(rad);
        float sa = (float) Math.sin(rad);
        if (rx >= ry) {
            float e = rx - ry;
            bCapsule(c, cx - ca * e, cy - sa * e, cx + ca * e, cy + sa * e, ry * 2f, argb);
        } else {
            float e = ry - rx;
            bCapsule(c, cx + sa * e, cy - ca * e, cx - sa * e, cy + ca * e, rx * 2f, argb);
        }
    }

    /**
     * A stroked arc of the ellipse in {@code (l, t, r, b)}, butt-ended, {@code width} px wide: what
     * drawArc with a STROKE paint draws, minus the round caps (which at a 1-3 px stroke are a pixel).
     */
    private void bArc(Canvas c, float l, float t, float r, float b, float startDeg, float sweepDeg,
                      float width, int argb) {
        if ((argb >>> 24) == 0 || sweepDeg <= 0f) {
            return;
        }
        float cx = (l + r) * 0.5f;
        float cy = (t + b) * 0.5f;
        float rx = (r - l) * 0.5f;
        float ry = (b - t) * 0.5f;
        float arcLen = (float) Math.toRadians(sweepDeg) * Math.max(rx, ry);
        int segs = Math.max(4, Math.min(24, (int) (arcLen / 6f)));
        float hw = width * 0.5f;
        float o0 = hw + 0.5f;
        float o1 = Math.max(0f, hw - 0.5f);
        int core = hw >= 0.5f ? argb : scaleAlpha(argb, 2f * hw / o0);
        int clear = argb & 0x00FFFFFF;
        // Three ladders along the arc: outer fringe, core, inner fringe.
        for (int band = 0; band < 3; band++) {
            float oa = band == 0 ? o0 : band == 1 ? o1 : -o1;
            float ob = band == 0 ? o1 : band == 1 ? -o1 : -o0;
            int ca = band == 0 ? clear : core;
            int cb = band == 2 ? clear : core;
            bReserve(c, segs + 3);
            for (int i = 0; i <= segs; i++) {
                double ang = Math.toRadians(startDeg + sweepDeg * i / segs);
                float co = (float) Math.cos(ang);
                float si = (float) Math.sin(ang);
                float px = cx + rx * co;
                float py = cy + ry * si;
                // The ellipse's outward normal.
                float nx = co * ry;
                float ny = si * rx;
                float nl = (float) Math.sqrt(nx * nx + ny * ny);
                if (nl > 1e-5f) {
                    nx /= nl;
                    ny /= nl;
                }
                float xa = px + nx * oa;
                float ya = py + ny * oa;
                if (i == 0) {
                    bPoint(xa, ya);
                }
                bRow(xa, ya, ca, px + nx * ob, py + ny * ob, cb);
                if (i == segs) {
                    bPoint(xa, ya);
                }
            }
        }
    }

    /*
     * Bands: the ground's polygons (water, reflections, banks, their stroked edges) as ribbons in
     * the batch. A band's rows are the ground strips; each row has four columns - outer fringe,
     * edge, edge, outer fringe - and the band goes into the batch as three ribbons of those rows.
     */
    private float[] qy = new float[0];
    private float[] q0 = new float[0];
    private float[] q1 = new float[0];
    private float[] q2 = new float[0];
    private float[] q3 = new float[0];
    private int[] qc = new int[0];
    private float[] ea = new float[0];
    private float[] eb = new float[0];
    private int qn;

    private void ensureBands(int n) {
        if (qy.length >= n) {
            return;
        }
        qy = new float[n];
        q0 = new float[n];
        q1 = new float[n];
        q2 = new float[n];
        q3 = new float[n];
        qc = new int[n];
        ea = new float[n];
        eb = new float[n];
    }

    /** Colour of a vertical gradient (stops {@code cols} at {@code pos}, over y0..y1) at y. */
    private static int gradAt(int[] cols, float[] pos, int n, float y0, float y1, float y) {
        float f = (y - y0) / Math.max(1e-3f, y1 - y0);
        if (f <= pos[0]) {
            return cols[0];
        }
        for (int i = 1; i < n; i++) {
            if (f <= pos[i]) {
                float u = (f - pos[i - 1]) / Math.max(1e-5f, pos[i] - pos[i - 1]);
                return lerpArgb(cols[i - 1], cols[i], u);
            }
        }
        return cols[n - 1];
    }

    private static int lerpArgb(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = (int) ((a >>> 24) * (1 - t) + (b >>> 24) * t + 0.5f);
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t + 0.5f);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t + 0.5f);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t + 0.5f);
        return (aa << 24) | (r << 16) | (g << 8) | bl;
    }

    /**
     * Loads the edges of a band of channel {@code ch} between strips from..to at offsets a and b
     * (the same vertices {@link #bandPath} used), plus the horizon row. Returns the row count.
     */
    private int bandEdges(int ch, int from, int to, float a, float b, float horizon) {
        if (to - from < 2) {
            return 0;
        }
        if (a > b) {
            float s = a;
            a = b;
            b = s;
        }
        int m = 0;
        for (int j = from; j < to; j++) {
            float cx = chCentre(j, ch);
            float hh = chHalf(j, ch);
            qy[m] = stripY[j];
            ea[m] = cx + a * hh;
            eb[m] = cx + b * hh;
            m++;
        }
        if (to == stripCount) {
            qy[m] = horizon + 1f;
            ea[m] = ea[m - 1];
            eb[m] = eb[m - 1];
            m++;
        }
        qn = m;
        return m;
    }

    /** Horizontal width of a 1 px fringe across the edge {@code xs} at row i. */
    private float edgeFringe(float[] xs, int i) {
        int i0 = Math.max(0, i - 1);
        int i1 = Math.min(qn - 1, i + 1);
        float dy = qy[i1] - qy[i0];
        if (Math.abs(dy) < 0.5f) {
            return 1f;
        }
        float s = (xs[i1] - xs[i0]) / dy;
        return Math.min(8f, (float) Math.sqrt(1f + s * s));
    }

    /**
     * Emits the band loaded by {@link #bandEdges} with colours already in {@link #qc}: anti-aliased
     * along both edges when {@code aa}, else hard-edged like the old aliased water fill.
     */
    private void emitBand(Canvas c, boolean aa) {
        int m = qn;
        if (m < 2) {
            return;
        }
        for (int i = 0; i < m; i++) {
            float fa = aa ? edgeFringe(ea, i) : 0f;
            float fb = aa ? edgeFringe(eb, i) : 0f;
            float xa = ea[i];
            float xb = eb[i];
            float half = (fa + fb) * 0.5f;
            if (xb - xa < half) {
                // Thinner than its fringes: one tent of the right coverage.
                float mid = (xa + xb) * 0.5f;
                float wid = Math.max(0f, xb - xa);
                q0[i] = mid - wid * 0.5f - fa * 0.5f;
                q1[i] = mid;
                q2[i] = mid;
                q3[i] = mid + wid * 0.5f + fb * 0.5f;
                if (half > 0f) {
                    qc[i] = scaleAlpha(qc[i], wid / half);
                }
            } else {
                q0[i] = xa - fa * 0.5f;
                q1[i] = xa + fa * 0.5f;
                q2[i] = xb - fb * 0.5f;
                q3[i] = xb + fb * 0.5f;
            }
        }
        emitRibbons(c, m, aa);
    }

    /** The three ribbons of rows q0..q3 at heights qy, coloured qc with clear outer columns. */
    private void emitRibbons(Canvas c, int m, boolean aa) {
        for (int r = aa ? 0 : 1; r < (aa ? 3 : 2); r++) {
            float[] left = r == 0 ? q0 : r == 1 ? q1 : q2;
            float[] right = r == 0 ? q1 : r == 1 ? q2 : q3;
            bReserve(c, m + 2);
            bPoint(left[0], qy[0]);
            for (int i = 0; i < m; i++) {
                int col = qc[i];
                int lc = r == 0 ? col & 0x00FFFFFF : col;
                int rc = r == 2 ? col & 0x00FFFFFF : col;
                bRow(left[i], qy[i], lc, right[i], qy[i], rc);
            }
            bPoint(left[m - 1], qy[m - 1]);
        }
    }

    /** A line stroked along the edge loaded into {@link #ea}, {@code width} px wide across it. */
    private void emitStroke(Canvas c, float width, int argb) {
        int m = qn;
        if (m < 2) {
            return;
        }
        float hw = width * 0.5f;
        float o0 = hw + 0.5f;
        float o1 = Math.max(0f, hw - 0.5f);
        int core = hw >= 0.5f ? argb : scaleAlpha(argb, 2f * hw / o0);
        for (int i = 0; i < m; i++) {
            float g = edgeFringe(ea, i);
            float x = ea[i];
            q0[i] = x - o0 * g;
            q1[i] = x - o1 * g;
            q2[i] = x + o1 * g;
            q3[i] = x + o0 * g;
            qc[i] = core;
        }
        emitRibbons(c, m, true);
    }

    /**
     * Fx.Particles, line for line, except that {@link #draw} puts each drop into the batch. Up to
     * 240 live at once after a rapids hit or an arrival - each one was its own circle op.
     */
    private static final class Spray {
        private static final int MAX = 240;
        private final float[] x = new float[MAX];
        private final float[] y = new float[MAX];
        private final float[] vx = new float[MAX];
        private final float[] vy = new float[MAX];
        private final float[] life = new float[MAX];
        private final float[] maxLife = new float[MAX];
        private final float[] size = new float[MAX];
        private final int[] color = new int[MAX];
        private final boolean[] gravity = new boolean[MAX];
        private int next;
        /** The 3D page throws its own spray, in the river; this one is only for the flat picture. */
        boolean mute;

        void spawn(float px, float py, float pvx, float pvy, float seconds, float radius, int argb,
                   boolean falls) {
            if (mute) {
                return;
            }
            int i = next;
            next = (next + 1) % MAX;
            x[i] = px;
            y[i] = py;
            vx[i] = pvx;
            vy[i] = pvy;
            life[i] = seconds;
            maxLife[i] = seconds;
            size[i] = radius;
            color[i] = argb;
            gravity[i] = falls;
        }

        void burst(float px, float py, int n, float speed, float seconds, float radius, int argb,
                   boolean falls) {
            for (int k = 0; k < n; k++) {
                double a = Math.random() * Math.PI * 2;
                float s = speed * (0.4f + (float) Math.random() * 0.6f);
                spawn(px, py, (float) Math.cos(a) * s, (float) Math.sin(a) * s,
                        seconds * (0.6f + (float) Math.random() * 0.4f), radius, argb, falls);
            }
        }

        void step(float dt, float gravityPx) {
            for (int i = 0; i < MAX; i++) {
                if (life[i] <= 0) {
                    continue;
                }
                life[i] -= dt;
                x[i] += vx[i] * dt;
                y[i] += vy[i] * dt;
                if (gravity[i]) {
                    vy[i] += gravityPx * dt;
                }
                vx[i] *= 0.98f;
            }
        }

        void draw(RiverExplorerGame g, Canvas c) {
            for (int i = 0; i < MAX; i++) {
                if (life[i] <= 0) {
                    continue;
                }
                float f = life[i] / maxLife[i];
                int a = (int) (((color[i] >>> 24) & 0xFF) * f);
                if (a <= 0) {
                    continue;
                }
                g.bDot(c, x[i], y[i], size[i] * (0.4f + 0.6f * f), (a << 24) | (color[i] & 0x00FFFFFF));
            }
        }
    }

    private final float[] polyX = new float[64];
    private final float[] polyY = new float[64];

    /** A closed polyline stroked {@code width} px wide with mitred corners, anti-aliased both sides. */
    private void bPolyStroke(Canvas c, float[] xs, float[] ys, int n, float width, int argb) {
        if (n < 3 || (argb >>> 24) == 0) {
            return;
        }
        float hw = width * 0.5f;
        float o0 = hw + 0.5f;
        float o1 = Math.max(0f, hw - 0.5f);
        int core = hw >= 0.5f ? argb : scaleAlpha(argb, 2f * hw / o0);
        int clear = argb & 0x00FFFFFF;
        for (int band = 0; band < 3; band++) {
            float oa = band == 0 ? -o0 : band == 1 ? -o1 : o1;
            float ob = band == 0 ? -o1 : band == 1 ? o1 : o0;
            int ca = band == 0 ? clear : core;
            int cb = band == 2 ? clear : core;
            bReserve(c, n + 3);
            for (int k = 0; k <= n; k++) {
                int i = k % n;
                int ip = (i + n - 1) % n;
                int in = (i + 1) % n;
                float ax = xs[i] - xs[ip];
                float ay = ys[i] - ys[ip];
                float bx = xs[in] - xs[i];
                float by = ys[in] - ys[i];
                float la = (float) Math.sqrt(ax * ax + ay * ay);
                float lb = (float) Math.sqrt(bx * bx + by * by);
                if (la > 1e-4f) {
                    ax /= la;
                    ay /= la;
                }
                if (lb > 1e-4f) {
                    bx /= lb;
                    by /= lb;
                }
                // Mitre: the normals of both segments averaged, stretched to keep the width.
                float nx = -(ay + by);
                float ny = ax + bx;
                float nl = (float) Math.sqrt(nx * nx + ny * ny);
                if (nl < 1e-4f) {
                    nx = -ay;
                    ny = ax;
                    nl = 1f;
                }
                nx /= nl;
                ny /= nl;
                float dot = nx * -ay + ny * ax;
                float m = 1f / Math.max(0.5f, Math.abs(dot));
                float xa = xs[i] + nx * oa * m;
                float ya = ys[i] + ny * oa * m;
                if (k == 0) {
                    bPoint(xa, ya);
                }
                bRow(xa, ya, ca, xs[i] + nx * ob * m, ys[i] + ny * ob * m, cb);
                if (k == n) {
                    bPoint(xa, ya);
                }
            }
        }
    }

    private static int blend(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
