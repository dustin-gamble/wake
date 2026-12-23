package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.view.MotionEvent;

/**
 * Zombie Run: a horde chases you at a pace you choose. Hold above it or get eaten.
 *
 * <p>The horde creeps faster every minute and surges every so often, so you cannot settle. A
 * safe house every 500 m makes them fall back - a rest interval you have to earn by reaching it.
 * The gap is the game: it sits huge in the middle and every stroke moves it.
 *
 * <p>3.19.2, on the rower's direction ("funny speak boxes"): the horde talks. Every few seconds a
 * zombie says something that fits the moment - lurching at the start, closing in, surging, sulking at
 * a safe house, gloating when it has you - and when you are well clear, you answer back. Figures are
 * drawn twice the size they first shipped, which on the tablet were barely readable.
 *
 * <p>The five upgrades the rower approved:
 * <ul>
 * <li><b>Zombie types.</b> Runners break out of the pack in a dash that scales with how far ahead
 * you are, then tire and drop back. A brute sits in the pack, winds up with a roar you can see
 * coming, then charges. Either one reaching you is a grab, so the real distance is the gap to the
 * nearest zombie, not to the pack.</li>
 * <li><b>Safe houses</b> every 500 m now also take in the survivors you are escorting (the SAVED
 * score) and hand you a flare.</li>
 * <li><b>Flares</b>, earned three hard strokes at a time (per-stroke power from the pulse meter,
 * three quarters of the way up the rower's own profile from low to high watts). Tap FLARE, or one fires itself when you are
 * grabbed: the horde is pushed back, stunned, and the runners and brute flee.</li>
 * <li><b>Night mode</b> (the NIGHT button): black except your torch beam and the lights of safe
 * houses and survivors, with fog rolling through. The torch glances back at the horde when
 * something is closing, and in the dark you see them by their eyes.</li>
 * <li><b>Survivors</b> wait on wrecked cars along the route. Reach one with the nearest zombie at
 * least 12 m back and they join you; closer than that and they hide. They run behind you, so the
 * horde reaches them first - lose one and the horde stops for them, lose none and deliver them to
 * the next safe house.</li>
 * </ul>
 *
 * <p>3.23.0, the five the rower approved next - the run is now a campaign rather than an endless
 * treadmill:
 * <ul>
 * <li><b>Waves that escalate into a final chase.</b> A district is four 500 m waves, each ending at
 * a safe house; every wave the horde is faster and the brute, the runners and the surges come round
 * sooner. Clearing the fourth opens the <b>FINAL CHASE</b>: no more safe houses, the horde winding
 * up to a third faster again over 700 m, with a helicopter at the end of it. Reach the chopper and
 * the district is cleared and the next one starts, harder.</li>
 * <li><b>Supply drops that need a sprint.</b> A crate comes down on a parachute ahead of you with a
 * countdown on it: the distance is set so reaching it in time needs the pace 85% of the way up your
 * own profile, so it is a genuine sprint, not a jog. Flares, planks or a medkit inside. Miss it and
 * the horde takes it and surges.</li>
 * <li><b>Barricades.</b> Every stroke inside a safe house nails up a plank (a hard one puts up two,
 * and planks from a supply drop go up the moment you arrive). When the rest ends the wall stands
 * where you left it, and the horde has to smash through it - about 0.7 s a plank - while you row
 * away. That turns the rest into work with something at stake.</li>
 * <li><b>The limp.</b> Being caught no longer ends the run the first time: they take a bite, you are
 * shoved clear, and you run wounded - slower against the horde, with a visible limp and blood on
 * the road. Only <b>steady</b> rowing inside your own range closes it up; sprinting or stopping
 * stalls the recovery. Get caught again while still limping and it is over.</li>
 * <li><b>The district map</b>, kept between sessions as {@code zrun.district}: eight districts, the
 * cleared ones flagged, the one you are in lit up with your marker crawling along it. Shown before
 * the first stroke, whenever a district falls, and on the MAP button.</li>
 * </ul>
 */
final class ZombieRunGame extends GameView {

    private enum Phase { READY, RUNNING, CAUGHT }

    private static final float START_GAP = 40f;
    private static final float MAX_GAP = 140f;
    private static final int SAFE_EVERY = 500;
    private static final double SAFE_SECONDS = 15;

    /** Nearest zombie must be at least this far back for a survivor to dare run to you. */
    private static final double RESCUE_CLEAR = 12;
    /** Metres between survivors running behind you. */
    private static final double SURV_SPACING = 1.8;
    private static final int MAX_GROUP = 4;
    private static final int MAX_FLARES = 3;
    private static final int PIPS_PER_FLARE = 3;
    private static final double FLARE_PUSH = 16;
    private static final double FLARE_STUN = 3.0;
    private static final double FLARE_FLIGHT = 0.45;
    /** Pb key: most survivors delivered to safe houses in one run. Not "zombie." - that prefix is a pace. */
    static final String SAVED_KEY = "zrun.saved";
    /** Pb key: districts cleared for good, counted across every session. The map is drawn from it. */
    static final String DISTRICT_KEY = "zrun.district";
    /** Pb key: most waves survived in one run. */
    static final String WAVE_KEY = "zrun.wave";

    /* Waves, the final chase and the districts they belong to. */
    private static final int WAVES_PER_DISTRICT = 4;
    private static final double FINAL_METRES = 700;
    private static final String[] DISTRICTS = {"RIVERSIDE", "OLD TOWN", "THE DOCKS", "MILL ROW",
            "NORTHGATE", "THE STACKS", "GREENWAY", "HARBOUR END"};

    /* Supply drops. */
    /** Seconds you get to cover the drop's distance; the distance is set from your own sprint pace. */
    private static final double DROP_WINDOW = 14.0;
    private static final int LOOT_FLARES = 0;
    private static final int LOOT_PLANKS = 1;
    private static final int LOOT_MEDKIT = 2;

    /* Barricades. */
    private static final int MAX_PLANKS = 14;
    private static final double SEC_PER_PLANK = 0.7;

    /* The limp. */
    private static final double LIMP_RECOVER = 22.0;
    /**
     * Ground a full wound costs you, as a fraction of the horde's base speed.
     *
     * <p>Deliberately not a fraction of <i>your</i> speed: at the gentlest horde pace (2:25 /500 =
     * 3.45 m/s) this rower's typical 3.85 m/s leaves a margin of 0.4 m/s, and taking 30% off your own
     * speed would remove it several times over - a bite would have been an unescapable death spiral
     * rather than a handicap. Taken off the horde's pace instead it scales with the difficulty chosen
     * and a harder pull always covers it; the cost is that a harder pull is not steady, so it does
     * not heal.
     */
    private static final double LIMP_COST = 0.08;
    /** Caught again with the leg this bad and the run is over. */
    private static final double LIMP_FATAL = 0.30;

    /* Figure kinds for drawFigure. */
    private static final int K_YOU = 0;
    private static final int K_SURVIVOR = 1;
    private static final int K_WALKER = 2;
    private static final int K_RUNNER = 3;
    private static final int K_BRUTE = 4;

    /* Who is speaking: -1 you, 0-5 a walker, and these. */
    private static final int WHO_YOU = -1;
    private static final int WHO_BRUTE = 10;
    private static final int WHO_RUNNER = 20;
    private static final int WHO_GROUP = 30;
    private static final int WHO_WAITING = 40;

    private static final int WALKERS = 6;
    private static final int RUNNER_SLOTS = 2;

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private float hordePaceSec = 150f;    // 2:30 /500
    private Phase phase = Phase.READY;
    private double gap;
    /** Seconds spent in the horde's grip; it ends the run only once this runs out. */
    private double grabbedSeconds;
    private static final double GRAB_LIMIT = 6.0;
    private double runStartMeters;
    private double runStartSeconds;
    private double nextSurgeAt;
    private double surgeUntil;
    private double safeUntil;
    private double nextSafeHouse = SAFE_EVERY;
    private double creep;

    /* Waves and districts. */
    private int wave = 1;
    private int wavesCleared;
    private double districtStart;
    private boolean finalChase;
    private double evacAt;
    private int districtsCleared;
    /** World metres of the haven you are resting at, and whether it is the evac rather than a house. */
    private double havenWorld = -1;
    private boolean havenIsEvac;
    private boolean prevSafe;
    private double clearedAt = -10;
    private float confettiAccum;

    /* Supply drops. */
    private boolean dropActive;
    private double dropAt;
    private double dropDeadline;
    private double dropSpawnedAt;
    private double nextDropAt;
    private int dropLoot;
    private int plankStock;
    private double dropGoneAt = -10;
    private float dropSmokeAccum;

    /* Barricade: planks nailed up in the safe house, then a wall the horde has to smash. */
    private int barricadePlanks;
    private double barricadeWorld = -1;
    private double barricadeHp;
    private double barricadeHitAt = -10;
    private double hammerAt = -10;
    private boolean wallHolding;

    /* The limp. */
    private double limp;
    private int steadyState;   // 0 not rowing / too slow, 1 steady, 2 thrashing
    private double woundedAt = -10;
    private float bloodAccum;

    /* District map overlay. */
    private boolean mapShown;
    private double mapAutoHideAt;
    private float mapL, mapT, mapR, mapB;
    private final Fx.Shake shake = new Fx.Shake();
    private final Fx.Particles dust = new Fx.Particles();
    private final Fx.Particles sparks = new Fx.Particles();
    private float dustAccum;
    private boolean caughtFx;

    /* Brute: 0 in the pack, 1 winding up, 2 charging, 3 lumbering back. */
    private int bruteState;
    private double bruteLead;
    private double bruteUntil;
    private double bruteBoost;
    private double nextBruteAt;

    /* Runners: 0 off, 1 dashing, 2 tired and dropping back, 3 fleeing a flare. */
    private final int[] runState = new int[RUNNER_SLOTS];
    private final double[] runLead = new double[RUNNER_SLOTS];
    private final double[] runUntil = new double[RUNNER_SLOTS];
    private final double[] runBoost = new double[RUNNER_SLOTS];
    private double nextRunnerAt;

    /* Flares. */
    private int flares;
    private int chargePips;
    private double flareFiredAt = -10;
    private float flareFromX;
    private float flareToX;
    /** Set on firing, consumed by the next frame: a tap fires between frames, so aim by flag, not by time. */
    private boolean flareAimPending;
    private double pushLeft;
    private double stunUntil;
    private double hardStrokeAt = -10;
    private int lastMeterStroke = -1;
    private boolean meterPowered;
    private int peakWatts;
    /** The counter fallback already judged a stroke in this status; the meter's first stroke is that one. */
    private boolean judgedByCounter;

    /* Night. */
    private boolean night;
    private float lookBack;

    /* Survivors: one waiting ahead, up to four running with you. */
    private static final String[] NAMES = {"MAYA", "DEV", "ROSA", "OTTO", "JUNE", "SAM", "KOFI", "LENA", "IVY", "BEN"};
    private static final int[] SHIRTS = {0xFF6F8CFF, 0xFFE0A33A, 0xFFB86FE0, 0xFF4FB86A, 0xFFE06F9A, 0xFF4FC3E0};
    private double survivorAt;
    private int survivorName;
    private int survivorShirt;
    private int nameCursor;
    private int groupCount;
    private final int[] groupName = new int[MAX_GROUP];
    private final int[] groupShirt = new int[MAX_GROUP];
    private int savedThisRun;

    /* Zombie eyes recorded while drawing, redrawn glowing over the dark in night mode. */
    private final float[] eyeX = new float[32];
    private final float[] eyeY = new float[32];
    private int eyeCount;

    /* Screen x of the crate and the wall, or -1: night mode has to cut light holes for them. */
    private float nightDropX = -1;
    private float nightDropY;
    private float nightWallX = -1;

    /* On-canvas buttons (no header chips can be added from here). */
    private float nightL, nightT, nightR, nightB;
    private float flareL, flareT, flareR, flareB;

    /* Speech bubbles. */
    // 3.19.6: 2.0 left the runner and horde as specks on the tablet's 1920-wide screen.
    private static final float FIGURE_SCALE = 3.2f;
    private static final String[] LINES_START = {"Is he... rowing?", "Lunch is getting away!", "Walk faster, Gary!", "Fresh legs!"};
    private static final String[] LINES_CHASE = {"BRAAAINS", "Mmm, cardio-flavoured", "We never skip leg day", "Wait up!", "Is that a rowing machine?"};
    private static final String[] LINES_CLOSE = {"Just a little nibble!", "Almost... there...", "I can smell the sweat!", "So close!", "Nom nom nom?"};
    private static final String[] LINES_SURGE = {"CARDIO DAY!", "CHAAARGE!", "Sprint intervals!", "Faster, team!"};
    private static final String[] LINES_SAFE = {"Aww, not the safe house", "We'll wait. We have time.", "No fair!", "Snack break over there?"};
    private static final String[] LINES_GRABBED = {"Hold still, snack!", "Gotcha!", "Dinner is served!", "Don't wriggle!"};
    private static final String[] LINES_FAR = {"Slow down!", "No fair, you have a boat!", "My legs fell off", "Are we there yet?", "I need a nap"};
    private static final String[] LINES_YOU = {"Not today!", "Catch me if you can!", "Row, row, row your... bye!", "Is that all you've got?"};
    private static final String[] LINES_BRUTE = {"HNNNNGH!", "BRUTE... SMASH... BOAT!", "Me go FAST now", "Out of my way, Gary!"};
    private static final String[] LINES_RUNNER = {"I used to do marathons!", "Zoom zoom!", "Can't stop, won't stop!", "Personal best incoming!"};
    private static final String[] LINES_TIRED = {"Stitch... stitch...", "Need... a... sit down", "Carry me, Gary"};
    private static final String[] LINES_FLARE = {"MY EYES!", "Too bright! Too bright!", "Who turned on the sun?", "Aaah, fireworks!"};
    private static final String[] LINES_HELP = {"HELP! Over here!", "Wait for me!", "Don't leave me!"};
    private static final String[] LINES_RESCUED = {"You came back for me!", "Thank you! Go go go!", "I can row too, you know", "Don't let them get us!"};
    private static final String[] LINES_GROUP = {"Faster!!", "They're right behind us!", "Keep pulling!", "Is it much further?"};
    private static final String[] LINES_LOST = {"Got one!", "Yoink!", "One for the road!"};
    private static final String[] LINES_HOME = {"We made it!", "Home sweet safe house", "Bolt the door!"};
    private static final String[] LINES_WALL = {"Open UP!", "Who built this?!", "It's load-bearing!", "Gary, fetch the axe"};
    private static final String[] LINES_WALL_DOWN = {"TIMBERRR!", "Door's open!", "We're in!"};
    private static final String[] LINES_DROP = {"Supplies! GO!", "That crate is ours!", "Sprint for it!"};
    private static final String[] LINES_WAVE = {"MORE OF US NOW", "Wave two, baby!", "We brought friends"};
    private static final String[] LINES_FINAL = {"NO MORE HIDING", "LAST ONE TO THE CHOPPER", "ALL OF US. NOW."};
    private static final String[] LINES_WOUND = {"Tastes like cardio", "Got a bite!", "He's limping now..."};
    private final java.util.Random chatter = new java.util.Random();
    private String bubble = "";
    private int bubbleWho;
    private double bubbleUntil;
    private double nextBubbleAt;
    private boolean wasSurging;
    private boolean wasSafe;
    private boolean wasGrabbed;
    private float spkX;
    private float spkY;

    /* Scenery that moves on its own, so the night is never still. */
    private final float[] batX = new float[5];
    private final float[] batY = new float[5];
    private final float[] batSpeed = new float[5];
    private double lightningAt = -10;
    private double nextLightning;
    private int bestMilestone;
    private String popup = "";
    private int popupColour = ACCENT;
    private double popupUntil;
    private final Fx.Particles smoke = new Fx.Particles();
    private float smokeAccum;

    /* Sky gradient, rebuilt only when its colour step or the height changes. */
    private LinearGradient skyShader;
    private int skyShaderTop;
    private float skyShaderH;

    /*
     * 3.25.0 graphics pass. Everything below is built once per view size in ensureScene() and only
     * read in the frame loop: shapes are cached Paths drawn through a canvas transform, gradients are
     * cached shaders, and nothing in render() allocates.
     */
    /** Limbs, rails and grass: round-capped strokes. Kept off {@code paint} so its style never leaks. */
    private final Paint limb = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Shader fills (fog, moon, heads, ground). Colour is set to opaque white before every use. */
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Additive light: the torch beam brightens whatever it falls on rather than painting over it. */
    private final Paint light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float sceneW = -1;
    private float sceneH = -1;
    private static final int STARS = 90;
    private final float[] starX = new float[STARS];
    private final float[] starY = new float[STARS];
    private final float[] starR = new float[STARS];
    private final int[] starA = new int[STARS];
    private int starCount;
    private final Path[] treeShape = new Path[3];
    private final Path[] stoneShape = new Path[4];
    private final Path[] torsoShape = new Path[5];
    private final RadialGradient[] headShader = new RadialGradient[5];
    private final Path beamCone = new Path();
    private final Path beamCore = new Path();
    private final Path batPath = new Path();
    private RadialGradient fogShader;
    private RadialGradient moonShader;
    private RadialGradient poolShader;
    private LinearGradient groundShader;
    private LinearGradient pathShader;
    private LinearGradient bottomShader;
    private LinearGradient beamShader;
    private LinearGradient beamCoreShader;
    private LinearGradient glossShader;
    private float fogR;
    private float poolR;
    private float beamLen;
    private static final double BEAM_SPREAD = 0.26;
    private static final float GLOSS_UNIT = 100f;
    /* Distance each part of the horde has walked, so their legs move with their own pace, not yours. */
    private float walkStride;
    private float bruteStride;
    private final float[] runStride = new float[RUNNER_SLOTS];
    /* Where your headlamp is this frame: the beam and the night's light hole start from it. */
    private float lampX = -1;
    private float lampY;
    /* Props are drawn at the figures' scale (they were half their size beside the 3.2x figures). */
    private static final float HOUSE_K = 2.1f;
    private static final float WALL_K = 1.6f;
    private static final float CAR_K = 2.0f;
    private static final float CHOPPER_K = 1.5f;
    private static final float CRATE_K = 1.35f;


    /*
     * 3.26.0 animation pass. A camera that frames you AND the horde with the gap between you on
     * screen, a runner driven by the rower's own stroke, a horde with mass, and hits that land.
     * All of it is visual: nothing below is read by the chase itself.
     */
    /** Where the road sits, as a fraction of the view height (was 0.70; the bottom was empty). */
    private static final float GROUND_K = 0.72f;
    /** Camera zoom, the runner's place in screen pixels, and the gap as shown (eased toward the real one). */
    private float camZ = 1.16f;
    private float camR = -1f;
    private float dispGap = -1f;
    private float threatRate;
    private float lastThreat;
    private boolean haveLastThreat;
    private float roll;
    private float rollV;
    /** Seconds the picture holds still after a big hit. */
    private float hitStop;
    /** 0..1, the drive as the runner feels it; see stepDrive(). */
    private float drive;
    private float prevPhase;
    private boolean wasRising;
    private boolean catchPending;
    private float youStride;
    private float chevPhase;
    private float hordeDustAccum;
    /* Brute moments. */
    private int prevBruteState;
    private double windStart;
    private double windDur = 1;
    private double launchAt = -10;
    private boolean bruteHit;
    private boolean bruteLaunchPending;
    private boolean bruteImpactPending;
    private float bruteFootPrev;
    private float bruteFxAccum;
    /* Event edges. */
    private int prevGroup;
    private int prevWaves;
    private double prevHardAt = -10;
    private boolean prevDropActive;
    private boolean prevWallHolding;
    private double caughtAt = -10;
    private double waveFxAt = -10;
    /** Confetti falls in screen space, outside the camera, so a zoom cannot hide it. */
    private final Fx.Particles confetti = new Fx.Particles();
    /* Shock rings. */
    private static final int RINGS = 10;
    private final float[] ringX = new float[RINGS];
    private final float[] ringY = new float[RINGS];
    private final float[] ringR = new float[RINGS];
    private final float[] ringDur = new float[RINGS];
    private final double[] ringT0 = new double[RINGS];
    private final int[] ringCol = new int[RINGS];
    private final boolean[] ringFlat = new boolean[RINGS];
    private int ringNext;
    /* Per-figure modifiers, set before a drawFigure call and reset after it. */
    private float figSize = 1f;
    private float figSX = 1f;
    private float figSY = 1f;
    private float figRot;
    private float figLean;
    private float figReach;
    private float figDrive;
    private float figShade = 1f;
    private boolean figShield;
    /* The current figure's transform, for mapping the lamp and the eyes out of it. */
    private float figX0;
    private float figY0;
    private float figKX = 1f;
    private float figKY = 1f;
    private float figCos = 1f;
    private float figSin;
    /* The named pack: a front row of five, a darker back row of three, each with its own gait. */
    private static final int PACK = 8;
    private static final float[] PACK_OFF = {6f, 62f, 124f, 186f, 250f, 34f, 96f, 158f};
    private static final int[] PACK_ROW = {0, 0, 0, 0, 0, 1, 1, 1};
    private static final float[] PACK_SIZE = {1.04f, 0.94f, 1.1f, 0.9f, 1.0f, 0.86f, 0.92f, 0.84f};
    private static final float[] PACK_MUL = {1.7f, 1.55f, 1.9f, 1.62f, 1.78f, 1.5f, 1.84f, 1.66f};
    private static final float[] PACK_PHASE = {0f, 1.9f, 3.8f, 5.7f, 1.2f, 2.6f, 4.4f, 0.7f};
    private static final int[] PACK_CLOTH = {0xFFF0655D, 0xFF9A3B32, 0xFF5E6E3A, 0xFF4E5E80, 0xFF8A5E3A,
            0xFF9A3B32, 0xFFF0655D, 0xFF5A4A6A};
    /** Silhouettes in the mass behind the pack. */
    private static final int MASS = 9;

    /*
     * 3.29.0, the tablet's GPU. Measured on the tablet: 21.5 fps, frames 46 ms apart, while
     * render() itself took 2 ms - so the cost was in the renderer (Android 9's HWUI, Skia on GL),
     * not in this code. The scene asked it for things it is slow at:
     *  - big antialiased paths rebuilt every frame (the ridge and hills, 1,900 px wide) and every
     *    dead tree drawn under the camera's ever-changing zoom: the renderer can only draw those by
     *    rasterising an alpha mask on the CPU and uploading it as a texture, for every one of them,
     *    every frame - about a million and a half pixels of software rasterising per frame;
     *  - several hundred tiny scenery draws (railing bars, pebbles, tufts, gravestones), each of
     *    them an op the render thread has to build;
     *  - full-screen blended passes stacked up (the vignette over everything).
     * The static layers are now baked ONCE into bitmaps ("strips") that repeat horizontally and are
     * scrolled at the same parallax: one or two textured quads a layer instead of dozens or hundreds
     * of draws. Trees, bats and the gap chevrons are bitmaps too. Nothing that moves, animates or
     * is read by the chase was baked, and every strip was drawn by the very code that used to draw
     * the layer live, so it looks the same - only the random pattern now repeats, every 1,900 px
     * or more of the layer, which at its parallax is tens of metres of rowing.
     */
    /**
     * Bitmap pixels per pre-zoom pixel. The camera zooms 1.16x at rest, ~1.46x when the horde is
     * close and 1.5x when caught, so bake at 1.5 and the railing and road stay crisp at every zoom.
     * On a dense screen (above 1.5 px per dp) it is lowered, as the detail is in dp, not in pixels.
     */
    private static final float STRIP_S = 1.5f;
    private float stripS = STRIP_S;
    /** Textures wider than this are split; old mobile GPUs cap textures at 2048 or 4096 px. */
    private static final int STRIP_MAX_PX = 2048;
    private static final int L_RIDGE = 0;
    private static final int L_HILLS = 1;
    private static final int L_WOOD = 2;
    private static final int L_GRAVES = 3;
    private static final int L_FENCE = 4;
    private static final int L_LANE0 = 5;   // + lane index, three lanes
    /** Repeats of each hash-driven layer: items per period. */
    private static final int WOOD_N = 8;
    private static final int GRAVE_N = 16;
    private static final int FENCE_BARS = 126;   // a multiple of 9 (gap groups) and 7 (posts)
    private static final int[] LANE_N = {32, 25, 21};

    /** One repeating band of baked scenery: chunks side by side make one period. */
    private static final class Strip {
        Bitmap[] chunks;
        float period;
        float chunkW;
        float top;
        float height;
        boolean alphaOnly;
    }

    private final Strip[] strips = new Strip[L_LANE0 + 3];
    /** Draws baked bitmaps: filtered, never antialiased (a seam between tiles must not blend). */
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF stripDst = new RectF();
    /** Period of the far ridge in pre-zoom pixels: two of its long waves. Set in bakeScenery. */
    private float ridgeP = 3267f;
    /* Dead trees as alpha bitmaps at twice their size, for the near row and the foreground. */
    private static final float TREE_S = 2f;
    private final Bitmap[] treeBmp = new Bitmap[3];
    private final RectF[] treeDst = new RectF[3];
    /* Bats: a sheet of wing poses. Gap chevrons: one sprite each way. */
    private static final int BAT_POSES = 11;
    private Bitmap batSheet;
    private Bitmap chevSheet;
    private final Rect spriteSrc = new Rect();
    private final RectF spriteDst = new RectF();
    /* Night: one clip per light hole, each a shape the renderer can clip analytically. */
    private final Path beamHole = new Path();
    private final Path[] holes = {new Path(), new Path(), new Path(), new Path(), new Path(), new Path()};

    ZombieRunGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        limb.setStyle(Paint.Style.STROKE);
        limb.setStrokeCap(Paint.Cap.ROUND);
        limb.setStrokeJoin(Paint.Join.ROUND);
        // ADD is a plain fixed-function blend (one, one) on the GPU - no layer, no read-back. Kept.
        light.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        // 3.29.0: render() paints every pixel of this view every frame (sky, then the ground), so
        // the base class's flat background was one more full-view fill underneath it for nothing.
        setBackground(null);
    }

    void setHordePace(float secondsPer500) {
        hordePaceSec = secondsPer500;
        phase = Phase.READY;
    }

    float hordePace() {
        return hordePaceSec;
    }

    @Override
    protected void onStart() {
        phase = Phase.READY;
        caughtFx = false;
        gap = START_GAP;
        grabbedSeconds = 0;
        nextSafeHouse = SAFE_EVERY;
        creep = 0;
        // The map is the one thing here that outlives a session.
        districtsCleared = Math.max(0, Math.round(bests.get(DISTRICT_KEY, 0)));
        wave = 1;
        wavesCleared = 0;
        districtStart = 0;
        finalChase = false;
        evacAt = 0;
        havenWorld = -1;
        havenIsEvac = false;
        prevSafe = false;
        clearedAt = -10;
        dropActive = false;
        nextDropAt = 35;
        dropLoot = LOOT_FLARES;
        plankStock = 0;
        dropGoneAt = -10;
        barricadePlanks = 0;
        barricadeWorld = -1;
        barricadeHp = 0;
        barricadeHitAt = -10;
        hammerAt = -10;
        wallHolding = false;
        limp = 0;
        steadyState = 0;
        woundedAt = -10;
        bloodAccum = 0;
        mapShown = true;
        mapAutoHideAt = 0;
        surgeUntil = 0;
        safeUntil = 0;
        bubbleUntil = 0;
        nextBubbleAt = 1.5;
        wasSurging = false;
        wasSafe = false;
        wasGrabbed = false;
        bestMilestone = 0;
        bruteState = 0;
        bruteLead = 0;
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            runState[i] = 0;
            runLead[i] = 0;
        }
        flares = 0;
        chargePips = 0;
        flareFiredAt = -10;
        flareAimPending = false;
        judgedByCounter = false;
        lostFxPending = false;
        // sessionSeconds restarts at 0: stale times from the last run would hold off the lightning.
        lightningAt = -10;
        nextLightning = 0;
        pushLeft = 0;
        stunUntil = 0;
        hardStrokeAt = -10;
        lastMeterStroke = -1;
        meterPowered = false;
        peakWatts = 0;
        lookBack = 0;
        groupCount = 0;
        savedThisRun = 0;
        survivorAt = 180;
        nameCursor = chatter.nextInt(NAMES.length);
        pickSurvivor();
        popupUntil = 0;
        camZ = 1.16f;
        camR = -1f;
        dispGap = -1f;
        threatRate = 0f;
        haveLastThreat = false;
        roll = 0f;
        rollV = 0f;
        hitStop = 0f;
        drive = 0f;
        wasRising = false;
        catchPending = false;
        prevBruteState = 0;
        bruteHit = false;
        bruteLaunchPending = false;
        bruteImpactPending = false;
        launchAt = -10;
        prevGroup = 0;
        prevWaves = 0;
        prevHardAt = hardStrokeAt;
        prevDropActive = false;
        prevWallHolding = false;
        caughtAt = -10;
        waveFxAt = -10;
        for (int i = 0; i < RINGS; i++) {
            ringDur[i] = 0f;
        }
        resetFig();
        java.util.Random r = new java.util.Random();
        for (int i = 0; i < batX.length; i++) {
            batX[i] = r.nextFloat();
            batY[i] = 0.12f + r.nextFloat() * 0.3f;
            batSpeed[i] = 0.03f + r.nextFloat() * 0.05f;
        }
        startView();
    }

    private void pickSurvivor() {
        survivorName = nameCursor;
        nameCursor = (nameCursor + 1) % NAMES.length;
        survivorShirt = SHIRTS[chatter.nextInt(SHIRTS.length)];
    }

    /** Sets the next survivor ahead, clear of the next safe house so the two never stack. */
    private void placeNextSurvivor() {
        double at = survivorAt + 200 + chatter.nextDouble() * 120;
        double house = nextSafeHouse;
        while (at > house) {
            house += SAFE_EVERY;
        }
        if (house - at < 70) {
            at = house + 90;
        } else if (at - (house - SAFE_EVERY) < 70) {
            at = house - SAFE_EVERY + 90;
        }
        survivorAt = at;
        pickSurvivor();
    }

    private void say(String[] lines, int who) {
        bubble = lines[chatter.nextInt(lines.length)];
        bubbleWho = who;
        bubbleUntil = sessionSeconds + 2.8;
        nextBubbleAt = sessionSeconds + 4.0 + chatter.nextDouble() * 3.0;
    }

    private void pop(String text, int colour) {
        popup = text;
        popupColour = colour;
        popupUntil = sessionSeconds + 2.0;
    }

    /** Picks a line for the moment and who says it. Surges, safe houses and grabs speak at once. */
    private void chatter(double threat) {
        boolean surge = surging() && phase == Phase.RUNNING;
        boolean inSafe = safe();
        boolean grabbed = grabbedSeconds > 0;
        boolean event = (surge && !wasSurging) || (inSafe && !wasSafe) || (grabbed && !wasGrabbed);
        wasSurging = surge;
        wasSafe = inSafe;
        wasGrabbed = grabbed;
        if (!event && sessionSeconds < nextBubbleAt) {
            return;
        }
        String[] lines;
        int who = chatter.nextInt(WALKERS);
        if (phase == Phase.CAUGHT) {
            return;
        } else if (grabbed) {
            lines = LINES_GRABBED;
        } else if (surge) {
            lines = LINES_SURGE;
        } else if (inSafe) {
            lines = LINES_SAFE;
        } else if (phase == Phase.READY) {
            lines = LINES_START;
        } else if (threat < 14) {
            lines = LINES_CLOSE;
        } else if (groupCount > 0 && chatter.nextInt(3) == 0) {
            lines = LINES_GROUP;
            who = WHO_GROUP + chatter.nextInt(groupCount);
        } else if (threat > 60 && chatter.nextInt(3) == 0) {
            lines = LINES_YOU;
            who = WHO_YOU;
        } else if (threat > 60) {
            lines = LINES_FAR;
        } else {
            lines = LINES_CHASE;
        }
        say(lines, who);
    }

    /** A comic speech bubble with a tail, pointing down at the speaker's head. */
    private void drawBubble(Canvas c, float headX, float headY, float w) {
        double left = bubbleUntil - sessionSeconds;
        if (left <= 0 || bubble.isEmpty()) {
            return;
        }
        // 3.26.0 round 2: no alpha fade. Half-faded, the white fill over the night sky read as an
        // empty grey slab while the dark words vanished into it, and the characters showed through.
        // The bubble is opaque whenever it is drawn and pops in by scale instead (never below 1x).
        float alpha = 1f;
        double age = 2.8 - left;
        float pop = age < 0.18 ? 1f + 0.3f * (float) Math.pow(1 - age / 0.18, 3) : 1f;
        // Measured at the size bold() draws it: at the raw 15dp the text ran out of its own bubble.
        textPaint.setTextSize(dp(textDp(15f)));
        float tw = textPaint.measureText(bubble);
        float padX = dp(14f);
        float bh = dp(38f);
        float bx = Math.max(dp(10f), Math.min(w - tw - padX * 2 - dp(10f), headX - tw / 2f - padX));
        float by = Math.max(dp(4f), headY - dp(22f) - bh);
        float br = bx + tw + padX * 2;
        float tailX = Math.max(bx + dp(16f), Math.min(br - dp(16f), headX));
        // 3.29.0: the body is a plain rounded rect and the tail its own small triangle. As one
        // combined path (rounded rect plus tail) it was a shape the renderer could only draw by
        // rasterising it on the CPU - twice a frame, shadow and fill. The tail tucks 1dp under the
        // body so no seam shows where they meet; it starts on the straight bottom edge, clear of
        // the corners (tailX is kept 16dp from each end, the tail is 9dp either side).
        path.rewind();
        path.moveTo(tailX - dp(9f), by + bh - dp(1f));
        path.lineTo(headX, headY - dp(6f));
        path.lineTo(tailX + dp(9f), by + bh - dp(1f));
        path.close();
        c.save();
        c.scale(pop, pop, headX, headY);
        c.save();
        c.translate(dp(3f), dp(4f));
        paint.setColor(0x000000 | ((int) (90 * alpha) << 24));
        c.drawRoundRect(bx, by, br, by + bh, dp(16f), dp(16f), paint);
        c.drawPath(path, paint);
        c.restore();
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha((int) (240 * alpha));
        c.drawRoundRect(bx, by, br, by + bh, dp(16f), dp(16f), paint);
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(bubbleWho == WHO_YOU ? 0xFF35D0BA : bubbleWho >= WHO_GROUP ? 0xFF8FB4FF : 0xFFB0453A);
        paint.setAlpha((int) (220 * alpha));
        c.drawRoundRect(bx, by, br, by + bh, dp(16f), dp(16f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        int textColour = bubbleWho == WHO_YOU ? 0xFF0E6E60
                : bubbleWho >= WHO_GROUP ? 0xFF1E3A8A : 0xFF3A1010;
        bold(c, bubble, bx + padX + tw / 2f, by + bh * 0.68f, 15f,
                (((int) (255 * alpha)) << 24) | (textColour & 0x00FFFFFF), Paint.Align.CENTER);
        c.restore();
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (phase == Phase.READY && driving && boat.value() > 0.3f) {
            phase = Phase.RUNNING;
            mapShown = false;
            runStartMeters = sessionMeters;
            runStartSeconds = sessionSeconds;
            nextSurgeAt = sessionSeconds + 40;
            nextBruteAt = sessionSeconds + 30;
            nextRunnerAt = sessionSeconds + 50;
        }
        // Peak power is read here, never in onStroke (which fires ~1 s late, after power collapses).
        peakWatts = Math.max(peakWatts, s.watts);
        PulseMeter.Stroke st = s.meter.lastStroke;
        if (st != null && st.index != lastMeterStroke) {
            boolean first = lastMeterStroke < 0;
            lastMeterStroke = st.index;
            if (!first && !Double.isNaN(st.averagePowerW)) {
                // The pulse meter judges each stroke on its own, the moment it ends.
                boolean handover = !meterPowered && judgedByCounter;
                meterPowered = true;
                if (!handover) {
                    judgeStroke(st.averagePowerW);
                }
            }
        }
        judgedByCounter = false;
    }

    @Override
    protected void onStroke(int watts) {
        // Fallback before the meter has measured a coast: the peak reading since the last stroke.
        if (!meterPowered) {
            judgeStroke(peakWatts);
            judgedByCounter = true;
        }
        peakWatts = 0;
    }

    /** A hard stroke: three quarters of the way from the rower's typical watts toward their high (p90) watts. */
    private double hardWatts() {
        return profile.wattsAt(0.75);
    }

    private void judgeStroke(double watts) {
        if (phase != Phase.RUNNING) {
            return;
        }
        boolean hard = watts >= hardWatts();
        // Inside a safe house every stroke is a plank on the door; a hard one is two.
        if (safe() && barricadePlanks < MAX_PLANKS) {
            barricadePlanks = Math.min(MAX_PLANKS, barricadePlanks + (hard ? 2 : 1));
            hammerAt = sessionSeconds;
            if (barricadePlanks >= MAX_PLANKS) {
                pop("WALL FULL - " + MAX_PLANKS + " PLANKS", ACCENT);
            }
        }
        if (!hard) {
            return;
        }
        hardStrokeAt = sessionSeconds;
        if (flares >= MAX_FLARES) {
            chargePips = PIPS_PER_FLARE;
            return;
        }
        chargePips++;
        if (chargePips >= PIPS_PER_FLARE) {
            chargePips = 0;
            flares++;
            pop("FLARE READY", 0xFFFF7A4D);
        }
    }

    private void fireFlare() {
        if (flares <= 0 || phase != Phase.RUNNING) {
            return;
        }
        flares--;
        if (chargePips >= PIPS_PER_FLARE) {
            // Hard strokes banked while the pouch was full become the replacement flare.
            chargePips = 0;
            flares++;
        }
        flareFiredAt = sessionSeconds;
        flareAimPending = true;
        pushLeft += FLARE_PUSH;
        stunUntil = sessionSeconds + FLARE_STUN;
        grabbedSeconds = 0;
        scatterSpecials();
        shake.kick(dp(8f));
        say(LINES_FLARE, chatter.nextInt(WALKERS));
    }

    /** Runners flee back into the pack and the brute abandons its charge. */
    private void scatterSpecials() {
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            if (runState[i] != 0) {
                runState[i] = 3;
            }
        }
        if (bruteState == 1 || bruteState == 2) {
            bruteState = 3;
            nextBruteAt = sessionSeconds + (35 + chatter.nextDouble() * 20) * spawnScale();
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN && page.covers()) {
            page.hudNow();
        }
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            float x = e.getX();
            float y = e.getY();
            if (x >= mapL && x <= mapR && y >= mapT && y <= mapB) {
                mapShown = !mapShown;
                mapAutoHideAt = 0;
                return true;
            }
            if (mapShown) {
                // The map is a full panel: anywhere else puts it away rather than firing a flare.
                mapShown = false;
                mapAutoHideAt = 0;
                return true;
            }
            if (x >= nightL && x <= nightR && y >= nightT && y <= nightB) {
                night = !night;
                return true;
            }
            if (phase == Phase.RUNNING && x >= flareL && x <= flareR && y >= flareT && y <= flareB) {
                if (flares > 0) {
                    fireFlare();
                } else {
                    pop("NO FLARES - PULL HARD", WARN);
                }
                return true;
            }
            if (phase == Phase.CAUGHT) {
                start();
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private double runMeters() {
        return phase == Phase.READY ? 0 : sessionMeters - runStartMeters;
    }

    private boolean surging() {
        return sessionSeconds < surgeUntil;
    }

    private boolean safe() {
        return sessionSeconds < safeUntil;
    }

    private boolean stunned() {
        return sessionSeconds < stunUntil;
    }

    /**
     * Horde speed: base pace, +0.5% per minute of creep, the wave and district escalation, the final
     * chase's ramp, +30% in a surge, stunned by a flare, stopped at a safe house.
     */
    private float hordeSpeed() {
        if (safe()) {
            return 0f;
        }
        float base = 500f / hordePaceSec;
        return base * (float) (1 + creep) * (float) waveMul()
                * (surging() ? 1.3f : 1f) * (stunned() ? 0.4f : 1f);
    }

    /** What the wave, the districts already cleared and the final chase add to the horde's speed. */
    private double waveMul() {
        double m = 1 + 0.05 * (wave - 1) + Math.min(0.24, 0.08 * districtsCleared);
        if (finalChase) {
            m *= 1 + 0.20 * finalProgress();
        }
        return m;
    }

    /** 0 at the start of the final chase, 1 at the chopper. */
    private double finalProgress() {
        if (!finalChase) {
            return 0;
        }
        double from = districtStart + WAVES_PER_DISTRICT * SAFE_EVERY;
        return Math.max(0, Math.min(1, (runMeters() - from) / FINAL_METRES));
    }

    /** How much sooner the brute, the runners and the surges come round as the waves stack up. */
    private double spawnScale() {
        double s = 1 - 0.12 * (wave - 1) - Math.min(0.18, 0.06 * districtsCleared);
        if (finalChase) {
            s *= 0.55;
        }
        return Math.max(0.35, s);
    }

    /** Seconds between surges before the wave shortens them, and between strikes of lightning in one. */
    private double surgeWait() {
        return 45 + Math.random() * 30;
    }

    private double strikeWait() {
        return 2.5 + Math.random() * 3;
    }

    /** A survivor calls out once you are close enough to see them. In metres since 3.40: it was in screen pixels. */
    private void cryForHelp() {
        double ahead = survivorAt - runMeters();
        if (phase == Phase.RUNNING && ahead > 1.3 && ahead < 32
                && bubbleUntil < sessionSeconds && sessionSeconds >= nextBubbleAt - 1.5) {
            say(LINES_HELP, WHO_WAITING);
        }
    }

    /** Your speed as the chase sees it: the wound costs you ground against the horde's own pace. */
    private float chaseSpeed(float speed) {
        return Math.max(0f, speed - (float) (LIMP_COST * limp * (500.0 / hordePaceSec)));
    }

    /** True while nothing can break out of the pack: resting in a safe house, or stuck at a wall. */
    private boolean held() {
        return safe() || wallHolding;
    }

    private String districtName() {
        return districtName(0);
    }

    /** How far the brute or a runner has broken out ahead of the pack, metres. */
    private double maxLead() {
        double lead = bruteLead;
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            if (runState[i] != 0) {
                lead = Math.max(lead, runLead[i]);
            }
        }
        return lead;
    }

    /** Distance from you to the nearest zombie. */
    private double threat() {
        return gap - maxLead();
    }

    private boolean runnerDashing() {
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            if (runState[i] == 1) {
                return true;
            }
        }
        return false;
    }

    private void stepSpecials(float dt, float hs) {
        double t = sessionSeconds;
        // Brute.
        if (bruteState == 0 && !held() && t >= nextBruteAt) {
            bruteState = 1;
            bruteUntil = t + 1.4 + 1.1 * spawnScale();
            say(LINES_BRUTE, WHO_BRUTE);
        } else if (bruteState == 1) {
            shake.kick(dp(2f));
            if (held()) {
                bruteState = 3;
            } else if (t >= bruteUntil) {
                bruteState = 2;
                bruteUntil = t + 4;
                // A charge that closes further the further ahead you are, so a banked lead still has to be defended.
                bruteBoost = (2.4 + gap * 0.02) * waveMul();
            }
        } else if (bruteState == 2) {
            bruteLead += bruteBoost * dt;
            if (t >= bruteUntil || held()) {
                bruteState = 3;
            }
        } else if (bruteState == 3) {
            bruteLead -= 1.5 * dt;
            if (bruteLead <= 0) {
                bruteLead = 0;
                bruteState = 0;
                if (nextBruteAt <= t) {
                    nextBruteAt = t + (35 + chatter.nextDouble() * 20) * spawnScale();
                }
            }
        }
        // Runners.
        if (!held() && t >= nextRunnerAt) {
            for (int i = 0; i < RUNNER_SLOTS; i++) {
                if (runState[i] == 0) {
                    runState[i] = 1;
                    runLead[i] = 0;
                    runUntil[i] = t + 9;
                    runBoost[i] = (1.6 + gap * 0.03) * waveMul();
                    say(LINES_RUNNER, WHO_RUNNER + i);
                    break;
                }
            }
            nextRunnerAt = t + (30 + chatter.nextDouble() * 15) * spawnScale();
        }
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            if (runState[i] == 1) {
                runLead[i] += runBoost[i] * dt;
                if (t >= runUntil[i] || held()) {
                    runState[i] = 2;
                    if (bubbleUntil < t) {
                        say(LINES_TIRED, WHO_RUNNER + i);
                    }
                }
            } else if (runState[i] == 2 || runState[i] == 3) {
                double back = runState[i] == 3 ? 6.0 : Math.max(0.8, 0.25 * hs);
                runLead[i] -= back * dt;
                if (runLead[i] <= 0) {
                    runLead[i] = 0;
                    runState[i] = 0;
                }
            }
        }
        // Nobody passes you: a zombie that reaches you stops at you.
        double cap = Math.max(0, gap);
        bruteLead = Math.min(bruteLead, cap);
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            runLead[i] = Math.min(runLead[i], cap);
        }
    }

    /** Out-rowed: whoever broke out and caught you is knocked back and gives up the chase. */
    private void shoveSpecialsBack(double maxLead) {
        double limit = Math.max(0, maxLead);
        if (bruteLead > limit) {
            bruteLead = limit;
            if (bruteState == 1 || bruteState == 2) {
                bruteState = 3;
                nextBruteAt = sessionSeconds + (35 + chatter.nextDouble() * 20) * spawnScale();
            }
        }
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            if (runState[i] != 0 && runLead[i] > limit) {
                runLead[i] = limit;
                if (runState[i] == 1) {
                    runState[i] = 2;
                }
            }
        }
    }

    private void loseSurvivor() {
        groupCount--;
        int name = groupName[groupCount];
        pop(NAMES[name] + " WAS GRABBED", BAD);
        gap += 8;   // more than a full group's spacing, so one grab never cascades into the next
        stunUntil = Math.max(stunUntil, sessionSeconds + 2.5);
        scatterSpecials();
        shake.kick(dp(9f));
        say(LINES_LOST, chatter.nextInt(WALKERS));
        lostFxPending = true;
    }

    private boolean lostFxPending;
    private boolean woundFxPending;

    private void reachSafeHouse() {
        safeUntil = sessionSeconds + SAFE_SECONDS;
        havenWorld = nextSafeHouse;
        havenIsEvac = false;
        nextSafeHouse += SAFE_EVERY;
        boolean restock = flares < MAX_FLARES;
        if (restock) {
            flares++;
        }
        // Planks carried from a supply drop go up the moment you get through the door.
        barricadePlanks = Math.min(MAX_PLANKS, plankStock);
        plankStock = 0;
        wavesCleared++;
        bests.recordHighest(WAVE_KEY, wavesCleared);
        deliverSurvivors();
        wave++;
        if (wave > WAVES_PER_DISTRICT) {
            // The last house of the district: the rest you get is the calm before the final chase.
            finalChase = true;
            evacAt = districtStart + WAVES_PER_DISTRICT * SAFE_EVERY + FINAL_METRES;
            // Every flare they can carry: modelled out, a typical row reaches the chopper only by
            // spending them, so sending you into the last 700 m empty-handed would settle it early.
            flares = MAX_FLARES;
            chargePips = 0;
            pop("WAVE " + WAVES_PER_DISTRICT + " CLEARED  ·  FINAL CHASE  ·  FLARES FULL", 0xFFFF7A4D);
            say(LINES_FINAL, WHO_BRUTE);
        } else {
            pop("WAVE " + (wave - 1) + " CLEARED  ·  BUILD THE WALL", ACCENT);
            say(LINES_WAVE, chatter.nextInt(WALKERS));
        }
    }

    /** Hands the group over at a haven and banks the record. */
    private void deliverSurvivors() {
        if (groupCount <= 0) {
            return;
        }
        savedThisRun += groupCount;
        bests.recordHighest(SAVED_KEY, savedThisRun);
        pop("+" + groupCount + " SAVED", 0xFF8FB4FF);
        say(LINES_HOME, WHO_GROUP);
        groupCount = 0;
    }

    /** The chopper at the end of the final chase: the district falls and the next one starts. */
    private void clearDistrict() {
        deliverSurvivors();
        districtsCleared++;
        bests.recordHighest(DISTRICT_KEY, districtsCleared);
        clearedAt = sessionSeconds;
        pop(districtName(-1) + " CLEARED", ACCENT);
        flares = MAX_FLARES;
        limp = 0;                       // patched up on board before they drop you at the next one
        gap = Math.min(MAX_GAP, gap + 50);
        safeUntil = sessionSeconds + SAFE_SECONDS;
        havenWorld = evacAt;
        havenIsEvac = true;
        barricadeWorld = -1;
        barricadeHp = 0;
        barricadePlanks = Math.min(MAX_PLANKS, plankStock);
        plankStock = 0;
        finalChase = false;
        wave = 1;
        districtStart = runMeters();
        nextSafeHouse = districtStart + SAFE_EVERY;
        evacAt = 0;
        scatterSpecials();
        stunUntil = Math.max(stunUntil, sessionSeconds + 3);
        shake.kick(dp(12f));
        mapShown = true;
        // Short: the rest is also when the next district's wall goes up, and the map covers it.
        mapAutoHideAt = sessionSeconds + 4.0;
    }

    /** Offset, because a clear has already advanced the count by the time the banner is written. */
    private String districtName(int offset) {
        int i = districtsCleared + offset;
        return DISTRICTS[((i % DISTRICTS.length) + DISTRICTS.length) % DISTRICTS.length];
    }

    /* ---------- supply drops ---------- */

    /**
     * Puts a crate down far enough ahead that reaching it inside {@link #DROP_WINDOW} needs the pace
     * 85% of the way up the rower's own profile - a sprint for this rower, whoever they are.
     */
    private void spawnDrop() {
        double need = profile.speedAt(0.85);
        dropAt = runMeters() + need * DROP_WINDOW;
        dropDeadline = sessionSeconds + DROP_WINDOW;
        dropSpawnedAt = sessionSeconds;
        dropActive = true;
        dropLoot = (dropLoot + 1) % 3;
        if (limp > 0.2) {
            dropLoot = LOOT_MEDKIT;     // a wounded leg makes the medkit the one worth sprinting for
        }
        pop("SUPPLY DROP  ·  SPRINT " + Math.round(need * DROP_WINDOW) + " m", WARN);
        say(LINES_DROP, WHO_GROUP);
    }

    /** Schedules a crate, and settles the one in the air: reached in time, or gone. */
    private void stepDrop() {
        if (!dropActive) {
            if (!safe() && !wallHolding && sessionSeconds >= nextDropAt) {
                spawnDrop();
            }
            return;
        }
        if (runMeters() >= dropAt) {
            collectDrop();
        } else if (sessionSeconds > dropDeadline) {
            missDrop();
        }
    }

    private void collectDrop() {
        dropActive = false;
        nextDropAt = sessionSeconds + 50 + chatter.nextDouble() * 25;
        switch (dropLoot) {
            case LOOT_PLANKS:
                plankStock += 6;
                pop("+6 PLANKS FOR THE WALL", 0xFFD6A46A);
                break;
            case LOOT_MEDKIT:
                if (limp > 0) {
                    limp = 0;
                    pop("MEDKIT  ·  LEG PATCHED UP", ACCENT);
                } else {
                    flares = Math.min(MAX_FLARES, flares + 1);
                    plankStock += 3;
                    pop("MEDKIT  ·  +1 FLARE, +3 PLANKS", ACCENT);
                }
                break;
            default:
                flares = Math.min(MAX_FLARES, flares + 2);
                pop("+2 FLARES", 0xFFFF7A4D);
                break;
        }
        shake.kick(dp(5f));
    }

    private void missDrop() {
        dropActive = false;
        dropGoneAt = sessionSeconds;
        nextDropAt = sessionSeconds + 45 + chatter.nextDouble() * 20;
        // They get it instead, and it puts a spring in their step.
        surgeUntil = Math.max(surgeUntil, sessionSeconds + 6);
        pop("DROP LOST - THEY HAVE IT", BAD);
    }

    /* ---------- the limp ---------- */

    /** Caught, but not finished: a bite, a shove clear, and a leg that no longer works properly. */
    private void wound() {
        limp = 1;
        woundedAt = sessionSeconds;
        grabbedSeconds = 0;
        gap = Math.max(gap, 20);
        pushLeft += 8;
        stunUntil = Math.max(stunUntil, sessionSeconds + 2.0);
        scatterSpecials();
        // Whoever had hold of you is back in the pack: without this the runner that bit you is
        // still 20 m out in front, and the next grab - fatal now - lands on the very next frame.
        shoveSpecialsBack(0);
        shake.kick(dp(16f));
        pop("BITTEN - ROW STEADY TO RECOVER", BAD);
        say(LINES_WOUND, chatter.nextInt(WALKERS));
    }

    /**
     * Steady rowing closes the wound; sprinting or stopping does not. "Steady" is read off the
     * rower's own profile, not a constant: inside their low-to-high speed band and near their rate.
     */
    private void stepLimp(float dt, float speed) {
        if (limp <= 0) {
            steadyState = 0;
            return;
        }
        double rateNow = status != null ? status.strokeRate : 0;
        boolean movingRight = speed >= profile.lowSpeed() && speed <= profile.highSpeed() * 1.06;
        boolean ratedRight = rateNow >= profile.typicalRate() - 5 && rateNow <= profile.typicalRate() + 6;
        if (speed > profile.highSpeed() * 1.06) {
            steadyState = 2;            // thrashing: the leg does not get a chance
        } else if (movingRight && ratedRight) {
            steadyState = 1;
            limp = Math.max(0, limp - dt / LIMP_RECOVER);
            if (limp == 0) {
                pop("LEG HOLDING AGAIN", ACCENT);
            }
        } else {
            steadyState = 0;
        }
    }

    private void reachSurvivor(double threat) {
        if (threat >= RESCUE_CLEAR && groupCount < MAX_GROUP) {
            groupName[groupCount] = survivorName;
            groupShirt[groupCount] = survivorShirt;
            groupCount++;
            pop("RESCUED " + NAMES[survivorName], 0xFF8FB4FF);
            say(LINES_RESCUED, WHO_GROUP + groupCount - 1);
        } else if (groupCount >= MAX_GROUP) {
            pop("GROUP FULL - " + NAMES[survivorName] + " HIDES", WARN);
        } else {
            pop("TOO CLOSE - " + NAMES[survivorName] + " HID", WARN);
        }
        placeNextSurvivor();
    }

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        stepRules(dt);
        if (page.covers()) {
            stepView(dt);
            page.hudEvery(hudPace());
            page.step();
            if (page.feedDue()) {
                page.feed(state());
            }
            return;
        }
        drawFlat(c, dt, w, h);
    }

    /**
     * One frame of the chase itself: the first half of what {@code render} was before 3.40, in the
     * same order. It draws nothing, so the run is the same whichever picture is up.
     */
    private void stepRules(float dt) {
        float speed = boat.value();

        // Wounded, you run slower against the horde than the boat says. This is the speed the chase
        // is settled on; the vitals strip above still shows the true one.
        float chaseSpeed = chaseSpeed(speed);

        if (phase == Phase.RUNNING) {
            // 0.5%/min, down from 1.5%: the waves now carry the escalation the creep used to carry
            // on its own, and stacked on top of them the horde passed this rower's p90 speed by
            // wave 3 and no district could be finished. Modelled against the measured envelope, a
            // typical row now reaches the chopper on banked flares and a p90 row reaches it clear.
            creep = (sessionSeconds - runStartSeconds) / 60.0 * 0.005;
            if (!surging() && !safe() && sessionSeconds >= nextSurgeAt) {
                surgeUntil = sessionSeconds + 10;
                nextSurgeAt = sessionSeconds + surgeWait() * spawnScale();
            }
            if (!finalChase && runMeters() >= nextSafeHouse) {
                reachSafeHouse();
            }
            if (finalChase && runMeters() >= evacAt) {
                clearDistrict();
            }
            if (runMeters() >= survivorAt) {
                reachSurvivor(threat());
            }
            stepDrop();
            stepLimp(dt, speed);
            // The wall goes up when the rest ends, where the safe house was.
            boolean safeNow = safe();
            if (prevSafe && !safeNow && barricadePlanks > 0 && havenWorld >= 0) {
                barricadeWorld = havenWorld;
                barricadeHp = barricadePlanks;
                pop("BARRICADE UP  ·  " + barricadePlanks + " PLANKS", 0xFFD6A46A);
                barricadePlanks = 0;
            }
            prevSafe = safeNow;

            float hs = hordeSpeed();
            gap += (chaseSpeed - hs) * dt;
            if (pushLeft > 0) {
                double d = Math.min(pushLeft, 14.0 * dt);
                gap += d;
                pushLeft -= d;
            }
            // A standing barricade pins the pack where it is: they cannot pass until it is smashed.
            wallHolding = false;
            if (barricadeHp > 0 && barricadeWorld >= 0) {
                if (runMeters() - gap > barricadeWorld) {
                    wallHolding = true;
                    gap = runMeters() - barricadeWorld;
                    barricadeHp -= dt / SEC_PER_PLANK;
                    if (sessionSeconds - barricadeHitAt > 0.25) {
                        barricadeHitAt = sessionSeconds;
                        shake.kick(dp(3f));
                        if (bubbleUntil < sessionSeconds) {
                            say(LINES_WALL, chatter.nextInt(WALKERS));
                        }
                    }
                    if (barricadeHp <= 0) {
                        barricadeHp = 0;
                        wallHolding = false;
                        pop("BARRICADE DOWN - RUN", BAD);
                        say(LINES_WALL_DOWN, chatter.nextInt(WALKERS));
                        shake.kick(dp(10f));
                    }
                }
            }
            gap = Math.max(0, Math.min(MAX_GAP, gap));
            stepSpecials(dt, hs);
            double threat = threat();
            if (groupCount > 0 && threat <= groupCount * SURV_SPACING) {
                // They reach the survivor at the back of your group before they reach you.
                loseSurvivor();
                grabbedSeconds = 0;
            } else if (threat <= 0) {
                // Grabbed, not gone. Out-row them and you break the grip; only staying slower than
                // the horde finishes it.
                if (chaseSpeed > hs) {
                    grabbedSeconds = Math.max(0, grabbedSeconds - dt * 2.5);
                    // A shove of daylight, so the escape reads on screen. The zombie holding you is
                    // shoved back - moving the whole pack instead (gap = lead + 2) handed you +2 m of
                    // pack gap every time a dashing runner re-caught you, so a runner sped you up.
                    if (gap < 2.0) {
                        gap = 2.0;
                    }
                    shoveSpecialsBack(gap - 2.0);
                } else {
                    grabbedSeconds += dt;
                }
                // Hands are on the handle: a flare in the pocket fires itself.
                if (flares > 0 && grabbedSeconds > 0.5) {
                    fireFlare();
                }
                if (grabbedSeconds >= GRAB_LIMIT) {
                    if (limp <= LIMP_FATAL) {
                        // First bite: they take a piece and you are shoved clear, limping.
                        wound();
                        woundFxPending = true;
                    } else {
                        phase = Phase.CAUGHT;
                        bests.recordHighest("zombie." + Math.round(hordePaceSec), (float) runMeters());
                        if (savedThisRun > 0) {
                            bests.recordHighest(SAVED_KEY, savedThisRun);
                        }
                        if (wavesCleared > 0) {
                            bests.recordHighest(WAVE_KEY, wavesCleared);
                        }
                    }
                }
            } else {
                grabbedSeconds = 0;
            }
        }
        if (mapShown && mapAutoHideAt > 0 && sessionSeconds > mapAutoHideAt) {
            mapShown = false;
            mapAutoHideAt = 0;
        }
        double threat = threat();
        boolean surgeStarting = surging() && phase == Phase.RUNNING && !wasSurging;
        chatter(threat);
        if (surgeStarting || (surging() && sessionSeconds > nextLightning)) {
            lightningAt = sessionSeconds;
            nextLightning = sessionSeconds + strikeWait();
            shake.kick(dp(6f));
        }
        if (phase == Phase.RUNNING) {
            int milestone = (int) (gap / 50) * 50;
            if (milestone >= 50 && milestone > bestMilestone) {
                bestMilestone = milestone;
                pop("+" + milestone + " m CLEAR!", ACCENT);
            }
        }
        float danger = (float) Math.max(0, 1 - threat / 30.0);
        if (danger > 0.3f) {
            shake.kick(danger * dp(5f));
        }
        if (surging() && phase == Phase.RUNNING) {
            shake.kick(dp(1.5f));
        }
        shake.step(dt);
        boolean closing = phase == Phase.RUNNING
                && (threat < 28 || bruteState == 1 || bruteState == 2 || runnerDashing());
        lookBack += ((closing ? 1f : 0f) - lookBack) * Math.min(1f, dt * 3f);
        cryForHelp();
    }

    /**
     * The flat picture of 3.19-3.39, for when the page cannot draw: an old WebView, a lost context, a
     * tablet too slow for it. Everything on it follows the same numbers as the page does.
     */
    private void drawFlat(Canvas c, float dt, float w, float h) {
        float speed = boat.value();
        double threat = threat();
        float danger = (float) Math.max(0, 1 - threat / 30.0);
        // A district falling gets its own moment: confetti off the top of the screen for a second
        // and a half, over the map that has just lit another node.
        double sinceClear = sessionSeconds - clearedAt;
        if ((sinceClear >= 0 && sinceClear < 1.5) || sessionSeconds - waveFxAt < 0.6) {
            // Rate-limited rather than per-frame: the pool holds 240 and the flare needs its share.
            confettiAccum += dt * 40f;
            while (confettiAccum >= 1f) {
                confettiAccum -= 1f;
                int k = (int) (Math.random() * 3);
                confetti.spawn((float) Math.random() * w, -dp(10f), (float) (Math.random() - 0.5) * dp(60f),
                        dp(60f) + (float) Math.random() * dp(90f), 1.6f, dp(3f),
                        k == 0 ? 0xFF35D0BA : k == 1 ? 0xFFFFD27A : 0xFF8FB4FF, true);
            }
        }
        // 3.26.0 hit-stop: on the big hits the picture holds for a few frames. The chase above has
        // already been settled on the real dt, so this freezes only what is drawn, never the game.
        float vdt = Math.min(dt, 0.05f);
        if (hitStop > 0f) {
            hitStop -= dt;
            vdt = 0f;
        }
        dust.step(vdt, dp(60f));
        sparks.step(vdt, dp(90f));
        confetti.step(dt, dp(90f));

        // Sky reddens as they close in. Quantised so the gradient is rebuilt a handful of times, not every frame.
        float dq = Math.round(danger * 12f) / 12f;
        float groundY = h * GROUND_K;
        ensureScene(w, h);
        drawSky(c, w, h, groundY, danger, dq);

        trackBrute();
        stepDrive(vdt, speed);
        stepCamera(dt, vdt, w, threat);

        // 3.26.0 camera. The world is laid out in pre-zoom pixels and scaled about the middle of the
        // road by one canvas transform. The runner's place is chosen in SCREEN space (camR) and mapped
        // back, and the horde sits behind it at the compressed gap - so whatever the gap, both are in
        // frame and the distance between them on screen is the distance between them in the chase.
        float z = camZ;
        float pivot = w * 0.5f;
        float ppm = w / 90f;   // ahead of you and for the scenery: 90 m across the screen
        double scroll = sessionMeters;
        float youX = pivot + (camR - pivot) / z;
        float hordeX = youX - behind(dispGap);
        float viewL = pivot - pivot / z - dp(80f);
        // The drive throws you forward in the frame and the recovery lets you settle back.
        float youDrawX = youX + dp(34f) * drive;
        if (grabbedSeconds > 0 && phase == Phase.RUNNING) {
            youDrawX += (float) Math.sin(sessionSeconds * 43) * dp(4f);
        }

        c.save();
        c.translate(shake.dx, shake.dy);
        c.rotate(roll, pivot, groundY);
        c.save();
        c.scale(z, z, pivot, groundY);
        eyeCount = 0;
        drawBackdrop(c, w, h, groundY, ppm, scroll, dt);

        spkX = youDrawX;
        spkY = groundY - 46f * FIGURE_SCALE * dp(1f);

        // The haven: the safe house you are resting at, the next one up the road, or - in the final
        // chase - the helicopter waiting at the end of it.
        float houseX = -1e6f;
        boolean houseVisible = false;
        boolean chopperShown = false;
        if (phase == Phase.RUNNING) {
            if (safe() && havenWorld >= 0) {
                houseX = worldX(havenWorld, youX, ppm);
                houseVisible = houseX > viewL;
                chopperShown = havenIsEvac;
            } else if (finalChase) {
                houseX = worldX(evacAt, youX, ppm);
                houseVisible = houseX < w + dp(80f);
                chopperShown = true;
            } else {
                houseX = worldX(nextSafeHouse, youX, ppm);
                houseVisible = houseX < w + dp(60f);
            }
        }
        if (houseVisible) {
            if (chopperShown) {
                drawChopper(c, houseX, groundY, dt);
            } else {
                drawSafeHouse(c, houseX, groundY, dt);
            }
        }
        smoke.step(vdt, -dp(4f));
        smoke.draw(c);

        // The barricade, standing or being smashed, where you nailed it up.
        nightWallX = -1;
        if (barricadeWorld >= 0 && phase == Phase.RUNNING) {
            float bxw = worldX(barricadeWorld, youX, ppm);
            if (bxw > viewL - dp(60f) && bxw < w + dp(120f)) {
                nightWallX = bxw;
                drawBarricade(c, bxw, groundY, (float) barricadeHp);
            } else if (bxw <= viewL - dp(60f) && barricadeHp <= 0) {
                barricadeWorld = -1;
            }
            if (prevWallHolding && !wallHolding && barricadeHp <= 0) {
                // The wall gives: planks everywhere.
                sparks.burst(bxw, groundY - dp(50f), 26, dp(260f), 1.1f, dp(4f), 0xFFB08A50, true);
                ring(bxw, groundY, dp(260f), 0.5f, 0xFFD6A46A, true);
                hitStop = Math.max(hitStop, 0.05f);
            }
        }
        prevWallHolding = wallHolding;
        // While the rest lasts, the wall you are nailing up rises at the house itself.
        if (safe() && barricadePlanks > 0 && houseVisible && !chopperShown) {
            drawBarricade(c, houseX + dp(112f), groundY, barricadePlanks);
        }

        // The supply crate: parachuting in, then sitting on its beacon with the clock running.
        float dropX = worldX(dropAt, youX, ppm);
        nightDropX = dropActive && dropX < w + dp(60f) && dropX > viewL ? dropX : -1;
        if (dropActive) {
            drawDrop(c, dropX, groundY, h, dt);
        } else if (sessionSeconds - dropGoneAt < 1.2) {
            float k = (float) ((sessionSeconds - dropGoneAt) / 1.2);
            Fx.glow(c, dropX, groundY - dp(24f), dp(70f), (((int) (120 * (1 - k))) << 24) | 0xFF3A2A);
        }
        if (prevDropActive && !dropActive && sessionSeconds - dropGoneAt > 0.1) {
            // Reached it in time: the crate bursts open in its loot's colour.
            int tint = dropLoot == LOOT_MEDKIT ? 0xFFE04A4A : dropLoot == LOOT_PLANKS ? 0xFFD6A46A : 0xFFFF7A4D;
            sparks.burst(youDrawX, groundY - dp(60f), 30, dp(220f), 0.9f, dp(3.5f), tint, true);
            ring(youDrawX, groundY, dp(220f), 0.45f, tint, true);
        }
        prevDropActive = dropActive;

        // A survivor waiting on a wrecked car ahead.
        float survX = worldX(survivorAt, youX, ppm);
        boolean survVisible = phase == Phase.RUNNING && survX < w + dp(80f) && survX > youX + dp(20f);
        if (survVisible) {
            drawWreck(c, survX, groundY, threat);
        }

        // The gap itself, painted on the road between the nearest of them and you: red chevrons
        // racing toward you while they close, green ones streaming back at them while you pull away.
        float nearX = youX - behind(Math.max(0f, dispGap - (float) maxLead()));
        if (phase == Phase.RUNNING) {
            drawGapRibbon(c, nearX, youDrawX, groundY, vdt);
        }
        drawRings(c);

        // You, running, with a glow and dust off your heels.
        Fx.glow(c, youDrawX, groundY - dp(70f), dp(110f), limp > 0.15 ? 0x40FF4A4A : 0x3035D0BA);
        Fx.glow(c, youDrawX, groundY - dp(10f), dp(60f), limp > 0.15 ? 0x50FF4A4A : 0x4035D0BA);
        if (speed > 0.5f && phase == Phase.RUNNING) {
            dustAccum += vdt * speed * (6f + 8f * drive);
            while (dustAccum >= 1f) {
                dustAccum -= 1f;
                dust.spawn(youDrawX - dp(6f), groundY, -dp(30f) - (float) Math.random() * dp(60f) * (1f + drive),
                        -dp(10f) - (float) Math.random() * dp(30f), 0.5f, dp(3f), 0xAA6B5A3A, true);
            }
            // A wounded leg leaves a trail on the road behind you.
            if (limp > 0.05) {
                bloodAccum += vdt * (float) limp * 3.5f;
                while (bloodAccum >= 1f) {
                    bloodAccum -= 1f;
                    dust.spawn(youDrawX + dp(4f), groundY - dp(10f), -dp(10f), dp(30f), 1.4f, dp(2.2f),
                            0xCC8E1B2A, true);
                }
            }
        }
        if (catchPending) {
            // The catch: the push-off throws a spray of grit back off your heel.
            catchPending = false;
            if (phase == Phase.RUNNING && speed > 0.5f) {
                for (int i = 0; i < 10; i++) {
                    dust.spawn(youDrawX - dp(10f), groundY - dp(2f),
                            -dp(90f) - (float) Math.random() * dp(130f), -dp(40f) - (float) Math.random() * dp(70f),
                            0.6f, dp(3.5f), 0xB07A6646, true);
                }
                ring(youDrawX - dp(8f), groundY, dp(70f), 0.35f, 0xFF35D0BA, true);
            }
        }
        if (woundFxPending) {
            woundFxPending = false;
            sparks.burst(youDrawX, groundY - dp(30f), 34, dp(150f), 0.9f, dp(3f), 0xFFB3122E, true);
            ring(youDrawX, groundY, dp(240f), 0.5f, 0xFFFF3A3A, true);
            hitStop = Math.max(hitStop, 0.09f);
            rollV += 55f;
        }
        if (hardStrokeAt != prevHardAt) {
            prevHardAt = hardStrokeAt;
            if (phase == Phase.RUNNING) {
                sparks.burst(youDrawX, groundY - dp(8f), 14, dp(160f), 0.5f, dp(2.6f), 0xFFFF9A5A, true);
                ring(youDrawX, groundY, dp(150f), 0.4f, 0xFFFF9A5A, true);
            }
        }
        if (groupCount > prevGroup) {
            // Someone joins you: a flash of their colour as they drop in behind.
            sparks.burst(youDrawX - dp(30f), groundY - dp(70f), 26, dp(170f), 0.8f, dp(3f), 0xFF8FB4FF, true);
            ring(youDrawX - dp(30f), groundY, dp(180f), 0.5f, 0xFF8FB4FF, true);
        }
        prevGroup = groupCount;
        if (wavesCleared > prevWaves) {
            waveFxAt = sessionSeconds;
            ring(youDrawX, groundY, dp(420f), 0.8f, 0xFFFFD27A, true);
            ring(youDrawX, groundY - dp(80f), dp(200f), 0.6f, 0xFF35D0BA, false);
        }
        prevWaves = wavesCleared;
        dust.draw(c);

        // Survivors running behind you, between you and the horde.
        for (int i = groupCount - 1; i >= 0; i--) {
            float gx = youX - behind((float) ((i + 1) * SURV_SPACING)) - (i + 1) * dp(8f);
            drawFigure(c, gx, groundY, groupShirt[i], speed, youStride * 0.97f + i * 1.7f, K_SURVIVOR, false);
            if (bubbleWho == WHO_GROUP + i) {
                spkX = gx;
                spkY = groundY - 46f * FIGURE_SCALE * 0.9f * dp(1f);
            }
        }
        if (lostFxPending) {
            lostFxPending = false;
            float lx = youX - behind((float) ((groupCount + 1) * SURV_SPACING));
            sparks.burst(lx, groundY - dp(40f), 30, dp(140f), 0.8f, dp(3f), 0xFF8FB4FF, true);
            hitStop = Math.max(hitStop, 0.05f);
            rollV -= 35f;
        }

        // Speed streaking off your back on the drive.
        if (drive > 0.05f && phase == Phase.RUNNING) {
            drawStreaks(c, youDrawX - dp(10f), groundY - dp(150f), groundY - dp(30f), drive, 0xFF9FF0E4);
        }
        figDrive = drive;
        if (phase == Phase.CAUGHT) {
            if (caughtAt < -1) {
                caughtAt = sessionSeconds;
            }
            // Dragged down into them.
            float k = (float) Math.min(1.0, (sessionSeconds - caughtAt) / 0.45);
            figRot = -78f * (1f - (1f - k) * (1f - k));
        }
        drawFigure(c, youDrawX, groundY, ACCENT, phase == Phase.CAUGHT ? 0f : speed, youStride, K_YOU, false);
        resetFig();
        // In a safe house the stroke is a hammer blow: the mallet swings on every plank you nail up.
        if (safe() && phase == Phase.RUNNING) {
            double sinceHit = sessionSeconds - hammerAt;
            float swing = sinceHit < 0.35 ? (float) (1 - sinceHit / 0.35) : 0f;
            float hy = groundY - dp(120f) - swing * dp(26f);
            paint.setColor(0xFF6B5636);
            paint.setStrokeWidth(dp(4f));
            c.drawLine(youDrawX + dp(16f), groundY - dp(96f), youDrawX + dp(34f), hy, paint);
            paint.setColor(0xFF9AA4B4);
            c.drawRect(youDrawX + dp(26f), hy - dp(6f), youDrawX + dp(46f), hy + dp(6f), paint);
            if (sinceHit < 0.12) {
                sparks.spawn(youDrawX + dp(36f), hy, dp(50f), -dp(30f), 0.4f, dp(2f), 0xFFE8D6A0, true);
            }
        }

        // The horde (3.26.0): a dark mass of them at the back, a ragged back row, the front row
        // reaching for you, the brute somewhere in the middle and the runners out in front.
        float hs = hordeSpeed();
        float bruteSpeed = bruteState == 2 ? hs + (float) bruteBoost : hs;
        walkStride += hs * vdt;
        bruteStride += bruteSpeed * vdt;
        float reach = phase == Phase.READY ? 0f : clamp01(1f - (float) threat / 25f);
        boolean shield = stunned() && phase == Phase.RUNNING;
        float surgeLean = surging() && phase == Phase.RUNNING ? 0.14f : 0f;
        if (hs > 0.3f && phase == Phase.RUNNING && hordeX > viewL) {
            hordeDustAccum += vdt * hs * 3f;
            while (hordeDustAccum >= 1f) {
                hordeDustAccum -= 1f;
                dust.spawn(hordeX - (float) Math.random() * dp(200f), groundY,
                        -dp(20f) - (float) Math.random() * dp(30f), -dp(14f) - (float) Math.random() * dp(20f),
                        0.7f, dp(4f), 0x806B5A3A, true);
            }
        }
        drawMass(c, hordeX, groundY, viewL);
        for (int row = 1; row >= 0; row--) {
            if (row == 0 && (bruteState == 0 || bruteState == 3)) {
                drawBrute(c, youX, hordeX, groundY, hs, bruteSpeed, vdt);
            }
            for (int i = 0; i < PACK; i++) {
                if (PACK_ROW[i] != row) {
                    continue;
                }
                float zx = hordeX - dp(PACK_OFF[i]);
                if (i == bubbleWho) {
                    spkX = zx;
                }
                if (zx < viewL) {
                    continue;
                }
                figSize = PACK_SIZE[i];
                figShade = row == 1 ? 0.6f : 1f;
                figReach = row == 0 ? reach : reach * 0.5f;
                figShield = shield;
                figLean = surgeLean;
                drawFigure(c, zx, row == 1 ? groundY - dp(12f) : groundY, PACK_CLOTH[i], hs,
                        walkStride * PACK_MUL[i] + PACK_PHASE[i], K_WALKER, false);
                resetFig();
            }
        }
        if (bruteState == 1 || bruteState == 2) {
            drawBrute(c, youX, hordeX, groundY, hs, bruteSpeed, vdt);
        }
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            if (runState[i] == 0) {
                continue;
            }
            float rx = youX - behind(Math.max(0f, dispGap - (float) runLead[i])) - i * dp(12f);
            float rs = runState[i] == 1 ? hs + (float) runBoost[i] : Math.max(0.5f, hs * 0.75f);
            runStride[i] += rs * vdt;
            if (runState[i] == 1) {
                drawStreaks(c, rx - dp(10f), groundY - dp(130f), groundY - dp(30f), 0.8f, 0xFFFFD27A);
            }
            figReach = runState[i] == 1 ? reach : 0f;
            drawFigure(c, rx, groundY, 0xFFC7A23A, rs, runStride[i] * 2.4f + i * 3f, K_RUNNER, false);
            resetFig();
            if (bubbleWho == WHO_RUNNER + i) {
                spkX = rx;
            }
        }
        // Ground fog rolling over everyone's feet, so the horde wades out of it.
        fogPuffs(c, w, groundY + dp(10f), 6, dp(14f), 3.4f, 0.34f, 52, dp(16f), scroll, ppm, 0.9f, 700);
        // The torch, drawn after the horde: when it swings back it lights the faces it lands on.
        if (!night) {
            drawBeamLight(c, groundY, 1f);
        }

        // The flare: an arc from your hand into the horde, then a burst of red light.
        double sinceFlare = sessionSeconds - flareFiredAt;
        float burstY = groundY - dp(70f);
        if (sinceFlare >= 0 && sinceFlare < FLARE_FLIGHT + 3.0) {
            if (flareAimPending) {
                flareAimPending = false;
                flareFromX = youDrawX;
                flareToX = Math.max(viewL + dp(120f), hordeX - dp(40f));
            }
            if (sinceFlare < FLARE_FLIGHT) {
                float k = (float) (sinceFlare / FLARE_FLIGHT);
                float fx = flareFromX + (flareToX - flareFromX) * k;
                float fy = groundY - dp(90f) - (float) Math.sin(k * Math.PI) * dp(200f);
                Fx.glow(c, fx, fy, dp(40f), 0xCCFF6A3A);
                paint.setColor(0xFFFFE0B0);
                c.drawCircle(fx, fy, dp(6f), paint);
                sparks.spawn(fx, fy, (float) (Math.random() - 0.5) * dp(60f), dp(20f), 0.5f, dp(2.5f), 0xFFFF9A4A, true);
            } else if (sinceFlare - dt < FLARE_FLIGHT) {
                sparks.burst(flareToX, burstY, 60, dp(260f), 1.2f, dp(3.5f), 0xFFFF7A3A, true);
                sparks.burst(flareToX, burstY, 25, dp(160f), 0.9f, dp(2.5f), 0xFFFFF0B0, true);
                ring(flareToX, groundY, dp(560f), 0.7f, 0xFFFF7A3A, true);
                ring(flareToX, burstY, dp(240f), 0.45f, 0xFFFFE0B0, false);
                shake.kick(dp(10f));
                hitStop = Math.max(hitStop, 0.07f);
                rollV -= 30f;
            }
        }
        sparks.draw(c);

        if (night) {
            drawNight(c, w, h, youDrawX, groundY, houseVisible ? houseX : -1, survVisible ? survX : -1, sinceFlare, burstY);
        } else if (sinceFlare >= FLARE_FLIGHT && sinceFlare < FLARE_FLIGHT + 2.0) {
            float a = (float) (1 - (sinceFlare - FLARE_FLIGHT) / 2.0);
            Fx.glow(c, flareToX, burstY, dp(260f), ((int) (150 * a) << 24) | 0xFF4A2A);
        }
        if (phase == Phase.CAUGHT && !caughtFx) {
            caughtFx = true;
            dust.burst(youDrawX, groundY - dp(24f), 40, dp(120f), 0.9f, dp(3.5f), 0xFFB3122E, true);
            ring(youDrawX, groundY, dp(300f), 0.6f, 0xFFB3122E, true);
            shake.kick(dp(14f));
            hitStop = Math.max(hitStop, 0.1f);
            rollV += 60f;
        }
        c.restore();   // zoom

        // The fast layer: grass, headstones and posts whipping past between you and the camera.
        drawForeground(c, w, h, z);
        if (dropActive && pivot + (dropX - pivot) * z > w - dp(46f)) {
            drawDropMarker(c, w, groundY);
        }
        c.restore();   // shake
        confetti.draw(c);

        // Speed lines that flare on every drive.
        Fx.speedLines(c, paint, w, h, speed + 0.9f * drive, sessionSeconds, dp(1f));
        Fx.vignette(c, w, h, 0.35f + danger * 0.65f, danger > 0.2f ? 0x7A0A0A : 0x000000);
        double sinceFlash = sessionSeconds - lightningAt;
        if (sinceFlash >= 0 && sinceFlash < 0.35) {
            paint.setColor(0xFFFFFFFF);
            paint.setAlpha((int) (150 * (1 - sinceFlash / 0.35)));
            c.drawRect(0, 0, w, h, paint);
            paint.setAlpha(255);
            paint.setColor(0xFFEAF2FF);
            paint.setStrokeWidth(dp(3f));
            float lx = w * (0.3f + (float) ((lightningAt * 37) % 1.0) * 0.5f);
            float ly = 0;
            for (int k = 0; k < 6; k++) {
                float nx = lx + (float) Math.sin(lightningAt * 50 + k * 3) * dp(26f);
                float ny = ly + h * 0.1f;
                c.drawLine(lx, ly, nx, ny, paint);
                lx = nx;
                ly = ny;
            }
        }
        if (sinceFlare >= FLARE_FLIGHT && sinceFlare < FLARE_FLIGHT + 0.5) {
            // The whole screen flushes red as it goes off.
            paint.setColor(0xFFFF3A1A);
            paint.setAlpha((int) (90 * (1 - (sinceFlare - FLARE_FLIGHT) / 0.5)));
            c.drawRect(0, 0, w, h, paint);
            paint.setAlpha(255);
        }
        // The bite: a red flush and a wound-coloured frame that lingers while the leg is bad.
        double sinceWound = sessionSeconds - woundedAt;
        if (sinceWound >= 0 && sinceWound < 0.7) {
            paint.setColor(0xFFB3122E);
            paint.setAlpha((int) (150 * (1 - sinceWound / 0.7)));
            c.drawRect(0, 0, w, h, paint);
            paint.setAlpha(255);
        }
        if (limp > 0) {
            float edge = dp(10f) * (float) limp * (0.8f + 0.2f * (float) Math.sin(sessionSeconds * 3));
            paint.setColor(0xFF8E1B2A);
            paint.setAlpha((int) (110 * limp));
            c.drawRect(0, 0, w, edge, paint);
            c.drawRect(0, h - edge, w, h, paint);
            paint.setAlpha(255);
        }
        // Speech goes over everything in the world - characters, fog, foreground, vignette - so a line
        // is never cut by an arm or dimmed by an effect. It follows the shake so it stays on its speaker.
        float bubbleX = Math.max(dp(40f), Math.min(w - dp(40f), pivot + (spkX - pivot) * z + shake.dx));
        drawBubble(c, bubbleX, groundY + (spkY - groundY) * z + shake.dy, w);
        if (sessionSeconds < popupUntil) {
            // Popups punch in large and settle (never smaller than their drawn size).
            double age = 2.0 - (popupUntil - sessionSeconds);
            float rise = (float) age * dp(30f);
            float k = (float) Math.min(1.0, age / 0.22);
            float sc = 1f + 0.55f * (1f - k) * (1f - k) * (1f - k);
            float py = h * 0.45f - rise;
            c.save();
            c.scale(sc, sc, w * 0.62f, py);
            bold(c, popup, w * 0.62f, py, 26f, popupColour, Paint.Align.CENTER);
            c.restore();
        }
        if (sessionSeconds - hardStrokeAt < 0.9) {
            float rise = (float) (sessionSeconds - hardStrokeAt) * dp(40f);
            bold(c, "HARD STROKE", pivot + (youDrawX - pivot) * z, groundY - dp(190f) * z - rise, 14f,
                    0xFFFF9A5A, Paint.Align.CENTER);
        }

        drawHud(c, w, h, speed, threat);
    }

    private void drawHud(Canvas c, float w, float h, float speed, double threat) {
        String big;
        int col;
        if (phase == Phase.READY) {
            big = "THEY'RE " + Math.round(START_GAP) + " M BACK";
            col = DIM;
        } else if (phase == Phase.CAUGHT) {
            big = "EATEN";
            col = BAD;
        } else if (grabbedSeconds > 0) {
            big = limp > LIMP_FATAL ? "GRABBED - LAST CHANCE!" : "GRABBED - PULL!";
            col = BAD;
        } else {
            big = Math.round(threat) + " m";
            col = threat > 30 ? ACCENT : threat > 12 ? WARN : BAD;
        }
        // 3.26.0: under 15 m the number beats like a heart, faster the closer they are (never smaller
        // than its drawn size), and an arrow beside it says which way the gap is going right now.
        float beat = 1f;
        if (phase == Phase.RUNNING && threat < 15) {
            float rate = 3f + 6f * (float) Math.max(0, 1 - threat / 15.0);
            float b = (float) Math.sin(sessionSeconds * rate);
            beat = 1f + 0.08f * b * b * b * b;
        }
        c.save();
        c.scale(beat, beat, w / 2f, h * 0.17f - dp(20f));
        bold(c, big, w / 2f, h * 0.17f, phase == Phase.RUNNING ? 54f : 30f, col, Paint.Align.CENTER);
        c.restore();
        float trendMag = clamp01(Math.abs(threatRate) / 0.5f);
        if (phase == Phase.RUNNING && grabbedSeconds <= 0 && trendMag > 0.12f) {
            // bold() has just set textPaint to the size it drew at, so this measures what is on screen.
            float tw = textPaint.measureText(big);
            boolean closingNow = threatRate < 0f;
            int ac = closingNow ? BAD : ACCENT;
            float sz = dp(9f + 7f * trendMag);
            float ax = w / 2f + tw / 2f + dp(18f) + sz;
            float ay = h * 0.17f - dp(20f);
            path.rewind();
            if (closingNow) {
                path.moveTo(ax - sz, ay - sz * 0.6f);
                path.lineTo(ax + sz, ay - sz * 0.6f);
                path.lineTo(ax, ay + sz * 0.8f);
            } else {
                path.moveTo(ax - sz, ay + sz * 0.6f);
                path.lineTo(ax + sz, ay + sz * 0.6f);
                path.lineTo(ax, ay - sz * 0.8f);
            }
            path.close();
            paint.setColor(ac);
            paint.setAlpha((int) (120 + 135 * trendMag));
            c.drawPath(path, paint);
            paint.setAlpha(255);
            label(c, closingNow ? "CLOSING" : "PULLING AWAY", ax + sz + dp(8f), ay + dp(5f), 10f, ac,
                    Paint.Align.LEFT);
        }
        String cap;
        int capCol = FAINT;
        double toSurvivor = survivorAt - runMeters();
        if (phase == Phase.READY) {
            cap = "horde runs " + PersonalBests.formatPace(hordePaceSec) + " /500 - take a stroke";
        } else if (phase == Phase.CAUGHT) {
            cap = "survived " + Math.round(runMeters()) + " m  ·  " + wavesCleared + " waves  ·  saved "
                    + savedThisRun + "  ·  tap to run again";
        } else if (safe()) {
            cap = (havenIsEvac ? "DROPPED AT " + districtName() + " - " : "SAFE HOUSE - ")
                    + "PULL TO NAIL UP PLANKS  ·  "
                    + barricadePlanks + "/" + MAX_PLANKS + "  ·  " + Math.round(safeUntil - sessionSeconds) + "s";
            capCol = ACCENT;
        } else if (dropActive) {
            cap = "SUPPLY DROP - " + Math.max(0, Math.round(dropAt - runMeters())) + " m in "
                    + tenths(dropDeadline - sessionSeconds) + "s - SPRINT";
            capCol = WARN;
        } else if (wallHolding) {
            cap = "THE WALL IS HOLDING - GO! " + PersonalBests.formatTime((float) (barricadeHp * SEC_PER_PLANK));
            capCol = 0xFFD6A46A;
        } else if (limp > 0) {
            cap = steadyState == 1 ? "STEADY - THE LEG IS COMING BACK"
                    : steadyState == 2 ? "TOO FAST TO HEAL - SETTLE INTO YOUR RHYTHM"
                    : "WOUNDED - FIND A STEADY RHYTHM TO RECOVER";
            capCol = steadyState == 1 ? ACCENT : BAD;
        } else if (grabbedSeconds > 0) {
            cap = "out-row them to break free - " + Math.round(GRAB_LIMIT - grabbedSeconds) + "s";
            capCol = BAD;
        } else if (bruteState == 1) {
            cap = "THE BRUTE IS WINDING UP - PULL!";
            capCol = BAD;
        } else if (bruteState == 2) {
            cap = "BRUTE CHARGING - " + Math.max(0, Math.round(bruteUntil - sessionSeconds)) + "s";
            capCol = BAD;
        } else if (runnerDashing()) {
            cap = "RUNNER BREAKING OUT - HOLD THE GAP";
            capCol = WARN;
        } else if (surging()) {
            cap = "THEY'RE SURGING - " + Math.round(surgeUntil - sessionSeconds) + "s";
            capCol = BAD;
        } else if (finalChase) {
            // Above the survivor line and "something's stirring": in the final chase the surges come
            // round on spawnScale (~0.35), so the stirring line would have masked the one number
            // that matters here for three seconds in every twenty.
            cap = "FINAL CHASE - CHOPPER IN " + Math.max(0, Math.round(evacAt - runMeters())) + " m";
            capCol = 0xFFFF7A4D;
        } else if (sessionSeconds > nextSurgeAt - 3) {
            cap = "SOMETHING'S STIRRING...";
        } else if (toSurvivor < 90) {
            cap = "SURVIVOR IN " + Math.round(toSurvivor) + " m - arrive " + Math.round(RESCUE_CLEAR)
                    + " m clear or they hide";
            capCol = threat >= RESCUE_CLEAR ? 0xFF8FB4FF : WARN;
        } else {
            cap = "nearest zombie  ·  safe house in " + Math.round(nextSafeHouse - runMeters()) + " m";
        }
        // 3.25.0: the caption, the district line and the wave pips used to sit 6dp apart and printed
        // on top of each other at the text sizes the seat needs. Same information, spaced out.
        bold(c, cap, w / 2f, h * 0.17f + dp(25f), 11f, capCol, Paint.Align.CENTER);

        // Route bar: to the next safe house, or - in the final chase - to the chopper, with the
        // survivor waiting on it and the wave pips above.
        if (phase == Phase.RUNNING) {
            float bw = w * 0.30f;
            float bx = w / 2f - bw / 2f;
            float by = h * 0.17f + dp(64f);
            double segStart = finalChase ? districtStart + WAVES_PER_DISTRICT * SAFE_EVERY
                    : nextSafeHouse - SAFE_EVERY;
            double segLen = finalChase ? FINAL_METRES : SAFE_EVERY;
            float f = (float) Math.max(0, Math.min(1, (runMeters() - segStart) / segLen));
            int fillCol = finalChase ? 0xFFFF7A4D : ACCENT;
            paint.setColor(0x66000000);
            c.drawRoundRect(bx - dp(1.5f), by - dp(1.5f), bx + bw + dp(1.5f), by + dp(7.5f), dp(4.5f), dp(4.5f), paint);
            paint.setColor(0x2EFFFFFF);
            c.drawRoundRect(bx, by, bx + bw, by + dp(6f), dp(3f), dp(3f), paint);
            if (f > 0.005f) {
                paint.setColor(fillCol);
                c.drawRoundRect(bx, by, bx + bw * f, by + dp(6f), dp(3f), dp(3f), paint);
                paint.setColor(0x60FFFFFF);
                c.drawRoundRect(bx + dp(1f), by + dp(0.8f), bx + Math.max(dp(2f), bw * f - dp(1f)), by + dp(2.4f),
                        dp(1f), dp(1f), paint);
                Fx.glow(c, bx + bw * f, by + dp(3f), dp(16f), 0x70000000 | (fillCol & 0x00FFFFFF));
            }
            if (survivorAt > segStart && survivorAt < segStart + segLen) {
                float sf = (float) ((survivorAt - segStart) / segLen);
                paint.setColor(0xFF0B1017);
                c.drawCircle(bx + bw * sf, by + dp(3f), dp(6.5f), paint);
                paint.setColor(0xFF8FB4FF);
                c.drawCircle(bx + bw * sf, by + dp(3f), dp(5f), paint);
            }
            if (dropActive && dropAt > segStart && dropAt < segStart + segLen) {
                float df = (float) ((dropAt - segStart) / segLen);
                paint.setColor(WARN);
                c.drawRect(bx + bw * df - dp(3f), by - dp(4f), bx + bw * df + dp(3f), by + dp(9f), paint);
            }
            // The end of the leg: a little house, or the chopper's flag in the final chase.
            float ex = bx + bw + dp(2f);
            paint.setColor(finalChase ? 0xFFFF7A4D : 0xFFFFD27A);
            if (finalChase) {
                c.drawRect(ex - dp(1f), by - dp(10f), ex + dp(1f), by + dp(8f), paint);
                path.rewind();
                path.moveTo(ex + dp(1f), by - dp(10f));
                path.lineTo(ex + dp(13f), by - dp(6f));
                path.lineTo(ex + dp(1f), by - dp(2f));
                path.close();
                c.drawPath(path, paint);
            } else {
                c.drawRect(ex - dp(6f), by - dp(2f), ex + dp(6f), by + dp(8f), paint);
                path.rewind();
                path.moveTo(ex - dp(8.5f), by - dp(1.5f));
                path.lineTo(ex, by - dp(9f));
                path.lineTo(ex + dp(8.5f), by - dp(1.5f));
                path.close();
                c.drawPath(path, paint);
                paint.setColor(0xFF0B1017);
                c.drawRect(ex - dp(1.8f), by + dp(2.5f), ex + dp(1.8f), by + dp(8f), paint);
            }
            // Wave pips: one per wave in this district, filled as they fall.
            for (int i = 0; i < WAVES_PER_DISTRICT; i++) {
                float px = bx + bw / 2f - (WAVES_PER_DISTRICT - 1) * dp(12f) / 2f + i * dp(12f);
                boolean done = finalChase || i < wave - 1;
                if (done) {
                    Fx.glow(c, px, by - dp(10f), dp(9f), 0x8035D0BA);
                }
                paint.setColor(done ? ACCENT : 0x44FFFFFF);
                c.drawCircle(px, by - dp(10f), dp(3.4f), paint);
            }
            label(c, finalChase ? "FINAL CHASE  ·  " + districtName()
                            : districtName() + "  ·  WAVE " + wave + " OF " + WAVES_PER_DISTRICT,
                    bx + bw / 2f, by - dp(19f), 9f, finalChase ? 0xFFFF7A4D : DIM, Paint.Align.CENTER);
        }

        // The wound meter: how much leg you have back, and whether this rhythm is mending it.
        if (limp > 0 && phase == Phase.RUNNING) {
            float bw = w * 0.22f;
            float bx = w / 2f - bw / 2f;
            float by = h * 0.17f + dp(82f);
            paint.setColor(0x66000000);
            c.drawRoundRect(bx - dp(1.5f), by - dp(1.5f), bx + bw + dp(1.5f), by + dp(10.5f), dp(6f), dp(6f), paint);
            paint.setColor(0x33FFFFFF);
            c.drawRoundRect(bx, by, bx + bw, by + dp(9f), dp(4.5f), dp(4.5f), paint);
            float lf = (float) (1 - limp);
            if (lf > 0.01f) {
                paint.setColor(steadyState == 1 ? ACCENT : BAD);
                c.drawRoundRect(bx, by, bx + bw * lf, by + dp(9f), dp(4.5f), dp(4.5f), paint);
                paint.setColor(0x55FFFFFF);
                c.drawRoundRect(bx + dp(2f), by + dp(1.2f), bx + Math.max(dp(3f), bw * lf - dp(2f)), by + dp(3.4f),
                        dp(1.2f), dp(1.2f), paint);
            }
            if (steadyState == 1) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6);
                Fx.glow(c, bx + bw * (float) (1 - limp), by + dp(4.5f), dp(26f),
                        (((int) (60 + 70 * pulse)) << 24) | 0x35D0BA);
            }
            label(c, "LEG  " + Math.round((1 - limp) * 100) + "%  ·  " + Math.round(profile.lowSpeed() * 10) / 10f
                            + "-" + Math.round(profile.highSpeed() * 10) / 10f + " m/s",
                    bx + bw / 2f, by + dp(21f), 9f, steadyState == 1 ? ACCENT : DIM, Paint.Align.CENTER);
        }

        // The chase is settled on the limping pace, so that is the figure shown against the horde's.
        float chasePace = chaseSpeed(speed);
        bold(c, pace(chasePace), dp(16f), h * 0.15f, 22f, limp > 0 ? BAD : TEXT, Paint.Align.LEFT);
        label(c, limp > 0 ? "YOU /500 - LIMPING" : "YOU /500", dp(16f), h * 0.15f + dp(16f), 9f,
                limp > 0 ? BAD : FAINT, Paint.Align.LEFT);
        float hs = hordeSpeed();
        bold(c, hs > 0 ? PersonalBests.formatPace(500f / hs) : "--:--",
                w - dp(16f), h * 0.15f, 22f, BAD, Paint.Align.RIGHT);
        label(c, stunned() ? "HORDE /500 - STUNNED" : "HORDE /500", w - dp(16f), h * 0.15f + dp(16f), 9f,
                stunned() ? 0xFFFF9A5A : FAINT, Paint.Align.RIGHT);

        if (wallHolding && barricadeHp > 0) {
            drawWallCam(c, w, h);
        }
        drawNightButton(c);
        drawMapButton(c);
        drawFlareButton(c, w, h);

        float fy = h - dp(12f);
        float col5 = w / 5f;
        if (bottomShader != null) {
            shade.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
            shade.setShader(bottomShader);
            c.drawRect(0, h - dp(78f), w, h, shade);
            shade.setShader(null);
        }
        stat(c, col5 * 0.5f, fy, Math.round(runMeters()) + " m", "SURVIVED");
        stat(c, col5 * 1.5f, fy, wavesCleared + (finalChase ? "  (FINAL)" : ""),
                bests.has(WAVE_KEY) ? "WAVES  ·  BEST " + Math.round(bests.get(WAVE_KEY, 0)) : "WAVES");
        stat(c, col5 * 2.5f, fy, savedThisRun + (groupCount > 0 ? "  (+" + groupCount + ")" : ""),
                bests.has(SAVED_KEY) ? "SAVED  ·  BEST " + Math.round(bests.get(SAVED_KEY, 0)) : "SAVED");
        stat(c, col5 * 3.5f, fy, plankStock > 0 ? plankStock + " planks"
                        : status == null ? "0" : status.strokeRate + " spm",
                plankStock > 0 ? "CARRIED" : "RATE");
        String key = "zombie." + Math.round(hordePaceSec);
        stat(c, col5 * 4.5f, fy, bests.has(key) ? Math.round(bests.get(key, 0)) + " m" : "--", "BEST");
        if (mapShown) {
            drawDistrictMap(c, w, h);
        }
    }

    private void drawNightButton(Canvas c) {
        nightL = dp(16f);
        nightT = dp(10f);
        nightR = dp(128f);
        nightB = dp(44f);
        int fill = night ? 0xFF22304E : 0xFF1A2230;
        panel(c, nightL, nightT, nightR, nightB, dp(17f), fill, night ? 0xAA6F8CFF : 0xFF2A3A50);
        float mx = nightL + dp(20f);
        float my = (nightT + nightB) / 2f;
        if (night) {
            Fx.glow(c, mx, my, dp(16f), 0x60FFE9A8);
        }
        paint.setColor(night ? 0xFFFFE9A8 : DIM);
        c.drawCircle(mx, my, dp(8f), paint);
        paint.setColor(fill);
        c.drawCircle(mx + dp(4f), my - dp(3f), dp(7f), paint);
        bold(c, night ? "NIGHT ON" : "NIGHT", nightL + dp(36f), my + dp(5f), 12f, night ? TEXT : DIM,
                Paint.Align.LEFT);
    }

    /**
     * A rear-view panel of the wall being smashed.
     *
     * <p>Needed because the world view cannot show this: 90 m spans the screen, the pack is off the
     * left edge past about 55 m, and by the time they reach the wall you are further ahead than
     * that - so the whole point of the barricade would have happened out of sight. Here you watch
     * them hammer it, plank by plank, with the head start it is buying you counting down.
     */
    private void drawWallCam(Canvas c, float w, float h) {
        float pw = dp(230f);
        float ph = dp(126f);
        float l = dp(16f);
        float t = h * 0.30f;
        panel(c, l, t, l + pw, t + ph, dp(12f), 0xE00B1017, 0x99D6A46A);
        label(c, "BEHIND YOU", l + pw / 2f, t + dp(15f), 9f, 0xFFD6A46A, Paint.Align.CENTER);

        float floor = t + ph - dp(22f);
        float wallX = l + pw * 0.68f;
        float jitter = (float) Math.sin(sessionSeconds * 60) * dp(2f);
        // Planks left, stacked.
        int whole = (int) Math.ceil(barricadeHp);
        paint.setColor(0xFF5A452E);
        c.drawRect(wallX - dp(3f) + jitter, floor - dp(54f), wallX + dp(3f) + jitter, floor, paint);
        for (int i = 0; i < whole; i++) {
            float py = floor - dp(4f) - i * dp(3.6f);
            paint.setColor(i % 2 == 0 ? 0xFF9A7B4F : 0xFF876A42);
            c.drawRect(wallX - dp(22f) + jitter, py - dp(3f), wallX + dp(22f) + jitter, py, paint);
        }
        // Three of them pounding on it - the same figures as the chase, at a third of the size.
        for (int i = 2; i >= 0; i--) {
            float zx = wallX - dp(40f) - i * dp(26f);
            c.save();
            c.translate(zx, floor);
            c.scale(0.3f, 0.3f);
            drawFigure(c, 0, 0, i % 2 == 0 ? BAD : 0xFF9A3B32, 0f, i * 1.7f, K_WALKER, true);
            c.restore();
        }
        // Splinters flying off on each blow.
        paint.setColor(0xFFD9C89A);
        for (int i = 0; i < 4; i++) {
            float k = (float) ((sessionSeconds * 1.6 + i * 0.25) % 1.0);
            paint.setAlpha((int) (200 * (1 - k)));
            c.drawCircle(wallX - dp(18f) - k * dp(40f), floor - dp(30f) - k * dp(26f), dp(2f), paint);
        }
        paint.setAlpha(255);
        paint.setColor(0xFF1A2416);
        c.drawRect(l + dp(4f), floor, l + pw - dp(4f), t + ph - dp(4f), paint);
        bold(c, PersonalBests.formatTime((float) (barricadeHp * SEC_PER_PLANK)) + "  ·  " + whole + " LEFT",
                l + pw / 2f, t + ph - dp(7f), 12f, 0xFFD6A46A, Paint.Align.CENTER);
    }

    private void drawMapButton(Canvas c) {
        mapL = nightR + dp(10f);
        mapT = nightT;
        mapR = mapL + dp(104f);
        mapB = nightB;
        int mapFill = mapShown ? 0xFF1E3E34 : 0xFF1A2230;
        panel(c, mapL, mapT, mapR, mapB, dp(17f), mapFill, mapShown ? 0xAA35D0BA : 0xFF2A3A50);
        float mx = mapL + dp(20f);
        float my = (mapT + mapB) / 2f;
        // A little folded map with a route on it.
        paint.setColor(mapShown ? 0xFFBFEADD : DIM);
        c.drawRect(mx - dp(9f), my - dp(7f), mx + dp(9f), my + dp(7f), paint);
        paint.setColor(mapFill);
        c.drawRect(mx - dp(3f), my - dp(7f), mx - dp(1f), my + dp(7f), paint);
        c.drawRect(mx + dp(3f), my - dp(7f), mx + dp(5f), my + dp(7f), paint);
        paint.setColor(ACCENT);
        c.drawCircle(mx + dp(6f), my + dp(4f), dp(2f), paint);
        bold(c, "MAP", mapL + dp(36f), my + dp(5f), 12f, mapShown ? TEXT : DIM, Paint.Align.LEFT);
    }

    /**
     * The district map, the one thing here that is kept between sessions ({@code zrun.district}).
     * Eight districts on a winding road: the ones you have cleared flagged and joined by a solid
     * route, the one you are in lit and pulsing with your marker crawling along it, the rest dark
     * with the horde still drifting about in them.
     */
    private void drawDistrictMap(Canvas c, float w, float h) {
        float pad = dp(40f);
        float top = h * 0.24f;
        float bottom = h * 0.78f;
        panel(c, pad, top, w - pad, bottom, dp(18f), 0xF00B1017, 0x6635D0BA);

        // A searchlight sweeping across the paper, so the panel is never still.
        float sweep = (float) ((sessionSeconds * 0.28) % 1.0);
        float sx = pad + (w - pad * 2) * sweep;
        paint.setColor(0x0E9FD8FF);
        c.drawRect(sx - dp(60f), top + dp(2f), sx + dp(60f), bottom - dp(2f), paint);

        int cleared = districtsCleared;
        int current = cleared % DISTRICTS.length;
        int lap = cleared / DISTRICTS.length;
        bold(c, "DISTRICT MAP", w / 2f, top + dp(30f), 20f, TEXT, Paint.Align.CENTER);
        label(c, cleared + " cleared" + (lap > 0 ? "  ·  lap " + (lap + 1) : "")
                        + "  ·  4 waves then the chopper",
                w / 2f, top + dp(50f), 11f, DIM, Paint.Align.CENTER);

        float ny = (top + bottom) / 2f + dp(14f);
        float span = w - pad * 2 - dp(120f);
        float step = span / (DISTRICTS.length - 1);
        float x0 = pad + dp(60f);
        // The road between them.
        paint.setStrokeWidth(dp(3f));
        for (int i = 0; i < DISTRICTS.length - 1; i++) {
            float ax = x0 + i * step;
            float ay = ny + (float) Math.sin(i * 1.1) * dp(34f);
            float bx = x0 + (i + 1) * step;
            float by = ny + (float) Math.sin((i + 1) * 1.1) * dp(34f);
            boolean walked = i < current;
            paint.setColor(walked ? 0xFF35D0BA : 0x33FFFFFF);
            c.drawLine(ax, ay, bx, by, paint);
            if (!walked) {
                // Dashes crawling the other way: the road not taken yet.
                for (int k = 0; k < 4; k++) {
                    float t = (float) (((k * 0.25f) + (sessionSeconds * 0.25) % 0.25) % 1.0);
                    paint.setColor(0x33FF6A5A);
                    c.drawCircle(ax + (bx - ax) * t, ay + (by - ay) * t, dp(2f), paint);
                }
            }
        }
        for (int i = 0; i < DISTRICTS.length; i++) {
            float nx = x0 + i * step;
            float nodeY = ny + (float) Math.sin(i * 1.1) * dp(34f);
            boolean done = i < current;
            boolean here = i == current;
            if (here) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 3);
                Fx.glow(c, nx, nodeY, dp(40f), (((int) (70 + 90 * pulse)) << 24) | 0xFFD27A);
            }
            paint.setColor(done ? 0xFF35D0BA : here ? 0xFFFFD27A : 0xFF2A3446);
            c.drawCircle(nx, nodeY, dp(11f), paint);
            paint.setColor(0xFF0B1017);
            c.drawCircle(nx, nodeY, dp(6f), paint);
            if (done) {
                // A flag planted on a cleared district.
                paint.setColor(0xFF35D0BA);
                c.drawRect(nx - dp(1f), nodeY - dp(26f), nx + dp(1f), nodeY - dp(9f), paint);
                path.reset();
                path.moveTo(nx + dp(1f), nodeY - dp(26f));
                path.lineTo(nx + dp(13f), nodeY - dp(22f));
                path.lineTo(nx + dp(1f), nodeY - dp(18f));
                path.close();
                c.drawPath(path, paint);
            } else if (!here) {
                // Zombies still drifting about in the districts ahead.
                for (int k = 0; k < 3; k++) {
                    float a = (float) (sessionSeconds * 0.6 + k * 2.1 + i);
                    paint.setColor(0x99FF4A4A);
                    c.drawCircle(nx + (float) Math.cos(a) * dp(16f), nodeY + (float) Math.sin(a * 0.7) * dp(9f),
                            dp(2f), paint);
                }
            }
            label(c, DISTRICTS[i], nx, nodeY + dp(30f), 8.5f,
                    done ? ACCENT : here ? TEXT : FAINT, Paint.Align.CENTER);
        }
        // Your marker, crawling through the district you are in.
        float progress = 0f;
        if (phase == Phase.RUNNING) {
            double through = finalChase
                    ? (WAVES_PER_DISTRICT * SAFE_EVERY + finalProgress() * FINAL_METRES)
                    : (runMeters() - districtStart);
            progress = (float) Math.max(0, Math.min(1, through
                    / (WAVES_PER_DISTRICT * SAFE_EVERY + FINAL_METRES)));
        }
        float cx = x0 + (current + Math.min(0.92f, progress)) * step;
        float cy = ny + (float) Math.sin((current + progress) * 1.1) * dp(34f);
        if (current < DISTRICTS.length) {
            float bob = (float) Math.abs(Math.sin(sessionSeconds * 5)) * dp(4f);
            Fx.glow(c, cx, cy - dp(16f) - bob, dp(26f), 0x6635D0BA);
            paint.setColor(ACCENT);
            c.drawCircle(cx, cy - dp(18f) - bob, dp(5f), paint);
            c.drawRect(cx - dp(2f), cy - dp(15f) - bob, cx + dp(2f), cy - dp(6f) - bob, paint);
        }
        label(c, phase == Phase.READY ? "tap anywhere to close  ·  take a stroke to run"
                        : "tap anywhere to close", w / 2f, bottom - dp(16f), 10f, FAINT, Paint.Align.CENTER);
    }

    private void drawFlareButton(Canvas c, float w, float h) {
        flareR = w - dp(16f);
        flareL = flareR - dp(200f);
        flareB = h - dp(56f);
        flareT = flareB - dp(64f);
        boolean ready = flares > 0 && phase == Phase.RUNNING;
        if (ready) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 5);
            Fx.glow(c, (flareL + flareR) / 2f, (flareT + flareB) / 2f, dp(120f),
                    ((int) (60 + 60 * pulse) << 24) | 0xFF5A2A);
        }
        panel(c, flareL, flareT, flareR, flareB, dp(14f), ready ? 0xFF6E2016 : 0xE00D1420,
                ready ? 0xFFFF7A4D : 0xFF2A3A50);
        bold(c, "FLARE", flareL + dp(14f), flareT + dp(26f), 18f, ready ? 0xFFFFE0C0 : DIM, Paint.Align.LEFT);
        // Flares held: little red sticks.
        for (int i = 0; i < MAX_FLARES; i++) {
            float sx = flareL + dp(100f) + i * dp(22f);
            if (i < flares) {
                paint.setColor(0xFFE8432A);
                c.drawRoundRect(sx, flareT + dp(8f), sx + dp(10f), flareT + dp(30f), dp(3f), dp(3f), paint);
                paint.setColor(0xFF8A1E12);
                c.drawRect(sx, flareT + dp(17f), sx + dp(10f), flareT + dp(20f), paint);
                paint.setColor(0x66FFFFFF);
                c.drawRect(sx + dp(1.5f), flareT + dp(10f), sx + dp(3.5f), flareT + dp(28f), paint);
                float sp = 0.7f + 0.3f * (float) Math.sin(sessionSeconds * 11 + i * 2);
                Fx.glow(c, sx + dp(5f), flareT + dp(7f), dp(10f), ((int) (0xB0 * sp) << 24) | 0xFFC060);
                paint.setColor(0xFFFFE0A0);
                c.drawCircle(sx + dp(5f), flareT + dp(7f), dp(3f), paint);
            } else {
                paint.setColor(0x26FFFFFF);
                c.drawRoundRect(sx, flareT + dp(8f), sx + dp(10f), flareT + dp(30f), dp(3f), dp(3f), paint);
            }
        }
        // Charge pips: three hard strokes make a flare.
        for (int i = 0; i < PIPS_PER_FLARE; i++) {
            float px = flareL + dp(20f) + i * dp(16f);
            if (i < chargePips) {
                Fx.glow(c, px, flareB - dp(15f), dp(11f), 0x80FF9A5A);
            }
            paint.setColor(i < chargePips ? 0xFFFF9A5A : 0x33FFFFFF);
            c.drawCircle(px, flareB - dp(15f), dp(5f), paint);
        }
        label(c, "hard strokes > " + Math.round(hardWatts()) + " W", flareL + dp(66f), flareB - dp(11f), 9f,
                FAINT, Paint.Align.LEFT);
    }

    /** Pitch dark but for the torch, the lights of the living, and the flare. Zombies are their eyes. */
    private void drawNight(Canvas c, float w, float h, float youX, float groundY, float houseX, float survX,
                           double sinceFlare, float burstY) {
        float lx = lampX >= 0 ? lampX : youX;
        float ly = lampX >= 0 ? lampY : groundY - 40f * FIGURE_SCALE * dp(1f);
        // 3.29.0: one clip per light hole instead of one path holding all of them. The holes and
        // their union are exactly as before (successive DIFFERENCE clips cut the union). But a
        // single path of circles plus the beam is a complex shape the renderer can only clip with
        // a full-screen mask rasterised every frame; a lone circle or a triangle it can clip
        // analytically in the shader. That holds for up to about four holes; the rare frame with
        // more falls back to a mask, which is no worse than before.
        c.save();
        beamHole.rewind();
        buildBeam(beamHole, lx, ly, beamLen);
        c.clipPath(beamHole, Region.Op.DIFFERENCE);
        int hole = 0;
        clipHole(c, hole++, youX, groundY - dp(60f), dp(105f));
        // Light holes sized to the props, which are drawn at the figures' scale since 3.25.0.
        if (houseX >= 0) {
            clipHole(c, hole++, houseX, groundY - dp(60f), dp(150f));
        }
        if (survX >= 0) {
            clipHole(c, hole++, survX, groundY - dp(150f), dp(140f));
        }
        if (nightDropX >= 0) {
            // The crate burns a beacon, and the parachute is white against the sky.
            clipHole(c, hole++, nightDropX, Math.min(groundY - dp(50f), nightDropY - dp(30f)), dp(130f));
        }
        if (nightWallX >= 0) {
            clipHole(c, hole++, nightWallX, groundY - dp(50f), dp(120f));
        }
        float flareLight = 0f;
        if (sinceFlare >= FLARE_FLIGHT && sinceFlare < FLARE_FLIGHT + 3.0) {
            flareLight = (float) (1 - (sinceFlare - FLARE_FLIGHT) / 3.0);
            clipHole(c, hole++, flareToX, burstY, dp(80f) + dp(520f) * flareLight);
        }
        double sinceFlash = sessionSeconds - lightningAt;
        int darkAlpha = sinceFlash >= 0 && sinceFlash < 0.5 ? 120 : 240;
        paint.setColor((darkAlpha << 24) | 0x030509);
        c.drawRect(-dp(40f), -dp(40f), w + dp(40f), h + dp(40f), paint);
        c.restore();

        // Warm light inside the beam, and a red wash from the flare.
        drawBeamLight(c, groundY, 1.25f);
        if (flareLight > 0) {
            Fx.glow(c, flareToX, burstY, dp(300f), ((int) (130 * flareLight) << 24) | 0xFF3A1A);
        }

        // Fog, thicker at night, drifting through the light and the dark alike.
        float ppm = w / 90f;
        fogPuffs(c, w, groundY - dp(20f), 7, dp(40f), 3.0f, 0.5f, 58, dp(18f), sessionMeters, ppm, 0.5f, 900);
        fogPuffs(c, w, groundY - dp(95f), 5, dp(50f), 3.6f, 0.45f, 34, dp(12f), sessionMeters, ppm, 0.35f, 950);

        // Eyes in the dark.
        for (int i = 0; i < eyeCount; i++) {
            Fx.glow(c, eyeX[i], eyeY[i], dp(12f), 0x88FF2A2A);
            paint.setColor(0xFFFF4A4A);
            c.drawCircle(eyeX[i], eyeY[i], dp(3.2f), paint);
        }
    }

    /** Cuts one round light hole out of the night; each hole is its own path, a lone circle. */
    private void clipHole(Canvas c, int i, float x, float y, float r) {
        Path p = holes[i];
        p.rewind();
        p.addCircle(x, y, r, Path.Direction.CW);
        c.clipPath(p, Region.Op.DIFFERENCE);
    }

    /** The torch cone: forward along the ground, swinging back over your shoulder when something closes. */
    private void buildBeam(Path p, float x, float headY, float len) {
        double a = beamAngle();
        double spread = BEAM_SPREAD;
        float ox = x;
        p.moveTo(ox, headY);
        p.lineTo(ox + (float) Math.cos(a - spread) * len, headY + (float) Math.sin(a - spread) * len);
        p.lineTo(ox + (float) Math.cos(a + spread) * len, headY + (float) Math.sin(a + spread) * len);
        p.close();
    }

    /**
     * The safe house, at the figures' scale: weatherboarded walls with a moonlit corner, a roof with
     * a lit ridge, warm flickering windows, a boarded door with light at the jamb and a porch lamp.
     */
    private void drawSafeHouse(Canvas c, float houseX, float groundY, float dt) {
        boolean in = safe();
        float k = HOUSE_K;
        Fx.glow(c, houseX + dp(10f), groundY - dp(40f), dp(180f), in ? 0x5035D0BA : 0x40FFB45A);
        paint.setColor(0x70000000);
        c.drawOval(houseX - dp(30f) * k, groundY - dp(4f), houseX + dp(36f) * k, groundY + dp(8f), paint);
        c.save();
        c.scale(k, k, houseX, groundY);
        float x = houseX;
        float g = groundY;
        paint.setColor(in ? 0xFF24655C : 0xFF323D4F);
        c.drawRect(x - dp(22f), g - dp(46f), x + dp(22f), g, paint);
        paint.setColor(0x2A000000);
        for (int i = 1; i < 9; i++) {
            float ry = g - dp(46f) + i * dp(5f);
            c.drawRect(x - dp(22f), ry, x + dp(22f), ry + dp(0.8f), paint);
        }
        paint.setColor(in ? 0x6035D0BA : 0x406F8CB8);
        c.drawRect(x + dp(19.5f), g - dp(46f), x + dp(22f), g, paint);
        paint.setColor(0xFF2A3342);
        c.drawRect(x + dp(10f), g - dp(66f), x + dp(17f), g - dp(50f), paint);
        paint.setColor(0xFF3A4558);
        c.drawRect(x + dp(9f), g - dp(68f), x + dp(18f), g - dp(65f), paint);
        path.rewind();
        path.moveTo(x - dp(29f), g - dp(45f));
        path.lineTo(x, g - dp(67f));
        path.lineTo(x + dp(29f), g - dp(45f));
        path.close();
        paint.setColor(0xFF1C2330);
        c.drawPath(path, paint);
        paint.setColor(0x55000000);
        c.drawRect(x - dp(22f), g - dp(46f), x + dp(22f), g - dp(43f), paint);
        limb.setStrokeWidth(dp(1.6f));
        limb.setColor(0xFF51627E);
        c.drawLine(x, g - dp(67f), x + dp(29f), g - dp(45f), limb);
        float fl = 0.85f + 0.15f * (float) Math.sin(sessionSeconds * 7.3);
        int win = ((int) (0x90 * fl) << 24) | 0xFFC05A;
        Fx.glow(c, x - dp(12.5f), g - dp(34f), dp(14f), win);
        Fx.glow(c, x + dp(12.5f), g - dp(34f), dp(14f), win);
        paint.setColor(0xFFFFD27A);
        c.drawRect(x - dp(16f), g - dp(38f), x - dp(9f), g - dp(30f), paint);
        c.drawRect(x + dp(9f), g - dp(38f), x + dp(16f), g - dp(30f), paint);
        paint.setColor(0xFF6A4A2A);
        c.drawRect(x - dp(13f), g - dp(38f), x - dp(12f), g - dp(30f), paint);
        c.drawRect(x - dp(16f), g - dp(34.5f), x - dp(9f), g - dp(33.5f), paint);
        c.drawRect(x + dp(12f), g - dp(38f), x + dp(13f), g - dp(30f), paint);
        c.drawRect(x + dp(9f), g - dp(34.5f), x + dp(16f), g - dp(33.5f), paint);
        paint.setColor(0xFF140F0C);
        c.drawRect(x - dp(6f), g - dp(24f), x + dp(6f), g, paint);
        paint.setColor(in ? 0xFF7FE8D8 : 0xFFFFC870);
        c.drawRect(x - dp(6f), g - dp(24f), x - dp(4.6f), g, paint);
        paint.setColor(0xFF6B5636);
        c.drawRect(x - dp(7f), g - dp(18f), x + dp(7f), g - dp(16f), paint);
        c.drawRect(x - dp(7f), g - dp(9f), x + dp(7f), g - dp(7f), paint);
        Fx.glow(c, x + dp(9f), g - dp(22f), dp(10f), 0xB0FFD27A);
        paint.setColor(0xFFFFF0C0);
        c.drawCircle(x + dp(9f), g - dp(22f), dp(1.6f), paint);
        c.restore();
        label(c, "SAFE HOUSE", houseX, groundY - dp(67f) * k - dp(10f), 8f, in ? ACCENT : DIM, Paint.Align.CENTER);
        smokeAccum += dt * 4f;
        while (smokeAccum >= 1f) {
            smokeAccum -= 1f;
            smoke.spawn(houseX + dp(13.5f) * k, groundY - dp(68f) * k, dp(6f), -dp(20f) - (float) Math.random() * dp(10f),
                    1.8f, dp(8f), 0x557A8494, false);
        }
    }

    /**
     * The extraction helicopter at the end of the final chase: rotor turning, spotlight sweeping the
     * road, a rope ladder swinging. It sits low over a landing pad so it reads as somewhere to reach.
     */
    private void drawChopper(Canvas c, float x, float groundY, float dt) {
        c.save();
        c.scale(CHOPPER_K, CHOPPER_K, x, groundY);
        float hover = (float) Math.sin(sessionSeconds * 1.6) * dp(5f);
        float bodyY = groundY - dp(150f) + hover;
        // Spotlight down onto the road.
        path.reset();
        path.moveTo(x - dp(8f), bodyY + dp(12f));
        path.lineTo(x - dp(70f), groundY + dp(6f));
        path.lineTo(x + dp(70f), groundY + dp(6f));
        path.lineTo(x + dp(8f), bodyY + dp(12f));
        path.close();
        paint.setColor(0x33FFF0C0);
        c.drawPath(path, paint);
        Fx.glow(c, x, groundY - dp(10f), dp(90f), 0x40FFE8A0);
        // Landing pad.
        paint.setColor(0xFF2A3446);
        c.drawOval(x - dp(60f), groundY - dp(12f), x + dp(60f), groundY + dp(8f), paint);
        paint.setColor(0xFFFFD27A);
        c.drawRect(x - dp(3f), groundY - dp(8f), x + dp(3f), groundY + dp(4f), paint);
        c.drawRect(x - dp(12f), groundY - dp(4f), x + dp(12f), groundY, paint);
        // Body, tail and skids.
        paint.setColor(0xFF3E5A48);
        c.drawOval(x - dp(38f), bodyY - dp(20f), x + dp(26f), bodyY + dp(16f), paint);
        c.drawRect(x + dp(20f), bodyY - dp(6f), x + dp(78f), bodyY + dp(2f), paint);
        paint.setColor(0xFF2E4436);
        c.drawRect(x + dp(70f), bodyY - dp(26f), x + dp(76f), bodyY + dp(2f), paint);
        paint.setColor(0xFF2E4436);
        c.drawOval(x - dp(30f), bodyY + dp(2f), x + dp(24f), bodyY + dp(16f), paint);
        paint.setColor(0x665E8A70);
        c.drawOval(x - dp(26f), bodyY - dp(19f), x + dp(16f), bodyY - dp(12f), paint);
        paint.setColor(0xFF9FD8FF);
        c.drawOval(x - dp(36f), bodyY - dp(12f), x - dp(8f), bodyY + dp(8f), paint);
        paint.setColor(0xCCFFFFFF);
        c.drawOval(x - dp(31f), bodyY - dp(9f), x - dp(22f), bodyY - dp(4f), paint);
        paint.setColor(0xFF22303E);
        c.drawRect(x - dp(30f), bodyY + dp(20f), x + dp(18f), bodyY + dp(23f), paint);
        // Rotor: a blur that actually turns.
        float spin = (float) (sessionSeconds * 22);
        paint.setStrokeWidth(dp(3f));
        for (int i = 0; i < 3; i++) {
            float a = spin + i * 2.094f;
            paint.setColor(0xCCC8D4E2);
            c.drawLine(x - dp(6f), bodyY - dp(24f),
                    x - dp(6f) + (float) Math.cos(a) * dp(74f),
                    bodyY - dp(24f) + (float) Math.sin(a) * dp(12f), paint);
        }
        paint.setColor(0xFF1A2230);
        c.drawCircle(x - dp(6f), bodyY - dp(24f), dp(5f), paint);
        // Rope ladder swinging under the door.
        float sway = (float) Math.sin(sessionSeconds * 2.2) * dp(6f);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xFFC9B284);
        c.drawLine(x - dp(24f), bodyY + dp(16f), x - dp(24f) + sway, groundY - dp(30f), paint);
        c.drawLine(x - dp(12f), bodyY + dp(16f), x - dp(12f) + sway, groundY - dp(30f), paint);
        for (int i = 0; i < 5; i++) {
            float t = (i + 1) / 6f;
            float ry = bodyY + dp(16f) + (groundY - dp(30f) - bodyY - dp(16f)) * t;
            c.drawLine(x - dp(24f) + sway * t, ry, x - dp(12f) + sway * t, ry, paint);
        }
        // Beacon.
        if (((int) (sessionSeconds * 3)) % 2 == 0) {
            Fx.glow(c, x + dp(24f), bodyY + dp(12f), dp(20f), 0xAAFF4A4A);
        }
        label(c, safe() ? "EXTRACTION" : "EVAC  ·  " + Math.max(0, Math.round(evacAt - runMeters())) + " m",
                x, bodyY - dp(44f), 11f, ACCENT, Paint.Align.CENTER);
        c.restore();
        smokeAccum += dt * 3f;
        while (smokeAccum >= 1f) {
            smokeAccum -= 1f;
            smoke.spawn(x, groundY - dp(4f) * CHOPPER_K, -dp(40f) - (float) Math.random() * dp(30f), -dp(8f),
                    1.2f, dp(6f), 0x44B0BCCC, false);
        }
    }

    /**
     * The barricade: planks across the road. Draws what is left of it, shaking and shedding splinters
     * while the horde is smashing through, and rubble once it is down.
     */
    private void drawBarricade(Canvas c, float x, float groundY, float planks) {
        int whole = (int) Math.ceil(planks);
        boolean smashing = wallHolding && barricadeHp > 0 && sessionSeconds - barricadeHitAt < 0.25;
        float jitter = smashing ? (float) Math.sin(sessionSeconds * 70) * dp(3f) : 0f;
        paint.setColor(0x66000000);
        c.drawOval(x - dp(34f) * WALL_K, groundY - dp(4f), x + dp(34f) * WALL_K, groundY + dp(6f), paint);
        c.save();
        c.scale(WALL_K, WALL_K, x, groundY);
        // Posts, lit on the moon side.
        paint.setColor(0xFF5A452E);
        c.drawRect(x - dp(26f) + jitter, groundY - dp(62f), x - dp(19f) + jitter, groundY, paint);
        c.drawRect(x + dp(19f) + jitter, groundY - dp(62f), x + dp(26f) + jitter, groundY, paint);
        paint.setColor(0xFF8A6E48);
        c.drawRect(x - dp(21f) + jitter, groundY - dp(62f), x - dp(19f) + jitter, groundY, paint);
        c.drawRect(x + dp(24f) + jitter, groundY - dp(62f), x + dp(26f) + jitter, groundY, paint);
        for (int i = 0; i < whole; i++) {
            float py = groundY - dp(6f) - i * dp(4.2f);
            float tilt = ((i * 7) % 5 - 2) * dp(1.2f);
            float pl = x - dp(30f) + jitter + tilt;
            float pr = x + dp(30f) + jitter + tilt;
            paint.setColor(i % 2 == 0 ? 0xFF9A7B4F : 0xFF876A42);
            c.drawRect(pl, py - dp(4f), pr, py, paint);
            paint.setColor(0x40FFE8C0);
            c.drawRect(pl, py - dp(4f), pr, py - dp(3.3f), paint);
            paint.setColor(0x40000000);
            c.drawRect(pl, py - dp(1.2f), pr, py, paint);
            c.drawRect(pl + dp(12f + (i * 5) % 9), py - dp(2.6f), pl + dp(22f + (i * 5) % 9), py - dp(2f), paint);
        }
        if (whole > 0) {
            // Nail heads catch what light there is.
            paint.setColor(0xFFD9C89A);
            c.drawCircle(x - dp(22f) + jitter, groundY - dp(20f), dp(1.8f), paint);
            c.drawCircle(x + dp(22f) + jitter, groundY - dp(34f), dp(1.8f), paint);
        } else {
            paint.setColor(0xFF6B5636);
            c.drawRect(x - dp(30f), groundY - dp(6f), x + dp(30f), groundY - dp(2f), paint);
            c.drawRect(x - dp(14f), groundY - dp(12f), x + dp(20f), groundY - dp(8f), paint);
        }
        c.restore();
        if (smashing) {
            sparks.spawn(x - dp(26f) * WALL_K, groundY - (dp(20f) + (float) Math.random() * dp(30f)) * WALL_K,
                    -dp(40f) - (float) Math.random() * dp(80f), -dp(60f) - (float) Math.random() * dp(60f),
                    0.7f, dp(2.4f), 0xFFB08A50, true);
        }
        if (wallHolding && barricadeHp > 0) {
            label(c, "HOLDING  " + PersonalBests.formatTime((float) (barricadeHp * SEC_PER_PLANK)),
                    x, groundY - dp(70f) * WALL_K, 10f, 0xFFD6A46A, Paint.Align.CENTER);
        } else if (whole > 0) {
            label(c, whole + " PLANKS", x, groundY - dp(70f) * WALL_K, 9f, 0xFFD6A46A, Paint.Align.CENTER);
        }
    }

    /** A chevron at the right edge while the crate is still beyond it, with the distance to run. */
    private void drawDropMarker(Canvas c, float w, float groundY) {
        float x = w - dp(30f);
        float y = groundY - dp(120f);
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 7);
        Fx.glow(c, x, y, dp(46f), (((int) (60 + 70 * pulse)) << 24) | 0xFFB132);
        paint.setColor(WARN);
        path.reset();
        path.moveTo(x - dp(12f), y - dp(14f));
        path.lineTo(x + dp(12f), y);
        path.lineTo(x - dp(12f), y + dp(14f));
        path.close();
        c.drawPath(path, paint);
        bold(c, Math.max(0, Math.round(dropAt - runMeters())) + " m", x - dp(6f), y + dp(34f), 13f,
                WARN, Paint.Align.RIGHT);
        label(c, "SUPPLY", x - dp(6f), y - dp(24f), 9f, WARN, Paint.Align.RIGHT);
    }

    /**
     * The supply crate: a parachute for the first couple of seconds, then a crate on a smoke beacon
     * with a countdown ring burning down around it.
     */
    private void drawDrop(Canvas c, float x, float groundY, float h, float dt) {
        double since = sessionSeconds - dropSpawnedAt;
        float fall = (float) Math.min(1.0, since / 2.5);
        float y = groundY - (1 - fall) * h * 0.85f;
        nightDropY = y;
        float left = (float) Math.max(0, dropDeadline - sessionSeconds);
        float frac = (float) Math.max(0, Math.min(1, left / DROP_WINDOW));
        int tint = dropLoot == LOOT_MEDKIT ? 0xFFE04A4A : dropLoot == LOOT_PLANKS ? 0xFFD6A46A : 0xFFFF7A4D;
        if (fall >= 1f) {
            paint.setColor(0x66000000);
            c.drawOval(x - dp(30f) * CRATE_K, groundY - dp(4f), x + dp(32f) * CRATE_K, groundY + dp(6f), paint);
        }
        c.save();
        c.scale(CRATE_K, CRATE_K, x, y);
        if (fall < 1f) {
            // Canopy.
            paint.setColor(0xFFE8EDF5);
            c.drawArc(x - dp(42f), y - dp(76f), x + dp(42f), y - dp(8f), 180, 180, true, paint);
            paint.setColor(0xFFB9C4D4);
            c.drawArc(x - dp(14f), y - dp(76f), x + dp(14f), y - dp(8f), 180, 180, true, paint);
            paint.setStrokeWidth(dp(1.6f));
            paint.setColor(0xFFDCE4EF);
            c.drawLine(x - dp(40f), y - dp(40f), x - dp(10f), y - dp(14f), paint);
            c.drawLine(x + dp(40f), y - dp(40f), x + dp(10f), y - dp(14f), paint);
        } else {
            // Beacon smoke and a pulse on the ground.
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6);
            Fx.glow(c, x, groundY - dp(10f), dp(70f), (((int) (70 + 80 * pulse)) << 24) | (tint & 0x00FFFFFF));
            dropSmokeAccum += dt * 8f;
            while (dropSmokeAccum >= 1f) {
                dropSmokeAccum -= 1f;
                smoke.spawn(x + dp(20f) * CRATE_K, groundY - dp(12f) * CRATE_K, dp(6f), -dp(26f), 1.6f, dp(7f),
                        0x55FF9A6A, false);
            }
        }
        // Crate: planks, a lit top edge, iron corners.
        paint.setColor(0xFF7E6136);
        c.drawRect(x - dp(20f), y - dp(28f), x + dp(20f), y, paint);
        paint.setColor(0x30000000);
        c.drawRect(x - dp(20f), y - dp(21.5f), x + dp(20f), y - dp(21f), paint);
        c.drawRect(x - dp(20f), y - dp(7f), x + dp(20f), y - dp(6.5f), paint);
        paint.setColor(0xFFA88850);
        c.drawRect(x - dp(20f), y - dp(28f), x + dp(20f), y - dp(26.5f), paint);
        paint.setColor(0xFF5E4726);
        c.drawRect(x - dp(20f), y - dp(16f), x + dp(20f), y - dp(12f), paint);
        c.drawRect(x - dp(3f), y - dp(28f), x + dp(3f), y, paint);
        paint.setColor(0xFF3A3F48);
        c.drawRect(x - dp(20f), y - dp(28f), x - dp(16f), y - dp(24f), paint);
        c.drawRect(x + dp(16f), y - dp(28f), x + dp(20f), y - dp(24f), paint);
        c.drawRect(x - dp(20f), y - dp(4f), x - dp(16f), y, paint);
        c.drawRect(x + dp(16f), y - dp(4f), x + dp(20f), y, paint);
        paint.setColor(tint);
        c.drawRect(x - dp(12f), y - dp(24f), x - dp(6f), y - dp(18f), paint);
        if (dropLoot == LOOT_MEDKIT) {
            paint.setColor(0xFFFFFFFF);
            c.drawRect(x + dp(4f), y - dp(24f), x + dp(16f), y - dp(21f), paint);
            c.drawRect(x + dp(8.5f), y - dp(28f), x + dp(11.5f), y - dp(17f), paint);
        }
        // Countdown ring.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3.5f));
        paint.setColor(0x33FFFFFF);
        c.drawArc(x - dp(34f), y - dp(48f), x + dp(34f), y + dp(20f), 0, 360, false, paint);
        paint.setColor(frac > 0.4f ? ACCENT : frac > 0.18f ? WARN : BAD);
        c.drawArc(x - dp(34f), y - dp(48f), x + dp(34f), y + dp(20f), -90, 360 * frac, false, paint);
        paint.setStyle(Paint.Style.FILL);
        bold(c, tenths(left) + "s", x, y - dp(58f), 14f,
                frac > 0.18f ? TEXT : BAD, Paint.Align.CENTER);
        label(c, dropLoot == LOOT_MEDKIT ? "MEDKIT" : dropLoot == LOOT_PLANKS ? "PLANKS" : "FLARES",
                x, y - dp(70f), 9f, tint, Paint.Align.CENTER);
        c.restore();
    }

    /** A wrecked car with a survivor on the roof, waving, a lighter held up in the dark. */
    private void drawWreck(Canvas c, float sx, float groundY, double threat) {
        paint.setColor(0x70000000);
        c.drawOval(sx - dp(50f) * CAR_K, groundY - dp(4f), sx + dp(52f) * CAR_K, groundY + dp(7f), paint);
        c.save();
        c.scale(CAR_K, CAR_K, sx, groundY);
        // A rusted-out car: body, cabin, a moonlit roofline, rust, smashed glass and a flat.
        paint.setColor(0xFF4A3A34);
        c.drawRoundRect(sx - dp(46f), groundY - dp(28f), sx + dp(46f), groundY - dp(8f), dp(6f), dp(6f), paint);
        paint.setColor(0xFF3A2E2A);
        c.drawRoundRect(sx - dp(26f), groundY - dp(44f), sx + dp(20f), groundY - dp(26f), dp(6f), dp(6f), paint);
        paint.setColor(0x60A9B8CC);
        c.drawRect(sx - dp(22f), groundY - dp(44f), sx + dp(16f), groundY - dp(43f), paint);
        c.drawRect(sx - dp(44f), groundY - dp(28f), sx + dp(44f), groundY - dp(27f), paint);
        paint.setColor(0xFF6A3E26);
        c.drawCircle(sx - dp(34f), groundY - dp(16f), dp(4f), paint);
        c.drawCircle(sx + dp(12f), groundY - dp(13f), dp(3f), paint);
        c.drawCircle(sx + dp(30f), groundY - dp(20f), dp(2.5f), paint);
        paint.setColor(0x40000000);
        c.drawRect(sx - dp(4f), groundY - dp(26f), sx - dp(3f), groundY - dp(9f), paint);
        paint.setColor(0xFF1C2230);
        c.drawRect(sx - dp(21f), groundY - dp(40f), sx - dp(4f), groundY - dp(29f), paint);
        c.drawRect(sx, groundY - dp(40f), sx + dp(15f), groundY - dp(29f), paint);
        limb.setStrokeWidth(dp(0.8f));
        limb.setColor(0x99A9C1E6);
        c.drawLine(sx + dp(3f), groundY - dp(38f), sx + dp(9f), groundY - dp(32f), limb);
        c.drawLine(sx + dp(9f), groundY - dp(32f), sx + dp(13f), groundY - dp(36f), limb);
        c.drawLine(sx - dp(18f), groundY - dp(31f), sx - dp(10f), groundY - dp(38f), limb);
        paint.setColor(0xFF111111);
        c.drawCircle(sx - dp(28f), groundY - dp(7f), dp(8f), paint);
        c.drawOval(sx + dp(19f), groundY - dp(13f), sx + dp(37f), groundY, paint);
        paint.setColor(0xFF3A3A3A);
        c.drawCircle(sx - dp(28f), groundY - dp(7f), dp(3.5f), paint);
        c.drawCircle(sx + dp(28f), groundY - dp(6f), dp(3f), paint);
        if (((int) (sessionSeconds * 2)) % 2 == 0) {
            Fx.glow(c, sx + dp(44f), groundY - dp(22f), dp(22f), 0xAAFFB02A);
            paint.setColor(0xFFFFD27A);
            c.drawCircle(sx + dp(44f), groundY - dp(22f), dp(2f), paint);
        }
        c.restore();
        float roof = groundY - dp(44f) * CAR_K;
        drawFigure(c, sx - dp(4f) * CAR_K, roof, survivorShirt, 0f, 0f, K_SURVIVOR, true);
        boolean clear = threat >= RESCUE_CLEAR;
        label(c, NAMES[survivorName] + (clear ? " - COMING!" : " - TOO CLOSE, HIDING?"), sx,
                roof - 50f * FIGURE_SCALE * 0.9f * dp(1f), 10f, clear ? 0xFF8FB4FF : WARN, Paint.Align.CENTER);
        if (bubbleWho == WHO_WAITING) {
            spkX = sx;
            spkY = roof - 58f * FIGURE_SCALE * 0.9f * dp(1f);
        }
    }

    /* ---------- 3.25.0 graphics: the torch ---------- */

    /** Beam direction: forward along the road, swinging back over your shoulder when something closes. */
    private double beamAngle() {
        return 0.20 + (Math.PI - 0.40) * lookBack;
    }

    /**
     * The headlamp's light, added to the scene rather than painted over it: a warm cone that fades
     * with distance, a brighter core, dust motes drifting in it, and a pool where it meets the road.
     * Anything inside it - a zombie, a gravestone, the fog - comes out brighter, which is what a
     * torch does and what the flat grey wedge it replaces did not.
     */
    private void drawBeamLight(Canvas c, float groundY, float strength) {
        if (lampX < 0 || beamShader == null) {
            return;
        }
        double a = beamAngle();
        float flicker = 0.9f + 0.06f * (float) Math.sin(sessionSeconds * 17) + 0.04f * (float) Math.sin(sessionSeconds * 5.3);
        int alpha = (int) Math.min(255f, 255f * flicker * strength);
        c.save();
        // The road is seen side-on: the light stops at its near edge instead of spilling down the screen.
        c.clipRect(-dp(80f), -dp(80f), sceneW + dp(80f), groundY + dp(34f));
        c.translate(lampX, lampY);
        c.rotate((float) Math.toDegrees(a));
        light.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        light.setAlpha(alpha);
        light.setShader(beamShader);
        c.drawPath(beamCone, light);
        light.setShader(beamCoreShader);
        c.drawPath(beamCore, light);
        light.setShader(null);
        float spreadT = (float) Math.tan(BEAM_SPREAD);
        light.setColor(0xFFFFF0C8);
        for (int i = 0; i < 12; i++) {
            float u = (float) ((hash(i * 17 + 3) + sessionSeconds * (0.05 + 0.04 * hash(i * 5 + 1))) % 1.0);
            float mx = beamLen * (0.1f + 0.85f * u);
            float my = mx * spreadT * (hash(i * 11 + 7) * 2f - 1f) * 0.85f
                    + (float) Math.sin(sessionSeconds * 1.3 + i) * dp(6f);
            light.setAlpha((int) (alpha * 0.55f * (1f - u)));
            c.drawCircle(mx, my, dp(1.8f), light);
        }
        c.restore();
        // The pool of light on the road, along the lower edge of the cone.
        double r = a + (Math.cos(a) >= 0 ? 0.6 : -0.6) * BEAM_SPREAD;
        double sinR = Math.sin(r);
        if (sinR > 0.05) {
            float dist = (float) Math.min(beamLen * 0.85, (groundY - lampY) / sinR);
            float px = lampX + (float) Math.cos(r) * dist;
            float k = 1f - 0.6f * dist / beamLen;
            light.setColor(0xFFFFFFFF);
            light.setAlpha((int) (alpha * 0.6f * k));
            light.setShader(poolShader);
            c.save();
            c.translate(px, groundY + dp(8f));
            c.scale(1.9f, 0.24f);
            c.drawCircle(0, 0, poolR, light);
            c.restore();
            light.setShader(null);
        }
    }

    /* ---------- 3.25.0 graphics: the scene cache ---------- */

    /** Builds every cached shape and gradient for this view size. Runs once, not per frame. */
    private void ensureScene(float w, float h) {
        if (w == sceneW && h == sceneH) {
            return;
        }
        sceneW = w;
        sceneH = h;
        float groundY = h * GROUND_K;
        Shader.TileMode clamp = Shader.TileMode.CLAMP;

        // Stars, kept clear of the moon's halo.
        float mx = w * 0.80f;
        float my = h * 0.20f;
        float keep = dp(160f);
        int n = 0;
        for (int k = 0; n < STARS && k < STARS * 4; k++) {
            float sx = hash(k * 3 + 1) * w;
            float sy = hash(k * 3 + 2) * groundY * 0.72f;
            float dx = sx - mx;
            float dy = sy - my;
            if (dx * dx + dy * dy < keep * keep) {
                continue;
            }
            float r = hash(k * 3 + 3);
            starX[n] = sx;
            starY[n] = sy;
            starR[n] = dp(1.0f) + r * r * dp(1.8f);
            starA[n] = 90 + (int) (hash(k * 7 + 5) * 150);
            n++;
        }
        starCount = n;

        fogR = dp(100f);
        fogShader = new RadialGradient(0, 0, fogR, new int[] {0xFFC9D4E6, 0x8CC9D4E6, 0x00C9D4E6},
                new float[] {0f, 0.45f, 1f}, clamp);
        float mr = dp(30f);
        moonShader = new RadialGradient(mr * 0.35f, -mr * 0.35f, mr * 1.5f,
                new int[] {0xFFFFFFFF, 0xFFE6ECF4, 0xFFA2B0C4}, new float[] {0f, 0.5f, 1f}, clamp);
        groundShader = new LinearGradient(0, groundY, 0, h, new int[] {0xFF1D2B20, 0xFF121B15, 0xFF060A08},
                new float[] {0f, 0.35f, 1f}, clamp);
        pathShader = new LinearGradient(0, groundY - dp(3f), 0, groundY + dp(32f), 0xFF3B3B37, 0xFF1D1F1C, clamp);
        bottomShader = new LinearGradient(0, h - dp(78f), 0, h, 0x00060B12, 0xD0060B12, clamp);
        glossShader = new LinearGradient(0, 0, 0, GLOSS_UNIT,
                new int[] {0x30FFFFFF, 0x0AFFFFFF, 0x00000000, 0x2E000000},
                new float[] {0f, 0.48f, 0.52f, 1f}, clamp);

        beamLen = dp(560f);
        float spreadT = (float) Math.tan(BEAM_SPREAD);
        beamCone.rewind();
        beamCone.moveTo(0, -dp(5f));
        beamCone.lineTo(beamLen, -beamLen * spreadT);
        beamCone.lineTo(beamLen, beamLen * spreadT);
        beamCone.lineTo(0, dp(5f));
        beamCone.close();
        beamCore.rewind();
        beamCore.moveTo(0, -dp(3f));
        beamCore.lineTo(beamLen * 0.8f, -beamLen * 0.8f * spreadT * 0.42f);
        beamCore.lineTo(beamLen * 0.8f, beamLen * 0.8f * spreadT * 0.42f);
        beamCore.lineTo(0, dp(3f));
        beamCore.close();
        beamShader = new LinearGradient(0, 0, beamLen, 0, new int[] {0x5CFFEBB8, 0x26FFE2A6, 0x00FFE2A6},
                new float[] {0f, 0.4f, 1f}, clamp);
        beamCoreShader = new LinearGradient(0, 0, beamLen * 0.8f, 0, 0x5AFFF4D6, 0x00FFF0C8, clamp);
        poolR = dp(110f);
        poolShader = new RadialGradient(0, 0, poolR, new int[] {0x99FFE6B0, 0x40FFE6B0, 0x00FFE6B0},
                new float[] {0f, 0.5f, 1f}, clamp);

        buildTrees();
        buildStones();
        buildTorsos();
        int[] skins = {0xFFF1C27D, 0xFFE8B98A, 0xFF8DB386, 0xFFB4C85A, 0xFF5E8F66};
        for (int k = 0; k < 5; k++) {
            float r = headUnits(k) * figureUnit(k);
            headShader[k] = new RadialGradient(0.35f * r, -0.4f * r, 1.45f * r,
                    new int[] {tone(skins[k], 1.35f), skins[k], tone(skins[k], 0.5f)},
                    new float[] {0f, 0.45f, 1f}, clamp);
        }
        bakeScenery();
    }

    /* ---------- 3.29.0: baked scenery (see the note on STRIP_S) ---------- */

    /** Bat sprite cell, in dp about the bat's body: half its width, and how far up and down. */
    private static final float BAT_HALF_W = 17f;
    private static final float BAT_UP = 15f;
    private static final float BAT_DOWN = 11f;
    /** Chevron sprite cell, in dp either side of its centre. */
    private static final float CHEV_HALF = 9f;

    /** {@code j} mod {@code n}, never negative (Math.floorMod is API 24; this app runs on 23). */
    private static int wrap(int j, int n) {
        int m = j % n;
        return m < 0 ? m + n : m;
    }

    /**
     * Bakes every static layer for this view size. Runs from ensureScene, so once per game screen;
     * it allocates, which is fine here and nowhere in the frame loop. A few hundred milliseconds
     * on the tablet, inside the first frame, while the district map is up.
     */
    private void bakeScenery() {
        if (strips[L_RIDGE] != null) {
            return;   // nothing baked depends on the view size, only on dp: once per game
        }
        stripS = STRIP_S / Math.max(1f, dp(1f) / 1.5f);
        // Bake-only paints, so the live ones keep whatever state the frame loop expects.
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
        ln.setStyle(Paint.Style.STROKE);
        ln.setStrokeCap(Paint.Cap.ROUND);
        ln.setStrokeJoin(Paint.Join.ROUND);

        ridgeP = Math.round(4.0 * Math.PI * dp(260f));
        strips[L_RIDGE] = bakeStrip(L_RIDGE, ridgeP, -dp(178f), dp(182f), true, p, ln);
        strips[L_HILLS] = bakeStrip(L_HILLS, (float) (3.0 * Math.PI * dp(160f)), -dp(93f), dp(97f), true, p, ln);

        // The far wood: as tall as its largest tree (0.55 x 1.25 of the shape), standing 2dp up.
        RectF all = new RectF();
        RectF one = new RectF();
        for (int k = 0; k < 3; k++) {
            treeShape[k].computeBounds(one, true);
            if (k == 0) {
                all.set(one);
            } else {
                all.union(one);
            }
        }
        float woodK = 0.55f * 1.25f;
        float woodTop = -dp(2f) + all.top * woodK - dp(4f);
        float woodBottom = -dp(2f) + Math.max(0f, all.bottom) * woodK + dp(4f);
        strips[L_WOOD] = bakeStrip(L_WOOD, WOOD_N * dp(240f), woodTop, woodBottom - woodTop, true, p, ln);

        strips[L_GRAVES] = bakeStrip(L_GRAVES, GRAVE_N * dp(118f), -dp(90f), dp(97f), false, p, ln);
        strips[L_FENCE] = bakeStrip(L_FENCE, FENCE_BARS * dp(15f), -dp(50f), dp(52f), false, p, ln);
        for (int lane = 0; lane < 3; lane++) {
            float laneY = dp(3f + 9f * lane);
            strips[L_LANE0 + lane] = bakeStrip(L_LANE0 + lane, LANE_N[lane] * dp(60f + 16f * lane),
                    laneY - dp(22f), dp(38f), false, p, ln);
        }
        bakeTrees(p);
        bakeSprites(p, ln);
    }

    /**
     * One period of a layer, drawn by {@link #paintLayer} into bitmaps no wider than
     * {@link #STRIP_MAX_PX}. Coordinates are pre-zoom pixels with the road's edge at y = 0.
     */
    private Strip bakeStrip(int layer, float period, float top, float height, boolean alphaOnly, Paint p, Paint ln) {
        Strip st = new Strip();
        st.period = period;
        st.top = top;
        st.height = height;
        st.alphaOnly = alphaOnly;
        int totalPx = (int) Math.ceil(period * stripS);
        int n = Math.max(1, (totalPx + STRIP_MAX_PX - 1) / STRIP_MAX_PX);
        st.chunkW = period / n;
        int bw = Math.max(1, (int) Math.ceil(st.chunkW * stripS));
        int bh = Math.max(1, (int) Math.ceil(height * stripS));
        st.chunks = new Bitmap[n];
        for (int i = 0; i < n; i++) {
            Bitmap b = Bitmap.createBitmap(bw, bh, alphaOnly ? Bitmap.Config.ALPHA_8 : Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            // Exactly one chunk's width onto exactly the bitmap, so the tiles meet without a seam.
            cv.scale(bw / st.chunkW, bh / height);
            cv.translate(-i * st.chunkW, -top);
            paintLayer(cv, layer, period, p, ln);
            b.prepareToDraw();
            st.chunks[i] = b;
        }
        return st;
    }

    /**
     * Scrolls a baked layer: the same offset arithmetic the live layer used, so it sits and moves
     * exactly where the live one did. Tiles are drawn edge to edge with a filtered, non-antialiased
     * paint, so every pixel belongs to exactly one tile and no seam can blend in.
     */
    private void drawStrip(Canvas c, Strip st, double offsetPx, float groundY, int colour, float left, float right) {
        if (st == null) {
            return;
        }
        float off = (float) (offsetPx % st.period);
        if (off < 0f) {
            off += st.period;
        }
        float x0 = -off;
        while (x0 > left) {
            x0 -= st.period;
        }
        bmp.setColor(st.alphaOnly ? colour : 0xFFFFFFFF);
        float top = groundY + st.top;
        float bottom = top + st.height;
        for (; x0 < right; x0 += st.period) {
            for (int i = 0; i < st.chunks.length; i++) {
                float cx = x0 + i * st.chunkW;
                if (cx + st.chunkW < left || cx > right) {
                    continue;
                }
                stripDst.set(cx, top, cx + st.chunkW, bottom);
                c.drawBitmap(st.chunks[i], null, stripDst, bmp);
            }
        }
    }

    /** The nearer hills' height above the road at strip position {@code u}; repeats every pi x 160dp. */
    private float hillsLocal(float u) {
        return -dp(40f) - (float) Math.abs(Math.sin(u / dp(160f)) * dp(50f));
    }

    /**
     * Draws one period of a layer for baking, by the code that used to draw it live every frame,
     * with each hash-driven index taken modulo the layer's repeat. Items just outside the period
     * are drawn too, so whatever crosses a tile's edge is whole on both sides of the seam. Alpha
     * layers are drawn in opaque black: only their coverage is kept, the colour comes at draw time.
     */
    private void paintLayer(Canvas cv, int layer, float period, Paint p, Paint ln) {
        p.setStyle(Paint.Style.FILL);
        if (layer == L_RIDGE || layer == L_HILLS) {
            // A polyline at about the live path's 40dp step, which now divides the period exactly.
            int n = Math.max(1, Math.round(period / dp(40f)));
            float step = period / n;
            Path outline = new Path();
            outline.moveTo(-step, dp(4f));
            for (int i = -1; i <= n + 1; i++) {
                float u = i * step;
                outline.lineTo(u, layer == L_RIDGE ? ridgeLocal(u) : hillsLocal(u));
            }
            outline.lineTo((n + 1) * step, dp(4f));
            outline.close();
            p.setColor(0xFF000000);
            cv.drawPath(outline, p);
        } else if (layer == L_WOOD) {
            float gap = dp(240f);
            int seed = 101;
            float base = -dp(2f);
            p.setColor(0xFF000000);
            for (int j = -2; j < WOOD_N + 2; j++) {
                int k = wrap(j, WOOD_N);
                if (hash(k * 7 + seed) < 0.25f) {
                    continue;
                }
                float jx = j * gap + (hash(k * 13 + seed) - 0.5f) * gap * 0.6f;
                float sc = 0.55f * (0.8f + 0.45f * hash(k * 5 + seed));
                Path shape = treeShape[Math.min(2, (int) (hash(k * 3 + seed) * 3))];
                cv.save();
                cv.translate(jx, base);
                cv.scale(hash(k * 11 + seed) < 0.5f ? -sc : sc, sc);
                cv.drawPath(shape, p);
                cv.restore();
            }
        } else if (layer == L_GRAVES) {
            float sGap = dp(118f);
            for (int j = -1; j <= GRAVE_N; j++) {
                int k = wrap(j, GRAVE_N);
                float sx = j * sGap + (hash(k * 17 + 5) - 0.5f) * dp(50f);
                float sc = 0.85f + 0.4f * hash(k * 19 + 3);
                float tilt = (hash(k * 23 + 9) - 0.5f) * 12f;
                int type = Math.min(3, (int) (hash(k * 29 + 1) * 4));
                float base = -dp(3f) + hash(k * 31) * dp(4f);
                p.setColor(0x55000000);
                cv.drawOval(sx - dp(20f) * sc, base - dp(3f), sx + dp(24f) * sc, base + dp(3f), p);
                cv.save();
                cv.translate(sx, base);
                cv.rotate(tilt);
                cv.scale(sc, sc);
                cv.translate(dp(2.4f), -dp(1.4f));
                p.setColor(0xFF4E5B72);
                cv.drawPath(stoneShape[type], p);
                cv.translate(-dp(2.4f), dp(1.4f));
                p.setColor(0xFF262F3E);
                cv.drawPath(stoneShape[type], p);
                cv.restore();
                if (hash(k * 37 + 2) < 0.16f) {
                    // The candle's stick; its flame and glow flicker live in drawBackdrop.
                    float fx = sx + dp(22f) * sc;
                    p.setColor(0xFFD8CFB0);
                    cv.drawRect(fx - dp(1.6f), base - dp(9f), fx + dp(1.6f), base, p);
                }
            }
        } else if (layer == L_FENCE) {
            float bar = dp(15f);
            float fb = -dp(1f);
            float ft = -dp(36f);
            ln.setStrokeWidth(dp(2.2f));
            ln.setColor(0xFF0A0E16);
            for (int j = -1; j <= FENCE_BARS; j++) {
                // The fallen sections: whole groups of nine bars missing, as before.
                if (hash(wrap(j, FENCE_BARS) / 9 * 13 + 5) < 0.12f) {
                    continue;
                }
                cv.drawLine(j * bar, fb, j * bar, ft, ln);
            }
            p.setColor(0xFF0A0E16);
            cv.drawRect(-bar, ft + dp(5f), period + bar, ft + dp(8f), p);
            cv.drawRect(-bar, fb - dp(9f), period + bar, fb - dp(6f), p);
            p.setColor(0x4A5A6E8E);
            cv.drawRect(-bar, ft + dp(5f), period + bar, ft + dp(6f), p);
            float pGap = bar * 7;
            for (int m = -1; m <= FENCE_BARS / 7; m++) {
                float x = m * pGap;
                p.setColor(0xFF0A0E16);
                cv.drawRect(x - dp(3.5f), ft - dp(4f), x + dp(3.5f), fb, p);
                cv.drawCircle(x, ft - dp(7f), dp(4.5f), p);
                p.setColor(0x665A6E8E);
                cv.drawRect(x + dp(2f), ft - dp(4f), x + dp(3.5f), fb, p);
                cv.drawCircle(x + dp(1.5f), ft - dp(8.5f), dp(1.6f), p);
            }
        } else {
            int lane = layer - L_LANE0;
            int items = LANE_N[lane];
            float pg = dp(60f + 16f * lane);
            float laneY = dp(3f + 9f * lane);
            float big = 0.85f + 0.3f * lane;
            ln.setStrokeWidth(dp(2f));
            ln.setColor(0xFF33452F);
            for (int j = -1; j <= items; j++) {
                int k = wrap(j, items) + lane * 7919;
                float hx = hash(k * 41 + 7);
                float px = j * pg + hx * pg * 0.8f;
                float py = laneY + hash(k * 43 + 1) * dp(7f);
                if (hx < 0.55f) {
                    float r = (dp(2.5f) + hash(k * 47) * dp(4f)) * big;
                    p.setColor(0xFF242522);
                    cv.drawOval(px - r * 1.4f, py - r * 0.8f, px + r * 1.4f, py + r * 0.6f, p);
                    p.setColor(0xFF575A5C);
                    cv.drawOval(px - r * 0.5f, py - r * 0.8f, px + r * 1.1f, py - r * 0.15f, p);
                } else {
                    cv.drawLine(px, py, px - dp(5f) * big, py - dp(10f) * big, ln);
                    cv.drawLine(px, py, px + dp(1f), py - dp(13f) * big, ln);
                    cv.drawLine(px, py, px + dp(6f) * big, py - dp(9f) * big, ln);
                }
            }
        }
    }

    /** Each dead-tree shape as an alpha bitmap at {@link #TREE_S}x, with the rect it fills. */
    private void bakeTrees(Paint p) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        for (int k = 0; k < 3; k++) {
            RectF b = new RectF();
            treeShape[k].computeBounds(b, true);
            b.inset(-dp(2f), -dp(2f));
            int bw = Math.max(1, (int) Math.ceil(b.width() * TREE_S));
            int bh = Math.max(1, (int) Math.ceil(b.height() * TREE_S));
            Bitmap bm = Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8);
            Canvas cv = new Canvas(bm);
            cv.scale(bw / b.width(), bh / b.height());
            cv.translate(-b.left, -b.top);
            cv.drawPath(treeShape[k], p);
            // Near trees draw at about half this size: mip levels keep thin branches from crawling.
            bm.setHasMipMap(true);
            bm.prepareToDraw();
            treeBmp[k] = bm;
            treeDst[k] = b;
        }
    }

    /** The bat wing poses and the two gap chevrons, as alpha sprite sheets at 2x. */
    private void bakeSprites(Paint p, Paint ln) {
        float s = 2f;
        int cw = (int) Math.ceil(dp(2f * BAT_HALF_W) * s);
        int ch = (int) Math.ceil(dp(BAT_UP + BAT_DOWN) * s);
        Bitmap sheet = Bitmap.createBitmap(cw * BAT_POSES, ch, Bitmap.Config.ALPHA_8);
        Canvas cv = new Canvas(sheet);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        float sp = dp(15f);
        for (int i = 0; i < BAT_POSES; i++) {
            // The live wing, unchanged, at bx = by = 0 and this pose's flap.
            float flap = dp(8f) * (-1f + 2f * i / (BAT_POSES - 1));
            batPath.rewind();
            batPath.moveTo(0, -dp(2f));
            batPath.quadTo(-sp * 0.5f, -flap - dp(5f), -sp, -flap);
            batPath.lineTo(-sp * 0.72f, -flap * 0.4f + dp(1f));
            batPath.lineTo(-sp * 0.45f, -flap * 0.25f + dp(3f));
            batPath.lineTo(-sp * 0.2f, dp(1.5f));
            batPath.lineTo(0, dp(3f));
            batPath.lineTo(sp * 0.2f, dp(1.5f));
            batPath.lineTo(sp * 0.45f, -flap * 0.25f + dp(3f));
            batPath.lineTo(sp * 0.72f, -flap * 0.4f + dp(1f));
            batPath.lineTo(sp, -flap);
            batPath.quadTo(sp * 0.5f, -flap - dp(5f), 0, -dp(2f));
            batPath.close();
            cv.save();
            cv.translate(i * cw, 0);
            cv.scale(cw / dp(2f * BAT_HALF_W), ch / dp(BAT_UP + BAT_DOWN));
            cv.translate(dp(BAT_HALF_W), dp(BAT_UP));
            cv.drawPath(batPath, p);
            cv.drawCircle(0, 0, dp(3.2f), p);
            cv.restore();
        }
        sheet.setHasMipMap(true);
        sheet.prepareToDraw();
        batSheet = sheet;

        int cc = (int) Math.ceil(dp(2f * CHEV_HALF) * s);
        Bitmap chev = Bitmap.createBitmap(cc * 2, cc, Bitmap.Config.ALPHA_8);
        cv = new Canvas(chev);
        ln.setStrokeWidth(dp(3.5f));
        ln.setColor(0xFF000000);
        float hw = dp(5f);
        float hh = dp(6f);
        Path one = new Path();
        for (int cell = 0; cell < 2; cell++) {
            // Cell 0 points right (closing), cell 1 left (pulling away), as the live stroke did.
            float dir = cell == 0 ? 1f : -1f;
            one.rewind();
            one.moveTo(-hw * dir, -hh);
            one.lineTo(hw * dir, 0);
            one.lineTo(-hw * dir, hh);
            cv.save();
            cv.translate(cell * cc, 0);
            cv.scale(cc / dp(2f * CHEV_HALF), cc / dp(2f * CHEV_HALF));
            cv.translate(dp(CHEV_HALF), dp(CHEV_HALF));
            cv.drawPath(one, ln);
            cv.restore();
        }
        chev.setHasMipMap(true);
        chev.prepareToDraw();
        chevSheet = chev;
    }

    /** One figure unit in pixels: the brute is half as big again, survivors a little smaller. */
    private float figureUnit(int kind) {
        return dp(FIGURE_SCALE) * (kind == K_BRUTE ? 1.5f : kind == K_SURVIVOR ? 0.9f : 1f);
    }

    private static float headUnits(int kind) {
        return kind == K_BRUTE ? 4.8f : kind == K_RUNNER ? 5.2f : kind == K_WALKER ? 5.8f : 5.6f;
    }

    private static float torsoUnits(int kind) {
        return kind == K_BRUTE ? 17.8f : kind == K_WALKER ? 16.2f : kind == K_RUNNER ? 15.5f : 15.6f;
    }

    /** Dead trees: a tapered trunk that forks into gnarled branches, deterministic per variant. */
    private void buildTrees() {
        float tall = dp(150f);
        for (int k = 0; k < 3; k++) {
            Path p = new Path();
            p.moveTo(-0.11f * tall, 0);
            p.lineTo(-0.035f * tall, -0.10f * tall);
            p.lineTo(0.035f * tall, -0.10f * tall);
            p.lineTo(0.11f * tall, 0);
            p.close();
            branch(p, 0, 0, (hash(k * 31 + 1) - 0.5f) * 0.16f, tall * (0.36f + 0.08f * hash(k * 31 + 2)),
                    0.085f * tall, 4, k * 97 + 11);
            treeShape[k] = p;
        }
    }

    /** One limb as a tapered quad, then two or three children off its tip. Same winding throughout. */
    private void branch(Path p, float x, float y, float ang, float len, float wid, int depth, int seed) {
        float ex = x + (float) Math.sin(ang) * len;
        float ey = y - (float) Math.cos(ang) * len;
        float nx = (float) Math.cos(ang);
        float ny = (float) Math.sin(ang);
        float w0 = wid * 0.5f;
        float w1 = wid * 0.32f;
        p.moveTo(x - nx * w0, y - ny * w0);
        p.lineTo(ex - nx * w1, ey - ny * w1);
        p.lineTo(ex + nx * w1, ey + ny * w1);
        p.lineTo(x + nx * w0, y + ny * w0);
        p.close();
        if (depth == 0) {
            return;
        }
        int kids = hash(seed) > 0.6f ? 3 : 2;
        for (int i = 0; i < kids; i++) {
            float spread = 0.42f + hash(seed * 5 + i) * 0.5f;
            float a = ang + (i == 0 ? -spread : i == 1 ? spread : (hash(seed * 9 + i) - 0.5f) * 0.4f);
            a = Math.max(-1.35f, Math.min(1.35f, a));   // never past horizontal: dead trees reach, they do not droop
            branch(p, ex, ey, a, len * (0.55f + hash(seed * 7 + i) * 0.25f), wid * 0.62f, depth - 1,
                    seed * 4 + i + 1);
        }
    }

    /** Headstone, cross, obelisk and slab, base centred on the origin. */
    private void buildStones() {
        float u = dp(1f);
        Path p0 = new Path();
        p0.moveTo(-15 * u, 0);
        p0.lineTo(-15 * u, -30 * u);
        p0.quadTo(-15 * u, -45 * u, 0, -45 * u);
        p0.quadTo(15 * u, -45 * u, 15 * u, -30 * u);
        p0.lineTo(15 * u, 0);
        p0.close();
        Path p1 = new Path();
        p1.addRect(-4 * u, -58 * u, 4 * u, -4 * u, Path.Direction.CW);
        p1.addRect(-15 * u, -46 * u, 15 * u, -38 * u, Path.Direction.CW);
        p1.addRect(-11 * u, -7 * u, 11 * u, 0, Path.Direction.CW);
        Path p2 = new Path();
        p2.moveTo(-9 * u, -6 * u);
        p2.lineTo(-7 * u, -52 * u);
        p2.lineTo(0, -63 * u);
        p2.lineTo(7 * u, -52 * u);
        p2.lineTo(9 * u, -6 * u);
        p2.close();
        p2.addRect(-13 * u, -7 * u, 13 * u, 0, Path.Direction.CW);
        Path p3 = new Path();
        p3.moveTo(-21 * u, 0);
        p3.lineTo(-21 * u, -22 * u);
        p3.quadTo(-21 * u, -29 * u, -13 * u, -29 * u);
        p3.quadTo(0, -37 * u, 13 * u, -29 * u);
        p3.quadTo(21 * u, -29 * u, 21 * u, -22 * u);
        p3.lineTo(21 * u, 0);
        p3.close();
        stoneShape[0] = p0;
        stoneShape[1] = p1;
        stoneShape[2] = p2;
        stoneShape[3] = p3;
    }

    /**
     * Torsos in hip-local coordinates (up is -y, the direction of travel +x), per figure kind.
     * 3.29.0: built in figure units and scaled by the canvas when drawn. A path whose own
     * coordinates stay small (here under 20 units) is one the renderer caches once as a distance
     * field and reuses at any size and angle; the brute's torso, built in pixels, was over that
     * limit and was re-rasterised on the CPU every frame it leaned.
     */
    private void buildTorsos() {
        for (int k = 0; k < 5; k++) {
            float s = 1f;
            Path p = new Path();
            if (k == K_YOU || k == K_SURVIVOR) {
                p.moveTo(-4.4f * s, 0.5f * s);
                p.lineTo(-5.0f * s, -12f * s);
                p.quadTo(-5.2f * s, -15.5f * s, -1.5f * s, -15.6f * s);
                p.lineTo(2.5f * s, -15.6f * s);
                p.quadTo(5.8f * s, -15.4f * s, 5.4f * s, -12f * s);
                p.lineTo(4.6f * s, 0.5f * s);
            } else if (k == K_RUNNER) {
                p.moveTo(-3.6f * s, 1f * s);
                p.lineTo(-2f * s, -0.6f * s);
                p.lineTo(-0.5f * s, 1.6f * s);
                p.lineTo(1.2f * s, -0.4f * s);
                p.lineTo(3.8f * s, 1.2f * s);
                p.lineTo(4.4f * s, -12f * s);
                p.quadTo(4.6f * s, -15.4f * s, 1.5f * s, -15.5f * s);
                p.lineTo(-2f * s, -15.5f * s);
                p.quadTo(-4.8f * s, -15f * s, -4.6f * s, -11.5f * s);
            } else if (k == K_BRUTE) {
                p.moveTo(-6.2f * s, 1.5f * s);
                p.lineTo(-4f * s, -0.5f * s);
                p.lineTo(-2f * s, 2f * s);
                p.lineTo(0.5f * s, -0.2f * s);
                p.lineTo(3f * s, 2.2f * s);
                p.lineTo(5f * s, 0f);
                p.lineTo(6.8f * s, 1.6f * s);
                p.lineTo(9.6f * s, -11f * s);
                p.quadTo(10.6f * s, -17.4f * s, 4.5f * s, -17.8f * s);
                p.lineTo(-4f * s, -17.8f * s);
                p.quadTo(-10.6f * s, -17.2f * s, -9f * s, -10.5f * s);
            } else {
                // Walker: a hunched back and a hem torn into rags.
                p.moveTo(-5.4f * s, 1.2f * s);
                p.lineTo(-3.4f * s, -0.8f * s);
                p.lineTo(-1.8f * s, 2.2f * s);
                p.lineTo(0.2f * s, -0.4f * s);
                p.lineTo(2.2f * s, 2.4f * s);
                p.lineTo(4f * s, -0.2f * s);
                p.lineTo(5.6f * s, 1.6f * s);
                p.lineTo(5.6f * s, -12f * s);
                p.quadTo(5.2f * s, -16.2f * s, 1f * s, -16.2f * s);
                p.lineTo(-2.5f * s, -16.2f * s);
                p.quadTo(-7.4f * s, -15.6f * s, -6.6f * s, -10.5f * s);
            }
            p.close();
            torsoShape[k] = p;
        }
    }

    /* ---------- 3.25.0 graphics: sky and scenery ---------- */

    /** Night sky: deep at the top, a moonlit haze at the horizon, stars, the moon and drifting cloud. */
    private void drawSky(Canvas c, float w, float h, float groundY, float danger, float dq) {
        int skyTop = blend(0xFF070D1A, 0xFF2E0709, dq);
        if (skyShader == null || skyTop != skyShaderTop || h != skyShaderH) {
            int mid = blend(0xFF111B30, 0xFF3A0F12, dq);
            int horizon = blend(0xFF2B3C5E, 0xFF5E2220, dq);
            skyShader = new LinearGradient(0, 0, 0, groundY, new int[] {skyTop, mid, horizon},
                    new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
            skyShaderTop = skyTop;
            skyShaderH = h;
        }
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(skyShader);
        // 3.29.0: down to just past the road, not the whole view. The ground is drawn over
        // everything below groundY anyway; 100dp covers the camera's roll (+-4 deg, ~66 px at the
        // screen edge) and the shake, so no pixel is ever left unpainted.
        c.drawRect(0, 0, w, Math.min(h, groundY + dp(100f)), paint);
        paint.setShader(null);

        // Stars, fading as the sky reddens.
        float t = (float) sessionSeconds;
        float starFade = 1f - 0.7f * dq;
        paint.setColor(0xFFDCE6F5);
        for (int i = 0; i < starCount; i++) {
            float tw = 0.55f + 0.45f * (float) Math.sin(t * (1.1f + (i % 5) * 0.37f) + i * 2.17f);
            paint.setAlpha((int) (starA[i] * tw * starFade));
            c.drawCircle(starX[i], starY[i], starR[i], paint);
        }
        paint.setAlpha(255);

        // The moon: a wide halo, a shaded disc with craters, and a blood tint as the horde closes.
        float mx = w * 0.80f;
        float my = h * 0.20f;
        float mr = dp(30f);
        int halo = blend(0xFFAFC4E8, 0xFFFF6A4D, dq) & 0x00FFFFFF;
        Fx.glow(c, mx, my, dp(230f), 0x20000000 | halo);
        Fx.glow(c, mx, my, dp(95f), 0x50000000 | halo);
        c.save();
        c.translate(mx, my);
        shade.setColor(0xFFFFFFFF);
        shade.setShader(moonShader);
        c.drawCircle(0, 0, mr, shade);
        shade.setShader(null);
        paint.setColor(0x2A304866);
        c.drawCircle(-mr * 0.30f, -mr * 0.15f, mr * 0.22f, paint);
        c.drawCircle(mr * 0.25f, mr * 0.30f, mr * 0.16f, paint);
        c.drawCircle(-mr * 0.05f, mr * 0.47f, mr * 0.12f, paint);
        c.drawCircle(mr * 0.38f, -mr * 0.38f, mr * 0.10f, paint);
        if (danger > 0.02f) {
            paint.setColor(0xFFFF5A3A);
            paint.setAlpha((int) (danger * 130));
            c.drawCircle(0, 0, mr, paint);
            paint.setAlpha(255);
        }
        c.restore();

        // Thin cloud drifting across, now and then over the moon itself.
        shade.setColor(0xFFFFFFFF);
        shade.setShader(fogShader);
        float span = w + dp(900f);
        for (int i = 0; i < 4; i++) {
            float cx = span - (float) ((hash(i * 7 + 400) * span + sessionSeconds * dp(5f + i * 2.5f)) % span)
                    - dp(450f);
            float cy = h * (0.08f + 0.22f * hash(i * 5 + 401));
            shade.setAlpha(40 + (int) (30 * hash(i * 3 + 402)));
            c.save();
            c.translate(cx, cy);
            c.scale(3.6f + hash(i * 11 + 403) * 1.6f, 0.40f);
            c.drawCircle(0, 0, fogR, shade);
            c.restore();
        }
        shade.setShader(null);
    }

    private float ridgeY(float x, double scroll, float ppm, float groundY) {
        return groundY + ridgeLocal((x + scroll * ppm * 0.06) % ridgeP);
    }

    /**
     * Height of the far ridge above the road at strip position {@code u}. 3.29.0: periodic in
     * {@link #ridgeP} (two long waves) so it can be baked into a repeating strip; the second wave
     * runs 2.5x the first instead of 2.3x, which is what makes it repeat. Same heights, same feel.
     */
    private float ridgeLocal(double u) {
        double wx = u * (4.0 * Math.PI) / ridgeP;
        return -dp(100f) - (0.5f + 0.5f * (float) Math.sin(wx)) * dp(55f)
                - (0.5f + 0.5f * (float) Math.sin(wx * 2.5 + 1.3)) * dp(20f);
    }

    /**
     * Everything between the sky and the road, back to front, each layer slower and hazier than the
     * one in front of it: bats, a far ridge with a church, hills with eyes in them, a far wood, the
     * graveyard, a fog bank, near trees, the cemetery railing, the road, and the field in front.
     */
    private void drawBackdrop(Canvas c, float w, float h, float groundY, float ppm, double scroll, float dt) {
        float t = (float) sessionSeconds;

        // Bats. 3.29.0: each wing pose is a cell of one baked sheet, so the five bats are five
        // quads of one texture (one batched draw) instead of a new path every frame.
        bmp.setColor(0xFF04060B);
        float batCellW = batSheet.getWidth() / (float) BAT_POSES;
        for (int i = 0; i < batX.length; i++) {
            batX[i] -= batSpeed[i] * dt;
            if (batX[i] < -0.05f) {
                batX[i] = 1.05f;
                batY[i] = 0.10f + (float) Math.random() * 0.3f;
            }
            float bx = batX[i] * w;
            float by = batY[i] * h + (float) Math.sin(t * 2 + i) * dp(10f);
            float flapK = (float) Math.sin(t * 14 + i * 2);
            int pose = Math.round((flapK + 1f) * 0.5f * (BAT_POSES - 1));
            spriteSrc.set(Math.round(pose * batCellW), 0, Math.round((pose + 1) * batCellW), batSheet.getHeight());
            spriteDst.set(bx - dp(BAT_HALF_W), by - dp(BAT_UP), bx + dp(BAT_HALF_W), by + dp(BAT_DOWN));
            c.drawBitmap(batSheet, spriteSrc, spriteDst, bmp);
        }

        // Far ridge, palest: it sits deepest in the haze. Baked (3.29.0).
        float stripL = -dp(120f);
        float stripR = w + dp(120f);
        drawStrip(c, strips[L_RIDGE], scroll * ppm * 0.06, groundY, 0xFF19233A, stripL, stripR);
        float churchGap = dp(1900f);
        float cOff = (float) ((scroll * ppm * 0.06) % churchGap);
        for (float cx = dp(700f) - cOff; cx < w + dp(100f); cx += churchGap) {
            if (cx > -dp(100f)) {
                drawChurch(c, cx, ridgeY(cx, scroll, ppm, groundY) + dp(10f));
            }
        }

        // Nearer hills. Baked (3.29.0).
        drawStrip(c, strips[L_HILLS], scroll * ppm * 0.15, groundY, 0xFF111A2A, stripL, stripR);

        // Glowing eyes blinking in the dark between the hills.
        for (int i = 0; i < 6; i++) {
            float ex = (float) (((i * 311 + 90) - scroll * ppm * 0.25) % (w + dp(200f)));
            if (ex < 0) {
                ex += w + dp(200f);
            }
            boolean open = ((int) (t * 1.3 + i * 0.7)) % 4 != 0;
            if (open) {
                float ey = groundY - dp(28f) - (i % 3) * dp(12f);
                int col = i % 2 == 0 ? 0xFFFFD23A : 0xFFFF4D4D;
                Fx.glow(c, ex + dp(4f), ey, dp(12f), 0x60000000 | (col & 0x00FFFFFF));
                paint.setColor(col);
                c.drawCircle(ex, ey, dp(2.2f), paint);
                c.drawCircle(ex + dp(8f), ey, dp(2.2f), paint);
            }
        }

        // A far wood, hazy. Baked (3.29.0).
        drawStrip(c, strips[L_WOOD], scroll * ppm * 0.25, groundY, 0xFF121A2A, stripL, stripR);

        // The graveyard: stones of four shapes, leaning, lit on the moon's side, a candle here and
        // there. 3.29.0: the stones and candle sticks are baked; the flames and their glow flicker
        // live, at the same places (the strip and this loop share one periodic index).
        drawStrip(c, strips[L_GRAVES], scroll * ppm * 0.3, groundY, 0xFFFFFFFF, stripL, stripR);
        float sGap = dp(118f);
        double so = scroll * ppm * 0.3;
        float sOff = (float) (so % sGap);
        int s0 = (int) Math.floor(so / sGap);
        for (int j = -1; ; j++) {
            float x = j * sGap - sOff;
            if (x > w + sGap) {
                break;
            }
            int k = wrap(s0 + j, GRAVE_N);
            if (hash(k * 37 + 2) < 0.16f) {
                float sx = x + (hash(k * 17 + 5) - 0.5f) * dp(50f);
                float sc = 0.85f + 0.4f * hash(k * 19 + 3);
                float base = groundY - dp(3f) + hash(k * 31) * dp(4f);
                float fx = sx + dp(22f) * sc;
                float flick = 0.7f + 0.3f * (float) Math.sin(t * 9 + s0 + j);
                Fx.glow(c, fx, base - dp(12f), dp(24f), ((int) (0x70 * flick) << 24) | 0xFFB050);
                paint.setColor(0xFFFFD27A);
                c.drawCircle(fx, base - dp(11.5f) - flick * dp(0.8f), dp(1.8f), paint);
            }
        }

        // A fog bank between the graves and the near trees.
        fogPuffs(c, w, groundY - dp(26f), 6, dp(26f), 3.2f, 0.52f, 58, dp(10f), scroll, ppm, 0.35f, 300);

        // Near trees, darkest, swaying a little.
        drawTreeRow(c, w, groundY + dp(2f), scroll * ppm * 0.45, dp(380f), 1.05f, 0xFF070A11, 211, true);

        // The cemetery railing: bars, two rails, posts with ball finials, a gap where it has fallen.
        // 3.29.0: baked - it was ~125 round-capped bars, each one a path the renderer built.
        drawStrip(c, strips[L_FENCE], scroll * ppm * 0.6, groundY, 0xFFFFFFFF, stripL, stripR);

        // The ground, receding into the dark, and the road you run on.
        shade.setColor(0xFFFFFFFF);
        shade.setShader(groundShader);
        // Oversized so the camera's roll never shows its edge.
        c.drawRect(-dp(260f), groundY, w + dp(260f), h + dp(260f), shade);
        shade.setShader(pathShader);
        c.drawRect(-dp(20f), groundY - dp(2f), w + dp(20f), groundY + dp(30f), shade);
        shade.setShader(null);
        paint.setColor(0x5A8FA6C8);
        c.drawRect(-dp(20f), groundY - dp(2f), w + dp(20f), groundY - dp(0.5f), paint);
        paint.setColor(0x66000000);
        c.drawRect(-dp(20f), groundY + dp(30f), w + dp(20f), groundY + dp(33f), paint);

        // 3.26.0: the road has depth. Pebbles and tufts in three lanes, the far edge (where the
        // houses stand) slowest and the near edge fastest, so the ground streams under your feet.
        // 3.29.0: each lane is baked (about 200 pebble and tuft draws a frame before).
        for (int lane = 0; lane < 3; lane++) {
            drawStrip(c, strips[L_LANE0 + lane], scroll * ppm * (1.4f + 0.8f * lane), groundY, 0xFFFFFFFF,
                    stripL, stripR);
        }

        // The field in front of the road, in two bands, each faster than the one behind it: grass
        // clumps, the odd grave, a moonlit puddle.
        for (int band = 0; band < 2; band++) {
            float par = band == 0 ? 2.8f : 3.9f;
            float fg = dp(band == 0 ? 190f : 240f);
            float y0 = groundY + dp(band == 0 ? 46f : 82f);
            float ySpan = dp(band == 0 ? 26f : 40f);
            float big = band == 0 ? 1f : 1.25f;
            double fgo = scroll * ppm * par;
            float fgOff = (float) (fgo % fg);
            int g0 = (int) Math.floor(fgo / fg);
            for (int j = -1; ; j++) {
                float x = j * fg - fgOff;
                if (x > w + fg) {
                    break;
                }
                int k = g0 + j + band * 104729;
                float hk = hash(k * 53 + 11);
                float gx = x + hash(k * 59 + 3) * fg * 0.7f;
                float gy = y0 + hash(k * 61 + 5) * ySpan;
                if (hk < 0.22f) {
                    int type = Math.min(3, (int) (hash(k * 67) * 4));
                    float sc = (1.4f + 0.3f * hash(k * 71)) * big;
                    c.save();
                    c.translate(gx, gy);
                    c.rotate((hash(k * 73) - 0.5f) * 16f);
                    c.scale(sc, sc);
                    c.translate(dp(1.6f), -dp(1f));
                    paint.setColor(0xFF1E2A2C);
                    c.drawPath(stoneShape[type], paint);
                    c.translate(-dp(1.6f), dp(1f));
                    paint.setColor(0xFF0A100D);
                    c.drawPath(stoneShape[type], paint);
                    c.restore();
                } else if (hk < 0.34f) {
                    paint.setColor(0x26A9C1E6);
                    c.drawOval(gx - dp(46f) * big, gy - dp(6f), gx + dp(46f) * big, gy + dp(6f), paint);
                    paint.setColor(0x40DCE6F5);
                    c.drawOval(gx - dp(14f), gy - dp(1.5f), gx + dp(22f), gy + dp(1.5f), paint);
                } else if (hk < 0.8f) {
                    float sway = (float) Math.sin(t * 1.2 + k) * dp(4f);
                    limb.setStrokeWidth(dp(3f) * big);
                    limb.setColor(band == 0 ? 0xFF0C150F : 0xFF080E0A);
                    for (int b = 0; b < 5; b++) {
                        float bxo = (b - 2f) * dp(5f) * big;
                        float len = (dp(22f) + hash(k * 7 + b) * dp(24f)) * big;
                        c.drawLine(gx + bxo, gy, gx + bxo * 1.8f + sway, gy - len, limb);
                    }
                }
            }
        }
    }

    /**
     * A row of dead trees from the cached shapes, mirrored and scaled per tree, with gaps. 3.29.0:
     * drawn from the baked tree bitmaps - as paths, under the camera's changing zoom and the sway,
     * each tree was re-rasterised on the CPU and re-uploaded every frame. The far wood row
     * ({@code sway} false) is baked whole into a strip and no longer comes through here.
     */
    private void drawTreeRow(Canvas c, float w, float base, double offsetPx, float gap, float scale, int colour,
                             int seed, boolean sway) {
        float off = (float) (offsetPx % gap);
        int k0 = (int) Math.floor(offsetPx / gap);
        bmp.setColor(colour);
        for (int j = -1; ; j++) {
            float x = j * gap - off;
            if (x > w + gap) {
                break;
            }
            int k = k0 + j;
            if (hash(k * 7 + seed) < 0.25f) {
                continue;
            }
            float jx = x + (hash(k * 13 + seed) - 0.5f) * gap * 0.6f;
            float sc = scale * (0.8f + 0.45f * hash(k * 5 + seed));
            int shape = Math.min(2, (int) (hash(k * 3 + seed) * 3));
            c.save();
            c.translate(jx, base);
            if (sway) {
                c.rotate((float) Math.sin(sessionSeconds * 0.7 + k) * 0.8f);
            }
            c.scale(hash(k * 11 + seed) < 0.5f ? -sc : sc, sc);
            c.drawBitmap(treeBmp[shape], null, treeDst[shape], bmp);
            c.restore();
        }
    }

    /** A ruined church on the far ridge, one window still lit. */
    private void drawChurch(Canvas c, float x, float base) {
        paint.setColor(0xFF19233A);
        c.drawRect(x - dp(34f), base - dp(30f), x + dp(20f), base, paint);
        path.rewind();
        path.moveTo(x - dp(37f), base - dp(30f));
        path.lineTo(x - dp(8f), base - dp(45f));
        path.lineTo(x + dp(22f), base - dp(30f));
        path.close();
        c.drawPath(path, paint);
        c.drawRect(x + dp(14f), base - dp(62f), x + dp(30f), base, paint);
        path.rewind();
        path.moveTo(x + dp(12f), base - dp(62f));
        path.lineTo(x + dp(22f), base - dp(94f));
        path.lineTo(x + dp(32f), base - dp(62f));
        path.close();
        c.drawPath(path, paint);
        c.drawRect(x + dp(21f), base - dp(106f), x + dp(23f), base - dp(93f), paint);
        c.drawRect(x + dp(17.5f), base - dp(102f), x + dp(26.5f), base - dp(100f), paint);
        float flick = 0.75f + 0.25f * (float) Math.sin(sessionSeconds * 3.1 + x * 0.01);
        Fx.glow(c, x + dp(22f), base - dp(48f), dp(18f), ((int) (0x90 * flick) << 24) | 0xFFC060);
        paint.setColor(0xFFE8B060);
        c.drawRect(x + dp(20f), base - dp(53f), x + dp(24f), base - dp(44f), paint);
    }

    /**
     * Soft fog: one cached radial gradient drawn as stretched ellipses, drifting with the wind and
     * scrolling with the ground at {@code par}. Breathes in and out so the bank is never still.
     */
    private void fogPuffs(Canvas c, float w, float baseY, int count, float spanY, float sx, float sy, int alpha,
                          float drift, double scroll, float ppm, float par, int seed) {
        if (fogShader == null) {
            return;
        }
        float wrap = w + fogR * sx * 2.4f;
        shade.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        shade.setShader(fogShader);
        for (int i = 0; i < count; i++) {
            float x = (float) ((hash(seed + i * 13) * wrap + scroll * ppm * par
                    + sessionSeconds * drift * (0.7 + 0.6 * hash(seed + i * 7))) % wrap);
            x = wrap - x - fogR * sx * 1.2f;
            float y = baseY + (hash(seed + i * 5) - 0.5f) * spanY + (float) Math.sin(sessionSeconds * 0.4 + i) * dp(4f);
            float k = 0.75f + 0.5f * hash(seed + i * 3);
            shade.setAlpha((int) (alpha * (0.7f + 0.3f * (float) Math.sin(sessionSeconds * 0.3 + i * 1.7))));
            c.save();
            c.translate(x, y);
            c.scale(sx * k, sy * k);
            c.drawCircle(0, 0, fogR, shade);
            c.restore();
        }
        shade.setShader(null);
    }

    /* ---------- 3.26.0 animation: camera, drive and juice ---------- */

    /** Smallest of the three: clamps to 0..1. */
    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }

    /**
     * Screen pixels for {@code m} metres of gap. Steep near you (about 30 px a metre, so the last
     * ten metres are big) and compressed far out, so even the 140 m maximum keeps the pack on screen.
     * The linear term keeps a far gap still visibly changing as it opens or closes.
     */
    private float sepScreen(float m) {
        float g = Math.max(0f, m);
        float k = sceneW > 0 ? sceneW / 1896f : 1f;
        return k * (2.2f * g + 1000f * g / (g + 35f));
    }

    /** The same distance in pre-zoom pixels, which is what the world is drawn in. */
    private float behind(float m) {
        return sepScreen(m) / camZ;
    }

    /** Pre-zoom x of a point on the route: linear ahead of you, the compressed gap behind. */
    private float worldX(double worldM, float youX, float ppm) {
        double d = worldM - runMeters();
        return d >= 0 ? youX + (float) d * ppm : youX - behind((float) -d);
    }

    /**
     * The rower's body, read off {@link #strokePhase()}: {@code drive} snaps to 1 within a tenth of
     * a second of the paddle starting to accelerate and eases back to 0 through the recovery. The
     * runner's cadence, lean, stride, bound and place in the frame all follow it, so the figure
     * pushes off when the rower does.
     */
    private void stepDrive(float vdt, float speed) {
        if (vdt <= 0f) {
            return;
        }
        float sp = strokePhase();
        boolean rising = sp > prevPhase + 0.0005f;
        if (rising && !wasRising && sp < 0.4f) {
            catchPending = true;
        }
        wasRising = rising;
        prevPhase = sp;
        float target = rising ? 1f : 0f;
        drive += (target - drive) * (1f - (float) Math.exp(-(rising ? 14f : 3.2f) * vdt));
        youStride += speed * 3.0f * vdt * (0.8f + 0.5f * drive);
    }

    /**
     * Camera: the shown gap follows the real one quickly (so a flare's shove reads as a shove), the
     * zoom pulls in as the nearest zombie closes and relaxes as you pull away, and the runner's place
     * keeps the pair centred. The closing rate feeds the chevrons and the HUD arrow.
     */
    private void stepCamera(float dt, float vdt, float w, double threat) {
        float g = (float) gap;
        if (dispGap < 0f) {
            dispGap = g;
        }
        dispGap += (g - dispGap) * (1f - (float) Math.exp(-7f * vdt));
        float th = (float) threat;
        stepTrend(dt, th);
        float close = clamp01(1f - th / 45f);
        close = close * close * (3f - 2f * close);
        float zt = 1.16f + 0.30f * close;
        if (bruteState == 1) {
            zt += 0.06f * windK();
        } else if (bruteState == 2) {
            zt += 0.04f;
        }
        if (grabbedSeconds > 0) {
            zt += 0.06f;
        }
        if (phase == Phase.CAUGHT) {
            zt = 1.5f;
        }
        camZ += (zt - camZ) * (1f - (float) Math.exp(-1.6f * vdt));
        float sep = sepScreen(dispGap);
        float rt = Math.max(w * 0.56f, Math.min(w * 0.72f, w * 0.53f + sep * 0.5f));
        if (camR < 0f) {
            camR = rt;
        }
        camR += (rt - camR) * (1f - (float) Math.exp(-2.2f * vdt));
        // Roll: a damped spring that the big hits kick.
        rollV += (-140f * roll - 15f * rollV) * vdt;
        roll += rollV * vdt;
        roll = Math.max(-4f, Math.min(4f, roll));
    }

    /** Which way the gap is going, smoothed: the arrow beside the figure and the chevrons read it. */
    private void stepTrend(float dt, float th) {
        if (dt > 0f) {
            if (haveLastThreat) {
                float r = Math.max(-6f, Math.min(6f, (th - lastThreat) / dt));
                threatRate += (r - threatRate) * (1f - (float) Math.exp(-dt / 0.6f));
            }
            lastThreat = th;
            haveLastThreat = true;
        }
        if (phase != Phase.RUNNING) {
            threatRate *= 0.9f;
        }
    }

    /** Watches the brute's state for the moments the animation needs: wind-up start, launch, impact. */
    private void trackBrute() {
        if (bruteState != prevBruteState) {
            if (bruteState == 1) {
                windStart = sessionSeconds;
                windDur = Math.max(0.3, bruteUntil - sessionSeconds);
                bruteHit = false;
            } else if (bruteState == 2 && prevBruteState == 1) {
                bruteLaunchPending = true;
            }
            prevBruteState = bruteState;
        }
        if (bruteState == 2 && !bruteHit && phase == Phase.RUNNING && gap - bruteLead < 0.8) {
            bruteHit = true;
            bruteImpactPending = true;
        }
    }

    /** 0 at the brute's roar, 1 the instant before it charges. */
    private float windK() {
        return bruteState == 1 ? clamp01((float) ((sessionSeconds - windStart) / windDur)) : 0f;
    }

    private void resetFig() {
        figSize = 1f;
        figSX = 1f;
        figSY = 1f;
        figRot = 0f;
        figLean = 0f;
        figReach = 0f;
        figDrive = 0f;
        figShade = 1f;
        figShield = false;
    }

    /** Where a point drawn inside the current figure's transform lands outside it. */
    private float figMapX(float px, float py) {
        float dx = (px - figX0) * figKX;
        float dy = (py - figY0) * figKY;
        return figX0 + dx * figCos - dy * figSin;
    }

    private float figMapY(float px, float py) {
        float dx = (px - figX0) * figKX;
        float dy = (py - figY0) * figKY;
        return figY0 + dx * figSin + dy * figCos;
    }

    /** A shock ring: on the ground ({@code flat}) or in the air. Drawn by {@link #drawRings}. */
    private void ring(float x, float y, float r, float dur, int col, boolean flat) {
        int i = ringNext;
        ringNext = (ringNext + 1) % RINGS;
        ringX[i] = x;
        ringY[i] = y;
        ringR[i] = r;
        ringDur[i] = dur;
        ringT0[i] = sessionSeconds;
        ringCol[i] = col;
        ringFlat[i] = flat;
    }

    private void drawRings(Canvas c) {
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < RINGS; i++) {
            double age = sessionSeconds - ringT0[i];
            if (ringDur[i] <= 0f || age < 0 || age > ringDur[i]) {
                continue;
            }
            float k = (float) (age / ringDur[i]);
            float e = 1f - (1f - k) * (1f - k) * (1f - k);
            paint.setStrokeWidth(dp(2f) + dp(7f) * (1f - k));
            paint.setColor(ringCol[i]);
            paint.setAlpha((int) (220 * (1f - k)));
            c.save();
            c.translate(ringX[i], ringY[i]);
            if (ringFlat[i]) {
                c.scale(1f, 0.26f);
            }
            c.drawCircle(0, 0, Math.max(1f, ringR[i] * e), paint);
            c.restore();
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
    }

    /** Horizontal speed streaks trailing off something moving fast; flicker so they read as motion. */
    private void drawStreaks(Canvas c, float x, float top, float bottom, float k, int col) {
        int tick = (int) (sessionSeconds * 14);
        limb.setStrokeWidth(dp(3f));
        limb.setColor(col);
        limb.setAlpha((int) (120 * clamp01(k)));
        for (int i = 0; i < 4; i++) {
            float yy = top + (bottom - top) * (0.12f + 0.25f * i);
            float len = dp(40f) + dp(70f) * hash(i * 13 + tick * 7);
            float off = dp(14f) * hash(i * 29 + tick * 3);
            c.drawLine(x - off - len, yy, x - off, yy, limb);
        }
        limb.setAlpha(255);
    }

    /**
     * The gap, painted on the road from the nearest zombie to you. Red chevrons race toward you while
     * it closes, green ones stream back at them while you pull away, both faster the faster it moves.
     * This is the one thing the old frame never showed: which way the chase is going right now.
     */
    private void drawGapRibbon(Canvas c, float fromX, float toX, float groundY, float vdt) {
        float sp = dp(38f);
        chevPhase = (chevPhase - threatRate * vdt * dp(110f)) % (sp * 64f);
        float l = Math.min(fromX, toX) + dp(24f);
        float r = Math.max(fromX, toX) - dp(28f);
        float mag = clamp01(Math.abs(threatRate) / 0.5f);
        if (r - l < dp(40f) || mag < 0.08f) {
            return;
        }
        boolean closingNow = threatRate < 0f;
        int col = closingNow ? 0xFFFF4A3A : 0xFF35D0BA;
        float y = groundY + dp(15f);
        paint.setColor(col);
        paint.setAlpha((int) (40 * mag));
        c.drawRoundRect(l, y - dp(8f), r, y + dp(8f), dp(8f), dp(8f), paint);
        paint.setAlpha(255);
        float off = chevPhase % sp;
        if (off < 0) {
            off += sp;
        }
        // 3.29.0: each chevron is a quad of one baked sprite (both directions on one sheet), tinted
        // like the stroke it replaces. As one stroked path rebuilt every frame across the whole gap,
        // the renderer had to rasterise it on the CPU and upload it, every frame.
        int cell = closingNow ? 0 : 1;
        int cw = chevSheet.getWidth() / 2;
        spriteSrc.set(cell * cw, 0, (cell + 1) * cw, chevSheet.getHeight());
        bmp.setColor(col);
        bmp.setAlpha((int) (90 + 140 * mag));
        float half = dp(CHEV_HALF);
        for (float x = l + off; x < r; x += sp) {
            spriteDst.set(x - half, y - half, x + half, y + half);
            c.drawBitmap(chevSheet, spriteSrc, spriteDst, bmp);
        }
        bmp.setAlpha(255);
    }

    /**
     * The mass of the horde behind the named walkers: shambling silhouettes, bobbing on their own
     * gait, arms out, one red eye each - so the threat reads as a crowd, not as six people.
     */
    private void drawMass(Canvas c, float hordeX, float groundY, float viewL) {
        int body = 0xFF0B0E17;
        int rim = 0xFF262C40;
        limb.setStrokeWidth(dp(8f));
        for (int i = 0; i < MASS; i++) {
            float mx = hordeX - dp(270f) - i * dp(46f) - hash(i * 7 + 3) * dp(20f);
            if (mx < viewL - dp(60f)) {
                break;
            }
            float ph = walkStride * (1.3f + 0.4f * hash(i * 5 + 1)) + i * 2.3f;
            float bob = Math.abs((float) Math.sin(ph)) * dp(6f);
            float sc = 0.8f + 0.22f * hash(i * 11 + 2);
            float base = groundY - dp(26f);
            float top = base - dp(120f) * sc - bob;
            float hipY = base - dp(44f) * sc - bob;
            float stride = (float) Math.sin(ph) * dp(12f) * sc;
            limb.setColor(body);
            c.drawLine(mx, hipY, mx + stride, base, limb);
            c.drawLine(mx, hipY, mx - stride, base, limb);
            float hx = mx + dp(9f) * sc;
            float hy = top + dp(12f) * sc;
            paint.setColor(rim);
            c.drawRoundRect(mx - dp(14f) * sc, top + dp(22f) * sc, mx + dp(18f) * sc, hipY + dp(4f),
                    dp(12f) * sc, dp(12f) * sc, paint);
            c.drawCircle(hx + dp(2f), hy - dp(2f), dp(13f) * sc, paint);
            paint.setColor(body);
            c.drawRoundRect(mx - dp(16f) * sc, top + dp(24f) * sc, mx + dp(16f) * sc, hipY + dp(6f),
                    dp(12f) * sc, dp(12f) * sc, paint);
            c.drawCircle(hx, hy, dp(13f) * sc, paint);
            float ay = top + dp(38f) * sc;
            float sw = (float) Math.sin(ph * 0.5f + i) * dp(6f);
            c.drawLine(mx + dp(4f) * sc, ay, mx + dp(50f) * sc, ay - dp(6f) + sw, limb);
            c.drawLine(mx - dp(4f) * sc, ay + dp(6f) * sc, mx + dp(40f) * sc, ay + dp(6f) - sw, limb);
            float ex = hx + dp(5f) * sc;
            float ey = hy - dp(2f) * sc;
            paint.setColor(0xFFB02424);
            c.drawCircle(ex, ey, dp(2.4f), paint);
            if (eyeCount < eyeX.length) {
                eyeX[eyeCount] = ex;
                eyeY[eyeCount] = ey;
                eyeCount++;
            }
        }
    }

    /**
     * The brute, with its two beats played as animation: the wind-up as anticipation (it rears back,
     * sinks into a crouch, paws the ground, steams and trembles harder as the charge nears) and the
     * charge as action (stretched forward, every footfall shaking the ground, streaks off its back),
     * with a launch and an impact that each hold the frame.
     */
    private void drawBrute(Canvas c, float youX, float hordeX, float groundY, float hs, float bruteSpeed,
                           float vdt) {
        float lead = (float) bruteLead;
        float bruteX = youX - behind(Math.max(0f, dispGap - lead)) - dp(70f) * (1f - clamp01(lead / 3f));
        float windK = windK();
        if (bruteState == 1) {
            bruteX += (float) Math.sin(sessionSeconds * 55) * dp(4f) * windK;
            figSX = 1f + 0.10f * windK;
            figSY = 1f - 0.12f * windK;
            figLean = -0.32f * windK;
            bruteFxAccum += vdt;
            if (bruteFxAccum > 0.4f - 0.2f * windK) {
                bruteFxAccum = 0f;
                dust.burst(bruteX + dp(26f), groundY, 7, dp(110f), 0.5f, dp(3.5f), 0xAA6B5A3A, true);
                smoke.spawn(bruteX + dp(30f), groundY - dp(205f), -dp(20f), -dp(40f), 0.9f, dp(10f),
                        0x66C8D0DA, false);
                shake.kick(dp(1.5f + 2.5f * windK));
            }
        } else if (bruteState == 2) {
            float launchK = (float) Math.exp(-(sessionSeconds - launchAt) * 4.0);
            figSX = 1.05f + 0.12f * launchK;
            figSY = 0.96f - 0.08f * launchK;
            figLean = 0.18f;
            drawStreaks(c, bruteX - dp(20f), groundY - dp(220f), groundY - dp(40f), 1f, 0xFFFF6A4A);
            float fs = (float) Math.sin(bruteStride * 1.25f);
            if (vdt > 0f && (fs >= 0f) != (bruteFootPrev >= 0f)) {
                dust.burst(bruteX, groundY, 8, dp(130f), 0.55f, dp(4f), 0xB06B5A3A, true);
                shake.kick(dp(3.5f));
            }
            bruteFootPrev = fs;
        }
        if (bruteLaunchPending) {
            bruteLaunchPending = false;
            launchAt = sessionSeconds;
            dust.burst(bruteX, groundY - dp(10f), 30, dp(260f), 0.8f, dp(5f), 0xC06B5A3A, true);
            ring(bruteX, groundY, dp(320f), 0.5f, 0xFFFF5A3A, true);
            shake.kick(dp(9f));
            hitStop = Math.max(hitStop, 0.05f);
        }
        if (bruteImpactPending) {
            bruteImpactPending = false;
            sparks.burst(bruteX + dp(40f), groundY - dp(100f), 30, dp(240f), 0.7f, dp(3.5f), 0xFFFFE0B0, true);
            ring(bruteX + dp(40f), groundY, dp(360f), 0.55f, 0xFFFF3A3A, true);
            shake.kick(dp(14f));
            hitStop = Math.max(hitStop, 0.08f);
            rollV += 70f;
        }
        if (bruteState == 1 || bruteState == 2) {
            // Radius quantised to five steps: Fx.glow caches by radius.
            float q = Math.round(windK * 4f) / 4f;
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * (6 + 10 * windK));
            float r = bruteState == 2 ? dp(150f) : dp(100f) * (1f + 0.6f * q);
            Fx.glow(c, bruteX, groundY - dp(100f), r, ((int) (60 + 60 * pulse) << 24) | 0xFF2A1A);
        }
        drawFigure(c, bruteX, groundY, 0xFF4A3A5A, bruteSpeed, bruteStride * 1.25f, K_BRUTE, bruteState == 1);
        resetFig();
        if (bubbleWho == WHO_BRUTE) {
            spkX = bruteX;
            spkY = groundY - 46f * FIGURE_SCALE * 1.5f * dp(1f);
        }
    }

    /**
     * The fastest layer, in screen space in front of everything: tall grass combed back by your
     * speed, big headstones, leaning posts and now and then a dead tree whipping past the lens. At
     * about five times the road's speed it is what makes the run feel like a run.
     */
    private void drawForeground(Canvas c, float w, float h, float z) {
        if (stoneShape[0] == null) {
            return;
        }
        float gapF = dp(320f);
        double off = sessionMeters * (w / 90f) * 5.5 * z;
        float o = (float) (off % gapF);
        int k0 = (int) Math.floor(off / gapF);
        float t = (float) sessionSeconds;
        float bend = Math.min(1f, boat.value() / 4.5f);
        for (int j = -1; ; j++) {
            float x = j * gapF - o;
            if (x > w + gapF) {
                break;
            }
            int k = k0 + j;
            float hv = hash(k * 83 + 7);
            if (hv < 0.42f) {
                continue;
            }
            float fx = x + hash(k * 89 + 1) * gapF * 0.6f;
            if (hv < 0.64f) {
                limb.setColor(0xFF03060A);
                limb.setStrokeWidth(dp(7f));
                float hgt = dp(80f) + hash(k * 97 + 3) * dp(70f);
                float sway = (float) Math.sin(t * 1.7f + k) * dp(8f) - bend * dp(26f);
                for (int b = 0; b < 7; b++) {
                    float bx = fx + (b - 3) * dp(9f);
                    float bh = hgt * (0.6f + 0.4f * hash(k * 7 + b * 3));
                    c.drawLine(bx, h + dp(6f), bx + (b - 3) * dp(5f) + sway, h + dp(6f) - bh, limb);
                }
            } else if (hv < 0.82f) {
                int type = Math.min(3, (int) (hash(k * 101) * 4));
                float sc = 3.0f + hash(k * 103) * 0.8f;
                c.save();
                c.translate(fx, h + dp(26f));
                c.rotate((hash(k * 107) - 0.5f) * 18f);
                c.scale(sc, sc);
                c.translate(dp(1.5f), -dp(1f));
                paint.setColor(0xFF161E2C);
                c.drawPath(stoneShape[type], paint);
                c.translate(-dp(1.5f), dp(1f));
                paint.setColor(0xFF04070B);
                c.drawPath(stoneShape[type], paint);
                c.restore();
            } else if (hv < 0.94f) {
                c.save();
                c.translate(fx, h + dp(20f));
                c.rotate((hash(k * 113) - 0.5f) * 14f);
                paint.setColor(0xFF04070B);
                c.drawRect(-dp(10f), -dp(175f), dp(10f), 0, paint);
                paint.setColor(0xFF1A2232);
                c.drawRect(dp(5f), -dp(175f), dp(10f), 0, paint);
                c.restore();
            } else {
                c.save();
                c.translate(fx, h + dp(70f));
                float sc = 2.1f;
                c.scale(hash(k * 117) < 0.5f ? -sc : sc, sc);
                int shape = Math.min(2, (int) (hash(k * 109) * 3));
                bmp.setColor(0xFF03060A);
                c.drawBitmap(treeBmp[shape], null, treeDst[shape], bmp);
                c.restore();
            }
        }
    }

    /* ---------- 3.25.0 graphics: helpers ---------- */

    /** Deterministic 0..1 from an integer: scenery detail that never changes and never allocates. */
    private static float hash(int k) {
        int x = k * 0x27D4EB2D + 0x165667B1;
        x ^= x >>> 15;
        x *= 0x85EBCA6B;
        x ^= x >>> 13;
        x *= 0xC2B2AE35;
        x ^= x >>> 16;
        return (x & 0xFFFFFF) / 16777216f;
    }

    /** Darker below 1, toward white above it; keeps the alpha. */
    private static int tone(int col, float f) {
        int a = col >>> 24;
        int r = (col >> 16) & 0xFF;
        int g = (col >> 8) & 0xFF;
        int b = col & 0xFF;
        if (f <= 1f) {
            r = (int) (r * f);
            g = (int) (g * f);
            b = (int) (b * f);
        } else {
            float k = Math.min(1f, f - 1f);
            r = (int) (r + (255 - r) * k);
            g = (int) (g + (255 - g) * k);
            b = (int) (b + (255 - b) * k);
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * A HUD panel: rounded fill, a vertical gloss (one cached gradient, stretched to the panel by the
     * canvas so the corners stay round), a lighter top edge and an optional border.
     */
    private void panel(Canvas c, float l, float t, float r, float b, float rad, int fill, int edge) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(fill);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        float hgt = b - t;
        if (hgt > 1f && glossShader != null) {
            float k = hgt / GLOSS_UNIT;
            c.save();
            c.translate(0, t);
            c.scale(1f, k);
            shade.setColor(0xFFFFFFFF);
            shade.setShader(glossShader);
            c.drawRoundRect(l, 0, r, GLOSS_UNIT, rad, rad / k, shade);
            shade.setShader(null);
            c.restore();
        }
        if (r - l > rad * 2f) {
            paint.setColor(0x40FFFFFF);
            c.drawRect(l + rad, t + dp(1f), r - rad, t + dp(2f), paint);
        }
        if (edge != 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.5f));
            paint.setColor(edge);
            c.drawRoundRect(l, t, r, b, rad, rad, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }


    /**
     * A jointed figure: thighs, shins, upper arms and forearms as round-capped strokes, a cached torso
     * silhouette, a shaded head. The legs are a real gait - each thigh swings on {@code phaseIn}, the
     * knee folds through the swing and straightens through the stance - and the hip is set so the
     * lower foot is on the road, which gives the run its bounce for free.
     *
     * <p>Walkers shamble: stiff knees, a dragged far leg, a hunched lurch and both arms out in front.
     * Runners are pitched almost flat with their arms flailing. The brute is half as big again, with
     * arms that hang to its knees, fists overhead when it winds up and swept back when it charges.
     * {@code wave}: a survivor waving for help, the brute roaring, or a walker pounding on the wall.
     * Far limbs are drawn darker than near ones; the moon side of the torso carries a highlight.
     */
    private void drawFigure(Canvas c, float x, float groundY, int color, float speed, float phaseIn,
                            int kind, boolean wave) {
        float s = figureUnit(kind);
        boolean zombie = kind >= K_WALKER;
        boolean moving = speed > 0.2f;
        boolean charge = kind == K_BRUTE && bruteState == 2;
        float t = (float) sessionSeconds;
        float lam = kind == K_YOU ? (float) limp : 0f;
        final float pi = (float) Math.PI;
        // 3.26.0: the rower's drive, felt only by the runner.
        float dv = kind == K_YOU ? figDrive : 0f;
        fistR = 0f;

        // 3.26.0: size, squash-and-stretch and a fall, as one transform about the feet, so every
        // limb below is drawn exactly as before. The lamp and the eyes are mapped back out of it.
        float fsx = figSize * figSX;
        float fsy = figSize * figSY;
        figX0 = x;
        figY0 = groundY;
        figKX = fsx;
        figKY = fsy;
        double rotRad = Math.toRadians(figRot);
        figCos = (float) Math.cos(rotRad);
        figSin = (float) Math.sin(rotRad);
        c.save();
        if (fsx != 1f || fsy != 1f || figRot != 0f) {
            c.translate(x, groundY);
            c.rotate(figRot);
            c.scale(fsx, fsy);
            c.translate(-x, -groundY);
        }

        // Gait, in figure units; angles in radians from straight down, forward positive.
        float l1;
        float l2;
        float legW;
        float thighA;
        float flexBase;
        float flexSwing;
        float lean;
        float armA;
        float upper;
        float fore;
        float armW;
        float farAmp;
        if (kind == K_WALKER) {
            l1 = 10f;
            l2 = 10f;
            legW = 4.4f;
            thighA = moving ? 0.34f : 0.05f;
            flexBase = 0.08f;
            flexSwing = moving ? 0.35f : 0f;
            lean = 0.42f + 0.07f * (float) Math.sin(moving ? phaseIn : t * 1.5f + phaseIn);
            armA = 0f;
            upper = 8.5f;
            fore = 8f;
            armW = 3.4f;
            farAmp = 0.5f;      // the leg it drags
        } else if (kind == K_RUNNER) {
            l1 = 10.5f;
            l2 = 10.5f;
            legW = 3.8f;
            thighA = moving ? 0.85f : 0.05f;
            flexBase = 0.2f;
            flexSwing = moving ? 1.6f : 0f;
            lean = moving ? 0.72f : 0.3f;
            armA = moving ? 1.1f : 0.1f;
            upper = 8f;
            fore = 7.5f;
            armW = 3f;
            farAmp = 1f;
        } else if (kind == K_BRUTE) {
            l1 = 8.5f;
            l2 = 8.5f;
            legW = 5.6f;
            thighA = moving ? (charge ? 0.5f : 0.28f) : 0.05f;
            flexBase = 0.15f;
            flexSwing = moving ? (charge ? 0.9f : 0.4f) : 0f;
            lean = wave ? 0.02f : charge ? 0.5f : 0.22f + 0.04f * (float) Math.sin(t * 1.3f);
            armA = 0f;
            upper = 10f;
            fore = 10.5f;
            armW = 6.2f;   // 3.26.0 round 2: arms with mass
            farAmp = 1f;
        } else {
            // The drive (dv) is the push-off: a longer, bounding stride, a harder arm drive and a
            // forward lean, all easing back through the recovery.
            float amp = moving ? Math.max(0.35f, Math.min(1f, 0.35f + speed / 5f)) : 0f;
            l1 = 10.5f;
            l2 = 10.5f;
            legW = 4.2f;
            thighA = moving ? 0.62f * amp * (1f + 0.3f * dv) : 0.05f;
            flexBase = 0.12f;
            flexSwing = 1.5f * amp * (1f + 0.2f * dv);
            lean = 0.05f + 0.26f * amp + (moving ? 0.24f * dv : 0f);
            armA = 0.85f * amp * (1f + 0.45f * dv);
            upper = 8f;
            fore = 7.5f;
            armW = 3.3f;
            farAmp = 1f;
        }

        lean += figLean;
        if (kind == K_WALKER && figShield) {
            lean -= 0.32f;   // reeling back from the flare
        }
        if (kind == K_WALKER) {
            // Reaching for you lengthens the arms a touch.
            upper *= 1f + 0.12f * figReach;
            fore *= 1f + 0.12f * figReach;
        }

        // Legs. The near leg carries the bite: it barely swings, and you drop onto it every step.
        float pA = phaseIn;
        float pB = phaseIn + pi;
        float nearAmp = 1f - 0.85f * lam;
        float tA;
        float tB;
        float fA;
        float fB;
        if (moving) {
            tA = thighA * nearAmp * (float) Math.sin(pA);
            fA = flexBase + flexSwing * nearAmp * Math.max(0f, (float) Math.cos(pA));
            tB = thighA * farAmp * (float) Math.sin(pB);
            fB = flexBase + flexSwing * farAmp * Math.max(0f, (float) Math.cos(pB));
        } else {
            tA = thighA;
            tB = -thighA;
            fA = flexBase;
            fB = flexBase;
        }
        float kAx = l1 * (float) Math.sin(tA);
        float kAy = l1 * (float) Math.cos(tA);
        float ftAx = kAx + l2 * (float) Math.sin(tA - fA);
        float ftAy = kAy + l2 * (float) Math.cos(tA - fA);
        float kBx = l1 * (float) Math.sin(tB);
        float kBy = l1 * (float) Math.cos(tB);
        float ftBx = kBx + l2 * (float) Math.sin(tB - fB);
        float ftBy = kBy + l2 * (float) Math.cos(tB - fB);
        // Gated on movement: phaseIn comes from distance, so a stopped rower would freeze mid-drop.
        float hop = lam > 0 && moving ? Math.max(0f, (float) Math.sin(phaseIn)) * 4f * lam : 0f;
        float breathe = moving ? 0f : (float) Math.sin(t * 2.2f + phaseIn) * 0.25f;
        // On the drive you bound: airborne at mid-stride.
        float bound = kind == K_YOU && moving ? Math.abs((float) Math.sin(phaseIn)) * 2.6f * dv : 0f;
        float hipY = groundY - (Math.max(ftAy, ftBy) - hop - breathe + bound) * s;

        int cloth;
        int skin;
        int legCol;
        int hair;
        if (kind == K_YOU) {
            cloth = color;
            skin = 0xFFF1C27D;
            legCol = 0xFF343B4C;
            hair = 0xFF3A2A1A;
        } else if (kind == K_SURVIVOR) {
            cloth = color;
            skin = 0xFFE8B98A;
            legCol = 0xFF3A3F55;
            hair = 0xFF6A3A1A;
        } else if (kind == K_WALKER) {
            cloth = tone(color, 0.62f);
            skin = 0xFF8DB386;
            legCol = 0xFF2E2B36;
            hair = 0xFF3E4A36;
        } else if (kind == K_RUNNER) {
            cloth = tone(color, 0.8f);
            skin = 0xFFB4C85A;
            legCol = 0xFF3A3424;
            hair = 0xFF3A3A2A;
        } else {
            cloth = color;
            skin = 0xFF5E8F66;
            legCol = 0xFF2A2430;
            hair = 0xFF223322;
        }
        if (figShade != 1f) {
            // The back row, further off in the dark.
            cloth = tone(cloth, figShade);
            skin = tone(skin, figShade);
            legCol = tone(legCol, figShade);
            hair = tone(hair, figShade);
        }

        // Contact shadow.
        float shW = (kind == K_BRUTE ? 9f : 7f) * s;
        paint.setColor(0x5A000000);
        c.drawOval(x - shW, groundY - 1.3f * s, x + shW * 1.15f, groundY + 1.3f * s, paint);

        // Torso frame.
        float tu = torsoUnits(kind);
        float sinL = (float) Math.sin(lean);
        float cosL = (float) Math.cos(lean);
        float shX = x + sinL * (tu - 2.2f) * s;
        float shY = hipY - cosL * (tu - 2.2f) * s;
        float topX = x + sinL * tu * s;
        float topY = hipY - cosL * tu * s;

        // Arm angles: near (N) and far (F), upper arm then forearm.
        float uN;
        float fN;
        float uF;
        float fF;
        if (kind == K_WALKER) {
            if (wave) {
                uN = 1.3f + 1.3f * (0.5f + 0.5f * (float) Math.sin(t * 9 + phaseIn));
                uF = 1.2f + 1.3f * (0.5f + 0.5f * (float) Math.sin(t * 9 + phaseIn + 1.6f));
                fN = uN + 0.35f;
                fF = uF + 0.35f;
            } else if (figShield) {
                // Blinded by the flare: forearms thrown over the eyes.
                float tw = (float) Math.sin(t * 20 + phaseIn) * 0.06f;
                uN = 2.45f + tw;
                fN = 3.8f;
                uF = 2.3f - tw;
                fF = 3.65f;
            } else {
                // Arms out in front, rising and clawing harder the closer you are.
                float rch = figReach;
                float claw = (float) Math.sin(t * 7f + phaseIn * 1.3f) * 0.24f * rch;
                uN = 1.42f + 0.25f * rch + 0.10f * (float) Math.sin(t * 2f + phaseIn);
                fN = uN - 0.12f + claw + 0.08f * (float) Math.sin(t * 2.6f + phaseIn);
                uF = 1.30f + 0.22f * rch + 0.10f * (float) Math.sin(t * 2.2f + phaseIn + 1f);
                fF = uF - 0.05f - claw;
            }
        } else if (kind == K_BRUTE) {
            if (wave) {
                // 3.26.0 round 2: the wind-up. Upper arms swing up and BACK past the head, elbows
                // bent, forearms folded forward so both fists are cocked over the skull - a double
                // hammer about to come down. It coils further as the charge nears.
                float wk = 0.35f + 0.65f * windK();
                float jolt = (float) Math.sin(t * 30) * 0.4f * s * (0.5f + wk);
                armW *= 1.1f;
                upper *= 0.9f;
                fore *= 0.85f;
                // Shoulders hunched up around the neck.
                shY -= 1.8f * s * wk;
                topY -= 0.6f * s * wk;
                // Round 3: where the head will be (same sums as the head code below), so the fists
                // can be aimed at points clearly ABOVE it with daylight between, rather than left
                // to fixed angles that, with the lean, parked them on the skull.
                float bhr = headUnits(K_BRUTE) * s;
                float btilt = lean * 1.25f + 0.12f;
                float bneck = (2.4f * s + bhr * 0.55f) * 0.7f;
                float bhx = topX + (float) Math.sin(btilt) * bneck;
                float bhy = topY - (float) Math.cos(btilt) * bneck;
                fistR = Math.min(armW * s * 0.6f, bhr * 0.72f);
                float clear = bhr + fistR + 1.6f * s + 1.2f * s * wk;   // head top, the gap, the fist
                ikArm(shX, shY, bhx + bhr * (0.55f - 0.55f * wk) + jolt, bhy - clear,
                        upper * s, fore * s);
                uN = ikU;
                fN = ikF;
                ikArm(shX, shY, bhx - bhr * (0.7f + 0.4f * wk) - jolt, bhy - clear + 0.8f * s,
                        upper * s, fore * s);
                uF = ikU;
                fF = ikF;
            } else if (charge) {
                uN = -0.45f;
                fN = -0.2f;
                uF = -0.35f;
                fF = -0.1f;
            } else {
                uN = 0.35f + 0.18f * (float) Math.sin(phaseIn);
                fN = uN + 0.15f;
                uF = 0.25f + 0.18f * (float) Math.sin(phaseIn + pi);
                fF = uF + 0.12f;
            }
        } else if (kind == K_SURVIVOR && wave) {
            uN = pi - 0.35f + 0.3f * (float) Math.sin(t * 9);
            fN = uN + 0.25f * (float) Math.sin(t * 9 + 1);
            uF = 0.5f;
            fF = 2.4f;
        } else {
            // Running: each arm swings against its own leg.
            uN = -armA * (float) Math.sin(pA) + lean * 0.4f;
            uF = -armA * (float) Math.sin(pB) + lean * 0.4f;
            fN = uN + (moving ? 1.5f : 0.3f);
            fF = uF + (moving ? 1.5f : 0.3f);
        }

        // Far arm, far leg: in shadow.
        int sleeve = kind == K_BRUTE ? skin : cloth;
        arm(c, shX, shY, uF, fF, upper * s, fore * s, armW * s, tone(sleeve, 0.66f), tone(skin, 0.66f),
                zombie && kind != K_BRUTE);
        if (kind == K_BRUTE) {
            bruteFist(c, armW * s, tone(skin, 0.66f));
        }
        if (kind == K_SURVIVOR && wave) {
            // The lighter they hold up.
            Fx.glow(c, handX, handY - dp(4f), dp(22f), 0xAAFFC45A);
            paint.setColor(0xFFFFE08A);
            c.drawCircle(handX, handY - dp(5f) - (float) Math.abs(Math.sin(t * 13)) * dp(1.5f), dp(2.4f), paint);
        }
        leg(c, x, hipY, kBx * s, kBy * s, ftBx * s, ftBy * s, legW * s, tone(legCol, 0.68f));

        // Torso, in its own leaning frame.
        c.save();
        c.translate(x, hipY);
        c.rotate((float) Math.toDegrees(lean));
        paint.setColor(cloth);
        c.save();
        c.scale(s, s);
        c.drawPath(torsoShape[kind], paint);
        c.restore();
        float frontU = kind == K_BRUTE ? 9.2f : kind == K_WALKER ? 5.3f : kind == K_RUNNER ? 4.2f : 5.0f;
        float backU = kind == K_BRUTE ? 8.8f : kind == K_WALKER ? 6.2f : kind == K_RUNNER ? 4.4f : 4.8f;
        limb.setStrokeWidth(1.4f * s);
        limb.setColor(tone(cloth, 1.35f));
        limb.setAlpha(160);
        c.drawLine((frontU - 1.1f) * s, -1.5f * s, (frontU - 1.4f) * s, -(tu - 2.6f) * s, limb);
        limb.setColor(tone(cloth, 0.55f));
        limb.setAlpha(170);
        c.drawLine(-(backU - 1.1f) * s, -1.5f * s, -(backU - 1.3f) * s, -(tu - 3f) * s, limb);
        if (kind == K_YOU || kind == K_SURVIVOR) {
            paint.setColor(0x55000000);
            c.drawRect(-4.6f * s, -1.8f * s, 4.8f * s, 0.4f * s, paint);
            if (kind == K_YOU) {
                // A racing stripe on the vest.
                paint.setColor(tone(cloth, 1.5f));
                c.drawRect(-5.0f * s, -11.2f * s, 5.4f * s, -9.8f * s, paint);
            }
        } else if (kind == K_WALKER) {
            paint.setColor(0xAA5A1414);
            c.drawCircle(1.2f * s, -8f * s, 1.6f * s, paint);
            c.drawCircle(-2.6f * s, -12f * s, 1.1f * s, paint);
            limb.setStrokeWidth(0.7f * s);
            limb.setColor(0x99000000);
            c.drawLine(-3f * s, -5f * s, 0.5f * s, -3.5f * s, limb);
        } else if (kind == K_BRUTE) {
            limb.setStrokeWidth(1.8f * s);
            limb.setColor(0xFF2A2018);
            c.drawLine(-7f * s, -16f * s, 8.5f * s, -2f * s, limb);
            paint.setColor(0xAA4A1414);
            c.drawCircle(-2f * s, -7f * s, 2f * s, paint);
        } else {
            limb.setStrokeWidth(0.9f * s);
            limb.setColor(0x88FFFFFF);
            c.drawLine(3.3f * s, -1f * s, 3.4f * s, -14f * s, limb);
        }
        c.restore();

        leg(c, x, hipY, kAx * s, kAy * s, ftAx * s, ftAy * s, legW * s, legCol);
        if (lam > 0) {
            // Bandage and a stain on the bitten shin.
            float bx = x + (kAx + (ftAx - kAx) * 0.4f) * s;
            float by = hipY + (kAy + (ftAy - kAy) * 0.4f) * s;
            limb.setStrokeWidth(legW * s * 1.08f);
            limb.setColor(0xFFE6E0CE);
            c.drawLine(bx, by - 1.2f * s, bx, by + 1.2f * s, limb);
            paint.setColor(0xFF9E1B2E);
            paint.setAlpha((int) (120 + 135 * Math.min(1f, lam)));
            c.drawCircle(bx + 0.4f * s, by, 1.1f * s, paint);
            paint.setAlpha(255);
        }

        // Round 3: winding up, both arms go BEHIND the head - the fists are cocked above and behind
        // it, so the head must read in front of them, not be crossed by a forearm.
        boolean armsBehind = kind == K_BRUTE && wave;
        if (armsBehind) {
            arm(c, shX, shY, uN, fN, upper * s, fore * s, armW * s, sleeve, skin, false);
            bruteFist(c, armW * s, skin);
        }

        // Neck and head.
        float hr = headUnits(kind) * s;
        float tilt = zombie ? lean * 1.25f + 0.12f : lean * 0.7f;
        if (kind == K_WALKER) {
            tilt += 0.16f * (float) Math.sin(t * 1.6f + phaseIn * 0.7f);   // the head lolls
        }
        float neck = (kind == K_BRUTE ? 2.4f : 3.4f) * s + hr * 0.55f;
        if (kind == K_BRUTE && wave) {
            neck *= 0.7f;   // head sunk between the raised shoulders
        }
        float hcx = topX + (float) Math.sin(tilt) * neck;
        float hcy = topY - (float) Math.cos(tilt) * neck;
        limb.setStrokeWidth((kind == K_BRUTE ? 4.4f : 2.6f) * s);
        limb.setColor(tone(skin, 0.8f));
        c.drawLine(topX, topY + 1f * s, hcx, hcy, limb);
        c.save();
        c.translate(hcx, hcy);
        if (zombie) {
            shade.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
            shade.setShader(headShader[kind]);
            c.drawCircle(0, 0, hr, shade);
            shade.setShader(null);
            if (kind == K_WALKER) {
                limb.setStrokeWidth(0.18f * hr);
                limb.setColor(hair);
                c.drawLine(-0.3f * hr, -0.9f * hr, -0.65f * hr, -1.35f * hr, limb);
                c.drawLine(0.05f * hr, -0.96f * hr, 0.12f * hr, -1.42f * hr, limb);
                limb.setStrokeWidth(0.1f * hr);
                limb.setColor(0xAA1A2418);
                c.drawLine(-0.55f * hr, -0.35f * hr, 0.15f * hr, -0.62f * hr, limb);
            } else if (kind == K_RUNNER) {
                float flut = (float) Math.sin(t * 16) * 0.2f * hr;
                limb.setStrokeWidth(0.28f * hr);
                limb.setColor(hair);
                c.drawLine(-0.2f * hr, -0.85f * hr, -1.7f * hr, -0.75f * hr + flut, limb);
                c.drawLine(-0.5f * hr, -0.6f * hr, -1.9f * hr, -0.25f * hr - flut, limb);
                c.drawLine(-0.7f * hr, -0.2f * hr, -1.6f * hr, 0.25f * hr + flut, limb);
            } else {
                limb.setStrokeWidth(0.34f * hr);
                limb.setColor(hair);
                c.drawLine(0.05f * hr, -0.48f * hr, 0.95f * hr, -0.32f * hr, limb);
            }
            boolean roar = kind == K_BRUTE && wave;
            if (kind == K_BRUTE) {
                // A dark rim, so the head reads as its own shape against the arms and fists.
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(dp(2f), 0.1f * hr));
                paint.setColor(0xFF14200F);
                c.drawCircle(0, 0, hr, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            // A sunken socket with the eye a hot red point in it, the far eye dimmer.
            paint.setColor(0xD0141A12);
            c.drawOval(0.2f * hr, -0.4f * hr, 0.88f * hr, 0.1f * hr, paint);
            paint.setColor(0xFFFF3B3B);
            c.drawCircle(0.56f * hr, -0.15f * hr, (roar ? 0.2f : 0.17f) * hr, paint);
            if (roar) {
                // Both eyes blazing under one furious brow.
                paint.setColor(0xD0141A12);
                c.drawOval(-0.24f * hr, -0.38f * hr, 0.26f * hr, 0.06f * hr, paint);
                paint.setColor(0xFFFF3B3B);
                c.drawCircle(0.02f * hr, -0.15f * hr, 0.16f * hr, paint);
                limb.setStrokeWidth(0.16f * hr);
                limb.setColor(0xFF1A2416);
                c.drawLine(-0.3f * hr, -0.52f * hr, 0.3f * hr, -0.3f * hr, limb);
                c.drawLine(0.3f * hr, -0.3f * hr, 0.92f * hr, -0.5f * hr, limb);
            } else {
                paint.setColor(0xAAB02020);
                c.drawCircle(0.04f * hr, -0.17f * hr, 0.1f * hr, paint);
            }
            // The jaw hanging open.
            paint.setColor(0xFF2A1414);
            c.drawOval(0.34f * hr, 0.3f * hr, 0.98f * hr, (kind == K_BRUTE && wave ? 1.05f : 0.74f) * hr, paint);
            paint.setColor(0xFFEDE6C8);
            c.drawRect(0.46f * hr, 0.3f * hr, 0.6f * hr, 0.44f * hr, paint);
            if (kind == K_BRUTE) {
                c.drawRect(0.72f * hr, 0.3f * hr, 0.86f * hr, 0.44f * hr, paint);
            }
            if (figShade != 1f) {
                paint.setColor(((int) ((1f - figShade) * 220)) << 24);
                c.drawCircle(0, 0, hr * 1.04f, paint);
            }
        } else {
            paint.setColor(hair);
            c.drawCircle(-0.2f * hr, -0.22f * hr, hr, paint);
            shade.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
            shade.setShader(headShader[kind]);
            c.drawCircle(0.12f * hr, 0.1f * hr, hr * 0.9f, shade);
            shade.setShader(null);
            paint.setColor(tone(skin, 0.78f));
            c.drawCircle(-0.12f * hr, 0.2f * hr, 0.2f * hr, paint);
            paint.setColor(0xFF1A1A1A);
            c.drawCircle(0.6f * hr, -0.02f * hr, 0.13f * hr, paint);
            paint.setColor(skin);
            c.drawCircle(0.98f * hr, 0.16f * hr, 0.15f * hr, paint);
            if (kind == K_YOU) {
                // Headband, its tails streaming, and the headlamp on the front of it.
                float flut = (float) Math.sin(t * 14) * 0.25f * hr * (moving ? 1f : 0.3f);
                limb.setColor(ACCENT);
                limb.setStrokeWidth(0.3f * hr);
                c.drawLine(-0.95f * hr, -0.3f * hr, 0.9f * hr, -0.44f * hr, limb);
                limb.setStrokeWidth(0.2f * hr);
                c.drawLine(-0.95f * hr, -0.3f * hr, -1.8f * hr, -0.12f * hr + flut, limb);
                c.drawLine(-0.95f * hr, -0.3f * hr, -1.62f * hr, 0.16f * hr - flut, limb);
                paint.setColor(0xFF2A3038);
                c.drawCircle(0.9f * hr, -0.44f * hr, 0.3f * hr, paint);
                paint.setColor(0xFFFFF6D8);
                c.drawCircle(0.98f * hr, -0.44f * hr, 0.18f * hr, paint);
            }
        }
        c.restore();
        if (kind == K_YOU) {
            float lx = hcx + 0.98f * hr;
            float ly = hcy - 0.44f * hr;
            Fx.glow(c, lx, ly, dp(18f), 0xC0FFF0C0);
            lampX = figMapX(lx, ly);
            lampY = figMapY(lx, ly);
        }
        if (zombie) {
            float ex = hcx + 0.56f * hr;
            float ey = hcy - 0.15f * hr;
            Fx.glow(c, ex, ey, dp(12f), 0x70FF2A2A);
            if (eyeCount < eyeX.length) {
                eyeX[eyeCount] = figMapX(ex, ey);
                eyeY[eyeCount] = figMapY(ex, ey);
                eyeCount++;
            }
        }

        // Near arm last, over everything.
        if (!armsBehind) {
            arm(c, shX, shY, uN, fN, upper * s, fore * s, armW * s, sleeve, skin, zombie && kind != K_BRUTE);
            if (kind == K_BRUTE) {
                bruteFist(c, armW * s, skin);
            }
        }
        c.restore();
    }

    /* Where the last arm() put its elbow. */
    private float elbowX;
    private float elbowY;

    /** Fist radius for the brute; set by the wind-up pose, otherwise from the arm width. */
    private float fistR;
    private float ikU;
    private float ikF;

    /**
     * Two-bone reach from a shoulder to a target, elbow bent backward. Angles are in drawFigure's
     * convention (from straight down, forward positive), written to {@link #ikU} and {@link #ikF}.
     */
    private void ikArm(float sx, float sy, float tx, float ty, float l1, float l2) {
        float dx = tx - sx;
        float dy = ty - sy;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        d = Math.max(Math.abs(l1 - l2) + 0.01f, Math.min(l1 + l2 - 0.01f, d));
        float base = (float) Math.atan2(dx, dy);
        float cosA = (l1 * l1 + d * d - l2 * l2) / (2f * l1 * d);
        ikU = base + (float) Math.acos(Math.max(-1f, Math.min(1f, cosA)));
        float ex = sx + (float) Math.sin(ikU) * l1;
        float ey = sy + (float) Math.cos(ikU) * l1;
        ikF = (float) Math.atan2(tx - ex, ty - ey);
    }

    /**
     * The brute's hands are fists, not claws: a knuckled ball with a dark rim so it never merges with
     * the head, smaller than the head, and a bulge of muscle at the elbow.
     */
    private void bruteFist(Canvas c, float w, int skin) {
        float r = fistR > 0f ? fistR : w * 0.6f;
        paint.setColor(skin);
        c.drawCircle(elbowX, elbowY, w * 0.6f, paint);
        paint.setColor(tone(skin, 0.6f));
        c.drawCircle(handX + r * 0.1f, handY + r * 0.12f, r * 1.06f, paint);
        paint.setColor(skin);
        c.drawCircle(handX, handY, r, paint);
        paint.setColor(tone(skin, 1.25f));
        c.drawCircle(handX - r * 0.3f, handY - r * 0.35f, r * 0.3f, paint);
        limb.setStrokeWidth(Math.max(dp(2f), r * 0.16f));
        limb.setColor(0xFF14200F);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(2f), r * 0.16f));
        paint.setColor(0xFF14200F);
        c.drawCircle(handX, handY, r, paint);
        paint.setStyle(Paint.Style.FILL);
        // Knuckles: three short creases across the front of the fist.
        limb.setStrokeWidth(Math.max(dp(1.5f), r * 0.1f));
        for (int i = -1; i <= 1; i++) {
            float kx = handX + i * r * 0.42f;
            c.drawLine(kx, handY - r * 0.1f, kx, handY + r * 0.35f, limb);
        }
    }

    /* Where the last arm() put its hand. */
    private float handX;
    private float handY;

    /** Upper arm in the sleeve colour, forearm and hand in skin; zombies get two clawed fingers. */
    private void arm(Canvas c, float sx, float sy, float u, float f, float upper, float fore, float w,
                     int sleeve, int skin, boolean claws) {
        float ex = sx + (float) Math.sin(u) * upper;
        float ey = sy + (float) Math.cos(u) * upper;
        float hx = ex + (float) Math.sin(f) * fore;
        float hy = ey + (float) Math.cos(f) * fore;
        elbowX = ex;
        elbowY = ey;
        limb.setStrokeWidth(w * 0.9f);
        limb.setColor(skin);
        c.drawLine(ex, ey, hx, hy, limb);
        limb.setStrokeWidth(w);
        limb.setColor(sleeve);
        c.drawLine(sx, sy, ex, ey, limb);
        paint.setColor(skin);
        c.drawCircle(hx, hy, w * 0.62f, paint);
        if (claws) {
            limb.setStrokeWidth(w * 0.28f);
            limb.setColor(skin);
            for (int i = -1; i <= 1; i += 2) {
                float a = f + i * 0.45f;
                c.drawLine(hx, hy, hx + (float) Math.sin(a) * w * 1.3f, hy + (float) Math.cos(a) * w * 1.3f, limb);
            }
        }
        handX = hx;
        handY = hy;
    }

    /** Thigh and shin from the hip, with a shoe at the end. */
    private void leg(Canvas c, float hx, float hy, float kx, float ky, float fx, float fy, float w, int col) {
        limb.setStrokeWidth(w);
        limb.setColor(col);
        c.drawLine(hx, hy, hx + kx, hy + ky, limb);
        limb.setStrokeWidth(w * 0.9f);
        c.drawLine(hx + kx, hy + ky, hx + fx, hy + fy, limb);
        limb.setStrokeWidth(w * 0.8f);
        limb.setColor(tone(col, 0.55f));
        c.drawLine(hx + fx - w * 0.15f, hy + fy, hx + fx + w * 0.75f, hy + fy + w * 0.05f, limb);
    }

    /**
     * One decimal place without {@code String.format}.
     *
     * <p>The crate's countdown is drawn twice a frame for the whole 14 s window, and a
     * {@code Formatter} plus its {@code StringBuilder} on every one of those is exactly the
     * per-frame allocation the frame loop is not allowed to do.
     */
    private static String tenths(double v) {
        long t = Math.max(0, Math.round(v * 10));
        return (t / 10) + "." + (t % 10);
    }

    private static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    private void stat(Canvas c, float x, float y, String value, String caption) {
        bold(c, value, x, y - dp(12f), 16f, TEXT, Paint.Align.CENTER);
        label(c, caption, x, y + dp(2f), 8.5f, FAINT, Paint.Align.CENTER);
    }

    /* ---------- 3.40: the street in real 3D, a page under the panels ---------- */

    /**
     * The picture. The page draws the street, you, the horde and everything on the road from what
     * {@link #state} and the events say; every rule, tap, record and panel stays here, and
     * {@link #drawFlat} takes over whenever the page cannot draw.
     */
    private final ScenePage page = new ScenePage(getContext(), "zombie", "ZOMBIE RUN", "zombie/zombie.html", this,
            this::drawPanels);
    private final StringBuilder feed = new StringBuilder(900);
    /** Runs since the game was made: a new number tells the page to start over. */
    private int runNo;
    /** Where the run ended: rowing on after being caught moves the boat, not the runner. */
    private double heldMeters;
    /** How fast the gap is changing, m/s, so the page can carry the horde smoothly between messages. */
    private float gapRate;
    private double lastGap;

    /*
     * The lens. It lives here because the speech bubbles do: the page draws with these same numbers
     * and the same few lines of geometry (zombie.js, lens()), so a bubble sits over the head it
     * belongs to. In front of you looking back down the road, or (swing 1) over your shoulder.
     */
    private float swing;
    private float swingRate;
    private float lensPull;
    private float lensD = 7.4f;
    private float lensH = 1.4f;
    private float lensR = 0.56f;
    private float lensA = -0.3f;
    private float lensX = -0.4f;
    private float lensLook = 40f;
    /** Back and tilted up, for somebody on the roof of a car: 0..1. */
    private float lensUp;
    private double swungAt = -10;
    /** Looking ahead, or on the way round to it. */
    private boolean turned;
    /* What lens() works out: the eye, the way it looks, and half the picture's width and height at 1 m. */
    private double eyeAX;
    private double eyeAY;
    private double eyeAZ;
    private double lookYaw;
    private double lookPitch;
    private double tanH;
    private double tanV;
    private float seenX;
    private float seenY;
    /* Where each of them runs: metres to the right of the crown of the road, and back from the front of the
       pack. The same figures as folk.js, PACK_LAT and PACK_BACK. The first six are the ones who talk. */
    private static final float[] LAT = {-0.5f, 1.35f, -2.2f, 2.9f, -3.5f, 0.5f};
    private static final float[] BACK = {0f, 0.5f, 0.7f, 1.3f, 1.6f, 1.9f};
    private static final float[] GROUP_LAT = {0.75f, 1.65f, -0.7f, 1.35f};
    /* Seen from behind they run beside you instead, out of the lens's way. */
    private static final float[] GROUP_ABREAST = {0.7f, -0.5f, 0.2f, 1.1f};
    private static final float[] GROUP_WIDE = {-1.3f, 1.5f, -2.3f, 2.5f};

    static double roadX(double s) {
        return 5.5 * Math.sin(s / 71 + 0.6) + 1.3 * Math.sin(s / 31 + 2.1);
    }

    static double roadY(double s) {
        return 0.8 * Math.sin(s / 43 + 0.9);
    }

    /** Your own line down the road, right of the crown and never quite straight. */
    private static double yourLat(double s) {
        return 0.55 + 0.4 * Math.sin(s / 23);
    }

    private double shownMeters() {
        return phase == Phase.CAUGHT ? heldMeters : runMeters();
    }

    /** One frame of the lens, and the moments the page has to hear about. Only while the page is up. */
    private void stepView(float dt) {
        float speed = boat.value();
        double threat = threat();
        stepDrive(dt, speed);
        stepTrend(dt, (float) threat);
        trackBrute();
        tellPage();
        if (phase != Phase.CAUGHT) {
            heldMeters = runMeters();
        }
        if (dt > 0f) {
            float r = (float) ((gap - lastGap) / dt);
            gapRate += (Math.max(-20f, Math.min(20f, r)) - gapRate) * ease(dt, 0.12f);
        }
        lastGap = gap;

        // Round to whatever is ahead, but only with the threat well back, and never flicking to and fro.
        double run = runMeters();
        double ahead = lookAhead(run);
        boolean now = turned;
        double clear = now ? 15 : 22;
        if (bruteState == 1 || bruteState == 2 || runnerDashing()) {
            clear += 14;
        }
        boolean want = ahead > 0 && phase == Phase.RUNNING && threat > clear && grabbedSeconds <= 0;
        if (want != now && sessionSeconds - swungAt < 2.2) {
            want = now && threat > 9;
        }
        if (want != now) {
            swungAt = sessionSeconds;
            turned = want;
        }
        swingRate = want ? (swing < 1f ? 1 / 1.9f : 0f) : swing > 0f ? -1 / 1.7f : 0f;
        swing = clamp01(swing + swingRate * dt);
        if (ahead > 0) {
            lensLook += ((float) Math.max(9, ahead) - lensLook) * ease(dt, swing < 0.05f ? 0.02f : 0.9f);
        }

        double roof = survivorAt - run;
        lensUp += ((turned && roof > 0 && roof < 21 ? 1f : 0f) - lensUp) * ease(dt, 0.8f);

        // A dolly zoom. You stay the size you are; the further back they are, the further off and longer the
        // lens, so that they stand large behind you. As they close it comes in low and opens out.
        float near = clamp01((45f - (float) threat) / 41f);
        near = near * near * (3f - 2f * near);
        float away = Math.max(0f, Math.min(130f, (float) threat));
        float d = 21f - 15.5f * (float) Math.exp(-away / 36f) + Math.max(0f, away - 60f) * 0.13f;
        float hi = 1.95f - 0.85f * near;
        float size = 0.51f + 0.09f * near;
        float a = -0.27f - 0.05f * (float) Math.sin(sessionSeconds * 0.13);
        float x = -0.46f;
        if (phase == Phase.READY) {
            d = 7.4f;
            hi = 1.45f;
            size = 0.55f;
            a = -0.34f - 0.09f * (float) Math.sin(sessionSeconds * 0.16);
        } else if (phase == Phase.CAUGHT) {
            d = 6.6f;
            hi = 2.3f;
            size = 0.42f;
            x = -0.12f;
            a = -0.2f - 0.35f * (float) Math.sin((sessionSeconds - caughtAt) * 0.12);
        } else if (wallHolding && gap > 24) {
            // A longer lens from further off: they come up large at the wall while you stay the size you were.
            d = (float) Math.max(d, Math.min(21, gap * 0.36));
            hi = 2.3f;
        } else if (safe() && !havenIsEvac && run - havenWorld > 6) {
            d = (float) Math.max(8.6, Math.min(17, (run - havenWorld) * 0.42));
            hi = 2.1f;
        } else if (grabbedSeconds > 0) {
            d = 6.6f;
            hi = 1.0f;
            size = 0.60f;
        }
        // The pull: you surge at the lens and they do not. It gives a little so that they stay the size they were.
        size *= 1f - 0.035f * drive;
        float pull = phase == Phase.RUNNING ? (float) smoothK(drive) : 0f;
        lensPull += (pull - lensPull) * ease(dt, pull > lensPull ? 0.12f : 0.42f);
        lensD += (d - lensD) * ease(dt, 1.1f);
        lensH += (hi - lensH) * ease(dt, 1.0f);
        lensR += (size - lensR) * ease(dt, 0.16f);
        lensA += (a - lensA) * ease(dt, 0.9f);
        lensX += (x - lensX) * ease(dt, 0.9f);
    }

    private static float ease(float dt, float tau) {
        return 1f - (float) Math.exp(-dt / tau);
    }

    /** Metres to the next thing worth turning round for, or 0. */
    private double lookAhead(double run) {
        if (dropActive && dropAt - run > 1.5) {
            return dropAt - run;
        }
        if (finalChase && evacAt - run > 1 && evacAt - run < 80) {
            return evacAt - run;
        }
        if (!finalChase && nextSafeHouse - run > 1.5 && nextSafeHouse - run < 42 && !safe()) {
            return nextSafeHouse - run;
        }
        if (survivorAt - run > 1 && survivorAt - run < 27) {
            return survivorAt - run;
        }
        return 0;
    }

    /* The edges the page is told about. */
    private double toldFlare = -10;
    private double toldStrike = -10;
    private double toldPlank = -10;
    private double toldHard = -10;
    private double toldHit = -10;
    private double toldWound = -10;
    private double toldClear = -10;
    private double toldMiss = -10;
    private int toldGroup;
    private int toldWaves;
    private boolean toldDrop;
    private boolean toldWall;
    private boolean toldCaught;
    /** Where the last survivor stood, and when they jumped down: their first words go with them. */
    private double carAt;
    private double joinedAt = -10;

    /** Things that happen, as they happen. State the page can see for itself is in {@link #state}. */
    private void tellPage() {
        if (catchPending) {
            catchPending = false;
            page.event("push");
        }
        if (flareFiredAt != toldFlare) {
            toldFlare = flareFiredAt;
            if (flareFiredAt > 0) {
                page.event("flare");
            }
        }
        if (lightningAt != toldStrike) {
            toldStrike = lightningAt;
            if (lightningAt > 0) {
                page.event("strike", (lightningAt * 37) % 1.0);
            }
        }
        if (hammerAt != toldPlank) {
            toldPlank = hammerAt;
            if (hammerAt > 0) {
                page.event("plank", barricadePlanks);
            }
        }
        if (hardStrokeAt != toldHard) {
            toldHard = hardStrokeAt;
            if (hardStrokeAt > 0) {
                page.event("hard");
            }
        }
        if (barricadeHitAt != toldHit) {
            toldHit = barricadeHitAt;
            if (barricadeHitAt > 0) {
                page.event("thump");
            }
        }
        if (woundedAt != toldWound) {
            toldWound = woundedAt;
            if (woundedAt > 0) {
                page.event("bite");
            }
        }
        if (clearedAt != toldClear) {
            toldClear = clearedAt;
            if (clearedAt > 0) {
                page.event("clear");
            }
        }
        if (survivorAt > 0 && Math.abs(survivorAt - shownMeters()) < 40) {
            carAt = survivorAt;
        }
        if (groupCount > toldGroup) {
            joinedAt = sessionSeconds;
            page.event("join", groupCount - 1);
        } else if (groupCount < toldGroup) {
            page.event(lostFxPending ? "lost" : "home", toldGroup - 1);
        }
        toldGroup = groupCount;
        if (wavesCleared > toldWaves) {
            page.event("wave", wavesCleared);
        }
        toldWaves = wavesCleared;
        if (toldDrop && !dropActive) {
            boolean missed = dropGoneAt != toldMiss && dropGoneAt > 0;
            page.event(missed ? "miss" : "got", dropAt, dropLoot);
        }
        toldMiss = dropGoneAt;
        toldDrop = dropActive;
        if (toldWall && !wallHolding && barricadeHp <= 0) {
            page.event("down", barricadeWorld);
        }
        toldWall = wallHolding;
        if (phase == Phase.CAUGHT && !toldCaught) {
            caughtAt = sessionSeconds;
            page.event("caught");
        }
        toldCaught = phase == Phase.CAUGHT;
        // The flat picture's own sparks for the same moments: not to go off late if it takes over.
        lostFxPending = false;
        woundFxPending = false;
        flareAimPending = false;
        bruteLaunchPending = false;
        bruteImpactPending = false;
        prevHardAt = hardStrokeAt;
        prevGroup = groupCount;
        prevWaves = wavesCleared;
        prevDropActive = dropActive;
        prevWallHolding = wallHolding;
    }

    private void put(double v, int decimals) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            feed.append('0');
            return;
        }
        long unit = 1;
        for (int i = 0; i < decimals; i++) {
            unit *= 10;
        }
        long n = Math.round(Math.abs(v) * unit);
        if (v < 0 && n != 0) {
            feed.append('-');
        }
        feed.append(n / unit);
        if (decimals > 0 && n % unit != 0) {
            feed.append('.');
            long rest = n % unit;
            for (long u = unit / 10; u > rest; u /= 10) {
                feed.append('0');
            }
            feed.append(rest);
        }
    }

    private void put(String name, double v, int decimals) {
        feed.append(feed.length() > 1 ? ",\"" : "\"").append(name).append("\":");
        put(v, decimals);
    }

    private void item(double v, int decimals) {
        char last = feed.charAt(feed.length() - 1);
        if (last != '[') {
            feed.append(',');
        }
        put(v, decimals);
    }

    private int shirtIndex(int colour) {
        for (int i = 0; i < SHIRTS.length; i++) {
            if (SHIRTS[i] == colour) {
                return i;
            }
        }
        return 0;
    }

    /** What the page needs, about 20 times a second. Distances are metres of this run. */
    private CharSequence state() {
        boolean running = phase == Phase.RUNNING;
        feed.setLength(0);
        feed.append('{');
        put("n", runNo, 0);
        put("s", phase == Phase.READY ? 0 : running ? 1 : 2, 0);
        put("x", shownMeters(), 3);
        put("v", running ? boat.value() : 0f, 3);
        put("g", gap, 3);
        put("gv", running ? gapRate : 0f, 2);
        put("h", phase == Phase.CAUGHT ? 0f : hordeSpeed(), 2);
        put("t", threat(), 2);
        put("dc", districtsCleared, 0);
        put("ds", districtStart, 2);
        put("nh", finalChase ? -1 : nextSafeHouse, 1);
        put("hv", havenWorld, 1);
        put("ev", finalChase ? evacAt : havenIsEvac && safe() ? havenWorld : -1, 1);
        put("sf", Math.max(0, safeUntil - sessionSeconds), 1);
        put("pl", safe() ? barricadePlanks : 0, 0);
        put("bw", barricadeHp > 0 ? barricadeWorld : -1, 1);
        put("hp", barricadeHp, 2);
        put("wh", wallHolding ? 1 : 0, 0);
        put("lm", limp, 2);
        put("gb", grabbedSeconds, 1);
        put("nt", night ? 1 : 0, 0);
        put("lb", lookBack, 2);
        put("su", surging() && running ? 1 : 0, 0);
        put("st", stunned() && running ? 1 : 0, 0);
        put("p", strokePhase(), 3);
        put("k", drive, 3);
        put("fl", flares, 0);
        feed.append(",\"b\":[");
        item(bruteState, 0);
        item(bruteLead, 2);
        item(windK(), 2);
        feed.append("],\"r\":[");
        for (int i = 0; i < RUNNER_SLOTS; i++) {
            item(runState[i], 0);
            item(runState[i] == 0 ? 0 : runLead[i], 2);
        }
        feed.append("],\"sv\":[");
        item(survivorAt, 1);
        item(shirtIndex(survivorShirt), 0);
        item(survivorName, 0);
        feed.append("],\"gr\":[");
        for (int i = 0; i < groupCount; i++) {
            item(shirtIndex(groupShirt[i]) * 10 + groupName[i], 0);
        }
        feed.append("],\"dr\":[");
        item(dropActive ? 1 : 0, 0);
        item(dropAt, 2);
        item(Math.max(0, dropDeadline - sessionSeconds), 2);
        item(dropLoot, 0);
        feed.append("],\"q\":[");
        item(swing, 4);
        item(swingRate, 3);
        item(lensD, 3);
        item(lensH, 3);
        item(lensR, 4);
        item(lensA, 4);
        item(lensX, 3);
        item(lensLook, 2);
        item(lensUp, 3);
        feed.append("]}");
        return feed;
    }

    /* ---------- the lens, and where things fall on the screen ---------- */

    /** A new run: the lens back in front, nothing left to tell the page from the last one. */
    private void startView() {
        runNo++;
        heldMeters = 0;
        gapRate = 0f;
        lastGap = gap;
        swing = 0f;
        swingRate = 0f;
        swungAt = -10;
        turned = false;
        toldFlare = toldStrike = toldPlank = toldHard = toldHit = toldWound = toldClear = toldMiss = -10;
        toldGroup = toldWaves = 0;
        joinedAt = -10;
        toldDrop = toldWall = toldCaught = false;
        openPage();
    }

    private static double smoothK(double t) {
        double v = Math.max(0, Math.min(1, t));
        return v * v * (3 - 2 * v);
    }

    /** Sets the eye from the numbers above. The same lines, in the same order, as lens() in zombie.js. */
    private void lens(double w, double h) {
        double s = shownMeters();
        double lat = yourLat(s);
        double rx = roadX(s) + lat;
        double ry = roadY(s);
        double gb = Math.max(4, Math.min(60, gap));
        double hf = Math.atan2(rx - roadX(s - gb), gb);
        double ht = Math.atan2(roadX(s + lensLook) - rx, lensLook);
        double e = smoothK(swing);
        double a = lensA * Math.min(1, 9.6 / lensD);
        double bump = Math.sin(Math.PI * e);
        double th = hf + a + (ht - Math.PI - 0.17 - hf - a) * e;
        double lift = e * lensUp;
        double d = (lensD + (6.0 + 1.5 * lift - lensD) * e) * (1 - 0.34 * bump);
        double push = (0.10 + 0.07 * smoothK((lensD - 9) / 7)) * d * lensPull * (1.7 * e - 1);
        d += push;
        double hi = lensH + (2.2 - lensH) * e + 0.7 * bump;
        double rs = (lensR + (0.50 - 0.12 * lift - lensR) * e) * (1 - 0.24 * bump);
        double xr = lensX + (-0.40 - lensX) * e;
        eyeAX = rx + d * Math.sin(th);
        eyeAY = ry + hi;
        eyeAZ = -s - d * Math.cos(th);
        // Over the road and nowhere else: clear of the cars on the left and the wreck on the right.
        double off = eyeAX - roadX(-eyeAZ);
        eyeAX += past(-3.0 - off) - past(off - 1.9);
        d = Math.hypot(eyeAX - rx, eyeAZ + s);
        th = Math.atan2(eyeAX - rx, -eyeAZ - s);
        tanV = 0.9 / (rs * (d - push));
        tanH = tanV * w / h;
        lookYaw = th + Math.PI - Math.atan(xr * tanH);
        lookPitch = Math.atan2(0.92 - hi, d) + Math.atan((0.30 + 0.12 * lift) * tanV)
                + 0.5 * (roadY(s - gb) - ry) / (d + gb) * (1 - e);
    }

    /** How far v is past nothing, rounded off over half a metre each way. */
    private static double past(double v) {
        return v <= -0.5 ? 0 : v >= 0.5 ? v : (v + 0.5) * (v + 0.5) / 2;
    }

    /** Where a point on the road falls on the screen; false if it is behind the lens. Sets seenX, seenY. */
    private boolean see(double s, double lat, double up, float w, float h) {
        double dx = roadX(s) + lat - eyeAX;
        double dy = roadY(s) + up - eyeAY;
        double dz = -s - eyeAZ;
        double sy = Math.sin(lookYaw);
        double cy = Math.cos(lookYaw);
        double sp = Math.sin(lookPitch);
        double cp = Math.cos(lookPitch);
        double flat = dx * sy - dz * cy;
        double depth = flat * cp + dy * sp;
        if (depth < 0.5) {
            return false;
        }
        seenX = (float) (w * (0.5 + 0.5 * (dx * cy + dz * sy) / (depth * tanH)));
        seenY = (float) (h * (0.5 - 0.5 * (dy * cp - flat * sp) / (depth * tanV)));
        return true;
    }

    /** How far the pack closes round you as it reaches you: the page draws them so, see folk.js. */
    private double closeIn(double lat, double you, double back) {
        double k = smoothK((3.2 - (gap + back)) / 2.6);
        return lat + (you + (lat < you ? -0.75 : 0.75) - lat) * k * 0.6;
    }

    /** Finds the head of whoever is speaking. False when they are behind the lens. */
    private boolean findSpeaker(float w, float h) {
        double s = shownMeters();
        double you = yourLat(s);
        int who = bubbleWho;
        // "Supplies! GO!" belongs to whoever runs with you: with nobody there, it is yours.
        if (who == WHO_YOU || (who == WHO_GROUP && groupCount == 0 && dropActive)) {
            return see(s, you, 1.95, w, h);
        }
        if (who == WHO_WAITING) {
            return see(survivorAt, 3.5, 3.35, w, h);
        }
        if (who >= WHO_GROUP) {
            int i = Math.min(MAX_GROUP - 1, who - WHO_GROUP);
            double e = smoothK(swing);
            double at = s - (i + 1) * SURV_SPACING * (1 - e) - GROUP_ABREAST[i] * e;
            double lat = you + GROUP_LAT[i] + (GROUP_WIDE[i] - GROUP_LAT[i]) * e;
            double k = i == groupCount - 1 ? smoothK((sessionSeconds - joinedAt) / 1.1) : 1;
            return see(carAt + (at - carAt) * k, 3.5 + (lat - 3.5) * k, 1.9 + 1.4 * (1 - k), w, h);
        }
        if (who >= WHO_RUNNER) {
            int i = Math.min(RUNNER_SLOTS - 1, who - WHO_RUNNER);
            double back = Math.max(0, gap - runLead[i]);
            double k = smoothK((14 - back) / 13);
            return see(s - back, (i == 0 ? -1.5 : 2.3) * (1 - k) + (you + (i == 0 ? -0.8 : 0.8)) * k, 1.95, w, h);
        }
        if (who == WHO_BRUTE) {
            double back = Math.max(0, gap - bruteLead) + 2.4 * (1 - Math.min(1, bruteLead / 2.4));
            double k = smoothK((14 - back) / 13);
            return see(s - back, -1.1 * (1 - k) + (you - 1.6) * k, 3.45 - 0.95 * k, w, h);
        }
        int i = Math.max(0, Math.min(LAT.length - 1, who));
        return see(s - gap - BACK[i], closeIn(LAT[i], you, BACK[i]), 1.98, w, h);
    }

    /* ---------- the panels over the page ---------- */

    /** The least size anything on the page's panels is written in. */
    private static final float SMALL = 14f;
    private static final float[] SHUFFLE_SPOTS = {322f, 10f, 372f, 270f};

    /** False until the 3D street is finished: the game then draws itself exactly as it always has. */
    private static final boolean PAGE_FINISHED = true;

    private void openPage() {
        if (PAGE_FINISHED) {
            page.open();
        }
    }

    @Override
    android.view.View pageView() {
        return PAGE_FINISHED ? page : null;
    }

    @Override
    protected boolean coveredByPage() {
        return page.covers();
    }

    @Override
    protected void onResume() {
        openPage();
    }

    @Override
    protected void onStop() {
        page.close();
    }

    /** Either side of the panel along the top. */
    @Override
    float[] shuffleSpots() {
        return page.covers() ? SHUFFLE_SPOTS : null;
    }

    private void plate(Canvas c, float l, float t, float r, float b) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE60D131D);
        c.drawRoundRect(l, t, r, b, dp(9f), dp(9f), paint);
    }

    private float textWide(String text, float size) {
        textPaint.setTextSize(dp(textDp(size)));
        return textPaint.measureText(text);
    }

    /**
     * How often the panels need drawing. Every time is one more composite of the page beneath, so the
     * quick rate is only for the moments something on them is really moving.
     */
    private long hudPace() {
        if (phase == Phase.CAUGHT) {
            return sessionSeconds - caughtAt < 0.7 ? 40 : 500;
        }
        if (sessionSeconds < popupUntil || (bubbleUntil > sessionSeconds && !bubble.isEmpty())
                || sessionSeconds - hardStrokeAt < 0.5) {
            return 50;
        }
        if (mapShown || grabbedSeconds > 0) {
            return 80;
        }
        return threat() < 15 ? 100 : 200;
    }

    private void drawPanels(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        ensureScene(w, h);
        double threat = threat();
        // What they say, first: a panel may cover a bubble, never the other way round.
        if (bubbleUntil > sessionSeconds && !bubble.isEmpty() && phase != Phase.CAUGHT) {
            lens(w, h);
            if (findSpeaker(w, h)) {
                boolean under = sessionSeconds < popupUntil         // room for the words popped up in the middle
                        && Math.abs(seenX - w / 2f) < (textWide(popup, 22f) + textWide(bubble, 15f)) / 2f + dp(44f);
                drawBubble(c, Math.max(dp(60f), Math.min(w - dp(60f), seenX)),
                        Math.max(dp(under ? 306f : 250f), Math.min(h * 0.80f, seenY)), w);
            } else if (bubbleWho != WHO_WAITING) {
                // They are behind the lens: it comes from off the bottom of the picture.
                drawBubble(c, w * 0.70f, h - dp(26f), w);
            }
        }
        drawGapPanel(c, w, threat);
        drawFootPanel(c, h);
        drawNightKey(c);
        drawMapKey(c);
        drawFlareKey(c, w, h);
        if (sessionSeconds < popupUntil) {
            float age = (float) (2.0 - (popupUntil - sessionSeconds));
            float k = Math.max(0f, 1f - age / 0.22f);
            float pop = 1f + 0.45f * k * k;
            float half = textWide(popup, 22f) / 2f + dp(20f);
            float y = dp(222f);
            c.save();
            c.scale(pop, pop, w / 2f, y - dp(9f));
            plate(c, w / 2f - half, y - dp(34f), w / 2f + half, y + dp(14f));
            bold(c, popup, w / 2f, y, 22f, popupColour, Paint.Align.CENTER);
            c.restore();
        }
        if (mapShown) {
            drawDistrictPanel(c, w, h);
        }
    }

    /** The gap, large, with everything that explains it: who is closing, and what the road holds next. */
    private void drawGapPanel(Canvas c, float w, double threat) {
        float half = dp(330f);
        float l = w / 2f - half;
        float r = w / 2f + half;
        boolean run = phase == Phase.RUNNING;
        boolean hurt = limp > 0 && run;
        plate(c, l, dp(6f), r, dp(run ? hurt ? 184f : 160f : 116f));
        if (!run) {
            boolean dead = phase == Phase.CAUGHT;
            bold(c, dead ? "EATEN" : "THEY'RE " + Math.round(START_GAP) + " M BACK", w / 2f, dp(56f), 34f,
                    dead ? BAD : TEXT, Paint.Align.CENTER);
            bold(c, dead ? "survived " + Math.round(heldMeters) + " m  \u00b7  " + wavesCleared + " waves  \u00b7  saved " + savedThisRun
                            : "the horde runs " + PersonalBests.formatPace(hordePaceSec) + " /500", w / 2f, dp(82f), SMALL,
                    0xFFC3CEDD, Paint.Align.CENTER);
            bold(c, dead ? "tap to run again" : "take a stroke", w / 2f, dp(105f), SMALL, ACCENT, Paint.Align.CENTER);
            return;
        }
        boolean held = grabbedSeconds > 0;
        int col = held ? BAD : threat > 30 ? ACCENT : threat > 12 ? WARN : BAD;
        String big = held ? limp > LIMP_FATAL ? "LAST CHANCE!" : "GRABBED!" : Math.round(threat) + " m";
        float beat = 1f;
        if (threat < 15) {
            float b = (float) Math.sin(sessionSeconds * (3 + 6 * Math.max(0, 1 - threat / 15.0)));
            beat = 1f + 0.06f * b * b * b * b;
        }
        c.save();
        c.scale(beat, beat, w / 2f, dp(44f));
        bold(c, big, w / 2f, dp(65f), held ? 46f : 58f, col, Paint.Align.CENTER);
        c.restore();
        // Which way it is going, beside the figure; their pace on the other side.
        float mag = clamp01(Math.abs(threatRate) / 0.5f);
        if (!held && mag > 0.12f) {
            boolean closingNow = threatRate < 0f;
            int ac = closingNow ? BAD : ACCENT;
            float sz = dp(10f + 6f * mag);
            float ax = w / 2f + dp(128f);
            float ay = dp(44f);
            float d = closingNow ? 1f : -1f;
            path.rewind();
            path.moveTo(ax - sz, ay - d * sz * 0.6f);
            path.lineTo(ax + sz, ay - d * sz * 0.6f);
            path.lineTo(ax, ay + d * sz * 0.8f);
            path.close();
            paint.setColor(ac);
            c.drawPath(path, paint);
            bold(c, closingNow ? "CLOSING" : "PULLING AWAY", ax + dp(24f), ay + dp(6f), SMALL, ac, Paint.Align.LEFT);
        }
        float hs = hordeSpeed();
        bold(c, hs > 0 ? PersonalBests.formatPace(500f / hs) : "0:00", l + dp(20f), dp(42f), 22f, BAD, Paint.Align.LEFT);
        label(c, stunned() ? "HORDE STUNNED" : hs > 0 ? "HORDE /500" : "HORDE HELD", l + dp(20f), dp(65f), SMALL - 2f,
                stunned() ? 0xFFFF9A5A : 0xFFB4C0D2, Paint.Align.LEFT);

        caption(threat);
        bold(c, capText, w / 2f, dp(94f), 16f, capColour, Paint.Align.CENTER);

        // The leg of the run you are on: to the next safe house, or to the helicopter.
        float bl = l + dp(20f);
        float br = r - dp(34f);
        float by = dp(110f);
        double from = finalChase ? districtStart + WAVES_PER_DISTRICT * SAFE_EVERY : nextSafeHouse - SAFE_EVERY;
        double len = finalChase ? FINAL_METRES : SAFE_EVERY;
        float f = (float) Math.max(0, Math.min(1, (runMeters() - from) / len));
        int fill = finalChase ? 0xFFFF7A4D : ACCENT;
        paint.setColor(0xFF2A3546);
        c.drawRoundRect(bl, by, br, by + dp(9f), dp(4.5f), dp(4.5f), paint);
        if (f > 0.01f) {
            paint.setColor(fill);
            c.drawRoundRect(bl, by, bl + (br - bl) * f, by + dp(9f), dp(4.5f), dp(4.5f), paint);
        }
        if (survivorAt > runMeters() && survivorAt < from + len) {
            float sx = bl + (br - bl) * (float) ((survivorAt - from) / len);
            paint.setColor(0xFF0D131D);
            c.drawCircle(sx, by + dp(4.5f), dp(10f), paint);
            paint.setColor(0xFF8FB4FF);
            c.drawCircle(sx, by + dp(4.5f), dp(7f), paint);
        }
        if (dropActive && dropAt < from + len) {
            float dx = bl + (br - bl) * (float) ((dropAt - from) / len);
            paint.setColor(0xFF0D131D);
            c.drawRect(dx - dp(9f), by - dp(5f), dx + dp(9f), by + dp(14f), paint);
            paint.setColor(WARN);
            c.drawRect(dx - dp(6f), by - dp(2f), dx + dp(6f), by + dp(11f), paint);
        }
        float ex = br + dp(14f);
        paint.setColor(finalChase ? 0xFFFF7A4D : 0xFFFFD27A);
        c.drawRect(ex - dp(7f), by - dp(1f), ex + dp(7f), by + dp(11f), paint);
        path.rewind();
        path.moveTo(ex - dp(11f), by);
        path.lineTo(ex, by - dp(10f));
        path.lineTo(ex + dp(11f), by);
        path.close();
        c.drawPath(path, paint);

        bold(c, districtName(), bl, dp(146f), SMALL, TEXT, Paint.Align.LEFT);
        float px = bl + textWide(districtName(), SMALL) + dp(22f);
        for (int i = 0; i < WAVES_PER_DISTRICT; i++) {
            boolean done = finalChase || i < wave - 1;
            paint.setColor(done ? ACCENT : i == wave - 1 ? 0xFFFFD27A : 0xFF3A475B);
            c.drawCircle(px + i * dp(18f), dp(141f), dp(5.5f), paint);
        }
        double to = Math.max(0, (finalChase ? evacAt : nextSafeHouse) - runMeters());
        bold(c, (finalChase ? "HELICOPTER " : "SAFE HOUSE ") + Math.round(to) + " m", r - dp(20f), dp(146f), SMALL,
                finalChase ? 0xFFFF7A4D : 0xFFFFD27A, Paint.Align.RIGHT);
        if (hurt) {
            float mend = (float) (1 - limp);
            int lc = steadyState == 1 ? ACCENT : BAD;
            bold(c, "LEG " + Math.round(mend * 100) + "%", bl, dp(173f), SMALL, lc, Paint.Align.LEFT);
            float ll = bl + dp(96f);
            float lr = r - dp(150f);
            paint.setColor(0xFF2A3546);
            c.drawRoundRect(ll, dp(162f), lr, dp(172f), dp(5f), dp(5f), paint);
            if (mend > 0.02f) {
                paint.setColor(lc);
                c.drawRoundRect(ll, dp(162f), ll + (lr - ll) * mend, dp(172f), dp(5f), dp(5f), paint);
            }
            bold(c, Math.round(profile.lowSpeed() * 10) / 10f + "-" + Math.round(profile.highSpeed() * 10) / 10f + " m/s",
                    r - dp(20f), dp(173f), SMALL, lc, Paint.Align.RIGHT);
        }
    }

    private String capText = "";
    private int capColour = TEXT;

    /** The one thing to know now. The same messages, in the same order of urgency, as the flat picture's. */
    private void caption(double threat) {
        double run = runMeters();
        double toSurvivor = survivorAt - run;
        capColour = BAD;
        if (safe()) {
            capText = "PULL TO NAIL UP PLANKS  \u00b7  " + barricadePlanks + " OF " + MAX_PLANKS + "  \u00b7  "
                    + Math.round(safeUntil - sessionSeconds) + " s";
            capColour = ACCENT;
        } else if (grabbedSeconds > 0) {
            capText = "PULL HARDER THAN THEY RUN  \u00b7  " + Math.round(GRAB_LIMIT - grabbedSeconds) + " s";
        } else if (dropActive) {
            capText = "SUPPLY DROP  \u00b7  " + Math.max(0, Math.round(dropAt - run)) + " m IN "
                    + tenths(Math.max(0, dropDeadline - sessionSeconds)) + " s  \u00b7  SPRINT";
            capColour = WARN;
        } else if (wallHolding) {
            capText = "THE WALL HOLDS THEM  \u00b7  " + (int) Math.ceil(barricadeHp) + " PLANKS  \u00b7  GO!";
            capColour = 0xFFE8B878;
        } else if (limp > 0) {
            capText = steadyState == 1 ? "STEADY  \u00b7  THE LEG IS COMING BACK"
                    : steadyState == 2 ? "TOO FAST TO HEAL  \u00b7  SETTLE" : "BITTEN  \u00b7  FIND A STEADY RHYTHM";
            capColour = steadyState == 1 ? ACCENT : BAD;
        } else if (bruteState == 1) {
            capText = "THE BRUTE IS WINDING UP  \u00b7  PULL!";
        } else if (bruteState == 2) {
            capText = "THE BRUTE IS CHARGING  \u00b7  " + Math.max(0, Math.round(bruteUntil - sessionSeconds)) + " s";
        } else if (runnerDashing()) {
            capText = "A RUNNER HAS BROKEN OUT  \u00b7  HOLD THE GAP";
            capColour = WARN;
        } else if (surging()) {
            capText = "THEY'RE SURGING  \u00b7  " + Math.max(0, Math.round(surgeUntil - sessionSeconds)) + " s";
        } else if (toSurvivor < 90 && !finalChase) {
            capText = "SURVIVOR IN " + Math.max(0, Math.round(toSurvivor)) + " m  \u00b7  "
                    + (threat >= RESCUE_CLEAR ? "BE " + Math.round(RESCUE_CLEAR) + " m CLEAR" : "TOO CLOSE, THEY'LL HIDE");
            capColour = threat >= RESCUE_CLEAR ? 0xFF9FC0FF : WARN;
        } else if (finalChase) {
            capText = "FINAL CHASE  \u00b7  NO MORE SAFE HOUSES";
            capColour = 0xFFFF7A4D;
        } else if (sessionSeconds > nextSurgeAt - 3) {
            capText = "SOMETHING'S STIRRING...";
            capColour = WARN;
        } else {
            capText = "WAVE " + wave + " OF " + WAVES_PER_DISTRICT + "  \u00b7  STAY AHEAD";
            capColour = 0xFFB4C0D2;
        }
    }

    /** What you are carrying and what you have saved: the strip above has your metres and your rate. */
    private void drawFootPanel(Canvas c, float h) {
        if (phase != Phase.RUNNING || mapShown) {
            return;
        }
        String key = "zombie." + Math.round(hordePaceSec);
        String saved = "SAVED " + savedThisRun;
        String with = groupCount > 0 ? "+" + groupCount + " WITH YOU" : "";
        String planks = plankStock > 0 ? plankStock + " PLANKS" : "";
        String best = bests.has(key) ? "BEST " + Math.round(bests.get(key, 0)) + " m" : "";
        float x = dp(32f);
        float wide = textWide(saved, SMALL) + dp(32f);
        for (int i = 0; i < 3; i++) {
            String t = i == 0 ? with : i == 1 ? planks : best;
            wide += t.isEmpty() ? 0f : textWide(t, SMALL) + dp(22f);
        }
        plate(c, dp(16f), h - dp(54f), dp(16f) + wide, h - dp(14f));
        float y = h - dp(27f);
        bold(c, saved, x, y, SMALL, TEXT, Paint.Align.LEFT);
        x += textWide(saved, SMALL) + dp(22f);
        for (int i = 0; i < 3; i++) {
            String t = i == 0 ? with : i == 1 ? planks : best;
            if (!t.isEmpty()) {
                bold(c, t, x, y, SMALL, i == 0 ? 0xFF9FC0FF : i == 1 ? 0xFFE8B878 : 0xFFB4C0D2, Paint.Align.LEFT);
                x += textWide(t, SMALL) + dp(22f);
            }
        }
    }

    private void drawNightKey(Canvas c) {
        nightL = dp(16f);
        nightT = dp(8f);
        nightR = dp(150f);
        nightB = dp(72f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(night ? 0xFF2B3E68 : 0xE60D131D);
        c.drawRoundRect(nightL, nightT, nightR, nightB, dp(9f), dp(9f), paint);
        float mx = nightL + dp(28f);
        float my = (nightT + nightB) / 2f;
        paint.setColor(night ? 0xFFFFE9A8 : 0xFFB4C0D2);
        c.drawCircle(mx, my, dp(11f), paint);
        paint.setColor(night ? 0xFF2B3E68 : 0xFF0D131D);
        c.drawCircle(mx + dp(6f), my - dp(4f), dp(9.5f), paint);
        bold(c, "NIGHT", nightL + dp(50f), my + dp(6f), 16f, night ? 0xFFFFE9A8 : TEXT, Paint.Align.LEFT);
    }

    private void drawMapKey(Canvas c) {
        mapL = nightR + dp(10f);
        mapT = nightT;
        mapR = mapL + dp(118f);
        mapB = nightB;
        paint.setColor(mapShown ? 0xFF1F5B50 : 0xE60D131D);
        c.drawRoundRect(mapL, mapT, mapR, mapB, dp(9f), dp(9f), paint);
        float mx = mapL + dp(28f);
        float my = (mapT + mapB) / 2f;
        paint.setColor(mapShown ? 0xFFBFEADD : 0xFFB4C0D2);
        for (int i = -1; i <= 1; i++) {
            float up = i == 0 ? dp(3f) : 0f;
            c.drawRect(mx + i * dp(8f) - dp(3.4f), my - dp(9f) - up, mx + i * dp(8f) + dp(3.4f), my + dp(9f) - up, paint);
        }
        bold(c, "MAP", mapL + dp(50f), my + dp(6f), 16f, mapShown ? 0xFFBFEADD : TEXT, Paint.Align.LEFT);
    }

    private void drawFlareKey(Canvas c, float w, float h) {
        flareR = w - dp(16f);
        flareL = flareR - dp(226f);
        flareB = h - dp(14f);
        flareT = flareB - dp(112f);
        boolean ready = flares > 0 && phase == Phase.RUNNING;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ready ? 0xF27A2414 : 0xE60D131D);
        c.drawRoundRect(flareL, flareT, flareR, flareB, dp(11f), dp(11f), paint);
        if (ready) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2.5f));
            paint.setColor(0xFFFF8A55);
            c.drawRoundRect(flareL, flareT, flareR, flareB, dp(11f), dp(11f), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        bold(c, "FLARE", flareL + dp(16f), flareT + dp(44f), 25f, ready ? 0xFFFFE6CC : 0xFFB4C0D2, Paint.Align.LEFT);
        for (int i = 0; i < MAX_FLARES; i++) {
            float sx = flareL + dp(134f) + i * dp(27f);
            paint.setColor(i < flares ? 0xFFF0502F : 0xFF333F52);
            c.drawRoundRect(sx, flareT + dp(20f), sx + dp(14f), flareT + dp(50f), dp(4f), dp(4f), paint);
            if (i < flares) {
                paint.setColor(0xFFFFE0A0);
                c.drawCircle(sx + dp(7f), flareT + dp(17f), dp(5f), paint);
            }
        }
        boolean hit = sessionSeconds - hardStrokeAt < 0.9;
        for (int i = 0; i < PIPS_PER_FLARE; i++) {
            float pop = hit && i == chargePips - 1 ? 1f + 0.8f * Math.max(0f, 1f - (float) (sessionSeconds - hardStrokeAt) / 0.4f) : 1f;
            paint.setColor(i < chargePips ? 0xFFFFA763 : 0xFF333F52);
            c.drawCircle(flareL + dp(25f) + i * dp(24f), flareB - dp(25f), dp(8.5f) * pop, paint);
        }
        bold(c, hit ? "HARD!" : "OVER " + Math.round(hardWatts()) + " W", flareR - dp(14f), flareB - dp(19f), SMALL,
                hit ? 0xFFFFC08A : 0xFFD6DEEA, Paint.Align.RIGHT);
    }

    /** The district map over the page: the same road and flags, along the foot of the picture so the street shows. */
    private void drawDistrictPanel(Canvas c, float w, float h) {
        float l = dp(16f);
        float r = w * 0.60f;
        float b = h - dp(14f);
        float t = b - dp(262f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF20D131D);
        c.drawRoundRect(l, t, r, b, dp(12f), dp(12f), paint);
        int current = districtsCleared % DISTRICTS.length;
        int lap = districtsCleared / DISTRICTS.length;
        bold(c, "DISTRICT MAP", l + dp(26f), t + dp(40f), 22f, TEXT, Paint.Align.LEFT);
        bold(c, districtsCleared + " cleared" + (lap > 0 ? "  \u00b7  lap " + (lap + 1) : "") + "  \u00b7  4 waves, then the helicopter",
                r - dp(26f), t + dp(38f), SMALL, 0xFFB4C0D2, Paint.Align.RIGHT);
        float x0 = l + dp(82f);
        float step = (r - l - dp(164f)) / (DISTRICTS.length - 1);
        float mid = t + dp(136f);
        paint.setStrokeWidth(dp(5f));
        for (int i = 0; i < DISTRICTS.length - 1; i++) {
            paint.setColor(i < current ? ACCENT : 0xFF344156);
            c.drawLine(x0 + i * step, mid + nodeLift(i), x0 + (i + 1) * step, mid + nodeLift(i + 1), paint);
        }
        for (int i = 0; i < DISTRICTS.length; i++) {
            float nx = x0 + i * step;
            float ny = mid + nodeLift(i);
            boolean done = i < current;
            boolean here = i == current;
            paint.setColor(done ? ACCENT : here ? 0xFFFFD27A : 0xFF344156);
            c.drawCircle(nx, ny, dp(here ? 17f : 13f), paint);
            paint.setColor(0xFF0D131D);
            c.drawCircle(nx, ny, dp(here ? 10f : 7f), paint);
            // Two rows of names, so none of them has to be small.
            bold(c, DISTRICTS[i], nx, i % 2 == 0 ? t + dp(214f) : t + dp(242f), SMALL,
                    done ? ACCENT : here ? 0xFFFFD27A : 0xFFB4C0D2, Paint.Align.CENTER);
        }
        double through = phase != Phase.RUNNING ? 0 : finalChase
                ? WAVES_PER_DISTRICT * SAFE_EVERY + finalProgress() * FINAL_METRES : runMeters() - districtStart;
        float k = current + Math.min(0.92f, clamp01((float) (through / (WAVES_PER_DISTRICT * SAFE_EVERY + FINAL_METRES))));
        float cx = x0 + Math.min(DISTRICTS.length - 1, k) * step;
        float cy = mid + nodeLift(k) - dp(23f) - (float) Math.abs(Math.sin(sessionSeconds * 4)) * dp(5f);
        paint.setColor(ACCENT);
        c.drawCircle(cx, cy - dp(9f), dp(9f), paint);
        path.rewind();
        path.moveTo(cx - dp(7f), cy - dp(4f));
        path.lineTo(cx + dp(7f), cy - dp(4f));
        path.lineTo(cx, cy + dp(9f));
        path.close();
        c.drawPath(path, paint);
    }

    private float nodeLift(float i) {
        return (float) Math.sin(i * 1.1) * dp(20f);
    }
}
