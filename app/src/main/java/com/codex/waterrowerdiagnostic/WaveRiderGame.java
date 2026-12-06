package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;

/**
 * Wave Rider: match the wave, not beat it.
 *
 * <p>Every other game here rewards pulling harder. This one punishes both ends. Your position on
 * the face is the running integral of your speed minus the wave's, so matching its pace holds you
 * still: fall behind and the lip breaks over you, push too far ahead and you run out onto the flat
 * shoulder and lose the wave. The pocket - just ahead of the curl - scores double, and the wave
 * changes pace in sets so the target keeps moving.
 *
 * <p>Barrel sections throw the lip right over you; hold the pocket through one for a big score.
 *
 * <p>3.22 additions, all at the rower's request:
 * <ul>
 *   <li><b>Tricks.</b> Let the wave carry you up toward the lip (the TRICK zone), then surge past
 *   the profile's strong-stroke watts and the surfer launches off the top. A surge also pushes you
 *   down the face, so it is a real trade: ride high for the trick, recover the pocket after.</li>
 *   <li><b>Big sets.</b> Every so often a set of three bigger waves is announced six seconds out,
 *   swells marching in from the horizon. The wave stands taller and runs a little quicker; points
 *   and tricks are worth more, and riding the whole set through is a bonus.</li>
 *   <li><b>The lineup.</b> Four other surfers sit out back waiting their turn. When your ride ends
 *   the next one in line takes the wave, and their best rides are the board you are ranked on.</li>
 *   <li><b>Medals</b> for ride length: bronze 0:30, silver 0:45 (a median rower's ride), gold 1:10.</li>
 *   <li><b>Surf spots</b> with different wave speeds, picked with the chip at top left between
 *   rides. The speeds scale the retuned wave by only -5% .. +7%, so the ride stays winnable.</li>
 * </ul>
 *
 * <p>3.23 turns it into a contest, again at the rower's request:
 * <ul>
 *   <li><b>Judged waves and a heat score.</b> Every ride is scored 0-10 by three judges - length,
 *   tricks, barrels, time in the pocket, the stack you built, the take-off - and your <b>best
 *   three</b> waves add up to the heat score, exactly as a real heat is scored.</li>
 *   <li><b>Heats against the lineup.</b> A heat is five of your waves. KAI, MAYA, DUKE and LANI
 *   surf it too - the one on the wave after your ride is scored in front of you, the rest catch
 *   waves out the back - and at the end the heat is placed 1st to 5th.</li>
 *   <li><b>Bigger spots unlocked by tricks.</b> REEF PASS, BOMBORA and MAVERICK BAY open at 6, 16
 *   and 30 lifetime landed tricks (persisted). Bigger means a taller wave the judges pay more for,
 *   never a faster one.</li>
 *   <li><b>Priority.</b> After a ride you paddle back out and wait your turn; the countdown ring
 *   shows it. Take off with priority and the wave gets a clean-take-off bonus <i>and</i> eight
 *   seconds of extra rail grip, which is how you recover a ride that is sliding. Surge while the
 *   light is red and you drop in on the lineup: interference, half score.</li>
 *   <li><b>The stack.</b> Tricks and barrels stack into a multiplier that drains in twelve
 *   seconds - and alternating them (a trick after a barrel, or the reverse) counts double.</li>
 *   <li><b>Saving it.</b> Getting caught by the lip no longer ends the ride outright: you hang in
 *   the curl for 1.6 s and a hard pull drives you back down the face. Twice per ride.</li>
 * </ul>
 *
 * <p>3.27 motion pass (drawing only - every rule, threshold and score above is untouched):
 * the world is drawn through a camera that frames the rider in the pocket and pushes in when the
 * barrel opens; the rider is a 136-189 px jointed figure whose crouch, arms and a shove down the
 * line follow {@link #strokePhase()}, with a rooster tail of spray at each top turn; the lip
 * pitches, the face streams toward the curl at the rower's speed, the barrel is a tube with a
 * lit curtain; tricks have launch, air and a squash landing; a wipeout is a tumble over the falls.
 * Camera, pump and trail are display state - position and scoring never read them.
 */
final class WaveRiderGame extends GameView {

    private enum Phase { WAITING, RIDING, WIPEOUT, KICKOUT }

    /* ---------- surf spots ---------- */
    private static final String[] SPOT_NAMES =
            {"GLASS COVE", "POINT BREAK", "REEF PASS", "BOMBORA", "MAVERICK BAY"};
    private static final String[] SPOT_KEYS = {"cove", "point", "reef", "bombora", "maverick"};
    private static final String[] SPOT_BLURB = {
            "slow, friendly wave", "the classic", "quick wave, barrels often",
            "fastest wave, big sets", "the biggest wave on the coast"};
    /** Multiplies the whole wave speed. Modest on purpose: base 0.90 x typical is the tuned ride. */
    private static final float[] SPOT_SPEED = {0.95f, 1.0f, 1.04f, 1.07f, 1.05f};
    /** Mean seconds between big sets. */
    private static final float[] SPOT_SET_GAP = {60f, 48f, 48f, 34f, 30f};
    /** Minimum seconds between barrels. */
    private static final float[] SPOT_BARREL_GAP = {30f, 22f, 15f, 24f, 16f};
    /**
     * How much taller the wave stands at each spot. An unlocked spot is <b>bigger</b>, never
     * faster - the ride is already ending at the lip often enough without a quicker wave.
     */
    private static final float[] SPOT_SIZE = {1.0f, 1.0f, 1.06f, 1.14f, 1.28f};
    /** The judges pay more for a bigger wave. Multiplies the wave score and the flowing points. */
    private static final float[] SPOT_POINTS = {1.0f, 1.06f, 1.12f, 1.2f, 1.32f};
    /** Lifetime landed tricks needed to unlock each spot; persisted as {@code surf.tricksTotal}. */
    private static final int[] SPOT_UNLOCK = {0, 0, 6, 16, 30};
    private static final int[][] SPOT_SKY = {
            {0xFF3B5C8A, 0xFFF7C98B}, {0xFF2B3F70, 0xFFF3A469},
            {0xFF1F4E79, 0xFF9FE3F0}, {0xFF2A2440, 0xFFD9786A},
            {0xFF223142, 0xFFB9CBD6}};
    private static final int[][] SPOT_SEA = {
            {0xFF2A7FA0, 0xFF0E3A52}, {0xFF1E5C86, 0xFF0A2A44},
            {0xFF1C8FA6, 0xFF0A3D4E}, {0xFF18476B, 0xFF081E33},
            {0xFF16394F, 0xFF05121F}};
    private static final int[][] SPOT_FACE = {
            {0xFF2A86B8, 0xFF10496A}, {0xFF1B6FA8, 0xFF0D3C5E},
            {0xFF1FA3B8, 0xFF0B5566}, {0xFF16547E, 0xFF08263C},
            {0xFF14607F, 0xFF061C2E}};
    private static final int[] SPOT_LIP = {0xFF93D3F2, 0xFF7FC6EE, 0xFF8EE8F0, 0xFF6FA8CF, 0xFFCFEAF6};

    /* ---------- big sets ---------- */
    private static final double SET_WARN = 6;
    private static final double SET_WAVE = 4;       // three waves of four seconds
    private static final double SET_LEN = SET_WAVE * 3;

    /* ---------- tricks ---------- */
    private static final String[] TRICKS = {"AIR", "360 AIR", "ALLEY-OOP", "SUPERMAN", "RODEO FLIP"};
    private static final double TRICK_LEN = 1.3;
    private static final double TRICK_COOLDOWN = 1.5;

    /* ---------- medals ---------- */
    private static final float[] MEDAL_AT = {30f, 45f, 70f};
    private static final String[] MEDAL_NAMES = {"BRONZE", "SILVER", "GOLD"};
    private static final int[] MEDAL_COLORS = {0xFFCD7F32, 0xFFC9D3DD, 0xFFF5C518};

    /* ---------- the lineup ---------- */
    private static final String[] NPC_NAMES = {"KAI", "MAYA", "DUKE", "LANI"};
    private static final int[] NPC_COLORS = {0xFFFF8A5B, 0xFFB38CFF, 0xFF7CE38B, 0xFFFF6FA8};
    private static final double NPC_SHOW = 7;
    /** A median rower's ride on the tuned wave (CLAUDE.md: ~45 s); the lineup rides around it. */
    private static final float NPC_TYPICAL_RIDE = 45f;
    private static final String[] PLACES = {"1ST", "2ND", "3RD", "4TH", "5TH"};
    /**
     * Mean wave score each of the lineup gives the judges, set against the scoring below rather
     * than by feel. Each surfs about five waves a heat (one seeded, one in front of you, the rest
     * out the back), and only their best three count, so a mean of 6.0 with the +/-38% spread here
     * totals about 20 - not 18. Simulated over 20,000 heats at four and five waves each: DUKE
     * lands 19.4-20.4, KAI 18.1-19.0, MAYA 15.9-16.6, LANI 14.9-15.6.
     *
     * <p>Against that: a 45 s ride with a trick, a barrel and half of it in the pocket scores 8.0,
     * so three of those wins the heat at 24. A 45 s ride ending in a wipeout scores 6.2 (18.6 - a
     * podium), and three 25 s wipeouts - what the demo rower produces - score 11 and come last.
     * That is the intended gradient: the heat is winnable by riding well, never by turning up.
     */
    private static final float[] NPC_SKILL = {5.6f, 4.9f, 6.0f, 4.6f};

    /* ---------- the heat ---------- */
    /** Waves you are given in a heat. Five rides at ~40 s plus the paddle back is a real piece. */
    private static final int HEAT_WAVES = 5;
    /** Only your best three count, as in a real heat. */
    private static final int COUNTED = 3;
    private static final double JUDGE_CARD = 0.42;      // seconds between the judges' cards
    private static final double JUDGE_SHOW = 2.6;       // how long the judging panel holds

    /* ---------- priority ---------- */
    /** Seconds you paddle back out before the wave is yours. The lineup's ride is 7 s. */
    private static final double PRIORITY_WAIT = 8;
    /** Extra pull toward the pocket for the first seconds of a ride taken with priority. */
    private static final double GRIP_SECONDS = 8;

    /* ---------- saving it ---------- */
    /** How long you hang in the lip with a chance to pull out of it. */
    private static final double SAVE_WINDOW = 1.6;
    private static final int SAVES_PER_RIDE = 2;

    /* ---------- the stack ---------- */
    private static final double STACK_WINDOW = 12;
    private static final int STACK_MAX = 8;

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Fx.Particles spray = new Fx.Particles();
    private final Fx.Shake shake = new Fx.Shake();

    private Phase phase = Phase.WAITING;
    private float position;          // -1 caught by the lip .. +1 out on the shoulder
    private double rideSeconds;
    private double bestRide;
    private double score;
    private int rides;
    private int barrels;
    private double barrelUntil;
    private double nextBarrelAt;
    private double endedAt;
    private float sprayAccum;
    /* Life around the wave. */
    private final float[] gullX = {0.2f, 0.55f, 0.8f};
    /**
     * The open ocean between the horizon and the wave is the one band on this screen that was
     * genuinely empty: over a 10-frame mid-ride burst it showed 13 changed pixels, against 147
     * for the gulls and 1171 for the wave face. (The gulls, sailboats and glitter all animate
     * already - thin sparse sprites just do not move a cell average.)
     */
    private float swellPhase;
    private float dolphinT = -6f;
    private double dolphinAt = 8;
    private boolean wasPocket;
    private String popup = "";
    private int popupColor = 0xFFF5C518;
    private double popupUntil;
    private int lastScoreMark;

    /* Spot. */
    private int spot = 1;
    private final float[] spotBest = new float[SPOT_NAMES.length];
    private float spotLeft, spotTop, spotRight, spotBottom;
    /** Lifetime landed tricks - the unlock currency, persisted so spots stay open. */
    private int lifetimeTricks;

    /* Judging and the heat. */
    private final float[] judge = new float[3];
    /** Your best three waves this heat, and the lineup's. Index 4 of the counts is you. */
    private final float[] heatMine = new float[COUNTED];
    private final float[][] heatNpc = new float[4][COUNTED];
    private final int[] heatWaves = new int[5];
    private final float[] lastHeat = new float[5];
    private int heatNumber = 1;
    private int heatRides;
    private float waveScore;
    private float bestWave;
    private float bestHeat;
    private int heatsWon;
    private double judgeAt = -100;
    private double heatShowFrom;
    private double heatShowUntil;
    private int heatPlace = -1;
    private final int[] heatOrder = new int[5];

    /* This ride. */
    private int rideBarrels;
    private double ridePocketSeconds;
    private double barrelPocketSeconds;
    private boolean wasBarrel;
    private boolean burnedRide;
    private boolean priorityRide;
    private double gripUntil;
    private int rideSaves;
    private int sessionSaves;
    private double saveUntil;

    /* Priority. */
    private double priorityAt;
    private float paddleOut;

    /* The stack. */
    private int stack = 1;
    private int peakStack = 1;
    private double stackUntil;
    private boolean stackHasTrick;
    private boolean stackHasBarrel;
    private double comboUntil;
    private final RectF ring = new RectF();

    /* Sets. */
    private double nextSetAt;
    private float setLift;
    private int setWaveShown;
    private boolean setClean;
    private boolean setActive;
    private int setsRidden;

    /* Tricks. */
    private double trickStart = -100;
    private boolean trickPending;
    private int trickName;
    private int rideTricks;
    private int sessionTricks;
    /** Re-armed once power drops back under the surge line, so one held reading is one trick. */
    private boolean surgeArmed = true;

    /* Medals. */
    private final int[] medalCount = new int[3];
    private int rideMedal = -1;

    /* Lineup. */
    private final int[] queue = {0, 1, 2, 3};
    private int npcRider = -1;
    private double npcRideStart;
    private float npcRideLen;
    private double cheerUntil;
    private final int[] board = new int[5];      // leaderboard order, 4 = you
    private String endNote = "";

    /* Cached gradients - rebuilt only when the size or the spot changes. */
    private LinearGradient skyGrad;
    private LinearGradient seaGrad;
    private LinearGradient faceGrad;
    private float gradW = -1;
    private float gradH = -1;
    private int gradSpot = -1;

    /*
     * 3.25 graphics pass. Everything below is how the wave LOOKS - the face curve (faceY), the
     * crest height, the set lift and every position the ride uses are untouched.
     *
     * Gradients that must follow the crest as a set lifts it (lip, whitewater) are built at the
     * resting crest and drawn under a canvas translate, so a set never rebuilds a shader.
     */
    private LinearGradient horizonGlowGrad;
    private LinearGradient hazeGrad;
    private LinearGradient sunColumnGrad;
    private LinearGradient lipGrad;
    private LinearGradient soupGrad;
    /** Unit-height panel fill (0..1), drawn under a vertical scale: one shader for every panel. */
    private final LinearGradient panelGrad =
            new LinearGradient(0, 0, 0, 1, 0xFF17253B, 0xFF0A111B, Shader.TileMode.CLAMP);
    /** Vignettes cached per tint; strength goes on the paint's alpha, not into a new shader. */
    private RadialGradient vigDanger;
    private RadialGradient vigShoulder;
    private RadialGradient vigBarrel;
    private final Paint vigPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Translucent backlit water near the crest, per spot. */
    private int glassColor;
    private int glassLight;
    private int cavityColor;
    private int farLandColor;
    private int nearLandColor;
    private int cloudBody;
    private int cloudRim;
    /** Bake-only: the face outline and the crest line it was lit along. */
    private final Path facePath = new Path();
    private final Path crestPath = new Path();
    private final Path lipPath = new Path();
    private final Path rimPath = new Path();
    private final Path cavityPath = new Path();
    private final Path soupPath = new Path();
    private final Path headlandPath = new Path();
    private final Path islandPath = new Path();
    /** Unit-scale silhouettes, built once and drawn under translate/rotate/scale. */
    private final Path boardPath = new Path();
    private final Path dolphinPath = new Path();
    private final Path finPath = new Path();
    /** Spindrift blown back off the crest. */
    private final Fx.Particles mist = new Fx.Particles();
    private float mistAccum;
    private float curtainAccum;
    /** The lip's throw, eased for display only - inBarrel() still switches on the instant. */
    private float throwShown = -1f;
    private float cloudDrift;

    /* ---------- 3.27 motion pass: camera, the rider's body, the moving lip ---------- */
    /**
     * World px per hero unit (dp). The rider stands ~125 units tall at the finish and ~90 at the
     * catch: 136-189 px on screen through the riding camera - never a speck.
     */
    private static final float HERO_U = 1.35f;
    private static final int POSE_STAND = 0;
    private static final int POSE_GRAB = 1;
    private static final int POSE_SUPER = 2;
    private static final int POSE_FLAIL = 3;
    private static final int POSE_SIT = 4;
    private static final int POSE_HANG = 5;
    private static final int OUTLINE = 0xE0061420;
    private static final int SKIN = 0xFFE7AE7C;
    private static final int SKIN_SHADE = 0xFFC48A5C;
    private static final int HAIR = 0xFF2A1A10;
    private static final int SHORTS = 0xFFFF7A3D;
    private static final int DECK = 0xFFF5C518;
    private static final int TRAIL = 30;

    private float camX;
    private float camY;
    private float camZ = 1f;
    private boolean camReady;
    /** 0 idle .. 1 rowing: how much of the rider's motion comes from the stroke. */
    private float rowAmt;
    private float crouch = 0.5f;
    private float crouchV;
    private float arm = 0.2f;
    private float armV;
    /** Display-only shove down the line on each drive, in world px; never touches position. */
    private float pump;
    private float pumpV;
    private float lastSp;
    private float fanAmt;
    private float squash;
    private float bandPhase;
    private float faceScroll;
    private float heroX;
    private float heroY;
    private float heroAngle;
    private float tailX;
    private float tailY;
    private Phase lastPhase = Phase.WAITING;
    private double wipeAt = -100;
    private double kickAt = -100;
    private float wipeX;
    private float wipeY;
    private float kickX;
    private float kickAngle;
    private boolean wipeSplash;
    private boolean trickShown;
    private String trickPop = "";
    private double trickPopAt = -100;
    private final float[] trailX = new float[TRAIL];
    private final float[] trailDy = new float[TRAIL];
    private int trailHead;
    private int trailCount;
    private float trailAccum;
    private float lastPitch;
    private float ikX;
    private float ikY;
    // The lip, rebuilt every frame into these (no allocation): outer curve root -> c1 -> c2 -> E,
    // underside E' -> c3 -> c4 -> root.
    private float lc1x, lc1y, lc2x, lc2y, lEx, lEy, lEpx, lEpy, lc3x, lc3y, lc4x, lc4y;
    private float lipH;
    private float lipT;
    private final Path heroBoard = new Path();
    private final Path heroFin = new Path();
    private final PathMeasure lipMeasure = new PathMeasure();
    private final float[] posTan = new float[2];
    private LinearGradient curtainGrad;

    /* Stroke widths (dp) and alphas of the backlit band along the crest, widest first. */
    private static final float[] GLASS_W = {300f, 190f, 112f, 56f, 20f};
    private static final int[] GLASS_A = {0x1A, 0x22, 0x2E, 0x3A, 0x50};
    /* Low sunset cloud banks: x and y as fractions of the width and the sky, width in dp. */
    private static final float[] CLOUD_X = {0.06f, 0.30f, 0.47f, 0.66f, 0.88f};
    private static final float[] CLOUD_Y = {0.70f, 0.82f, 0.62f, 0.76f, 0.66f};
    private static final float[] CLOUD_W = {170f, 120f, 210f, 140f, 180f};

    /*
     * ---------- 3.29: the tablet's GPU ----------
     *
     * On the tablet (Android 9, Skia on GL) an anti-aliased path the GPU cannot draw directly -
     * concave with more than a handful of segments, or any wide stroke of a long curve - is
     * rasterised on the CPU into a mask the size of its bounding box and uploaded as a texture,
     * every frame. A clipPath of such a shape is another mask. The face alone was ~17 of those,
     * several the size of the screen: the 100-point face fill, its clip, five 20-300 dp glass
     * strokes of the crest, the crest highlight, seven contour bands and two lace lines. Then the
     * cavity (fill, clip, five arcs), the lip (clip, two rim strokes, five dashes) and the land.
     *
     * Now, with the picture unchanged:
     *  - Everything that never moves is baked once per spot into bitmaps drawn as plain quads:
     *    the sky and sea gradients (one 2 px column, stretched), the sun, its halo and the land,
     *    the sun's road, and the face itself - fill, backlit glass band, glows and crest highlight,
     *    built by the very code that drew them live. A big set lifts the crest; the face is then
     *    drawn under a vertical scale about the trough, which maps the resting face exactly onto
     *    the lifted one (the face is crest + (trough - crest) x g(x)).
     *  - The sky/sea and the face are drawn in matching columns (a staircase along the crest), so
     *    the sea is not painted under the face and the face's transparent corner is not painted
     *    over the sea: about one screen of fill for the whole backdrop instead of three.
     *  - What moves on the face (contour bands, streaks, glints, lace, foam, carve) is drawn as
     *    straight segments and circles inside a clipRect at the face's left edge; nothing there
     *    needs the curved clip (see drawFace).
     *  - The cavity's outline is 8 path verbs (the face curve as four quadratics). The rim, the
     *    racing dashes and the cavity's spinning arcs are filled outlines of their strokes (offset
     *    cubics and two round caps, at most 8 verbs): shapes the GPU tessellates itself. The arcs
     *    and the light shafts are trimmed to the hollow instead of clipped to it.
     *  - The glows inside the lip and the hollow are radial gradients filling those shapes, not
     *    glows under a clipPath. No clipPath is left in a frame.
     *  - The gulls and the lineup's arms are round-capped segments, not stroked paths.
     *  - The vignettes draw only the two side strips that are not transparent.
     */
    /** World px either side of the view still painted: a screen shake must not show an edge. */
    private float backM;
    /** Bitmap px per world px for the baked layers (capped to stay under 2048 px textures). */
    private static final float BAKE_S = 1.25f;
    private static final int TEX_MAX = 2040;
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect srcR = new Rect();
    private final RectF dstR = new RectF();
    /** Sky + horizon glow + sea + haze: they vary with y only, so one 2 px column holds them. */
    private Bitmap columnBmp;
    private float colTop;
    private float colS = 1f;
    /** Sun halo, sun and land, above the horizon. */
    private Bitmap skyBmp;
    private final RectF skyDst = new RectF();
    /** The sun's road on the water, below the horizon. */
    private Bitmap roadBmp;
    private final RectF roadDst = new RectF();
    /** The face at the resting crest of the current spot. */
    private Bitmap faceBmp;
    private float faceL;
    private float faceT;
    private float faceS = 1f;
    private float faceBaseCrest;
    /** Column edges shared by the backdrop and the face, on the face bitmap's pixel grid. */
    private static final int FACE_COLS = 8;
    private final float[] cutX = new float[FACE_COLS + 3];
    private final int[] cutPx = new int[FACE_COLS + 3];
    /** Glow inside the lip, as a gradient centred on the origin (drawn under a translate). */
    private RadialGradient lipGlowGrad;
    private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The crest line this frame as straight segments: index 0 is the lip. */
    private static final int CREST_N = 18;
    private final float[] crX = new float[CREST_N + 1];
    private final float[] crY = new float[CREST_N + 1];
    private final float[] linePts = new float[4 * 48];
    /** Outlines of strokes, rebuilt every frame (no allocation). */
    private final Path rimOutline = new Path();
    private final Path strokeOutline = new Path();
    private final float[] cubA = new float[8];
    private final float[] cubB = new float[8];
    private final float[] cubC = new float[8];
    private final float[] offQ = new float[8];
    private final float[] offR = new float[8];
    /** The curve being trimmed or outlined, and the part of it inside the hollow. */
    private final float[] cubS = new float[8];
    private float trimT0;
    private float trimT1;
    /** The hollow's two glows, as gradients centred on the origin (Fx.glow's ramp and colours). */
    private RadialGradient cavGlowA;
    private RadialGradient cavGlowB;
    /** Arc length along the rim cubic, for the racing dashes. */
    private static final int RIM_LUT = 24;
    private final float[] rimLut = new float[RIM_LUT + 1];

    WaveRiderGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        buildSilhouettes();
        // The world is painted edge to edge every frame (sky, sea and face, with a margin for
        // the shake), so a view background would be one more full-screen fill under it.
        setBackground(null);
    }

    /** Board and dolphin outlines in dp units, nose to the right. Built once, never per frame. */
    private void buildSilhouettes() {
        // Surfboard: round tail at -20, pointed nose at +22, thickest just behind the middle.
        boardPath.moveTo(22f, -0.4f);
        boardPath.quadTo(12f, -4.2f, -4f, -4.0f);
        boardPath.quadTo(-17f, -3.8f, -20f, -1.6f);
        boardPath.quadTo(-21.5f, 0f, -20f, 1.6f);
        boardPath.quadTo(-17f, 3.8f, -4f, 4.0f);
        boardPath.quadTo(12f, 4.2f, 22f, 0.4f);
        boardPath.close();
        // Dolphin, 52 long: beak, rounded melon, tapering stock and a two-lobed fluke.
        dolphinPath.moveTo(26f, 0.5f);
        dolphinPath.quadTo(20f, -2.5f, 16f, -5f);
        dolphinPath.quadTo(6f, -9f, -6f, -7f);
        dolphinPath.quadTo(-15f, -5f, -20f, -1.5f);
        dolphinPath.lineTo(-26f, -8f);
        dolphinPath.quadTo(-24f, -2f, -23.5f, 0f);
        dolphinPath.quadTo(-24f, 2f, -27f, 6.5f);
        dolphinPath.lineTo(-20f, 1.8f);
        dolphinPath.quadTo(-8f, 8f, 6f, 6.5f);
        dolphinPath.quadTo(17f, 5f, 26f, 1.5f);
        dolphinPath.close();
        finPath.moveTo(-1f, -7.5f);
        finPath.quadTo(3f, -13f, 9f, -18f);
        finPath.quadTo(7.5f, -12f, 9.5f, -7f);
        finPath.close();
        // The hero's board in profile, in hero units: nose at +64 with a little rocker, square
        // tail at -58, deck at -9.5. Its fin hangs under the tail.
        heroBoard.moveTo(64f, -7f);
        heroBoard.quadTo(57f, -9.5f, 42f, -9.5f);
        heroBoard.lineTo(-50f, -9.5f);
        heroBoard.quadTo(-58f, -9.5f, -58f, -5f);
        heroBoard.lineTo(-57f, -1.5f);
        heroBoard.quadTo(-55f, 0.5f, -48f, 0.5f);
        heroBoard.lineTo(36f, 0.5f);
        heroBoard.quadTo(56f, 0f, 64f, -7f);
        heroBoard.close();
        heroFin.moveTo(-46f, 0f);
        heroFin.lineTo(-54f, 11f);
        heroFin.quadTo(-48f, 10f, -40f, 0f);
        heroFin.close();
    }

    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    private static int alpha(int rgb, float a) {
        int ai = Math.max(0, Math.min(255, Math.round(a)));
        return (ai << 24) | (rgb & 0x00FFFFFF);
    }

    /**
     * One HUD panel: soft drop shadow, a vertical gradient fill, a 1px rim and a lit top edge.
     * The gradient is a single unit-height shader drawn under a vertical scale, so panels of any
     * size share it and nothing is allocated.
     */
    private void panel(Canvas c, float l, float t, float r, float b, float rad, int alphaByte) {
        float ph = b - t;
        if (ph <= 1f || r <= l) {
            return;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(0x000000, alphaByte * 0.35f));
        c.drawRoundRect(l, t + dp(3f), r, b + dp(3f), rad, rad, paint);
        c.save();
        c.translate(l, t);
        c.scale(1f, ph);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setAlpha(alphaByte);
        paint.setShader(panelGrad);
        c.drawRoundRect(0, 0, r - l, 1f, rad, rad / ph, paint);
        paint.setShader(null);
        c.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(alpha(0x2A3A50, alphaByte * 0.8f));
        c.drawRoundRect(l + 0.5f, t + 0.5f, r - 0.5f, b - 0.5f, rad, rad, paint);
        paint.setColor(alpha(0xFFFFFF, alphaByte * 0.22f));
        c.drawLine(l + rad, t + dp(1f), r - rad, t + dp(1f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Glossy highlight along the top third of a filled bar. */
    private void gloss(Canvas c, float l, float t, float r, float b) {
        if (r - l < dp(2f)) {
            return;
        }
        paint.setColor(0x40FFFFFF);
        float hh = Math.max(dp(1.5f), (b - t) * 0.38f);
        c.drawRoundRect(l + dp(1f), t + dp(0.5f), r - dp(1f), t + hh, hh / 2f, hh / 2f, paint);
    }

    private void vignette(Canvas c, float w, float h, float strength, RadialGradient g) {
        if (strength <= 0.01f || g == null) {
            return;
        }
        vigPaint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        vigPaint.setAlpha(Math.round(Math.min(1f, strength) * 255f));
        vigPaint.setShader(g);
        // 3.29: the gradient is clear out to 55% of its radius, which on a landscape view is a
        // band across the whole middle; only the two side strips have anything in them. Same
        // picture, about a third of the fill.
        float cx = w / 2f;
        float cy = h / 2f;
        float r0 = Math.max(w, h) * 0.75f * 0.55f - 1f;
        if (r0 > cy) {
            float band = (float) Math.sqrt(r0 * r0 - cy * cy);
            c.drawRect(0, 0, cx - band, h, vigPaint);
            c.drawRect(cx + band, 0, w, h, vigPaint);
        } else {
            c.drawRect(0, 0, w, h, vigPaint);
        }
        vigPaint.setShader(null);
    }

    @Override
    protected void onStart() {
        phase = Phase.WAITING;
        position = 0f;
        rideSeconds = 0;
        bestRide = 0;
        score = 0;
        rides = 0;
        barrels = 0;
        barrelUntil = 0;
        nextBarrelAt = 18;
        lastScoreMark = 0;
        wasPocket = false;
        lifetimeTricks = Math.max(0, Math.round(bests.get("surf.tricksTotal", 0f)));
        spot = Math.max(0, Math.min(SPOT_NAMES.length - 1, Math.round(bests.get("surf.spot", 1f))));
        if (!unlocked(spot)) {
            spot = 1;
        }
        for (int i = 0; i < spotBest.length; i++) {
            spotBest[i] = 0f;
        }
        heatNumber = 1;
        heatRides = 0;
        heatPlace = -1;
        heatsWon = 0;
        bestWave = 0f;
        bestHeat = 0f;
        waveScore = 0f;
        judgeAt = -100;
        heatShowFrom = 0;
        heatShowUntil = 0;
        clearHeat();
        rideBarrels = 0;
        ridePocketSeconds = 0;
        barrelPocketSeconds = 0;
        wasBarrel = false;
        burnedRide = false;
        priorityRide = false;
        gripUntil = 0;
        rideSaves = 0;
        sessionSaves = 0;
        saveUntil = 0;
        // A short first wait, so the priority light is something the rower sees before ride one.
        priorityAt = 4;
        paddleOut = 0f;
        stack = 1;
        peakStack = 1;
        stackUntil = 0;
        stackHasTrick = false;
        stackHasBarrel = false;
        comboUntil = 0;
        nextSetAt = 30 + Math.random() * 12;
        setLift = 0f;
        setWaveShown = 0;
        setActive = false;
        setClean = false;
        setsRidden = 0;
        trickStart = -100;
        trickPending = false;
        rideTricks = 0;
        sessionTricks = 0;
        surgeArmed = true;
        for (int i = 0; i < medalCount.length; i++) {
            medalCount[i] = 0;
        }
        rideMedal = -1;
        // Everyone in the lineup opens the heat with one wave already scored, so there is a board
        // to chase from your very first ride rather than an empty one.
        for (int i = 0; i < queue.length; i++) {
            queue[i] = i;
            scoreNpcWave(i);
        }
        npcRider = -1;
        endNote = "";
        camReady = false;
        lastPhase = Phase.WAITING;
        trailCount = 0;
        trickShown = false;
        trickPopAt = -100;
    }

    @Override
    protected void onStop() {
        bests.recordHighest("surf.ride", (float) bestRide);
        bests.recordHighest("surf.score", (float) score);
        if (sessionTricks > 0) {
            bests.recordHighest("surf.tricks", sessionTricks);
        }
        if (bestWave > 0f) {
            bests.recordHighest("surf.wave", bestWave);
        }
        // A heat abandoned part way still counts what it is worth so far - the rower is not
        // punished for the session ending mid-heat.
        float heatNow = Math.max(bestHeat, total(heatMine));
        if (heatNow > 0f) {
            bests.recordHighest("surf.heat", heatNow);
        }
        if (heatsWon > 0) {
            bests.putFloat("surf.heatsWon", bests.get("surf.heatsWon", 0f) + heatsWon);
        }
        bests.putFloat("surf.tricksTotal", lifetimeTricks);
        for (int i = 0; i < spotBest.length; i++) {
            if (spotBest[i] > 0f) {
                bests.recordHighest("surf.ride." + SPOT_KEYS[i], spotBest[i]);
            }
        }
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        // Surge at the top of the wave: a reading well above this rower's typical power while
        // riding high on the face launches a trick. Magnitudes come from here, never onStroke.
        // The S4 holds a reading until the next one, so a single held surge must not fire twice.
        int watts = s.watts;
        int surge = surgeWatts();
        if (watts < surge) {
            surgeArmed = true;
        }
        if (phase == Phase.WAITING && driving && boat.value() > 1.0f) {
            if (sessionSeconds >= priorityAt) {
                startRide(false);
            } else if (surgeArmed && watts >= dropInWatts()) {
                // Priority is not yours yet and you sprinted anyway: a drop-in on the lineup.
                surgeArmed = false;
                startRide(true);
            }
            return;
        }
        // Caught by the lip but not over yet: a hard pull drives you back down the face.
        if (phase == Phase.RIDING && saveUntil > 0 && watts >= surge) {
            rescue();
            return;
        }
        if (phase == Phase.RIDING && surgeArmed && !trickPending && rideSeconds > 3
                && sessionSeconds - trickStart > TRICK_LEN + TRICK_COOLDOWN
                && inTrickZone() && watts >= surge) {
            surgeArmed = false;
            trickPending = true;
            trickStart = sessionSeconds;
            trickName = Math.min(rideTricks, TRICKS.length - 1);
            if (rideTricks >= TRICKS.length) {
                trickName = (int) (Math.random() * TRICKS.length);
            }
            shake.kick(dp(5f));
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            float x = e.getX();
            float y = e.getY();
            if (phase != Phase.RIDING && x >= spotLeft && x <= spotRight
                    && y >= spotTop && y <= spotBottom) {
                // Cycle only through what is unlocked; spot 0 always is, so this terminates.
                do {
                    spot = (spot + 1) % SPOT_NAMES.length;
                } while (!unlocked(spot));
                bests.putFloat("surf.spot", spot);
                nextBarrelAt = sessionSeconds + SPOT_BARREL_GAP[spot];
                if (!setActive) {
                    nextSetAt = Math.max(nextSetAt, sessionSeconds + SET_WARN + 4);
                }
                showPopup(SPOT_NAMES[spot] + " - " + SPOT_BLURB[spot], ACCENT, 2.0);
                return true;
            }
            // The judges' cards are the point of the ride ending - do not let a stray tap skip
            // them, nor the heat result: the auto-continue below waits for heatShowUntil, and a
            // tap that did not would drop the priority ring in underneath the result panel.
            if ((phase == Phase.WIPEOUT || phase == Phase.KICKOUT)
                    && sessionSeconds - endedAt > 1.8 && sessionSeconds >= heatShowUntil) {
                phase = Phase.WAITING;
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    /** Watts that count as a surge: above the profile's strong strokes, not a guessed constant. */
    private int surgeWatts() {
        double typical = profile.typicalWatts();
        double high = profile.highWatts();
        // Floor: an empty or corrupt profile must not make every reading (even 0 W) a surge.
        return (int) Math.max(60, Math.round(Math.max(typical * 1.2, high * 0.95)));
    }

    /**
     * Watts that count as deliberately dropping in without priority.
     *
     * <p>Deliberately well clear of {@link #surgeWatts()}: on this machine the surge line lands
     * near the rower's p90 (162 W against a 129 W median), and the S4 reports instantaneous power,
     * so a normal paddle back out crosses it several times in an eight-second wait. Burning the
     * lineup has to be a sprint the rower chose, not a stroke they happened to take.
     */
    private int dropInWatts() {
        return Math.round(surgeWatts() * 1.25f);
    }

    /** The upper face, from just above the pocket's centre to just short of the curl. */
    private boolean inTrickZone() {
        return position > -0.9f && position < -0.1f;
    }

    private boolean tricking() {
        return trickPending && sessionSeconds - trickStart < TRICK_LEN;
    }

    private float npcRideLength() {
        return NPC_TYPICAL_RIDE * (0.55f + (float) Math.random() * 0.8f);
    }

    /* ---------- unlocks ---------- */

    private boolean unlocked(int which) {
        return lifetimeTricks >= SPOT_UNLOCK[which];
    }

    /** The next spot still locked, or -1 when everything is open. */
    private int nextLocked() {
        for (int i = 0; i < SPOT_UNLOCK.length; i++) {
            if (!unlocked(i)) {
                return i;
            }
        }
        return -1;
    }

    /** One more trick in the bank; a spot may fall open because of it. */
    private void bankTrick() {
        lifetimeTricks++;
        for (int i = 0; i < SPOT_UNLOCK.length; i++) {
            if (SPOT_UNLOCK[i] == lifetimeTricks) {
                // Written through immediately: an unlock must survive the app dying mid-session.
                bests.putFloat("surf.tricksTotal", lifetimeTricks);
                showPopup(SPOT_NAMES[i] + " UNLOCKED - " + SPOT_BLURB[i], 0xFF9FE3F0, 3.0);
                spray.burst(getWidth() * 0.5f, getHeight() * 0.34f, 50, dp(240f), 1.1f, dp(3.5f),
                        0xFF9FE3F0, true);
                shake.kick(dp(8f));
                cheerUntil = sessionSeconds + 2.5;
            }
        }
    }

    /* ---------- the stack ---------- */

    /** Points multiplier from the stack: x1 at rest, x4.5 at the cap. */
    private float stackMul() {
        return 1f + (stack - 1) * 0.5f;
    }

    /**
     * A trick or a barrel goes on the stack. Alternating them is worth double - that is the whole
     * point of stacking the two rather than repeating one.
     *
     * @return true when this one completed a combo and took the banner, so the caller does not
     *         overwrite it with its own popup
     */
    private boolean addStack(boolean trick) {
        boolean combo = trick ? stackHasBarrel : stackHasTrick;
        stack = Math.min(STACK_MAX, stack + (combo ? 2 : 1));
        peakStack = Math.max(peakStack, stack);
        stackUntil = sessionSeconds + STACK_WINDOW;
        if (trick) {
            stackHasTrick = true;
        } else {
            stackHasBarrel = true;
        }
        if (combo) {
            comboUntil = sessionSeconds + 1.8;
            showPopup((trick ? "BARREL + TRICK" : "TRICK + BARREL") + " COMBO  x" + stack,
                    0xFFF5C518, 1.8);
            shake.kick(dp(5f));
        }
        return combo;
    }

    /* ---------- rides ---------- */

    /** Take off. {@code burned} means you went without priority: interference, half score. */
    private void startRide(boolean burned) {
        phase = Phase.RIDING;
        position = 0f;
        rideSeconds = 0;
        rides++;
        rideTricks = 0;
        rideBarrels = 0;
        ridePocketSeconds = 0;
        barrelPocketSeconds = 0;
        wasBarrel = false;
        rideMedal = -1;
        rideSaves = 0;
        saveUntil = 0;
        stack = 1;
        peakStack = 1;
        stackUntil = 0;
        stackHasTrick = false;
        stackHasBarrel = false;
        burnedRide = burned;
        priorityRide = !burned;
        gripUntil = burned ? 0 : sessionSeconds + GRIP_SECONDS;
        judgeAt = -100;
        paddleOut = 0f;
        float gap = SPOT_BARREL_GAP[spot];
        nextBarrelAt = sessionSeconds + gap * 0.64 + Math.random() * 12;
        finishNpcRide();
        if (burned) {
            showPopup("DROPPED IN ON THE LINEUP - INTERFERENCE", BAD, 2.4);
            shake.kick(dp(10f));
        } else {
            showPopup("PRIORITY - CLEAN TAKE-OFF", ACCENT, 1.6);
        }
    }

    /** Pull out of the lip: the recovery that keeps a sliding ride alive. */
    private void rescue() {
        saveUntil = 0;
        rideSaves++;
        sessionSaves++;
        position = -0.55f;
        shake.kick(dp(14f));
        spray.burst(heroX, heroY - dp(40f), 34, dp(220f), 0.8f, dp(3.5f),
                0xDDEAF6FF, true);
        showPopup("SAVED IT!", ACCENT, 1.6);
        cheerUntil = sessionSeconds + 2.0;
    }

    /* ---------- judging and the heat ---------- */

    private static float total(float[] top) {
        float t = 0f;
        for (int i = 0; i < top.length; i++) {
            t += top[i];
        }
        return t;
    }

    /** Keeps the best three: a new wave replaces the weakest of them if it beats it. */
    private static void addWave(float[] top, float v) {
        int worst = 0;
        for (int i = 1; i < top.length; i++) {
            if (top[i] < top[worst]) {
                worst = i;
            }
        }
        if (v > top[worst]) {
            top[worst] = v;
        }
    }

    private void clearHeat() {
        for (int i = 0; i < COUNTED; i++) {
            heatMine[i] = 0f;
            for (int n = 0; n < heatNpc.length; n++) {
                heatNpc[n][i] = 0f;
            }
        }
        for (int i = 0; i < heatWaves.length; i++) {
            heatWaves[i] = 0;
        }
    }

    /** A wave from one of the lineup, scored the way the judges score yours. */
    private float npcWave(int who) {
        float v = NPC_SKILL[who] * (0.62f + (float) Math.random() * 0.76f)
                * (0.94f + SPOT_POINTS[spot] * 0.06f);
        return Math.max(0.4f, Math.min(9.6f, Math.round(v * 10f) / 10f));
    }

    private void scoreNpcWave(int who) {
        addWave(heatNpc[who], npcWave(who));
        heatWaves[who]++;
    }

    /**
     * Three judges score the wave out of ten. Everything the ride was made of is in here, which is
     * what makes a short ride with a trick and a barrel worth more than a long flat one.
     */
    private void judgeRide(Phase how) {
        double dur = Math.min(5.0, rideSeconds / 14.0);
        double tricksPart = Math.min(3.0, rideTricks * 0.9);
        double barrelPart = Math.min(2.5, rideBarrels * 1.2);
        double pocketPart = rideSeconds > 1
                ? Math.min(1.5, (ridePocketSeconds / rideSeconds) * 1.5) : 0;
        double stackPart = Math.min(1.5, (peakStack - 1) * 0.25);
        double raw = (dur + tricksPart + barrelPart + pocketPart + stackPart) * SPOT_POINTS[spot];
        if (priorityRide) {
            raw += 1.0;                     // clean take-off
        }
        if (burnedRide) {
            raw *= 0.5;                     // interference
        } else if (how == Phase.WIPEOUT) {
            raw *= 0.78;                    // the lip got you
        }
        raw = Math.max(0, Math.min(10, raw));
        float sum = 0f;
        for (int i = 0; i < judge.length; i++) {
            float v = (float) (raw + (Math.random() - 0.5) * 0.8);
            v = Math.max(0f, Math.min(10f, Math.round(v * 10f) / 10f));
            judge[i] = v;
            sum += v;
        }
        waveScore = Math.round(sum / judge.length * 10f) / 10f;
        bestWave = Math.max(bestWave, waveScore);
        addWave(heatMine, waveScore);
        heatWaves[4]++;
        heatRides++;
        judgeAt = sessionSeconds;
    }

    /** Five waves surfed: place the heat, then reset for the next one. */
    private void finishHeat() {
        float mine = total(heatMine);
        int place = 0;
        for (int i = 0; i < heatNpc.length; i++) {
            lastHeat[i] = total(heatNpc[i]);
            if (lastHeat[i] > mine) {
                place++;
            }
        }
        lastHeat[4] = mine;
        heatPlace = place;
        bestHeat = Math.max(bestHeat, mine);
        if (place == 0) {
            heatsWon++;
            spray.burst(getWidth() * 0.5f, getHeight() * 0.32f, 70, dp(280f), 1.3f, dp(4f),
                    0xFFF5C518, true);
            cheerUntil = sessionSeconds + 4.5;
        }
        // The judging cards get their moment first, then the result board takes the screen.
        heatShowFrom = sessionSeconds + JUDGE_SHOW;
        heatShowUntil = heatShowFrom + 7;
        priorityAt = Math.max(priorityAt, heatShowUntil - 2.5);
        heatNumber++;
        heatRides = 0;
        clearHeat();
    }

    /**
     * The wave's own pace: a base that drifts, plus sets that push it along. Scaled to the rower's
     * typical speed (the old fixed 2.5 m/s base was 65% of the original rower's 3.85).
     */
    private float waveSpeed() {
        double t = sessionSeconds;
        float typical = (float) profile.typicalSpeed();
        // 0.65 put the wave permanently 35% slower than the rower's own typical pace, so anyone
        // rowing at or above the median ran onto the shoulder within seconds. Simulated across
        // this machine's envelope (p10 3.00, median 3.85, p90 4.06 m/s): at 0.65 the ride lasted
        // 7.5 s at the median and 6.7 s at the top, always to the shoulder.
        float base = typical * 0.90f;
        float drift = (float) Math.sin(t / 11.0) * typical * 0.12f;
        float set = (float) Math.sin(t / 37.0) * typical * 0.14f;
        // A big set runs a little quicker - the rower has to lift for it, briefly.
        float bigSet = setLift * typical * 0.05f;
        return (base + drift + set + bigSet + (inBarrel() ? typical * 0.09f : 0f)) * SPOT_SPEED[spot];
    }

    private boolean inBarrel() {
        return sessionSeconds < barrelUntil;
    }

    private boolean inPocket() {
        return Math.abs(position) < 0.35f;
    }

    private void showPopup(String text, int color, double seconds) {
        popup = text;
        popupColor = color;
        popupUntil = sessionSeconds + seconds;
    }

    /** Your ride is over: bank it, award the medal, and send the next surfer in the lineup. */
    private void endRide(Phase how) {
        phase = how;
        endedAt = sessionSeconds;
        bestRide = Math.max(bestRide, rideSeconds);
        spotBest[spot] = Math.max(spotBest[spot], (float) rideSeconds);
        if (rideMedal >= 0) {
            medalCount[rideMedal]++;
        }
        trickPending = false;
        setClean = false;
        saveUntil = 0;
        stack = 1;
        // Clear the two combo pips with the stack. Without this the drain never runs (it is gated
        // on stack > 1), so the chip sat at x1 with TRICK and BARREL still lit until the next
        // take-off, saying you were holding half a combo you no longer had.
        stackHasTrick = false;
        stackHasBarrel = false;
        judgeRide(how);
        endNote = (rideMedal >= 0 ? MEDAL_NAMES[rideMedal] + " MEDAL  ·  " : "")
                + "WAVE " + heatWaves[4] + " OF " + HEAT_WAVES + " THIS HEAT";
        // Paddle back out: the wave belongs to the lineup until the priority clock runs down.
        priorityAt = sessionSeconds + PRIORITY_WAIT;
        paddleOut = 0f;
        npcRider = queue[0];
        for (int i = 0; i < queue.length - 1; i++) {
            queue[i] = queue[i + 1];
        }
        queue[queue.length - 1] = npcRider;
        npcRideStart = sessionSeconds;
        npcRideLen = npcRideLength();
        // The rest of the lineup is surfing the same heat out the back; most rides land a wave.
        for (int i = 0; i < heatNpc.length; i++) {
            if (i != npcRider && Math.random() < 0.55) {
                scoreNpcWave(i);
            }
        }
        if (heatRides >= HEAT_WAVES) {
            finishHeat();
        }
    }

    /** The surfer on the wave finishes - early if you paddle into the next one. */
    private void finishNpcRide() {
        if (npcRider < 0) {
            return;
        }
        // They are in the heat too, so that wave gets a score in front of you.
        float v = npcWave(npcRider);
        addWave(heatNpc[npcRider], v);
        heatWaves[npcRider]++;
        showPopup(NPC_NAMES[npcRider] + " RODE " + clock(npcRideLen) + "  ·  SCORES " + score1(v),
                NPC_COLORS[npcRider], 1.8);
        npcRider = -1;
    }

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        float speed = boat.value();
        float wave = waveSpeed();

        // ---------- big sets ----------
        double toSet = nextSetAt - sessionSeconds;
        boolean inSet = toSet <= 0 && toSet > -SET_LEN;
        if (inSet && !setActive) {
            setActive = true;
            setClean = phase == Phase.RIDING;
            setWaveShown = 0;
        }
        if (inSet) {
            int waveNo = 1 + (int) Math.min(2, (-toSet) / SET_WAVE);
            if (waveNo != setWaveShown) {
                setWaveShown = waveNo;
                showPopup("SET WAVE " + waveNo + " OF 3", 0xFF9FE3F0, 1.6);
                shake.kick(dp(7f));
            }
            if (phase != Phase.RIDING) {
                setClean = false;
            }
        } else if (setActive) {
            setActive = false;
            if (setClean && phase == Phase.RIDING) {
                score += 20;
                setsRidden++;
                showPopup("RODE THE WHOLE SET  +20", ACCENT, 2.0);
                cheerUntil = sessionSeconds + 2.5;
            }
            setClean = false;
            nextSetAt = sessionSeconds + SPOT_SET_GAP[spot] * (0.8 + Math.random() * 0.4);
        }
        // Each wave of the set swells up and settles; the lift eases so the face never snaps.
        float liftTarget = 0f;
        if (inSet) {
            float inWave = (float) (((-toSet) % SET_WAVE) / SET_WAVE);
            liftTarget = 0.65f + 0.35f * (float) Math.sin(Math.PI * inWave);
        }
        setLift += (liftTarget - setLift) * Math.min(1f, dt * 1.6f);

        if (phase == Phase.RIDING) {
            rideSeconds += dt;
        }
        if (phase == Phase.RIDING && saveUntil > 0) {
            // Hung up in the lip. The ride is not over: pull hard - or outrun the wave by 12% -
            // and you drive back down the face. Two of these per ride, then the lip wins.
            position = -1f;
            if (speed > wave * 1.12f) {
                rescue();
            } else if (sessionSeconds >= saveUntil) {
                saveUntil = 0;
                endRide(Phase.WIPEOUT);
                shake.kick(dp(18f));
                spray.burst(heroX, heroY - dp(30f), 60, dp(260f), 1.0f, dp(4f), 0xDDFFFFFF, true);
            }
        } else if (phase == Phase.RIDING) {
            // Position is the integral of the speed difference: match the wave and you hold. The first
            // seconds of a ride are forgiven - on the tablet a rower still getting up to speed was
            // wiped out after five seconds - and the drift is gentler than it first shipped (0.42).
            float gain = rideSeconds < 6 ? 0.08f : 0.3f;
            position += (speed - wave) * dt * gain;
            // The wave holds you in the pocket. Without this, position is a pure integral of the
            // speed difference: ANY standing mismatch saturates to +/-1 eventually, so a stable
            // pocket was impossible and the ride length was just "time until the integral ran
            // out" - raising the wave speed alone only changed which side you fell off. With the
            // restoring term the drift and set are what threaten you, which is the intended game.
            // A take-off with priority grips harder for its first seconds: that is the reward for
            // waiting your turn, and it is what pulls a ride back out of trouble.
            float grip = 0.12f + (sessionSeconds < gripUntil ? 0.16f : 0f);
            position -= position * grip * dt;
            // With the handle sensor, leaning carves along the face - a small correction, not a
            // substitute for matching the wave's pace.
            if (hasSteering()) {
                position += steering() * 0.18f * dt;
            }
            score += dt * (inPocket() ? 2.0 : 1.0) * (inBarrel() ? 3.0 : 1.0) * (inSet ? 1.5 : 1.0)
                    * stackMul() * SPOT_POINTS[spot];
            if (inPocket()) {
                ridePocketSeconds += dt;
            }
            if (!inBarrel() && sessionSeconds >= nextBarrelAt) {
                barrelUntil = sessionSeconds + 6;
                nextBarrelAt = sessionSeconds + SPOT_BARREL_GAP[spot] + Math.random() * 14;
                barrelPocketSeconds = 0;
            }
            // A barrel counts on the way out, and only if you actually held the pocket inside it.
            // The old test fired on whichever frames fell inside a dt-wide window, so it could
            // count the same barrel twice; this counts the transition instead.
            if (inBarrel()) {
                if (inPocket()) {
                    barrelPocketSeconds += dt;
                }
            } else if (wasBarrel) {
                if (barrelPocketSeconds > 2.0) {
                    barrels++;
                    rideBarrels++;
                    // The combo banner is the rarer, better message: only announce the plain
                    // barrel when this one did not complete a trick-barrel combo. (The trick
                    // path gets the same treatment by calling addStack after its own popup.)
                    if (!addStack(false)) {
                        showPopup("BARREL MADE  ·  STACK x" + stack, 0xFF9FE3F0, 1.8);
                    }
                    cheerUntil = sessionSeconds + 2.0;
                }
                barrelPocketSeconds = 0;
            }
            wasBarrel = inBarrel();
            // Medals as the ride clock passes each mark.
            while (rideMedal + 1 < MEDAL_AT.length && rideSeconds >= MEDAL_AT[rideMedal + 1]) {
                rideMedal++;
                showPopup(MEDAL_NAMES[rideMedal] + " MEDAL!", MEDAL_COLORS[rideMedal], 2.0);
                spray.burst(w * 0.5f, h * 0.30f, 40, dp(220f), 1.0f, dp(3.5f),
                        MEDAL_COLORS[rideMedal], false);
                cheerUntil = sessionSeconds + 2.0;
            }
            if (position <= -1f) {
                position = -1f;
                if (rideSaves < SAVES_PER_RIDE) {
                    saveUntil = sessionSeconds + SAVE_WINDOW;
                    shake.kick(dp(12f));
                    spray.burst(heroX, heroY - dp(40f), 24, dp(180f), 0.7f, dp(3f), 0xAAEAF6FF, true);
                } else {
                    endRide(Phase.WIPEOUT);
                    shake.kick(dp(18f));
                    spray.burst(heroX, heroY - dp(30f), 60, dp(260f), 1.0f, dp(4f), 0xDDFFFFFF, true);
                }
            } else if (position >= 1f) {
                endRide(Phase.KICKOUT);
            }
        }
        // The stack drains: keep landing tricks and barrels or it steps back down.
        if (stack > 1 && sessionSeconds >= stackUntil) {
            stack--;
            stackUntil = sessionSeconds + STACK_WINDOW * 0.6;
            if (stack <= 1) {
                stackHasTrick = false;
                stackHasBarrel = false;
            }
        }
        if (phase == Phase.WAITING) {
            paddleOut = Math.min(1f, paddleOut + dt * 0.35f);
        }
        // Back to paddling out on its own once the judges and any heat result have had their
        // moment. A rower mid-piece should never have to take a hand off the handle, and priority
        // still gates the next take-off, so this cannot skip the queue.
        if ((phase == Phase.WIPEOUT || phase == Phase.KICKOUT)
                && sessionSeconds - endedAt > 5.0 && sessionSeconds >= heatShowUntil) {
            phase = Phase.WAITING;
        }
        // A trick lands - or does not, if the ride ended mid-air.
        if (trickPending && sessionSeconds - trickStart >= TRICK_LEN) {
            trickPending = false;
            if (phase == Phase.RIDING) {
                rideTricks++;
                sessionTricks++;
                int pts = Math.round((10 + 5 * Math.min(rideTricks - 1, 4)) * (inSet ? 2 : 1)
                        * stackMul());
                score += pts;
                trickPop = TRICKS[trickName] + "  +" + pts;
                trickPopAt = sessionSeconds;
                showPopup(TRICKS[trickName] + "  +" + pts + "  x" + stack
                        + (inSet ? "  SET BONUS" : ""), 0xFFF5C518, 1.8);
                cheerUntil = sessionSeconds + 2.0;
                shake.kick(dp(6f));
                // After the trick popup, so a combo or an unlock - both rarer - takes the banner.
                addStack(true);
                bankTrick();
            }
        }
        if (npcRider >= 0 && sessionSeconds - npcRideStart >= NPC_SHOW) {
            finishNpcRide();
        }
        shake.step(dt);
        spray.step(dt, dp(260f));

        // ---------- scene ----------
        // 3.27 motion pass: everything below is drawn through a camera that frames the surfer
        // (world units are the old screen layout, so no gameplay value moves), the surfer is a
        // full-size figure driven by strokePhase(), and the lip, face and tube are animated.
        float horizon = h * 0.26f;
        float lipX = w * 0.74f;
        // A bigger spot stands taller: the crest climbs toward (and at MAVERICK BAY just past)
        // the horizon, so an unlocked spot reads as a bigger wave without running any faster.
        float sizeMul = SPOT_SIZE[spot];
        float baseCrest = h * (0.30f - 0.055f * (sizeMul - 1f) / 0.28f);
        float crestY = baseCrest - setLift * h * 0.08f;
        float troughY = h * 0.86f;
        float faceRun = w * 0.62f;
        float seaBottom = h * 0.62f;
        ensureGradients(w, h, horizon, lipX, baseCrest, troughY, faceRun);
        // Lip: the curl, thrown further over during a barrel and taller in a big set. The throw is
        // eased for display only; inBarrel() and the scoring still switch on the instant.
        float throwOver = (inBarrel() ? w * 0.30f : w * 0.10f) + setLift * w * 0.05f
                + (sizeMul - 1f) * w * 0.12f;
        if (throwShown < 0f) {
            throwShown = throwOver;
        }
        throwShown += (throwOver - throwShown) * Math.min(1f, dt * 3.5f);
        // 0 = the ordinary curl, 1 = a fully open barrel with its curtain down.
        float open = Math.max(0f, Math.min(1f, (throwShown - w * 0.13f) / (w * 0.15f)));
        float lift = crestY - baseCrest;

        animateRider(dt, speed, lipX, crestY, troughY, faceRun);
        buildLip(lipX, crestY, troughY, faceRun, open);
        updateCamera(w, h, dt, open, crestY - lipH);

        c.save();
        c.translate(shake.dx, shake.dy);
        c.translate(w * 0.5f, h * 0.5f);
        c.scale(camZ, camZ);
        c.translate(-camX, -camY);
        drawBackdrop(c, w, h, horizon, seaBottom, dt, toSet, lipX, crestY, troughY, faceRun);
        drawFace(c, w, h, lipX, crestY, troughY, faceRun, speed);
        drawSoup(c, w, h, lipX, baseCrest, lift);
        drawCavity(c, lipX, crestY, troughY, faceRun, open);
        if (npcRider >= 0) {
            drawNpcRider(c, lipX, crestY, troughY, faceRun);
        }
        drawRiderLayer(c, w, lipX, crestY, troughY, faceRun, horizon, seaBottom);
        drawLip(c, w, lipX, crestY, lift, open, speed, dt);
        spray.draw(c);
        drawTrickPop(c);
        // A dolphin leaps in the foreground now and then.
        double sinceDolphin = sessionSeconds - dolphinAt;
        if (sinceDolphin > 0 && sinceDolphin < 1.4) {
            float f = (float) (sinceDolphin / 1.4);
            float dx = w * (0.15f + 0.3f * f);
            float dy = h * 0.92f - (float) Math.sin(Math.PI * f) * h * 0.16f;
            drawDolphin(c, dx, dy, -60 + 120 * f, 1f, 0xFF6E8FA8);
            if (f < 0.08f || f > 0.92f) {
                spray.burst(dx, h * 0.92f, 6, dp(90f), 0.5f, dp(2.5f), 0xCCEAF6FF, true);
            }
        } else if (sinceDolphin >= 1.4) {
            dolphinAt = sessionSeconds + 12 + Math.random() * 14;
        }
        // Barrel light: rays through the curl.
        if (inBarrel() && phase == Phase.RIDING) {
            paint.setStrokeWidth(dp(14f));
            for (int k = 0; k < 5; k++) {
                paint.setColor(0x14FFFFFF);
                float ox = lipX - w * 0.05f * k;
                c.drawLine(ox, crestY, ox - w * 0.25f, h, paint);
            }
        }
        c.restore();

        if (inBarrel() && phase == Phase.RIDING) {
            vignette(c, w, h, 0.55f, vigBarrel);
        }
        if (phase == Phase.RIDING && saveUntil > 0) {
            drawLipSave(c, w, h);
        }
        // Pops: entering the pocket, and every 25 points.
        if (phase == Phase.RIDING) {
            if (inPocket() && !wasPocket && !tricking()) {
                showPopup(inBarrel() ? "3x IN THE BARREL!" : "2x POCKET!", 0xFFF5C518, 1.4);
                spray.burst(heroX, heroY - dp(20f), 26, dp(180f), 0.7f, dp(3.5f), 0xDDEAF6FF, true);
            }
            int mark = (int) (score / 25);
            if (mark > lastScoreMark) {
                lastScoreMark = mark;
                if (sessionSeconds >= popupUntil - 0.6) {
                    showPopup("+" + (mark * 25) + " POINTS", 0xFFF5C518, 1.4);
                }
            }
        }
        wasPocket = inPocket();
        if (sessionSeconds < popupUntil) {
            // 3.27: up out of the middle of the screen, where the camera now keeps the surfer.
            float rise = (float) (1.4 - Math.min(1.4, popupUntil - sessionSeconds)) * dp(24f);
            // While the heat result board is up (its top is at 0.24 h) the pop goes under it.
            boolean board = sessionSeconds >= heatShowFrom && sessionSeconds < heatShowUntil;
            float py = board ? h * 0.24f + dp(196f) + dp(44f) : h * 0.25f;
            bold(c, popup, w * 0.45f, py - rise, 26f, popupColor, Paint.Align.CENTER);
        }
        if (!inPocket() && phase == Phase.RIDING) {
            vignette(c, w, h, 0.25f + Math.abs(position) * 0.5f,
                    position < 0 ? vigDanger : vigShoulder);
        }
        // ---------- HUD ----------
        // The band: where you are on the face, with the pocket and the trick zone marked.
        float bandW = w * 0.52f;
        float bx = w * 0.5f - bandW / 2f;
        // 3.25: raised, with its labels above the track. They used to sit on the footer's value
        // line, so LIP ran into POINTS and SHOULDER into MEDALS.
        float by = h - dp(64f);
        panel(c, bx - dp(16f), by - dp(26f), bx + bandW + dp(16f), by + dp(20f), dp(12f), 0x99);
        paint.setColor(0x66000000);
        c.drawRoundRect(bx, by, bx + bandW, by + dp(14f), dp(7f), dp(7f), paint);
        paint.setColor(0x4435D0BA);
        c.drawRect(bx + bandW * 0.325f, by, bx + bandW * 0.675f, by + dp(14f), paint);
        paint.setColor(0x66F5C518);
        c.drawRect(bx + bandW * 0.05f, by + dp(10f), bx + bandW * 0.45f, by + dp(14f), paint);
        gloss(c, bx, by, bx + bandW, by + dp(14f));
        float px = bx + bandW * ((position + 1f) / 2f);
        int markCol = inPocket() ? ACCENT : position < 0 ? BAD : WARN;
        Fx.glow(c, px, by + dp(7f), dp(22f), alpha(markCol, 0x60));
        paint.setColor(markCol);
        c.drawRoundRect(px - dp(4f), by - dp(4f), px + dp(4f), by + dp(18f), dp(3f), dp(3f), paint);
        gloss(c, px - dp(4f), by - dp(4f), px + dp(4f), by + dp(18f));
        label(c, "LIP", bx, by - dp(8f), 8.5f, BAD, Paint.Align.LEFT);
        label(c, "TRICK ZONE", bx + bandW * 0.25f, by - dp(8f), 8.5f, 0xFFF5C518, Paint.Align.CENTER);
        label(c, "POCKET", w * 0.5f, by - dp(8f), 8.5f, ACCENT, Paint.Align.CENTER);
        label(c, "SHOULDER", bx + bandW, by - dp(8f), 8.5f, WARN, Paint.Align.RIGHT);

        // Sweet-spot bar up the right edge: where you are on the face, the pocket in green, and an
        // arrow for which way you are drifting - up when you are faster than the wave, down when
        // slower. Readable at a glance, mid-stroke, without looking for the surfer.
        float sx = w - dp(30f);
        float sTop = h * 0.16f;
        float sBottom = h * 0.70f;
        float sMid = (sTop + sBottom) / 2f;
        float half = (sBottom - sTop) / 2f;
        // Backed by a panel now: the whitewater behind it is bright.
        panel(c, sx - dp(78f), sTop - dp(28f), w - dp(4f), sBottom + dp(26f), dp(12f), 0xA0);
        paint.setColor(0x66000000);
        c.drawRoundRect(sx - dp(10f), sTop, sx + dp(10f), sBottom, dp(10f), dp(10f), paint);
        paint.setColor(0x7735D0BA);
        c.drawRect(sx - dp(10f), sMid - half * 0.35f, sx + dp(10f), sMid + half * 0.35f, paint);
        paint.setColor(0x88F5C518);
        c.drawRect(sx - dp(10f), sMid + half * 0.1f, sx - dp(6f), sMid + half * 0.9f, paint);
        paint.setColor(0x26FFFFFF);
        c.drawRoundRect(sx - dp(9f), sTop + dp(2f), sx - dp(3f), sBottom - dp(2f), dp(3f), dp(3f), paint);
        float marker = sMid - half * Math.max(-1f, Math.min(1f, position));
        Fx.glow(c, sx, marker, dp(30f), alpha(markCol, 0x60));
        paint.setColor(markCol);
        c.drawRoundRect(sx - dp(16f), marker - dp(5f), sx + dp(16f), marker + dp(5f), dp(4f), dp(4f), paint);
        gloss(c, sx - dp(16f), marker - dp(5f), sx + dp(16f), marker + dp(5f));
        paint.setColor(markCol);
        if (phase == Phase.RIDING && Math.abs(speed - wave) > 0.08f) {
            boolean up = speed > wave;
            float ay = marker + (up ? -dp(14f) : dp(14f));
            path.rewind();
            path.moveTo(sx - dp(8f), ay + (up ? dp(6f) : -dp(6f)));
            path.lineTo(sx + dp(8f), ay + (up ? dp(6f) : -dp(6f)));
            path.lineTo(sx, ay - (up ? dp(6f) : -dp(6f)));
            path.close();
            c.drawPath(path, paint);
        }
        // Right-aligned inside the panel: centred on the bar, SHOULDER ran off the screen edge.
        label(c, "SHOULDER", w - dp(10f), sTop - dp(9f), 8f, WARN, Paint.Align.RIGHT);
        label(c, "LIP", sx, sBottom + dp(18f), 8f, BAD, Paint.Align.CENTER);
        label(c, "POCKET", sx - dp(18f), sMid + dp(3f), 8f, ACCENT, Paint.Align.RIGHT);
        label(c, "TRICK", sx - dp(18f), sMid + half * 0.62f, 8f, 0xFFF5C518, Paint.Align.RIGHT);

        String big;
        String cap;
        int col;
        boolean priority = sessionSeconds >= priorityAt;
        switch (phase) {
            case WAITING:
                big = priority ? "YOUR WAVE - GO" : "PADDLE BACK OUT";
                cap = priority
                        ? "you have priority - get above 1.0 m/s to take off"
                        : "wait your turn for the clean take-off bonus  ·  sprint past "
                                + dropInWatts() + " W to drop in early (half score)";
                col = priority ? ACCENT : DIM;
                break;
            case WIPEOUT:
                big = "WIPEOUT";
                cap = "the lip got you after " + clock(rideSeconds) + "  ·  " + endNote + "  ·  tap for another";
                col = BAD;
                break;
            case KICKOUT:
                big = "LOST THE WAVE";
                cap = "too far ahead - rode " + clock(rideSeconds) + "  ·  " + endNote + "  ·  tap for another";
                col = WARN;
                break;
            default:
                big = clock(rideSeconds);
                if (saveUntil > 0) {
                    cap = "IN THE LIP - PULL HARD TO SAVE IT!";
                    col = BAD;
                } else if (tricking()) {
                    cap = TRICKS[trickName] + "!";
                    col = 0xFFF5C518;
                } else if (inBarrel()) {
                    cap = inPocket() ? "IN THE BARREL - TRIPLE SCORE" : "BARREL - GET IN THE POCKET";
                    col = inPocket() ? ACCENT : WARN;
                } else if (position <= -0.6f) {
                    cap = "PULL HARDER - WAVE IS DOING " + score1(wave) + " m/s";
                    col = BAD;
                } else if (inTrickZone() && rideSeconds > 3
                        && sessionSeconds - trickStart > TRICK_LEN + TRICK_COOLDOWN) {
                    cap = "TOP OF THE WAVE - SURGE PAST " + surgeWatts() + " W FOR A TRICK";
                    col = 0xFFF5C518;
                } else if (inPocket()) {
                    cap = "IN THE POCKET - DOUBLE SCORE";
                    col = ACCENT;
                } else if (position < 0) {
                    cap = "PULL HARDER - WAVE IS DOING " + score1(wave) + " m/s";
                    col = BAD;
                } else {
                    cap = "EASE OFF - WAVE IS DOING " + score1(wave) + " m/s";
                    col = WARN;
                }
        }
        bold(c, big, w * 0.5f, dp(36f), phase == Phase.RIDING ? 40f : 24f, col, Paint.Align.CENTER);
        bold(c, cap, w * 0.5f, dp(54f), 11f, col, Paint.Align.CENTER);

        if (phase == Phase.RIDING) {
            drawMedalProgress(c, w * 0.5f, dp(70f));
        }
        // Set announcement: counted down as the swells march in, then the wave number.
        if (toSet > 0 && toSet <= SET_WARN) {
            float pulse = 0.75f + 0.25f * (float) Math.sin(sessionSeconds * 8);
            int a = (int) (255 * pulse);
            bold(c, "BIG SET ROLLING IN  ·  " + (int) Math.ceil(toSet), w * 0.5f, dp(102f), 20f,
                    (a << 24) | 0x9FE3F0, Paint.Align.CENTER);
            label(c, "taller, faster wave - tricks and points worth more", w * 0.5f, dp(118f), 9.5f,
                    0xCC9FE3F0, Paint.Align.CENTER);
        } else if (inSet) {
            bold(c, "BIG SET  ·  WAVE " + setWaveShown + " OF 3", w * 0.5f, dp(102f), 16f,
                    0xFF9FE3F0, Paint.Align.CENTER);
        }

        drawSpotChip(c);
        drawBoard(c);
        drawStack(c, w);
        if (phase == Phase.WAITING) {
            drawPriority(c, w, h);
        }
        boolean heatShowing = sessionSeconds >= heatShowFrom && sessionSeconds < heatShowUntil;
        if (!heatShowing && (phase == Phase.WIPEOUT || phase == Phase.KICKOUT)
                && sessionSeconds - judgeAt < JUDGE_SHOW + 1.4) {
            drawJudging(c, w, h);
        }
        if (heatShowing) {
            drawHeatResult(c, w, h);
        }

        float fy = h - dp(12f);
        float colw = w / 6f;
        // While the result board is up it is the heat just finished that the figures belong to.
        stat(c, colw * 0.5f, fy,
                score1(heatShowing ? lastHeat[4] : total(heatMine)) + " / 30",
                heatShowing ? "HEAT " + (heatNumber - 1) + "  ·  FINAL"
                        : "HEAT " + heatNumber + "  ·  WAVE "
                                + Math.min(HEAT_WAVES, heatWaves[4] + 1) + " OF " + HEAT_WAVES);
        stat(c, colw * 1.5f, fy, String.valueOf(Math.round(score)), "POINTS");
        stat(c, colw * 2.5f, fy, barrels + " / " + sessionSaves, "BARRELS · SAVES");
        stat(c, colw * 3.5f, fy, sessionTricks + " / " + lifetimeTricks, "TRICKS · LIFETIME");
        drawMedalTally(c, colw * 4.5f, fy);
        float allTime = Math.max(bestHeat, bests.get("surf.heat", 0f));
        stat(c, colw * 5.5f, fy, allTime > 0f ? score1(allTime) : "--", "BEST HEAT");
    }

    /**
     * One decimal place, without {@code String.format}. This is called up to thirteen times a
     * frame - five board rows, five result rows, three judges' cards and the footer - and a
     * Formatter per call is exactly the kind of frame-loop garbage the older hardware stutters on.
     * Scores are never negative here, but clamp anyway so a stray value cannot print "-2.-4".
     */
    private static String score1(float v) {
        int t = Math.round(v * 10f);
        if (t < 0) {
            t = 0;
        }
        return (t / 10) + "." + (t % 10);
    }

    private void ensureGradients(float w, float h, float horizon, float lipX, float crestY,
                                 float troughY, float faceRun) {
        if (w == gradW && h == gradH && spot == gradSpot && skyGrad != null) {
            return;
        }
        gradW = w;
        gradH = h;
        gradSpot = spot;
        int skyTop = SPOT_SKY[spot][0];
        int skyLow = SPOT_SKY[spot][1];
        int seaTop = SPOT_SEA[spot][0];
        int seaLow = SPOT_SEA[spot][1];
        int faceHi = SPOT_FACE[spot][0];
        int faceLo = SPOT_FACE[spot][1];
        float seaBottom = h * 0.62f;
        skyGrad = new LinearGradient(0, 0, 0, horizon,
                new int[] {mix(skyTop, 0xFF000000, 0.25f), skyTop, mix(skyTop, skyLow, 0.55f), skyLow},
                new float[] {0f, 0.35f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        horizonGlowGrad = new LinearGradient(0, horizon * 0.45f, 0, horizon,
                alpha(mix(skyLow, 0xFFFFF4E0, 0.35f), 0), alpha(mix(skyLow, 0xFFFFF4E0, 0.35f), 0x80),
                Shader.TileMode.CLAMP);
        // The sea darkens toward the viewer, and the far water takes the sky's colour (haze).
        seaGrad = new LinearGradient(0, horizon, 0, h,
                new int[] {mix(seaTop, skyLow, 0.18f), seaTop, seaLow, mix(seaLow, 0xFF000000, 0.3f)},
                new float[] {0f, 0.12f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        hazeGrad = new LinearGradient(0, horizon, 0, horizon + (seaBottom - horizon) * 0.55f,
                alpha(mix(skyLow, seaTop, 0.45f), 0x78), alpha(mix(skyLow, seaTop, 0.45f), 0),
                Shader.TileMode.CLAMP);
        sunColumnGrad = new LinearGradient(0, horizon, 0, seaBottom + h * 0.08f,
                0x88FFE3B0, 0x00FFE3B0, Shader.TileMode.CLAMP);
        // The face: lit near the crest, deep at the base, nearly black where it meets the frame.
        faceGrad = new LinearGradient(0, crestY, 0, h,
                new int[] {mix(faceHi, 0xFFFFFFFF, 0.06f), faceHi, faceLo, mix(faceLo, 0xFF000000, 0.35f)},
                new float[] {0f, 0.22f, 0.7f, 1f}, Shader.TileMode.CLAMP);
        glassColor = mix(SPOT_LIP[spot], 0xFF3FE6C0, 0.42f);
        glassLight = mix(glassColor, 0xFFFFFFFF, 0.55f);
        cavityColor = mix(faceLo, 0xFF000000, 0.45f);
        // Thin water at the top of the lip glows; the throat of the curl is deeper.
        lipGrad = new LinearGradient(0, crestY - dp(58f), 0, crestY + dp(34f),
                new int[] {glassLight, glassColor, SPOT_LIP[spot], faceHi},
                new float[] {0f, 0.3f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        curtainGrad = new LinearGradient(0, crestY - dp(110f), 0, troughY,
                new int[] {glassLight, glassColor, alpha(SPOT_LIP[spot], 0xE8), alpha(glassColor, 0xD0)},
                new float[] {0f, 0.25f, 0.6f, 1f}, Shader.TileMode.CLAMP);
        soupGrad = new LinearGradient(0, crestY - dp(14f), 0, crestY + h * 0.17f,
                new int[] {0xF8FFFFFF, 0xD8EAF6FF, 0x70D8ECF8, 0x00D8ECF8},
                new float[] {0f, 0.3f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        float vr = Math.max(w, h) * 0.75f;
        float[] vStops = {0f, 0.55f, 1f};
        vigDanger = new RadialGradient(w / 2f, h / 2f, vr, new int[] {0, 0, 0xC88A1010}, vStops,
                Shader.TileMode.CLAMP);
        vigShoulder = new RadialGradient(w / 2f, h / 2f, vr, new int[] {0, 0, 0xC81A3A5A}, vStops,
                Shader.TileMode.CLAMP);
        vigBarrel = new RadialGradient(w / 2f, h / 2f, vr, new int[] {0, 0, 0xC808243A}, vStops,
                Shader.TileMode.CLAMP);
        // Land on the horizon: a nearer headland and a paler island beyond it (aerial perspective).
        nearLandColor = mix(skyLow, seaLow, 0.62f);
        farLandColor = mix(skyLow, seaTop, 0.32f);
        cloudBody = mix(mix(skyTop, skyLow, 0.6f), 0xFFFFFFFF, 0.12f);
        cloudRim = mix(skyLow, 0xFFFFF0D8, 0.45f);
        headlandPath.rewind();
        float hx0 = w * 0.29f;
        float hx1 = w * 0.52f;
        headlandPath.moveTo(hx0, horizon + dp(2f));
        for (int i = 0; i <= 28; i++) {
            float f = i / 28f;
            float env = (float) Math.sin(Math.PI * Math.pow(f, 0.62));
            float ridge = 0.78f + 0.14f * (float) Math.sin(i * 2.3) + 0.08f * (float) Math.sin(i * 5.1);
            headlandPath.lineTo(hx0 + (hx1 - hx0) * f, horizon - dp(30f) * env * ridge);
        }
        headlandPath.lineTo(hx1, horizon + dp(2f));
        headlandPath.close();
        islandPath.rewind();
        float ix0 = w * 0.50f;
        float ix1 = w * 0.63f;
        islandPath.moveTo(ix0, horizon + dp(2f));
        for (int i = 0; i <= 16; i++) {
            float f = i / 16f;
            float env = (float) Math.sin(Math.PI * f);
            float ridge = 0.8f + 0.2f * (float) Math.sin(i * 3.7);
            islandPath.lineTo(ix0 + (ix1 - ix0) * f, horizon - dp(14f) * env * ridge);
        }
        islandPath.lineTo(ix1, horizon + dp(2f));
        islandPath.close();
        bakeScene(w, h, horizon, seaBottom, lipX, crestY, troughY, faceRun);
    }

    /* ---------- 3.29: the baked layers (see the note above BAKE_S) ---------- */

    /**
     * Bakes the static backdrop and the resting face for this size and spot. Runs from
     * ensureGradients, so on the first frame and when the spot changes between rides; it
     * allocates, which is fine here and nowhere in the frame loop. Every layer is drawn by the
     * code that used to draw it live each frame, in the same order, so it looks the same.
     */
    private void bakeScene(float w, float h, float horizon, float seaBottom, float lipX,
                           float crestY, float troughY, float faceRun) {
        backM = dp(24f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Sky, horizon glow, sea and haze: functions of y alone, so a 2 px column holds them.
        colTop = -h * 0.14f - backM;
        float colBottom = h + backM;
        colS = Math.min(1f, TEX_MAX / (colBottom - colTop));
        int ch = (int) Math.ceil((colBottom - colTop) * colS);
        columnBmp = newLayer(2, ch);
        Canvas cv = new Canvas(columnBmp);
        cv.scale(1f, colS);
        cv.translate(0f, -colTop);
        p.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        p.setShader(skyGrad);
        cv.drawRect(-10f, colTop - 2f, 10f, horizon + dp(2f), p);
        p.setShader(horizonGlowGrad);
        cv.drawRect(-10f, horizon * 0.45f, 10f, horizon + dp(2f), p);
        p.setShader(seaGrad);
        cv.drawRect(-10f, horizon, 10f, colBottom + 2f, p);
        p.setShader(hazeGrad);
        cv.drawRect(-10f, horizon, 10f, seaBottom, p);
        p.setShader(null);
        columnBmp.prepareToDraw();

        // The sun, its two-layer halo and the land, all above the horizon (the opaque sea used to
        // cover whatever of them reached below it).
        float sunX = w * 0.22f;
        float sunY = horizon - dp(6f);
        float sx0 = sunX - dp(172f);
        float sx1 = Math.max(w * 0.63f, sunX + dp(172f)) + dp(2f);
        float sy0 = sunY - dp(172f);
        float sy1 = horizon + dp(1f);
        float ss = Math.min(BAKE_S, Math.min(TEX_MAX / (sx1 - sx0), TEX_MAX / (sy1 - sy0)));
        skyBmp = newLayer((int) Math.ceil((sx1 - sx0) * ss), (int) Math.ceil((sy1 - sy0) * ss));
        skyDst.set(sx0, sy0, sx0 + skyBmp.getWidth() / ss, sy0 + skyBmp.getHeight() / ss);
        cv = new Canvas(skyBmp);
        cv.scale(ss, ss);
        cv.translate(-sx0, -sy0);
        cv.clipRect(sx0 - 1f, sy0 - 1f, sx1 + 1f, horizon);
        Fx.glow(cv, sunX, sunY, dp(170f), 0x40FFC890);
        Fx.glow(cv, sunX, sunY, dp(70f), 0x88FFD9A0);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFE0A8);
        cv.drawCircle(sunX, sunY, dp(24f), p);
        p.setColor(0xFFFFF4DC);
        cv.drawCircle(sunX - dp(2f), sunY - dp(2f), dp(17f), p);
        p.setColor(farLandColor);
        cv.drawPath(islandPath, p);
        p.setColor(nearLandColor);
        cv.drawPath(headlandPath, p);
        skyBmp.prepareToDraw();

        // The sun's road on the water: narrow at the horizon, widening and fading toward the viewer.
        float roadEnd = seaBottom + h * 0.08f;
        float rx0 = sunX - dp(86f);
        float rx1 = sunX + dp(86f);
        float ry0 = horizon - dp(1f);
        float ry1 = roadEnd + dp(2f);
        float rs = Math.min(BAKE_S, Math.min(TEX_MAX / (rx1 - rx0), TEX_MAX / (ry1 - ry0)));
        roadBmp = newLayer((int) Math.ceil((rx1 - rx0) * rs), (int) Math.ceil((ry1 - ry0) * rs));
        roadDst.set(rx0, ry0, rx0 + roadBmp.getWidth() / rs, ry0 + roadBmp.getHeight() / rs);
        cv = new Canvas(roadBmp);
        cv.scale(rs, rs);
        cv.translate(-rx0, -ry0);
        cv.clipRect(rx0 - 1f, horizon, rx1 + 1f, ry1 + 1f);
        p.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        p.setShader(sunColumnGrad);
        cv.drawOval(sunX - dp(84f), horizon - dp(4f), sunX + dp(84f), horizon + (roadEnd - horizon) * 2f, p);
        p.setShader(null);
        roadBmp.prepareToDraw();

        // The face at its resting crest: fill, backlit glass, glows and the crest highlight.
        faceBaseCrest = crestY;
        faceL = lipX - faceRun - dp(3f);
        faceT = crestY - dp(3f);
        float faceR = w + backM;
        float faceB = h + backM;
        faceS = Math.min(BAKE_S, Math.min(TEX_MAX / (faceR - faceL), TEX_MAX / (faceB - faceT)));
        int fw = (int) Math.ceil((faceR - faceL) * faceS);
        int fh = (int) Math.ceil((faceB - faceT) * faceS);
        faceBmp = newLayer(fw, fh);
        cv = new Canvas(faceBmp);
        cv.scale(faceS, faceS);
        cv.translate(-faceL, -faceT);
        // The curve finely sampled (96 steps, densest at the lip where it is steepest): the old
        // 10 dp steps cut the corner at the lip by 2 px; this is within 0.02 px everywhere.
        int fine = 96;
        facePath.rewind();
        facePath.moveTo(faceR + dp(10f), crestY);
        facePath.lineTo(lipX, crestY);
        crestPath.rewind();
        // Starts off the right edge so the wide glow strokes have no butt end inside the face.
        crestPath.moveTo(w + dp(60f), crestY);
        crestPath.lineTo(lipX, crestY);
        for (int i = 1; i <= fine; i++) {
            float px = lipX - faceRun * (float) Math.pow(i / (double) fine, 2.78);
            float py = faceY(px, lipX, crestY, troughY, faceRun);
            facePath.lineTo(px, py);
            crestPath.lineTo(px, py);
        }
        facePath.lineTo(lipX - faceRun, faceB + dp(10f));
        facePath.lineTo(faceR + dp(10f), faceB + dp(10f));
        facePath.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        p.setShader(faceGrad);
        cv.drawPath(facePath, p);
        p.setShader(null);
        cv.save();
        cv.clipPath(facePath);
        // Backlit water: the top of the face is thin enough for the low sun to shine through.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        for (int k = 0; k < GLASS_W.length; k++) {
            p.setStrokeWidth(dp(GLASS_W[k]));
            p.setColor(alpha(glassColor, GLASS_A[k]));
            cv.drawPath(crestPath, p);
        }
        p.setStyle(Paint.Style.FILL);
        Fx.glow(cv, lipX - faceRun * 0.16f, crestY + dp(46f), dp(230f), alpha(glassLight, 0x50));
        Fx.glow(cv, lipX - dp(40f), crestY + dp(20f), dp(110f), 0x44FFE9C0);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(6f));
        p.setColor(alpha(glassLight, 0xA0));
        cv.drawPath(crestPath, p);
        cv.restore();
        faceBmp.prepareToDraw();

        // Column edges, shared by the backdrop and the face and snapped to the face bitmap's
        // pixel grid. Between the face's left edge and the lip each column covers an equal drop
        // of the crest (the curve is steepest at the lip, so the columns narrow toward it), which
        // keeps the strip painted twice - sea under the face, face's clear corner over the sea -
        // to about 4% of the screen.
        float left = lipX - faceRun;
        cutX[0] = faceL;
        cutX[1] = snapFace(left + dp(3f));
        for (int j = 1; j < FACE_COLS; j++) {
            cutX[j + 1] = snapFace(lipX - faceRun
                    * (float) Math.pow((FACE_COLS - j) / (double) FACE_COLS, 1.0 / 0.72));
        }
        cutX[FACE_COLS + 1] = snapFace(lipX);
        cutX[FACE_COLS + 2] = faceL + fw / faceS;
        for (int i = 0; i < cutX.length; i++) {
            cutPx[i] = Math.round((cutX[i] - faceL) * faceS);
        }

        // The lip's glow, as a gradient: alpha 0x66 at the centre to 0 at the rim, exactly what
        // Fx.glow's sprite draws, so it can fill the lip instead of sitting inside a clipPath.
        float lr = Math.max(1f, Math.round(dp(90f)));
        lipGlowGrad = new RadialGradient(0f, 0f, lr, 0x66FFE9C0, 0x00FFE9C0, Shader.TileMode.CLAMP);
        float ar = Math.max(1f, Math.round(dp(200f)));
        cavGlowA = new RadialGradient(0f, 0f, ar, alpha(glassColor, 0x88), alpha(glassColor, 0),
                Shader.TileMode.CLAMP);
        float br = Math.max(1f, Math.round(dp(130f)));
        cavGlowB = new RadialGradient(0f, 0f, br, alpha(glassColor, 0x44), alpha(glassColor, 0),
                Shader.TileMode.CLAMP);
    }

    private float snapFace(float x) {
        return faceL + Math.round((x - faceL) * faceS) / faceS;
    }

    /**
     * A fresh bitmap per bake (first frame, or a spot change between rides). Never redrawn in
     * place: the render thread may still be drawing the previous frame from the old one.
     */
    private static Bitmap newLayer(int bw, int bh) {
        return Bitmap.createBitmap(Math.max(1, bw), Math.max(1, bh), Bitmap.Config.ARGB_8888);
    }

    /**
     * The set's three swells march in from the horizon during the six-second warning, so the
     * announcement is something you can see coming, not just a banner.
     */
    private void drawIncomingSet(Canvas c, float w, float horizon, float seaBottom, double toSet) {
        if (toSet <= 0 || toSet > SET_WARN) {
            return;
        }
        float right = w * 0.62f;
        float prog0 = (float) (1.0 - toSet / SET_WARN);
        for (int k = 0; k < 3; k++) {
            float prog = prog0 * 1.4f - k * 0.2f;
            if (prog <= 0f || prog >= 1f) {
                continue;
            }
            float y = horizon + dp(6f) + (seaBottom - horizon) * prog;
            float thick = dp(4f) + prog * dp(12f);
            paint.setColor(0x88062238);
            c.drawRoundRect(0, y - thick, right, y + thick * 0.4f, thick, thick, paint);
            paint.setColor((Math.round(90 + 120 * prog) << 24) | 0x00E8F4FF);
            for (float x = dp(8f); x < right; x += dp(46f)) {
                float bob = (float) Math.sin(x / dp(60f) + sessionSeconds * 4 + k) * dp(2f);
                c.drawRoundRect(x, y - thick + bob, x + dp(22f) + prog * dp(14f),
                        y - thick + dp(2.5f) + bob, dp(1.5f), dp(1.5f), paint);
            }
        }
    }

    /** The other surfers sitting out back on their boards, in the order they will go. */
    private void drawLineup(Canvas c, float w, float horizon, float seaBottom) {
        float baseY = horizon + (seaBottom - horizon) * 0.42f;
        boolean cheer = sessionSeconds < cheerUntil;
        int slot = 0;
        for (int i = 0; i < queue.length; i++) {
            int who = queue[i];
            if (who == npcRider) {
                continue;
            }
            float x = w * (0.05f + slot * 0.075f);
            float bob = (float) Math.sin(sessionSeconds * 1.6 + who * 1.3) * dp(3f);
            float y = baseY + bob + (slot % 2) * dp(10f);
            // 3.27: half as big again - at 1x they were specks from the seat.
            c.save();
            c.scale(1.5f, 1.5f, x, y);
            drawSitter(c, x, y, NPC_COLORS[who], cheer && ((int) (sessionSeconds * 4) + who) % 2 == 0);
            c.restore();
            label(c, slot == 0 ? NPC_NAMES[who] + " - NEXT" : NPC_NAMES[who], x, y - dp(50f), 9f,
                    NPC_COLORS[who], Paint.Align.CENTER);
            slot++;
        }
    }

    private void drawSitter(Canvas c, float x, float y, int color, boolean armsUp) {
        float s = dp(1f);
        paint.setColor(0x44E8F4FF);
        c.drawOval(x - 24 * s, y + 2 * s, x + 24 * s, y + 8 * s, paint);          // ripple
        paint.setColor(0x26E8F4FF);
        c.drawOval(x - 31 * s, y + 5 * s, x + 31 * s, y + 11 * s, paint);
        drawSurfboard(c, x, y + 1 * s, 0f, 0.95f, 0xFFF2EAD8, true);
        // Sitting astride the board: thigh, torso, arms - round-capped limbs over a dark outline.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            float extra = pass == 0 ? 2.4f * s : 0f;
            paint.setColor(pass == 0 ? 0xC0061420 : color);
            paint.setStrokeWidth(4.2f * s + extra);
            c.drawLine(x - 1 * s, y - 3 * s, x + 7 * s, y + 1 * s, paint);       // thigh
            paint.setStrokeWidth(6.2f * s + extra);
            c.drawLine(x - 1 * s, y - 3 * s, x, y - 14 * s, paint);              // torso
            paint.setStrokeWidth(3.2f * s + extra);
            // Both arms as four round-capped segments (a stroked polyline is a CPU mask).
            float hand = armsUp ? 28f : 2f;
            float elbow = armsUp ? 20f : 8f;
            float handX = armsUp ? 7f : 6f;
            int n = 0;
            n = addSeg(linePts, n, x - handX * s, y - hand * s, x - 5 * s, y - elbow * s);
            n = addSeg(linePts, n, x - 5 * s, y - elbow * s, x, y - 13 * s);
            n = addSeg(linePts, n, x, y - 13 * s, x + 5 * s, y - elbow * s);
            n = addSeg(linePts, n, x + 5 * s, y - elbow * s, x + handX * s, y - hand * s);
            c.drawLines(linePts, 0, n, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
        drawHead(c, x, y - 19 * s, 4 * s);
    }

    /** Progress to the next medal under the ride clock. */
    private void drawMedalProgress(Canvas c, float cx, float y) {
        int next = rideMedal + 1;
        float barW = dp(220f);
        float x0 = cx - barW / 2f;
        paint.setColor(0x55000000);
        c.drawRoundRect(x0, y, x0 + barW, y + dp(6f), dp(3f), dp(3f), paint);
        if (next >= MEDAL_AT.length) {
            paint.setColor(MEDAL_COLORS[2]);
            c.drawRoundRect(x0, y, x0 + barW, y + dp(6f), dp(3f), dp(3f), paint);
            gloss(c, x0, y, x0 + barW, y + dp(6f));
            label(c, "GOLD - KEEP RIDING", cx, y + dp(18f), 8.5f, MEDAL_COLORS[2], Paint.Align.CENTER);
            return;
        }
        float from = next == 0 ? 0f : MEDAL_AT[next - 1];
        float frac = (float) Math.max(0, Math.min(1, (rideSeconds - from) / (MEDAL_AT[next] - from)));
        paint.setColor(MEDAL_COLORS[next]);
        c.drawRoundRect(x0, y, x0 + barW * frac, y + dp(6f), dp(3f), dp(3f), paint);
        gloss(c, x0, y, x0 + barW * frac, y + dp(6f));
        if (rideMedal >= 0) {
            drawMedal(c, x0 - dp(14f), y + dp(3f), dp(7f), MEDAL_COLORS[rideMedal]);
        }
        label(c, MEDAL_NAMES[next] + " IN " + clock(Math.max(0, MEDAL_AT[next] - rideSeconds)),
                cx, y + dp(18f), 8.5f, MEDAL_COLORS[next], Paint.Align.CENTER);
    }

    private void drawMedal(Canvas c, float x, float y, float r, int color) {
        paint.setColor(0xFF2E6FD8);
        c.drawRect(x - r * 0.5f, y - r * 2.1f, x + r * 0.5f, y - r * 0.6f, paint);   // ribbon
        paint.setColor(mix(color, 0xFF000000, 0.3f));
        c.drawCircle(x, y, r, paint);
        paint.setColor(color);
        c.drawCircle(x - r * 0.08f, y - r * 0.08f, r * 0.8f, paint);
        paint.setColor(0x66FFFFFF);
        c.drawCircle(x - r * 0.3f, y - r * 0.3f, r * 0.32f, paint);
    }

    private void drawMedalTally(Canvas c, float x, float y) {
        float gap = dp(34f);
        for (int i = 0; i < 3; i++) {
            float mx = x + (i - 1) * gap;
            drawMedal(c, mx - dp(8f), y - dp(17f), dp(6f), medalCount[i] > 0 ? MEDAL_COLORS[i] : 0x55808890);
            bold(c, String.valueOf(medalCount[i]), mx + dp(5f), y - dp(12f), 13f,
                    medalCount[i] > 0 ? TEXT : FAINT, Paint.Align.CENTER);
        }
        label(c, "MEDALS", x, y + dp(2f), 8.5f, FAINT, Paint.Align.CENTER);
    }

    /**
     * Spot picker, top left. Only live between rides, so a switch can never end one. The third
     * line is the unlock ladder: how many more tricks open the next, bigger spot.
     */
    private void drawSpotChip(Canvas c) {
        boolean live = phase != Phase.RIDING;
        spotLeft = dp(10f);
        spotTop = dp(10f);
        spotRight = spotLeft + dp(210f);
        spotBottom = spotTop + dp(52f);
        panel(c, spotLeft, spotTop, spotRight, spotBottom, dp(10f), live ? 0xC8 : 0x80);
        if (live) {
            paint.setColor(0x6635D0BA);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.5f));
            c.drawRoundRect(spotLeft, spotTop, spotRight, spotBottom, dp(10f), dp(10f), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        bold(c, SPOT_NAMES[spot] + (live ? "  >" : ""), spotLeft + dp(10f), spotTop + dp(17f), 12f,
                live ? TEXT : DIM, Paint.Align.LEFT);
        label(c, live ? "tap to change spot  ·  " + SPOT_BLURB[spot] : SPOT_BLURB[spot],
                spotLeft + dp(10f), spotTop + dp(31f), 8f, live ? ACCENT : FAINT, Paint.Align.LEFT);
        int next = nextLocked();
        float barTop = spotTop + dp(38f);
        if (next < 0) {
            label(c, "EVERY SPOT UNLOCKED  ·  " + lifetimeTricks + " TRICKS LANDED",
                    spotLeft + dp(10f), barTop + dp(8f), 8f, 0xFF9FE3F0, Paint.Align.LEFT);
            return;
        }
        // Unlock ladder: a bar you can watch fill as tricks land.
        float barW = dp(190f);
        int from = 0;
        for (int i = next - 1; i >= 0; i--) {
            if (SPOT_UNLOCK[i] > from) {
                from = SPOT_UNLOCK[i];
            }
        }
        float frac = Math.max(0f, Math.min(1f, (lifetimeTricks - from)
                / (float) Math.max(1, SPOT_UNLOCK[next] - from)));
        paint.setColor(0x44000000);
        c.drawRoundRect(spotLeft + dp(10f), barTop, spotLeft + dp(10f) + barW, barTop + dp(4f),
                dp(2f), dp(2f), paint);
        paint.setColor(0xFF9FE3F0);
        c.drawRoundRect(spotLeft + dp(10f), barTop, spotLeft + dp(10f) + barW * frac,
                barTop + dp(4f), dp(2f), dp(2f), paint);
        gloss(c, spotLeft + dp(10f), barTop, spotLeft + dp(10f) + barW * frac, barTop + dp(4f));
        label(c, "LOCKED: " + SPOT_NAMES[next] + "  ·  " + lifetimeTricks + " / "
                        + SPOT_UNLOCK[next] + " TRICKS",
                spotLeft + dp(10f), barTop + dp(12f), 7.5f, 0xCC9FE3F0, Paint.Align.LEFT);
    }

    /** The heat board: best three waves each, you included, live as the heat runs. */
    private void drawBoard(Canvas c) {
        sortHeat();
        float x = dp(10f);
        float y = dp(80f);
        float boardW = dp(210f);
        panel(c, x, y - dp(14f), x + boardW, y + dp(16f) * board.length + dp(6f), dp(10f), 0xB0);
        label(c, "HEAT " + heatNumber + " - BEST 3 WAVES", x + dp(8f), y - dp(2f), 7.5f, FAINT,
                Paint.Align.LEFT);
        for (int i = 0; i < board.length; i++) {
            int who = board[i];
            float ry = y + dp(13f) + i * dp(16f);
            boolean you = who == 4;
            int color = you ? ACCENT : NPC_COLORS[who];
            // The leader's row glows a little so the board is never a still image.
            if (i == 0) {
                int a = (int) (20 + 22 * (1 + Math.sin(sessionSeconds * 3)));
                paint.setColor((a << 24) | (color & 0x00FFFFFF));
                c.drawRoundRect(x + dp(4f), ry - dp(11f), x + boardW - dp(4f), ry + dp(4f),
                        dp(4f), dp(4f), paint);
            }
            label(c, PLACES[i], x + dp(8f), ry, 8.5f, you ? ACCENT : DIM, Paint.Align.LEFT);
            if (you) {
                bold(c, "YOU", x + dp(34f), ry, 9f, color, Paint.Align.LEFT);
            } else {
                label(c, NPC_NAMES[who], x + dp(34f), ry, 9f, color, Paint.Align.LEFT);
            }
            // The three counting waves as little bars, so the board shows what is carrying you.
            float[] top = who == 4 ? heatMine : heatNpc[who];
            for (int k = 0; k < top.length; k++) {
                float bx0 = x + dp(84f) + k * dp(22f);
                paint.setColor(0x33FFFFFF);
                c.drawRoundRect(bx0, ry - dp(8f), bx0 + dp(18f), ry, dp(2f), dp(2f), paint);
                paint.setColor(color);
                float f = Math.max(0f, Math.min(1f, top[k] / 10f));
                c.drawRoundRect(bx0, ry - dp(8f), bx0 + dp(18f) * f, ry, dp(2f), dp(2f), paint);
                gloss(c, bx0, ry - dp(8f), bx0 + dp(18f) * f, ry);
            }
            label(c, score1(boardHeat(who)), x + boardW - dp(8f), ry, 9.5f, you ? ACCENT : TEXT,
                    Paint.Align.RIGHT);
        }
        label(c, "waves counted: you " + heatWaves[4] + " / " + HEAT_WAVES,
                x + dp(8f), y + dp(16f) * board.length + dp(18f), 7.5f, FAINT, Paint.Align.LEFT);
    }

    /** Insertion sort by heat total, best first - five entries, no allocation. */
    private void sortHeat() {
        for (int i = 0; i < board.length; i++) {
            board[i] = i;
        }
        for (int i = 1; i < board.length; i++) {
            int v = board[i];
            float key = boardHeat(v);
            int j = i - 1;
            while (j >= 0 && boardHeat(board[j]) < key) {
                board[j + 1] = board[j];
                j--;
            }
            board[j + 1] = v;
        }
    }

    private float boardHeat(int who) {
        return who == 4 ? total(heatMine) : total(heatNpc[who]);
    }

    /**
     * The stack: tricks and barrels multiplying together, with the drain ring that says how long
     * you have to add the next one. This is the ten-second stake while a ride is going well.
     */
    private void drawStack(Canvas c, float w) {
        // 3.25: moved 28dp left and spread out - the STACK caption and the TRICK pip sat on the
        // ring, and TRICK and BARREL ran together into one word.
        float cx = w - dp(140f);
        float cy = dp(40f);
        float r = dp(26f);
        boolean live = stack > 1;
        float left = live ? (float) Math.max(0, Math.min(1, (stackUntil - sessionSeconds)
                / STACK_WINDOW)) : 0f;
        panel(c, cx - dp(34f), cy - dp(30f), cx + dp(116f), cy + dp(30f), dp(10f), live ? 0xC8 : 0x80);
        ring.set(cx - r, cy - r, cx + r, cy + r);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(5f));
        paint.setColor(0x33FFFFFF);
        c.drawArc(ring, -90f, 360f, false, paint);
        if (live) {
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFFF5C518);
            c.drawArc(ring, -90f, 360f * left, false, paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }
        paint.setStyle(Paint.Style.FILL);
        if (live && sessionSeconds < comboUntil) {
            Fx.glow(c, cx, cy, dp(40f), 0x66F5C518);
        }
        // The figure itself pulses with the beat when the stack is hot, so it reads as alive.
        float pulse = live ? 1f + 0.12f * (float) Math.sin(sessionSeconds * 7) : 1f;
        bold(c, "x" + stack, cx, cy + dp(7f), 22f * pulse, live ? 0xFFF5C518 : FAINT,
                Paint.Align.CENTER);
        label(c, "STACK", cx + dp(72f), cy - dp(10f), 8.5f, live ? TEXT : FAINT, Paint.Align.CENTER);
        // Two pips: which halves of the combo you are holding.
        float pipT = cx + dp(52f);
        float pipB = cx + dp(92f);
        if (stackHasTrick) {
            Fx.glow(c, pipT, cy + dp(6f), dp(12f), 0x66F5C518);
        }
        if (stackHasBarrel) {
            Fx.glow(c, pipB, cy + dp(6f), dp(12f), 0x669FE3F0);
        }
        paint.setColor(stackHasTrick ? 0xFFF5C518 : 0x44FFFFFF);
        c.drawCircle(pipT, cy + dp(6f), dp(4.5f), paint);
        paint.setColor(stackHasBarrel ? 0xFF9FE3F0 : 0x44FFFFFF);
        c.drawCircle(pipB, cy + dp(6f), dp(4.5f), paint);
        label(c, "TRICK", pipT, cy + dp(22f), 7f, stackHasTrick ? 0xFFF5C518 : FAINT,
                Paint.Align.CENTER);
        label(c, "BARREL", pipB, cy + dp(22f), 7f, stackHasBarrel ? 0xFF9FE3F0 : FAINT,
                Paint.Align.CENTER);
    }

    /** Priority: the countdown that turns the wave over to you, and the reward for waiting. */
    private void drawPriority(Canvas c, float w, float h) {
        float cx = w * 0.34f;
        float cy = h * 0.52f;
        float r = dp(52f);
        double left = priorityAt - sessionSeconds;
        boolean yours = left <= 0;
        paint.setColor(0x55000000);
        c.drawCircle(cx, cy + dp(3f), r + dp(13f), paint);
        paint.setColor(0xCC0A111B);
        c.drawCircle(cx, cy, r + dp(12f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x802A3A50);
        c.drawCircle(cx, cy, r + dp(12f), paint);
        ring.set(cx - r, cy - r, cx + r, cy + r);
        paint.setStrokeWidth(dp(8f));
        paint.setColor(0x33FFFFFF);
        c.drawArc(ring, -90f, 360f, false, paint);
        int ringCol = yours ? ACCENT : WARN;
        paint.setColor(ringCol);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float sweep = yours ? 360f
                : 360f * (float) Math.max(0, Math.min(1, 1 - left / PRIORITY_WAIT));
        c.drawArc(ring, -90f, sweep, false, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        // 3.25: the captions sit in a pill under the ring. Inside it they were wider than the
        // ring's hole and ran across the stroke.
        float capTop = cy + r + dp(16f);
        panel(c, cx - dp(150f), capTop, cx + dp(150f), capTop + dp(44f), dp(12f), 0xC0);
        if (yours) {
            Fx.glow(c, cx, cy, dp(74f), 0x5535D0BA);
            bold(c, "GO", cx, cy + dp(10f), 30f, ACCENT, Paint.Align.CENTER);
            label(c, "PRIORITY IS YOURS", cx, capTop + dp(18f), 9f, ACCENT, Paint.Align.CENTER);
            label(c, "clean take-off  +1.0  ·  8 s of extra grip", cx, capTop + dp(35f), 8.5f,
                    0xCC35D0BA, Paint.Align.CENTER);
        } else {
            bold(c, String.valueOf((int) Math.ceil(left)), cx, cy + dp(12f), 34f, WARN,
                    Paint.Align.CENTER);
            label(c, "PADDLING BACK OUT", cx, capTop + dp(18f), 9f, WARN, Paint.Align.CENTER);
            label(c, npcRider >= 0 ? NPC_NAMES[npcRider] + " has this one"
                    : "the lineup has this one", cx, capTop + dp(35f), 8.5f, DIM, Paint.Align.CENTER);
        }
    }

    /**
     * You, paddling back out to the lineup while the priority clock runs. Each of the rower's
     * drives is one arm pulling through the water, the arms taking turns stroke to stroke, and the
     * board surges forward on the pull.
     */
    private void drawPaddler(Canvas c, float w, float horizon, float seaBottom) {
        float sp = strokePhase();
        float x = w * (0.10f + paddleOut * 0.10f) + sp * dp(16f) * rowAmt;
        float y = seaBottom + (1f - paddleOut) * dp(70f);
        float k = 1.9f;
        float s = dp(1f);
        float pull = rowAmt > 0.3f ? sp * 2f - 1f : (float) Math.sin(sessionSeconds * 1.6) * 0.35f;
        boolean first = (strokesSinceStart & 1) == 0;
        float a1 = first ? pull : -pull * 0.4f;
        float a2 = first ? -pull * 0.4f : pull;
        c.save();
        c.scale(k, k, x, y);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x44E8F4FF);
        c.drawOval(x - 32 * s, y + 2 * s, x + 32 * s, y + 10 * s, paint);
        // A V of wake behind the tail, longer on the pull.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0x50E8F4FF);
        float vee = 26 * s + sp * 14 * s * rowAmt;
        c.drawLine(x - 26 * s, y + 2 * s, x - 26 * s - vee, y - 3 * s, paint);
        c.drawLine(x - 26 * s, y + 4 * s, x - 26 * s - vee, y + 10 * s, paint);
        paint.setStyle(Paint.Style.FILL);
        drawSurfboard(c, x, y, 0f, 1.25f, 0xFFF5C518, true);
        // Prone on the board, arms windmilling over the rail - the paddle stroke.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            float extra = pass == 0 ? 2.4f * s : 0f;
            paint.setColor(pass == 0 ? 0xC0061420 : ACCENT);
            paint.setStrokeWidth(4.2f * s + extra);
            c.drawLine(x - 12 * s, y - 6 * s, x - 24 * s, y - 5 * s + a2 * 1.5f * s, paint);  // legs
            paint.setStrokeWidth(6.4f * s + extra);
            c.drawLine(x - 12 * s, y - 6 * s, x + 5 * s, y - 8 * s, paint);        // body
            paint.setStrokeWidth(3.2f * s + extra);
            c.drawLine(x + 5 * s, y - 9 * s, x + 15 * s - a1 * 4 * s, y - 9 * s + a1 * 9 * s, paint);
            c.drawLine(x + 4 * s, y - 7 * s, x + 13 * s - a2 * 4 * s, y - 7 * s + a2 * 9 * s, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
        drawHead(c, x + 10 * s, y - 13 * s, 4 * s);
        c.restore();
        if (Math.max(a1, a2) > 0.85f) {
            spray.spawn(x + 14 * s * k, y - 2 * s * k, dp(40f) + (float) Math.random() * dp(40f),
                    -dp(40f) - (float) Math.random() * dp(50f), 0.45f, dp(2.6f), 0x99EAF6FF, true);
        }
        label(c, "YOU", x, y - dp(30f) * k, 9f, ACCENT, Paint.Align.CENTER);
    }

    /** Hung in the lip: the prompt that says the ride is still savable, and for how long. */
    private void drawLipSave(Canvas c, float w, float h) {
        float left = (float) Math.max(0, (saveUntil - sessionSeconds) / SAVE_WINDOW);
        float barW = dp(200f);
        float bx = w * 0.5f - barW / 2f;
        float by = h * 0.30f;
        panel(c, bx - dp(12f), by - dp(30f), bx + barW + dp(12f), by + dp(32f), dp(10f), 0xD0);
        bold(c, "PULL HARD - SAVE IT!", w * 0.5f, by - dp(8f), 17f,
                (Math.sin(sessionSeconds * 14) > 0 ? 0xFFF0655D : 0xFFFFFFFF), Paint.Align.CENTER);
        paint.setColor(0x33FFFFFF);
        c.drawRoundRect(bx, by, bx + barW, by + dp(8f), dp(4f), dp(4f), paint);
        paint.setColor(BAD);
        c.drawRoundRect(bx, by, bx + barW * left, by + dp(8f), dp(4f), dp(4f), paint);
        gloss(c, bx, by, bx + barW * left, by + dp(8f));
        label(c, (SAVES_PER_RIDE - rideSaves) + " SAVE" + (SAVES_PER_RIDE - rideSaves == 1 ? "" : "S")
                + " LEFT THIS RIDE", w * 0.5f, by + dp(24f), 8.5f, DIM, Paint.Align.CENTER);
    }

    /**
     * Three judges' cards, flipped up one at a time, then the wave score stamped on.
     *
     * <p>3.27: the panel is sized to what it holds - a header row, the three card slots and the
     * score line - and every slot is drawn from the first frame (an outlined, waiting card), so it
     * never reads as an empty slab while the cards come in. The take-off note has its own line
     * under the header; it used to be printed on top of "THE JUDGES".
     */
    private void drawJudging(Canvas c, float w, float h) {
        double since = sessionSeconds - judgeAt;
        float cx = w * 0.5f;
        float cy = h * 0.44f;
        float cardW = dp(78f);
        float gap = dp(12f);
        float total = judge.length * cardW + (judge.length - 1) * gap;
        boolean note = burnedRide || priorityRide;
        float top = cy - dp(note ? 86f : 68f);
        panel(c, cx - total / 2f - dp(16f), top, cx + total / 2f + dp(16f),
                cy + dp(56f), dp(12f), 0xE8);
        label(c, "THE JUDGES", cx, top + dp(17f), 9f, DIM, Paint.Align.CENTER);
        if (burnedRide) {
            label(c, "INTERFERENCE - HALF SCORE", cx, top + dp(34f), 9f, BAD, Paint.Align.CENTER);
        } else if (priorityRide) {
            label(c, "CLEAN TAKE-OFF  +1.0", cx, top + dp(34f), 9f, ACCENT, Paint.Align.CENTER);
        }
        for (int i = 0; i < judge.length; i++) {
            double at = JUDGE_CARD * (i + 1);
            float x0 = cx - total / 2f + i * (cardW + gap);
            if (since < at) {
                // The slot the card will land in: an outline with the judge's number and a
                // pulsing dot - something waiting, not an empty box.
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x33000000);
                c.drawRoundRect(x0, cy - dp(40f), x0 + cardW, cy + dp(16f), dp(6f), dp(6f), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.5f));
                paint.setColor(0x669DB8CC);
                c.drawRoundRect(x0, cy - dp(40f), x0 + cardW, cy + dp(16f), dp(6f), dp(6f), paint);
                paint.setStyle(Paint.Style.FILL);
                for (int k = 0; k < 3; k++) {
                    float on = (float) Math.sin(sessionSeconds * 7 - k * 0.9 - i * 0.6);
                    paint.setColor(on > 0.2f ? 0xCC9DB8CC : 0x449DB8CC);
                    c.drawCircle(x0 + cardW / 2f + (k - 1) * dp(11f), cy - dp(14f), dp(3.2f), paint);
                }
                label(c, "JUDGE " + (i + 1), x0 + cardW / 2f, cy + dp(9f), 7.5f, FAINT,
                        Paint.Align.CENTER);
                continue;
            }
            float f = (float) Math.min(1.0, (since - at) / 0.28);
            float rise = (1f - f) * dp(26f);
            paint.setColor(0x66000000);                    // card shadow
            c.drawRoundRect(x0 + dp(2f), cy - dp(37f) + rise, x0 + cardW + dp(2f), cy + dp(19f) + rise,
                    dp(6f), dp(6f), paint);
            paint.setColor(0xFFD9CFBB);
            c.drawRoundRect(x0, cy - dp(40f) + rise, x0 + cardW, cy + dp(16f) + rise,
                    dp(6f), dp(6f), paint);
            paint.setColor(0xFFF2EAD8);
            c.drawRoundRect(x0, cy - dp(40f) + rise, x0 + cardW, cy + dp(13f) + rise,
                    dp(6f), dp(6f), paint);
            paint.setColor(0xB0FFFFFF);
            c.drawRect(x0 + dp(6f), cy - dp(39f) + rise, x0 + cardW - dp(6f), cy - dp(38f) + rise, paint);
            bold(c, score1(judge[i]), x0 + cardW / 2f, cy + rise, 26f * (0.7f + 0.3f * f),
                    0xFF11212E, Paint.Align.CENTER);
            label(c, "JUDGE " + (i + 1), x0 + cardW / 2f, cy + dp(11f) + rise, 7.5f,
                    0xFF5D6B80, Paint.Align.CENTER);
        }
        if (since >= JUDGE_CARD * judge.length + 0.3) {
            float f = (float) Math.min(1.0, (since - (JUDGE_CARD * judge.length + 0.3)) / 0.3);
            int col = waveScore >= 7f ? 0xFFF5C518 : waveScore >= 4f ? ACCENT : WARN;
            // Fixed radius: a glow whose radius moves every frame defeats the shader cache.
            Fx.glow(c, cx, cy + dp(38f), dp(60f), (col & 0x00FFFFFF) | (Math.round(0x44 * f) << 24));
            bold(c, "WAVE SCORE  " + score1(waveScore), cx, cy + dp(44f), 15f + 6f * f, col,
                    Paint.Align.CENTER);
        } else {
            // Held line for the score, so the bottom of the panel is never bare either.
            bold(c, "WAVE SCORE  --", cx, cy + dp(44f), 15f, FAINT, Paint.Align.CENTER);
        }
    }

    /** The heat result: five totals, your row called out, the placing stamped over the top. */
    private void drawHeatResult(Canvas c, float w, float h) {
        float f = (float) Math.min(1.0, (sessionSeconds - heatShowFrom) / 0.5);
        float panelW = Math.min(w * 0.6f, dp(420f));
        float cx = w * 0.5f;
        float top = h * 0.24f;
        panel(c, cx - panelW / 2f, top, cx + panelW / 2f, top + dp(196f), dp(14f), 0xF0);
        int col = heatPlace == 0 ? 0xFFF5C518 : heatPlace <= 2 ? ACCENT : WARN;
        bold(c, heatPlace == 0 ? "HEAT WON" : "HEAT RESULT  ·  " + PLACES[Math.max(0, heatPlace)],
                cx, top + dp(30f), 24f * (0.8f + 0.2f * f), col, Paint.Align.CENTER);
        label(c, "best three waves", cx, top + dp(46f), 9f, FAINT, Paint.Align.CENTER);
        // Rows slide in one after another, ordered by total.
        sortLastHeat();
        for (int i = 0; i < heatOrder.length; i++) {
            int who = heatOrder[i];
            float in = (float) Math.max(0, Math.min(1, (sessionSeconds - heatShowFrom - i * 0.12) / 0.25));
            if (in <= 0f) {
                continue;
            }
            float ry = top + dp(70f) + i * dp(24f);
            float rx = cx - panelW / 2f + dp(18f) + (1f - in) * dp(40f);
            boolean you = who == 4;
            int rc = you ? ACCENT : NPC_COLORS[who];
            if (you) {
                paint.setColor(0x3335D0BA);
                c.drawRoundRect(cx - panelW / 2f + dp(10f), ry - dp(15f),
                        cx + panelW / 2f - dp(10f), ry + dp(5f), dp(5f), dp(5f), paint);
            }
            label(c, PLACES[i], rx, ry, 10f, you ? ACCENT : DIM, Paint.Align.LEFT);
            bold(c, you ? "YOU" : NPC_NAMES[who], rx + dp(44f), ry, 11f, rc, Paint.Align.LEFT);
            bold(c, score1(lastHeat[who]), cx + panelW / 2f - dp(18f), ry, 12f,
                    you ? ACCENT : TEXT, Paint.Align.RIGHT);
        }
        label(c, heatPlace == 0
                        ? "heats won this session: " + heatsWon + "  ·  paddle back out for heat "
                                + heatNumber
                        : "best three counted  ·  paddle back out for heat " + heatNumber,
                cx, top + dp(184f), 9f, DIM, Paint.Align.CENTER);
    }

    private void sortLastHeat() {
        for (int i = 0; i < heatOrder.length; i++) {
            heatOrder[i] = i;
        }
        for (int i = 1; i < heatOrder.length; i++) {
            int v = heatOrder[i];
            float key = lastHeat[v];
            int j = i - 1;
            while (j >= 0 && lastHeat[heatOrder[j]] < key) {
                heatOrder[j + 1] = heatOrder[j];
                j--;
            }
            heatOrder[j + 1] = v;
        }
    }

    /**
     * Swell on the open ocean: SHORT DASHES, not lines. A first attempt drew six full-width
     * strokes with only a few dp of amplitude and squared their spacing, which bunched them into
     * one band of straight horizontal streaks across the sea - scan-lines, not water. This uses
     * the shape that works in RiverScenery.drawWaterLife: scattered dashes, spread linearly.
     */
    private void drawOpenOcean(Canvas c, float w, float horizon, float seaBottom, float dt) {
        // 0.06 was too slow to read as movement: measured 0.05 in this band against 0.11 for
        // the empty water it replaced - texture, not travel. Swell should visibly march in.
        swellPhase += dt * 0.55f;
        if (swellPhase > 1f) {
            swellPhase -= 1f;
        }
        float top = horizon + dp(10f);
        // The crest sits at h*0.30 and the horizon at h*0.26, so that gap is only ~24 px and
        // clamped to the dp(40) floor: the swell compressed into a 60 px strip under the
        // horizon while the open ocean below it stayed as empty as before. The sea runs from
        // the horizon down to where the face meets it, so anchor the span there instead.
        float span = Math.max(dp(40f), seaBottom - top);
        float right = w * 0.60f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int row = 0; row < 7; row++) {
            float f = (row + 0.5f) / 7f;                  // linear: spread, not bunched at the top
            float y = top + span * f;
            float depth = 0.25f + f * 0.75f;
            paint.setStrokeWidth(dp(0.9f) + depth * dp(1.1f));
            paint.setColor((Math.round(34 + 66 * depth) << 24) | 0x00BFE3FF);
            float step = dp(96f) + depth * dp(54f);
            float off = (swellPhase * step * (1f + row * 0.35f)) % step;
            for (float x = -off; x < right; x += step) {
                float len = dp(14f) + depth * dp(22f);
                float bob = (float) Math.sin(x / dp(70f) + swellPhase * 6.3 + row) * dp(1.8f);
                c.drawLine(x, y + bob, x + len, y + bob, paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 5; i++) {                      // a few distant whitecaps
            float f = ((i * 0.19f) + swellPhase * (0.8f + (i % 3) * 0.15f)) % 1f;
            float y = top + span * (0.2f + 0.7f * f);
            float x = (float) (right * (0.08f + 0.8f * Math.abs(Math.sin(i * 12.9898))));
            paint.setColor((Math.round(30 + 70 * f) << 24) | 0x00E8F4FF);
            c.drawRoundRect(x, y - dp(1.2f), x + dp(7f) + f * dp(9f), y + dp(1.2f), dp(1.2f), dp(1.2f), paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);   // do not leak the round cap into later lines
        // A dolphin arcs out of the swell every few seconds - something living, not just texture.
        dolphinT += dt;
        if (dolphinT > 9f) {
            dolphinT = -2f - (float) Math.random() * 3f;
        }
        if (dolphinT > 0f && dolphinT < 1.6f) {
            float p = dolphinT / 1.6f;
            float arc = (float) Math.sin(p * Math.PI);
            float dx = w * 0.16f + p * w * 0.12f;
            float dy = top + span * 0.78f - arc * dp(30f);
            drawDolphin(c, dx, dy, (p - 0.5f) * 44f, 30f / 52f, 0xFF1B3E5E);
            paint.setColor(0x55E8F4FF);
            c.drawOval(dx - dp(18f), dy + dp(5f), dx + dp(18f), dy + dp(10f), paint);
        }
    }

    /**
     * The sky's moving parts: sunset cloud banks lit from beneath, and the gulls. The gradient,
     * the warm band at the horizon, the low sun with its two-layer halo and the land on the
     * horizon are baked (bakeScene) and drawn by drawBackdrop just before this.
     */
    private void drawSky(Canvas c, float w, float horizon, float dt) {
        // Cloud banks drift slowly; each is a flat base and three puffs, a warm underside showing
        // below a cooler body.
        cloudDrift += dt * dp(5f);
        for (int i = 0; i < CLOUD_X.length; i++) {
            float cw = dp(CLOUD_W[i]);
            float span = w + cw * 2f;
            float cx = ((CLOUD_X[i] * span + cloudDrift * (0.6f + i * 0.18f)) % span) - cw;
            float cy = horizon * CLOUD_Y[i];
            for (int pass = 0; pass < 2; pass++) {
                float dy = pass == 0 ? dp(3f) : 0f;
                paint.setColor(pass == 0 ? alpha(cloudRim, 0xA0) : alpha(cloudBody, 0xB4));
                c.drawOval(cx - cw * 0.5f, cy - cw * 0.05f + dy, cx + cw * 0.5f, cy + cw * 0.05f + dy, paint);
                c.drawCircle(cx - cw * 0.22f, cy - cw * 0.04f + dy, cw * 0.11f, paint);
                c.drawCircle(cx + cw * 0.02f, cy - cw * 0.07f + dy, cw * 0.15f, paint);
                c.drawCircle(cx + cw * 0.25f, cy - cw * 0.03f + dy, cw * 0.10f, paint);
            }
        }
        // Seagulls gliding over, wings flexing. Each wing is the same curve as before, drawn as
        // three round-capped segments (within 0.3 px of it): a stroked curve is a CPU mask on the
        // tablet, a straight segment is not, and the wing is opaque so the caps join it cleanly.
        paint.setColor(0xFF2A2F3A);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(2.4f));
        int n = 0;
        for (int i = 0; i < gullX.length; i++) {
            gullX[i] += dt * (0.018f + i * 0.006f);
            if (gullX[i] > 1.08f) {
                gullX[i] = -0.08f;
            }
            float gx = gullX[i] * w;
            float gy = horizon * (0.35f + i * 0.17f) + (float) Math.sin(sessionSeconds + i) * dp(8f);
            float flex = (float) Math.sin(sessionSeconds * 5 + i) * dp(4f);
            n = quadLines(linePts, n, gx - dp(13f), gy - flex, gx - dp(6f), gy - dp(5f) - flex * 0.5f,
                    gx, gy, 3);
            n = quadLines(linePts, n, gx, gy, gx + dp(6f), gy - dp(5f) - flex * 0.5f,
                    gx + dp(13f), gy - flex, 3);
        }
        c.drawLines(linePts, 0, n, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Appends one segment (drawLines format); returns the new count. */
    private static int addSeg(float[] pts, int n, float x0, float y0, float x1, float y1) {
        pts[n++] = x0;
        pts[n++] = y0;
        pts[n++] = x1;
        pts[n++] = y1;
        return n;
    }

    /** Appends a quadratic as {@code segs} straight segments (drawLines format); returns the count. */
    private static int quadLines(float[] pts, int n, float x0, float y0, float cx, float cy,
                                 float x1, float y1, int segs) {
        float px = x0;
        float py = y0;
        for (int j = 1; j <= segs; j++) {
            float t = j / (float) segs;
            float u = 1f - t;
            float qx = u * u * x0 + 2f * u * t * cx + t * t * x1;
            float qy = u * u * y0 + 2f * u * t * cy + t * t * y1;
            pts[n++] = px;
            pts[n++] = py;
            pts[n++] = qx;
            pts[n++] = qy;
            px = qx;
            py = qy;
        }
        return n;
    }

    /** A dolphin silhouette with a pale belly; {@code size} 1 is 52dp long. */
    private void drawDolphin(Canvas c, float x, float y, float degrees, float size, int color) {
        float s = dp(1f) * size;
        c.save();
        c.translate(x, y);
        c.rotate(degrees);
        c.scale(s, s);
        paint.setColor(color);
        c.drawPath(dolphinPath, paint);
        c.drawPath(finPath, paint);
        paint.setColor(alpha(mix(color, 0xFFFFFFFF, 0.45f), 0xB0));
        c.drawOval(-12f, 1.5f, 18f, 5f, paint);
        paint.setColor(0x55FFFFFF);                     // wet highlight along the back
        c.drawOval(-8f, -7.5f, 14f, -5f, paint);
        c.restore();
    }

    /** Head with a contact outline and a dark hair cap; the light is from the upper left. */
    private void drawHead(Canvas c, float x, float y, float r) {
        paint.setColor(0xD0061420);
        c.drawCircle(x, y, r + dp(1.3f), paint);
        paint.setColor(0xFFF1C27D);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xFF3A2416);
        ring.set(x - r, y - r, x + r, y + r);
        c.drawArc(ring, 160f, 220f, false, paint);
    }

    /** A surfboard along +x, rotated, with a darker rail, a stringer and a soft contact shadow. */
    private void drawSurfboard(Canvas c, float x, float y, float degrees, float size, int deck, boolean shadow) {
        float s = dp(1f) * size;
        c.save();
        c.translate(x, y);
        c.rotate(degrees);
        c.scale(s, s);
        if (shadow) {
            paint.setColor(0x40031018);
            c.drawOval(-24f, 2f, 24f, 8f, paint);
        }
        paint.setColor(mix(deck, 0xFF000000, 0.35f));
        c.save();
        c.translate(0f, 1.3f);
        c.drawPath(boardPath, paint);
        c.restore();
        paint.setColor(deck);
        c.drawPath(boardPath, paint);
        paint.setColor(0x90FFFFFF);
        c.drawRect(-17f, -0.45f, 19f, 0.45f, paint);
        c.restore();
    }

    /** Height of the wave face at a given x. Exponent shapes the concave face. */
    private float faceY(float x, float lipX, float crestY, float troughY, float faceRun) {
        float f = Math.max(0f, Math.min(1f, (lipX - x) / faceRun));
        return crestY + (troughY - crestY) * (float) Math.pow(f, 0.72);
    }

    /* ---------- 3.27: animation state, camera and the moving wave ---------- */

    /**
     * Where the board is and how the rider is standing this frame, plus the one-shot events
     * (launch, landing, top turn). Everything here is display: position, timing and scoring are
     * settled before render() reaches the scene.
     */
    private void animateRider(float dt, float speed, float lipX, float crestY, float troughY,
                              float faceRun) {
        float sp = strokePhase();
        rowAmt += ((speed > 1.0f ? 1f : 0f) - rowAmt) * Math.min(1f, dt * 1.5f);
        float ddt = Math.min(dt, 0.05f);
        // Mirror the rower: compressed at the catch, tall at the finish, sinking back down through
        // the recovery. Idle, the rider breathes in a mid stance. A spring gives the overshoot.
        float idle = 0.5f + 0.05f * (float) Math.sin(sessionSeconds * 1.8);
        float crouchT = idle + ((0.85f - 0.7f * sp) - idle) * rowAmt;
        if (phase == Phase.RIDING && saveUntil > 0) {
            crouchT = 0.95f;
        }
        crouchV += ((crouchT - crouch) * 170f - crouchV * 15f) * ddt;
        crouch = Math.max(-0.15f, Math.min(1.15f, crouch + crouchV * ddt));
        // The arms rise as the legs drive and lag behind them: follow-through, not a copy.
        float armT = 0.15f + sp * 0.85f * rowAmt;
        armV += ((armT - arm) * 70f - armV * 8f) * ddt;
        arm = Math.max(-0.3f, Math.min(1.4f, arm + armV * ddt));
        // The pump: each drive shoves the board down the line and the recovery lets it drift back.
        // Display only - it never feeds position, the pocket or the trick zone.
        float pumpT = phase == Phase.RIDING && saveUntil <= 0 ? -dp(38f) * sp * rowAmt : 0f;
        pumpV += ((pumpT - pump) * 70f - pumpV * 13f) * ddt;
        pump += pumpV * ddt;
        boolean turn = lastSp < 0.72f && sp >= 0.72f;
        lastSp = sp;
        fanAmt = Math.max(0f, fanAmt - dt * 2.4f);
        squash = Math.max(0f, squash - dt * 5f);
        // The face streams toward the curl at the rower's own speed.
        float flow = dp(40f) + speed * dp(80f);
        bandPhase = (bandPhase + dt * (0.30f + speed * 0.08f)) % 7f;
        faceScroll = (faceScroll + dt * flow) % (faceRun * 40f);

        float t = (position + 1f) / 2f;                 // 0 = in the curl, 1 = far shoulder
        heroX = Math.min(lipX - dp(20f), lipX - dp(26f) - t * faceRun * 0.82f + pump);
        float fy = faceY(heroX, lipX, crestY, troughY, faceRun);
        heroY = fy + dp(3f);
        float ahead = faceY(heroX - dp(8f), lipX, crestY, troughY, faceRun);
        float slope = (float) Math.toDegrees(Math.atan2(ahead - fy, dp(8f)));
        slope = Math.max(4f, Math.min(36f, slope));
        float lean = hasSteering() ? steering() : 0f;
        // Compressing puts the weight over the nose; extending lifts it.
        heroAngle = slope + (crouch - 0.5f) * 6f + lean * 8f;
        if (phase == Phase.RIDING && saveUntil > 0) {
            heroAngle = -24f + (float) Math.sin(sessionSeconds * 9) * 6f;   // dragged up the face
        }

        if (phase != lastPhase) {
            if (phase == Phase.WIPEOUT) {
                wipeAt = sessionSeconds;
                wipeX = heroX;
                wipeY = heroY;
                wipeSplash = false;
            } else if (phase == Phase.KICKOUT) {
                kickAt = sessionSeconds;
                kickX = heroX;
                kickAngle = heroAngle;
            } else if (phase == Phase.RIDING) {
                trailCount = 0;
            }
            lastPhase = phase;
        }
        float s = dp(HERO_U);
        double rad = Math.toRadians(heroAngle);
        tailX = heroX + 52f * s * (float) Math.cos(rad);
        tailY = heroY - 52f * s * (float) Math.sin(rad);
        // Tricks: a burst off the lip at launch, a squash and a splash at the landing.
        if (tricking() && !trickShown) {
            trickShown = true;
            spray.burst(tailX, tailY, 30, dp(300f), 0.8f, dp(4.5f), 0xEEEAF6FF, true);
            fanAmt = 1f;
        } else if (!trickPending && trickShown) {
            trickShown = false;
            if (phase == Phase.RIDING) {
                squash = 1f;
                spray.burst(heroX, heroY, 34, dp(280f), 0.8f, dp(4.5f), 0xEEEAF6FF, true);
            }
        }
        // The foam trail rides up the face with the water; new points are laid at the tail.
        for (int i = 0; i < TRAIL; i++) {
            trailX[i] += flow * dt;
        }
        boolean onFace = phase == Phase.RIDING && !tricking();
        trailAccum += dt;
        if (trailAccum >= 0.035f) {
            trailAccum = 0f;
            if (onFace) {
                trailHead = (trailHead + 1) % TRAIL;
                trailX[trailHead] = tailX;
                trailDy[trailHead] = dp(6f) + crouch * dp(16f);
                trailCount = Math.min(TRAIL, trailCount + 1);
            } else {
                trailCount = Math.max(0, trailCount - 1);
            }
        }
        // Spray off the rail, heavier with speed, and a rooster tail at every top turn - the
        // finish of each drive.
        if (onFace && saveUntil <= 0) {
            sprayAccum += dt * (10f + speed * 10f);
            while (sprayAccum >= 1f) {
                sprayAccum -= 1f;
                spray.spawn(tailX, tailY, dp(50f) + (float) Math.random() * dp(150f),
                        -(dp(60f) + (float) Math.random() * dp(140f)) * (0.6f + speed * 0.15f),
                        0.55f, dp(2.6f) + (float) Math.random() * dp(2.4f), 0xDDEAF6FF, true);
            }
            if (turn && rowAmt > 0.5f) {
                fanAmt = 1f;
                for (int k = 0; k < 22; k++) {
                    spray.spawn(tailX, tailY, dp(60f) + (float) Math.random() * dp(260f),
                            -dp(120f) - (float) Math.random() * dp(260f), 0.75f,
                            dp(3f) + (float) Math.random() * dp(3.5f), 0xEEF4FBFF, true);
                }
            }
        }
    }

    /**
     * The camera: frames the rider in the pocket with room ahead and above, pushes in when the
     * barrel opens, pulls back for air. Purely a draw transform over the old screen layout - every
     * gameplay value is computed before it and in the old frame.
     */
    private void updateCamera(float w, float h, float dt, float open, float lipTop) {
        float zT = 1f;
        float tx = w * 0.5f;
        float ty = h * 0.5f;
        float ax = 0.5f;
        float ay = 0.5f;
        double sinceEnd = sessionSeconds - endedAt;
        if (phase == Phase.RIDING) {
            zT = 1.12f + 0.18f * open + (saveUntil > 0 ? 0.06f : 0f) - (tricking() ? 0.07f : 0f);
            tx = heroX;
            ty = heroY;
            ax = 0.56f;                 // a little right of centre: the open water is ahead (left)
            // Feet low, so the lip and the air have the room above; lower still in a barrel, so
            // the push-in has headroom for the tube under the zoom cap below.
            ay = 0.74f + 0.04f * open;
            // Never push the top of the lip up under the top-centre HUD (keep it below 0.2 h).
            if (heroY - lipTop > 1f) {
                zT = Math.min(zT, (ay - 0.2f) * h / (heroY - lipTop));
            }
            zT = Math.max(1f, zT);
        } else if (phase == Phase.WIPEOUT && sinceEnd < 2.6) {
            zT = 1.16f;
            tx = wipeX - dp(110f);
            ty = wipeY + dp(40f);
            ay = 0.62f;
        } else if (phase == Phase.KICKOUT && sinceEnd < 2.6) {
            zT = 1.08f;
            tx = kickX - dp(60f);
            ty = heroY;
            ay = 0.7f;
        }
        float fx = tx - (ax - 0.5f) * w / zT;
        float fy = ty - (ay - 0.5f) * h / zT;
        if (!camReady) {
            camX = fx;
            camY = fy;
            camZ = zT;
            camReady = true;
        }
        float k = 1f - (float) Math.exp(-dt * 2.6f);
        camZ += (zT - camZ) * (1f - (float) Math.exp(-dt * 1.8f));
        camX += (fx - camX) * k;
        camY += (fy - camY) * k;
        // Stay inside the world: no bare edges, and at most a strip of extra sky above it.
        float hw = w / (2f * camZ);
        float hh = h / (2f * camZ);
        camX = Math.max(hw, Math.min(w - hw, camX));
        camY = Math.max(hh - h * 0.14f, Math.min(h - hh, camY));
    }

    /** Sky, open ocean, the incoming set and the lineup: everything behind the wave. */
    private void drawBackdrop(Canvas c, float w, float h, float horizon, float seaBottom, float dt,
                              double toSet, float lipX, float crestY, float troughY, float faceRun) {
        float sunX = w * 0.22f;
        // Sky, horizon glow, open ocean and haze (darker toward the viewer, hazed into the sky at
        // the horizon), from the baked column. Left of the face it runs full height; over the face
        // each column stops just below the face's edge, which drawFace's columns start just above.
        int ch = columnBmp.getHeight();
        for (int i = 0; i <= FACE_COLS + 1; i++) {
            float bottom = i == 0 ? h + backM
                    : faceY(cutX[i], lipX, crestY, troughY, faceRun) + dp(3f);
            int rows = Math.max(1, Math.min(ch, (int) Math.ceil((bottom - colTop) * colS)));
            srcR.set(0, 0, columnBmp.getWidth(), rows);
            dstR.set(i == 0 ? -backM : cutX[i], colTop, cutX[i + 1], colTop + rows / colS);
            c.drawBitmap(columnBmp, srcR, dstR, bmpPaint);
        }
        // The sun, its halo and the land (baked), then the clouds and gulls, which move.
        c.drawBitmap(skyBmp, null, skyDst, bmpPaint);
        drawSky(c, w, horizon, dt);
        // The sun's road on the water: narrow at the horizon, widening and fading toward the viewer.
        c.drawBitmap(roadBmp, null, roadDst, bmpPaint);
        // Sailboats on the horizon, and the sun glinting on the water.
        for (int i = 0; i < 2; i++) {
            float sx = (float) ((w * (0.35f + i * 0.3f) + sessionSeconds * dp(4f) * (i + 1)) % w);
            paint.setColor(0xFFF2EAD8);
            path.rewind();
            path.moveTo(sx, horizon - dp(19f));
            path.lineTo(sx + dp(10f), horizon - dp(3f));
            path.lineTo(sx, horizon - dp(3f));
            path.close();
            c.drawPath(path, paint);
            paint.setColor(0xFFC9BBA0);                    // jib, on the shadow side
            path.rewind();
            path.moveTo(sx - dp(1f), horizon - dp(16f));
            path.lineTo(sx - dp(1f), horizon - dp(3f));
            path.lineTo(sx - dp(8f), horizon - dp(3f));
            path.close();
            c.drawPath(path, paint);
            paint.setColor(0xFF2E3440);
            path.rewind();
            path.moveTo(sx - dp(10f), horizon - dp(2.5f));
            path.lineTo(sx + dp(13f), horizon - dp(2.5f));
            path.lineTo(sx + dp(9f), horizon + dp(1.5f));
            path.lineTo(sx - dp(7f), horizon + dp(1.5f));
            path.close();
            c.drawPath(path, paint);
        }
        paint.setColor(0xFFFFF1C8);
        for (int i = 0; i < 26; i++) {
            float gx = sunX + (float) Math.sin(i * 12.9898) * w * 0.18f * (0.35f + (i % 7) / 9f);
            float gy = horizon + dp(8f) + (i % 7) * dp(9f);
            if (Math.sin(sessionSeconds * 3 + i * 1.7) > 0.4) {
                float half = dp(3f) + (i % 7) * dp(0.9f);    // glints widen toward the viewer
                c.drawRect(gx - half, gy, gx + half, gy + dp(1.6f), paint);
            }
        }

        drawOpenOcean(c, w, horizon, seaBottom, dt);
        drawIncomingSet(c, w, horizon, seaBottom, toSet);
        drawLineup(c, w, horizon, seaBottom);
    }

    /** The face: lit glass, contour bands climbing it, streaks streaming toward the curl. */
    private void drawFace(Canvas c, float w, float h, float lipX, float crestY, float troughY,
                          float faceRun, float speed) {
        // The face itself - fill, backlit glass band, glows and crest highlight - is baked at the
        // resting crest (bakeScene) and drawn in columns that start just above its edge. A big set
        // lifts the crest: the face is crest + (trough - crest) x g(x), so a vertical scale about
        // the trough maps the resting face exactly onto the lifted one.
        float stretch = (troughY - crestY) / (troughY - faceBaseCrest);
        int bh = faceBmp.getHeight();
        c.save();
        c.translate(0f, troughY);
        c.scale(1f, stretch);
        c.translate(0f, -troughY);
        for (int i = 0; i <= FACE_COLS + 1; i++) {
            float top = faceY(cutX[i + 1], lipX, faceBaseCrest, troughY, faceRun) - dp(3f);
            int row = Math.max(0, Math.min(bh - 1, (int) Math.floor((top - faceT) * faceS)));
            srcR.set(cutPx[i], row, cutPx[i + 1], bh);
            dstR.set(cutX[i], faceT + row / faceS, cutX[i + 1], faceT + bh / faceS);
            c.drawBitmap(faceBmp, srcR, dstR, bmpPaint);
        }
        c.restore();
        // What moves on the face. None of it needs the face's curved outline as a clip (checked
        // numerically for every spot and set lift): the bands sit at least 3 px below the crest
        // line, the streaks, lace and foam 10 px or more; the tip of a glint at the very lip can
        // reach past it, but only inside the hollow, which is drawn over it at 95%; and the carve
        // is fitted under it (drawTrail). The face's straight left edge is the only edge they
        // cross, and a rectangle clip is free.
        c.save();
        c.clipRect(lipX - faceRun, crestY, w + backM, h + backM);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);   // as before: later strokes inherit it
        // The crest line this frame, densest at the lip where it bends hardest (within 0.3 px of
        // the curve; the old 10 dp polyline cut the corner at the lip by 2 px).
        for (int i = 0; i <= CREST_N; i++) {
            float px = lipX - faceRun * (float) Math.pow(i / (double) CREST_N, 2.78);
            crX[i] = px;
            crY[i] = faceY(px, lipX, crestY, troughY, faceRun);
        }
        // Contour bands climbing toward the lip: the wave drawing water up into itself. The old
        // bands crept at 0.16 Hz and 54 alpha - on film they did not move. Each band is the crest
        // line shifted down and back, as straight segments (butt ends meet without overlapping,
        // so a translucent band shows no beads at the joins).
        paint.setStrokeCap(Paint.Cap.BUTT);
        float flowSpan = (troughY - crestY) * 0.75f;
        for (int k = 0; k < 7; k++) {
            float f = ((((k - bandPhase) % 7f) + 7f) % 7f) / 7f;     // 0 at the crest .. 1 deep
            float off = dp(16f) + f * flowSpan;
            float a = 100f * (1f - f) * Math.min(1f, f * 6f);
            int color = alpha(glassLight, a);
            if ((color >>> 24) == 0) {
                continue;
            }
            paint.setStrokeWidth(dp(2f) + (1f - f) * dp(2.5f));
            paint.setColor(color);
            float bx = -off * 0.3f;
            int n = 0;
            // Starts off the right edge, as the crest line did.
            linePts[n++] = w + dp(60f) + bx;
            linePts[n++] = crestY + off;
            linePts[n++] = lipX + bx;
            linePts[n++] = crestY + off;
            for (int i = 0; i < CREST_N; i++) {
                linePts[n++] = crX[i] + bx;
                linePts[n++] = crY[i] + off;
                linePts[n++] = crX[i + 1] + bx;
                linePts[n++] = crY[i + 1] + off;
            }
            c.drawLines(linePts, 0, n, paint);
        }
        // Streaks streaming along the face toward the curl, at the rower's speed.
        paint.setStrokeCap(Paint.Cap.ROUND);
        float scrollU = faceScroll / faceRun;
        for (int i = 0; i < 44; i++) {
            float u = (i * 0.0617f + scrollU) % 1f;
            float px0 = lipX - faceRun * (1f - u);
            float down = dp(14f) + (i % 6) * dp(26f) + (i % 4) * dp(7f);
            float py0 = faceY(px0, lipX, crestY, troughY, faceRun) + down;
            float len = dp(18f) + (i % 3) * dp(12f) + speed * dp(5f);
            float edge = Math.min(1f, Math.min(u, 1f - u) * 8f);
            paint.setStrokeWidth(dp(1.8f) + (i % 3) * dp(0.7f));
            int a = (int) ((34 + 26 * (1 + Math.sin(i * 1.7 + sessionSeconds * 3))) * edge);
            paint.setColor((a << 24) | 0xFFFFFF);
            float py1 = faceY(px0 - len, lipX, crestY, troughY, faceRun) + down + dp(2f);
            c.drawLine(px0, py0, px0 - len, py1, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        // Sun glints riding the same flow.
        for (int i = 0; i < 18; i++) {
            float u = (i * 0.09f + scrollU * 1.1f) % 1f;
            float gx0 = lipX - faceRun * (1f - u);
            float gy0 = faceY(gx0, lipX, crestY, troughY, faceRun) + dp(16f) + (i % 5) * dp(14f);
            float tw = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6 + i * 1.3);
            paint.setColor(((int) (90 * tw) << 24) | 0xFFF1C8);
            c.drawOval(gx0 - dp(16f), gy0 - dp(2.2f), gx0 + dp(16f), gy0 + dp(2.2f), paint);
        }
        // Foam lace on the shoulder, where the face runs out, travelling with the flow.
        paint.setStyle(Paint.Style.STROKE);
        // A whole number of turns per wrap of scrollU, so the lace never jumps.
        float laceShift = (float) ((scrollU % 1f) * Math.PI * 6);
        // The same curve over the same stretch as the old 14 dp polyline, as up to 48 straight
        // segments with butt ends (it bends a few degrees per joint, so they meet cleanly and the
        // translucent lace shows no beads).
        float laceX0 = lipX - faceRun * 0.4f;
        float laceStep0 = dp(14f);
        float laceX1 = laceX0 - (float) Math.floor((laceX0 - (lipX - faceRun)) / laceStep0) * laceStep0;
        int laceSegs = Math.max(1, Math.min(linePts.length / 4,
                (int) Math.ceil((laceX0 - laceX1) / dp(20f))));
        float laceStep = (laceX0 - laceX1) / laceSegs;
        paint.setStrokeCap(Paint.Cap.BUTT);
        for (int k = 0; k < 2; k++) {
            int n = 0;
            float qx = laceX0;
            float qy = laceY(qx, k, laceShift, lipX, crestY, troughY, faceRun);
            for (int s = 1; s <= laceSegs; s++) {
                float px = laceX0 - s * laceStep;
                float py = laceY(px, k, laceShift, lipX, crestY, troughY, faceRun);
                linePts[n++] = qx;
                linePts[n++] = qy;
                linePts[n++] = px;
                linePts[n++] = py;
                qx = px;
                qy = py;
            }
            paint.setStrokeWidth(dp(k == 0 ? 3.6f : 2.4f));
            paint.setColor(k == 0 ? 0x78FFFFFF : 0x48FFFFFF);
            c.drawLines(linePts, 0, n, paint);
        }
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 16; i++) {
            float u = (i * 0.061f + scrollU * 0.7f) % 1f;
            float bx0 = lipX - faceRun * (1f - 0.5f * u);
            float by0 = faceY(bx0, lipX, crestY, troughY, faceRun) + dp(28f) + (i % 4) * dp(9f)
                    + (float) Math.sin(i * 2.1 + sessionSeconds * 7) * dp(4f);
            paint.setColor(0x48FFFFFF);
            c.drawCircle(bx0, by0, dp(2.5f) + (i % 3) * dp(1.5f), paint);
        }
        drawTrail(c, lipX, crestY, troughY, faceRun);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        c.restore();
    }

    /** The carve the board leaves, drifting up the face with the water and fading. */
    private void drawTrail(Canvas c, float lipX, float crestY, float troughY, float faceRun) {
        if (trailCount < 2) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < trailCount - 1; k++) {
                int i = (trailHead - k + TRAIL) % TRAIL;
                int j = (i - 1 + TRAIL) % TRAIL;
                float x0 = trailX[i];
                float x1 = trailX[j];
                if (x1 > lipX - dp(4f)) {
                    break;                          // older points are further up the face
                }
                float age = 1f - k / (float) TRAIL;
                float y0 = faceY(x0, lipX, crestY, troughY, faceRun) + trailDy[i];
                float y1 = faceY(x1, lipX, crestY, troughY, faceRun) + trailDy[j];
                float width;
                if (pass == 0) {
                    width = dp(20f) * age + dp(3f);
                    paint.setColor(alpha(0xFFFFFF, 0x48 * age));
                } else {
                    width = dp(5f) * age + dp(1f);
                    paint.setColor(alpha(0xFFFFFF, 0xC8 * age));
                }
                // The face's outline used to clip the wide soft pass where it reached above the
                // crest line. Instead, a line that would reach past the edge is narrowed to end
                // at it and moved down so its lower side stays where it was: the same band.
                float sx = x1 - x0;
                float sy = y1 - y0;
                float sl = (float) Math.sqrt(sx * sx + sy * sy);
                if (sl > 0.01f) {
                    float room = Math.min(trailDy[i], trailDy[j]) * Math.abs(sx) / sl - dp(0.5f);
                    float half = width * 0.5f;
                    if (half > room) {
                        float top = Math.max(0f, room);
                        float shift = (half - top) * 0.5f;
                        width = half + top;
                        float nx = -sy / sl;
                        float ny = sx / sl;
                        if (ny < 0f) {                  // the normal pointing down into the face
                            nx = -nx;
                            ny = -ny;
                        }
                        x0 += nx * shift;
                        y0 += ny * shift;
                        x1 += nx * shift;
                        y1 += ny * shift;
                    }
                }
                paint.setStrokeWidth(width);
                c.drawLine(x0, y0, x1, y1, paint);
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** One line of the foam lace at {@code px}: under the crest line, rippling as it flows. */
    private float laceY(float px, int k, float laceShift, float lipX, float crestY, float troughY,
                        float faceRun) {
        return faceY(px, lipX, crestY, troughY, faceRun) + dp(20f + k * 17f)
                + (float) Math.sin(px / dp(38f) - laceShift + sessionSeconds * (2.4 + k)
                + k * 2.0) * dp(6f);
    }

    /**
     * Whitewater: the section to the right of the curl has already broken - a churning pile of
     * foam with balls of it rolling off the curl and tumbling down. Built at the resting crest.
     */
    private void drawSoup(Canvas c, float w, float h, float lipX, float cb, float lift) {
        c.save();
        c.translate(0, lift);
        float soupLeft = lipX - dp(12f);
        soupPath.rewind();
        soupPath.moveTo(soupLeft, cb + dp(24f));
        for (float px = soupLeft; px <= w + dp(24f); px += dp(16f)) {
            float grow = Math.min(1f, (px - soupLeft) / dp(46f));
            float bump = (float) (Math.sin(px / dp(29f) + sessionSeconds * 3.1) * 0.55
                    + Math.sin(px / dp(13f) - sessionSeconds * 4.7) * 0.45);
            soupPath.lineTo(px, cb + dp(24f) * (1f - grow) + grow * (-dp(5f) - bump * dp(9f)));
        }
        soupPath.lineTo(w + dp(24f), cb + h * 0.17f);
        soupPath.lineTo(lipX + dp(50f), cb + h * 0.17f);
        soupPath.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(soupGrad);
        c.drawPath(soupPath, paint);
        paint.setShader(null);
        for (int i = 0; i < 10; i++) {
            float f = (float) ((i * 0.13 + sessionSeconds * 0.3) % 1.0);
            float hx = lipX + dp(30f) + (w - lipX) * ((i * 0.37f) % 1f);
            float hy = cb + dp(8f) + f * h * 0.11f;
            paint.setColor(alpha(SPOT_FACE[spot][0], 70 * (1f - f)));
            c.drawOval(hx - dp(9f), hy - dp(2.5f), hx + dp(9f), hy + dp(2.5f), paint);
        }
        for (int i = 0; i < 13; i++) {
            float fx = lipX + dp(8f) + (w - lipX) * ((i + 0.3f) / 13f)
                    + (float) Math.sin(i * 3.1 + sessionSeconds * 1.6) * dp(8f);
            float fy = cb - dp(3f) + (float) Math.sin(i * 1.9 + sessionSeconds * 5.0) * dp(7f);
            float r = dp(10f) + (i % 3) * dp(4.5f) + (float) Math.sin(sessionSeconds * 4 + i) * dp(2f);
            paint.setColor(0x669DB8CC);
            c.drawCircle(fx + r * 0.22f, fy + r * 0.3f, r, paint);
            paint.setColor(0xF4FFFFFF);
            c.drawCircle(fx - r * 0.05f, fy - r * 0.05f, r * 0.86f, paint);
        }
        // Balls of foam rolling off the curl and down the broken section, growing as they go.
        for (int i = 0; i < 10; i++) {
            float f = (float) ((i * 0.1 + sessionSeconds * 0.42) % 1.0);
            float rx = lipX + dp(8f) + f * (dp(60f) + (i % 4) * dp(60f));
            float ry = cb + dp(4f) + f * h * 0.12f;
            float r = dp(7f) + (float) Math.sin(Math.PI * f) * dp(15f);
            paint.setColor(0x669DB8CC);
            c.drawCircle(rx + r * 0.2f, ry + r * 0.3f, r, paint);
            paint.setColor(0xF4FFFFFF);
            c.drawCircle(rx, ry, r * 0.88f, paint);
            double a = f * Math.PI * 5 + i;
            paint.setColor(0x55A8C4D8);
            c.drawCircle(rx + (float) Math.cos(a) * r * 0.45f, ry + (float) Math.sin(a) * r * 0.45f,
                    r * 0.3f, paint);
        }
        c.restore();
    }

    /**
     * The lip's shape this frame. It pitches on a 1.7 s cycle - throwing out, dropping, re-forming
     * - and in a barrel it throws right over and lands on the face ahead of the rider, so the
     * hollow under it is a tube with a curtain, not a slab.
     */
    private void buildLip(float lipX, float crestY, float troughY, float faceRun, float open) {
        double cyc = sessionSeconds / 1.7 * Math.PI * 2;
        float pitch = (float) Math.sin(cyc);
        lipT = throwShown * (1f + 0.05f * pitch);
        lipH = (dp(64f) + open * dp(42f) + setLift * dp(14f)) * (1f + 0.07f * (float) Math.sin(cyc + 1.1));
        lc1x = lipX + dp(16f);
        lc1y = crestY - lipH * 1.05f;
        lc2x = lipX - lipT * (0.55f + 0.4f * open);
        lc2y = crestY - lipH * 1.25f;
        float nEx = lipX - lipT;
        float nEy = crestY + dp(18f) + pitch * dp(10f);
        float lx = lipX - lipT - dp(30f);
        float oEy = faceY(lx, lipX, crestY, troughY, faceRun);
        lEx = nEx + (lx - nEx) * open;
        lEy = nEy + (oEy - nEy) * open;
        lEpx = lEx + dp(18f);
        lEpy = lEy - dp(4f) * (1f - open);
        lc3x = lc2x + dp(28f) + dp(40f) * open;
        lc3y = lc2y + lipH * 0.42f;
        lc4x = lipX - dp(8f);
        lc4y = crestY - lipH * 0.55f;
        rimPath.rewind();
        rimPath.moveTo(lipX, crestY);
        rimPath.cubicTo(lc1x, lc1y, lc2x, lc2y, lEx, lEy);
        lipPath.rewind();
        lipPath.moveTo(lipX + dp(2f), crestY + dp(30f));
        lipPath.lineTo(lipX, crestY);
        lipPath.cubicTo(lc1x, lc1y, lc2x, lc2y, lEx, lEy);
        lipPath.lineTo(lEpx, lEpy);
        lipPath.cubicTo(lc3x, lc3y, lc4x, lc4y, lipX - dp(4f), crestY + dp(30f));
        lipPath.close();
        // The hollow: down the face from the lip's root to under the lip's end, then back up the
        // lip's underside. The face curve is four quadratics (within 0.3 px of it, where the old
        // 10 dp polyline was 2 px off at the lip), so the outline is 8 path verbs - few enough for
        // the GPU to tessellate it itself, where the polyline was a CPU mask every frame.
        cavityPath.rewind();
        cavityPath.moveTo(lipX, crestY);
        float cu = lipX - lEpx;
        float cy = faceY(lEpx, lipX, crestY, troughY, faceRun) - crestY;
        if (cu > 1f) {
            // Along the face, u = cu s^(1/0.72) back from the lip and y = cy s down from the
            // crest; pieces at s = (j/4)^2, each control point where the end tangents cross.
            float q = 1f / 0.72f;
            float ax = lipX;
            float ay = crestY;
            float adx = 0f;                       // tangent d/ds at s = 0: straight down
            float ady = cy;
            for (int j = 1; j <= 4; j++) {
                float sb = (j / 4f) * (j / 4f);
                float bx = lipX - cu * (float) Math.pow(sb, q);
                float by = crestY + cy * sb;
                float bdx = -cu * q * (float) Math.pow(sb, q - 1f);
                float bdy = cy;
                float det = adx * bdy - ady * bdx;
                float kx;
                float ky;
                if (Math.abs(det) < 1e-6f) {
                    kx = (ax + bx) * 0.5f;
                    ky = (ay + by) * 0.5f;
                } else {
                    float t = ((bx - ax) * bdy - (by - ay) * bdx) / det;
                    kx = ax + adx * t;
                    ky = ay + ady * t;
                }
                cavityPath.quadTo(kx, ky, bx, by);
                ax = bx;
                ay = by;
                adx = bdx;
                ady = bdy;
            }
        } else {
            cavityPath.lineTo(lEpx, crestY + cy);
        }
        cavityPath.lineTo(lEpx, lEpy);
        cavityPath.cubicTo(lc3x, lc3y, lc4x, lc4y, lipX, crestY);
        cavityPath.close();
        // Each time the lip pitches, the curtain detonates on the face.
        if (open > 0.3f && lastPitch < 0f && pitch >= 0f) {
            spray.burst(lEx, lEy, 16, dp(240f), 0.75f, dp(4.5f), 0xDDEAF6FF, true);
        }
        lastPitch = pitch;
    }

    /** The hollow under the lip: dark in the throat, lit through the curtain, its wall spinning. */
    private void drawCavity(Canvas c, float lipX, float crestY, float troughY, float faceRun,
                            float open) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(alpha(cavityColor, 0xF2));
        c.drawPath(cavityPath, paint);
        // Everything below used to sit under clipPath(cavityPath), a CPU mask per draw. The two
        // glows now fill the hollow as radial gradients (Fx.glow's own ramp), and the wall and
        // the shafts are trimmed to the hollow, which is convex, by testing points along them.
        fillGlow(c, cavityPath, cavGlowA, lEx + dp(70f), lEy - dp(60f) - open * dp(90f));
        fillGlow(c, cavityPath, cavGlowB, lipX - lipT * 0.45f, crestY - lipH * 0.3f);
        // The wall spinning: copies of the lip's underside sliding down through the hollow, each
        // drawn as the outline of its round-capped stroke (8 verbs, which the GPU tessellates).
        float spin = (float) ((sessionSeconds * (0.9 + open * 0.9)) % 1.0);
        float hw = (dp(3f) + open * dp(2f)) * 0.5f;
        for (int k = 0; k < 5; k++) {
            float f = (k + spin) / 5f;
            int color = alpha(glassLight, (60 + 50 * open) * (1f - f) * Math.min(1f, f * 4f));
            if ((color >>> 24) == 0) {
                continue;
            }
            float tx = -f * dp(14f) * (1f - open) + f * dp(30f) * open;
            float ty = dp(10f) + f * dp(120f) * (0.4f + open);
            setCubic(cubS, lEpx + tx, lEpy + ty, lc3x + tx, lc3y + ty, lc4x + tx, lc4y + ty,
                    lipX + tx, crestY + ty);
            // Kept a half-width clear of the wall (the open sea is beyond it); across the face and
            // under the lip the cap's overshoot lands on water of nearly its own colour.
            if (!trimToHollow(cubS, hw, lipX, crestY, troughY, faceRun)) {
                continue;
            }
            subCubic(cubS, trimT0, trimT1, cubC);
            cubicOutline(strokeOutline, cubC, hw, 0.5f);
            paint.setColor(color);
            c.drawPath(strokeOutline, paint);
        }
        if (open > 0.05f) {
            // Shafts of light slanting in through the thin curtain, flickering as it pours.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.BUTT);
            for (int k = 0; k < 3; k++) {
                float flick = 0.6f + 0.4f * (float) Math.sin(sessionSeconds * (2.3 + k) + k * 2.0);
                float x0 = lEx + dp(20f) + k * dp(44f);
                float y0 = lEy - dp(260f);
                float x1 = x0 + dp(240f);
                float y1 = lEy + dp(40f);
                setCubic(cubS, x0, y0, x0 + (x1 - x0) / 3f, y0 + (y1 - y0) / 3f,
                        x1 - (x1 - x0) / 3f, y1 - (y1 - y0) / 3f, x1, y1);
                if (!trimToHollow(cubS, 0f, lipX, crestY, troughY, faceRun)) {
                    continue;
                }
                paint.setStrokeWidth(dp(26f) - k * dp(6f));
                paint.setColor(alpha(glassLight, 0x30 * open * flick));
                c.drawLine(x0 + (x1 - x0) * trimT0, y0 + (y1 - y0) * trimT0,
                        x0 + (x1 - x0) * trimT1, y0 + (y1 - y0) * trimT1, paint);
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /* ---------- 3.29: trimming and outlining strokes without the path stroker ---------- */

    /**
     * Fills {@code p} with a radial gradient centred at (cx, cy): the path is moved to the
     * gradient's origin and the canvas back, so one cached shader serves any centre.
     */
    private void fillGlow(Canvas c, Path p, Shader glow, float cx, float cy) {
        p.offset(-cx, -cy);
        c.save();
        c.translate(cx, cy);
        shaderPaint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        shaderPaint.setShader(glow);
        c.drawPath(p, shaderPaint);
        c.restore();
        p.offset(cx, cy);
    }

    private static void setCubic(float[] p, float x0, float y0, float x1, float y1, float x2,
                                 float y2, float x3, float y3) {
        p[0] = x0;
        p[1] = y0;
        p[2] = x1;
        p[3] = y1;
        p[4] = x2;
        p[5] = y2;
        p[6] = x3;
        p[7] = y3;
    }

    /**
     * Trims the curve {@code p} to the part inside the hollow under the lip - right of its wall
     * (by {@code wallInset}), above the face and below the lip's underside - which is what
     * clipPath(cavityPath) used to do. The hollow is convex, so that part is a single run: found
     * on 25 samples, its ends refined by bisection. Sets trimT0/trimT1; false if nothing is inside.
     */
    private boolean trimToHollow(float[] p, float wallInset, float lipX, float crestY,
                                 float troughY, float faceRun) {
        final int n = 24;
        int first = -1;
        int last = -1;
        for (int i = 0; i <= n; i++) {
            if (inHollow(p, i / (float) n, wallInset, lipX, crestY, troughY, faceRun)) {
                if (first < 0) {
                    first = i;
                }
                last = i;
            } else if (first >= 0) {
                break;
            }
        }
        if (first < 0) {
            return false;
        }
        float t0 = first / (float) n;
        if (first > 0) {
            float lo = (first - 1) / (float) n;
            for (int it = 0; it < 6; it++) {
                float mid = (lo + t0) * 0.5f;
                if (inHollow(p, mid, wallInset, lipX, crestY, troughY, faceRun)) {
                    t0 = mid;
                } else {
                    lo = mid;
                }
            }
        }
        float t1 = last / (float) n;
        if (last < n) {
            float hi = (last + 1) / (float) n;
            for (int it = 0; it < 6; it++) {
                float mid = (t1 + hi) * 0.5f;
                if (inHollow(p, mid, wallInset, lipX, crestY, troughY, faceRun)) {
                    t1 = mid;
                } else {
                    hi = mid;
                }
            }
        }
        if (t1 - t0 < 1e-3f) {
            return false;
        }
        trimT0 = t0;
        trimT1 = t1;
        return true;
    }

    /** Whether the point at {@code t} on the curve {@code p} is inside the hollow. */
    private boolean inHollow(float[] p, float t, float wallInset, float lipX, float crestY,
                             float troughY, float faceRun) {
        float u = 1f - t;
        float b0 = u * u * u;
        float b1 = 3f * u * u * t;
        float b2 = 3f * u * t * t;
        float b3 = t * t * t;
        float x = b0 * p[0] + b1 * p[2] + b2 * p[4] + b3 * p[6];
        float y = b0 * p[1] + b1 * p[3] + b2 * p[5] + b3 * p[7];
        if (x < lEpx + wallInset || x > lipX || y > faceY(x, lipX, crestY, troughY, faceRun)) {
            return false;
        }
        // Below the lip's underside E' -> c3 -> c4 -> root, whose x rises all the way along it
        // (the throw is never under 0.1 w), so it is found by bisection on x.
        float lo = 0f;
        float hi = 1f;
        for (int it = 0; it < 12; it++) {
            float m = (lo + hi) * 0.5f;
            float mu = 1f - m;
            float mx = mu * mu * mu * lEpx + 3f * mu * mu * m * lc3x + 3f * mu * m * m * lc4x
                    + m * m * m * lipX;
            if (mx < x) {
                lo = m;
            } else {
                hi = m;
            }
        }
        float m = (lo + hi) * 0.5f;
        float mu = 1f - m;
        float archY = mu * mu * mu * lEpy + 3f * mu * mu * m * lc3y + 3f * mu * m * m * lc4y
                + m * m * m * crestY;
        return y >= archY;
    }

    /** de Casteljau split of {@code p} at t; either half may be null. Safe if p is an output. */
    private static void splitCubic(float[] p, float t, float[] left, float[] right) {
        for (int k = 0; k < 2; k++) {
            float p0 = p[k];
            float p1 = p[2 + k];
            float p2 = p[4 + k];
            float p3 = p[6 + k];
            float a = p0 + (p1 - p0) * t;
            float b = p1 + (p2 - p1) * t;
            float cc = p2 + (p3 - p2) * t;
            float d = a + (b - a) * t;
            float e = b + (cc - b) * t;
            float f = d + (e - d) * t;
            if (left != null) {
                left[k] = p0;
                left[2 + k] = a;
                left[4 + k] = d;
                left[6 + k] = f;
            }
            if (right != null) {
                right[k] = f;
                right[2 + k] = e;
                right[4 + k] = cc;
                right[6 + k] = p3;
            }
        }
    }

    /** The piece of {@code p} between t0 and t1, into {@code out} (not p). */
    private void subCubic(float[] p, float t0, float t1, float[] out) {
        if (t1 >= 1f) {
            System.arraycopy(p, 0, out, 0, 8);
        } else {
            splitCubic(p, t1, out, null);
        }
        if (t0 > 0f && t1 > 0f) {
            splitCubic(out, t0 / Math.min(1f, t1), null, out);
        }
    }

    /** The end tangents of the last cubic offset (unit vectors, start and end). */
    private float offT0x;
    private float offT0y;
    private float offT3x;
    private float offT3y;
    private static final float[] OFF_T = {0.2f, 0.35f, 0.5f, 0.65f, 0.8f};

    /**
     * {@code p} offset sideways by {@code d}, as one cubic: the ends and their tangents exact,
     * the two handle lengths fitted by least squares to five points of the true offset. For the
     * lip's curves, split once, it is within 0.6 px at 6 px (checked numerically).
     */
    private void offsetCubic(float[] p, float d, float[] out) {
        float t0x = p[2] - p[0];
        float t0y = p[3] - p[1];
        if (t0x * t0x + t0y * t0y < 1e-4f) {
            t0x = p[4] - p[0];
            t0y = p[5] - p[1];
        }
        if (t0x * t0x + t0y * t0y < 1e-4f) {
            t0x = p[6] - p[0];
            t0y = p[7] - p[1];
        }
        float l0 = (float) Math.sqrt(t0x * t0x + t0y * t0y);
        if (l0 < 1e-6f) {
            t0x = 1f;
            t0y = 0f;
        } else {
            t0x /= l0;
            t0y /= l0;
        }
        float t3x = p[6] - p[4];
        float t3y = p[7] - p[5];
        if (t3x * t3x + t3y * t3y < 1e-4f) {
            t3x = p[6] - p[2];
            t3y = p[7] - p[3];
        }
        if (t3x * t3x + t3y * t3y < 1e-4f) {
            t3x = p[6] - p[0];
            t3y = p[7] - p[1];
        }
        float l3 = (float) Math.sqrt(t3x * t3x + t3y * t3y);
        if (l3 < 1e-6f) {
            t3x = t0x;
            t3y = t0y;
        } else {
            t3x /= l3;
            t3y /= l3;
        }
        offT0x = t0x;
        offT0y = t0y;
        offT3x = t3x;
        offT3y = t3y;
        // The offset side is the normal (-ty, tx), scaled by d.
        float q0x = p[0] - d * t0y;
        float q0y = p[1] + d * t0x;
        float q3x = p[6] - d * t3y;
        float q3y = p[7] + d * t3x;
        float s11 = 0f;
        float s12 = 0f;
        float s22 = 0f;
        float r1 = 0f;
        float r2 = 0f;
        for (float t : OFF_T) {
            float u = 1f - t;
            float b0 = u * u * u;
            float b1 = 3f * u * u * t;
            float b2 = 3f * u * t * t;
            float b3 = t * t * t;
            float dx = 3f * (u * u * (p[2] - p[0]) + 2f * u * t * (p[4] - p[2]) + t * t * (p[6] - p[4]));
            float dy = 3f * (u * u * (p[3] - p[1]) + 2f * u * t * (p[5] - p[3]) + t * t * (p[7] - p[5]));
            float dl = (float) Math.sqrt(dx * dx + dy * dy);
            if (dl < 1e-6f) {
                continue;
            }
            float ox = b0 * p[0] + b1 * p[2] + b2 * p[4] + b3 * p[6] - d * dy / dl;
            float oy = b0 * p[1] + b1 * p[3] + b2 * p[5] + b3 * p[7] + d * dx / dl;
            float rx = ox - ((b0 + b1) * q0x + (b2 + b3) * q3x);
            float ry = oy - ((b0 + b1) * q0y + (b2 + b3) * q3y);
            float cax = b1 * t0x;
            float cay = b1 * t0y;
            float cbx = -b2 * t3x;
            float cby = -b2 * t3y;
            s11 += cax * cax + cay * cay;
            s12 += cax * cbx + cay * cby;
            s22 += cbx * cbx + cby * cby;
            r1 += cax * rx + cay * ry;
            r2 += cbx * rx + cby * ry;
        }
        float det = s11 * s22 - s12 * s12;
        float chord = (float) Math.sqrt((q3x - q0x) * (q3x - q0x) + (q3y - q0y) * (q3y - q0y));
        float a = -1f;
        float b = -1f;
        if (Math.abs(det) > 1e-4f * s11 * s22) {
            a = (r1 * s22 - r2 * s12) / det;
            b = (s11 * r2 - s12 * r1) / det;
        }
        if (!(a >= 0f && b >= 0f && a <= 3f * chord + 1f && b <= 3f * chord + 1f)) {
            // Parallel end tangents (or a degenerate fit): keep the original handle lengths.
            a = (float) Math.hypot(p[2] - p[0], p[3] - p[1]);
            b = (float) Math.hypot(p[6] - p[4], p[7] - p[5]);
        }
        out[0] = q0x;
        out[1] = q0y;
        out[2] = q0x + a * t0x;
        out[3] = q0y + a * t0y;
        out[4] = q3x - b * t3x;
        out[5] = q3y - b * t3y;
        out[6] = q3x;
        out[7] = q3y;
    }

    /**
     * The outline of a round-capped stroke of {@code p}, {@code hw} each side, as a closed path
     * to fill: the two offset sides (split once at {@code split}, or not when it is 0) and a
     * half-circle cap at each end, one cubic each. 8 verbs split, 6 not - shapes the GPU
     * tessellates itself, where the stroker's own outline of a curve runs to dozens of verbs and
     * is rasterised on the CPU. It is one closed shape, so a translucent stroke still blends
     * once, as the stroker's outline did.
     */
    private void cubicOutline(Path out, float[] p, float hw, float split) {
        boolean two = split > 0f && split < 1f;
        if (two) {
            splitCubic(p, split, cubA, cubB);
        } else {
            System.arraycopy(p, 0, cubA, 0, 8);
        }
        float k = hw * (4f / 3f);
        out.rewind();
        offsetCubic(cubA, hw, offQ);
        float sx = offQ[0];
        float sy = offQ[1];
        out.moveTo(sx, sy);
        out.cubicTo(offQ[2], offQ[3], offQ[4], offQ[5], offQ[6], offQ[7]);
        float[] end = cubA;
        if (two) {
            offsetCubic(cubB, hw, offQ);
            out.cubicTo(offQ[2], offQ[3], offQ[4], offQ[5], offQ[6], offQ[7]);
            end = cubB;
        }
        float ex = offQ[6];
        float ey = offQ[7];
        offsetCubic(end, -hw, offR);
        out.cubicTo(ex + offT3x * k, ey + offT3y * k, offR[6] + offT3x * k, offR[7] + offT3y * k,
                offR[6], offR[7]);
        out.cubicTo(offR[4], offR[5], offR[2], offR[3], offR[0], offR[1]);
        if (two) {
            offsetCubic(cubA, -hw, offR);
            out.cubicTo(offR[4], offR[5], offR[2], offR[3], offR[0], offR[1]);
        }
        out.cubicTo(offR[0] - offT0x * k, offR[1] - offT0y * k, sx - offT0x * k, sy - offT0y * k,
                sx, sy);
        out.close();
    }

    /** The lip itself, over the rider: glass lit from behind, water racing over it, spray off it. */
    private void drawLip(Canvas c, float w, float lipX, float crestY, float lift, float open,
                         float speed, float dt) {
        // The shell, drawn in the frame its gradients were cached in (the resting crest).
        lipPath.offset(0f, -lift);
        c.save();
        c.translate(0f, lift);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(lipGrad);
        c.drawPath(lipPath, paint);
        if (open > 0.01f && curtainGrad != null) {
            // The curtain: the thrown lip lit all the way down as it opens.
            paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
            paint.setAlpha(Math.round(open * 255f));
            paint.setShader(curtainGrad);
            c.drawPath(lipPath, paint);
        }
        paint.setShader(null);
        // The glow inside the lip: a radial gradient filling it (it was a glow under a clipPath).
        fillGlow(c, lipPath, lipGlowGrad, lipX - lipT * 0.3f, crestY - lift - lipH * 0.8f);
        c.restore();
        lipPath.offset(0f, lift);
        // Feathering foam along the leading edge: the rim's two strokes as filled outlines of
        // them (8 verbs each, where the stroker's outline was a CPU mask the size of the curl).
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);   // as before: later strokes inherit it
        setCubic(cubS, lipX, crestY, lc1x, lc1y, lc2x, lc2y, lEx, lEy);
        cubicOutline(rimOutline, cubS, dp(6f), 0.3f);
        paint.setColor(alpha(glassLight, 0x70));
        c.drawPath(rimOutline, paint);
        cubicOutline(rimOutline, cubS, dp(2.25f), 0.3f);
        paint.setColor(0xE8FFFFFF);
        c.drawPath(rimOutline, paint);
        // Water racing up the face and over the lip: bright dashes running the length of the curl.
        // Each is the rim between two fractions of its length (from a 24-step length table),
        // outlined like the rim.
        lipMeasure.setPath(rimPath, false);
        float len = lipMeasure.getLength();
        float run = (float) ((sessionSeconds * (0.8 + speed * 0.1)) % 1.0);
        float tot = 0f;
        float qx = lipX;
        float qy = crestY;
        rimLut[0] = 0f;
        for (int i = 1; i <= RIM_LUT; i++) {
            float t = i / (float) RIM_LUT;
            float u = 1f - t;
            float ex = u * u * u * cubS[0] + 3f * u * u * t * cubS[2] + 3f * u * t * t * cubS[4]
                    + t * t * t * cubS[6];
            float ey = u * u * u * cubS[1] + 3f * u * u * t * cubS[3] + 3f * u * t * t * cubS[5]
                    + t * t * t * cubS[7];
            tot += (float) Math.sqrt((ex - qx) * (ex - qx) + (ey - qy) * (ey - qy));
            rimLut[i] = tot;
            qx = ex;
            qy = ey;
        }
        paint.setColor(0xC8FFFFFF);
        for (int k = 0; k < 5; k++) {
            float f0 = (k / 5f + run) % 1f;
            float t0 = rimT(f0 * tot);
            float t1 = rimT(Math.min(1f, f0 + 0.11f) * tot);
            if (t1 - t0 < 1e-4f) {
                continue;
            }
            subCubic(cubS, t0, t1, cubC);
            for (int i = 0; i < 8; i += 2) {
                cubC[i] -= dp(3f);
                cubC[i + 1] += dp(8f);
            }
            cubicOutline(strokeOutline, cubC, dp(2.5f), 0f);
            c.drawPath(strokeOutline, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        // Whitewater under the curl, gathered at its root once the barrel opens.
        for (int i = 0; i < 16; i++) {
            float along = (i / 16f) * (1f - 0.65f * open);
            float fx0 = lipX - throwShown * along;
            float fy0 = crestY + dp(20f) + (float) Math.sin(i * 1.7 + sessionSeconds * 8) * dp(7f);
            float r = dp(7f) + (i % 3) * dp(3f);
            paint.setColor(0x669DB8CC);
            c.drawCircle(fx0 + r * 0.22f, fy0 + r * 0.3f, r, paint);
            paint.setColor(0xEEFFFFFF);
            c.drawCircle(fx0 - r * 0.05f, fy0 - r * 0.05f, r * 0.86f, paint);
        }
        // Where the curtain lands: foam exploding on the face ahead of the rider.
        if (open > 0.02f) {
            for (int i = 0; i < 8; i++) {
                float fx = lEx - dp(34f) + i * dp(11f) + (float) Math.sin(i * 2.3 + sessionSeconds * 9) * dp(5f);
                float fy = lEy - dp(4f) + (float) Math.sin(i * 1.4 + sessionSeconds * 11) * dp(7f);
                float r = (dp(9f) + (i % 3) * dp(4f)) * open;
                paint.setColor(0x669DB8CC);
                c.drawCircle(fx + r * 0.25f, fy + r * 0.3f, r, paint);
                paint.setColor(0xF0FFFFFF);
                c.drawCircle(fx, fy, r * 0.85f, paint);
            }
            curtainAccum += dt * 34f * open;
            while (curtainAccum >= 1f) {
                curtainAccum -= 1f;
                spray.spawn(lEx + (float) (Math.random() - 0.5) * dp(30f), lEy,
                        (float) (Math.random() - 0.6) * dp(180f), -dp(80f) - (float) Math.random() * dp(150f),
                        0.6f, dp(3f), 0xCCEAF6FF, true);
            }
        }
        // Spindrift: the offshore breeze tears spray back off the top of the lip and the pile.
        mistAccum += dt * (14f + speed * 6f + setLift * 18f);
        while (mistAccum >= 1f) {
            mistAccum -= 1f;
            float mx;
            float my;
            if (Math.random() < 0.75
                    && lipMeasure.getPosTan((0.15f + (float) Math.random() * 0.55f) * len, posTan, null)) {
                mx = posTan[0];
                my = posTan[1];
            } else {
                mx = lipX + (w - lipX) * (float) Math.random();
                my = crestY - dp(8f);
            }
            mist.spawn(mx, my, dp(60f) + (float) Math.random() * dp(140f),
                    -dp(30f) - (float) Math.random() * dp(70f), 0.8f + (float) Math.random() * 0.6f,
                    dp(2.5f) + (float) Math.random() * dp(3.5f), 0x99F4FBFF, false);
        }
        mist.step(dt, 0f);
        mist.draw(c);
    }

    /** The parameter on the rim cubic at arc length {@code s}, from the table in drawLip. */
    private float rimT(float s) {
        for (int i = 1; i <= RIM_LUT; i++) {
            if (rimLut[i] >= s) {
                float seg = rimLut[i] - rimLut[i - 1];
                float f = seg > 1e-6f ? (s - rimLut[i - 1]) / seg : 0f;
                return (i - 1 + f) / RIM_LUT;
            }
        }
        return 1f;
    }

    /** You: paddling back out, riding, flying, tumbling or sitting up after a kick-out. */
    private void drawRiderLayer(Canvas c, float w, float lipX, float crestY, float troughY,
                                float faceRun, float horizon, float seaBottom) {
        if (phase == Phase.WAITING) {
            drawPaddler(c, w, horizon, seaBottom);
            return;
        }
        if (phase == Phase.WIPEOUT) {
            drawWipeout(c, lipX, crestY, troughY, faceRun);
            return;
        }
        if (phase == Phase.KICKOUT) {
            drawKickout(c, lipX, crestY, troughY, faceRun);
            return;
        }
        float s = dp(HERO_U);
        boolean pocket = inPocket();
        if (saveUntil > 0) {
            Fx.glow(c, heroX, heroY - dp(70f), dp(120f), 0x66F0655D);
        }
        if (tricking()) {
            drawTrickHero(c, s);
            return;
        }
        if (pocket) {
            Fx.glow(c, heroX, heroY - dp(60f), dp(110f), 0x3335D0BA);
        }
        // The rooster tail: a sheet of spray thrown off the rail at each top turn.
        if (fanAmt > 0.01f) {
            float g = 0.35f + 0.65f * (1f - fanAmt);
            path.rewind();
            path.moveTo(tailX, tailY);
            path.quadTo(tailX + dp(40f) * g, tailY - dp(170f) * g, tailX + dp(170f) * g, tailY - dp(200f) * g);
            path.quadTo(tailX + dp(150f) * g, tailY - dp(90f) * g, tailX + dp(36f), tailY + dp(4f));
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(alpha(0xFFFFFF, 0xA0 * fanAmt));
            c.drawPath(path, paint);
        }
        // Foam boiling along the rail, aligned with the board.
        c.save();
        c.rotate(-heroAngle, heroX, heroY);
        paint.setColor(0x60FFFFFF);
        c.drawOval(heroX - dp(76f), heroY - dp(7f), heroX + dp(84f), heroY + dp(9f), paint);
        c.restore();
        float lean = hasSteering() ? steering() : 0f;
        drawHero(c, heroX, heroY, heroAngle, s, 1f, crouch, arm, lean,
                saveUntil > 0 ? POSE_HANG : POSE_STAND, pocket ? ACCENT : 0xFFE6EDF7, SHORTS, DECK,
                true, squash);
    }

    /** Launched off the lip: anticipation, air, the trick itself, and a squash at the landing. */
    private void drawTrickHero(Canvas c, float s) {
        float f = (float) Math.min(1.0, (sessionSeconds - trickStart) / TRICK_LEN);
        float e = f * f * (3f - 2f * f);
        float arc = (float) Math.sin(Math.PI * f);
        float air = (float) Math.pow(arc, 0.85) * dp(210f);
        float x = heroX + dp(40f) * arc;
        float y = heroY - air;
        float yaw = 1f;
        float tilt;
        int pose = POSE_GRAB;
        switch (trickName) {
            case 0:                                          // AIR: a tweaked grab
                tilt = -30f * arc;
                break;
            case 1:                                          // 360 AIR: turns right round
                yaw = (float) Math.cos(Math.PI * 2 * e);
                tilt = -12f * arc;
                break;
            case 2:                                          // ALLEY-OOP: round the other way
                yaw = (float) Math.cos(Math.PI * 2 * e);
                tilt = 24f * arc;
                break;
            case 3:                                          // SUPERMAN: flying off the board
                pose = POSE_SUPER;
                tilt = -14f * arc;
                break;
            default:                                         // RODEO FLIP: over the top
                tilt = -360f * e;
                break;
        }
        float shw = dp(70f) * (1f - 0.5f * air / dp(210f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x40031018);
        c.drawOval(heroX - shw, heroY - dp(5f), heroX + shw, heroY + dp(7f), paint);
        Fx.glow(c, x, y - dp(70f), dp(130f), 0x44F5C518);
        float boardA = -22f + (heroAngle + 22f) * e;
        c.save();
        c.rotate(tilt, x, y - s * 60f);
        drawHero(c, x, y, boardA, s, yaw, f < 0.08f ? 1.05f : 0.9f, 0.8f, 0f, pose, 0xFFF5C518,
                SHORTS, DECK, true, 0f);
        c.restore();
    }

    /** The trick's score, popped (never faded) over the rider after the landing. */
    private void drawTrickPop(Canvas c) {
        double since = sessionSeconds - trickPopAt;
        if (since < 0 || since > 1.2 || trickPop.length() == 0) {
            return;
        }
        float f = (float) (since / 1.2);
        float sc = f < 0.12f ? 0.4f + f / 0.12f * 0.9f
                : f < 0.22f ? 1.3f - (f - 0.12f) / 0.1f * 0.3f
                : f > 0.88f ? Math.max(0.05f, (1f - f) / 0.12f) : 1f;
        float x = heroX + dp(30f);
        float y = heroY - dp(215f) - f * dp(50f);
        float size = 24f * sc;
        textPaint.setTextSize(dp(textDp(size)));
        float tw = textPaint.measureText(trickPop);
        float th = dp(textDp(size));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF20A111B);
        c.drawRoundRect(x - tw / 2f - dp(14f), y - th * 0.95f, x + tw / 2f + dp(14f), y + th * 0.32f,
                dp(10f), dp(10f), paint);
        bold(c, trickPop, x, y, size, 0xFFF5C518, Paint.Align.CENTER);
    }

    /** Whoever is on the wave after your ride: the same figure, smaller, working the pocket. */
    private void drawNpcRider(Canvas c, float lipX, float crestY, float troughY, float faceRun) {
        float f = (float) ((sessionSeconds - npcRideStart) / NPC_SHOW);
        float np = -0.15f + 0.35f * (float) Math.sin(f * 11f);
        if (f > 0.82f) {
            np += (f - 0.82f) / 0.18f * 1.2f;
        }
        float nt = (Math.max(-1f, Math.min(1.1f, np)) + 1f) / 2f;
        float nx = lipX - dp(26f) - nt * faceRun * 0.82f;
        float ny = faceY(nx, lipX, crestY, troughY, faceRun);
        float hop = f > 0.45f && f < 0.6f ? (float) Math.sin((f - 0.45f) / 0.15f * Math.PI) * dp(60f) : 0f;
        float ahead = faceY(nx - dp(8f), lipX, crestY, troughY, faceRun);
        float slope = Math.max(4f, Math.min(36f, (float) Math.toDegrees(Math.atan2(ahead - ny, dp(8f)))));
        float pumpN = 0.5f + 0.35f * (float) Math.sin(sessionSeconds * 2.6 + 1.0);
        drawHero(c, nx, ny + dp(2f) - hop, slope - hop / dp(3f), dp(HERO_U * 0.62f), 1f, pumpN,
                1f - pumpN, 0f, POSE_STAND, NPC_COLORS[npcRider], 0xFF2A3550, 0xFFF2EAD8, true, 0f);
        label(c, NPC_NAMES[npcRider], nx, ny - hop - dp(122f), 10f, NPC_COLORS[npcRider],
                Paint.Align.CENTER);
    }

    /** Caught by the lip: sucked up, over the falls, under - then a head pops up in the foam. */
    private void drawWipeout(Canvas c, float lipX, float crestY, float troughY, float faceRun) {
        float t = (float) (sessionSeconds - wipeAt);
        float s = dp(HERO_U);
        // The board is flung up off the lip and cartwheels, then floats nose-up in the foam.
        float bt = Math.min(1f, t / 1.3f);
        float bx = wipeX - dp(150f) * bt;
        float bWater = faceY(bx, lipX, crestY, troughY, faceRun) + dp(16f);
        float by;
        float ba;
        if (t < 1.3f) {
            by = wipeY + (bWater - wipeY) * bt - dp(260f) * (float) Math.sin(Math.PI * bt);
            ba = 30f + 760f * bt;
        } else {
            by = bWater + (float) Math.sin(t * 2.4f) * dp(4f);
            ba = -62f + (float) Math.sin(t * 1.9f) * 8f;
        }
        c.save();
        c.translate(bx, by);
        c.scale(-s, s);
        c.rotate(ba);
        drawHeroBoard(c, DECK, true);
        c.restore();
        // The rider goes over the falls with the lip.
        float ft = Math.min(1f, t / 1.1f);
        float e = ft * ft * (3f - 2f * ft);
        float px = wipeX - dp(200f) * e;
        float water = faceY(px, lipX, crestY, troughY, faceRun) + dp(24f);
        if (t < 1.1f) {
            float py = wipeY + (water - wipeY) * ft - dp(170f) * (float) Math.sin(Math.PI * ft);
            c.save();
            c.rotate(-620f * e, px, py - s * 60f);
            drawHero(c, px, py, 0f, s, 1f, 0.5f, 0f, 0f, POSE_FLAIL, 0xFFE6EDF7, SHORTS, DECK,
                    false, 0f);
            c.restore();
            return;
        }
        if (!wipeSplash) {
            wipeSplash = true;
            spray.burst(px, water, 54, dp(320f), 1.1f, dp(5f), 0xEEFFFFFF, true);
            shake.kick(dp(10f));
        }
        // Boiling foam where they went under, settling.
        float settle = Math.min(1f, (t - 1.1f) / 2.5f);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 9; i++) {
            float ox = (i - 4) * dp(22f) + (float) Math.sin(t * 3 + i) * dp(5f);
            float oy = (float) Math.sin(t * 4 + i * 1.7) * dp(5f);
            float r = (dp(18f) + (i % 3) * dp(8f)) * (1f - 0.45f * settle);
            paint.setColor(0x669DB8CC);
            c.drawCircle(px + ox + r * 0.2f, water + oy + r * 0.3f, r, paint);
            paint.setColor(0xF2FFFFFF);
            c.drawCircle(px + ox, water + oy, r * 0.86f, paint);
        }
        // ...and a head pops up and an arm waves: they are fine.
        if (t > 1.9f) {
            float up = Math.min(1f, (t - 1.9f) / 0.35f);
            float hy = water - dp(4f) - up * dp(12f) + (float) Math.sin(t * 2.6f) * dp(3f);
            c.save();
            c.translate(px, hy);
            c.scale(-s, s);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            limb(c, -6f, 10f, -18f, -14f + (float) Math.sin(t * 7f) * 6f, 8f, SKIN);
            paint.setStyle(Paint.Style.FILL);
            drawHead(c, 0f, 0f);
            paint.setStrokeCap(Paint.Cap.BUTT);
            c.restore();
        }
    }

    /** Ran out onto the shoulder: stand up, slow down, sit up on the board. */
    private void drawKickout(Canvas c, float lipX, float crestY, float troughY, float faceRun) {
        float t = (float) (sessionSeconds - kickAt);
        float s = dp(HERO_U);
        float e = Math.min(1f, t / 0.9f);
        e = e * e * (3f - 2f * e);
        float x = kickX - dp(90f) * e;
        float y = faceY(x, lipX, crestY, troughY, faceRun) + dp(3f) + dp(12f) * e
                + (t > 0.9f ? (float) Math.sin(t * 2.2f) * dp(3f) : 0f);
        if (t < 0.6f) {
            float f = t / 0.6f;
            drawHero(c, x, y, kickAngle + (-8f - kickAngle) * f, s, 1f, 0.5f - 0.45f * f,
                    0.2f * (1f - f), 0f, POSE_STAND, 0xFFE6EDF7, SHORTS, DECK, true, 0f);
        } else {
            drawHero(c, x, y, -4f + (float) Math.sin(t * 2.2f) * 3f, s, 1f, 0f, 0f, 0f, POSE_SIT,
                    0xFFE6EDF7, SHORTS, DECK, true, 0f);
        }
    }

    /** Two equal bones of length {@code len} from a to b; the joint bends toward +x if {@code fwd}. */
    private void ik(float ax, float ay, float bx, float by, float len, boolean fwd) {
        float dx = bx - ax;
        float dy = by - ay;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        float mx = (ax + bx) * 0.5f;
        float my = (ay + by) * 0.5f;
        if (d < 1e-3f || d >= 2f * len) {
            ikX = mx;
            ikY = my;
            return;
        }
        float hh = (float) Math.sqrt(len * len - d * d / 4f);
        float nx = -dy / d;
        float ny = dx / d;
        if ((nx > 0f) != fwd) {
            nx = -nx;
            ny = -ny;
        }
        ikX = mx + nx * hh;
        ikY = my + ny * hh;
    }

    /** One limb, in hero units: a dark contour line under the coloured one. */
    private void limb(Canvas c, float ax, float ay, float bx, float by, float width, int color) {
        paint.setStrokeWidth(width + 4f);
        paint.setColor(OUTLINE);
        c.drawLine(ax, ay, bx, by, paint);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        c.drawLine(ax, ay, bx, by, paint);
    }

    /** Head in hero units, facing +x: contour, skin, hair over the back with a tuft that flicks. */
    private void drawHead(Canvas c, float x, float y) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(OUTLINE);
        c.drawCircle(x, y, 12.5f, paint);
        paint.setColor(SKIN);
        c.drawCircle(x, y, 10.5f, paint);
        paint.setColor(HAIR);
        ring.set(x - 10.8f, y - 10.8f, x + 10.8f, y + 10.8f);
        c.drawArc(ring, 150f, 200f, true, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(5f);
        c.drawLine(x - 8f, y - 5f, x - 20f, y - 2f + (float) Math.sin(sessionSeconds * 11) * 3f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1A1A22);
        c.drawCircle(x + 5.5f, y - 1.5f, 1.8f, paint);
    }

    /** The board in hero units, nose at +x: rail shade, deck, a lit edge, the fin if airborne. */
    private void drawHeroBoard(Canvas c, int deck, boolean fin) {
        paint.setStyle(Paint.Style.FILL);
        if (fin) {
            paint.setColor(0xFF20303C);
            c.drawPath(heroFin, paint);
        }
        paint.setColor(OUTLINE);
        c.save();
        c.translate(0f, 2.2f);
        c.drawPath(heroBoard, paint);
        c.restore();
        paint.setColor(mix(deck, 0xFF000000, 0.35f));
        c.save();
        c.translate(0f, 1.2f);
        c.drawPath(heroBoard, paint);
        c.restore();
        paint.setColor(deck);
        c.drawPath(heroBoard, paint);
        paint.setColor(0x70FFFFFF);
        c.drawRect(-46f, -8.8f, 44f, -7.6f, paint);
    }

    /**
     * The rider, in hero units (1 = {@code s} px): board at the origin along +x, mirrored so the
     * nose points down the line (left), rotated by {@code angleDeg} (positive = nose down).
     * {@code crouchAmt} 0 tall .. 1 compressed, {@code armAmt} 0 low .. 1 thrown up for balance,
     * {@code yaw} 1 facing down the line, -1 facing back (for the spins).
     */
    private void drawHero(Canvas c, float x, float y, float angleDeg, float s, float yaw,
                          float crouchAmt, float armAmt, float lean, int pose, int vest, int shorts,
                          int deck, boolean withBoard, float squashAmt) {
        float yw = yaw;
        if (Math.abs(yw) < 0.08f) {
            yw = yw < 0f ? -0.08f : 0.08f;
        }
        c.save();
        c.translate(x, y);
        c.scale(-s * yw * (1f + 0.12f * squashAmt), s * (1f - 0.18f * squashAmt));
        c.rotate(angleDeg);
        boolean airborne = pose == POSE_GRAB || pose == POSE_SUPER;
        if (withBoard) {
            drawHeroBoard(c, deck, airborne);
        }
        float t = (float) sessionSeconds;
        float ffx = 22f;
        float ffy = -9f;
        float bfx = -27f;
        float bfy = -9f;
        float hipX;
        float hipY;
        float shX;
        float shY;
        float hdX;
        float hdY;
        float kfx;
        float kfy;
        float kbx;
        float kby;
        float efx;
        float efy;
        float hfx;
        float hfy;
        float ebx;
        float eby;
        float hbx;
        float hby;
        if (pose == POSE_SUPER) {
            hfx = 12f; hfy = -9f; hbx = 2f; hby = -9f;
            shX = -2f; shY = -36f; efx = 8f; efy = -22f; ebx = -2f; eby = -22f;
            hipX = -40f; hipY = -50f;
            kfx = -64f; kfy = -58f; kbx = -62f; kby = -50f;
            ffx = -88f; ffy = -66f; bfx = -86f; bfy = -54f;
            hdX = 12f; hdY = -46f;
        } else if (pose == POSE_SIT) {
            hipX = -6f; hipY = -14f;
            kfx = 16f; kfy = -22f; kbx = 13f; kby = -19f;
            ffx = 20f; ffy = 12f; bfx = 15f; bfy = 14f;
            shX = -9f; shY = -54f; hdX = -7f; hdY = -71f;
            efx = 4f; efy = -36f; hfx = 14f; hfy = -26f;
            ebx = -16f; eby = -36f; hbx = -12f; hby = -18f;
        } else {
            float cr = Math.max(-0.15f, Math.min(1.15f, crouchAmt));
            if (pose == POSE_FLAIL) {
                ffx = 22f + 12f * (float) Math.sin(t * 9f);
                ffy = -9f + 16f * (float) Math.sin(t * 7f);
                bfx = -27f + 12f * (float) Math.sin(t * 8f + 1f);
                bfy = -9f - 14f * (float) Math.sin(t * 10f);
            }
            hipX = -3f + 4f * cr + lean * 5f;
            hipY = -(70f - 30f * cr) + (pose == POSE_GRAB ? 8f : 0f);
            ik(hipX, hipY, ffx, ffy, 38f, true);
            kfx = ikX;
            kfy = ikY;
            ik(hipX, hipY, bfx, bfy, 38f, true);
            kbx = ikX;
            kby = ikY;
            double la = Math.toRadians(6f + 26f * cr + lean * 10f + (pose == POSE_GRAB ? 20f : 0f));
            float sl = (float) Math.sin(la);
            float cl = (float) Math.cos(la);
            shX = hipX + sl * 40f;
            shY = hipY - cl * 40f;
            hdX = hipX + sl * 57f + 2f;
            hdY = hipY - cl * 57f;
            double af;
            double ab;
            if (pose == POSE_HANG) {
                af = Math.toRadians(-75 + 20 * Math.sin(t * 12));
                ab = Math.toRadians(250 + 20 * Math.sin(t * 12 + 1));
            } else if (pose == POSE_FLAIL) {
                af = Math.toRadians(-60 + 80 * Math.sin(t * 13));
                ab = Math.toRadians(200 + 70 * Math.sin(t * 11 + 2));
            } else if (pose == POSE_GRAB) {
                af = 0;
                ab = Math.toRadians(245);
            } else {
                af = Math.toRadians(25 + 30 * cr - 55 * armAmt);
                ab = Math.toRadians(215 - 40 * cr + 35 * armAmt);
            }
            if (pose == POSE_GRAB) {
                // Lead hand down to the rail between the feet - the grab.
                float gx = 6f;
                float gy = -9f;
                float dx = gx - shX;
                float dy = gy - shY;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (d > 45f) {
                    gx = shX + dx / d * 45f;
                    gy = shY + dy / d * 45f;
                }
                ik(shX, shY, gx, gy, 23f, true);
                efx = ikX;
                efy = ikY;
                hfx = gx;
                hfy = gy;
            } else {
                efx = shX + 24f * (float) Math.cos(af);
                efy = shY + 24f * (float) Math.sin(af);
                hfx = efx + 22f * (float) Math.cos(af + 0.45);
                hfy = efy + 22f * (float) Math.sin(af + 0.45);
            }
            ebx = shX + 24f * (float) Math.cos(ab);
            eby = shY + 24f * (float) Math.sin(ab);
            hbx = ebx + 22f * (float) Math.cos(ab - 0.4);
            hby = eby + 22f * (float) Math.sin(ab - 0.4);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        // Far side first: back arm, back leg; then the body, the near leg, the head, the near arm.
        limb(c, shX, shY, ebx, eby, 9f, SKIN_SHADE);
        limb(c, ebx, eby, hbx, hby, 8f, SKIN_SHADE);
        limb(c, hipX, hipY, kbx, kby, 13f, mix(shorts, 0xFF000000, 0.25f));
        limb(c, kbx, kby, bfx, bfy, 11f, SKIN_SHADE);
        limb(c, bfx - 5f, bfy, bfx + 8f, bfy, 6f, SKIN_SHADE);
        limb(c, hipX, hipY, shX, shY, 21f, vest);
        paint.setStrokeWidth(4f);
        paint.setColor(0x55FFFFFF);                       // lit edge of the vest, sun ahead
        c.drawLine(hipX + 6f, hipY - 3f, shX + 5f, shY + 3f, paint);
        limb(c, hipX, hipY, kfx, kfy, 13f, shorts);
        limb(c, kfx, kfy, ffx, ffy, 11f, SKIN);
        limb(c, ffx - 5f, ffy, ffx + 8f, ffy, 6f, SKIN);
        drawHead(c, hdX, hdY);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        limb(c, shX, shY, efx, efy, 9f, SKIN);
        limb(c, efx, efy, hfx, hfy, 8f, SKIN);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(OUTLINE);
        c.drawCircle(hfx, hfy, 6.5f, paint);
        c.drawCircle(hbx, hby, 6f, paint);
        paint.setColor(SKIN);
        c.drawCircle(hfx, hfy, 4.6f, paint);
        paint.setColor(SKIN_SHADE);
        c.drawCircle(hbx, hby, 4.2f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        c.restore();
    }

    private void stat(Canvas c, float x, float y, String value, String caption) {
        bold(c, value, x, y - dp(12f), 15f, TEXT, Paint.Align.CENTER);
        label(c, caption, x, y + dp(2f), 8.5f, FAINT, Paint.Align.CENTER);
    }
}
