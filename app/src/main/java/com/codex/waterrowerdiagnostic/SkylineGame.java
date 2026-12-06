package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Skyline: you row, a city gets built.
 *
 * <p>Power buys concrete; when enough has accumulated a block is craned in over the lowest plot
 * and falls, at a speed set by how hard you are pulling. Blocks stack into towers, towers gain
 * windows that light as evening comes in, and the whole thing is drawn in isometric with the
 * camera panning slowly around it so you see the skyline from every side.
 *
 * <p>No fail state on purpose - this is the one to row to when a chase would be exhausting. The
 * city is persistent: every block you have ever placed is still standing.
 *
 * <p>3.15.0, the block factory: each drive fills the crane's hopper, and a strong stroke - 10% or
 * 30% above the rower's typical power - drops a two- or three-floor block at a discount, so pulling
 * hard visibly builds faster. At night the city's windows light up in proportion to the energy put
 * in this session, and a "today" tower on the right grows with this session's floors.
 *
 * <p>Towers are drawn as single extruded prisms rather than stacks of cubes: 25 plots of up to 14
 * blocks would be 350 sorted quads a frame, where 25 prisms is nothing.
 *
 * <p>3.20, five additions the rower approved:
 * <ul>
 *   <li><b>Neighbourhoods.</b> A park opens at {@link #PARK_AT} lifetime blocks (lawn, pond with a
 *   fountain, trees that grow in, lamps, strollers) and a river with a suspension bridge at
 *   {@link #BRIDGE_AT} (cars crossing, walkers, and a rowing shell on the water that moves with the
 *   rower's own metres and strokes). A rower already past a milestone gets the opening ceremony once,
 *   tracked by {@code city.districts}.</li>
 *   <li><b>Night lights.</b> After dusk each tower switches on in a staggered wave: floors built this
 *   session burn gold, older floors light by session energy, roofs get a lit crown and a glow.</li>
 *   <li><b>Residents.</b> Every block that lands sends a mover with a box walking in from the street,
 *   the park or over the bridge to that tower's door; on arrival the population rises and the door
 *   glows. Walkers faster when you row harder.</li>
 *   <li><b>Weekly landmark.</b> One of four (clock tower, ferris wheel, lighthouse, observatory) per
 *   Monday-start week rises on the plaza, built from this week's rowing work across sessions;
 *   target is 40 minutes at the rower's typical watts, hard strokes lay a gold stone bonus.</li>
 *   <li><b>Photo mode.</b> Hides the HUD, stops the auto-pan, drag to turn the city, shutter renders
 *   the city at half resolution with a caption into the app's own files and an in-game album.</li>
 * </ul>
 *
 * <p>3.23, five more the rower approved. The theme is that the city now asks things of the rower
 * rather than only accepting whatever they give it:
 * <ul>
 *   <li><b>The citizens' request.</b> A petitioner walks in from the street with a placard and asks
 *   for one building - a hospital, a school, a library. Grant it by putting up the floors they ask
 *   for in this session (about 75 s of the rower's own typical rowing, half again for each one
 *   after) and the building is real: a civic sign that stays over that tower for good, counted in
 *   {@code city.civic} and in the rating.</li>
 *   <li><b>Rush hour.</b> Two minutes of real time and a floor count the rower starts themselves
 *   from the HUD, set at {@link #RUSH_DEMAND} of their typical watts, with a pace line that is
 *   either ahead of you or behind you this second. Cleared runs bank {@code city.rushwins} and the
 *   best haul {@code city.rush}.</li>
 *   <li><b>The city rating.</b> Everything ever done here in one score, five tiers, and each one
 *   buys a way to clad a tower - brick and tile, glass, spires, golden crowns - and four more
 *   floors of height limit, so a city that has filled its grid has somewhere to go again. Towers
 *   carry whatever tier they last grew at, so an old city reads as layers of its own history.</li>
 *   <li><b>This week against last.</b> Floors are banked per Monday-start week ({@code
 *   city.week.*}) and drawn as two stacks that grow while you row, with last week's line across
 *   this week's column and a banner the moment you pass it.</li>
 *   <li><b>Storms and repairs.</b> A front rolls in every four minutes of the rowing clock: cloud,
 *   rain, and a bolt every few seconds at the tallest towers. The city's shield is powered by the
 *   rower's live watts across their own low-to-high band, so the ten seconds before a strike
 *   genuinely matter. What gets through breaks floors, and while anything is broken every
 *   watt-second goes into repairs and the skyline does not grow at all.</li>
 * </ul>
 */
final class SkylineGame extends GameView {

    private static final int GRID = 5;
    private static final int MAX_HEIGHT = 14;
    /** Watt-seconds per block. About one block every few strokes at a steady 130 W. */
    private static final float BLOCK_COST = 260f;

    /**
     * Lifetime blocks at which the neighbourhoods open. At the median 129 W a floor lands about every
     * two seconds of rowing, so the park is two or three sessions' work for a new city and the
     * bridge roughly the halfway point of the 350-floor grid.
     */
    private static final int PARK_AT = 60;
    private static final int BRIDGE_AT = 180;
    /** Minutes of rowing at the rower's typical watts that one weekly landmark takes. */
    private static final double LANDMARK_MINUTES = 40.0;

    private static final String[] LANDMARK_NAMES = {
            "CLOCK TOWER", "FERRIS WHEEL", "LIGHTHOUSE", "OBSERVATORY",
    };
    /** Landmark heights in tile widths. */
    private static final float[] LANDMARK_H = {4.4f, 4.6f, 4.4f, 3.0f};
    private static final float PLAZA_X = 5.4f;
    private static final float PLAZA_Y = 2.0f;
    private static final float BRIDGE_X = 2.0f;

    /** Trees: the first six stand in the park, the rest on the river's far bank. */
    private static final float[] TREE_X = {-1.8f, -1.6f, -1.85f, -1.55f, -0.8f, -0.8f,
            -0.2f, 0.9f, 3.3f, 4.4f, 5.6f};
    private static final float[] TREE_Y = {0.1f, 1.1f, 3.2f, 4.1f, 2.6f, 4.3f,
            6.1f, 6.15f, 6.1f, 6.15f, 6.1f};
    private static final int PARK_TREES = 6;
    private static final float[] LAMP_Y = {1.0f, 3.6f};

    private static final int K_TOWER = 0;
    private static final int K_TREE = 1;
    private static final int K_LAMP = 2;
    private static final int K_FOUNTAIN = 3;
    private static final int K_LANDMARK = 4;
    private static final int K_BRIDGE = 5;
    private static final int K_SHELL = 6;
    private static final int K_RESIDENT = 7;

    private static final int R_MOVER = 0;
    private static final int R_PARK = 1;
    private static final int R_BRIDGE = 2;
    private static final int R_PLAZA = 3;
    private static final int R_PETITION = 4;

    /* ------------------------------------------------------------------ 3.22, five more ------- */

    /**
     * Watt-seconds to repair one storm-damaged floor. Deliberately dearer than building it fresh
     * (1.2x {@link #BLOCK_COST}): a storm that took eight floors is about half a minute of rowing
     * back, which is the whole point of it - the city asks for strokes it had not asked for.
     */
    private static final float REPAIR_COST = BLOCK_COST * 1.2f;
    /** A rush hour runs two minutes of real time, running clock or not. That is the stake. */
    private static final float RUSH_SECONDS = 120f;
    /** Floors asked for in a rush hour, as a multiple of what the rower's typical watts would lay. */
    private static final float RUSH_DEMAND = 1.12f;

    private static final String[] RATING_NAMES = {
            "OUTPOST", "TOWN", "CITY", "METROPOLIS", "MEGACITY",
    };
    /** What each rating tier unlocks, in the order the city learns to build it. */
    private static final String[] STYLE_NAMES = {
            "CONCRETE BLOCKS", "BRICK AND TILE", "GLASS TOWERS", "SPIRES", "GOLDEN CROWNS",
    };
    /** Rating score at which each tier begins. Tier 1 lands with the park, so they arrive together. */
    private static final float[] RATING_AT = {0f, 90f, 260f, 560f, 1000f};

    private static final String[] CIVIC_NAMES = {
            "HOSPITAL", "SCHOOL", "LIBRARY", "MARKET", "FIRE STATION", "THEATRE", "CLINIC", "MUSEUM",
    };
    private static final int[] CIVIC_COLORS = {
            0xFFE0584E, 0xFF35D0BA, 0xFF6F8CFF, 0xFFF0B132,
            0xFFE0582E, 0xFFE06BA8, 0xFF8BD05A, 0xFFB98CFF,
    };

    private static final int STORM_NONE = 0;
    private static final int STORM_WARNING = 1;
    private static final int STORM_OVERHEAD = 2;
    private static final int STORM_CLEARING = 3;

    private static final class Falling {
        int gx;
        int gy;
        float z;          // current height in block units
        float target;
        int color;
        int units = 1;    // floors in this block
    }

    private static final class Resident {
        boolean active;
        int kind;
        float x;
        float y;
        final float[] wx = new float[4];
        final float[] wy = new float[4];
        int legs;
        int leg;
        float wait;
        float speed;
        float phase;
        int shirt;
        int skin;
        int plotX;
        int plotY;
        int family;
    }

    private static final class Photo {
        File file;
        Bitmap thumb;
        Bitmap full;
    }

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Fx.Particles fx = new Fx.Particles();
    private final Fx.Shake shake = new Fx.Shake();
    private final java.util.Random rng = new java.util.Random();

    private final int[][] height = new int[GRID][GRID];
    private final int[][] tint = new int[GRID][GRID];
    /** Floors on each plot that were built this session: they burn gold after dark. */
    private final int[][] sessionFloors = new int[GRID][GRID];
    /** A warm glow at a tower's door when a family has just moved in, decaying to 0. */
    private final float[][] doorGlow = new float[GRID][GRID];
    private final java.util.List<Falling> falling = new java.util.ArrayList<>();
    private final long[] windowSeed = new long[GRID * GRID];
    private final Resident[] residents = new Resident[18];

    private float angle;
    private float concrete;
    private int placedThisSession;
    private int lifetime;
    private int tallest;
    /** Floors the next block will have, from the last stroke's power. */
    private int nextUnits = 1;
    private PulseMeter.Stroke lastStrokeSeen;
    private double workAtStart = -1;
    /** Share of windows lit tonight: the energy put in this session. */
    private float litShare;
    private int population;

    // Neighbourhoods.
    private boolean parkOpen;
    private boolean bridgeOpen;
    private float parkReveal;
    private float bridgeReveal;
    private int districtsSeen;
    private float ceremonyDelay;
    private String banner;
    private float bannerT;

    // Weekly landmark.
    private long weekIndex;
    private int landmarkKind;
    private double landmarkWork;
    private double landmarkTarget = 1;
    private boolean landmarkDone;
    private int landmarksBuilt;
    private boolean stoneFlash;
    private float wheelAngle;
    private float beamAngle;
    private float hourAngle;
    private float minuteAngle;
    private double clockUpdatedAt = -10;
    private java.util.TimeZone zone = java.util.TimeZone.getDefault();

    // Geometry for this frame.
    private float gCx;
    private float gCy;
    private float gTw;
    private float gTh;
    private float gBh;
    private float gCos;
    private float gSin;
    private float ctrX;
    private float ctrY;
    private float minX;
    private float maxX;
    private float maxY;
    private float px;
    private float py;
    private int lowX;
    private int lowY;
    private float shellX;

    // Depth sort, preallocated.
    private final int[] itemKind = new int[160];
    private final int[] itemRef = new int[160];
    private final float[] itemDepth = new float[160];
    private int itemCount;

    // Cached sky.
    private LinearGradient skyShader;
    private LinearGradient landShader;
    private int skyKey = -1;

    // 3.25 graphics pass: a horizon, a distant skyline in two parallax layers, streets and lamps.
    /** Horizon line as a share of the view height; the sky gradient ends here and the land begins. */
    private static final float HORIZON = 0.48f;
    private final Path farSkyline = new Path();
    private final Path nearSkyline = new Path();
    private float skylineBuiltW = -1f;
    private float skylineBuiltH = -1f;
    private final float[] skyWinX = new float[140];
    private final float[] skyWinY = new float[140];
    private int skyWinCount;
    /** Street lamps round the city block and the plaza: ground-plane positions. */
    private static final float[] STREET_LAMP_X = {-0.6f, 1.5f, 3.5f, 4.6f, -0.6f, 1.5f, 3.5f, 4.6f,
            -0.6f, -0.6f, 4.75f, 6.05f, 4.75f, 6.05f};
    private static final float[] STREET_LAMP_Y = {-0.6f, -0.6f, -0.6f, -0.6f, 4.6f, 4.6f, 4.6f, 4.6f,
            1.5f, 3.5f, 1.35f, 1.35f, 2.65f, 2.65f};
    private static final int K_STREETLAMP = 8;
    /** Slab thickness under each district, in block units: the city reads as a model on a table. */
    private static final float SLAB = 0.2f;
    // HUD panel gradients, cached by their (fixed) top and bottom so nothing is built per frame.
    private final LinearGradient[] panelShader = new LinearGradient[8];
    private final int[] panelKeyT = new int[8];
    private final int[] panelKeyB = new int[8];
    private int panelNext;
    /** Turns of the mixer drum on the building site, advanced faster at higher boat speed. */
    private float mixerSpin;

    /* ---------------------------------------------------- 3.26 animation: construction on stage */
    // The crane used to be a HUD drawing at the far left of the screen, nowhere near the city, and a
    // new floor simply appeared on a tower. It now stands in the city on its own yard beside the
    // plaza, and every block the rower pays for is hoisted on the drive, slewed out over the roofs,
    // lowered onto its plot and landed with a squash, a dust ring and a shake.
    private static final int K_MAST = 9;
    private static final int K_CARGO = 10;
    private static final int K_CAR = 11;
    /** The crane's mast, on bare ground between the plaza and the river: never on a plot. */
    private static final float MAST_X = 5.95f;
    private static final float MAST_Y = 3.75f;
    /** Where blocks wait to be picked up: the crane's own laydown yard, 0.75 tiles from the mast. */
    private static final float YARD_X = 5.2f;
    private static final float YARD_Y = 3.75f;
    /** Long enough to reach the far corner plot (7.0 tiles from the mast). */
    private static final float JIB_LEN = 7.45f;
    private static final float COUNTER_JIB = 1.9f;
    private static final float YARD_R = 0.75f;
    private static final float YARD_THETA = (float) Math.PI;
    private static final int C_YARD = 0;
    private static final int C_OUT = 1;
    private static final int C_LOWER = 2;
    private static final int C_RETURN = 3;
    /** Seconds the landed block spends squashing before it becomes part of its tower. */
    private static final float SQUASH_T = 0.3f;
    private static final float CASCADE_END = 1.6f;
    private int craneState = C_YARD;
    private float craneT;
    private float craneDur = 1f;
    private float craneHold;
    private float thetaFrom;
    private float thetaTo;
    private float rFrom;
    private float rTo;
    private float zFrom;
    private float zTo;
    private float zBump;
    private float craneTheta = YARD_THETA;
    private float craneR = YARD_R;
    private float hookZ = 1.15f;
    /** Height of the jib in floors; it climbs as the city does. Negative until first placed. */
    private float jibZ = -1f;
    /** 0 with the hook on the yard, 1 at travel height: the drive is what hoists it. */
    private float hoistShown;
    /** The paid-for block on the hook, or null for the next one still being poured (a preview). */
    private Falling cargo;
    private boolean cargoRepair;
    private boolean cargoCommitted;
    private int cargoUnits = 1;
    private int cargoColor = 0xFF4C6EA8;
    private int cargoX = 2;
    private int cargoY = 2;
    private float cargoTargetZ;
    private int pendingRepairX = -1;
    private int pendingRepairY;
    private float lastPhase;
    private boolean driveNow;
    private float jibDip;
    private float jibDipV;
    private float swX;
    private float swY;
    private float swVX;
    private float swVY;
    private float trolleyX;
    private float trolleyY;
    private float trolleyVX;
    private float trolleyVY;
    private boolean trolleyInit;
    private float lowerStretch;
    /** A few hundredths of a second of freeze on a landing: the hit-stop that makes it land. */
    private float hitStop;
    private float craneIdleT;
    // Landings, per plot: time since the last block landed, the floor it landed on, its floors.
    private final float[][] landT = new float[GRID][GRID];
    private final int[][] landBase = new int[GRID][GRID];
    private final int[][] landUnits = new int[GRID][GRID];
    private float sinceLanding = 99f;
    // Camera: eases toward the plot being built while the rower works, back to the wide shot at rest.
    private float camK;
    private float camFx = 2f;
    private float camFy = 2f;
    private float camFz;
    private float camVx;
    private float camVy;
    private float camVz;
    private boolean camInit;
    private float camPunch;
    private float camZoom = 1f;
    /** The crane's tower head above the jib, in floors. */
    private static final float APEX = 1.6f;
    // The number that flies from the landing to the block counter, which ticks when it arrives.
    private static final String[] PLUS = {"+1", "+2", "+3", "+4"};
    private final float[] flyX0 = new float[8];
    private final float[] flyY0 = new float[8];
    private final float[] flyT = new float[8];
    private final int[] flyU = new int[8];
    private int flyUnits;
    private float counterPop;
    private float unitsPop;
    private int unitsLabelShown = 1;
    private float pour;
    // Street traffic round and through the city block.
    private static final int CARS = 12;
    private final int[] carAxis = new int[CARS];
    private final float[] carLine = new float[CARS];
    private final float[] carDir = new float[CARS];
    private final float[] carU = new float[CARS];
    private final float[] carSpeed = new float[CARS];
    private final int[] carColor = new int[CARS];
    private float heliAngle;
    private static final int[] CAR_COLORS = {
            0xFFE0584E, 0xFFE6EDF7, 0xFF35D0BA, 0xFFF0B132, 0xFF6F8CFF, 0xFF2A2F3A, 0xFFB9C0CA,
    };

    // Photo mode.
    private boolean photoMode;
    private final java.util.ArrayList<Photo> album = new java.util.ArrayList<>();
    private boolean albumLoaded;
    private Bitmap viewing;
    private float flash;
    private String photoNote;
    private float photoNoteT;
    private final RectF photoBtn = new RectF();
    private final RectF doneBtn = new RectF();
    private final RectF viewRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final RectF[] thumbRects = new RectF[6];
    private float snapX;
    private float snapY;
    private float snapR;
    private float downX;
    private float lastTouchX;
    private boolean dragging;

    // ---- 1. the citizens' request -------------------------------------------------------------
    /** -1 on a plot with no civic building, else an index into {@link #CIVIC_NAMES}. */
    private final int[][] civic = new int[GRID][GRID];
    private boolean requestOpen;
    private int requestKind;
    private int requestNeed;
    private int requestBase;
    private int requestsThisSession;
    private int civicCount;
    private float requestCooldown;
    private float requestPulse;
    private int petitioner = -1;

    // ---- 2. rush hour --------------------------------------------------------------------------
    private boolean rushRunning;
    private float rushLeft;
    private int rushTarget;
    private int rushBase;
    private int rushWins;
    private int rushBestFloors;
    private float rushCooldown;
    private float rushTint;
    private final RectF rushBtn = new RectF();

    // ---- 3. the city rating --------------------------------------------------------------------
    /** Build style per plot: the tier the city could build at when that tower last grew. */
    private final int[][] style = new int[GRID][GRID];
    private float ratingScore;
    private int ratingTier;
    private int bestTier;
    private float ratingShown;
    private float ratingFlash;

    // ---- 4. this week against last -------------------------------------------------------------
    private int weekFloorsAtStart;
    private int weekFloors;
    private int lastWeekFloors;
    private float weekBarA;
    private float weekBarB;
    private boolean passedLastWeek;

    // ---- 5. the storm and the repairs ----------------------------------------------------------
    private int stormPhase;
    private float stormT;
    private double nextStormAt = 170;
    private float stormIntensity;
    private float strikeIn;
    private float shield;
    private float boltT;
    private int boltPlotX;
    private int boltPlotY;
    private boolean boltDeflected;
    private final float[] boltJag = new float[7];
    private final float[] rainX = new float[70];
    private final float[] rainY = new float[70];
    private final float[] rainV = new float[70];
    private boolean rainSeeded;
    /** Broken floors sitting at the top of each plot's stack, waiting on concrete. */
    private final int[][] damage = new int[GRID][GRID];
    private final float[][] repairFlash = new float[GRID][GRID];
    private int damageTotal;
    private int repairsLifetime;
    private int repairsThisSession;
    private int stormsWeathered;
    private String stormNote;
    private float stormNoteT;
    private int wattsNow;

    private static final int[] PALETTE = {
            0xFF4C6EA8, 0xFF3E8C7E, 0xFF8A6BB0, 0xFF9A6B4F, 0xFF5E7A90, 0xFF7A8A4F,
    };
    private static final int[] SHIRTS = {
            0xFFE0582E, 0xFF35D0BA, 0xFF6F8CFF, 0xFFF0B132, 0xFFE06BA8, 0xFF8BD05A, 0xFFE6EDF7,
    };
    private static final int[] SKINS = {0xFFF1C27D, 0xFFC68642, 0xFF8D5524, 0xFFFFDBAC};

    SkylineGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        // render() paints every pixel (sky above the horizon, land below), so a view background
        // would only be one more full-screen fill for the GPU.
        setBackground(null);
        java.util.Random r = new java.util.Random(31);
        for (int i = 0; i < windowSeed.length; i++) {
            windowSeed[i] = r.nextLong();
        }
        for (int i = 0; i < residents.length; i++) {
            residents[i] = new Resident();
        }
        for (int i = 0; i < thumbRects.length; i++) {
            thumbRects[i] = new RectF();
        }
        paint.setFilterBitmap(true);
        // Traffic: most of it on the ring road, where it is never hidden behind a tower.
        int[] lines = {0, 5, 0, 5, 2, 3, 5, 0, 1, 4, 0, 5};
        for (int i = 0; i < CARS; i++) {
            carAxis[i] = i % 2;
            carLine[i] = lines[i] - 0.5f;
            carDir[i] = (i / 2) % 2 == 0 ? 1f : -1f;
            carU[i] = -0.5f + r.nextFloat() * 5f;
            carSpeed[i] = 0.75f + r.nextFloat() * 0.45f;
            carColor[i] = CAR_COLORS[i % CAR_COLORS.length];
        }
    }

    @Override
    protected void onStart() {
        concrete = 0f;
        placedThisSession = 0;
        nextUnits = 1;
        workAtStart = -1;
        litShare = 0f;
        falling.clear();
        resetCrane();
        jibZ = -1f;
        hitStop = 0f;
        sinceLanding = 99f;
        camK = 0f;
        camInit = false;
        camPunch = 0f;
        flyUnits = 0;
        counterPop = 0f;
        for (int i = 0; i < flyT.length; i++) {
            flyT[i] = -1f;
        }
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                landT[gx][gy] = 99f;
            }
        }
        angle = 0.6f;
        photoMode = false;
        viewing = null;
        banner = null;
        bannerT = 0f;
        zone = java.util.TimeZone.getDefault();
        lifetime = Math.round(bests.get("city.blocks", 0f));

        // Everything the rating is made of has to be loaded before the rebuild, because the rating
        // sets how tall a tower this city is allowed to raise.
        districtsSeen = Math.round(bests.get("city.districts", 0f));
        landmarksBuilt = Math.round(bests.get("city.landmarks", 0f));
        civicCount = Math.round(bests.get("city.civic", 0f));
        rushWins = Math.round(bests.get("city.rushwins", 0f));
        rushBestFloors = Math.round(bests.get("city.rush", 0f));
        repairsLifetime = Math.round(bests.get("city.repairs", 0f));
        stormsWeathered = Math.round(bests.get("city.storms", 0f));
        // Clamped: every tier name, style name and threshold is read by this index, so a stored
        // value outside 1..5 (an older build, a hand-edited pref) would be an out-of-bounds read
        // on the very first frame rather than a wrong star count.
        bestTier = Math.max(0, Math.min(RATING_NAMES.length - 1,
                Math.round(bests.get("city.rating", 1f)) - 1));
        ratingTier = bestTier;
        population = lifetime * 4;
        damageTotal = 0;
        repairsThisSession = 0;
        requestsThisSession = 0;
        recomputeRating();
        ratingShown = ratingTier;

        // Rebuild the standing city from the lifetime total, filling plots evenly.
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                height[gx][gy] = 0;
                sessionFloors[gx][gy] = 0;
                doorGlow[gx][gy] = 0f;
                damage[gx][gy] = 0;
                repairFlash[gx][gy] = 0f;
                civic[gx][gy] = -1;
                tint[gx][gy] = PALETTE[(gx * GRID + gy) % PALETTE.length];
                // An old city is a mixture: each plot was clad at whatever tier it last grew at.
                // Unsigned shift, not Math.abs: abs(Long.MIN_VALUE) is still negative, which would
                // have put a negative index in style[][] and quietly dropped that tower's cladding.
                style[gx][gy] = (int) ((windowSeed[gx * GRID + gy] >>> 8) % (ratingTier + 1));
            }
        }
        for (int i = 0; i < lifetime && i < GRID * GRID * maxHeight(); i++) {
            lowestPlot();
            height[lowX][lowY]++;
        }
        recomputeTallest();
        assignCivic();

        // Districts: open silently what has already been celebrated, stage a ceremony for the rest.
        parkOpen = lifetime >= PARK_AT && districtsSeen >= 1;
        bridgeOpen = lifetime >= BRIDGE_AT && districtsSeen >= 2;
        parkReveal = parkOpen ? 1f : 0f;
        bridgeReveal = bridgeOpen ? 1f : 0f;
        ceremonyDelay = 1.5f;

        // This week's landmark.
        long now = System.currentTimeMillis();
        long localDays = (now + zone.getOffset(now)) / 86400000L;
        weekIndex = (localDays + 3) / 7;   // 1970-01-01 was a Thursday: weeks start on Monday
        landmarkKind = (int) (weekIndex % LANDMARK_NAMES.length);
        landmarkTarget = Math.max(1.0, profile.typicalWatts() * 60.0 * LANDMARK_MINUTES);
        if (Math.round(bests.get("city.landmark.week", -1f)) == weekIndex) {
            landmarkWork = bests.get("city.landmark.work", 0f);
        } else {
            landmarkWork = 0;
        }
        landmarkDone = landmarkWork >= landmarkTarget;

        loadWeek();

        // The citizens' request waits for the first stroke, so the card is not already ticking while
        // the rower is still settling onto the seat.
        requestOpen = false;
        requestCooldown = 0f;
        petitioner = -1;
        rushRunning = false;
        rushCooldown = 0f;
        rushTint = 0f;
        stormPhase = STORM_NONE;
        stormIntensity = 0f;
        stormNote = null;
        stormNoteT = 0f;
        boltT = 0f;
        shield = 0f;
        wattsNow = 0;
        // First storm at about three minutes of rowing, then one every four.
        nextStormAt = 170;

        for (Resident r : residents) {
            r.active = false;
        }
        for (int i = 0; i < 2; i++) {
            spawnResident(R_PLAZA);
        }
        if (parkOpen) {
            spawnStrollers(R_PARK, 3);
        }
        if (bridgeOpen) {
            spawnStrollers(R_BRIDGE, 2);
        }
    }

    @Override
    protected void onStop() {
        // Blocks still on the crane were already counted when they were paid for (pay()); set them
        // down now so the towers match the count if this same game is resumed.
        for (int i = 0; i < falling.size(); i++) {
            land(falling.get(i), false);
        }
        falling.clear();
        resetCrane();
        bests.recordHighest("city.blocks", lifetime);
        bests.recordHighest("city.tallest", tallest);
        saveLandmark();
        saveWeek();
        bests.recordHighest("city.civic", civicCount);
        bests.recordHighest("city.rating", ratingTier + 1);
        bests.recordHighest("city.rushwins", rushWins);
        bests.recordHighest("city.rush", rushBestFloors);
        bests.recordHighest("city.repairs", repairsLifetime + repairsThisSession);
        bests.recordHighest("city.storms", stormsWeathered);
        dropBakes();
    }

    private void saveLandmark() {
        bests.putFloat("city.landmark.week", weekIndex);
        bests.putFloat("city.landmark.work", (float) landmarkWork);
    }

    /* ---------------------------------------------------------------- rating ---------- */

    /**
     * The city's rating: everything the rower has ever done here, in one number. It buys two things
     * that are visible immediately - a new way to clad a tower, and permission to build higher, so
     * an established city never runs out of plots to fill.
     */
    private void recomputeRating() {
        ratingScore = lifetime + population / 8f + landmarksBuilt * 40f + civicCount * 25f
                + districtsSeen * 30f + rushWins * 20f - damageTotal * 3f;
        int t = 0;
        for (int i = RATING_AT.length - 1; i >= 0; i--) {
            if (ratingScore >= RATING_AT[i]) {
                t = i;
                break;
            }
        }
        // A rating is a lifetime achievement and must never fall. Storm damage subtracts from the
        // score, and a tier lost mid-storm would take four floors of height limit with it: every
        // plot would then be over the limit, lowestPlot() would find nothing, and the rower's
        // strokes would pour into a city with nowhere to put them. It also re-clads towers at the
        // lower tier and re-fires the unlock banner once the repairs are done.
        if (t < bestTier) {
            t = bestTier;
        }
        if (t > ratingTier) {
            ratingTier = t;
            if (isRunning() && hasClockStarted()) {
                showBanner(RATING_NAMES[t] + " - " + STYLE_NAMES[t] + " UNLOCKED");
                ratingFlash = 1.6f;
                shake.kick(dp(5f));
                for (int k = 0; k < 4; k++) {
                    fx.burst(getWidth() * (0.3f + k * 0.14f), getHeight() * 0.35f, 18, dp(170f), 1.1f,
                            dp(3f), k % 2 == 0 ? 0xFFFFD24A : ACCENT, true);
                }
            }
        } else {
            ratingTier = t;
        }
        if (ratingTier > bestTier) {
            bestTier = ratingTier;
            bests.recordHighest("city.rating", ratingTier + 1);
        }
    }

    /** Floors a tower may reach: four more per rating tier, so the grid grows with the city. */
    private int maxHeight() {
        return MAX_HEIGHT + ratingTier * 4;
    }

    /** Score still to go before the next tier, or -1 at the top. */
    private float ratingToNext() {
        if (ratingTier >= RATING_AT.length - 1) {
            return -1f;
        }
        return RATING_AT[ratingTier + 1] - ratingScore;
    }

    /** Marks the tallest plots as the civic buildings the citizens have asked for over time. */
    private void assignCivic() {
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                civic[gx][gy] = -1;
            }
        }
        for (int n = 0; n < civicCount && n < CIVIC_NAMES.length; n++) {
            int bx = -1;
            int by = -1;
            int best = 0;
            for (int gx = 0; gx < GRID; gx++) {
                for (int gy = 0; gy < GRID; gy++) {
                    if (civic[gx][gy] < 0 && height[gx][gy] > best) {
                        best = height[gx][gy];
                        bx = gx;
                        by = gy;
                    }
                }
            }
            if (bx < 0) {
                return;
            }
            civic[bx][by] = n % CIVIC_NAMES.length;
        }
    }

    /* ---------------------------------------------------------------- the week ---------- */

    private void loadWeek() {
        long stored = Math.round(bests.get("city.week.index", -1f));
        weekFloors = Math.round(bests.get("city.week.floors", 0f));
        lastWeekFloors = Math.round(bests.get("city.week.last", 0f));
        if (stored != weekIndex) {
            // A new week: last week's column is whatever the previous one finished on.
            lastWeekFloors = stored == weekIndex - 1 ? weekFloors : 0;
            weekFloors = 0;
            saveWeek();
        }
        weekFloorsAtStart = weekFloors;
        passedLastWeek = lastWeekFloors > 0 && weekFloors >= lastWeekFloors;
        weekBarA = weekFloors;
        weekBarB = lastWeekFloors;
    }

    private void saveWeek() {
        bests.putFloat("city.week.index", weekIndex);
        bests.putFloat("city.week.floors", weekFloors);
        bests.putFloat("city.week.last", lastWeekFloors);
    }

    /** Sets {@link #lowX}/{@link #lowY} to the plot the next block should go on. */
    private void lowestPlot() {
        int best = Integer.MAX_VALUE;
        lowX = 0;
        lowY = 0;
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                int hh = height[gx][gy] + pendingFor(gx, gy);
                // Centre plots are favoured slightly so the skyline peaks in the middle.
                int bias = Math.abs(gx - GRID / 2) + Math.abs(gy - GRID / 2);
                int score = hh * 4 + bias;
                if (hh < maxHeight() && score < best) {
                    best = score;
                    lowX = gx;
                    lowY = gy;
                }
            }
        }
    }

    private int pendingFor(int gx, int gy) {
        int n = 0;
        for (int i = 0; i < falling.size(); i++) {
            Falling f = falling.get(i);
            if (f.gx == gx && f.gy == gy) {
                n += f.units;
            }
        }
        return n;
    }

    /** Watt-seconds for a block of this many floors: bigger blocks are cheaper per floor. */
    private static float cost(int units) {
        return BLOCK_COST * (1f + 0.75f * (units - 1));
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (workAtStart < 0) {
            workAtStart = s.meter.workJoules;
        }
        PulseMeter.Stroke stroke = s.meter.lastStroke;
        if (stroke != null && stroke != lastStrokeSeen) {
            lastStrokeSeen = stroke;
            double power = !Double.isNaN(stroke.averagePowerW) ? stroke.averagePowerW : s.watts;
            double ratio = power / Math.max(1.0, profile.typicalWatts());
            nextUnits = ratio >= 1.3 ? 3 : ratio >= 1.1 ? 2 : 1;
            // A hard stroke lays a gold stone on this week's landmark: 1.5 s of its own power extra.
            if (ratio >= 1.1 && !landmarkDone && isClockRunning()) {
                landmarkWork += power * 1.5;
                stoneFlash = true;
            }
        }
        // Ten minutes of typical work lights every window.
        double work = Math.max(0, s.meter.workJoules - Math.max(0, workAtStart));
        litShare = (float) Math.min(1.0, work / Math.max(1.0, profile.typicalWatts() * 600.0));
        // Power for the storm shield is read here, never in onStroke: by the time a stroke counts,
        // instantaneous watts have already collapsed toward zero.
        wattsNow = s.watts;
    }

    private void recomputeTallest() {
        tallest = 0;
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                tallest = Math.max(tallest, height[gx][gy]);
            }
        }
    }

    /* ---------------------------------------------------------------- frame ---------- */

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        // Hit-stop: a landing freezes the crane, the camera and the dust for a few frames. The game
        // itself (concrete, the storm, rush hour) keeps the real clock.
        float adt = Math.min(dt, 0.05f);
        if (hitStop > 0f) {
            hitStop -= dt;
            adt = 0f;
        }
        step(dt, adt, w, h);
        mixerSpin = (mixerSpin + dt * (0.15f + boat.value() * 0.12f)) % 1f;

        c.save();
        if (!photoMode) {
            c.translate(shake.dx, shake.dy);
        }
        drawWorld(c, w, h, false);
        c.restore();

        if (photoMode) {
            drawPhotoUi(c, w, h);
        } else {
            drawHud(c, w, h);
        }
        drawBanner(c, w, h);
        if (flash > 0f) {
            paint.setColor(((int) (Math.min(1f, flash) * 230) << 24) | 0xFFFFFF);
            c.drawRect(0, 0, w, h, paint);
        }
        if (viewing != null) {
            drawViewer(c, w, h);
        }
    }

    private void step(float dt, float adt, float w, float h) {
        int watts = status == null ? 0 : status.watts;
        float speed = boat.value();

        // The camera pans a little faster while you are working, so effort feels like momentum.
        // Photo mode holds it still so the rower can frame the shot by dragging.
        if (!photoMode) {
            angle += adt * (0.10f + speed * 0.035f);
        }
        shake.step(dt);
        fx.step(adt, dp(220f));
        flash = Math.max(0f, flash - dt * 3f);
        photoNoteT = Math.max(0f, photoNoteT - dt);
        bannerT = Math.max(0f, bannerT - dt);

        // Build whenever the rowing clock runs. The first version needed `driving`, which is only true
        // briefly after each speed reading changes - on the tablet the crane said "idle" mid-row and
        // placed nothing.
        boolean building = isClockRunning() && watts > 0;
        if (building) {
            concrete += watts * dt;
            // Repairs come first: while anything is broken every stroke goes into putting it back,
            // and the skyline does not grow an inch until the city is whole again.
            while (damageTotal > 0 && concrete >= REPAIR_COST) {
                concrete -= REPAIR_COST;
                repairOne();
            }
            while (damageTotal == 0 && concrete >= cost(nextUnits)) {
                lowestPlot();
                int room = maxHeight() - height[lowX][lowY] - pendingFor(lowX, lowY);
                int units = Math.min(nextUnits, room);
                concrete -= cost(Math.max(1, units));
                if (units > 0) {
                    Falling f = new Falling();
                    f.gx = lowX;
                    f.gy = lowY;
                    f.target = height[lowX][lowY] + pendingFor(lowX, lowY);
                    f.z = f.target + 9f;
                    f.color = tint[lowX][lowY];
                    f.units = units;
                    falling.add(f);
                    pay(f);
                }
            }
            if (!landmarkDone) {
                landmarkWork += watts * dt;
            }
        }

        computeGeometry(w, h);
        // The camera goes on after the fit, never inside it: computeGeometry still decides how big
        // the whole city is, and this only eases toward the work and back.
        applyCamera(w, h, adt);

        // The crane delivers the blocks: hoist, slew, lower, land.
        stepCrane(dt, adt);
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                if (landT[gx][gy] < 99f) {
                    landT[gx][gy] = Math.min(99f, landT[gx][gy] + adt);
                }
            }
        }
        sinceLanding += dt;
        stepFlyers(dt);
        stepTraffic(adt, speed);
        heliAngle += adt * 0.24f;
        // The hopper's pour: as thick as the rower's power right now, and thickest on the drive.
        float pourWant = building
                ? Math.min(1f, watts / (float) Math.max(1.0, profile.typicalWatts()))
                        * (driveNow ? 1f : 0.4f) : 0f;
        pour += (pourWant - pour) * Math.min(1f, dt * (pourWant > pour ? 14f : 4f));
        counterPop = Math.max(0f, counterPop - dt * 2.8f);
        unitsPop = Math.max(0f, unitsPop - dt * 2.5f);
        int unitsLabel = damageTotal > 0 ? 0 : nextUnits;
        if (unitsLabel != unitsLabelShown) {
            if (unitsLabel > unitsLabelShown) {
                unitsPop = 1f;
            }
            unitsLabelShown = unitsLabel;
        }

        // District opening ceremonies, one at a time.
        ceremonyDelay -= dt;
        if (ceremonyDelay <= 0f) {
            if (!parkOpen && lifetime >= PARK_AT) {
                openPark();
                ceremonyDelay = 4.5f;
            } else if (parkOpen && !bridgeOpen && lifetime >= BRIDGE_AT) {
                openBridge();
                ceremonyDelay = 4.5f;
            } else {
                ceremonyDelay = 1f;
            }
        }
        if (parkOpen) {
            parkReveal = Math.min(1f, parkReveal + dt / 2.5f);
        }
        if (bridgeOpen) {
            bridgeReveal = Math.min(1f, bridgeReveal + dt / 3f);
        }

        // Landmark.
        if (!landmarkDone && landmarkWork >= landmarkTarget) {
            landmarkDone = true;
            landmarksBuilt++;
            bests.recordHighest("city.landmarks", landmarksBuilt);
            saveLandmark();
            showBanner(LANDMARK_NAMES[landmarkKind] + " COMPLETE");
            project(PLAZA_X, PLAZA_Y, 0f);
            float top = py - gTw * LANDMARK_H[landmarkKind];
            for (int k = 0; k < 5; k++) {
                fx.burst(px + (k - 2) * gTw * 0.6f, top + (k % 2) * gTw * 0.4f, 22, dp(170f), 1.1f,
                        dp(3f), SHIRTS[k % SHIRTS.length], true);
            }
            shake.kick(dp(7f));
        }
        if (stoneFlash) {
            stoneFlash = false;
            project(PLAZA_X, PLAZA_Y, 0f);
            float top = py - gTw * 0.12f - (gTw * LANDMARK_H[landmarkKind] - gTw * 0.12f)
                    * landmarkFraction();
            fx.burst(px, top, 12, dp(70f), 0.6f, dp(2.5f), 0xFFFFD24A, true);
        }
        if (landmarkDone) {
            wheelAngle += dt * (0.15f + speed * 0.09f);
        }
        beamAngle += dt * 1.1f;
        if (sessionSeconds - clockUpdatedAt >= 1.0) {
            clockUpdatedAt = sessionSeconds;
            long now = System.currentTimeMillis();
            long local = now + zone.getOffset(now);
            float minutes = (local / 60000L) % 60 + ((local / 1000L) % 60) / 60f;
            float hours = (local / 3600000L) % 12 + minutes / 60f;
            minuteAngle = (float) (minutes / 60.0 * Math.PI * 2);
            hourAngle = (float) (hours / 12.0 * Math.PI * 2);
        }

        // The rower's shell on the river covers the metres actually rowed.
        float span = Math.max(1f, (maxX - minX) - 0.8f);
        shellX = minX + 0.4f + (float) ((sessionMeters * 0.03) % span);

        stepResidents(dt, speed);
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                if (doorGlow[gx][gy] > 0f) {
                    doorGlow[gx][gy] = Math.max(0f, doorGlow[gx][gy] - dt * 0.4f);
                }
                if (repairFlash[gx][gy] > 0f) {
                    repairFlash[gx][gy] = Math.max(0f, repairFlash[gx][gy] - dt * 1.1f);
                }
            }
        }

        stepRequest(dt);
        stepRush(dt);
        stepStorm(dt);
        stepWeek(dt);
        recomputeRating();
        ratingShown += (ratingTier - ratingShown) * Math.min(1f, dt * 3f);
        ratingFlash = Math.max(0f, ratingFlash - dt);
        requestPulse += dt;
    }

    /* ------------------------------------------------- 1. the citizens' request ---------- */

    /**
     * The citizens come and ask for one building a session: a petitioner walks in from the street,
     * stands at the kerb with a placard and waits until the floors they asked for have gone up. The
     * building they get is a real one - it keeps a civic sign over its roof for good, and counts
     * toward the rating - so a request is not a scoreboard line, it is a thing in the city.
     */
    private void stepRequest(float dt) {
        if (!hasClockStarted()) {
            return;
        }
        if (requestOpen) {
            int done = placedThisSession - requestBase;
            if (done >= requestNeed) {
                fulfilRequest();
            }
            return;
        }
        requestCooldown -= dt;
        if (requestCooldown <= 0f && roomLeft() >= 8) {
            openRequest();
        }
    }

    private int roomLeft() {
        int room = 0;
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                room += maxHeight() - height[gx][gy];
            }
        }
        return room;
    }

    private void openRequest() {
        requestOpen = true;
        requestKind = (civicCount + requestsThisSession) % CIVIC_NAMES.length;
        requestBase = placedThisSession;
        // 75 seconds of the rower's own typical rowing for the first, half again for each after it.
        double floors = profile.typicalWatts() * 75.0 / BLOCK_COST
                * Math.pow(1.45, requestsThisSession);
        requestNeed = (int) Math.max(6, Math.min(Math.min(120, roomLeft()), Math.round(floors)));
        showBanner("THE CITIZENS WANT A " + CIVIC_NAMES[requestKind]);
        spawnPetitioner();
    }

    private void fulfilRequest() {
        requestOpen = false;
        requestsThisSession++;
        requestCooldown = 25f;
        // The building goes on whatever tower this session raised highest: the one they watched go up.
        int bx = -1;
        int by = -1;
        int best = 0;
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                if (civic[gx][gy] < 0 && sessionFloors[gx][gy] > best) {
                    best = sessionFloors[gx][gy];
                    bx = gx;
                    by = gy;
                }
            }
        }
        if (bx < 0) {
            // Nothing new went up on a free plot: put it on the tallest tower without a sign.
            for (int gx = 0; gx < GRID; gx++) {
                for (int gy = 0; gy < GRID; gy++) {
                    if (civic[gx][gy] < 0 && height[gx][gy] > best) {
                        best = height[gx][gy];
                        bx = gx;
                        by = gy;
                    }
                }
            }
        }
        if (bx >= 0) {
            civic[bx][by] = requestKind;
            civicCount++;
            bests.recordHighest("city.civic", civicCount);
            project(bx, by, height[bx][by] + 1);
            fx.burst(px, py, 26, dp(150f), 1.1f, dp(3f), CIVIC_COLORS[requestKind], true);
            doorGlow[bx][by] = 1f;
        }
        population += 30 + requestNeed * 2;
        shake.kick(dp(5f));
        showBanner(CIVIC_NAMES[requestKind] + " OPENS - THE CITY THANKS YOU");
        if (petitioner >= 0 && residents[petitioner].active
                && residents[petitioner].kind == R_PETITION) {
            Resident r = residents[petitioner];
            project(r.x, r.y, 0.4f);
            fx.burst(px, py - gTw * 0.3f, 14, dp(80f), 0.8f, dp(2.5f), 0xFFFFD24A, true);
            r.active = false;
        }
        petitioner = -1;
        recomputeRating();
    }

    private void spawnPetitioner() {
        Resident r = freeResident();
        if (r == null) {
            petitioner = -1;
            return;
        }
        petitioner = -1;
        for (int i = 0; i < residents.length; i++) {
            if (residents[i] == r) {
                petitioner = i;
            }
        }
        r.active = true;
        r.kind = R_PETITION;
        r.shirt = CIVIC_COLORS[requestKind];
        r.skin = SKINS[rng.nextInt(SKINS.length)];
        r.speed = 0.5f;
        r.phase = 0f;
        r.wait = 0f;
        r.leg = 0;
        r.legs = 1;
        r.x = -0.45f;
        r.y = -0.62f;
        r.wx[0] = 1.6f;
        r.wy[0] = -0.62f;
    }

    /* ------------------------------------------------- 2. rush hour ---------- */

    /**
     * Two minutes, a number of floors, and a pace line that is either ahead of you or behind you
     * right now. The rower starts it themselves from the HUD, because a demand that arrives
     * unannounced in the middle of a warm-up is just an interruption.
     */
    private void stepRush(float dt) {
        rushCooldown = Math.max(0f, rushCooldown - dt);
        if (!rushRunning) {
            rushTint = Math.max(0f, rushTint - dt * 1.5f);
            return;
        }
        rushTint = Math.min(1f, rushTint + dt * 1.5f);
        rushLeft -= dt;
        int done = placedThisSession - rushBase;
        if (done >= rushTarget) {
            endRush(true, done);
        } else if (rushLeft <= 0f) {
            endRush(false, done);
        }
    }

    private boolean rushAvailable() {
        return !rushRunning && rushCooldown <= 0f && stormPhase == STORM_NONE && damageTotal == 0
                && hasClockStarted() && roomLeft() >= 16;
    }

    private void startRush() {
        rushRunning = true;
        rushLeft = RUSH_SECONDS;
        rushBase = placedThisSession;
        double floors = profile.typicalWatts() * RUSH_DEMAND * RUSH_SECONDS / BLOCK_COST;
        rushTarget = (int) Math.max(10, Math.min(roomLeft() - 4, Math.round(floors)));
        showBanner("RUSH HOUR - " + rushTarget + " FLOORS IN TWO MINUTES");
        shake.kick(dp(4f));
    }

    private void endRush(boolean cleared, int done) {
        rushRunning = false;
        rushCooldown = cleared ? 40f : 60f;
        if (cleared) {
            rushWins++;
            bests.recordHighest("city.rushwins", rushWins);
            population += rushTarget * 3;
            showBanner("RUSH HOUR CLEARED - " + done + " FLOORS");
            shake.kick(dp(8f));
            for (int k = 0; k < 5; k++) {
                fx.burst(getWidth() * (0.25f + k * 0.13f), getHeight() * (0.28f + (k % 2) * 0.12f),
                        24, dp(190f), 1.2f, dp(3.5f), k % 2 == 0 ? 0xFFFFD24A : ACCENT, true);
            }
        } else {
            showBanner("RUSH HOUR OVER - " + done + " OF " + rushTarget);
        }
        if (done > rushBestFloors) {
            rushBestFloors = done;
            bests.recordHighest("city.rush", rushBestFloors);
        }
        recomputeRating();
    }

    /* ------------------------------------------------- 5. the storm ---------- */

    /**
     * Weather with teeth. A warning, then a front overhead that throws lightning at the tallest
     * towers every few seconds; the city's shield is powered by whatever the rower is pulling right
     * now, so the ten seconds before a strike genuinely matter. What gets through breaks floors,
     * and broken floors take every watt-second until they are back - which is the point of it.
     */
    private void stepStorm(float dt) {
        // Shield strength is the rower's live power across their own low-to-high band.
        double lo = profile.lowWatts();
        double hi = Math.max(lo + 1, profile.highWatts());
        float want = (float) Math.max(0, Math.min(1, (wattsNow - lo) / (hi - lo)));
        // Rises with the drive, bleeds away like the boat does. A single rate cannot work here:
        // 088 is instantaneous power and reads a true zero in 27% of samples taken while actively
        // rowing, in runs measured up to 9.7 s, so a symmetric follow would show THE SHIELD IS
        // DOWN to a rower who is pulling hard. The decay is still a decay - about three seconds to
        // the floor - so easing off really does open the city up.
        float rate = want > shield ? 3f : 0.35f;
        shield += (want - shield) * Math.min(1f, dt * rate);
        boltT = Math.max(0f, boltT - dt * 1.6f);
        stormNoteT = Math.max(0f, stormNoteT - dt);

        switch (stormPhase) {
            case STORM_NONE:
                stormIntensity = Math.max(0f, stormIntensity - dt * 0.5f);
                if (activeSeconds >= nextStormAt && !rushRunning && lifetime >= 12
                        && damageTotal == 0 && isClockRunning()) {
                    stormPhase = STORM_WARNING;
                    stormT = 9f;
                    showBanner("STORM WARNING - KEEP THE POWER UP");
                }
                break;
            case STORM_WARNING:
                stormIntensity = Math.min(0.55f, stormIntensity + dt * 0.12f);
                stormT -= dt;
                if (stormT <= 0f) {
                    stormPhase = STORM_OVERHEAD;
                    stormT = 45f;
                    strikeIn = 4f;
                }
                break;
            case STORM_OVERHEAD:
                stormIntensity = Math.min(1f, stormIntensity + dt * 0.5f);
                stormT -= dt;
                strikeIn -= dt;
                if (strikeIn <= 0f) {
                    strike();
                    strikeIn = 4.5f + rng.nextFloat() * 2f;
                }
                if (stormT <= 0f) {
                    stormPhase = STORM_CLEARING;
                    stormT = 8f;
                    stormsWeathered++;
                    bests.recordHighest("city.storms", stormsWeathered);
                    showBanner(damageTotal > 0
                            ? "STORM PASSED - " + damageTotal + " FLOORS NEED REPAIR"
                            : "STORM PASSED - NOT A SCRATCH");
                }
                break;
            default:
                stormIntensity = Math.max(0f, stormIntensity - dt * 0.14f);
                stormT -= dt;
                if (stormT <= 0f) {
                    stormPhase = STORM_NONE;
                    nextStormAt = activeSeconds + 240;
                }
                break;
        }
        if (stormIntensity > 0.02f) {
            stepRain(dt);
        }
    }

    private void stepRain(float dt) {
        if (!rainSeeded) {
            rainSeeded = true;
            for (int i = 0; i < rainX.length; i++) {
                rainX[i] = rng.nextFloat();
                rainY[i] = rng.nextFloat();
                rainV[i] = 0.9f + rng.nextFloat() * 0.8f;
            }
        }
        for (int i = 0; i < rainX.length; i++) {
            rainY[i] += rainV[i] * dt * (0.5f + stormIntensity);
            rainX[i] -= rainV[i] * dt * 0.16f;
            if (rainY[i] > 1f) {
                rainY[i] -= 1f;
                rainX[i] = rng.nextFloat();
            }
            if (rainX[i] < 0f) {
                rainX[i] += 1f;
            }
        }
    }

    /** One bolt at one tower: deflected if the shield is up, floors off it if not. */
    private void strike() {
        int bx = -1;
        int by = -1;
        int best = -1;
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                // Lightning goes for height, with a little randomness so it is not always one tower.
                int score = height[gx][gy] * 3 - damage[gx][gy] * 4 + rng.nextInt(7);
                if (height[gx][gy] - damage[gx][gy] > 0 && score > best) {
                    best = score;
                    bx = gx;
                    by = gy;
                }
            }
        }
        if (bx < 0) {
            return;
        }
        boltPlotX = bx;
        boltPlotY = by;
        boltT = 1f;
        for (int i = 0; i < boltJag.length; i++) {
            boltJag[i] = (rng.nextFloat() - 0.5f) * 2f;
        }
        boltDeflected = rng.nextFloat() < shield;
        project(bx, by, height[bx][by]);
        if (boltDeflected) {
            fx.burst(px, py, 18, dp(130f), 0.6f, dp(3f), 0xFF7FD8FF, false);
            stormNote = "DEFLECTED";
            stormNoteT = 1.6f;
            shake.kick(dp(3f));
        } else {
            int hit = Math.min(height[bx][by] - damage[bx][by], 1 + rng.nextInt(2));
            damage[bx][by] += hit;
            damageTotal += hit;
            fx.burst(px, py, 22, dp(150f), 0.9f, dp(3.5f), 0xFFF0655D, true);
            stormNote = "-" + hit + (hit == 1 ? " FLOOR" : " FLOORS");
            stormNoteT = 2f;
            shake.kick(dp(9f));
            flash = 0.5f;
            recomputeRating();
        }
    }

    /** Puts one broken floor back. Repairs work down from the worst-hit tower. */
    private void repairOne() {
        int bx = -1;
        int by = -1;
        int best = 0;
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                if (damage[gx][gy] > best) {
                    best = damage[gx][gy];
                    bx = gx;
                    by = gy;
                }
            }
        }
        if (bx < 0) {
            damageTotal = 0;
            return;
        }
        damage[bx][by]--;
        damageTotal = Math.max(0, damageTotal - 1);
        repairsThisSession++;
        repairFlash[bx][by] = 1f;
        // The crane carries a pallet of repair materials over to it (a visual delivery only).
        pendingRepairX = bx;
        pendingRepairY = by;
        project(bx, by, height[bx][by] - damage[bx][by]);
        fx.burst(px, py, 10, dp(80f), 0.5f, dp(2.5f), 0xFFFFE8A8, true);
        if (damageTotal == 0) {
            showBanner("THE CITY IS WHOLE AGAIN");
            bests.recordHighest("city.repairs", repairsLifetime + repairsThisSession);
            recomputeRating();
        }
    }

    /* ------------------------------------------------- 4. this week ---------- */

    private void stepWeek(float dt) {
        weekBarA += (weekFloors - weekBarA) * Math.min(1f, dt * 2.5f);
        weekBarB += (lastWeekFloors - weekBarB) * Math.min(1f, dt * 2.5f);
        if (!passedLastWeek && lastWeekFloors > 0 && weekFloors >= lastWeekFloors) {
            passedLastWeek = true;
            showBanner("AHEAD OF LAST WEEK - " + weekFloors + " FLOORS");
            shake.kick(dp(4f));
            fx.burst(getWidth() * 0.18f, getHeight() * 0.14f, 22, dp(150f), 1.1f, dp(3f),
                    0xFFFFD24A, true);
        }
    }

    private void computeGeometry(float w, float h) {
        minX = parkOpen ? -2.2f : -0.6f;
        maxX = 6.2f;
        float minY = -0.6f;
        maxY = bridgeOpen ? 6.4f : GRID - 0.4f;
        ctrX = (minX + maxX) / 2f;
        ctrY = (minY + maxY) / 2f;
        float hx = (maxX - minX) / 2f;
        float hy = (maxY - minY) / 2f;
        // Worst-case projected half-extent over a full turn, so the zoom does not breathe as it pans.
        float ext = 1.414f * (float) Math.sqrt(hx * hx + hy * hy);
        float fit = Math.min(1f, 5.8f / ext);
        // Tile size shrinks as the city grows so it stays on screen.
        float tallScale = 1f - Math.min(0.42f, tallest / (float) maxHeight() * 0.42f);
        gTw = Math.min(w, h) * 0.105f * tallScale * fit;
        gCx = w * 0.5f;
        gCy = h * 0.64f;
        // 3.25.0: tallScale above is a guess - a linear shrink capped at 42% - and it never looked at
        // pixels. On the emulator's 18-floor city the tallest tower ended ~12px ABOVE the top of the
        // view, through the block counter and under the rush-hour card. This is the real fit: the
        // tile shrinks exactly as far as it must for the tallest tower, standing on the back half of
        // the ground, to stop below the top-centre HUD. A small city is unchanged (the cap only
        // binds once a tower would overflow); a megacity zooms out, as a growing city should.
        float ceiling = h * 0.21f;
        float need = tallest * 0.62f + ext * 0.26f;   // in tile widths: tower height + back ground
        if (need > 0f) {
            float fitTall = (gCy - ceiling) / need;
            gTw = Math.max(Math.min(w, h) * 0.025f, Math.min(gTw, fitTall));
        }
        gTh = gTw * 0.52f;
        gBh = gTw * 0.62f;
        gCos = (float) Math.cos(angle);
        gSin = (float) Math.sin(angle);
    }

    /* ------------------------------------------------- 3.26 the camera ---------- */

    /**
     * Eases toward the plot being built while the rower is working and back to the wide shot when
     * they rest. Applied on top of {@link #computeGeometry}'s fit - which still sizes the whole
     * city - as a zoom about a world point and a pan that brings that point to the middle of the
     * view. Purely visual: nothing in the game reads screen positions.
     */
    private void applyCamera(float w, float h, float adt) {
        boolean work = craneState != C_YARD || !falling.isEmpty() || sinceLanding < 4f
                || pendingRepairX >= 0;
        // Storms want the whole skyline in view - the bolt can hit any tower.
        boolean want = work && !photoMode && viewing == null && stormPhase != STORM_OVERHEAD;
        camK = Math.max(0f, Math.min(1f, camK + (want ? 0.8f : -0.4f) * adt));
        // The roof being built, smoothed so the camera glides between plots.
        float tx = cargoX;
        float ty = cargoY;
        float tz = height[cargoX][cargoY] + 0.5f;
        if (!camInit) {
            camFx = tx;
            camFy = ty;
            camFz = tz;
            camVx = 0f;
            camVy = 0f;
            camVz = 0f;
            camInit = true;
        }
        // Critically damped: no overshoot.
        float om = 1.8f;
        camVx += ((tx - camFx) * om * om - 2f * om * camVx) * adt;
        camVy += ((ty - camFy) * om * om - 2f * om * camVy) * adt;
        camVz += ((tz - camFz) * om * om - 2f * om * camVz) * adt;
        camFx += camVx * adt;
        camFy += camVy * adt;
        camFz += camVz * adt;
        camPunch = Math.max(0f, camPunch - camPunch * 7f * adt - 0.002f * adt);
        float k = camK * camK * (3f - 2f * camK);
        if (k <= 0.001f) {
            camZoom = 1f;
            return;
        }
        // Round 2: the safe area is below the top-centre HUD (counter and rush-hour card) and above
        // the bottom stats. The roof being built sits in the vertical middle of it; a tall city's
        // bases are allowed to run off the bottom.
        float safeTop = h * 0.23f;
        float safeBottom = h - dp(58f);
        float mid = (safeTop + safeBottom) * 0.5f;
        // Horizontally: the plot, with some of the yard so the hoist is in shot.
        float hx = camFx * 0.7f + YARD_X * 0.2f + 2f * 0.1f;
        float hy = camFy * 0.7f + YARD_Y * 0.2f + 2f * 0.1f;
        project(hx, hy, camFz);
        float xb = px;
        project(camFx, camFy, camFz);
        float yb = py;
        // How far in we may go: no further than makes the city small enough to read, and never so
        // far that any rooftop or any part of the crane would rise above the safe area's top.
        float zWant = Math.max(1f, Math.min(1.7f, h * 0.085f / Math.max(1f, gTw)));
        float zFit = 3f;
        float roofZ = tallest;
        for (int corner = 0; corner < 4; corner++) {
            project(corner % 2 == 0 ? 0f : GRID - 1, corner < 2 ? 0f : GRID - 1, roofZ);
            zFit = fitLimit(zFit, py - gTh, yb, mid, safeTop);
        }
        float cs = (float) Math.cos(craneTheta);
        float sn = (float) Math.sin(craneTheta);
        project(MAST_X, MAST_Y, jibZ + APEX);
        zFit = fitLimit(zFit, py - dp(6f), yb, mid, safeTop);
        project(MAST_X + cs * JIB_LEN, MAST_Y + sn * JIB_LEN, jibZ + 0.4f);
        zFit = fitLimit(zFit, py - dp(6f), yb, mid, safeTop);
        project(MAST_X - cs * COUNTER_JIB, MAST_Y - sn * COUNTER_JIB, jibZ + 0.6f);
        zFit = fitLimit(zFit, py - dp(6f), yb, mid, safeTop);
        float target = Math.max(0.7f, Math.min(zWant, zFit));
        // Zoom in gently, but out at once: the jib swinging to the back must never poke into the
        // HUD while the camera catches up.
        if (camZoom <= 0f || target < camZoom) {
            camZoom = target;
        } else {
            camZoom += (target - camZoom) * Math.min(1f, adt * 1.5f);
        }
        float zoom = 1f + (camZoom - 1f) * k + camPunch * k;
        float tX = xb + (w * 0.5f - xb) * k - xb * zoom;
        float tY = yb + (mid - yb) * k - yb * zoom;
        gCx = gCx * zoom + tX;
        gCy = gCy * zoom + tY;
        gTw *= zoom;
        gTh *= zoom;
        gBh *= zoom;
    }

    /**
     * The largest zoom at which a point projected at {@code y} (unzoomed) stays at or below
     * {@code top} when the focus at {@code yFocus} is drawn at {@code mid}.
     */
    private static float fitLimit(float limit, float y, float yFocus, float mid, float top) {
        float above = yFocus - y;
        if (above <= 0.5f) {
            return limit;
        }
        return Math.min(limit, (mid - top) / above);
    }

    /* ------------------------------------------------- 3.26 the crane ---------- */

    private void resetCrane() {
        craneState = C_YARD;
        craneT = 0f;
        craneHold = 0f;
        craneTheta = YARD_THETA;
        craneR = YARD_R;
        hookZ = 1.15f;
        hoistShown = 0f;
        cargo = null;
        cargoCommitted = false;
        cargoRepair = false;
        pendingRepairX = -1;
        trolleyInit = false;
        swX = 0f;
        swY = 0f;
        swVX = 0f;
        swVY = 0f;
        jibDip = 0f;
        jibDipV = 0f;
        lowerStretch = 0f;
    }

    /**
     * Puts a paid-for block on its plot. Every count the game keeps changes here exactly as it did
     * when blocks fell on their own; {@code effects} adds the landing a rower can see.
     */
    private void land(Falling f, boolean effects) {
        // The scoring already happened in pay(), the moment the block was bought: a delivery is
        // only the city catching up with it, so the crane's timing can never change a score.
        int base = height[f.gx][f.gy];
        height[f.gx][f.gy] = Math.min(maxHeight(), base + f.units);
        int added = height[f.gx][f.gy] - base;
        sessionFloors[f.gx][f.gy] += f.units;
        // A tower that grows is re-clad in whatever the city can build today.
        style[f.gx][f.gy] = ratingTier;
        recomputeTallest();
        spawnMover(f.gx, f.gy, f.units);
        if (!effects) {
            return;
        }
        landT[f.gx][f.gy] = 0f;
        landBase[f.gx][f.gy] = base;
        landUnits[f.gx][f.gy] = added;
        sinceLanding = 0f;
        int u = Math.max(1, Math.min(3, f.units));
        // Dust thrown out sideways across the roof, more and further for a bigger block.
        project(f.gx, f.gy, base);
        float bx = px;
        float by = py;
        int dust = skyTod() > 0.4f ? 0xCCD8C9A8 : 0xAAA2978A;
        float size = Math.max(dp(2.5f), gTw * 0.07f) * (0.8f + 0.2f * u);
        for (int k = 0; k < 8 + u * 6; k++) {
            double a = Math.random() * Math.PI * 2;
            float sp = dp(55f + 40f * u) * (0.5f + (float) Math.random() * 0.5f);
            fx.spawn(bx, by, (float) Math.cos(a) * sp, (float) Math.sin(a) * sp * 0.5f - dp(14f),
                    0.45f + 0.15f * u, size, dust, false);
        }
        if (u >= 2) {
            // A big block earned by a strong stroke throws gold.
            fx.burst(bx, by - u * gBh * 0.5f, 8 + 8 * u, dp(130f + 35f * u), 0.75f, dp(2.6f),
                    0xFFFFD24A, true);
        }
        shake.kick(dp(u == 1 ? 3f : u == 2 ? 6.5f : 10f));
        hitStop = u == 1 ? 0.045f : u == 2 ? 0.07f : 0.095f;
        camPunch = Math.max(camPunch, 0.015f + 0.02f * u);
        if (!photoMode) {
            project(f.gx, f.gy, base + Math.max(1, added));
            spawnFlyer(px, py - gTh, f.units);
        }
    }

    /**
     * Everything the game counts, at the moment a block is paid for - exactly when 3.25 counted it
     * (its blocks fell in ~0.6 s; this is the payment itself). Rush hour, the citizens' request,
     * the week and the lifetime total all read these, never the landing.
     */
    private void pay(Falling f) {
        int before = lifetime;
        lifetime += f.units;
        placedThisSession += f.units;
        weekFloors = weekFloorsAtStart + placedThisSession;
        if (before < PARK_AT && lifetime >= PARK_AT) {
            ceremonyDelay = Math.min(ceremonyDelay, 0.4f);
        }
        if (before < BRIDGE_AT && lifetime >= BRIDGE_AT) {
            ceremonyDelay = Math.min(ceremonyDelay, 0.4f);
        }
    }

    private void spawnFlyer(float x, float y, int units) {
        for (int i = 0; i < flyT.length; i++) {
            if (flyT[i] < 0f) {
                flyT[i] = 0f;
                flyX0[i] = x;
                flyY0[i] = y;
                flyU[i] = units;
                flyUnits += units;
                return;
            }
        }
        // Pool full: the counter simply shows the block at once.
    }

    private void stepFlyers(float dt) {
        for (int i = 0; i < flyT.length; i++) {
            if (flyT[i] < 0f) {
                continue;
            }
            flyT[i] += dt / 0.8f;
            if (flyT[i] >= 1f) {
                flyT[i] = -1f;
                flyUnits = Math.max(0, flyUnits - flyU[i]);
                counterPop = 1f;
            }
        }
    }

    private static float ease(float p) {
        p = Math.max(0f, Math.min(1f, p));
        return p * p * (3f - 2f * p);
    }

    /** The signed shortest turn from angle a to angle b, in (-pi, pi]. */
    private static float turn(float a, float b) {
        double d = (b - a) % (Math.PI * 2);
        if (d > Math.PI) {
            d -= Math.PI * 2;
        } else if (d <= -Math.PI) {
            d += Math.PI * 2;
        }
        return (float) d;
    }

    /** Height of what hangs on the hook, in floors: a block, or the short repair pallet. */
    private float cargoHeight() {
        return cargoRepair ? 0.45f : cargoUnits;
    }

    /** Whether the hook is carrying something right now. */
    private boolean hookLoaded() {
        return craneState == C_OUT || craneState == C_LOWER
                || (craneState == C_YARD && (cargoCommitted || cargoPreviewOk));
    }

    private boolean cargoPreviewOk;
    // The next block, waiting on the yard while the hook is out delivering.
    private boolean yardWaitShown;
    private int yardWaitUnits = 1;
    private int yardWaitColor = 0xFF4C6EA8;

    /**
     * One delivery per stroke when the rower is steady. The hoist is driven by the drive: while the
     * paddle is accelerating the cable reels in fast, through the recovery it creeps. A block that
     * has been paid for then slews out over the roofs, drops onto its plot, and the hook comes home.
     */
    private void stepCrane(float dt, float adt) {
        float phase = strokePhase();
        driveNow = phase > lastPhase + 0.0005f;
        lastPhase = phase;
        // The crane climbs with the city, so the jib always clears the tallest roof - by as little
        // as it can, so the crane's head stays below the HUD when the camera is in close.
        float jt = Math.max(tallest, 3) + 2.8f;
        if (jibZ < 0f) {
            jibZ = jt;
        } else {
            jibZ += (jt - jibZ) * Math.min(1f, adt * 1.2f);
        }
        float travel = jibZ - 0.35f;
        // Deliveries never fall far behind the strokes that paid for them: past four in the queue,
        // the oldest waiting block (never the one on the hook) is set down at once.
        while (falling.size() > 4) {
            land(falling.remove(1), true);
        }
        float speedUp = Math.min(3f, 1f + 0.55f * Math.max(0, falling.size() - 1));
        float k = adt * speedUp;

        switch (craneState) {
            case C_YARD:
                stepYard(adt, speedUp, travel);
                break;
            case C_OUT: {
                craneT += k / craneDur;
                float e = ease(craneT);
                craneTheta = thetaFrom + (thetaTo - thetaFrom) * e;
                craneR = rFrom + (rTo - rFrom) * e;
                hookZ += (travel - hookZ) * Math.min(1f, adt * 8f);
                if (craneT >= 1f) {
                    craneState = C_LOWER;
                    craneT = 0f;
                    zFrom = hookZ;
                    zTo = height[cargoX][cargoY] + cargoHeight() + 0.15f;
                    craneDur = Math.min(0.6f, 0.26f + 0.022f * Math.max(0f, zFrom - zTo));
                }
                break;
            }
            case C_LOWER: {
                craneT += k / craneDur;
                float p = Math.min(1f, craneT);
                // Accelerating all the way down, like a load let off the brake.
                hookZ = zFrom + (zTo - zFrom) * p * p;
                lowerStretch = p;
                if (craneT >= 1f) {
                    touchDown(travel);
                }
                break;
            }
            default: {
                if (craneHold > 0f) {
                    craneHold -= adt;
                    break;
                }
                craneT += k / craneDur;
                float p = Math.min(1f, craneT);
                float e = ease(p);
                craneTheta = thetaFrom + (thetaTo - thetaFrom) * e;
                craneR = rFrom + (rTo - rFrom) * e;
                // Up over the roofs and down onto the yard in one arc.
                hookZ = zFrom + (zTo - zFrom) * e + zBump * (float) Math.sin(Math.PI * p);
                if (craneT >= 1f) {
                    craneState = C_YARD;
                    hoistShown = 0f;
                }
                break;
            }
        }

        // What waits on the yard while the hook is away.
        yardWaitShown = false;
        if (craneState != C_YARD) {
            int queued = falling.size() - (cargo != null ? 1 : 0);
            if (queued > 0) {
                Falling nx = falling.get(falling.size() - queued);
                yardWaitShown = true;
                yardWaitUnits = nx.units;
                yardWaitColor = nx.color;
            } else if (damageTotal == 0 && concrete > cost(nextUnits) * 0.08f) {
                lowestPlot();
                if (height[lowX][lowY] + pendingFor(lowX, lowY) < maxHeight()) {
                    yardWaitShown = true;
                    yardWaitUnits = nextUnits;
                    yardWaitColor = tint[lowX][lowY];
                }
            }
        }
        stepHookPhysics(adt);
    }

    private void stepYard(float adt, float speedUp, float travel) {
        // Park over the yard, with a breath of wind in the jib while it waits.
        craneIdleT += adt;
        float sway = (float) Math.sin(craneIdleT * 0.7) * 0.035f;
        craneTheta += turn(craneTheta, YARD_THETA + sway) * Math.min(1f, adt * 3f);
        craneR += (YARD_R - craneR) * Math.min(1f, adt * 4f);

        Falling next = falling.isEmpty() ? null : falling.get(0);
        boolean repairing = damageTotal > 0;
        cargoPreviewOk = false;
        float fill;
        if (next != null) {
            cargo = next;
            cargoCommitted = true;
            cargoRepair = false;
            cargoUnits = next.units;
            cargoColor = next.color;
            cargoX = next.gx;
            cargoY = next.gy;
            fill = 1f;
        } else if (pendingRepairX >= 0) {
            cargo = null;
            cargoCommitted = true;
            cargoRepair = true;
            cargoUnits = 1;
            cargoX = pendingRepairX;
            cargoY = pendingRepairY;
            fill = 1f;
        } else {
            // Nothing paid for yet: the next block rides up the mast as the concrete pours in.
            cargo = null;
            cargoCommitted = false;
            cargoRepair = repairing;
            if (repairing) {
                cargoUnits = 1;
                cargoPreviewOk = true;
                fill = concrete / REPAIR_COST;
            } else {
                lowestPlot();
                cargoUnits = nextUnits;
                cargoX = lowX;
                cargoY = lowY;
                cargoColor = tint[lowX][lowY];
                cargoPreviewOk = height[lowX][lowY] + pendingFor(lowX, lowY) < maxHeight();
                fill = concrete / cost(nextUnits);
            }
        }
        float want = cargoCommitted ? 1f : Math.min(0.88f, Math.max(0f, fill));
        // The drive hauls; the recovery creeps. A block already paid for still goes up without it.
        float rate = driveNow ? 11f : (cargoCommitted ? 3f : 0.9f);
        hoistShown += (want - hoistShown) * Math.min(1f, adt * rate);
        if (cargoCommitted && hoistShown < 1f) {
            hoistShown = Math.min(1f, hoistShown + adt * 0.7f * speedUp);
        }
        float rest = cargoHeight() + 0.15f;
        float wantZ = rest + (travel - rest) * hoistShown;
        hookZ += (wantZ - hookZ) * Math.min(1f, adt * 16f);
        if (cargoCommitted && hoistShown > 0.97f && hookZ > travel - 0.35f) {
            craneState = C_OUT;
            craneT = 0f;
            thetaFrom = craneTheta;
            rFrom = craneR;
            float dx = cargoX - MAST_X;
            float dy = cargoY - MAST_Y;
            thetaTo = craneTheta + turn(craneTheta, (float) Math.atan2(dy, dx));
            rTo = (float) Math.sqrt(dx * dx + dy * dy);
            craneDur = 0.28f + 0.05f * Math.abs(rTo - rFrom) + 0.22f * Math.abs(thetaTo - thetaFrom);
        }
    }

    private void touchDown(float travel) {
        if (cargo != null) {
            if (falling.remove(cargo)) {
                land(cargo, true);
            }
        } else if (cargoRepair) {
            // The repair pallet set down: a shower of welding sparks.
            project(cargoX, cargoY, height[cargoX][cargoY]);
            fx.burst(px, py, 14, dp(100f), 0.55f, dp(2.4f), 0xFFFFE8A8, true);
            shake.kick(dp(2f));
            hitStop = 0.03f;
            pendingRepairX = -1;
        }
        cargo = null;
        cargoCommitted = false;
        cargoRepair = false;
        lowerStretch = 0f;
        // Let go of the load and the jib springs back up past level before it settles.
        jibDipV -= 1.2f * cargoUnits;
        craneState = C_RETURN;
        craneT = 0f;
        craneHold = 0.1f;
        thetaFrom = craneTheta;
        thetaTo = craneTheta + turn(craneTheta, YARD_THETA);
        rFrom = craneR;
        rTo = YARD_R;
        zFrom = hookZ;
        zTo = (yardWaitShown ? yardWaitUnits : 1) + 0.15f;
        zBump = Math.max(0f, travel - (zFrom + zTo) * 0.5f);
        craneDur = 0.3f + 0.045f * Math.abs(rTo - rFrom) + 0.2f * Math.abs(thetaTo - thetaFrom);
    }

    /** The hook swings behind the trolley's starts and stops; the jib dips under a load. */
    private void stepHookPhysics(float adt) {
        float tx = MAST_X + (float) Math.cos(craneTheta) * craneR;
        float ty = MAST_Y + (float) Math.sin(craneTheta) * craneR;
        if (!trolleyInit) {
            trolleyX = tx;
            trolleyY = ty;
            trolleyVX = 0f;
            trolleyVY = 0f;
            trolleyInit = true;
        }
        if (adt <= 0f) {
            return;
        }
        float vx = (tx - trolleyX) / adt;
        float vy = (ty - trolleyY) / adt;
        float ax = Math.max(-120f, Math.min(120f, (vx - trolleyVX) / adt));
        float ay = Math.max(-120f, Math.min(120f, (vy - trolleyVY) / adt));
        trolleyX = tx;
        trolleyY = ty;
        trolleyVX = vx;
        trolleyVY = vy;
        // A pendulum, approximately: pushed opposite to the trolley's acceleration, pulled back to
        // hang plumb, lightly damped so it swings a couple of times and settles.
        swVX += (-ax * 0.06f - 26f * swX - 2.4f * swVX) * adt;
        swVY += (-ay * 0.06f - 26f * swY - 2.4f * swVY) * adt;
        swX = Math.max(-0.45f, Math.min(0.45f, swX + swVX * adt));
        swY = Math.max(-0.45f, Math.min(0.45f, swY + swVY * adt));
        // The jib takes the load: a little under any block, more while the drive is hauling it up.
        float load = 0f;
        if (hookLoaded()) {
            load = 0.06f * cargoHeight();
            if (craneState == C_YARD && driveNow && hoistShown < 0.99f) {
                load += 0.16f * cargoHeight();
            }
        }
        jibDipV += ((load - jibDip) * 60f - jibDipV * 5f) * adt;
        jibDip += jibDipV * adt;
    }

    /* ------------------------------------------------- 3.26 traffic ---------- */

    private void stepTraffic(float adt, float speed) {
        // The streets get busier when the rower pulls, like the walkers do.
        float hurry = 0.55f + 0.12f * Math.max(0f, speed);
        for (int i = 0; i < CARS; i++) {
            carU[i] += carDir[i] * carSpeed[i] * hurry * adt;
            if (carU[i] > 4.6f) {
                carU[i] -= 5.2f;
            } else if (carU[i] < -0.6f) {
                carU[i] += 5.2f;
            }
        }
    }

    private float carX(int i) {
        return carAxis[i] == 0 ? carU[i] : carLine[i] - carDir[i] * 0.05f;
    }

    private float carY(int i) {
        return carAxis[i] == 0 ? carLine[i] + carDir[i] * 0.05f : carU[i];
    }

    /* ---------------------------------------------------------------- districts ---------- */

    private void openPark() {
        parkOpen = true;
        parkReveal = 0f;
        showBanner("THE PARK IS OPEN");
        project(-1.4f, 2f, 0f);
        fx.burst(px, py, 30, dp(160f), 1.0f, dp(3f), 0xFF8BD05A, true);
        fx.burst(px, py, 20, dp(120f), 1.0f, dp(3f), 0xFFE06BA8, true);
        shake.kick(dp(4f));
        spawnStrollers(R_PARK, 3);
        if (districtsSeen < 1) {
            districtsSeen = 1;
            bests.recordHighest("city.districts", 1);
        }
    }

    private void openBridge() {
        bridgeOpen = true;
        bridgeReveal = 0f;
        showBanner("THE BRIDGE IS OPEN");
        project(BRIDGE_X, 5.2f, 1f);
        fx.burst(px, py, 30, dp(160f), 1.0f, dp(3f), 0xFF6F8CFF, true);
        fx.burst(px, py, 20, dp(120f), 1.0f, dp(3f), 0xFFF0B132, true);
        shake.kick(dp(4f));
        spawnStrollers(R_BRIDGE, 2);
        if (districtsSeen < 2) {
            districtsSeen = 2;
            bests.recordHighest("city.districts", 2);
        }
    }

    private void showBanner(String text) {
        banner = text;
        bannerT = 3.5f;
    }

    private float landmarkFraction() {
        return (float) Math.max(0.0, Math.min(1.0, landmarkWork / landmarkTarget));
    }

    /* ---------------------------------------------------------------- residents ---------- */

    private Resident freeResident() {
        for (Resident r : residents) {
            if (!r.active) {
                return r;
            }
        }
        return null;
    }

    private void spawnStrollers(int kind, int n) {
        for (int i = 0; i < n; i++) {
            spawnResident(kind);
        }
    }

    private void spawnResident(int kind) {
        Resident r = freeResident();
        if (r == null) {
            return;
        }
        r.active = true;
        r.kind = kind;
        r.shirt = SHIRTS[rng.nextInt(SHIRTS.length)];
        r.skin = SKINS[rng.nextInt(SKINS.length)];
        r.speed = 0.22f + rng.nextFloat() * 0.1f;
        r.phase = rng.nextFloat() * 6f;
        r.wait = rng.nextFloat() * 2f;
        if (kind == R_PARK) {
            r.x = -2.0f + rng.nextFloat() * 1.2f;
            r.y = -0.4f + rng.nextFloat() * 4.8f;
        } else if (kind == R_BRIDGE) {
            r.x = BRIDGE_X + (rng.nextBoolean() ? 0.1f : -0.1f);
            r.y = 4.4f + rng.nextFloat() * 1.7f;
        } else {
            double a = rng.nextDouble() * Math.PI * 2;
            r.x = PLAZA_X + (float) Math.cos(a) * 0.62f;
            r.y = PLAZA_Y + (float) Math.sin(a) * 0.62f;
        }
        pickStrollTarget(r);
    }

    private void pickStrollTarget(Resident r) {
        r.legs = 1;
        r.leg = 0;
        if (r.kind == R_PARK) {
            r.wx[0] = -2.05f + rng.nextFloat() * 1.3f;
            r.wy[0] = -0.45f + rng.nextFloat() * 4.9f;
        } else if (r.kind == R_BRIDGE) {
            r.wx[0] = r.x;
            r.wy[0] = r.y > 5.2f ? 4.35f : 6.15f;
        } else {
            double a = rng.nextDouble() * Math.PI * 2;
            r.wx[0] = PLAZA_X + (float) Math.cos(a) * 0.62f;
            r.wy[0] = PLAZA_Y + (float) Math.sin(a) * 0.62f;
        }
    }

    /**
     * A family moves into the floors that just landed: a walker with a box comes in from the street,
     * the park or over the bridge and walks the gap between plots to the tower. If every walker is
     * busy the family is counted straight away, so the population never loses anyone.
     */
    private void spawnMover(int gx, int gy, int units) {
        Resident r = freeResident();
        if (r == null) {
            population += units * 4;
            doorGlow[gx][gy] = 1f;
            return;
        }
        r.active = true;
        r.kind = R_MOVER;
        r.shirt = SHIRTS[rng.nextInt(SHIRTS.length)];
        r.skin = SKINS[rng.nextInt(SKINS.length)];
        r.speed = 0.55f + rng.nextFloat() * 0.15f;
        r.phase = 0f;
        r.wait = 0f;
        r.plotX = gx;
        r.plotY = gy;
        r.family = units * 4;
        r.leg = 0;
        float lane = gx + 0.5f;
        int entries = 1 + (parkOpen ? 1 : 0) + (bridgeOpen ? 1 : 0);
        int pick = rng.nextInt(entries);
        if (pick == 1 && parkOpen) {
            // From the park, along the gap between rows.
            float row = gy + 0.5f;
            r.x = -1.6f;
            r.y = row;
            r.wx[0] = -0.55f;
            r.wy[0] = row;
            r.wx[1] = gx;
            r.wy[1] = row;
            r.legs = 2;
        } else if (pick >= 1 && bridgeOpen) {
            // Over the bridge from the far bank.
            r.x = BRIDGE_X;
            r.y = 6.25f;
            r.wx[0] = BRIDGE_X;
            r.wy[0] = GRID - 0.45f;
            r.wx[1] = lane;
            r.wy[1] = GRID - 0.45f;
            r.wx[2] = lane;
            r.wy[2] = gy;
            r.legs = 3;
        } else {
            // In from the street on the near edge.
            r.x = lane;
            r.y = -0.58f;
            r.wx[0] = lane;
            r.wy[0] = gy;
            r.legs = 1;
        }
    }

    private void stepResidents(float dt, float speed) {
        // The city bustles when you row: walkers pick up with boat speed.
        float hurry = 1f + Math.max(0f, speed) * 0.12f;
        for (Resident r : residents) {
            if (!r.active) {
                continue;
            }
            if (r.wait > 0f) {
                r.wait -= dt;
                continue;
            }
            float tx = r.wx[r.leg];
            float ty = r.wy[r.leg];
            float dx = tx - r.x;
            float dy = ty - r.y;
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            float stepLen = r.speed * hurry * dt;
            r.phase += dt * 9f * hurry;
            if (dist > stepLen) {
                r.x += dx / dist * stepLen;
                r.y += dy / dist * stepLen;
                continue;
            }
            r.x = tx;
            r.y = ty;
            r.leg++;
            if (r.leg < r.legs) {
                continue;
            }
            if (r.kind == R_PETITION) {
                // The petitioner reaches the kerb and stays there with the placard until the
                // building they came for is standing.
                r.wait = 9999f;
            } else if (r.kind == R_MOVER) {
                r.active = false;
                population += r.family;
                doorGlow[r.plotX][r.plotY] = 1f;
                project(r.x, r.y, 0.3f);
                fx.burst(px, py - gTw * 0.25f, 10, dp(55f), 0.7f, dp(2.5f), 0xFFFF7AA8, false);
            } else {
                r.wait = r.kind == R_BRIDGE ? 0.4f + rng.nextFloat() : 0.6f + rng.nextFloat() * 2.4f;
                pickStrollTarget(r);
            }
        }
    }

    /* ---------------------------------------------------------------- world ---------- */

    /** Everything but the HUD: this is also what photo mode renders into a bitmap. */
    private void drawWorld(Canvas c, float w, float h, boolean forPhoto) {
        // A photo is one frame that is kept, so every sprite in it is brought up to date.
        spriteBudget = forPhoto ? GRID * GRID : SPRITE_BUDGET;
        // Sky: a slow day-night cycle so a long row visibly passes time. A storm front pulls the
        // whole scene down toward night, so the city darkens with the weather and not just the sky.
        float tod = skyTod();
        float horizon = h * HORIZON;
        int key = (int) (tod * 48) * 100000 + (int) h;
        if (skyShader == null || landShader == null || key != skyKey) {
            float q = (int) (tod * 48) / 48f;
            // Zenith, a mid band, and a glow at the horizon that goes amber through dusk.
            float dusk = Math.max(0f, 1f - Math.abs(q - 0.42f) / 0.3f);
            int zenith = blend(0xFF050A1C, 0xFF2A63A6, q);
            int mid = blend(0xFF141838, 0xFF6EA2D2, q);
            int glow = blend(blend(0xFF3E2A58, 0xFFF0DCC0, q), 0xFFFF9050, dusk * 0.55f);
            skyShader = new LinearGradient(0, 0, 0, horizon,
                    new int[] {zenith, mid, glow}, new float[] {0f, 0.62f, 1f},
                    Shader.TileMode.CLAMP);
            // The land below it: hazy at the horizon, dark at the foot of the screen.
            landShader = new LinearGradient(0, horizon, 0, h,
                    new int[] {blend(glow, blend(0xFF0C1020, 0xFF5E6A5C, q), 0.55f),
                            blend(0xFF0A0E1A, 0xFF46523E, q), blend(0xFF05070D, 0xFF2C3428, q)},
                    new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
            skyKey = key;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(skyShader);
        c.drawRect(0, 0, w, horizon + 1f, paint);
        paint.setShader(null);
        if (tod < 0.5f) {
            // Stars of three sizes, each twinkling on its own phase.
            float starA = (0.5f - tod) * 2f;
            for (int i = 0; i < 56; i++) {
                float tw = 0.55f + 0.45f * (float) Math.sin(sessionSeconds * (1.1 + (i % 5) * 0.37) + i * 1.7);
                paint.setColor(((int) (starA * tw * 220) << 24) | ((i % 7 == 0) ? 0xFFE6C8 : 0xFFFFFF));
                float sx = (i * 197 + (i / 9) * 61) % Math.max(1, (int) w);
                float sy = (i * 131 + (i / 7) * 37) % Math.max(1, (int) (horizon * 0.92f));
                c.drawCircle(sx, sy, dp(i % 9 == 0 ? 1.9f : i % 3 == 0 ? 1.4f : 0.9f), paint);
            }
        }
        // Sun or moon arcing across.
        float sunX = w * (0.15f + 0.7f * ((float) ((activeSeconds / 150.0) % 1.0)));
        float sunY = h * (0.40f - 0.26f * (float) Math.sin(Math.PI * ((activeSeconds / 150.0) % 1.0)));
        boolean daySun = tod > 0.5f;
        glow(c, sunX, sunY, dp(150f), daySun ? 0x33FFE8A8 : 0x22BFD9EE);
        glow(c, sunX, sunY, dp(60f), daySun ? 0x66FFE8A8 : 0x55BFD9EE);
        paint.setColor(daySun ? 0xFFFFE8A8 : 0xFFE9EEF5);
        c.drawCircle(sunX, sunY, dp(20f), paint);
        if (daySun) {
            paint.setColor(0xFFFFF6DA);
            c.drawCircle(sunX - dp(3f), sunY - dp(3f), dp(13f), paint);
        } else {
            // Moon: a few soft maria so it reads as a moon and not a white dot.
            paint.setColor(0x30404A60);
            c.drawCircle(sunX - dp(6f), sunY - dp(4f), dp(5.5f), paint);
            c.drawCircle(sunX + dp(5f), sunY + dp(6f), dp(4f), paint);
            c.drawCircle(sunX + dp(7f), sunY - dp(7f), dp(2.6f), paint);
        }
        drawHorizon(c, w, h, tod, horizon);
        if (rushTint > 0.02f) {
            // Rush hour puts the city under a hard amber light for its two minutes.
            paint.setColor(((int) (rushTint * 54) << 24) | 0xFFB347);
            c.drawRect(0, 0, w, h, paint);
        }
        drawSkyTraffic(c, w, h, tod);
        if (stormIntensity > 0.02f) {
            drawStormSky(c, w, h);
        }
        drawSiteLife(c, w, h, tod);

        drawGround(c, tod, forPhoto);

        // Everything that stands up, far to near.
        itemCount = 0;
        for (int idx = 0; idx < GRID * GRID; idx++) {
            int gx = idx % GRID;
            int gy = idx / GRID;
            if (height[gx][gy] > 0) {
                addItem(K_TOWER, idx, gx, gy);
            }
        }
        if (parkOpen) {
            for (int i = 0; i < PARK_TREES; i++) {
                addItem(K_TREE, i, TREE_X[i], TREE_Y[i]);
            }
            for (int i = 0; i < LAMP_Y.length; i++) {
                addItem(K_LAMP, i, -0.95f, LAMP_Y[i]);
            }
            addItem(K_FOUNTAIN, 0, -1.7f, 2.1f);
        }
        if (bridgeOpen) {
            for (int i = PARK_TREES; i < TREE_X.length; i++) {
                if (TREE_X[i] >= minX) {
                    addItem(K_TREE, i, TREE_X[i], TREE_Y[i]);
                }
            }
            addItem(K_BRIDGE, 0, BRIDGE_X, 5.2f);
            addItem(K_SHELL, 0, shellX, 5.35f);
        }
        addItem(K_LANDMARK, 0, PLAZA_X, PLAZA_Y);
        for (int i = 0; i < STREET_LAMP_X.length; i++) {
            addItem(K_STREETLAMP, i, STREET_LAMP_X[i], STREET_LAMP_Y[i]);
        }
        addItem(K_MAST, 0, MAST_X, MAST_Y);
        for (int i = 0; i < CARS; i++) {
            addItem(K_CAR, i, carX(i), carY(i));
        }
        // The load is sorted with the city while it is down among the roofs, so a tower in front
        // hides it honestly; once it is clear of every roof it simply draws over them.
        boolean cargoOnTop = hookZ - 0.15f - cargoHeight() > tallest + 0.05f;
        if (!cargoOnTop) {
            if (craneState == C_LOWER) {
                // On its way onto a plot: always just in front of that plot's own tower.
                addItem(K_CARGO, 0, cargoX, cargoY);
            } else {
                addItem(K_CARGO, 0, trolleyX + swX, trolleyY + swY);
            }
        }
        float bridgeDepth = depth(BRIDGE_X, 5.2f);
        for (int i = 0; i < residents.length; i++) {
            Resident r = residents[i];
            if (r.active) {
                addItem(K_RESIDENT, i, r.x, r.y);
                // The bridge is one sorted item, so a walker on its far half would sort behind the
                // deck and vanish mid-crossing. Anyone on the deck draws after it.
                if (bridgeOpen && onBridge(r) && itemCount > 0 && itemRef[itemCount - 1] == i
                        && itemKind[itemCount - 1] == K_RESIDENT) {
                    itemDepth[itemCount - 1] = Math.max(itemDepth[itemCount - 1], bridgeDepth + 0.05f);
                }
            }
        }
        // Insertion sort: about a hundred items at most, no allocation.
        for (int i = 1; i < itemCount; i++) {
            float d = itemDepth[i];
            int k = itemKind[i];
            int r = itemRef[i];
            int j = i - 1;
            while (j >= 0 && itemDepth[j] > d) {
                itemDepth[j + 1] = itemDepth[j];
                itemKind[j + 1] = itemKind[j];
                itemRef[j + 1] = itemRef[j];
                j--;
            }
            itemDepth[j + 1] = d;
            itemKind[j + 1] = k;
            itemRef[j + 1] = r;
        }
        for (int i = 0; i < itemCount; i++) {
            int ref = itemRef[i];
            switch (itemKind[i]) {
                case K_TOWER:
                    drawTower(c, ref % GRID, ref / GRID, tod, ref);
                    break;
                case K_TREE:
                    drawTree(c, ref, tod);
                    break;
                case K_LAMP:
                    drawLamp(c, ref, tod);
                    break;
                case K_FOUNTAIN:
                    drawFountain(c, tod);
                    break;
                case K_LANDMARK:
                    drawLandmark(c, tod);
                    break;
                case K_BRIDGE:
                    drawBridge(c, tod);
                    break;
                case K_SHELL:
                    drawShell(c, tod);
                    break;
                case K_STREETLAMP:
                    drawStreetLamp(c, ref, tod);
                    break;
                case K_MAST:
                    drawMast(c, tod);
                    break;
                case K_CARGO:
                    drawCargo(c, tod);
                    break;
                case K_CAR:
                    drawCar(c, ref, tod);
                    break;
                default:
                    drawResident(c, residents[ref]);
                    break;
            }
        }

        // Everything above the roofs: the load once it is clear of them, then the jib that carries
        // it (always higher than any tower, so drawing it last is the right occlusion), then the
        // helicopter and the gulls.
        if (cargoOnTop) {
            drawCargo(c, tod);
        }
        drawCraneTop(c, tod);
        drawAirLife(c, w, h, tod);
        drawLandingFlashes(c);
        fx.draw(c);
        if (stormIntensity > 0.02f) {
            drawStormFront(c, w, h);
        }
    }

    private float timeOfDay() {
        return (float) ((Math.sin(activeSeconds / 150.0 - Math.PI / 2) + 1) / 2);   // 0 night..1 day
    }

    /** Daylight as the city actually sees it: the storm front takes most of it away. */
    private float skyTod() {
        return timeOfDay() * (1f - 0.72f * Math.min(1f, stormIntensity));
    }

    /* ---------------------------------------------------------------- horizon ---------- */

    /**
     * 3.25: the land below the horizon and a distant city in two layers. The far layer is pale and
     * hazy, the near one darker with lit windows after dusk, and both slide with the camera's turn
     * (the near one faster) so the backdrop moves with the city instead of sitting on a flat colour.
     */
    private void drawHorizon(Canvas c, float w, float h, float tod, float horizon) {
        if (skylineBuiltW != w || skylineBuiltH != h) {
            buildSkyline(w, h);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(landShader);
        c.drawRect(0, horizon, w, h, paint);
        paint.setShader(null);

        float offFar = wrap(-angle * dp(60f), w);
        float offNear = wrap(-angle * dp(115f), w);
        // 3.29: each silhouette is an alpha strip tinted by the hour - a blit, not a software mask.
        ensureStrips(w, h);
        boolean strips = farStrip != null && nearStrip != null;
        if (strips) {
            stripPaint.setColor(blend(0xFF1E2040, 0xFF9DB0C4, tod));
            for (int k = 0; k < 2; k++) {
                c.drawBitmap(farStrip, offFar - k * w, farStripTop, stripPaint);
            }
            stripPaint.setColor(blend(0xFF0B0F1E, 0xFF5E6C7C, tod));
            for (int k = 0; k < 2; k++) {
                c.drawBitmap(nearStrip, offNear - k * w, nearStripTop, stripPaint);
            }
        } else {
            paint.setColor(blend(0xFF1E2040, 0xFF9DB0C4, tod));
            for (int k = 0; k < 2; k++) {
                c.save();
                c.translate(offFar - k * w, 0f);
                c.drawPath(farSkyline, paint);
                c.restore();
            }
            paint.setColor(blend(0xFF0B0F1E, 0xFF5E6C7C, tod));
            for (int k = 0; k < 2; k++) {
                c.save();
                c.translate(offNear - k * w, 0f);
                c.drawPath(nearSkyline, paint);
                c.restore();
            }
        }
        float lights = Math.max(0f, Math.min(1f, (0.6f - tod) * 3f));
        if (lights > 0.02f && strips) {
            // The far windows: two alpha strips (one per colour), rebaked every six-second slot.
            long slot = (long) (sessionSeconds / 6.0);
            if (slot != winSlot) {
                bakeWindows(slot);
            }
            int a = (int) (lights * 200) << 24;
            stripPaint.setColor(a | 0xCFE2FF);
            for (int k = 0; k < 2; k++) {
                c.drawBitmap(winStripA, offNear - k * w, nearStripTop, stripPaint);
            }
            stripPaint.setColor(a | 0xFFD890);
            for (int k = 0; k < 2; k++) {
                c.drawBitmap(winStripB, offNear - k * w, nearStripTop, stripPaint);
            }
            c.save();
            c.translate(w * 0.5f, horizon);
            c.scale(1f, 0.2f);
            glow(c, 0f, 0f, w * 0.45f, ((int) (lights * 0x58) << 24) | 0xFF9A5A);
            c.restore();
        } else if (lights > 0.02f) {
            long slot = (long) (sessionSeconds / 6.0);
            float ww = dp(2.4f);
            float wh = dp(3.2f);
            for (int i = 0; i < skyWinCount; i++) {
                // A few windows switch off and on every few seconds, so the far city is alive.
                if (((i * 2654435761L + slot * 40503L) >>> 9 & 7L) == 0L) {
                    continue;
                }
                paint.setColor(((int) (lights * 200) << 24) | (i % 3 == 0 ? 0xCFE2FF : 0xFFD890));
                for (int k = 0; k < 2; k++) {
                    float x = skyWinX[i] + offNear - k * w;
                    if (x > -ww && x < w) {
                        c.drawRect(x, skyWinY[i], x + ww, skyWinY[i] + wh, paint);
                    }
                }
            }
            // Light pollution: a sodium glow along the horizon over the far city.
            c.save();
            c.translate(w * 0.5f, horizon);
            c.scale(1f, 0.2f);
            glow(c, 0f, 0f, w * 0.45f, ((int) (lights * 0x58) << 24) | 0xFF9A5A);
            c.restore();
        }
    }

    private static float wrap(float v, float span) {
        float r = v % span;
        return r < 0f ? r + span : r;
    }

    /** Builds the two distant skyline silhouettes once per view size, from a fixed seed. */
    private void buildSkyline(float w, float h) {
        skylineBuiltW = w;
        skylineBuiltH = h;
        float base = h * HORIZON + dp(2f);
        farSkyline.rewind();
        nearSkyline.rewind();
        long s = 0x2545F4914F6CDD1DL;
        farSkyline.moveTo(0f, base);
        float x = 0f;
        while (x < w) {
            s = s * 6364136223846793005L + 1442695040888963407L;
            float bw = Math.min(w - x, dp(16f) + ((s >>> 33) & 0xFF) / 255f * dp(34f));
            float bh = h * (0.016f + ((s >>> 45) & 0xFF) / 255f * 0.046f);
            farSkyline.lineTo(x, base - bh);
            farSkyline.lineTo(x + bw, base - bh);
            x += Math.max(1f, bw);
        }
        farSkyline.lineTo(w, base);
        farSkyline.close();

        s = 0x5DEECE66DL;
        nearSkyline.moveTo(0f, base);
        x = 0f;
        skyWinCount = 0;
        while (x < w) {
            s = s * 6364136223846793005L + 1442695040888963407L;
            float bw = Math.min(w - x, dp(22f) + ((s >>> 33) & 0xFF) / 255f * dp(46f));
            int kind = (int) ((s >>> 25) & 7);
            float bh = kind == 0 ? h * 0.008f : h * (0.022f + ((s >>> 45) & 0xFF) / 255f * 0.068f);
            float top = base - bh;
            nearSkyline.lineTo(x, top);
            if (kind >= 6 && bw > dp(30f)) {
                // A set-back crown, and on some an antenna.
                float ext = bh * 0.35f;
                float cx = x + bw * 0.5f;
                nearSkyline.lineTo(x + bw * 0.22f, top);
                nearSkyline.lineTo(x + bw * 0.22f, top - ext);
                if (kind == 7) {
                    nearSkyline.lineTo(cx - dp(1.5f), top - ext);
                    nearSkyline.lineTo(cx - dp(1.5f), top - ext - dp(16f));
                    nearSkyline.lineTo(cx + dp(1.5f), top - ext - dp(16f));
                    nearSkyline.lineTo(cx + dp(1.5f), top - ext);
                }
                nearSkyline.lineTo(x + bw * 0.78f, top - ext);
                nearSkyline.lineTo(x + bw * 0.78f, top);
            }
            nearSkyline.lineTo(x + bw, top);
            if (bh > dp(16f) && bw > dp(14f)) {
                int n = 2 + (int) ((s >>> 20) & 3);
                for (int k = 0; k < n && skyWinCount < skyWinX.length; k++) {
                    s = s * 6364136223846793005L + 1442695040888963407L;
                    float fx0 = ((s >>> 33) & 0xFF) / 255f;
                    float fy0 = ((s >>> 45) & 0xFF) / 255f;
                    skyWinX[skyWinCount] = x + dp(4f) + fx0 * (bw - dp(10f));
                    skyWinY[skyWinCount] = top + dp(5f) + fy0 * (bh - dp(12f));
                    skyWinCount++;
                }
            }
            x += Math.max(1f, bw);
        }
        nearSkyline.lineTo(w, base);
        nearSkyline.close();
    }

    /* ---------------------------------------------------------------- storm ---------- */

    /** The front itself: low cloud running across the top of the sky, fast and dark. */
    private void drawStormSky(Canvas c, float w, float h) {
        double t = sessionSeconds;
        paint.setStyle(Paint.Style.FILL);
        int a = (int) (Math.min(1f, stormIntensity) * 170);
        for (int i = 0; i < 6; i++) {
            float span = w + dp(520f);
            float cx = (float) (((i * 353 + 40) + t * dp(52f + i * 9f)) % span) - dp(260f);
            float cy = h * (0.04f + (i % 3) * 0.055f);
            float sc = 1.1f + (i % 2) * 0.5f;
            paint.setColor((a << 24) | 0x1B2230);
            c.drawOval(cx - dp(150f) * sc, cy - dp(26f) * sc, cx + dp(150f) * sc, cy + dp(26f) * sc, paint);
            paint.setColor(((a * 3 / 4) << 24) | 0x2A3448);
            c.drawOval(cx - dp(70f) * sc, cy - dp(52f) * sc, cx + dp(80f) * sc, cy + dp(8f) * sc, paint);
        }
    }

    /**
     * Rain, the bolt, and the shield the rower is holding up with their own power. The shield dome
     * is the feedback that makes the storm a game rather than a cutscene: it visibly thickens while
     * you pull and thins the moment you ease off.
     */
    private void drawStormFront(Canvas c, float w, float h) {
        float v = Math.min(1f, stormIntensity);
        // This is the last thing drawn in the world pass, and both blocks below are conditional:
        // without this the shared paint could reach the HUD (and the photo bitmap) still in STROKE.
        paint.setStyle(Paint.Style.FILL);
        // Shield: a dome over the city, brighter the harder you are pulling.
        float dome = shield * v;
        if (dome > 0.04f) {
            float r = Math.max(dp(120f), gTw * 6.2f);
            paint.setStyle(Paint.Style.STROKE);
            for (int k = 0; k < 2; k++) {
                float rr = r * (1f + k * 0.07f);
                paint.setStrokeWidth(dp(k == 0 ? 3f : 1.4f));
                paint.setColor(((int) (dome * (k == 0 ? 150 : 80)) << 24) | 0x7FD8FF);
                c.drawArc(gCx - rr, gCy - rr * 0.92f, gCx + rr, gCy + rr * 0.92f, 190, 160, false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            // A pulse running around the rim while the shield is strong.
            float u = (float) ((sessionSeconds * 0.6) % 1.0);
            double ang = Math.toRadians(190 + 160 * u);
            paint.setColor(((int) (dome * 220) << 24) | 0xDFF3FF);
            c.drawCircle(gCx + (float) Math.cos(ang) * r, gCy + (float) Math.sin(ang) * r * 0.92f,
                    dp(4f), paint);
        }
        // Rain.
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(((int) (v * 120) << 24) | 0xC8DCF0);
        float len = dp(26f) * (0.5f + v);
        for (int i = 0; i < rainX.length; i++) {
            float x = rainX[i] * w;
            float y = rainY[i] * h;
            c.drawLine(x, y, x - len * 0.28f, y + len, paint);
        }
        // The bolt, redrawn each frame from the plot it hit so it stays on the tower as we pan.
        if (boltT > 0f) {
            project(boltPlotX, boltPlotY, height[boltPlotX][boltPlotY]);
            float tx = px;
            float ty = py;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(3.5f) * boltT);
            paint.setColor(((int) (Math.min(1f, boltT) * 255) << 24)
                    | (boltDeflected ? 0x7FD8FF : 0xFFF1C4));
            path.reset();
            path.moveTo(tx + boltJag[0] * dp(60f), 0);
            for (int i = 1; i < boltJag.length; i++) {
                float f = i / (float) (boltJag.length - 1);
                path.lineTo(tx + boltJag[i] * dp(46f) * (1f - f), ty * f);
            }
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            glow(c, tx, ty, dp(70f), ((int) (boltT * 0x99) << 24)
                    | (boltDeflected ? 0x7FD8FF : 0xFFC0A0));
        }
        paint.setStyle(Paint.Style.FILL);
    }

    private void addItem(int kind, int ref, float gx, float gy) {
        if (itemCount >= itemKind.length) {
            return;
        }
        itemKind[itemCount] = kind;
        itemRef[itemCount] = ref;
        // Small things sort a touch forward so a walker at a tower's foot is not swallowed by it.
        itemDepth[itemCount] = depth(gx, gy) + (kind == K_RESIDENT ? 0.3f
                : kind == K_CAR ? 0.1f : kind == K_CARGO ? 0.04f : 0f);
        itemCount++;
    }

    private void drawGround(Canvas c, float tod, boolean forPhoto) {
        paint.setStyle(Paint.Style.FILL);
        // 3.25: every district is a slab with a visible edge, so the city stands on the land like a
        // model rather than being painted onto it. Sides first, then all the tops over them, so a
        // neighbouring slab's side can never land on a top.
        int sideLit = blend(0xFF222A3A, 0xFF5A6068, tod);
        int sideDark = blend(0xFF131925, 0xFF3A3F46, tod);
        slabSides(c, -0.6f, -0.6f, GRID - 0.4f, GRID - 0.4f, sideLit, sideDark);
        slabSides(c, GRID - 0.4f, 1.2f, 6.2f, 2.8f, sideLit, sideDark);
        if (parkOpen) {
            slabSides(c, -2.2f, -0.6f, -0.6f, GRID - 0.4f, blend(0xFF1A1610, 0xFF6A5638, tod),
                    blend(0xFF100D09, 0xFF4A3C26, tod));
        }
        if (bridgeOpen) {
            slabSides(c, minX, GRID - 0.4f, maxX, 6.4f, blend(0xFF0A1420, 0xFF2E5A80, tod),
                    blend(0xFF060C14, 0xFF1E3E5C, tod));
        }

        // The city block: pavement, a grid of streets with centre dashes, and a kerb.
        plate(c, -0.6f, -0.6f, GRID - 0.4f, GRID - 0.4f, blend(0xFF1C2635, 0xFF7A7F86, tod));
        int road = blend(0xFF0D121B, 0xFF3A4048, tod);
        for (int k = 0; k <= GRID; k++) {
            float r0 = k - 0.6f;
            float r1 = k - 0.4f;
            plate(c, r0, -0.6f, r1, GRID - 0.4f, road);
            plate(c, -0.6f, r0, GRID - 0.4f, r1, road);
        }
        paint.setStrokeWidth(Math.max(dp(1f), gTw * 0.014f));
        paint.setColor(blend(0x66B09A60, 0xAAF0E2B0, tod));
        for (int k = 0; k <= GRID; k++) {
            float r = k - 0.5f;
            for (int j = 0; j < GRID; j++) {
                project(r, j - 0.18f, 0f);
                float ax = px;
                float ay = py;
                project(r, j + 0.18f, 0f);
                c.drawLine(ax, ay, px, py, paint);
                project(j - 0.18f, r, 0f);
                ax = px;
                ay = py;
                project(j + 0.18f, r, 0f);
                c.drawLine(ax, ay, px, py, paint);
            }
        }
        kerb(c, -0.6f, -0.6f, GRID - 0.4f, GRID - 0.4f, blend(0xFF2E3A4C, 0xFFB4B8BE, tod));

        // The plaza where the weekly landmark goes up: paving, a border and a compass of rings.
        plate(c, GRID - 0.4f, 1.2f, 6.2f, 2.8f, blend(0xFF222A38, 0xFF8C8F96, tod));
        kerb(c, GRID - 0.3f, 1.3f, 6.1f, 2.7f, blend(0xFF2E3848, 0xFFA8AAB0, tod));
        ellipse(c, PLAZA_X, PLAZA_Y, 0.76f, blend(0xFF1C2230, 0xFF7E8188, tod));
        ellipse(c, PLAZA_X, PLAZA_Y, 0.62f, blend(0xFF283040, 0xFF9A9CA4, tod));
        paint.setStrokeWidth(Math.max(dp(1f), gTw * 0.012f));
        paint.setColor(blend(0xFF323A4A, 0xFFB4B6BC, tod));
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4 + Math.PI / 8;
            project(PLAZA_X + (float) Math.cos(a) * 0.62f, PLAZA_Y + (float) Math.sin(a) * 0.62f, 0f);
            float ax = px;
            float ay = py;
            project(PLAZA_X + (float) Math.cos(a) * 0.76f, PLAZA_Y + (float) Math.sin(a) * 0.76f, 0f);
            c.drawLine(ax, ay, px, py, paint);
        }
        kerb(c, GRID - 0.4f, 1.2f, 6.2f, 2.8f, blend(0xFF2E3A4C, 0xFFB4B8BE, tod));

        // 3.26: the crane's own yard on the bare ground between the plaza and the river - packed
        // gravel, a kerb, and the pick-up square marked out in hazard yellow.
        plate(c, 4.72f, 2.95f, 6.25f, 4.5f, blend(0xFF1E1C1A, 0xFF7A715E, tod));
        kerb(c, 4.72f, 2.95f, 6.25f, 4.5f, blend(0xFF2E3440, 0xFFA8A090, tod));
        quadPath(YARD_X - 0.46f, YARD_Y - 0.46f, YARD_X + 0.46f, YARD_Y + 0.46f, 0f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1.5f), gTw * 0.035f));
        paint.setColor(0xAAF0B132);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);

        if (parkOpen) {
            plate(c, -2.2f, -0.6f, -0.6f, GRID - 0.4f, blend(0xFF10261A, 0xFF4E8A4A, tod));
            // Mown stripes across the lawn.
            int stripe = blend(0xFF132C1E, 0xFF5A9654, tod);
            for (int k = 0; k < 6; k++) {
                float y0 = -0.6f + k * 0.87f;
                plate(c, -2.2f, y0, -0.6f, y0 + 0.43f, stripe);
            }
            plate(c, -1.2f, -0.6f, -1.0f, GRID - 0.4f, blend(0xFF3A3526, 0xFFC9B98A, tod));
            ellipse(c, -1.7f, 2.1f, 0.42f * Math.max(0.2f, parkReveal), blend(0xFF2A2E36, 0xFFA8A49A, tod));
            ellipse(c, -1.7f, 2.1f, 0.34f * Math.max(0.2f, parkReveal), blend(0xFF0E2238, 0xFF4C8FC4, tod));
            kerb(c, -2.2f, -0.6f, -0.6f, GRID - 0.4f, blend(0xFF1E3424, 0xFF7AAE6A, tod));
        } else if (!forPhoto) {
            // Staked out: a faint lot under the outline.
            plate(c, -2.2f, -0.6f, -0.6f, GRID - 0.4f, 0x10E6EDF7);
            outline(c, -2.2f, -0.6f, -0.6f, GRID - 0.4f);
            project(-1.4f, 2f, 0f);
            bold(c, "PARK", px, py, 11f, 0x88E6EDF7, Paint.Align.CENTER);
            label(c, "AT " + PARK_AT + " BLOCKS", px, py + dp(13f), 8.5f, 0x88E6EDF7, Paint.Align.CENTER);
        }

        if (bridgeOpen) {
            plate(c, minX, GRID - 0.4f, maxX, 5.8f, blend(0xFF0A1A2C, 0xFF3F7FB8, tod));
            // Deeper water down the middle of the channel.
            plate(c, minX, 4.95f, maxX, 5.45f, blend(0xFF08152A, 0xFF346EA6, tod));
            plate(c, minX, 5.8f, maxX, 6.4f, blend(0xFF13241A, 0xFF5B7F4C, tod));
            // Embankments: a pale stone edge on both banks.
            int bank = blend(0xFF2A3444, 0xFFB8B4A8, tod);
            plate(c, minX, GRID - 0.4f, maxX, GRID - 0.32f, bank);
            plate(c, minX, 5.72f, maxX, 5.8f, bank);
            // At night the lit city lies on the water as broken gold streaks under each tower row.
            float lamps = Math.max(0f, Math.min(1f, (0.5f - tod) * 4f));
            if (lamps > 0.02f) {
                paint.setStrokeWidth(Math.max(dp(1.5f), gTw * 0.03f));
                for (int gx = 0; gx < GRID; gx++) {
                    if (height[gx][GRID - 1] <= 0) {
                        continue;
                    }
                    for (int k = 0; k < 3; k++) {
                        float shim = (float) Math.sin(sessionSeconds * 2.1 + gx * 1.3 + k * 2.0) * 0.06f;
                        float yy = 4.72f + k * 0.16f;
                        paint.setColor(((int) (lamps * (150 - k * 40)) << 24) | 0xFFD890);
                        project(gx - 0.22f + shim, yy, 0f);
                        float ax = px;
                        float ay = py;
                        project(gx + 0.22f - shim - k * 0.05f, yy, 0f);
                        c.drawLine(ax, ay, px, py, paint);
                    }
                }
            }
            // Ripples drifting downstream.
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(tod > 0.4f ? 0x66FFFFFF : 0x33BFD9EE);
            float span = (maxX - minX) - 0.35f;
            for (int i = 0; i < 10; i++) {
                float x = minX + (float) ((i * 0.83 + sessionSeconds * 0.15) % span);
                float y = 4.75f + (i % 4) * 0.28f;
                project(x, y, 0f);
                float x0 = px;
                float y0 = py;
                project(x + 0.3f, y, 0f);
                c.drawLine(x0, y0, px, py, paint);
            }
        } else if (!forPhoto) {
            outline(c, -0.6f, GRID - 0.4f, maxX, 5.8f);
            project(BRIDGE_X, 5.2f, 0f);
            bold(c, "RIVER AND BRIDGE", px, py, 11f, 0x88E6EDF7, Paint.Align.CENTER);
            label(c, "AT " + BRIDGE_AT + " BLOCKS", px, py + dp(13f), 8.5f, 0x88E6EDF7, Paint.Align.CENTER);
        }
        drawGroundLight(c, tod);
    }

    /**
     * Light on the ground, after every top and before anything that stands up. By day each tower
     * throws a soft shadow away from the light (it comes from the right, like the faces' shading);
     * after dark, pools of warm light gather at the foot of every lit tower and under each lamp.
     */
    private void drawGroundLight(Canvas c, float tod) {
        paint.setStyle(Paint.Style.FILL);
        int shadowA = (int) (0x14 + 0x3C * tod);
        paint.setColor(shadowA << 24);
        for (int idx = 0; idx < GRID * GRID; idx++) {
            int gx = idx % GRID;
            int gy = idx / GRID;
            int floors = height[gx][gy];
            if (floors <= 0) {
                continue;
            }
            project(gx, gy, 0f);
            float bx = px;
            float by = py;
            float len = Math.min(floors * gBh * 0.45f, gTw * 2.6f);
            float dx = -len;
            float dy = len * 0.32f;
            // The convex hull of the footprint and its offset copy: convex paths are the cheap ones.
            path.reset();
            path.moveTo(bx + gTw, by);
            path.lineTo(bx, by - gTh);
            path.lineTo(bx + dx, by - gTh + dy);
            path.lineTo(bx - gTw + dx, by + dy);
            path.lineTo(bx + dx, by + gTh + dy);
            path.lineTo(bx, by + gTh);
            path.close();
            c.drawPath(path, paint);
        }
        float lampOn = lampLevel(tod);
        for (int idx = 0; idx < GRID * GRID; idx++) {
            int gx = idx % GRID;
            int gy = idx / GRID;
            int floors = height[gx][gy];
            if (floors <= 0) {
                continue;
            }
            float on = lightsOn(idx, tod);
            if (on <= 0.05f) {
                continue;
            }
            // Brighter under taller, busier towers: what spills out of the windows lands here.
            float a = on * (0.45f + 0.55f * litShare) * Math.min(1f, 0.4f + floors / 8f);
            project(gx, gy, 0f);
            groundPool(c, px, py, gTw * 1.45f, ((int) (a * 0x70) << 24) | 0xFFC878);
        }
        if (lampOn > 0.02f) {
            int col = ((int) (lampOn * 0x80) << 24) | 0xFFE2A0;
            for (int i = 0; i < STREET_LAMP_X.length; i++) {
                project(STREET_LAMP_X[i], STREET_LAMP_Y[i], 0f);
                groundPool(c, px + gTw * 0.14f, py, gTw * 0.62f, col);
            }
            if (parkOpen && parkReveal >= 0.5f) {
                for (int i = 0; i < LAMP_Y.length; i++) {
                    project(-0.95f, LAMP_Y[i], 0f);
                    groundPool(c, px + gTw * 0.14f, py, gTw * 0.62f, col);
                }
            }
        }
    }

    /** A glow squashed into the ground plane. */
    private void groundPool(Canvas c, float x, float y, float r, int argb) {
        c.save();
        c.translate(x, y);
        c.scale(1f, 0.52f);
        glow(c, 0f, 0f, r, argb);
        c.restore();
    }

    /** How far a tower's night lights are on: staggered so they come on tower by tower at dusk. */
    private float lightsOn(int seedIdx, float tod) {
        float night = 1f - tod;
        float stagger = ((seedIdx * 37) % 25) / 25f;
        return Math.max(0f, Math.min(1f, (night - 0.35f - stagger * 0.25f) * 5f));
    }

    /**
     * The visible edges of a district's slab: each side quad drops {@link #SLAB} below the ground.
     * Back sides are drawn too but the slab's own top covers them.
     */
    private void slabSides(Canvas c, float x0, float y0, float x1, float y1, int lit, int dark) {
        project((x0 + x1) / 2f, (y0 + y1) / 2f, 0f);
        float cx = px;
        for (int e = 0; e < 4; e++) {
            float ax = e == 0 || e == 3 ? x0 : x1;
            float ay = e < 2 ? y0 : y1;
            float bx = e == 0 || e == 1 ? x1 : x0;
            float by = e == 0 ? y0 : e == 1 ? y1 : e == 2 ? y1 : y0;
            path.reset();
            project(ax, ay, 0f);
            path.moveTo(px, py);
            float mx = px;
            project(bx, by, 0f);
            path.lineTo(px, py);
            mx = (mx + px) / 2f;
            project(bx, by, -SLAB);
            path.lineTo(px, py);
            project(ax, ay, -SLAB);
            path.lineTo(px, py);
            path.close();
            // Faces turned toward the light (on the right) are the lighter of the two.
            paint.setColor(mx > cx ? lit : dark);
            c.drawPath(path, paint);
        }
    }

    /** A pale kerb line round a district's edge. */
    private void kerb(Canvas c, float x0, float y0, float x1, float y1, int color) {
        quadPath(x0, y0, x1, y1, 0f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1.5f), gTw * 0.03f));
        paint.setColor(color);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void plate(Canvas c, float x0, float y0, float x1, float y1, int color) {
        quadPath(x0, y0, x1, y1, 0f);
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void outline(Canvas c, float x0, float y0, float x1, float y1) {
        quadPath(x0, y0, x1, y1, 0f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.5f));
        paint.setColor(0x44E6EDF7);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void quadPath(float x0, float y0, float x1, float y1, float z) {
        path.reset();
        project(x0, y0, z);
        path.moveTo(px, py);
        project(x1, y0, z);
        path.lineTo(px, py);
        project(x1, y1, z);
        path.lineTo(px, py);
        project(x0, y1, z);
        path.lineTo(px, py);
        path.close();
    }

    /** A flat circle on the ground, drawn in the rotating plane so it turns with the city. */
    private void ellipse(Canvas c, float gx, float gy, float r, int color) {
        path.reset();
        for (int k = 0; k < 14; k++) {
            double a = k * Math.PI * 2 / 14;
            project(gx + (float) Math.cos(a) * r, gy + (float) Math.sin(a) * r, 0f);
            if (k == 0) {
                path.moveTo(px, py);
            } else {
                path.lineTo(px, py);
            }
        }
        path.close();
        paint.setColor(color);
        c.drawPath(path, paint);
    }

    private void drawTree(Canvas c, int i, float tod) {
        float grow = i < PARK_TREES ? parkReveal : bridgeReveal;
        // Staggered so the park fills in tree by tree.
        float g = Math.max(0f, Math.min(1f, grow * 1.6f - (i % PARK_TREES) * 0.1f));
        if (g <= 0f) {
            return;
        }
        project(TREE_X[i], TREE_Y[i], 0f);
        float s = gTw * g;
        float sway = (float) Math.sin(sessionSeconds * 1.3 + i) * s * 0.03f;
        paint.setStyle(Paint.Style.FILL);
        // Contact shadow, then a trunk shaded on its left, then a canopy of three clumps lit from
        // the right like the towers, with a highlight on the lit crown.
        paint.setColor(0x38000000);
        c.drawOval(px - s * 0.26f, py - s * 0.07f, px + s * 0.22f, py + s * 0.07f, paint);
        int bark = blend(0xFF2A1E14, 0xFF6B4A2E, tod);
        paint.setColor(bark);
        c.drawRect(px - s * 0.05f, py - s * 0.34f, px + s * 0.05f, py, paint);
        paint.setColor(blend(bark, 0xFF000000, 0.35f));
        c.drawRect(px - s * 0.05f, py - s * 0.34f, px - s * 0.01f, py, paint);
        int leaf = blend(0xFF12301C, (i % 2 == 0) ? 0xFF4FA048 : 0xFF6BB45A, tod);
        paint.setColor(blend(leaf, 0xFF000000, 0.32f));
        c.drawCircle(px + sway - s * 0.1f, py - s * 0.41f, s * 0.17f, paint);
        paint.setColor(leaf);
        c.drawCircle(px + sway + s * 0.09f, py - s * 0.43f, s * 0.17f, paint);
        c.drawCircle(px + sway, py - s * 0.56f, s * 0.19f, paint);
        paint.setColor(blend(leaf, 0xFFFFFFFF, 0.2f));
        c.drawCircle(px + sway + s * 0.07f, py - s * 0.62f, s * 0.1f, paint);
    }

    private void drawLamp(Canvas c, int i, float tod) {
        if (parkReveal < 0.5f) {
            return;
        }
        project(-0.95f, LAMP_Y[i], 0f);
        lampPost(c, px, py, gTw, lampLevel(tod));
    }

    private void drawStreetLamp(Canvas c, int i, float tod) {
        project(STREET_LAMP_X[i], STREET_LAMP_Y[i], 0f);
        lampPost(c, px, py, gTw, lampLevel(tod));
    }

    /** 0 by day, 1 at night, easing through dusk. */
    private static float lampLevel(float tod) {
        return Math.max(0f, Math.min(1f, (0.5f - tod) * 6f));
    }

    /** A street lamp: base, pole, arm and a hooded lantern that glows after dusk. */
    private void lampPost(Canvas c, float x, float y, float s, float on) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x40000000);
        c.drawOval(x - s * 0.08f, y - s * 0.03f, x + s * 0.08f, y + s * 0.03f, paint);
        paint.setColor(0xFF2A3446);
        c.drawRect(x - s * 0.022f, y - s * 0.6f, x + s * 0.022f, y, paint);
        c.drawRect(x - s * 0.045f, y - s * 0.08f, x + s * 0.045f, y, paint);
        c.drawRect(x, y - s * 0.6f, x + s * 0.14f, y - s * 0.575f, paint);
        paint.setColor(0xFF4A5668);
        c.drawRect(x + s * 0.005f, y - s * 0.6f, x + s * 0.022f, y - s * 0.08f, paint);
        float hx = x + s * 0.14f;
        float hy = y - s * 0.565f;
        if (on > 0.02f) {
            glow(c, hx, hy + s * 0.03f, s * 0.42f, ((int) (on * 0x70) << 24) | 0xFFE6A8);
        }
        paint.setColor(blend(0xFF9AA5B1, 0xFFFFF1C4, on));
        c.drawCircle(hx, hy + s * 0.03f, s * 0.035f, paint);
        paint.setColor(0xFF1E2634);
        c.drawRect(hx - s * 0.055f, hy - s * 0.02f, hx + s * 0.055f, hy + s * 0.012f, paint);
    }

    private void drawFountain(Canvas c, float tod) {
        if (parkReveal < 0.6f) {
            return;
        }
        project(-1.7f, 2.1f, 0f);
        float s = gTw;
        paint.setColor(blend(0xFF3A4052, 0xFFB9BCC4, tod));
        c.drawRect(px - s * 0.06f, py - s * 0.18f, px + s * 0.06f, py, paint);
        // Jets arc up and fall back into the pond.
        paint.setColor(tod > 0.4f ? 0xCCE9F4FF : 0x99BFD9EE);
        double t = sessionSeconds;
        for (int k = 0; k < 10; k++) {
            float life = (float) ((t * 0.9 + k * 0.1) % 1.0);
            float dir = (k % 2 == 0 ? 1f : -1f) * (0.3f + (k % 5) * 0.08f);
            float x = px + dir * s * 0.45f * life;
            float y = py - s * 0.2f - s * 0.55f * (life * (1 - life)) * 4f * 0.5f;
            c.drawCircle(x, y, s * 0.028f, paint);
        }
        if (tod < 0.45f) {
            glow(c, px, py - s * 0.25f, s * 0.5f, 0x3380C8FF);
        }
    }

    private void drawBridge(Canvas c, float tod) {
        float g = bridgeReveal;
        float x0 = BRIDGE_X - 0.26f;
        float x1 = BRIDGE_X + 0.26f;
        float y0 = GRID - 0.55f;
        float y1 = 5.95f;
        float deck = 0.18f;
        // Deck.
        quadPath(x0, y0, x1, y1, deck);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(0xFF2A303C, 0xFF8D939E, tod));
        c.drawPath(path, paint);
        // Pylons, rising in as the bridge opens.
        float top = deck + 1.6f * g;
        paint.setStrokeWidth(Math.max(dp(2f), gTw * 0.05f));
        paint.setColor(blend(0xFF5A2E2A, 0xFFC0503E, tod));
        for (int side = 0; side < 2; side++) {
            float sx = side == 0 ? x0 : x1;
            for (int p = 0; p < 2; p++) {
                float sy = p == 0 ? 4.85f : 5.55f;
                project(sx, sy, 0f);
                float bx = px;
                float by = py;
                project(sx, sy, top);
                c.drawLine(bx, by, px, py, paint);
            }
        }
        // Cables: pylon tops to the deck ends and a sag between the pylons, bulbs along them at night.
        paint.setStrokeWidth(dp(1.2f));
        boolean night = tod < 0.45f;
        for (int side = 0; side < 2; side++) {
            float sx = side == 0 ? x0 : x1;
            paint.setColor(blend(0xFF6A3A34, 0xFFD8705C, tod));
            project(sx, y0, deck);
            float ax = px;
            float ay = py;
            project(sx, 4.85f, top);
            float bx = px;
            float by = py;
            project(sx, 5.55f, top);
            float cx2 = px;
            float cy2 = py;
            project(sx, y1, deck);
            float dx = px;
            float dy = py;
            project(sx, 5.2f, deck + 0.35f * g);
            float mx = px;
            float my = py;
            c.drawLine(ax, ay, bx, by, paint);
            c.drawLine(cx2, cy2, dx, dy, paint);
            paint.setStyle(Paint.Style.STROKE);
            path.reset();
            path.moveTo(bx, by);
            path.quadTo(2 * mx - (bx + cx2) / 2f, 2 * my - (by + cy2) / 2f, cx2, cy2);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            if (night && g >= 1f) {
                paint.setColor(0xFFFFE6A8);
                for (int k = 0; k <= 6; k++) {
                    float u = k / 6f;
                    // Point on the quadratic sag.
                    float qx = (1 - u) * (1 - u) * bx + 2 * (1 - u) * u * (2 * mx - (bx + cx2) / 2f)
                            + u * u * cx2;
                    float qy = (1 - u) * (1 - u) * by + 2 * (1 - u) * u * (2 * my - (by + cy2) / 2f)
                            + u * u * cy2;
                    c.drawCircle(qx, qy, dp(1.8f), paint);
                }
            }
        }
        // Traffic both ways.
        if (g >= 1f) {
            for (int k = 0; k < 3; k++) {
                float u = (float) ((sessionSeconds * 0.11 + k * 0.37) % 1.0);
                boolean north = k % 2 == 0;
                float cy3 = north ? y0 + u * (y1 - y0) : y1 - u * (y1 - y0);
                project(north ? BRIDGE_X + 0.1f : BRIDGE_X - 0.1f, cy3, deck + 0.05f);
                float s = gTw * 0.08f;
                paint.setColor(SHIRTS[(k * 3) % SHIRTS.length]);
                c.drawRoundRect(px - s * 1.3f, py - s, px + s * 1.3f, py + s * 0.4f, s * 0.4f, s * 0.4f,
                        paint);
                if (night) {
                    glow(c, px, py, gTw * 0.18f, 0x55FFF1C4);
                }
            }
        }
    }

    /** The rower's own shell on the river: it covers the metres rowed and the oars follow the stroke. */
    private void drawShell(Canvas c, float tod) {
        float y = 5.35f;
        project(shellX - 0.28f, y, 0f);
        float ax = px;
        float ay = py;
        project(shellX + 0.28f, y, 0f);
        float bx = px;
        float by = py;
        float mx = (ax + bx) / 2f;
        float my = (ay + by) / 2f;
        // Wake.
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(0x55FFFFFF);
        c.drawLine(ax, ay, ax - (bx - ax) * 0.6f, ay - (by - ay) * 0.6f + dp(2f), paint);
        paint.setStrokeWidth(Math.max(dp(2.5f), gTw * 0.06f));
        paint.setColor(tod > 0.4f ? 0xFFF4F1E8 : 0xFFB9BCC4);
        c.drawLine(ax, ay, bx, by, paint);
        // Oars sweep with the real stroke: back at the catch, through at the finish.
        float sweep = (strokePhase() - 0.5f) * 0.22f;
        paint.setStrokeWidth(dp(1.3f));
        paint.setColor(0xFFE0B060);
        project(shellX + sweep, y - 0.24f, 0f);
        c.drawLine(mx, my, px, py, paint);
        project(shellX + sweep, y + 0.24f, 0f);
        c.drawLine(mx, my, px, py, paint);
        paint.setColor(0xFFE0582E);
        c.drawCircle(mx, my - gTw * 0.05f, gTw * 0.045f, paint);
    }

    private static boolean onBridge(Resident r) {
        return Math.abs(r.x - BRIDGE_X) < 0.3f && r.y > GRID - 0.55f && r.y < 5.95f;
    }

    private void drawResident(Canvas c, Resident r) {
        project(r.x, r.y, bridgeOpen && onBridge(r) ? 0.18f : 0f);
        float s = gTw * 0.1f;
        float x = px;
        float y = py;
        boolean moving = r.wait <= 0f;
        float swing = moving ? (float) Math.sin(r.phase) * s * 0.35f : 0f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2A2F3A);
        c.drawRect(x - s * 0.35f + swing, y - s * 1.2f, x - s * 0.05f + swing, y, paint);
        c.drawRect(x + s * 0.05f - swing, y - s * 1.2f, x + s * 0.35f - swing, y, paint);
        paint.setColor(r.shirt);
        c.drawRect(x - s * 0.45f, y - s * 2.4f, x + s * 0.45f, y - s * 1.1f, paint);
        paint.setColor(r.skin);
        c.drawCircle(x, y - s * 2.85f, s * 0.42f, paint);
        if (r.kind == R_MOVER) {
            // Carrying a box overhead.
            float bob = moving ? Math.abs((float) Math.sin(r.phase)) * s * 0.2f : 0f;
            paint.setColor(0xFFC89B62);
            c.drawRect(x - s * 0.6f, y - s * 4.4f - bob, x + s * 0.6f, y - s * 3.35f - bob, paint);
            paint.setColor(0xFF8A6238);
            c.drawRect(x - s * 0.6f, y - s * 3.95f - bob, x + s * 0.6f, y - s * 3.8f - bob, paint);
        } else if (r.kind == R_PETITION) {
            // A placard waved over the head, and the ask spelled out above it.
            float wave = (float) Math.sin(sessionSeconds * 3.2) * 0.22f;
            c.save();
            c.rotate(wave * 24f, x, y - s * 2.6f);
            paint.setColor(0xFF8A6238);
            c.drawRect(x - s * 0.08f, y - s * 4.6f, x + s * 0.08f, y - s * 2.2f, paint);
            paint.setColor(r.shirt);
            c.drawRect(x - s * 1.05f, y - s * 6.1f, x + s * 1.05f, y - s * 4.4f, paint);
            paint.setColor(0x66FFFFFF);
            c.drawRect(x - s * 0.8f, y - s * 5.7f, x + s * 0.8f, y - s * 5.45f, paint);
            c.drawRect(x - s * 0.8f, y - s * 5.2f, x + s * 0.35f, y - s * 4.95f, paint);
            c.restore();
            if (requestOpen) {
                int left = Math.max(0, requestNeed - (placedThisSession - requestBase));
                bold(c, CIVIC_NAMES[requestKind] + "  " + left, x, y - s * 7.2f, 9f,
                        CIVIC_COLORS[requestKind], Paint.Align.CENTER);
            }
        }
    }

    /* ---------------------------------------------------------------- landmark ---------- */

    private void drawLandmark(Canvas c, float tod) {
        project(PLAZA_X, PLAZA_Y, 0f);
        float bx = px;
        float by = py;
        float s = gTw;
        float H = s * LANDMARK_H[landmarkKind];
        float f = landmarkFraction();
        boolean night = tod < 0.45f;
        // Plinth, always there: the site is staked out from the first day of the week.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(0xFF3A3F4C, 0xFFB0B3BC, tod));
        c.drawRect(bx - s * 0.55f, by - s * 0.12f, bx + s * 0.55f, by + s * 0.06f, paint);
        float builtTop = by - s * 0.12f - (H - s * 0.12f) * f;
        if (f > 0f) {
            c.save();
            c.clipRect(bx - s * 2.6f, builtTop, bx + s * 2.6f, by + s * 0.2f);
            switch (landmarkKind) {
                case 0:
                    drawClockTower(c, bx, by, s, H, tod, night);
                    break;
                case 1:
                    drawFerrisWheel(c, bx, by, s, H, tod, night);
                    break;
                case 2:
                    drawLighthouse(c, bx, by, s, H, tod, night);
                    break;
                default:
                    drawObservatory(c, bx, by, s, H, tod, night);
                    break;
            }
            c.restore();
        }
        if (!landmarkDone) {
            // Scaffolding over the part still to build, with a work light at the build line.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.2f));
            paint.setColor(0x99F0B132);
            float half = s * (landmarkKind == 1 ? 0.9f : 0.5f);
            c.drawLine(bx - half, builtTop, bx - half, by - H, paint);
            c.drawLine(bx + half, builtTop, bx + half, by - H, paint);
            for (float yy = builtTop; yy > by - H; yy -= s * 0.35f) {
                c.drawLine(bx - half, yy, bx + half, yy, paint);
                c.drawLine(bx - half, yy, bx + half, Math.max(by - H, yy - s * 0.35f), paint);
            }
            paint.setStyle(Paint.Style.FILL);
            boolean blink = ((int) (sessionSeconds * 2)) % 2 == 0;
            paint.setColor(blink ? 0xFFFFD24A : 0x66FFD24A);
            c.drawCircle(bx + half, builtTop, dp(3f), paint);
        } else if (night) {
            glow(c, bx, by - H * 0.5f, s * 1.6f, 0x33FFE6A8);
        }
    }

    private void drawClockTower(Canvas c, float bx, float by, float s, float H, float tod, boolean night) {
        float bodyTop = by - H * 0.72f;
        paint.setColor(blend(0xFF4A4034, 0xFFB9A58A, tod));
        c.drawRect(bx - s * 0.32f, bodyTop, bx, by - s * 0.12f, paint);
        paint.setColor(blend(0xFF3A3228, 0xFF9C8A70, tod));
        c.drawRect(bx, bodyTop, bx + s * 0.32f, by - s * 0.12f, paint);
        path.reset();
        path.moveTo(bx - s * 0.42f, bodyTop);
        path.lineTo(bx + s * 0.42f, bodyTop);
        path.lineTo(bx, by - H);
        path.close();
        paint.setColor(blend(0xFF28324A, 0xFF5E6E8C, tod));
        c.drawPath(path, paint);
        float fy = by - H * 0.6f;
        float r = s * 0.24f;
        if (night) {
            glow(c, bx, fy, r * 2.2f, 0x66FFF1C4);
        }
        paint.setColor(night ? 0xFFFFF1C4 : 0xFFF4EEDC);
        c.drawCircle(bx, fy, r, paint);
        // The real time of day.
        paint.setColor(0xFF20242C);
        paint.setStrokeWidth(Math.max(dp(1.5f), r * 0.12f));
        c.drawLine(bx, fy, bx + (float) Math.sin(hourAngle) * r * 0.55f,
                fy - (float) Math.cos(hourAngle) * r * 0.55f, paint);
        paint.setStrokeWidth(Math.max(dp(1f), r * 0.07f));
        c.drawLine(bx, fy, bx + (float) Math.sin(minuteAngle) * r * 0.85f,
                fy - (float) Math.cos(minuteAngle) * r * 0.85f, paint);
    }

    private void drawFerrisWheel(Canvas c, float bx, float by, float s, float H, float tod, boolean night) {
        float R = H * 0.45f;
        float hubY = by - H + R;
        paint.setStrokeWidth(Math.max(dp(2f), s * 0.06f));
        paint.setColor(blend(0xFF3A4052, 0xFFB9BCC4, tod));
        c.drawLine(bx - s * 0.7f, by - s * 0.1f, bx, hubY, paint);
        c.drawLine(bx + s * 0.7f, by - s * 0.1f, bx, hubY, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1.5f), s * 0.04f));
        paint.setColor(blend(0xFF6A5A8A, 0xFFE06BA8, tod));
        c.drawCircle(bx, hubY, R, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeWidth(dp(1f));
        for (int k = 0; k < 10; k++) {
            double a = wheelAngle + k * Math.PI * 2 / 10;
            float ex = bx + (float) Math.cos(a) * R;
            float ey = hubY + (float) Math.sin(a) * R;
            paint.setColor(blend(0xFF4A4A5A, 0xFFDDDDE4, tod));
            c.drawLine(bx, hubY, ex, ey, paint);
            // Cabins hang below the rim.
            int col = SHIRTS[k % SHIRTS.length];
            paint.setColor(col);
            c.drawRoundRect(ex - s * 0.1f, ey, ex + s * 0.1f, ey + s * 0.16f, s * 0.04f, s * 0.04f, paint);
            if (night && landmarkDone) {
                paint.setColor(k % 2 == 0 ? 0xFFFFE6A8 : 0xFFFF7AA8);
                c.drawCircle(ex, ey, dp(2.2f), paint);
            }
        }
        paint.setColor(0xFF9AA5B1);
        c.drawCircle(bx, hubY, s * 0.08f, paint);
    }

    private void drawLighthouse(Canvas c, float bx, float by, float s, float H, float tod, boolean night) {
        float base = by - s * 0.12f;
        float towerTop = by - H * 0.78f;
        int bands = 5;
        for (int k = 0; k < bands; k++) {
            float t0 = k / (float) bands;
            float t1 = (k + 1) / (float) bands;
            float y0 = base + (towerTop - base) * t0;
            float y1 = base + (towerTop - base) * t1;
            float w0 = s * (0.36f - 0.14f * t0);
            float w1 = s * (0.36f - 0.14f * t1);
            path.reset();
            path.moveTo(bx - w0, y0);
            path.lineTo(bx + w0, y0);
            path.lineTo(bx + w1, y1);
            path.lineTo(bx - w1, y1);
            path.close();
            paint.setColor(k % 2 == 0 ? blend(0xFF5A2A26, 0xFFD2463A, tod) : blend(0xFF5A5C64, 0xFFF4F1E8, tod));
            c.drawPath(path, paint);
        }
        paint.setColor(0xFF2A3446);
        c.drawRect(bx - s * 0.3f, towerTop - s * 0.05f, bx + s * 0.3f, towerTop + s * 0.03f, paint);
        boolean lit = night && landmarkDone;
        paint.setColor(lit ? 0xFFFFF1C4 : 0xFF9FC4DA);
        c.drawRect(bx - s * 0.17f, towerTop - s * 0.34f, bx + s * 0.17f, towerTop - s * 0.05f, paint);
        path.reset();
        path.moveTo(bx - s * 0.24f, towerTop - s * 0.34f);
        path.lineTo(bx + s * 0.24f, towerTop - s * 0.34f);
        path.lineTo(bx, by - H);
        path.close();
        paint.setColor(0xFF2A3446);
        c.drawPath(path, paint);
        if (lit) {
            // A sweeping beam: its apparent length follows the turn of the lamp.
            float ly = towerTop - s * 0.2f;
            float reach = (float) Math.cos(beamAngle) * s * 5f;
            path.reset();
            path.moveTo(bx, ly);
            path.lineTo(bx + reach, ly - s * 0.35f);
            path.lineTo(bx + reach, ly + s * 0.35f);
            path.close();
            paint.setColor(0x33FFF1C4);
            c.drawPath(path, paint);
            glow(c, bx, ly, s * 0.7f, 0x88FFF1C4);
        }
    }

    private void drawObservatory(Canvas c, float bx, float by, float s, float H, float tod, boolean night) {
        float base = by - s * 0.12f;
        float drumTop = by - H * 0.6f;
        float r = s * 0.62f;
        paint.setColor(blend(0xFF3A3F4C, 0xFFD8D4CC, tod));
        c.drawRect(bx - r, drumTop, bx, base, paint);
        paint.setColor(blend(0xFF2E323C, 0xFFB5B0A6, tod));
        c.drawRect(bx, drumTop, bx + r, base, paint);
        paint.setColor(blend(0xFF4A5060, 0xFFE9EEF5, tod));
        c.drawArc(bx - r, drumTop - r, bx + r, drumTop + r, 180, 180, true, paint);
        // The dome turns: its slit drifts across and glows when the telescope is working at night.
        float slit = (float) Math.sin(sessionSeconds * 0.25) * r * 0.45f;
        boolean lit = night && landmarkDone;
        paint.setColor(lit ? 0xFFFFE6A8 : 0xFF20242C);
        c.drawRect(bx + slit - s * 0.07f, drumTop - r * 0.92f, bx + slit + s * 0.07f, drumTop, paint);
        if (lit) {
            paint.setColor(0xFF9AA5B1);
            paint.setStrokeWidth(Math.max(dp(2f), s * 0.06f));
            c.drawLine(bx + slit, drumTop - r * 0.5f, bx + slit + s * 0.3f, drumTop - r * 1.2f, paint);
        }
        paint.setColor(0xFF20242C);
        c.drawRect(bx - s * 0.1f, base - s * 0.3f, bx + s * 0.1f, base, paint);
    }

    /* ---------------------------------------------------------------- towers ---------- */

    private float depth(float gx, float gy) {
        float rx = (gx - ctrX) * gCos - (gy - ctrY) * gSin;
        float ry = (gx - ctrX) * gSin + (gy - ctrY) * gCos;
        return rx + ry;
    }

    /** Projects a world point into {@link #px}/{@link #py}; no allocation. */
    private void project(float gx, float gy, float z) {
        float rx = (gx - ctrX) * gCos - (gy - ctrY) * gSin;
        float ry = (gx - ctrX) * gSin + (gy - ctrY) * gCos;
        px = gCx + (rx - ry) * gTw;
        py = gCy + (rx + ry) * gTh - z * gBh;
    }

    /**
     * One extruded prism from the ground to its height, with lit windows.
     *
     * <p>3.26: a block that has just landed is drawn on its own for {@link #SQUASH_T} seconds,
     * squashing on impact and springing back (volume kept: it widens as it flattens), with a ring of
     * dust going out round it. Then it joins the tower and its windows light one after another,
     * each with a white flash, so the floor the rower just paid for visibly switches on.
     */
    private void drawTower(Canvas c, int gx, int gy, float tod, int seedIdx) {
        int floorsAll = height[gx][gy];
        float lt = landT[gx][gy];
        int newU = 0;
        if (lt < SQUASH_T) {
            newU = Math.max(0, Math.min(landUnits[gx][gy], floorsAll - landBase[gx][gy]));
        }
        boolean settling = newU > 0;
        int floors = floorsAll - newU;
        int color = tint[gx][gy];
        float tw = gTw;
        float th = gTh;
        float bh = gBh;
        project(gx, gy, floors);
        float sx = px;
        float sy = py;
        float bodyH = floors * bh;

        int left = blend(color, 0xFF000000, 0.42f);
        int right = blend(color, 0xFF000000, 0.18f);
        int roof = blend(color, 0xFFFFFFFF, 0.16f);

        // Night lights switch on tower by tower as dusk falls rather than all at once.
        float on = lightsOn(seedIdx, tod);

        paint.setStyle(Paint.Style.FILL);
        if (doorGlow[gx][gy] > 0f) {
            glow(c, sx, sy + th + bodyH, tw * 0.6f, ((int) (doorGlow[gx][gy] * 0xAA) << 24) | 0xFFD27A);
        }
        // 3.29: a tower that is standing still is one cached sprite (faces, style, every window
        // and its storm damage), blitted at its place and scale. Only what moves or blinks is
        // drawn live after it, in its original order. Landing and cascading towers draw live.
        if (!settling && lt >= CASCADE_END && floors > 0
                && towerSprite(c, gx, gy, seedIdx, floors, floorsAll, lt, color, sx, sy, tod, on)) {
            if (floors >= 8) {
                paint.setColor(0xFF9AA5B1);
                c.drawRect(sx - dp(1.5f), sy - th - dp(22f), sx + dp(1.5f), sy - th, paint);
                boolean blink = ((int) (activeSeconds * 1.5) % 2) == 0;
                paint.setColor(blink ? 0xFFFF4D4D : 0x66FF4D4D);
                c.drawCircle(sx, sy - th - dp(24f), dp(3f), paint);
            }
            if (damage[gx][gy] > 0) {
                drawDamageLive(c, gx, gy, sx, sy, tw, th, bh);
            }
            if (repairFlash[gx][gy] > 0f) {
                glow(c, sx, sy + th, tw * 1.1f,
                        ((int) (repairFlash[gx][gy] * 0x88) << 24) | 0xFFE8A8);
            }
            if (civic[gx][gy] >= 0) {
                drawCivicSign(c, gx, gy, sx, sy, th, tod);
            }
            return;
        }
        towerBody(c, gx, gy, seedIdx, floors, floorsAll, lt, settling, color, sx, sy, tw, th, bh, tod, on);
        boolean cascade = lt >= SQUASH_T && lt < CASCADE_END;
        int newFrom = landBase[gx][gy];
        int newTo = newFrom + landUnits[gx][gy];
        if (cascade && newTo > newFrom) {
            // The new floors glow warm while they come on.
            float g = 1f - (lt - SQUASH_T) / (CASCADE_END - SQUASH_T);
            float midY = sy + bodyH - (newFrom + (newTo - newFrom) * 0.5f) * bh + th * 0.5f;
            glow(c, sx, midY, tw * (1.1f + 0.25f * (newTo - newFrom)),
                    ((int) (g * g * 0x70) << 24) | 0xFFD27A);
        }
        // A mast with a blinking light on the tall ones.
        if (floors >= 8 && !settling) {
            paint.setColor(0xFF9AA5B1);
            c.drawRect(sx - dp(1.5f), sy - th - dp(22f), sx + dp(1.5f), sy - th, paint);
            boolean blink = ((int) (activeSeconds * 1.5) % 2) == 0;
            paint.setColor(blink ? 0xFFFF4D4D : 0x66FF4D4D);
            c.drawCircle(sx, sy - th - dp(24f), dp(3f), paint);
        }
        if (damage[gx][gy] > 0 && floors > 0) {
            drawDamage(c, gx, gy, sx, sy, tw, th, bh);
            drawDamageLive(c, gx, gy, sx, sy, tw, th, bh);
        }
        if (repairFlash[gx][gy] > 0f) {
            glow(c, sx, sy + th, tw * 1.1f,
                    ((int) (repairFlash[gx][gy] * 0x88) << 24) | 0xFFE8A8);
        }

        // The landing: the back of the dust ring, the block squashing on the roof, the front of it.
        if (lt < 0.7f) {
            project(gx, gy, landBase[gx][gy]);
            float rx = px;
            float ry = py;
            int u = Math.max(1, landUnits[gx][gy]);
            if (settling) {
                dustRing(c, rx, ry, lt, u, false, tod);
                // Squash on impact, stretch on the rebound, settle: a damped spring on the block.
                float cq = 0.34f * (float) Math.exp(-lt * 11f) * (float) Math.cos(lt * 30f);
                float hpx = newU * bh * (1f - cq);
                float ws = 1f + 0.55f * cq;
                float flashA = Math.max(0f, 1f - lt / 0.22f);
                drawHero(c, sx, sy - hpx, tw * ws, th * ws, hpx, color, newU, flashA, tod, false);
            }
            dustRing(c, rx, ry, lt, u, true, tod);
        }

        if (civic[gx][gy] >= 0) {
            if (settling) {
                project(gx, gy, floorsAll);
                drawCivicSign(c, gx, gy, px, py, th, tod);
            } else {
                drawCivicSign(c, gx, gy, sx, sy, th, tod);
            }
        }
    }

    /**
     * A tower's faces, roof, crown, cladding and windows at {@code sx, sy} and tile size
     * {@code tw, th, bh} - drawn live, or into a sprite at the bake's own scale.
     */
    private void towerBody(Canvas c, int gx, int gy, int seedIdx, int floors, int floorsAll, float lt,
                           boolean settling, int color, float sx, float sy, float tw, float th, float bh,
                           float tod, float on) {
        float bodyH = floors * bh;
        int left = blend(color, 0xFF000000, 0.42f);
        int right = blend(color, 0xFF000000, 0.18f);
        int roof = blend(color, 0xFFFFFFFF, 0.16f);
        if (floors > 0) {
            // Left face.
            paint.setColor(left);
            path.reset();
            path.moveTo(sx - tw, sy);
            path.lineTo(sx, sy + th);
            path.lineTo(sx, sy + th + bodyH);
            path.lineTo(sx - tw, sy + bodyH);
            path.close();
            c.drawPath(path, paint);
            // Right face.
            paint.setColor(right);
            path.reset();
            path.moveTo(sx + tw, sy);
            path.lineTo(sx, sy + th);
            path.lineTo(sx, sy + th + bodyH);
            path.lineTo(sx + tw, sy + bodyH);
            path.close();
            c.drawPath(path, paint);
            // Roof.
            paint.setColor(roof);
            path.reset();
            path.moveTo(sx, sy - th);
            path.lineTo(sx + tw, sy);
            path.lineTo(sx, sy + th);
            path.lineTo(sx - tw, sy);
            path.close();
            c.drawPath(path, paint);
            // 3.25: the roof's two front edges catch the light, the right one more.
            paint.setStrokeWidth(Math.max(dp(1.2f), tw * 0.025f));
            paint.setColor(0x55FFFFFF);
            c.drawLine(sx - tw, sy, sx, sy + th, paint);
            paint.setColor(0x88FFFFFF);
            c.drawLine(sx, sy + th, sx + tw, sy, paint);
            if (on > 0.05f && !settling) {
                // A lit crown on every tower you have built.
                int crown = blend(color, 0xFFFFFFFF, 0.65f);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6f));
                paint.setColor(((int) (on * 220) << 24) | (crown & 0xFFFFFF));
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                glow(c, sx, sy, tw * 0.9f, ((int) (on * 0x50) << 24) | (crown & 0xFFFFFF));
            }

            // Ambient occlusion: the foot of each face darkens toward the ground in two soft steps,
            // so the tower sits on the street instead of floating on it.
            float fade = Math.min(bodyH, bh * 2.2f);
            paint.setColor(0x24000000);
            for (int k = 1; k <= 2; k++) {
                float top = bodyH - fade * k / 2f;
                for (int f = -1; f <= 1; f += 2) {
                    path.reset();
                    path.moveTo(sx + f * tw, sy + top);
                    path.lineTo(sx, sy + th + top);
                    path.lineTo(sx, sy + th + bodyH);
                    path.lineTo(sx + f * tw, sy + bodyH);
                    path.close();
                    c.drawPath(path, paint);
                }
            }
            // The front corner, where the shadowed face meets the lit one.
            paint.setStrokeWidth(Math.max(dp(1f), tw * 0.02f));
            paint.setColor(((on > 0.05f ? 0x30 : 0x48) << 24) | (blend(color, 0xFFFFFFFF, 0.5f) & 0xFFFFFF));
            c.drawLine(sx, sy + th, sx, sy + th + bodyH, paint);

            if (!settling) {
                drawStyle(c, gx, gy, sx, sy, tw, th, bh, bodyH, color, tod, on);
            }
        }

        // Windows: one row per floor. Floors built this session burn gold after dark; the older
        // city lights up by the energy put in this session. The floors that just landed switch on
        // one window at a time.
        long seed = windowSeed[seedIdx];
        int todayFrom = floorsAll - sessionFloors[gx][gy];
        int brokenFrom = floorsAll - damage[gx][gy];
        boolean cascade = lt >= SQUASH_T && lt < CASCADE_END;
        int newFrom = landBase[gx][gy];
        int newTo = newFrom + landUnits[gx][gy];
        boolean cool = (seed & 1L) == 0;
        int litOld = cool ? 0xFFDDEBFF : 0xFFFFE8A8;
        int dark = blend(color, 0xFF000000, 0.55f);
        for (int f = 0; f < floors; f++) {
            float wy = sy + bodyH - f * bh - bh * 0.55f;
            for (int k = 0; k < 2; k++) {
                long bits = seed >>> ((f * 3 + k * 5) % 56);
                int wcol;
                if (f >= brokenFrom) {
                    wcol = 0xFF14100C;                   // blown out by the storm
                } else if (f >= todayFrom) {
                    wcol = blend(dark, 0xFFFFC94A, Math.max(on, 0.15f));
                } else {
                    boolean lit = ((bits & 0xFFL) / 255f) < 0.45f + 0.55f * litShare;
                    wcol = lit ? blend(dark, litOld, on) : dark;
                }
                float ox = tw * (0.32f + k * 0.34f);
                float wtop = wy + th * (1 - ox / tw) * 0.5f;
                if (cascade && f >= newFrom && f < newTo && f < brokenFrom) {
                    // Left to right across the floor, bottom floor first: outer left, inner left,
                    // inner right, outer right.
                    int base = (f - newFrom) * 4;
                    paint.setColor(cascadeColour(wcol, dark, lt, base + (k == 1 ? 0 : 1)));
                    c.drawRect(sx - ox - tw * 0.1f, wtop, sx - ox + tw * 0.1f, wtop + bh * 0.28f, paint);
                    paint.setColor(cascadeColour(wcol, dark, lt, base + (k == 1 ? 3 : 2)));
                    c.drawRect(sx + ox - tw * 0.1f, wtop, sx + ox + tw * 0.1f, wtop + bh * 0.28f, paint);
                } else {
                    paint.setColor(wcol);
                    c.drawRect(sx - ox - tw * 0.1f, wtop, sx - ox + tw * 0.1f, wtop + bh * 0.28f, paint);
                    c.drawRect(sx + ox - tw * 0.1f, wtop, sx + ox + tw * 0.1f, wtop + bh * 0.28f, paint);
                }
            }
        }
    }

    /* ------------------------------------------- 3.29 perf: tower sprites, horizon strips ---------- */

    /*
     * The tablet's GPU was the wall, not render(): a ten-storey tower is ~70 draws (four windows a
     * floor), and the two distant skylines are big concave paths that went through a software mask
     * twice each, every frame. The camera turns the city but never a tower - a tower is the same
     * iso prism wherever it stands - so each standing tower is baked once into a sprite and blitted
     * at its place and scale. The skylines are alpha strips tinted by the time of day.
     */

    /** Bitmaps wider or taller than this are not baked: old mobile GPUs cap textures at 2048. */
    private static final int BAKE_MAX = 2048;
    /** Sprites are baked a little larger than drawn, then reused while the zoom stays in band. */
    private static final float SPRITE_OVER = 1.2f;
    private static final float SPRITE_MIN = 0.72f;
    private static final float SPRITE_MAX = 1.04f;
    /** Beyond this a stale sprite is too soft or too blocky to stand in while it waits its turn. */
    private static final float SPRITE_FAR_MIN = 0.55f;
    private static final float SPRITE_FAR_MAX = 1.3f;
    /** Rebakes allowed per frame, so a zoom never rebuilds the whole city in one frame. */
    private static final int SPRITE_BUDGET = 3;

    private final Bitmap[] spriteBmp = new Bitmap[GRID * GRID];
    private final Canvas[] spriteCanvas = new Canvas[GRID * GRID];
    private final int[] spriteW = new int[GRID * GRID];
    private final int[] spriteH = new int[GRID * GRID];
    private final float[] spriteAx = new float[GRID * GRID];
    private final float[] spriteAy = new float[GRID * GRID];
    private final float[] spriteTw = new float[GRID * GRID];
    private final long[] spriteShape = new long[GRID * GRID];
    private final long[] spriteLight = new long[GRID * GRID];
    private int spriteBudget;
    private final android.graphics.Rect spriteSrc = new android.graphics.Rect();
    private final RectF spriteDst = new RectF();
    /** Filtered: sprites are scaled and land on fractional pixels as the city turns. */
    private final Paint spritePaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private static long key(long k, int v) {
        return k * 1000003L ^ v;
    }

    /**
     * Draws a standing tower from its sprite, baking it first if its look or the zoom has moved
     * on and this frame's rebake budget allows. Returns false when the caller must draw it live.
     */
    private boolean towerSprite(Canvas c, int gx, int gy, int idx, int floors, int floorsAll, float lt,
                                int color, float sx, float sy, float tod, float on) {
        // Wholly off screen (the camera is in close): nothing of it would be seen, so neither bake
        // nor draw it. The caller still runs the live parts, so the embers' random draws match.
        float reach = gTw * 1.5f + dp(48f);
        if (sx + reach < 0f || sx - reach > getWidth() || sy + gTh + floors * gBh + dp(48f) < 0f
                || sy - reach > getHeight()) {
            return true;
        }
        int st = style[gx][gy];
        long shape = key(key(key(key(key(31L, floors), floorsAll), color), st), damage[gx][gy]);
        shape = key(shape, sessionFloors[gx][gy]);
        long seed = windowSeed[idx];
        shape = key(key(shape, (int) seed), (int) (seed >>> 32));
        // Lights in 24 steps, the lit share in 64 and (for tiled roofs) daylight in 48: each step
        // is far below what the eye can see, and the sky itself already steps in 48.
        long light = key(key(17L, Math.round(on * 24f)), on > 0.05f ? 1 : 0);
        light = key(light, Math.round(litShare * 64f));
        if (st == 1) {
            light = key(light, (int) (tod * 48));
        }
        boolean have = spriteBmp[idx] != null && spriteShape[idx] == shape;
        float r = have ? gTw / spriteTw[idx] : 0f;
        boolean exact = have && spriteLight[idx] == light && r >= SPRITE_MIN && r <= SPRITE_MAX;
        if (!exact && spriteBudget > 0) {
            if (!bakeTower(gx, gy, idx, floors, floorsAll, lt, color, tod, on)) {
                return false;
            }
            spriteBudget--;
            spriteShape[idx] = shape;
            spriteLight[idx] = light;
            r = gTw / spriteTw[idx];
        } else if (!have || r < SPRITE_FAR_MIN || r > SPRITE_FAR_MAX) {
            return false;
        }
        float ax = spriteAx[idx];
        float ay = spriteAy[idx];
        spriteSrc.set(0, 0, spriteW[idx], spriteH[idx]);
        spriteDst.set(sx - ax * r, sy - ay * r, sx + (spriteW[idx] - ax) * r, sy + (spriteH[idx] - ay) * r);
        c.drawBitmap(spriteBmp[idx], spriteSrc, spriteDst, spritePaint);
        return true;
    }

    /** Bakes one tower at {@link #SPRITE_OVER} times the current tile size. */
    private boolean bakeTower(int gx, int gy, int idx, int floors, int floorsAll, float lt, int color,
                              float tod, float on) {
        float tw = gTw * SPRITE_OVER;
        float th = tw * 0.52f;
        float bh = tw * 0.62f;
        float half = Math.max(tw * 1.25f, tw + dp(16f)) + dp(4f);
        float up = Math.max(tw * 1.45f + dp(16f), tw * 1.25f) + dp(4f);
        int bw = (int) Math.ceil(half * 2f);
        int bhp = (int) Math.ceil(up + th + floors * bh + dp(4f));
        if (bw > BAKE_MAX || bhp > BAKE_MAX || bw <= 0 || bhp <= 0) {
            return false;
        }
        Bitmap b = spriteBmp[idx];
        if (b == null || b.getWidth() < bw || b.getHeight() < bhp
                || (long) b.getWidth() * b.getHeight() > (long) bw * bhp * 2L) {
            // A little slack, so a zoom drifting in does not reallocate on every rebake.
            int aw = Math.min(BAKE_MAX, (int) (bw * 1.12f) + 2);
            int ah = Math.min(BAKE_MAX, (int) (bhp * 1.12f) + 2);
            b = Bitmap.createBitmap(aw, ah, Bitmap.Config.ARGB_8888);
            spriteBmp[idx] = b;
            spriteCanvas[idx] = new Canvas(b);
        } else {
            b.eraseColor(0);
        }
        Canvas bc = spriteCanvas[idx];
        bc.save();
        bc.translate(half, up);
        towerBody(bc, gx, gy, idx, floors, floorsAll, lt, false, color, 0f, 0f, tw, th, bh, tod, on);
        if (damage[gx][gy] > 0) {
            drawDamage(bc, gx, gy, 0f, 0f, tw, th, bh);
        }
        bc.restore();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        b.prepareToDraw();
        spriteW[idx] = bw;
        spriteH[idx] = bhp;
        spriteAx[idx] = half;
        spriteAy[idx] = up;
        spriteTw[idx] = tw;
        return true;
    }

    // The distant skylines and the far city's windows, as alpha strips one view wide.
    private Bitmap farStrip;
    private Bitmap nearStrip;
    private Bitmap winStripA;
    private Bitmap winStripB;
    private Canvas winCanvasA;
    private Canvas winCanvasB;
    private float farStripTop;
    private float nearStripTop;
    private float stripBuiltW = -1f;
    private float stripBuiltH = -1f;
    private long winSlot = Long.MIN_VALUE;
    private final Paint stripPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint bakePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF stripBounds = new RectF();

    /** Bakes the two silhouettes into alpha strips, once per view size (after buildSkyline). */
    private void ensureStrips(float w, float h) {
        if (stripBuiltW == w && stripBuiltH == h) {
            return;
        }
        stripBuiltW = w;
        stripBuiltH = h;
        farStrip = alphaStrip(farSkyline, w);
        farStripTop = stripBounds.top;
        nearStrip = alphaStrip(nearSkyline, w);
        nearStripTop = stripBounds.top;
        winSlot = Long.MIN_VALUE;
        winStripA = null;
        winStripB = null;
        if (nearStrip != null) {
            winStripA = Bitmap.createBitmap(nearStrip.getWidth(), nearStrip.getHeight(), Bitmap.Config.ALPHA_8);
            winStripB = Bitmap.createBitmap(nearStrip.getWidth(), nearStrip.getHeight(), Bitmap.Config.ALPHA_8);
            winCanvasA = new Canvas(winStripA);
            winCanvasB = new Canvas(winStripB);
        }
    }

    /** One silhouette path as an ALPHA_8 bitmap; its top lands in {@link #stripBounds}. */
    private Bitmap alphaStrip(Path p, float w) {
        p.computeBounds(stripBounds, false);
        stripBounds.top = (float) Math.floor(stripBounds.top - 2f);
        int bw = (int) Math.ceil(w);
        int bh = (int) Math.ceil(stripBounds.bottom + 2f - stripBounds.top);
        if (bw <= 0 || bh <= 0 || bw > BAKE_MAX || bh > BAKE_MAX) {
            return null;
        }
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8);
        Canvas bc = new Canvas(b);
        bc.translate(0f, -stripBounds.top);
        bakePaint.setStyle(Paint.Style.FILL);
        bakePaint.setColor(0xFFFFFFFF);
        bc.drawPath(p, bakePaint);
        b.prepareToDraw();
        return b;
    }

    /** The far windows lit in this six-second slot, by colour, into the two window strips. */
    private void bakeWindows(long slot) {
        winSlot = slot;
        winStripA.eraseColor(0);
        winStripB.eraseColor(0);
        float ww = dp(2.4f);
        float wh = dp(3.2f);
        bakePaint.setStyle(Paint.Style.FILL);
        bakePaint.setColor(0xFFFFFFFF);
        for (int i = 0; i < skyWinCount; i++) {
            if (((i * 2654435761L + slot * 40503L) >>> 9 & 7L) == 0L) {
                continue;
            }
            Canvas wc = i % 3 == 0 ? winCanvasA : winCanvasB;
            float y = skyWinY[i] - nearStripTop;
            wc.drawRect(skyWinX[i], y, skyWinX[i] + ww, y + wh, bakePaint);
        }
        winStripA.prepareToDraw();
        winStripB.prepareToDraw();
    }

    /** Lets the baked sprites and strips go with the screen; they are rebuilt on the next visit. */
    private void dropBakes() {
        for (int i = 0; i < spriteBmp.length; i++) {
            spriteBmp[i] = null;
            spriteCanvas[i] = null;
            spriteShape[i] = Long.MIN_VALUE;
        }
        farStrip = null;
        nearStrip = null;
        winStripA = null;
        winStripB = null;
        winCanvasA = null;
        winCanvasB = null;
        stripBuiltW = -1f;
        stripBuiltH = -1f;
    }

    /** A window that has just come on: dark until its turn, then a white flash that cools to lit. */
    private static int cascadeColour(int lit, int dark, float lt, int order) {
        float on = lt - SQUASH_T - 0.04f - order * 0.055f;
        if (on < 0f) {
            return dark;
        }
        return blend(lit, 0xFFFFFFFF, Math.max(0f, 1f - on / 0.32f));
    }

    /**
     * Half of the ring of dust a landing throws out across the roof: the back half is drawn before
     * the block and the front half after, so the block stands inside its own cloud.
     */
    private void dustRing(Canvas c, float cx, float cy, float lt, int units, boolean front, float tod) {
        float p = Math.min(1f, lt / 0.7f);
        float a = (1f - p) * (1f - p) * Math.min(1f, 0.55f + 0.2f * units);
        if (a <= 0.01f) {
            return;
        }
        float grow = 1f - (1f - p) * (1f - p);
        float r = 1.0f + (0.45f + 0.35f * units) * grow;
        int col = tod > 0.4f ? 0xD8C9A8 : 0xA2978A;
        tmpRect.set(cx - gTw * r, cy - gTh * r, cx + gTw * r, cy + gTh * r);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1.5f), gTw * 0.09f * (1f - p)));
        paint.setColor(((int) (a * 170) << 24) | col);
        c.drawArc(tmpRect, front ? 0f : 180f, 180f, false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(((int) (a * 120) << 24) | col);
        for (int k = 0; k < 10; k++) {
            double ang = k * Math.PI * 2 / 10 + 0.3;
            float sn = (float) Math.sin(ang);
            if ((sn >= 0f) != front) {
                continue;
            }
            float pr = r * (0.9f + 0.04f * (k % 4));
            float x = cx + (float) Math.cos(ang) * gTw * pr;
            float y = cy + sn * gTh * pr - p * gBh * 0.35f;
            c.drawCircle(x, y, gTw * (0.1f + 0.07f * units) * (0.5f + p), paint);
        }
    }

    /**
     * What the rating unlocked, drawn on the tower itself: tile roofs, glass, spires, gold crowns.
     * A plot is clad at whatever tier the city could build at when that tower last grew, so a old
     * city reads as layers of its own history.
     */
    private void drawStyle(Canvas c, int gx, int gy, float sx, float sy, float tw, float th,
                           float bh, float bodyH, int color, float tod, float on) {
        switch (style[gx][gy]) {
            case 1: {
                // Brick and tile: a hipped roof over the prism.
                float apex = sy - tw * 0.5f;
                int tile = blend(0xFF6A2E24, 0xFFC2553F, tod);
                paint.setColor(blend(tile, 0xFF000000, 0.3f));
                path.reset();
                path.moveTo(sx - tw, sy);
                path.lineTo(sx, sy + th);
                path.lineTo(sx, apex);
                path.close();
                c.drawPath(path, paint);
                paint.setColor(tile);
                path.reset();
                path.moveTo(sx + tw, sy);
                path.lineTo(sx, sy + th);
                path.lineTo(sx, apex);
                path.close();
                c.drawPath(path, paint);
                break;
            }
            case 2: {
                // Glass: a mirrored band running the full height of each face. It has to be bodyH,
                // not bh - one floor's worth is a sliver at the roof line that reads as nothing on
                // a ten-storey tower, which is the whole point of the tier.
                paint.setColor(0x33FFFFFF);
                bandOnFace(c, sx, sy, tw, th, bodyH, 0.34f, 0.56f, true);
                paint.setColor(0x22FFFFFF);
                bandOnFace(c, sx, sy, tw, th, bodyH, 0.42f, 0.62f, false);
                break;
            }
            case 3: {
                // Spires: a tapered cap and a needle.
                paint.setColor(blend(color, 0xFFFFFFFF, 0.42f));
                path.reset();
                path.moveTo(sx - tw * 0.5f, sy - th * 0.1f);
                path.lineTo(sx + tw * 0.5f, sy - th * 0.1f);
                path.lineTo(sx, sy - tw * 0.95f);
                path.close();
                c.drawPath(path, paint);
                paint.setStrokeWidth(dp(2f));
                paint.setColor(0xFFCBD5E4);
                c.drawLine(sx, sy - tw * 0.95f, sx, sy - tw * 1.45f, paint);
                if (on > 0.05f) {
                    glow(c, sx, sy - tw * 1.45f, dp(16f), ((int) (on * 0xAA) << 24) | 0xBFE4FF);
                }
                break;
            }
            case 4: {
                // Golden crowns: a gold band at the parapet and a helipad on the roof.
                paint.setColor(0xFFE8C05A);
                path.reset();
                path.moveTo(sx - tw, sy);
                path.lineTo(sx, sy + th);
                path.lineTo(sx, sy + th + bh * 0.3f);
                path.lineTo(sx - tw, sy + bh * 0.3f);
                path.close();
                c.drawPath(path, paint);
                paint.setColor(0xFFC79A33);
                path.reset();
                path.moveTo(sx + tw, sy);
                path.lineTo(sx, sy + th);
                path.lineTo(sx, sy + th + bh * 0.3f);
                path.lineTo(sx + tw, sy + bh * 0.3f);
                path.close();
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6f));
                paint.setColor(0xFFF4F1E8);
                c.drawOval(sx - tw * 0.36f, sy - th * 0.34f, sx + tw * 0.36f, sy + th * 0.34f, paint);
                paint.setStyle(Paint.Style.FILL);
                bold(c, "H", sx, sy + th * 0.22f, 9f, 0xFFF4F1E8, Paint.Align.CENTER);
                if (on > 0.05f) {
                    glow(c, sx, sy, tw * 1.2f, ((int) (on * 0x66) << 24) | 0xFFD24A);
                }
                break;
            }
            default:
                break;
        }
    }

    /** A vertical band down one face of the prism, between two fractions of its top edge. */
    private void bandOnFace(Canvas c, float sx, float sy, float tw, float th, float bh,
                            float u0, float u1, boolean rightFace) {
        float s = rightFace ? 1f : -1f;
        float x0 = sx + s * tw * u0;
        float y0 = sy + th * (1f - u0);
        float x1 = sx + s * tw * u1;
        float y1 = sy + th * (1f - u1);
        path.reset();
        path.moveTo(x0, y0);
        path.lineTo(x1, y1);
        path.lineTo(x1, y1 + bh);
        path.lineTo(x0, y0 + bh);
        path.close();
        c.drawPath(path, paint);
    }

    /** Broken floors: a charred, scaffolded band at the top of the stack, sparking. */
    private void drawDamage(Canvas c, int gx, int gy, float sx, float sy, float tw, float th,
                            float bh) {
        float broken = damage[gx][gy] * bh;
        float top = sy + th;
        float bottom = top + broken;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xAA100C08);
        path.reset();
        path.moveTo(sx - tw, sy);
        path.lineTo(sx, top);
        path.lineTo(sx, bottom);
        path.lineTo(sx - tw, sy + broken);
        path.close();
        c.drawPath(path, paint);
        path.reset();
        path.moveTo(sx + tw, sy);
        path.lineTo(sx, top);
        path.lineTo(sx, bottom);
        path.lineTo(sx + tw, sy + broken);
        path.close();
        c.drawPath(path, paint);
        // Hazard tape across the break line, and a blinking marker above it.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xFFF0B132);
        c.drawLine(sx - tw, sy + broken, sx, bottom, paint);
        c.drawLine(sx, bottom, sx + tw, sy + broken, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** The damage marker's blink and its embers: live every frame, sprite or not. */
    private void drawDamageLive(Canvas c, int gx, int gy, float sx, float sy, float tw, float th,
                                float bh) {
        float broken = damage[gx][gy] * bh;
        paint.setStyle(Paint.Style.FILL);
        boolean blink = ((int) (sessionSeconds * 2.5)) % 2 == 0;
        paint.setColor(blink ? 0xFFF0655D : 0x55F0655D);
        c.drawCircle(sx, sy - th - dp(8f), dp(4f), paint);
        // Embers drifting off the break, one every few frames so nothing accumulates.
        if (rng.nextFloat() < 0.08f) {
            fx.spawn(sx + (rng.nextFloat() - 0.5f) * tw, sy + broken * 0.5f,
                    (rng.nextFloat() - 0.5f) * dp(20f), -dp(24f), 0.9f, dp(2f), 0xAAFFA05A, false);
        }
    }

    /** The sign over a building the citizens asked for. It stays for good. */
    private void drawCivicSign(Canvas c, int gx, int gy, float sx, float sy, float th, float tod) {
        int k = civic[gx][gy];
        int col = CIVIC_COLORS[k];
        float y = sy - th - dp(14f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(col);
        c.drawRoundRect(sx - dp(9f), y - dp(9f), sx + dp(9f), y + dp(9f), dp(3f), dp(3f), paint);
        paint.setColor(0xFF10141C);
        // A plus for a hospital, otherwise the building's initial.
        if (k == 0 || k == 6) {
            c.drawRect(sx - dp(5f), y - dp(1.6f), sx + dp(5f), y + dp(1.6f), paint);
            c.drawRect(sx - dp(1.6f), y - dp(5f), sx + dp(1.6f), y + dp(5f), paint);
        } else {
            bold(c, CIVIC_NAMES[k].substring(0, 1), sx, y + dp(4f), 11f, 0xFF10141C,
                    Paint.Align.CENTER);
        }
        if (tod < 0.45f) {
            glow(c, sx, y, dp(26f), 0x66000000 | (col & 0xFFFFFF));
        }
        label(c, CIVIC_NAMES[k], sx, y - dp(14f), 7.5f, 0xCC000000 | (col & 0xFFFFFF),
                Paint.Align.CENTER);
    }

    /**
     * A block of {@code floors} storeys whose roof diamond is centred on (sx, sy) and whose faces
     * drop {@code hpx} pixels: the load on the hook, the block squashing as it lands, the stock on
     * the yard. Floor joints and dark windows make a two- or three-floor block read as floors.
     */
    private void drawPrism(Canvas c, float sx, float sy, float tw, float th, float hpx, int color,
                           int floors, float flash) {
        int left = blend(color, 0xFF000000, 0.42f);
        int right = blend(color, 0xFF000000, 0.18f);
        int top = blend(color, 0xFFFFFFFF, 0.22f);
        if (flash > 0f) {
            left = blend(left, 0xFFFFFFFF, flash);
            right = blend(right, 0xFFFFFFFF, flash);
            top = blend(top, 0xFFFFFFFF, flash);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(left);
        path.reset();
        path.moveTo(sx - tw, sy);
        path.lineTo(sx, sy + th);
        path.lineTo(sx, sy + th + hpx);
        path.lineTo(sx - tw, sy + hpx);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(right);
        path.reset();
        path.moveTo(sx + tw, sy);
        path.lineTo(sx, sy + th);
        path.lineTo(sx, sy + th + hpx);
        path.lineTo(sx + tw, sy + hpx);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(top);
        path.reset();
        path.moveTo(sx, sy - th);
        path.lineTo(sx + tw, sy);
        path.lineTo(sx, sy + th);
        path.lineTo(sx - tw, sy);
        path.close();
        c.drawPath(path, paint);
        paint.setStrokeWidth(Math.max(dp(1f), tw * 0.025f));
        paint.setColor(0x77FFFFFF);
        c.drawLine(sx, sy + th, sx + tw, sy, paint);
        c.drawLine(sx, sy + th, sx, sy + th + hpx, paint);
        if (floors <= 0 || hpx < dp(5f)) {
            return;
        }
        float fh = hpx / floors;
        int win = flash > 0f ? blend(blend(color, 0xFF000000, 0.55f), 0xFFFFFFFF, flash)
                : blend(color, 0xFF000000, 0.55f);
        paint.setColor(0x44000000);
        for (int f = 1; f < floors; f++) {
            float y = sy + f * fh;
            c.drawLine(sx - tw, y, sx, y + th, paint);
            c.drawLine(sx, y + th, sx + tw, y, paint);
        }
        paint.setColor(win);
        for (int f = 0; f < floors; f++) {
            float wy = sy + f * fh + fh * 0.45f;
            for (int k = 0; k < 2; k++) {
                float ox = tw * (0.32f + k * 0.34f);
                float wtop = wy + th * (1 - ox / tw) * 0.5f;
                c.drawRect(sx - ox - tw * 0.1f, wtop, sx - ox + tw * 0.1f, wtop + fh * 0.28f, paint);
                c.drawRect(sx + ox - tw * 0.1f, wtop, sx + ox + tw * 0.1f, wtop + fh * 0.28f, paint);
            }
        }
    }

    /* ---------------------------------------------------------------- 3.26 the crane, drawn ---- */
    // Round 2: thin lines did not read from the seat. Every member is now drawn twice - a dark
    // outline pass, then a thick yellow pass - so the crane is a bold yellow lattice at any zoom.

    private static int craneSteel(float tod) {
        return blend(0xFFB08020, 0xFFFFC22E, 0.45f + 0.55f * tod);
    }

    private static final int CRANE_INK = 0xFF15120C;

    private float memberW() {
        return Math.max(dp(4f), gTw * 0.075f);
    }

    /** One crane member: dark outline, then yellow. */
    private void member(Canvas c, float x0, float y0, float x1, float y1, float wpx, int col) {
        paint.setStrokeWidth(wpx + dp(3f));
        paint.setColor(CRANE_INK);
        c.drawLine(x0, y0, x1, y1, paint);
        paint.setStrokeWidth(wpx);
        paint.setColor(col);
        c.drawLine(x0, y0, x1, y1, paint);
    }

    /**
     * A lattice band between two parallel chords: a dark see-through fill, zigzag lacing, chords,
     * all outlined. Used for the mast (vertical), the jib and the counter-jib.
     */
    private void lattice(Canvas c, float ax, float ay, float bx, float by, float ox, float oy,
                         float ex, float ey, int cells, int steel) {
        // Chord A runs (ax,ay)->(bx,by); chord B is chord A offset by (ox,oy) at the start and by
        // (ex,ey) at the end, so a jib can taper toward its tip.
        paint.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(ax, ay);
        path.lineTo(bx, by);
        path.lineTo(bx + ex, by + ey);
        path.lineTo(ax + ox, ay + oy);
        path.close();
        paint.setColor(0x55000000);
        c.drawPath(path, paint);
        float lw = memberW() * 0.6f;
        float cw = memberW();
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            paint.setStrokeWidth(pass == 0 ? lw + dp(3f) : lw);
            paint.setColor(pass == 0 ? CRANE_INK : blend(steel, 0xFF000000, 0.12f));
            for (int i = 0; i < cells; i++) {
                float u0 = i / (float) cells;
                float u1 = (i + 1) / (float) cells;
                float a0x = ax + (bx - ax) * u0;
                float a0y = ay + (by - ay) * u0;
                float a1x = ax + (bx - ax) * u1;
                float a1y = ay + (by - ay) * u1;
                float o0x = ox + (ex - ox) * u0;
                float o0y = oy + (ey - oy) * u0;
                float o1x = ox + (ex - ox) * u1;
                float o1y = oy + (ey - oy) * u1;
                if (i % 2 == 0) {
                    c.drawLine(a0x, a0y, a1x + o1x, a1y + o1y, paint);
                } else {
                    c.drawLine(a0x + o0x, a0y + o0y, a1x, a1y, paint);
                }
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        member(c, ax, ay, bx, by, cw, steel);
        member(c, ax + ox, ay + oy, bx + ex, by + ey, cw, steel);
        member(c, bx, by, bx + ex, by + ey, cw, steel);
    }

    /** The mast and its footing, sorted with the city: towers in front of it hide its foot. */
    private void drawMast(Canvas c, float tod) {
        boolean yardFirst = depth(YARD_X, YARD_Y) < depth(MAST_X, MAST_Y);
        if (yardFirst) {
            drawYardStock(c, tod);
        }
        project(MAST_X, MAST_Y, 0f);
        float bx = px;
        float by = py;
        project(MAST_X, MAST_Y, jibZ);
        float topY = py;
        float mw = Math.max(dp(9f), gTw * 0.2f);
        int steel = craneSteel(tod);
        // Footing: a concrete base with a shadow.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x60000000);
        c.drawOval(bx - mw * 2.6f, by - mw * 0.5f, bx + mw * 2.6f, by + mw * 0.7f, paint);
        paint.setColor(CRANE_INK);
        c.drawRect(bx - mw * 1.8f - dp(1.5f), by - mw * 0.75f - dp(1.5f), bx + mw * 1.8f + dp(1.5f),
                by + mw * 0.2f + dp(1.5f), paint);
        paint.setColor(blend(0xFF5A606C, 0xFFB4BAC4, tod));
        c.drawRect(bx - mw * 1.8f, by - mw * 0.75f, bx + mw * 1.8f, by + mw * 0.2f, paint);
        float foot = by - mw * 0.75f;
        int cells = Math.max(2, Math.round((foot - topY) / (mw * 1.8f)));
        lattice(c, bx - mw, foot, bx - mw, topY, mw * 2f, 0f, mw * 2f, 0f, cells, steel);
        if (!yardFirst) {
            drawYardStock(c, tod);
        }
    }

    /** Material stacked on the yard, and the next block waiting for the hook to come home. */
    private void drawYardStock(Canvas c, float tod) {
        float s = gTw;
        int steel = blend(0xFF3A404C, 0xFF8C94A0, tod);
        project(5.85f, 4.28f, 0.5f);
        drawPrism(c, px, py, s * 0.3f, gTh * 0.3f, gBh * 0.5f, steel, 0, 0f);
        project(5.85f, 4.28f, 0.75f);
        drawPrism(c, px, py, s * 0.24f, gTh * 0.24f, gBh * 0.25f, blend(0xFF5A2A22, 0xFFB4563E, tod), 0, 0f);
        project(5.7f, 3.18f, 0.35f);
        drawPrism(c, px, py, s * 0.34f, gTh * 0.2f, gBh * 0.35f, blend(0xFF2A3446, 0xFF6E7684, tod), 0, 0f);
        if (yardWaitShown) {
            project(YARD_X, YARD_Y, yardWaitUnits);
            drawHero(c, px, py, gTw, gTh, yardWaitUnits * gBh, yardWaitColor, yardWaitUnits, 0f, tod, false);
        }
    }

    /**
     * The block as the hero of the moment: its tower's colours lifted and lit, windows on, a bright
     * rim round its silhouette and, while it is in the air, a warm glow behind it.
     */
    private void drawHero(Canvas c, float sx, float sy, float tw, float th, float hpx, int color,
                          int floors, float flash, float tod, boolean airborne) {
        if (airborne) {
            glow(c, sx, sy + hpx * 0.5f, tw * 1.7f + hpx * 0.4f, 0x66FFE2A0);
        }
        int lit = blend(color, 0xFFFFFFFF, 0.3f);
        drawPrism(c, sx, sy, tw, th, hpx, lit, 0, flash);
        if (floors > 0 && hpx >= dp(5f)) {
            float fh = hpx / floors;
            paint.setStrokeWidth(Math.max(dp(1.2f), tw * 0.025f));
            paint.setColor(0x55000000);
            for (int f = 1; f < floors; f++) {
                float y = sy + f * fh;
                c.drawLine(sx - tw, y, sx, y + th, paint);
                c.drawLine(sx, y + th, sx + tw, y, paint);
            }
            int win = blend(tod < 0.45f ? 0xFFFFE08A : 0xFFE8F4FF, 0xFFFFFFFF, flash);
            paint.setColor(win);
            for (int f = 0; f < floors; f++) {
                float wy = sy + f * fh + fh * 0.4f;
                for (int k = 0; k < 2; k++) {
                    float ox = tw * (0.32f + k * 0.34f);
                    float wtop = wy + th * (1 - ox / tw) * 0.5f;
                    c.drawRect(sx - ox - tw * 0.1f, wtop, sx - ox + tw * 0.1f, wtop + fh * 0.3f, paint);
                    c.drawRect(sx + ox - tw * 0.1f, wtop, sx + ox + tw * 0.1f, wtop + fh * 0.3f, paint);
                }
            }
        }
        // Rim: the whole silhouette outlined in warm white, dark ink just outside it.
        path.reset();
        path.moveTo(sx, sy - th);
        path.lineTo(sx + tw, sy);
        path.lineTo(sx + tw, sy + hpx);
        path.lineTo(sx, sy + th + hpx);
        path.lineTo(sx - tw, sy + hpx);
        path.lineTo(sx - tw, sy);
        path.close();
        paint.setStyle(Paint.Style.STROKE);
        float rim = Math.max(dp(2.5f), tw * 0.055f);
        paint.setStrokeWidth(rim + dp(2.5f));
        paint.setColor(0xCC15120C);
        c.drawPath(path, paint);
        paint.setStrokeWidth(rim);
        paint.setColor(blend(0xFFFFF1C8, 0xFFFFFFFF, flash));
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** The cable, the hook block and whatever hangs from it, with a shadow growing under it. */
    private void drawCargo(Canvas c, float tod) {
        float dip = jibDip * (craneR / JIB_LEN);
        project(trolleyX, trolleyY, jibZ - dip);
        float tx = px;
        float ty = py;
        float hx = trolleyX + swX;
        float hy = trolleyY + swY;
        boolean loaded = hookLoaded();
        float load = cargoHeight();
        if (loaded) {
            // The shadow on whatever is below - a roof or the ground - darkens and tightens as the
            // block comes down onto it: the landing is telegraphed before it happens.
            int gi = Math.round(hx);
            int gj = Math.round(hy);
            float ground = gi >= 0 && gi < GRID && gj >= 0 && gj < GRID ? height[gi][gj] : 0f;
            float gap = Math.max(0f, hookZ - 0.15f - load - ground);
            float near = Math.max(0f, 1f - gap / 9f);
            if (near > 0.02f) {
                project(hx, hy, ground);
                float r = 0.75f + 0.5f * (1f - near);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(((int) (near * near * 0x80) << 24));
                c.drawOval(px - gTw * r, py - gTh * r, px + gTw * r, py + gTh * r, paint);
            }
        }
        project(hx, hy, hookZ);
        float kx = px;
        float ky = py;
        float hb = Math.max(dp(9f), gTw * 0.2f);
        float sep = hb * 0.45f;
        // Two falls of cable, outlined so they read against the night sky and the towers.
        paint.setStyle(Paint.Style.FILL);
        for (int pass = 0; pass < 2; pass++) {
            paint.setStrokeWidth(pass == 0 ? dp(4.5f) : dp(2f));
            paint.setColor(pass == 0 ? 0xAA15120C : 0xFFC4CCD6);
            c.drawLine(tx - sep, ty, kx - sep, ky - hb * 0.6f, paint);
            c.drawLine(tx + sep, ty, kx + sep, ky - hb * 0.6f, paint);
        }
        // The hook block: a yellow sheave block with a black band, then the hook.
        int steel = craneSteel(tod);
        paint.setColor(CRANE_INK);
        c.drawRoundRect(kx - hb - dp(2f), ky - hb * 0.7f - dp(2f), kx + hb + dp(2f), ky + hb * 0.7f + dp(2f),
                hb * 0.35f, hb * 0.35f, paint);
        paint.setColor(steel);
        c.drawRoundRect(kx - hb, ky - hb * 0.7f, kx + hb, ky + hb * 0.7f, hb * 0.3f, hb * 0.3f, paint);
        paint.setColor(CRANE_INK);
        c.drawRect(kx - hb, ky - hb * 0.1f, kx + hb, ky + hb * 0.15f, paint);
        member(c, kx, ky + hb * 0.7f, kx, ky + hb * 1.25f, Math.max(dp(3f), hb * 0.25f), 0xFFB9C2CE);
        if (!loaded) {
            return;
        }
        // Falling fast, the block stretches a touch; it squashes when it lands.
        float st = craneState == C_LOWER ? lowerStretch * lowerStretch : 0f;
        float wsc = (cargoRepair ? 0.6f : 1f) * (1f - 0.05f * st);
        float hpx = load * gBh * (1f + 0.14f * st);
        project(hx, hy, hookZ - 0.15f);
        float bx = px;
        float byTop = py;
        float bw = gTw * wsc;
        float bt = gTh * wsc;
        float sling = ky + hb * 1.25f;
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xDDC4CCD6);
        c.drawLine(kx, sling, bx - bw * 0.9f, byTop, paint);
        c.drawLine(kx, sling, bx + bw * 0.9f, byTop, paint);
        drawHero(c, bx, byTop, bw, bt, hpx, cargoRepair ? WARN : cargoColor,
                cargoRepair ? 0 : cargoUnits, 0f, tod, true);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xDDC4CCD6);
        c.drawLine(kx, sling, bx, byTop + bt, paint);
        if (cargoRepair) {
            // Hazard stripes on the repair pallet.
            paint.setStrokeWidth(Math.max(dp(2f), bw * 0.08f));
            paint.setColor(0xFF1E2634);
            for (int k = 0; k < 3; k++) {
                float u = 0.2f + k * 0.3f;
                c.drawLine(bx - bw * u, byTop + bt * (1 - u), bx - bw * u + bw * 0.12f,
                        byTop + bt * (1 - u) + hpx, paint);
                c.drawLine(bx + bw * u, byTop + bt * (1 - u), bx + bw * u - bw * 0.12f,
                        byTop + bt * (1 - u) + hpx, paint);
            }
        }
    }

    /**
     * The slewing part of the crane: counter-jib and its weight, jib, tower head with pendant ties,
     * cab, trolley and aviation lights. Always higher than any roof, so drawn after the city.
     */
    private void drawCraneTop(Canvas c, float tod) {
        float cs = (float) Math.cos(craneTheta);
        float sn = (float) Math.sin(craneTheta);
        int steel = craneSteel(tod);
        float mw = Math.max(dp(9f), gTw * 0.2f);
        float cw = memberW();
        boolean night = tod < 0.45f;
        // Depth of the jib as drawn: never thinner than a finger's width on the screen.
        float jd = Math.max(dp(16f), gBh * 0.8f);
        project(MAST_X, MAST_Y, jibZ);
        float rx = px;
        float ry = py;
        project(MAST_X + cs * JIB_LEN, MAST_Y + sn * JIB_LEN, jibZ - jibDip);
        float tipX = px;
        float tipY = py;
        project(MAST_X - cs * COUNTER_JIB, MAST_Y - sn * COUNTER_JIB, jibZ);
        float cjx = px;
        float cjy = py;
        project(MAST_X, MAST_Y, jibZ + APEX);
        float apx = px;
        float apy = Math.min(py, ry - jd - dp(20f));
        boolean counterBehind = depth(MAST_X - cs * COUNTER_JIB, MAST_Y - sn * COUNTER_JIB)
                < depth(MAST_X + cs * JIB_LEN, MAST_Y + sn * JIB_LEN);

        if (counterBehind) {
            drawCounterJib(c, rx, ry, cjx, cjy, jd, steel, tod);
        }
        // The jib, tapering toward its tip.
        float len = (float) Math.hypot(tipX - rx, tipY - ry);
        int cells = Math.max(4, Math.min(28, Math.round(len / (jd * 1.1f))));
        lattice(c, rx, ry, tipX, tipY, 0f, -jd, 0f, -jd * 0.35f, cells, steel);
        if (!counterBehind) {
            drawCounterJib(c, rx, ry, cjx, cjy, jd, steel, tod);
        }
        // Tower head and the pendant ties that hold the jib and counter-jib.
        member(c, rx - mw, ry - jd, apx, apy, cw, steel);
        member(c, rx + mw, ry - jd, apx, apy, cw, steel);
        paint.setStrokeWidth(Math.max(dp(2f), gTw * 0.03f));
        paint.setColor(0xFF2A2F3A);
        float pu = 0.62f;
        c.drawLine(apx, apy, rx + (tipX - rx) * pu, ry + (tipY - ry) * pu - jd * (1f - 0.65f * pu), paint);
        c.drawLine(apx, apy, cjx, cjy - jd * 0.8f, paint);
        // Operator's cab beside the mast head, lit at night.
        float cabR = Math.max(dp(10f), gTw * 0.24f);
        project(MAST_X + cs * 0.45f, MAST_Y + sn * 0.45f, jibZ);
        float cbx = px;
        float cby = py + cabR * 0.9f;
        if (night) {
            glow(c, cbx, cby, cabR * 2.6f, 0x55FFE6A8);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(CRANE_INK);
        c.drawRoundRect(cbx - cabR - dp(2f), cby - cabR * 0.8f - dp(2f), cbx + cabR + dp(2f),
                cby + cabR * 0.8f + dp(2f), cabR * 0.3f, cabR * 0.3f, paint);
        paint.setColor(blend(0xFFA0A8B4, 0xFFF0F2F6, tod));
        c.drawRoundRect(cbx - cabR, cby - cabR * 0.8f, cbx + cabR, cby + cabR * 0.8f, cabR * 0.3f,
                cabR * 0.3f, paint);
        paint.setColor(night ? 0xFFFFE6A8 : 0xFF5E7CA6);
        c.drawRect(cbx - cabR * 0.75f, cby - cabR * 0.55f, cbx + cabR * 0.75f, cby + cabR * 0.15f, paint);
        // The trolley, riding the bottom chord.
        float dip = jibDip * (craneR / JIB_LEN);
        project(trolleyX, trolleyY, jibZ - dip);
        float tw2 = Math.max(dp(10f), gTw * 0.22f);
        paint.setColor(CRANE_INK);
        c.drawRect(px - tw2 - dp(2f), py - tw2 * 0.45f - dp(2f), px + tw2 + dp(2f), py + tw2 * 0.55f + dp(2f), paint);
        paint.setColor(0xFF4A5464);
        c.drawRect(px - tw2, py - tw2 * 0.45f, px + tw2, py + tw2 * 0.55f, paint);
        paint.setColor(steel);
        c.drawRect(px - tw2, py - tw2 * 0.45f, px + tw2, py - tw2 * 0.15f, paint);
        // Aviation lights at the head and the jib tip.
        boolean blink = ((int) (sessionSeconds * 1.2)) % 2 == 0;
        float lr = Math.max(dp(4f), gTw * 0.07f);
        if (blink) {
            glow(c, apx, apy, lr * (night ? 6f : 3.5f), night ? 0xAAFF4D4D : 0x77FF4D4D);
            glow(c, tipX, tipY - jd * 0.35f, lr * (night ? 5f : 3f), night ? 0x99FF4D4D : 0x66FF4D4D);
        }
        paint.setColor(blink ? 0xFFFF4D4D : 0x88FF4D4D);
        c.drawCircle(apx, apy, lr, paint);
        c.drawCircle(tipX, tipY - jd * 0.35f, lr * 0.85f, paint);
    }

    /** The counter-jib and its counterweight: solid concrete with a hazard band, bolted on. */
    private void drawCounterJib(Canvas c, float rx, float ry, float cjx, float cjy, float jd, int steel,
                                float tod) {
        lattice(c, rx, ry, cjx, cjy, 0f, -jd * 0.8f, 0f, -jd * 0.6f, 3, steel);
        float cwW = Math.max(dp(14f), gTw * 0.42f);
        float cwH = Math.max(dp(22f), gBh * 1.3f);
        float top = cjy - jd * 0.35f;
        drawPrism(c, cjx, top, cwW, cwW * 0.52f, cwH, blend(0xFF6E7480, 0xFFC8CDD4, tod), 0, 0f);
        paint.setStyle(Paint.Style.FILL);
        // Hazard band across the weight.
        paint.setColor(steel);
        path.reset();
        path.moveTo(cjx - cwW, top + cwH * 0.3f);
        path.lineTo(cjx, top + cwW * 0.52f + cwH * 0.3f);
        path.lineTo(cjx + cwW, top + cwH * 0.3f);
        path.lineTo(cjx + cwW, top + cwH * 0.45f);
        path.lineTo(cjx, top + cwW * 0.52f + cwH * 0.45f);
        path.lineTo(cjx - cwW, top + cwH * 0.45f);
        path.close();
        c.drawPath(path, paint);
        path.reset();
        path.moveTo(cjx, top - cwW * 0.52f);
        path.lineTo(cjx + cwW, top);
        path.lineTo(cjx + cwW, top + cwH);
        path.lineTo(cjx, top + cwW * 0.52f + cwH);
        path.lineTo(cjx - cwW, top + cwH);
        path.lineTo(cjx - cwW, top);
        path.close();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(CRANE_INK);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * The landing, drawn over everything so nothing can hide it: a white flash, a shock ring racing
     * out across the roofs and a burst of rays, bigger for the two- and three-floor blocks.
     */
    private void drawLandingFlashes(Canvas c) {
        for (int gx = 0; gx < GRID; gx++) {
            for (int gy = 0; gy < GRID; gy++) {
                float lt = landT[gx][gy];
                if (lt >= 0.45f) {
                    continue;
                }
                float p = lt / 0.45f;
                float a = (1f - p) * (1f - p);
                int u = Math.max(1, landUnits[gx][gy]);
                project(gx, gy, landBase[gx][gy] + Math.max(1, landUnits[gx][gy]));
                float cx = px;
                float cy = py;
                glow(c, cx, cy, gTw * (1.6f + 0.5f * u) * (0.8f + 0.6f * p), ((int) (a * 0xEE) << 24) | 0xFFF6DC);
                float r = 0.8f + (1.8f + 0.6f * u) * (1f - (1f - p) * (1f - p));
                tmpRect.set(cx - gTw * r, cy - gTh * r, cx + gTw * r, cy + gTh * r);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(dp(2f), dp(7f) * (1f - p)));
                paint.setColor(((int) (a * 230) << 24) | 0xFFFFFF);
                c.drawOval(tmpRect, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(Math.max(dp(2.5f), gTw * 0.05f) * (1f - p * 0.6f));
                paint.setColor(((int) (a * 255) << 24) | (u > 1 ? 0xFFD24A : 0xFFF4D0));
                for (int k = 0; k < 10; k++) {
                    double ang = k * Math.PI / 5 + 0.2;
                    float cs = (float) Math.cos(ang);
                    float sn = (float) Math.sin(ang);
                    float r0 = gTw * (0.6f + 1.6f * p);
                    float r1 = r0 + gTw * (0.5f + 0.25f * u) * (1f - p);
                    c.drawLine(cx + cs * r0, cy + sn * r0 * 0.55f - gBh * p * 0.6f,
                            cx + cs * r1, cy + sn * r1 * 0.55f - gBh * p * 0.6f, paint);
                }
                paint.setStrokeCap(Paint.Cap.BUTT);
            }
        }
    }

    /** A car on the street grid: a body and a roof, headlights and tail lights after dusk. */
    private void drawCar(Canvas c, int i, float tod) {
        float u = carU[i];
        float fade = Math.min(1f, Math.min(u + 0.6f, 4.6f - u) / 0.3f);
        if (fade <= 0.02f) {
            return;
        }
        float x = carX(i);
        float y = carY(i);
        float dx = carAxis[i] == 0 ? carDir[i] : 0f;
        float dy = carAxis[i] == 0 ? 0f : carDir[i];
        project(x, y, 0.06f);
        float cx = px;
        float cy = py;
        project(x + dx * 0.11f, y + dy * 0.11f, 0.06f);
        float fx0 = px;
        float fy0 = py;
        float bx = cx - (fx0 - cx);
        float by = cy - (fy0 - cy);
        float wpx = Math.max(dp(3.5f), gTw * 0.1f);
        int alpha = (int) (fade * 255) << 24;
        int body = blend(blend(carColor[i], 0xFF000000, 0.55f), carColor[i], 0.35f + 0.65f * tod);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(wpx);
        paint.setColor(alpha | (body & 0xFFFFFF));
        c.drawLine(bx, by, fx0, fy0, paint);
        paint.setStrokeWidth(wpx * 0.55f);
        paint.setColor(alpha | (blend(body, 0xFF1E2634, 0.5f) & 0xFFFFFF));
        float lift = wpx * 0.3f;
        c.drawLine((bx + cx) * 0.5f, (by + cy) * 0.5f - lift, (fx0 + cx) * 0.5f, (fy0 + cy) * 0.5f - lift,
                paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        float lamps = lampLevel(tod) * fade;
        if (lamps > 0.02f) {
            float hx = fx0 + (fx0 - cx) * 0.9f;
            float hy = fy0 + (fy0 - cy) * 0.9f;
            glow(c, hx, hy, Math.max(dp(10f), gTw * 0.32f), ((int) (lamps * 0x70) << 24) | 0xFFF1C4);
            paint.setColor(((int) (lamps * 255) << 24) | 0xFFF6DA);
            c.drawCircle(fx0, fy0, wpx * 0.34f, paint);
            paint.setColor(((int) (lamps * 230) << 24) | 0xFF3B30);
            c.drawCircle(bx, by, wpx * 0.3f, paint);
        }
    }

    /**
     * Above the roofs: a helicopter circling the city (a searchlight on the streets at night) and,
     * by day, gulls wheeling round the crane's head.
     */
    private void drawAirLife(Canvas c, float w, float h, float tod) {
        double t = sessionSeconds;
        boolean night = tod < 0.45f;
        float hcx = 2f + (float) Math.cos(heliAngle) * 3.6f;
        float hcy = 2f + (float) Math.sin(heliAngle) * 3.0f;
        float hz = jibZ + 1.6f;
        project(hcx, hcy, hz);
        float x = px;
        float y = py;
        project(hcx - (float) Math.sin(heliAngle) * 0.3f, hcy + (float) Math.cos(heliAngle) * 0.3f, hz);
        float dir = px >= x ? 1f : -1f;
        float s = Math.max(dp(10f), gTw * 0.24f);
        paint.setStyle(Paint.Style.FILL);
        if (night) {
            float gxw = hcx + (float) Math.cos(t * 0.8) * 0.7f;
            float gyw = hcy + (float) Math.sin(t * 1.1) * 0.7f;
            int gi = Math.round(gxw);
            int gj = Math.round(gyw);
            float ground = gi >= 0 && gi < GRID && gj >= 0 && gj < GRID ? height[gi][gj] : 0f;
            project(gxw, gyw, ground);
            path.reset();
            path.moveTo(x, y + s * 0.4f);
            path.lineTo(px + gTw * 0.55f, py);
            path.lineTo(px - gTw * 0.55f, py);
            path.close();
            paint.setColor(0x1CF4F8FF);
            c.drawPath(path, paint);
            groundPool(c, px, py, gTw * 0.7f, 0x55F4F8FF);
        }
        int bodyCol = night ? 0xFF2A3446 : 0xFFE0582E;
        paint.setStrokeWidth(s * 0.18f);
        paint.setColor(bodyCol);
        c.drawLine(x - dir * s * 0.4f, y, x - dir * s * 1.7f, y - s * 0.18f, paint);
        c.drawRect(x - dir * s * 1.75f - s * 0.08f, y - s * 0.55f, x - dir * s * 1.6f + s * 0.08f,
                y - s * 0.1f, paint);
        c.drawOval(x - s * 0.7f, y - s * 0.38f, x + s * 0.7f, y + s * 0.38f, paint);
        paint.setColor(night ? 0xFFFFE6A8 : 0xFF9FC4DA);
        c.drawOval(x + dir * s * 0.05f, y - s * 0.3f, x + dir * s * 0.62f, y + s * 0.08f, paint);
        paint.setStrokeWidth(Math.max(dp(1.2f), s * 0.08f));
        paint.setColor(0xFF2A2F3A);
        c.drawLine(x - s * 0.6f, y + s * 0.58f, x + s * 0.6f, y + s * 0.58f, paint);
        c.drawLine(x, y - s * 0.38f, x, y - s * 0.55f, paint);
        float blade = s * (0.4f + 1.4f * Math.abs((float) Math.cos(t * 31.0)));
        c.drawLine(x - blade, y - s * 0.56f, x + blade, y - s * 0.56f, paint);
        if (((int) (t * 1.6)) % 2 == 0) {
            glow(c, x - dir * s * 1.7f, y - s * 0.2f, s * 0.9f, 0x99FF4D4D);
        }
        if (!night && tod > 0.3f) {
            // Gulls circling the crane's head.
            project(MAST_X, MAST_Y, jibZ + 2.2f);
            float ccx = px;
            float ccy = py;
            float rxg = Math.max(dp(40f), gTw * 1.1f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2f));
            paint.setColor(0xCC1A2230);
            for (int b = 0; b < 3; b++) {
                double a = t * (0.8 + b * 0.13) + b * 2.1;
                float bx = ccx + (float) Math.cos(a) * rxg * (1f + b * 0.18f);
                float by = ccy + (float) Math.sin(a) * rxg * 0.32f - b * dp(10f);
                float flap = (float) Math.sin(t * 8.5 + b * 1.3) * dp(5f);
                c.drawLine(bx - dp(9f), by - flap, bx, by, paint);
                c.drawLine(bx, by, bx + dp(9f), by - flap, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /* ---------------------------------------------------------------- scenery ---------- */

    /**
     * 3.19.5: the sky was empty. Clouds drift by day, a plane crosses with blinking lights and a
     * contrail, a flock passes, and at night searchlights sweep and the odd shooting star falls.
     */
    private void drawSkyTraffic(Canvas c, float w, float h, float tod) {
        double t = sessionSeconds;
        // Clouds: a shaded base, three puffs and a lit crown. At night they are dark, moonlit at the
        // top edge only, where a flat grey oval read as a saucer against the stars.
        int body = blend(0xFF2A3350, 0xFFF4F7FB, tod);
        int shade = blend(0xFF161C30, 0xFFC4D0DE, tod);
        int lit = blend(0xFF55607E, 0xFFFFFFFF, tod);
        int cloudAlpha = (int) (90 + 120 * tod);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 5; i++) {
            float span = w + dp(400f);
            float cx = (float) (((i * 431 + 60) + t * dp(6f + i * 2f)) % span) - dp(200f);
            float cy = h * (0.10f + (i % 3) * 0.08f);
            float sc = 0.7f + (i % 2) * 0.4f;
            paint.setColor((cloudAlpha << 24) | (shade & 0xFFFFFF));
            c.drawOval(cx - dp(80f) * sc, cy - dp(10f) * sc, cx + dp(80f) * sc, cy + dp(13f) * sc, paint);
            paint.setColor((cloudAlpha << 24) | (body & 0xFFFFFF));
            c.drawOval(cx - dp(62f) * sc, cy - dp(22f) * sc, cx - dp(4f) * sc, cy + dp(6f) * sc, paint);
            c.drawOval(cx - dp(30f) * sc, cy - dp(34f) * sc, cx + dp(36f) * sc, cy + dp(4f) * sc, paint);
            c.drawOval(cx + dp(14f) * sc, cy - dp(20f) * sc, cx + dp(66f) * sc, cy + dp(6f) * sc, paint);
            paint.setColor(((cloudAlpha * 2 / 3) << 24) | (lit & 0xFFFFFF));
            c.drawOval(cx - dp(22f) * sc, cy - dp(32f) * sc, cx + dp(22f) * sc, cy - dp(14f) * sc, paint);
        }
        // A plane every 24 s, left to right, high up.
        double lap = (t % 24) / 24;
        float px0 = (float) (-dp(80f) + (w + dp(160f)) * lap);
        float py0 = h * 0.08f + (float) lap * h * 0.04f;
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0x55FFFFFF);
        c.drawLine(px0 - dp(160f), py0 + dp(3f), px0 - dp(20f), py0, paint);
        paint.setColor(tod > 0.4f ? 0xFFE9EEF5 : 0xFF3A4660);
        c.drawRoundRect(px0 - dp(18f), py0 - dp(3f), px0 + dp(18f), py0 + dp(3f), dp(3f), dp(3f), paint);
        c.drawRect(px0 - dp(4f), py0 - dp(10f), px0 + dp(4f), py0 + dp(10f), paint);
        if (((int) (t * 2)) % 2 == 0) {
            paint.setColor(0xFFFF4A4A);
            c.drawCircle(px0 - dp(1f), py0 - dp(10f), dp(2.5f), paint);
            paint.setColor(0xFF4AFF7A);
            c.drawCircle(px0 - dp(1f), py0 + dp(10f), dp(2.5f), paint);
        }
        if (tod > 0.3f) {
            // Birds by day.
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xAA1A2230);
            float fx0 = (float) (w - ((t * dp(40f)) % (w + dp(300f))));
            for (int b = 0; b < 6; b++) {
                float bx = fx0 + b * dp(22f) + (b % 2) * dp(8f);
                float by = h * 0.22f + (b % 3) * dp(9f);
                float flap = (float) Math.sin(t * 8 + b) * dp(4f);
                c.drawLine(bx - dp(7f), by - flap, bx, by, paint);
                c.drawLine(bx, by, bx + dp(7f), by - flap, paint);
            }
            paint.setStyle(Paint.Style.FILL);
        } else {
            // Searchlights from the city, and a shooting star now and then.
            for (int k = 0; k < 2; k++) {
                double a = -Math.PI / 2 + Math.sin(t * 0.5 + k * 2.2) * 0.5;
                float ox = w * (k == 0 ? 0.38f : 0.62f);
                float oy = h * 0.72f;
                float len = h * 0.9f;
                float tx = ox + (float) Math.cos(a) * len;
                float ty = oy + (float) Math.sin(a) * len;
                float nx = (float) -Math.sin(a) * dp(40f);
                float ny = (float) Math.cos(a) * dp(40f);
                path.reset();
                path.moveTo(ox, oy);
                path.lineTo(tx + nx, ty + ny);
                path.lineTo(tx - nx, ty - ny);
                path.close();
                paint.setColor(0x1ADFEBFF);
                c.drawPath(path, paint);
            }
            double star = (t % 9) / 9;
            if (star < 0.12) {
                float f = (float) (star / 0.12);
                float sx = w * 0.2f + f * w * 0.35f;
                float sy = h * 0.06f + f * h * 0.14f;
                paint.setStrokeWidth(dp(2f));
                paint.setColor(((int) (255 * (1 - f)) << 24) | 0xFFFFFF);
                c.drawLine(sx - dp(60f), sy - dp(24f), sx, sy, paint);
            }
        }
    }

    /**
     * 3.19.7: the left third of the tablet screen was bare beside the crane. A site fence with a
     * gate, a parked truck and a site hut fill it, a foreman walks the line, and floodlights wash
     * the ground at night - the building site the crane obviously belongs to.
     */
    private void drawSiteLife(Canvas c, float w, float h, float tod) {
        double t = activeSeconds;
        float ground = h * 0.86f;
        float left = w * 0.02f;
        float right = w * 0.30f;
        float lamp = lampLevel(tod);
        paint.setStyle(Paint.Style.FILL);
        // 3.25: the yard has a surface - packed gravel with a kerb along its front edge.
        paint.setColor(blend(0xFF1C1A18, 0xFF6A6252, tod));
        c.drawRect(left - dp(8f), ground - dp(4f), right + dp(8f), ground + dp(12f), paint);
        paint.setColor(blend(0xFF2C2A26, 0xFF8A8270, tod));
        c.drawRect(left - dp(8f), ground - dp(4f), right + dp(8f), ground - dp(2f), paint);
        paint.setColor(blend(0xFF343C48, 0xFFA4A8AE, tod));
        c.drawRect(left - dp(8f), ground + dp(10f), right + dp(8f), ground + dp(14f), paint);
        // Floodlights after dark: a mast, a twin-lamp head, a cone of light and a pool on the gravel.
        if (lamp > 0.02f) {
            for (int i = 0; i < 2; i++) {
                float lx = left + dp(40f) + i * dp(120f);
                float ly = ground - dp(75f);
                path.reset();
                path.moveTo(lx - dp(8f), ly + dp(4f));
                path.lineTo(lx + dp(8f), ly + dp(4f));
                path.lineTo(lx + dp(62f), ground);
                path.lineTo(lx - dp(62f), ground);
                path.close();
                paint.setColor(((int) (lamp * 0x1C) << 24) | 0xFFE6A8);
                c.drawPath(path, paint);
                groundPool(c, lx, ground + dp(2f), dp(80f), ((int) (lamp * 0x60) << 24) | 0xFFE6A8);
            }
        }
        for (int i = 0; i < 2; i++) {
            float lx = left + dp(40f) + i * dp(120f);
            paint.setColor(0xFF2A3446);
            c.drawRect(lx - dp(2f), ground - dp(70f), lx + dp(2f), ground, paint);
            c.drawRect(lx - dp(11f), ground - dp(72f), lx + dp(11f), ground - dp(70f), paint);
            for (int k = -1; k <= 1; k += 2) {
                float hx = lx + k * dp(6f);
                paint.setColor(0xFF1E2634);
                c.drawRect(hx - dp(5f), ground - dp(80f), hx + dp(5f), ground - dp(72f), paint);
                paint.setColor(blend(0xFF6E7684, 0xFFFFF1C4, lamp));
                c.drawRect(hx - dp(4f), ground - dp(75f), hx + dp(4f), ground - dp(72f), paint);
            }
            if (lamp > 0.02f) {
                glow(c, lx, ground - dp(74f), dp(22f), ((int) (lamp * 0x90) << 24) | 0xFFF1C4);
            }
        }
        // Site hut: shadow, a two-tone cabin with a roof overhang, a lit window and a door.
        paint.setColor(0x48000000);
        c.drawOval(left - dp(6f), ground - dp(4f), left + dp(96f), ground + dp(6f), paint);
        paint.setColor(blend(0xFF3A404C, 0xFF7E8694, tod));
        c.drawRect(left, ground - dp(46f), left + dp(86f), ground, paint);
        paint.setColor(blend(0xFF2E3440, 0xFF666E7C, tod));
        c.drawRect(left, ground - dp(12f), left + dp(86f), ground, paint);
        paint.setColor(blend(0xFF262C36, 0xFF4C535E, tod));
        c.drawRect(left - dp(5f), ground - dp(53f), left + dp(91f), ground - dp(45f), paint);
        paint.setColor(blend(0xFF3A424E, 0xFF7C8492, tod));
        c.drawRect(left - dp(5f), ground - dp(53f), left + dp(91f), ground - dp(51f), paint);
        paint.setColor(ACCENT);
        c.drawRect(left, ground - dp(44f), left + dp(86f), ground - dp(41f), paint);
        boolean hutLit = tod < 0.5f;
        if (hutLit) {
            glow(c, left + dp(21f), ground - dp(28f), dp(26f), 0x55FFE6A8);
        }
        paint.setColor(hutLit ? 0xFFFFE6A8 : blend(0xFF2A3446, 0xFF8FB0CC, tod));
        c.drawRect(left + dp(12f), ground - dp(36f), left + dp(30f), ground - dp(20f), paint);
        paint.setColor(0xFF2A3446);
        c.drawRect(left + dp(20.5f), ground - dp(36f), left + dp(21.5f), ground - dp(20f), paint);
        paint.setColor(0xFF35404E);
        c.drawRect(left + dp(52f), ground - dp(34f), left + dp(72f), ground, paint);
        paint.setColor(0xFFB9C2CE);
        c.drawCircle(left + dp(68f), ground - dp(17f), dp(1.5f), paint);
        // Materials inside the fence: a stack of steel beams and a pallet of bricks.
        float mx = left + dp(214f);
        paint.setColor(0x40000000);
        c.drawOval(mx - dp(6f), ground - dp(4f), mx + dp(140f), ground + dp(5f), paint);
        for (int k = 0; k < 3; k++) {
            float by = ground - dp(6f) - k * dp(6f);
            float inset = k * dp(8f);
            paint.setColor(k == 1 ? 0xFF8A4E36 : 0xFF6E7684);
            c.drawRect(mx + inset, by - dp(5f), mx + dp(86f) - inset * 0.5f, by, paint);
            paint.setColor(0x40FFFFFF);
            c.drawRect(mx + inset, by - dp(5f), mx + dp(86f) - inset * 0.5f, by - dp(4f), paint);
        }
        float bx0 = mx + dp(98f);
        paint.setColor(0xFF6B4A2E);
        c.drawRect(bx0 - dp(2f), ground - dp(4f), bx0 + dp(36f), ground, paint);
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 3; k++) {
                float bx = bx0 + k * dp(11.5f) + (r % 2) * dp(2f);
                float by = ground - dp(4f) - r * dp(6f);
                paint.setColor(blend(0xFF5A2A22, 0xFFB4563E, tod * 0.8f + 0.2f * ((r + k) % 2)));
                c.drawRect(bx, by - dp(5f), bx + dp(10.5f), by, paint);
            }
        }
        // Fence: posts, two rails and a mesh between them, with a gap for the gate.
        float gate0 = left + dp(150f);
        float gate1 = left + dp(196f);
        paint.setColor(0x22C8D2DC);
        c.drawRect(left + dp(96f), ground - dp(30f), gate0 + dp(3f), ground, paint);
        c.drawRect(gate1, ground - dp(30f), right, ground, paint);
        paint.setColor(0xFF5A6472);
        for (float fx0 = left + dp(96f); fx0 < right; fx0 += dp(18f)) {
            if (fx0 > gate0 && fx0 < gate1) {
                continue;
            }
            c.drawRect(fx0, ground - dp(32f), fx0 + dp(3f), ground, paint);
        }
        c.drawRect(left + dp(96f), ground - dp(30f), gate0 + dp(3f), ground - dp(27f), paint);
        c.drawRect(gate1, ground - dp(30f), right, ground - dp(27f), paint);
        c.drawRect(left + dp(96f), ground - dp(6f), gate0 + dp(3f), ground - dp(4f), paint);
        c.drawRect(gate1, ground - dp(6f), right, ground - dp(4f), paint);
        // Hazard barrier across the top of the gate and a cone each side.
        float barY = ground - dp(22f);
        for (int k = 0; k < 4; k++) {
            float x0 = gate0 + dp(4f) + k * dp(10.5f);
            paint.setColor(k % 2 == 0 ? 0xFFF0B132 : 0xFF1E2634);
            c.drawRect(x0, barY, x0 + dp(10.5f), barY + dp(5f), paint);
        }
        for (int k = 0; k < 2; k++) {
            float cx = k == 0 ? gate0 + dp(10f) : gate1 - dp(8f);
            path.reset();
            path.moveTo(cx - dp(6f), ground);
            path.lineTo(cx + dp(6f), ground);
            path.lineTo(cx + dp(1.5f), ground - dp(15f));
            path.lineTo(cx - dp(1.5f), ground - dp(15f));
            path.close();
            paint.setColor(0xFFE0582E);
            c.drawPath(path, paint);
            paint.setColor(0xFFF4F1E8);
            c.drawRect(cx - dp(3.6f), ground - dp(9f), cx + dp(3.6f), ground - dp(6.5f), paint);
        }
        // A concrete mixer parked by the fence: its drum turns faster the harder you row.
        float tx = right - dp(78f);
        paint.setColor(0x50000000);
        c.drawOval(tx - dp(4f), ground - dp(4f), tx + dp(80f), ground + dp(5f), paint);
        paint.setColor(0xFF2A2F3A);
        c.drawRect(tx + dp(2f), ground - dp(14f), tx + dp(76f), ground - dp(8f), paint);
        paint.setColor(0xFFE0582E);
        c.drawRoundRect(tx, ground - dp(32f), tx + dp(26f), ground - dp(8f), dp(4f), dp(4f), paint);
        paint.setColor(0xFFB8441E);
        c.drawRect(tx + dp(18f), ground - dp(32f) + dp(4f), tx + dp(26f), ground - dp(8f), paint);
        paint.setColor(tod > 0.4f ? 0xFF8FB0CC : 0xFF2A3446);
        c.drawRoundRect(tx + dp(3f), ground - dp(29f), tx + dp(15f), ground - dp(20f), dp(2f), dp(2f), paint);
        if (lamp > 0.02f) {
            glow(c, tx, ground - dp(14f), dp(16f), ((int) (lamp * 0x88) << 24) | 0xFFF1C4);
        }
        float dx0 = tx + dp(28f);
        float dx1 = tx + dp(76f);
        float dcy = ground - dp(24f);
        float dhh = dp(11f);
        paint.setColor(0xFFB9C0CA);
        c.drawOval(dx0, dcy - dhh, dx1, dcy + dhh, paint);
        paint.setColor(0xFF8C94A0);
        c.drawOval(dx0 + dp(2f), dcy, dx1 - dp(2f), dcy + dhh, paint);
        paint.setColor(0x66FFFFFF);
        c.drawOval(dx0 + dp(8f), dcy - dhh + dp(2f), dx1 - dp(10f), dcy - dhh + dp(6f), paint);
        paint.setStrokeWidth(dp(2.2f));
        paint.setColor(0xFFE0582E);
        float dw = dx1 - dx0;
        for (int k = 0; k < 4; k++) {
            float u = (float) (((k / 4.0) + mixerSpin) % 1.0);
            float x = dx0 + dw * (0.08f + 0.84f * u);
            float e = 2f * u - 1f;
            float hh = dhh * (float) Math.sqrt(Math.max(0f, 1f - e * e)) * 0.8f;
            c.drawLine(x - dp(3f), dcy - hh, x + dp(3f), dcy + hh, paint);
        }
        paint.setColor(0xFF6E7684);
        c.drawRect(dx1 - dp(2f), dcy - dp(6f), dx1 + dp(3f), dcy + dp(4f), paint);
        for (int k = 0; k < 3; k++) {
            float wx = k == 0 ? tx + dp(12f) : tx + dp(48f) + (k - 1) * dp(16f);
            paint.setColor(0xFF1E232C);
            c.drawCircle(wx, ground - dp(6f), dp(6f), paint);
            paint.setColor(0xFF9AA5B1);
            c.drawCircle(wx, ground - dp(6f), dp(2.4f), paint);
        }
        // Foreman pacing the fence line, turning at each end.
        float span = right - left - dp(130f);
        float walk = (float) ((t * dp(26f)) % (span * 2));
        float fxp = left + dp(104f) + (walk < span ? walk : span * 2 - walk);
        boolean facing = walk < span;
        float step = (float) Math.sin(t * 6) * dp(4f);
        paint.setColor(0x48000000);
        c.drawOval(fxp - dp(8f), ground - dp(2f), fxp + dp(8f), ground + dp(3f), paint);
        paint.setColor(0xFF2A2F3A);
        c.drawRect(fxp - dp(4f) + step, ground - dp(12f), fxp - dp(1f) + step, ground, paint);
        c.drawRect(fxp + dp(1f) - step, ground - dp(12f), fxp + dp(4f) - step, ground, paint);
        paint.setColor(0xFFF5C518);
        c.drawRoundRect(fxp - dp(5.5f), ground - dp(26f), fxp + dp(5.5f), ground - dp(11f), dp(2f), dp(2f), paint);
        paint.setColor(0xFFE6EDF7);
        c.drawRect(fxp - dp(5.5f), ground - dp(19f), fxp + dp(5.5f), ground - dp(17.5f), paint);
        paint.setColor(0xFFF1C27D);
        c.drawCircle(fxp, ground - dp(31f), dp(5f), paint);
        paint.setColor(0xFFF5C518);
        c.drawArc(fxp - dp(6f), ground - dp(39f), fxp + dp(6f), ground - dp(27f), 180, 180, true, paint);
        c.drawRect(fxp - dp(7.5f), ground - dp(33.5f), fxp + dp(7.5f), ground - dp(32f), paint);
        paint.setColor(0xFF2A2F3A);
        c.drawCircle(fxp + (facing ? dp(2f) : -dp(2f)), ground - dp(31f), dp(1.2f), paint);
    }

    /* ---------------------------------------------------------------- HUD ---------- */

    private void drawHud(Canvas c, float w, float h) {
        // Its own card (3.25.0): it is the one HUD figure drawn over the city's centre, and on a tall
        // city it was printed straight onto the rooftops and could not be read.
        panel(c, w * 0.5f - dp(118f), dp(2f), w * 0.5f + dp(118f), dp(58f));
        // 3.26: the counter ticks when the flying "+N" reaches it, with a pop, so the rower sees the
        // block they just landed arrive in the total instead of the number silently changing.
        float pop = counterPop * counterPop;
        if (pop > 0.02f) {
            glow(c, w * 0.5f, dp(30f), dp(120f), ((int) (pop * 0x70) << 24) | 0x35D0BA);
        }
        int unlanded = 0;
        for (int i = 0; i < falling.size(); i++) {
            unlanded += falling.get(i).units;
        }
        bold(c, String.valueOf(lifetime - unlanded - flyUnits), w * 0.5f, dp(34f) + dp(3f) * pop,
                34f * (1f + 0.25f * pop), pop > 0.4f ? blend(ACCENT, 0xFFFFFFFF, pop) : ACCENT,
                Paint.Align.CENTER);
        label(c, "BLOCKS IN THE CITY", w * 0.5f, dp(48f), 9f, FAINT, Paint.Align.CENTER);
        String next = null;
        if (lifetime < PARK_AT) {
            next = "PARK OPENS IN " + (PARK_AT - lifetime) + " BLOCKS";
        } else if (lifetime < BRIDGE_AT) {
            next = "RIVER AND BRIDGE OPEN IN " + (BRIDGE_AT - lifetime) + " BLOCKS";
        } else if (lifetime >= GRID * GRID * maxHeight()) {
            next = "EVERY PLOT IS BUILT - ROW FOR THE LANDMARK";
        }
        if (next != null) {
            bold(c, next, w * 0.5f, dp(66f), 10f, WARN, Paint.Align.CENTER);
        }

        drawHopper(c, w, h);
        drawTodayTower(c, w, h);
        drawLandmarkPanel(c, w);
        drawPhotoButton(c);
        drawRatingPanel(c, w);
        drawWeekPanel(c);
        drawRequestCard(c, w);
        drawCentrePanel(c, w);

        float fy = h - dp(12f);
        float col = w / 5f;
        stat(c, col * 0.5f, fy, String.valueOf(placedThisSession), "THIS SESSION");
        stat(c, col * 1.5f, fy, tallest + " floors", "TALLEST");
        stat(c, col * 2.5f, fy, String.valueOf(population), "RESIDENTS");
        stat(c, col * 3.5f, fy, String.valueOf(civicCount), "CIVIC BUILDINGS");
        stat(c, col * 4.5f, fy, damageTotal > 0 ? damageTotal + " broken"
                : (falling.isEmpty() ? "--" : String.valueOf(falling.size())),
                damageTotal > 0 ? "REPAIRS DUE" : "IN THE AIR");
        drawFlyers(c, w);
    }

    /* ---------------------------------------------------------------- HUD panels ---------- */

    /**
     * 3.25: one look for every HUD card - rounded, a dark vertical gradient in the app's panel
     * colour, a hairline outline and a lighter top edge - in place of flat translucent black boxes.
     */
    private void panel(Canvas c, float l, float t, float r, float b) {
        float rad = dp(10f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(panelGradient(t, b));
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x661C2736);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x2EFFFFFF);
        c.drawRect(l + rad, t, r - rad, t + dp(1f), paint);
    }

    private LinearGradient panelGradient(float t, float b) {
        int kt = (int) t;
        int kb = (int) b;
        for (int i = 0; i < panelShader.length; i++) {
            if (panelShader[i] != null && panelKeyT[i] == kt && panelKeyB[i] == kb) {
                return panelShader[i];
            }
        }
        int i = panelNext;
        panelNext = (panelNext + 1) % panelShader.length;
        panelShader[i] = new LinearGradient(0, kt, 0, kb, 0xD8152031, 0xD80A0F18, Shader.TileMode.CLAMP);
        panelKeyT[i] = kt;
        panelKeyB[i] = kb;
        return panelShader[i];
    }

    /** A rounded progress bar: track, fill, and a gloss along the top of the fill. */
    private void bar(Canvas c, float l, float t, float r, float b, float f, int col) {
        float rad = (b - t) / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        float x = l + (r - l) * Math.max(0f, Math.min(1f, f));
        if (x <= l) {
            return;
        }
        paint.setColor(col);
        c.drawRoundRect(l, t, x, b, rad, rad, paint);
        if (x - l > rad * 2.4f) {
            paint.setColor(0x44FFFFFF);
            float gh = (b - t) * 0.3f;
            c.drawRoundRect(l + rad * 0.7f, t + (b - t) * 0.14f, x - rad * 0.7f, t + (b - t) * 0.14f + gh,
                    gh / 2f, gh / 2f, paint);
        }
    }

    /** Stars, the tier's name, and what the next one unlocks. */
    private void drawRatingPanel(Canvas c, float w) {
        float x0 = dp(132f);
        float y = dp(26f);
        paint.setStyle(Paint.Style.FILL);
        float starX = x0;
        for (int i = 0; i < RATING_NAMES.length; i++) {
            float fill = Math.max(0f, Math.min(1f, ratingShown - i + 1f));
            float pulse = i == ratingTier ? 1f + ratingFlash * 0.25f : 1f;
            star(c, starX + i * dp(22f), y, dp(9f) * pulse, fill);
        }
        float tx = x0 + RATING_NAMES.length * dp(22f) + dp(6f);
        bold(c, RATING_NAMES[ratingTier], tx, y + dp(5f), 14f,
                ratingFlash > 0f ? 0xFFFFD24A : TEXT, Paint.Align.LEFT);
        float next = ratingToNext();
        String line = next < 0
                ? "TOP RATING - " + STYLE_NAMES[ratingTier] + ", " + maxHeight() + " FLOOR LIMIT"
                : STYLE_NAMES[ratingTier] + "  -  " + (int) Math.ceil(next) + " TO "
                        + RATING_NAMES[ratingTier + 1] + " (" + STYLE_NAMES[ratingTier + 1] + ")";
        label(c, line, tx, y + dp(20f), 8.5f, next < 0 ? ACCENT : DIM, Paint.Align.LEFT);
    }

    private void star(Canvas c, float cx, float cy, float r, float fill) {
        path.reset();
        for (int i = 0; i < 10; i++) {
            double a = -Math.PI / 2 + i * Math.PI / 5;
            float rr = (i % 2 == 0) ? r : r * 0.45f;
            float x = cx + (float) Math.cos(a) * rr;
            float y = cy + (float) Math.sin(a) * rr;
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(blend(0xFF2A3446, 0xFFFFD24A, fill));
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x66E6EDF7);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** This week's floors beside last week's, as two stacks that grow while you row. */
    private void drawWeekPanel(Canvas c) {
        float x0 = dp(206f);
        float y0 = dp(58f);
        float wpx = dp(268f);
        float hpx = dp(96f);
        panel(c, x0, y0, x0 + wpx, y0 + hpx);
        label(c, "THIS WEEK", x0 + dp(10f), y0 + dp(14f), 8.5f, FAINT, Paint.Align.LEFT);
        String verdict;
        int colr;
        if (lastWeekFloors <= 0) {
            verdict = "FIRST WEEK";
            colr = DIM;
        } else if (weekFloors >= lastWeekFloors) {
            verdict = "+" + (weekFloors - lastWeekFloors) + " AHEAD";
            colr = ACCENT;
        } else {
            verdict = (lastWeekFloors - weekFloors) + " TO BEAT";
            colr = WARN;
        }
        bold(c, verdict, x0 + wpx - dp(10f), y0 + dp(15f), 10f, colr, Paint.Align.RIGHT);

        float base = y0 + hpx - dp(20f);
        float top = y0 + dp(24f);
        float scale = Math.max(1f, Math.max(weekBarA, weekBarB));
        float bw = dp(54f);
        for (int i = 0; i < 2; i++) {
            float v = i == 0 ? weekBarA : weekBarB;
            float bx = x0 + dp(34f) + i * dp(96f);
            float bh2 = (base - top) * Math.min(1f, v / scale);
            paint.setColor(0x22FFFFFF);
            c.drawRect(bx, top, bx + bw, base, paint);
            paint.setColor(i == 0 ? (passedLastWeek ? 0xFF35D0BA : 0xFF6F8CFF) : 0xFF5D6B80);
            c.drawRect(bx, base - bh2, bx + bw, base, paint);
            if (bh2 > dp(2f)) {
                // Lit from the right like the city: a highlight down one edge, shade down the other.
                paint.setColor(0x30FFFFFF);
                c.drawRect(bx + bw - dp(8f), base - bh2, bx + bw - dp(3f), base, paint);
                paint.setColor(0x26000000);
                c.drawRect(bx, base - bh2, bx + dp(6f), base, paint);
            }
            // Floor lines, so the column reads as a stack of storeys rather than a bar.
            paint.setColor(0x33000000);
            for (float yy = base - dp(6f); yy > base - bh2; yy -= dp(6f)) {
                c.drawRect(bx, yy, bx + bw, yy + dp(1f), paint);
            }
            if (i == 0 && passedLastWeek) {
                glow(c, bx + bw / 2f, base - bh2, dp(30f), 0x66FFD24A);
            }
            // A full column would push its figure up into the panel's title: it goes inside instead.
            float numY = base - bh2 - dp(5f);
            if (numY < top + dp(4f)) {
                numY = base - bh2 + dp(15f);
            }
            bold(c, String.valueOf(i == 0 ? weekFloors : lastWeekFloors), bx + bw / 2f,
                    numY, 11f, i == 0 ? TEXT : DIM, Paint.Align.CENTER);
            label(c, i == 0 ? "NOW" : "LAST WEEK", bx + bw / 2f, base + dp(13f), 8f, FAINT,
                    Paint.Align.CENTER);
        }
        // Last week's line drawn across this week's column: the bar to clear.
        if (lastWeekFloors > 0) {
            float ly = base - (base - top) * Math.min(1f, weekBarB / scale);
            paint.setColor(0x99FFD24A);
            c.drawRect(x0 + dp(28f), ly - dp(1f), x0 + dp(96f), ly + dp(1f), paint);
        }
    }

    /** The citizens' ask, top right under the landmark. */
    private void drawRequestCard(Canvas c, float w) {
        float x0 = w - dp(392f);
        float x1 = w - dp(96f);
        float y0 = dp(122f);
        panel(c, x0, y0, x1, y0 + dp(80f));
        if (!requestOpen) {
            label(c, "THE CITIZENS", x0 + dp(12f), y0 + dp(20f), 8.5f, FAINT, Paint.Align.LEFT);
            String line = !hasClockStarted() ? "A DELEGATION IS ON ITS WAY"
                    : requestCooldown > 0f ? "TALKING IT OVER - " + (int) Math.ceil(requestCooldown) + "s"
                    : "NOTHING ASKED FOR";
            bold(c, line, x0 + dp(12f), y0 + dp(42f), 12f, DIM, Paint.Align.LEFT);
            label(c, requestsThisSession + " GRANTED TODAY  -  " + civicCount + " IN THE CITY",
                    x0 + dp(12f), y0 + dp(64f), 8.5f, FAINT, Paint.Align.LEFT);
            return;
        }
        int done = Math.max(0, placedThisSession - requestBase);
        float f = Math.min(1f, done / (float) Math.max(1, requestNeed));
        int col = CIVIC_COLORS[requestKind];
        label(c, "THE CITIZENS ASK FOR", x0 + dp(12f), y0 + dp(20f), 8.5f, FAINT, Paint.Align.LEFT);
        float bob = (float) Math.sin(requestPulse * 3.0) * dp(1.5f);
        bold(c, CIVIC_NAMES[requestKind], x0 + dp(12f), y0 + dp(42f) + bob, 17f, col, Paint.Align.LEFT);
        bold(c, done + " / " + requestNeed, x1 - dp(12f), y0 + dp(42f), 15f,
                f >= 1f ? ACCENT : TEXT, Paint.Align.RIGHT);
        float by = y0 + dp(54f);
        bar(c, x0 + dp(12f), by, x1 - dp(12f), by + dp(9f), f, col);
        label(c, "FLOORS THIS SESSION - IT GOES ON YOUR TALLEST NEW TOWER", x0 + dp(12f),
                by + dp(22f), 8f, FAINT, Paint.Align.LEFT);
    }

    /**
     * The middle of the top bar: a rush hour if one is running or offered, the storm if one is
     * overhead, and the repair queue while anything is broken. They never overlap - a storm cannot
     * start during a rush, and a rush cannot be started during a storm or with repairs outstanding.
     */
    private void drawCentrePanel(Canvas c, float w) {
        float cx = w * 0.5f;
        float x0 = cx - dp(200f);
        float x1 = cx + dp(200f);
        float y0 = dp(80f);
        rushBtn.setEmpty();
        paint.setStyle(Paint.Style.FILL);

        if (rushRunning) {
            int done = Math.max(0, placedThisSession - rushBase);
            float f = Math.min(1f, done / (float) Math.max(1, rushTarget));
            float elapsed = 1f - Math.max(0f, rushLeft) / RUSH_SECONDS;
            boolean behind = f < elapsed;
            panel(c, x0, y0, x1, y0 + dp(78f));
            int secs = (int) Math.ceil(Math.max(0f, rushLeft));
            boolean urgent = secs <= 10;
            float beat = urgent ? 1f + 0.12f * (float) Math.abs(Math.sin(sessionSeconds * 6)) : 1f;
            bold(c, "RUSH HOUR", x0 + dp(14f), y0 + dp(24f), 13f, 0xFFFFD24A, Paint.Align.LEFT);
            bold(c, clock(secs), x1 - dp(14f), y0 + dp(26f), 18f * beat,
                    urgent ? BAD : TEXT, Paint.Align.RIGHT);
            bold(c, done + " / " + rushTarget + " FLOORS", cx, y0 + dp(24f), 14f,
                    behind ? WARN : ACCENT, Paint.Align.CENTER);
            float by = y0 + dp(36f);
            bar(c, x0 + dp(14f), by, x1 - dp(14f), by + dp(14f), f, behind ? WARN : ACCENT);
            // The pace line: where the city expects you to be this second.
            float px2 = x0 + dp(14f) + (x1 - x0 - dp(28f)) * Math.min(1f, elapsed);
            paint.setColor(0xFFFFFFFF);
            c.drawRect(px2 - dp(1.5f), by - dp(4f), px2 + dp(1.5f), by + dp(18f), paint);
            label(c, behind ? "BEHIND THE PACE - PULL" : "AHEAD OF THE PACE", cx, y0 + dp(66f), 9f,
                    behind ? WARN : ACCENT, Paint.Align.CENTER);
            return;
        }

        if (stormPhase != STORM_NONE) {
            panel(c, x0, y0, x1, y0 + dp(78f));
            String title = stormPhase == STORM_WARNING ? "STORM INCOMING"
                    : stormPhase == STORM_OVERHEAD ? "STORM OVERHEAD" : "STORM CLEARING";
            bold(c, title, x0 + dp(14f), y0 + dp(24f), 13f, stormPhase == STORM_OVERHEAD ? BAD : WARN,
                    Paint.Align.LEFT);
            if (stormPhase == STORM_OVERHEAD) {
                bold(c, "NEXT BOLT " + (int) Math.ceil(Math.max(0f, strikeIn)) + "s", x1 - dp(14f),
                        y0 + dp(24f), 13f, strikeIn < 2f ? BAD : TEXT, Paint.Align.RIGHT);
            } else {
                bold(c, (int) Math.ceil(Math.max(0f, stormT)) + "s", x1 - dp(14f), y0 + dp(24f), 13f,
                        TEXT, Paint.Align.RIGHT);
            }
            float by = y0 + dp(36f);
            bar(c, x0 + dp(14f), by, x1 - dp(14f), by + dp(14f), shield,
                    shield > 0.55f ? 0xFF7FD8FF : shield > 0.25f ? WARN : BAD);
            label(c, "STORM SHIELD - YOUR POWER RIGHT NOW", x0 + dp(14f), y0 + dp(66f), 9f,
                    shield > 0.55f ? ACCENT : WARN, Paint.Align.LEFT);
            if (stormNoteT > 0f && stormNote != null) {
                bold(c, stormNote, x1 - dp(14f), y0 + dp(68f), 14f,
                        stormNote.startsWith("-") ? BAD : 0xFF7FD8FF, Paint.Align.RIGHT);
            }
            return;
        }

        if (damageTotal > 0) {
            panel(c, x0, y0, x1, y0 + dp(60f));
            bold(c, "REPAIRS", x0 + dp(14f), y0 + dp(24f), 13f, WARN, Paint.Align.LEFT);
            bold(c, damageTotal + (damageTotal == 1 ? " FLOOR" : " FLOORS"), x1 - dp(14f),
                    y0 + dp(24f), 14f, WARN, Paint.Align.RIGHT);
            float by = y0 + dp(32f);
            float f = Math.min(1f, concrete / REPAIR_COST);
            bar(c, x0 + dp(14f), by, x1 - dp(14f), by + dp(10f), f, WARN);
            label(c, "EVERY STROKE GOES INTO THE REPAIRS - NOTHING NEW UNTIL THEY ARE DONE",
                    cx, y0 + dp(54f), 8.5f, FAINT, Paint.Align.CENTER);
            return;
        }

        // Idle: the offer, on a card so it stays readable over the tops of a tall city.
        panel(c, x0, y0 - dp(8f), x1, y0 + dp(68f));
        rushBtn.set(cx - dp(120f), y0, cx + dp(120f), y0 + dp(44f));
        boolean ready = rushAvailable();
        float pulse = ready ? 0.5f + 0.5f * (float) Math.abs(Math.sin(sessionSeconds * 2.2)) : 0f;
        paint.setColor(ready ? (((int) (40 + 60 * pulse)) << 24) | 0xFFD24A : 0x33000000);
        c.drawRoundRect(rushBtn, dp(10f), dp(10f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.4f));
        paint.setColor(ready ? 0xFFFFD24A : 0x44E6EDF7);
        c.drawRoundRect(rushBtn, dp(10f), dp(10f), paint);
        paint.setStyle(Paint.Style.FILL);
        String offer = ready ? "START RUSH HOUR"
                : !hasClockStarted() ? "ROW TO WAKE THE CITY"
                : rushCooldown > 0f ? "RUSH HOUR IN " + (int) Math.ceil(rushCooldown) + "s"
                : "RUSH HOUR UNAVAILABLE";
        bold(c, offer, cx, y0 + dp(27f), 14f, ready ? 0xFFFFD24A : DIM, Paint.Align.CENTER);
        label(c, rushWins + " CLEARED  -  BEST " + rushBestFloors + " FLOORS IN TWO MINUTES", cx,
                y0 + dp(58f), 8.5f, FAINT, Paint.Align.CENTER);
    }

    private void drawLandmarkPanel(Canvas c, float w) {
        float x0 = w - dp(360f);
        float x1 = w - dp(100f);
        float y = dp(22f);
        panel(c, x0 - dp(12f), y - dp(16f), x1 + dp(12f), y + dp(landmarkDone ? 60f : 72f));
        label(c, "THIS WEEK'S LANDMARK", x0, y, 8.5f, FAINT, Paint.Align.LEFT);
        label(c, landmarksBuilt + " BUILT", x1, y, 8.5f, FAINT, Paint.Align.RIGHT);
        bold(c, LANDMARK_NAMES[landmarkKind], x0, y + dp(18f), 14f, TEXT, Paint.Align.LEFT);
        float f = landmarkFraction();
        float by = y + dp(26f);
        bar(c, x0, by, x1, by + dp(9f), f, landmarkDone ? ACCENT : WARN);
        long now = System.currentTimeMillis();
        long localDays = (now + zone.getOffset(now)) / 86400000L;
        int daysLeft = (int) (7 - (localDays + 3) % 7);
        String line;
        if (landmarkDone) {
            line = "BUILT - A NEW ONE STARTS MONDAY";
        } else {
            double minutes = (landmarkTarget - landmarkWork) / Math.max(1.0, profile.typicalWatts()) / 60.0;
            line = Math.round(f * 100) + "%  -  ~" + (int) Math.ceil(minutes) + " MIN OF ROWING  -  "
                    + daysLeft + (daysLeft == 1 ? " DAY LEFT" : " DAYS LEFT");
        }
        label(c, line, x0, by + dp(22f), 8.5f, landmarkDone ? ACCENT : DIM, Paint.Align.LEFT);
        if (!landmarkDone) {
            label(c, "hard strokes lay gold stones", x0, by + dp(35f), 8f, FAINT, Paint.Align.LEFT);
        }
    }

    private void drawPhotoButton(Canvas c) {
        photoBtn.set(dp(14f), dp(12f), dp(118f), dp(46f));
        panel(c, photoBtn.left, photoBtn.top, photoBtn.right, photoBtn.bottom);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1.2f));
        paint.setColor(0x88E6EDF7);
        c.drawRoundRect(photoBtn, dp(10f), dp(10f), paint);
        // Camera glyph.
        float gx = photoBtn.left + dp(22f);
        float gy = photoBtn.centerY();
        c.drawRoundRect(gx - dp(10f), gy - dp(7f), gx + dp(10f), gy + dp(8f), dp(2f), dp(2f), paint);
        c.drawCircle(gx, gy + dp(0.5f), dp(4f), paint);
        paint.setStyle(Paint.Style.FILL);
        bold(c, "PHOTO", photoBtn.left + dp(40f), gy + dp(5f), 12f, TEXT, Paint.Align.LEFT);
    }

    private void drawBanner(Canvas c, float w, float h) {
        if (banner == null || bannerT <= 0f) {
            return;
        }
        float a = Math.min(1f, bannerT / 0.6f) * Math.min(1f, (3.5f - bannerT) / 0.3f + 0.2f);
        int alpha = (int) (255 * Math.max(0f, Math.min(1f, a)));
        float y = h * 0.30f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(((alpha * 150 / 255) << 24));
        c.drawRect(0, y - dp(38f), w, y + dp(16f), paint);
        bold(c, banner, w * 0.5f, y, 30f, (alpha << 24) | (WARN & 0xFFFFFF), Paint.Align.CENTER);
    }

    private static final String[] UNIT_LABELS = {"REPAIR", "1 FLOOR", "2 FLOORS", "3 FLOORS"};

    /**
     * The concrete hopper, top left (3.26: it used to hang from a HUD crane that stood alone at the
     * edge of the screen; the crane is in the city now). Concrete pours in at the rower's power -
     * thickest on the drive - and the floors the next block will have pop up when a strong stroke
     * earns a bigger one.
     */
    private void drawHopper(Canvas c, float w, float h) {
        float x0 = dp(14f);
        float y0 = dp(166f);
        float x1 = dp(304f);
        float y1 = dp(300f);
        panel(c, x0, y0, x1, y1);
        boolean repairing = damageTotal > 0;
        float full = Math.max(0f, Math.min(1f, concrete / (repairing ? REPAIR_COST : cost(nextUnits))));
        int fillCol = repairing ? WARN : nextUnits >= 3 ? ACCENT : nextUnits == 2 ? BLUE : WARN;
        label(c, "CONCRETE FOR THE NEXT BLOCK", x0 + dp(12f), y0 + dp(18f), 8.5f, FAINT, Paint.Align.LEFT);

        float top = y0 + dp(46f);
        float bot = y0 + dp(108f);
        float tl = x0 + dp(16f);
        float tr = x0 + dp(122f);
        float bl = x0 + dp(32f);
        float br = x0 + dp(106f);
        float xc = (tl + tr) * 0.5f;
        // The skip: back wall, then the concrete in it.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCC141B26);
        path.reset();
        path.moveTo(tl, top);
        path.lineTo(tr, top);
        path.lineTo(br, bot);
        path.lineTo(bl, bot);
        path.close();
        c.drawPath(path, paint);
        float ly = bot - (bot - top) * full;
        if (full > 0.01f) {
            float ll = bl + (tl - bl) * full;
            float lr = br + (tr - br) * full;
            paint.setColor(fillCol);
            path.reset();
            path.moveTo(ll, ly);
            path.lineTo(lr, ly);
            path.lineTo(br, bot);
            path.lineTo(bl, bot);
            path.close();
            c.drawPath(path, paint);
            // The surface of the pour catches the light, and ripples while it is being poured.
            float rip = pour * dp(2.5f) * (float) Math.sin(sessionSeconds * 14.0);
            paint.setColor(blend(fillCol, 0xFFFFFFFF, 0.4f));
            c.drawRect(ll, ly - dp(1f) + rip * 0.3f, lr, ly + dp(2.5f), paint);
            paint.setColor(0x30000000);
            c.drawRect(bl, bot - (bot - ly) * 0.35f, br, bot, paint);
        }
        // The chute and the stream out of it: as thick as the power going in right now.
        paint.setColor(0xFF5A6474);
        path.reset();
        path.moveTo(xc - dp(16f), y0 + dp(26f));
        path.lineTo(xc + dp(16f), y0 + dp(26f));
        path.lineTo(xc + dp(5f), y0 + dp(38f));
        path.lineTo(xc - dp(5f), y0 + dp(38f));
        path.close();
        c.drawPath(path, paint);
        if (pour > 0.03f) {
            float sw = dp(2f) + dp(8f) * pour;
            int sc = blend(fillCol, 0xFFFFFFFF, 0.15f);
            paint.setColor(((int) (90 + 165 * pour) << 24) | (sc & 0xFFFFFF));
            c.drawRect(xc - sw * 0.5f, y0 + dp(38f), xc + sw * 0.5f, ly, paint);
            for (int k = 0; k < 3; k++) {
                float u = (float) ((sessionSeconds * 2.6 + k / 3.0) % 1.0);
                float dy = y0 + dp(38f) + (ly - y0 - dp(38f)) * u;
                c.drawCircle(xc + (k - 1) * sw * 0.35f, dy, sw * 0.42f, paint);
            }
            // Splash where it lands.
            paint.setColor(((int) (140 * pour) << 24) | 0xFFFFFF);
            c.drawCircle(xc - sw, ly - dp(2f), dp(2f) * pour, paint);
            c.drawCircle(xc + sw, ly - dp(3f), dp(2f) * pour, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(0xFF5A6474);
        path.reset();
        path.moveTo(tl, top);
        path.lineTo(tr, top);
        path.lineTo(br, bot);
        path.lineTo(bl, bot);
        path.close();
        c.drawPath(path, paint);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x55B9C2CE);
        c.drawLine(tl + (tr - tl) / 3f, top, bl + (br - bl) / 3f, bot, paint);
        c.drawLine(tl + (tr - tl) * 2f / 3f, top, bl + (br - bl) * 2f / 3f, bot, paint);
        paint.setStyle(Paint.Style.FILL);

        // What the next block will be. A strong stroke that earns a bigger one makes it jump.
        float tx = x0 + dp(140f);
        label(c, repairing ? "ON THE HOOK" : "NEXT BLOCK", tx, y0 + dp(48f), 8.5f, FAINT, Paint.Align.LEFT);
        float pop = unitsPop * unitsPop;
        if (pop > 0.02f) {
            glow(c, tx + dp(50f), y0 + dp(70f), dp(70f), ((int) (pop * 0x88) << 24) | 0xFFD24A);
        }
        bold(c, UNIT_LABELS[repairing ? 0 : Math.max(1, Math.min(3, nextUnits))], tx,
                y0 + dp(78f), 16f * (1f + 0.35f * pop),
                repairing ? WARN : nextUnits > 1 ? (pop > 0.3f ? 0xFFFFD24A : ACCENT) : TEXT,
                Paint.Align.LEFT);
        boolean working = isClockRunning();
        String hint;
        int hintCol;
        if (!working) {
            hint = "CRANE IDLE - ROW TO BUILD";
            hintCol = WARN;
        } else if (repairing) {
            hint = damageTotal + " floors to put back";
            hintCol = WARN;
        } else if (stormPhase == STORM_OVERHEAD && shield < 0.5f) {
            hint = "THE SHIELD IS DOWN - PULL HARD";
            hintCol = BAD;
        } else {
            hint = "pull harder for bigger blocks";
            hintCol = FAINT;
        }
        label(c, hint, x0 + dp(12f), y1 - dp(12f), 8.5f, hintCol, Paint.Align.LEFT);
    }

    /** Each landed block's "+N" flies from its roof to the counter, which ticks as it arrives. */
    private void drawFlyers(Canvas c, float w) {
        float ex = w * 0.5f;
        float ey = dp(30f);
        for (int i = 0; i < flyT.length; i++) {
            float t = flyT[i];
            if (t < 0f) {
                continue;
            }
            float e = t * t * (3f - 2f * t);
            float x0 = flyX0[i];
            float y0 = flyY0[i];
            float cx = x0 + (ex - x0) * 0.2f;
            float cy = Math.min(y0, ey) - dp(110f);
            float a = (1f - e) * (1f - e);
            float b = 2f * (1f - e) * e;
            float cc = e * e;
            float x = a * x0 + b * cx + cc * ex;
            float y = a * y0 + b * cy + cc * ey;
            int u = Math.max(1, Math.min(PLUS.length, flyU[i]));
            float size = (u > 1 ? 24f : 20f) * (1f + 0.45f * (float) Math.sin(Math.PI * Math.min(1f, t * 1.8f)));
            int col = u > 1 ? 0xFFFFD24A : 0xFFE6FFF9;
            glow(c, x, y - dp(8f), dp(30f), u > 1 ? 0x66FFD24A : 0x5535D0BA);
            bold(c, PLUS[u - 1], x, y, size, col, Paint.Align.CENTER);
        }
    }

    /** This session's floors as their own tower on the right, windows lit by today's energy. */
    private void drawTodayTower(Canvas c, float w, float h) {
        float floorH = dp(9f);
        float bw = dp(48f);
        float right = w - dp(22f);
        float bottom = h - dp(56f);
        int floors = Math.min(placedThisSession, (int) ((bottom - h * 0.12f) / floorH));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF2A3648);
        c.drawRect(right - bw - dp(6f), bottom, right + dp(6f), bottom + dp(4f), paint);
        for (int f = 0; f < floors; f++) {
            float y = bottom - (f + 1) * floorH;
            paint.setColor(0xFF3E5A7E);
            c.drawRect(right - bw, y, right, y + floorH - dp(1f), paint);
            boolean lit = ((f * 7919) % 100) / 100f < 0.2f + 0.8f * litShare;
            paint.setColor(lit ? 0xFFFFE8A8 : 0xFF22324A);
            c.drawRect(right - bw + dp(8f), y + dp(2f), right - bw + dp(18f), y + floorH - dp(3f), paint);
            c.drawRect(right - dp(18f), y + dp(2f), right - dp(8f), y + floorH - dp(3f), paint);
        }
        bold(c, "+" + placedThisSession, right - bw / 2f, bottom - floors * floorH - dp(8f), 13f, ACCENT,
                Paint.Align.CENTER);
        label(c, "TODAY", right - bw / 2f, bottom + dp(16f), 8.5f, FAINT, Paint.Align.CENTER);
    }

    private void stat(Canvas c, float x, float y, String value, String caption) {
        bold(c, value, x, y - dp(12f), 15f, TEXT, Paint.Align.CENTER);
        label(c, caption, x, y + dp(2f), 8.5f, FAINT, Paint.Align.CENTER);
    }

    /* ---------------------------------------------------------------- photo mode ---------- */

    private void drawPhotoUi(Canvas c, float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        bold(c, "PHOTO MODE", dp(18f), dp(30f), 14f, TEXT, Paint.Align.LEFT);
        label(c, "drag to turn the city, tap the shutter to snap it", dp(18f), dp(46f), 9f, DIM,
                Paint.Align.LEFT);

        float barTop = h - dp(100f);
        paint.setColor(0x88000000);
        c.drawRect(0, barTop, w, h, paint);

        // Album thumbnails, newest first.
        float tw = dp(112f);
        float th = dp(50f);
        float x = dp(18f);
        float ty = barTop + (h - barTop - th) / 2f;
        int shown = Math.min(album.size(), thumbRects.length);
        for (int i = 0; i < thumbRects.length; i++) {
            thumbRects[i].setEmpty();
        }
        float maxRight = w * 0.5f - dp(60f);
        for (int i = 0; i < shown; i++) {
            if (x + tw > maxRight) {
                break;
            }
            Photo p = album.get(i);
            thumbRects[i].set(x, ty, x + tw, ty + th);
            paint.setColor(0xFFFFFFFF);
            c.drawBitmap(p.thumb, null, thumbRects[i], paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(0x88E6EDF7);
            c.drawRect(thumbRects[i], paint);
            paint.setStyle(Paint.Style.FILL);
            x += tw + dp(8f);
        }
        if (shown == 0) {
            label(c, "YOUR ALBUM IS EMPTY", dp(18f), barTop + dp(54f), 9f, FAINT, Paint.Align.LEFT);
        }

        // Shutter.
        snapX = w * 0.5f;
        snapY = barTop + (h - barTop) / 2f;
        snapR = dp(32f);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(snapX, snapY, snapR, paint);
        paint.setColor(0xFF20242C);
        c.drawCircle(snapX, snapY, snapR - dp(4f), paint);
        paint.setColor(flash > 0f ? ACCENT : 0xFFFFFFFF);
        c.drawCircle(snapX, snapY, snapR - dp(7f), paint);

        doneBtn.set(w - dp(150f), snapY - dp(20f), w - dp(24f), snapY + dp(20f));
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(doneBtn, dp(8f), dp(8f), paint);
        bold(c, "DONE", doneBtn.centerX(), doneBtn.centerY() + dp(5f), 14f, TEXT, Paint.Align.CENTER);

        if (photoNoteT > 0f && photoNote != null) {
            bold(c, photoNote, w * 0.5f, barTop - dp(14f), 12f, ACCENT, Paint.Align.CENTER);
        }
    }

    private void drawViewer(Canvas c, float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE6000000);
        c.drawRect(0, 0, w, h, paint);
        float maxW = w * 0.9f;
        float maxH = h * 0.82f;
        float scale = Math.min(maxW / viewing.getWidth(), maxH / viewing.getHeight());
        float vw = viewing.getWidth() * scale;
        float vh = viewing.getHeight() * scale;
        viewRect.set((w - vw) / 2f, (h - vh) / 2f - dp(10f), (w + vw) / 2f, (h + vh) / 2f - dp(10f));
        paint.setColor(0xFFFFFFFF);
        c.drawBitmap(viewing, null, viewRect, paint);
        label(c, "tap to close", w * 0.5f, viewRect.bottom + dp(22f), 10f, DIM, Paint.Align.CENTER);
    }

    private File photoDir() {
        File dir = new File(getContext().getFilesDir(), "skyline-photos");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    /** Renders the city (no HUD) at half resolution with a caption, into the album and a PNG file. */
    private void snap() {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        final Bitmap full;
        try {
            full = Bitmap.createBitmap(w / 2, h / 2, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            photoNote = "NOT ENOUGH MEMORY FOR A PHOTO";
            photoNoteT = 2.5f;
            return;
        }
        Canvas pc = new Canvas(full);
        pc.scale(0.5f, 0.5f);
        drawWorld(pc, w, h, true);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x99000000);
        pc.drawRect(0, h - dp(44f), w, h, paint);
        String date = new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.US)
                .format(new java.util.Date());
        bold(pc, "SKYLINE", dp(18f), h - dp(15f), 18f, ACCENT, Paint.Align.LEFT);
        label(pc, lifetime + " blocks  -  " + population + " residents  -  tallest " + tallest
                + " floors  -  " + date, dp(120f), h - dp(15f), 13f, TEXT, Paint.Align.LEFT);

        Photo p = new Photo();
        p.full = full;
        p.thumb = Bitmap.createScaledBitmap(full, Math.max(1, w / 8), Math.max(1, h / 8), true);
        p.file = new File(photoDir(), "skyline-" + System.currentTimeMillis() + ".png");
        for (Photo old : album) {
            old.full = null;
        }
        album.add(0, p);
        while (album.size() > thumbRects.length) {
            album.remove(album.size() - 1);
        }
        flash = 1f;
        photoNote = "SNAPPED - " + album.size() + (album.size() == 1 ? " PHOTO" : " PHOTOS") + " IN THE ALBUM";
        photoNoteT = 2.5f;
        final File file = p.file;
        final File dir = file.getParentFile();
        new Thread(() -> {
            try (FileOutputStream out = new FileOutputStream(file)) {
                full.compress(Bitmap.CompressFormat.PNG, 100, out);
            } catch (Exception ignored) {
                // The in-game album still holds it for this session.
            }
            // Keep the newest dozen on the tablet.
            File[] files = dir == null ? null : dir.listFiles();
            if (files != null && files.length > 12) {
                java.util.Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
                for (int i = 12; i < files.length; i++) {
                    files[i].delete();
                }
            }
        }, "skyline-photo").start();
    }

    /** Loads the saved album once, off the UI thread. */
    private void loadAlbum() {
        if (albumLoaded) {
            return;
        }
        albumLoaded = true;
        final File dir = photoDir();
        new Thread(() -> {
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) {
                return;
            }
            java.util.Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
            final java.util.ArrayList<Photo> loaded = new java.util.ArrayList<>();
            for (int i = 0; i < files.length && loaded.size() < thumbRects.length; i++) {
                if (!files[i].getName().endsWith(".png")) {
                    continue;
                }
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 4;
                Bitmap b = BitmapFactory.decodeFile(files[i].getAbsolutePath(), o);
                if (b != null) {
                    Photo p = new Photo();
                    p.file = files[i];
                    p.thumb = b;
                    loaded.add(p);
                }
            }
            post(() -> {
                for (Photo p : loaded) {
                    boolean dup = false;
                    for (Photo q : album) {
                        if (q.file != null && q.file.equals(p.file)) {
                            dup = true;
                            break;
                        }
                    }
                    if (!dup && album.size() < thumbRects.length) {
                        album.add(p);
                    }
                }
            });
        }, "skyline-album").start();
    }

    private void openPhoto(Photo p) {
        if (p.full != null) {
            viewing = p.full;
            return;
        }
        Bitmap b = p.file != null && p.file.exists() ? BitmapFactory.decodeFile(p.file.getAbsolutePath()) : null;
        viewing = b != null ? b : p.thumb;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                lastTouchX = x;
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (photoMode && viewing == null) {
                    if (Math.abs(x - downX) > dp(10f)) {
                        dragging = true;
                    }
                    if (dragging) {
                        angle += (x - lastTouchX) / dp(240f);
                    }
                }
                lastTouchX = x;
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) {
                    handleTap(x, y);
                    performClick();
                }
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void handleTap(float x, float y) {
        if (viewing != null) {
            viewing = null;
            return;
        }
        if (!photoMode) {
            if (photoBtn.contains(x, y)) {
                photoMode = true;
                loadAlbum();
            } else if (!rushBtn.isEmpty() && rushBtn.contains(x, y) && rushAvailable()) {
                startRush();
            }
            return;
        }
        float dx = x - snapX;
        float dy = y - snapY;
        if (dx * dx + dy * dy <= snapR * snapR * 1.7f) {
            snap();
            return;
        }
        if (doneBtn.contains(x, y)) {
            photoMode = false;
            return;
        }
        for (int i = 0; i < thumbRects.length && i < album.size(); i++) {
            if (thumbRects[i].contains(x, y)) {
                openPhoto(album.get(i));
                return;
            }
        }
    }

    /**
     * Every glow in this game goes through here. 3.26's camera eases the zoom, so every glow sized
     * from the tile width would get a new radius - and Fx.glow caches by whole-pixel radius - on
     * every frame of an ease: a fresh RadialGradient per glow per frame. Snapping the radius to
     * ~8% steps keeps a zooming city on a handful of cached gradients; a soft glow 4% off its
     * nominal size is invisible.
     */
    private static void glow(Canvas c, float x, float y, float r, int argb) {
        double q = Math.exp(Math.round(Math.log(Math.max(1f, r)) * 12.5) / 12.5);
        Fx.glow(c, x, y, (float) q, argb);
    }

    private static int blend(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
