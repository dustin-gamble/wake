package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;

/**
 * Canyon Chase: a pursuer on your tail through a twisting canyon, drawn in perspective.
 *
 * <p>The canyon snakes; a racing line runs down the middle of it. Scrape a wall and you lose
 * speed and the hunter closes. Bank angle comes from how fast you are crossing the canyon, so the
 * horizon rolls into every turn.
 *
 * <p>Steering (the rower's upgrade list): with the WitMotion handle sensor connected, you steer
 * by tilting the handle, and the bends push you toward their outside so you have to lean into
 * them. <b>That sensor is untested hardware</b> - see HandleSensor - so the pace fallback is what
 * actually gets played today, and it was reworked rather than left as an afterthought:
 * <ul>
 *   <li>The craft follows the canyon's bends by itself; pace moves you <i>across</i> the racing
 *   line, not across the world. Speed can change once a stroke, a bend comes every few seconds,
 *   so asking pace to follow bends was asking the impossible.</li>
 *   <li>The centre is your own pace (half the profile's typical, half the last 20 s), and the
 *   width is the profile's low-high spread, so "right" means a little above what you hold.</li>
 *   <li>Pace is averaged over ~1.2 s, so the coast between two strokes does not swing the craft.</li>
 *   <li>A position bar at the bottom shows where you are, the walls, and the fork spires.</li>
 * </ul>
 *
 * <p>Forks: every ~400 m rock splits the canyon. LEFT is a squeezed shortcut that gains 12 m on the
 * hunter; RIGHT is the wide road. Once the SLOT ROUTE is unlocked the rock comes as two spires with
 * a gap between them: thread the middle and you gain 26 m. The side you are on when the rock starts
 * is the road you take, and inside, the rock is a wall like any other.
 *
 * <p>The race upgrades (this build), shared with FLY through {@link CanyonRouteMap}:
 * <ul>
 *   <li><b>Time-trial gates.</b> A timing arch every {@link #CHECK_METRES}; each split is medalled
 *   against the rower's own speeds, and so is the whole run to the exit ({@code chase.exit}).</li>
 *   <li><b>A rival</b> runs the same canyon ahead of you - the thing you are chasing while the
 *   hunter chases you - rubber-banded so the race is live at the line, and it taunts on every lead
 *   change.</li>
 *   <li><b>Boost</b> is earned by taking a timing gate clean (no rock touched since the last one).
 *   Spending it throws you down the canyon, pushes the hunter back and makes you rock-proof while
 *   it burns.</li>
 *   <li><b>A route map</b> top left, with the branches still locked and what they cost.</li>
 *   <li><b>A photo finish</b> at the canyon exit against the rival.</li>
 * </ul>
 *
 * <p>The light moves from afternoon to dusk along the run ({@link CanyonFlightGame.Daylight}).
 *
 * <p>3.27.0 motion pass: a real chase camera. A pinhole {@link #CAM_H} above the sand and
 * {@code camD} behind your craft, with a wide lens, so the floor, the gullies in the walls, the
 * stones and the scrub stream past at the boat's true speed and sweep off the screen edges. The
 * camera lags your craft sideways, yaws into the bend ahead and rolls with the bank. Your effort
 * drives the craft through {@link #strokePhase()}: on every drive it digs its tail in, lifts its
 * nose, flares its engines, throws dust and surges, and the view pushes in; on the recovery it
 * glides and bobs. All of it is drawing - the race is still decided in world metres, and nothing
 * that scores reads the camera.
 */
final class CanyonChaseGame extends GameView {

    private static final int SEGMENTS = 44;
    private static final float SEG_LEN = 7f;          // metres per drawn segment
    private static final float CANYON_HALF = 16f;     // metres from centreline to wall
    /** Metres from the wall at which the craft scrapes. */
    private static final float WALL_MARGIN = 3f;
    private static final float SPIRE = 3f;            // half-width of a single fork spire
    /**
     * With the slot open: two spires this far either side of the line, this wide. Sized against
     * the 24 m of usable canyon so all three roads are real - about 4 m of open lane either side
     * of the rock and an 8 m slot down the middle. A slot fork does NOT squeeze the left wall;
     * with the squeeze as well the shortcut lane came out 1.5 m wide, which is not a road.
     */
    private static final float SLOT_OFFSET = 6.5f;
    private static final float SLOT_HALF = 1.5f;
    /** How close to rock the craft may come. */
    private static final float ROCK_MARGIN = 1f;
    private static final float SQUEEZE = 2f;          // how far the shortcut's outer wall closes in
    private static final float FORK_LEN = 90f;
    private static final float SHORTCUT_GAIN = 12f;
    private static final float SLOT_GAIN = 26f;
    /** The canyon has an end: reach it and the chase is over, with a photo at the line. */
    private static final float EXIT_METRES = 2000f;
    private static final float CHECK_METRES = 400f;
    private static final float BOOST_PER_CHARGE = 1.3f;
    /** Metres the gap must actually swing before the lead is called changed. */
    private static final float LEAD_HYSTERESIS = 5f;

    /* ---------- the chase camera and the 3.27.0 motion pass: drawing only, never logic ---------- */

    /** Camera height above the sand, metres: low, so the ground rushes. */
    private static final float CAM_H = 1.8f;
    /** Horizon, and the sand under your craft, as fractions of the view's height. */
    private static final float HORIZON = 0.30f;
    private static final float GROUND_Y = 0.78f;
    /** Canyon wall height, metres. */
    private static final float WALL_H = 9f;
    /** Nearest depth drawn, metres in front of the camera. */
    private static final float NEAR_Z = 0.6f;
    /** Your craft's drawCraft scale: about 270 px across, the hero of the frame. */
    private static final float CRAFT_DRAW = 3.2f;
    private static final int STREAKS = 22;
    private static final String[] CP_LABELS = {"", "CP 1", "CP 2", "CP 3", "CP 4", "CP 5"};

    private float focal = 1f;
    private float horizonY;
    /** Metres from the camera to your craft, solved so the craft sits at {@link #GROUND_Y}. */
    private float camD = 4f;
    private float camX;
    private float camYaw;
    /** Screen x of the vanishing point: the centre, panned by the camera's yaw into a bend. */
    private float vpX;
    private boolean camInit;
    /** 0..1: how much the rower is driving right now, from {@link #strokePhase()}. */
    private float drive;
    private float effort = 1f;
    private float lastStrokePhase;
    private boolean phaseRising;
    private boolean driveLatched;
    private float pitch;
    private float pitchVel;
    private float lunge;
    private float lungeVel;
    private float zoom;
    private float zoomVel;
    private float flash;
    private int flashColor;
    private float gateRingAge = 9f;
    private int gateRingColor;
    private float dustRingAge = 9f;
    /** Last frame's craft on screen: where event bursts are thrown from. */
    private float shipSX;
    private float shipSY;
    private float shipGY;
    private final float[] streakZ = new float[STREAKS];
    private final float[] streakR = new float[STREAKS];
    private final float[] streakCos = new float[STREAKS];
    private final float[] streakSin = new float[STREAKS];
    private boolean streaksInit;

    /* HUD strings, rebuilt only when the figure they show changes. */
    private int gapKey = Integer.MIN_VALUE;
    private String gapText;
    private int overCapKey = Integer.MIN_VALUE;
    private String overCap;
    private int forkCapKey = Integer.MIN_VALUE;
    private String forkCap;
    private int leadKeyA = Integer.MIN_VALUE;
    private int leadKeyB;
    private int leadKeyC;
    private String leadText;
    private int runKey = Integer.MIN_VALUE;
    private String runText;
    private int scoreKey = Integer.MIN_VALUE;
    private String scoreText;
    private int timeKey = Integer.MIN_VALUE;
    private String timeText;
    private int rivalTagKey = Integer.MIN_VALUE;
    private String rivalTagText;
    private int paceHintKey = Integer.MIN_VALUE;
    private String paceHint;

    private static final int LEFT_ROAD = 0;
    private static final int RIGHT_ROAD = 1;
    private static final int SLOT_ROAD = 2;
    private static final String[] ROAD_NAMES = {"SHORTCUT", "WIDE", "SLOT"};

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    /*
     * 3.29.0: the low range on the horizon was one concave path of ~120 points across three screen
     * widths, rasterised on the CPU and uploaded every frame. Its peaks repeat every four segments
     * (the height hash is (n * 2971) & 3), so it is baked once into an alpha strip a whole number
     * of those periods wide and drawn edge to edge in the range's colour: the same outline, exactly.
     */
    private Bitmap rangeStrip;
    private float rangeStripDp = -1f;
    /** The strip's period in canvas pixels, how many bitmap pixels hold it, and where its rows sit. */
    private float rangePeriod;
    private int rangePeriodPx;
    private float rangeTopRel;
    private static final int RANGE_PAD = 2;
    /** Draws the baked strip: filtered, never antialiased, so copies meet edge to edge. */
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect stripSrc = new Rect();
    private final RectF stripDst = new RectF();
    /** The heat shimmer's three wavering lines, as one batch of short segments. */
    private final float[] shimmerPts = new float[3 * 24 * 4];
    private final Fx.Particles fx = new Fx.Particles();
    private final Fx.Shake shake = new Fx.Shake();
    private final java.util.Random rng = new java.util.Random();
    private final CanyonRouteMap map;
    private final int[] forkChoices = new int[12];
    private int forksTaken;
    // 3.19.5 scenery: mesas on the horizon, vultures, wall strata, boulders, dust behind the craft.
    private double dustClock;

    private boolean started;
    private boolean over;
    private boolean finished;
    private double runStart;
    /** Session clock at the first stroke: the hunter speeds up with run time, not session time. */
    private double runStartSeconds;
    private double x;                 // metres travelled
    /** Metres from the racing line (not the world), smoothed. */
    private float lateral;
    private float lateralVel;
    private float bank;
    private double hunterGap = 55;    // metres behind
    private double scrapeUntil;
    private int scrapes;
    private int shortcuts;
    private int score;
    /** Pace averaged over ~1.2 s, and over ~20 s. */
    private float smoothSpeed;
    private float recentSpeed;

    private double forkStart;
    private double forkEnd;
    /** True when this fork is the two-spire version with a slot down the middle. */
    private boolean forkSlot;
    /** -1 undecided, else LEFT_ROAD / RIGHT_ROAD / SLOT_ROAD. */
    private int forkRoad = -1;

    /** Spires at one distance: centres and half width, written by {@link #bands}. */
    private final float[] bandC = new float[2];
    private float bandHalf;
    private int bandCount;

    private String popupText = "";
    private int popupColor = TEXT;
    private double popupUntil;
    private int lastPhase;

    private LinearGradient skyShader;
    private float skyT = -1f;
    private float skyHorizon;
    /** HUD panel gradients - mirror, boost meter, position bar - cached by their rows. */
    private final LinearGradient[] panelShader = new LinearGradient[3];
    private final float[] panelTop = {-1f, -1f, -1f};
    private final float[] panelBottom = {-1f, -1f, -1f};
    /** The mirror's glass: the canyon behind you, sky over sand, in the current light. */
    private LinearGradient mirrorShader;
    private float mirrorT = -1f;
    private float mirrorTop = -1f;

    /* ---------- the race ---------- */

    private int tier;
    /**
     * The score {@link #tier} was decided from, read once at the start of the run. The route map
     * is drawn from this rather than the live score: points earned mid-run do not put a slot in
     * the rock until the next run, so a padlock opening on screen would be a lie.
     */
    private float unlockScore;
    private int pointMul = 1;
    private float dayOffset;

    private float nextCheckAt;
    private int checkIndex;
    private double lastCheckSeconds;
    private boolean cleanSinceCheck = true;
    private int golds;
    private int silvers;
    private int bronzes;

    private int boostCharges;
    private int boostCapacity = 3;
    private double boostUntil;
    private double boostFullSince;
    private double boostMetres;
    private float boostGlow;
    private float boostHitX;
    private float boostHitY;
    private float boostHitW;
    private float boostHitH;

    /** The rival craft: the thing ahead, while the hunter is the thing behind. */
    private double rivalX;
    private float rivalSpeed;
    private double rivalSurgeUntil;
    private double rivalNextSurge;
    private String rivalTaunt = "";
    private double rivalTauntUntil;
    private boolean rivalWasAhead;
    private int tauntSeq;

    private double finishSeconds;
    private float finishMargin;
    private int finishMedal = CanyonRouteMap.NO_MEDAL;
    private double finishAt;
    private boolean photo;
    /**
     * The finish card's text and the footer's best time, built once rather than reformatted every
     * frame: {@link CanyonRouteMap#time} runs a Formatter, and the footer drew one 60 times a
     * second for a figure that only changes when a run ends.
     */
    private String finishTitle = "";
    private String finishTimeText = "";
    private String finishLine1 = "";
    private String finishLine2 = "";
    private String bestExitText = "--";

    /* ---------- 3.40: the canyon floor in real 3D, a page under the panels ---------- */

    /**
     * The picture. The page draws the canyon, the buggies, the truck and the gates from what
     * {@link #state} and the events say; every rule, tap, record and panel stays here, and
     * {@link #drawFlat} takes over whenever the page cannot draw.
     */
    private final ScenePage page = new ScenePage(getContext(), "drive", "CANYON", "drive/drive.html", this, this::drawHud);
    private final StringBuilder feed = new StringBuilder(700);
    /** Runs driven since the game was made: a new number tells the page to start over. */
    private int runNo;
    /* What the rules found this frame, kept for whichever picture draws it. */
    private float nowOff;
    private float nowLeft = -(CANYON_HALF - WALL_MARGIN);
    private float nowRight = CANYON_HALF - WALL_MARGIN;
    private boolean nowSpire;
    private boolean nowScraping;
    /** Where the rock that is being touched stands: -1 to the left of the buggy, 1 to its right. */
    private int nowSide;
    private float nowNear;
    private float nowDay;

    CanyonChaseGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        this.map = new CanyonRouteMap(context.getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onStart() {
        started = false;
        over = false;
        finished = false;
        x = 0;
        lateral = 0f;
        lateralVel = 0f;
        bank = 0f;
        hunterGap = 55;
        scrapes = 0;
        shortcuts = 0;
        score = 0;
        smoothSpeed = 0f;
        recentSpeed = (float) profile.typicalSpeed();
        rng.setSeed(31);
        unlockScore = bests.get("chase.score", 0f);
        tier = CanyonRouteMap.tiers(unlockScore);
        boostCapacity = tier >= 2 ? 4 : 3;
        pointMul = tier >= 3 ? 2 : 1;
        dayOffset = tier >= 3 ? 760f : 0f;
        boostCharges = 0;
        boostUntil = 0;
        boostFullSince = 0;
        boostMetres = 0;
        boostGlow = 0f;
        forkStart = 260;
        forkEnd = forkStart + FORK_LEN;
        forkSlot = tier >= 1;
        forkRoad = -1;
        forksTaken = 0;
        for (int i = 0; i < forkChoices.length; i++) {
            forkChoices[i] = -1;
        }
        nextCheckAt = CHECK_METRES;
        checkIndex = 0;
        lastCheckSeconds = 0;
        cleanSinceCheck = true;
        golds = 0;
        silvers = 0;
        bronzes = 0;
        rivalX = 60;
        rivalSpeed = (float) profile.typicalSpeed();
        rivalSurgeUntil = 0;
        rivalNextSurge = 18;
        rivalTauntUntil = 0;
        rivalWasAhead = true;
        tauntSeq = 0;
        photo = false;
        finishTitle = "";
        finishTimeText = "";
        finishLine1 = "";
        finishLine2 = "";
        bestExitText = bests.has("chase.exit") ? CanyonRouteMap.time(bests.get("chase.exit", 0f)) : "--";
        popupUntil = 0;
        lastPhase = 0;
        map.collapse();
        camInit = false;
        drive = 0f;
        pitch = 0f;
        pitchVel = 0f;
        lunge = 0f;
        lungeVel = 0f;
        zoom = 0f;
        zoomVel = 0f;
        flash = 0f;
        gateRingAge = 9f;
        dustRingAge = 9f;
        driveLatched = false;
        nowOff = 0f;
        nowScraping = false;
        nowSpire = false;
        nowNear = 0f;
        nowDay = CanyonFlightGame.Daylight.progress(dayOffset);
        runNo++;
        page.open();
    }

    @Override
    protected void onResume() {
        page.open();
    }

    @Override
    protected void onStop() {
        page.close();
    }

    @Override
    android.view.View pageView() {
        return page;
    }

    /** Between the score and the mirror, and between the mirror and the route. */
    @Override
    float[] shuffleSpots() {
        return page.covers() ? SHUFFLE_SPOTS : null;
    }

    private static final float[] SHUFFLE_SPOTS = {330f, 10f, 549f, 290f};

    @Override
    protected boolean coveredByPage() {
        return page.covers();
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (!started && driving && boat.value() > 0.3f) {
            started = true;
            runStart = sessionMeters;
            runStartSeconds = sessionSeconds;
            recentSpeed = Math.max(boat.value(), (float) profile.lowSpeed());
            rivalX = 60;
            rivalNextSurge = sessionSeconds + 18;
            lastCheckSeconds = activeSeconds;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            if (over || finished) {
                start();
                return true;
            }
            float tx = e.getX();
            float ty = e.getY();
            if (page.covers()) {
                if (tapRoute(tx, ty)) {
                    page.hudNow();
                    return true;
                }
                placeBoost(getHeight());
            } else if (map.tap(tx, ty)) {
                invalidate();
                return true;
            }
            if (boostHitW > 0 && tx >= boostHitX - dp(10f) && tx <= boostHitX + boostHitW + dp(10f)
                    && ty >= boostHitY - dp(14f) && ty <= boostHitY + boostHitH + dp(14f)) {
                fireBoost();
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    /** Canyon centreline at a given distance: two sines so the bends never repeat predictably. */
    private float centreAt(double metres) {
        return (float) (Math.sin(metres / 46.0) * 9.5 + Math.sin(metres / 17.0) * 3.2);
    }

    /** 0 outside the fork, rising to 1 over 12 m at each end, so the rock is a wedge. */
    private float forkRamp(double m) {
        if (m < forkStart || m > forkEnd) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, (float) Math.min(m - forkStart, forkEnd - m) / 12f));
    }

    /** The spires at a distance: one centred, or two with the slot between them. */
    private void bands(double m) {
        float ramp = forkRamp(m);
        if (ramp <= 0f) {
            bandCount = 0;
            bandHalf = 0f;
            return;
        }
        if (forkSlot) {
            bandC[0] = -SLOT_OFFSET;
            bandC[1] = SLOT_OFFSET;
            bandHalf = SLOT_HALF * ramp;
            bandCount = 2;
        } else {
            bandC[0] = 0f;
            bandHalf = SPIRE * ramp;
            bandCount = 1;
        }
    }

    /** Distance from the line to the left wall; the plain shortcut squeezes it, the slot does not. */
    private float leftWall(double m) {
        return CANYON_HALF - (forkSlot ? 0f : SQUEEZE) * forkRamp(m);
    }

    /** Where the middle of each road through the fork sits, in metres off the racing line. */
    private float roadCentre(int road) {
        float leftLimit = -(CANYON_HALF - (forkSlot ? 0f : SQUEEZE) - WALL_MARGIN);
        float rightLimit = CANYON_HALF - WALL_MARGIN;
        if (road == SLOT_ROAD) {
            return 0f;
        }
        float edge = (forkSlot ? SLOT_OFFSET + SLOT_HALF : SPIRE) + ROCK_MARGIN;
        return road == LEFT_ROAD ? (leftLimit - edge) / 2f : (rightLimit + edge) / 2f;
    }

    /** The pace that puts you on the line: half the profile's typical, half what you have held lately. */
    private float paceCentre() {
        return 0.5f * (float) profile.typicalSpeed() + 0.5f * recentSpeed;
    }

    /** Pace that takes you from the line to a wall's edge. */
    private float paceSpread() {
        return (float) Math.max(0.3, (profile.highSpeed() - profile.lowSpeed()) / 2.0);
    }

    /**
     * Where you want to sit, in metres from the racing line.
     *
     * <p>With a handle tilt sensor this is where you steered, less the bend pushing you to its
     * outside. Without one it is pace against your own centre, following the bends for you.
     */
    private float lateralFor(float bendAhead) {
        if (hasSteering()) {
            return steering() * (CANYON_HALF - 2.5f) - bendAhead * 0.45f;
        }
        float f = (smoothSpeed - paceCentre()) / paceSpread();
        f = Math.max(-1.25f, Math.min(1.25f, f));
        // Pace is still building for the first ~40 m of a run (about ten strokes); steering eases
        // in over that stretch so a standing start does not throw the craft into the left wall.
        float warm = started ? Math.max(0f, Math.min(1f, (float) x / 40f)) : 0f;
        return f * (CANYON_HALF - 2.5f) * warm;
    }

    private void popup(String text, int color) {
        popupText = text;
        popupColor = color;
        popupUntil = sessionSeconds + 1.6;
    }

    /* ---------- boost ---------- */

    private void fireBoost() {
        if (boostCharges <= 0 || boosting() || !started || over || finished) {
            return;
        }
        boostUntil = sessionSeconds + BOOST_PER_CHARGE * boostCharges;
        hunterGap = Math.min(90, hunterGap + 4 * boostCharges);
        boostCharges = 0;
        boostFullSince = 0;
        shake.kick(dp(6f));
        page.event("boost", boostUntil - sessionSeconds);
        popup("BOOST", 0xFFFF8A3D);
        juice(0xFFFF8A3D, 1f, 0f);
    }

    private boolean boosting() {
        return sessionSeconds < boostUntil;
    }

    private float boostSpeed() {
        return (float) profile.typicalSpeed() * (tier >= 2 ? 1.5f : 1.1f);
    }

    /* ---------- the rival ---------- */

    private void stepRival(float dt) {
        if (sessionSeconds > rivalNextSurge) {
            rivalSurgeUntil = sessionSeconds + 7;
            rivalNextSurge = sessionSeconds + 20 + rng.nextFloat() * 12f;
            rivalTaunt = CanyonRouteMap.taunt(CanyonRouteMap.TAUNT_SURGE_KIND, tauntSeq++);
            rivalTauntUntil = sessionSeconds + 2.6;
        }
        float base = (float) profile.typicalSpeed() * 0.97f;
        float target = base * (sessionSeconds < rivalSurgeUntil ? 1.2f : 1f);
        target += (float) Math.max(-0.7, Math.min(0.7, (x - rivalX) * 0.012));
        rivalSpeed += (target - rivalSpeed) * Math.min(1f, dt * 1.2f);
        rivalX += rivalSpeed * dt;
        // A Schmitt trigger, not a bare comparison: the rubber band keeps the two of you within a
        // metre or two, and your distance comes from a coasted speed that dips between strokes, so
        // a plain `rivalX > x` flips several times a stroke near parity - and each flip paid +10.
        boolean ahead = rivalWasAhead ? rivalX > x - LEAD_HYSTERESIS : rivalX > x + LEAD_HYSTERESIS;
        if (ahead != rivalWasAhead) {
            rivalWasAhead = ahead;
            rivalTaunt = CanyonRouteMap.taunt(ahead ? CanyonRouteMap.TAUNT_AHEAD_KIND
                    : CanyonRouteMap.TAUNT_BEHIND_KIND, tauntSeq++);
            rivalTauntUntil = sessionSeconds + 2.8;
            page.event("lead", ahead ? 0 : 1);
            if (!ahead) {
                score += 10 * pointMul;
                popup("PAST THE RIVAL  +" + (10 * pointMul), ACCENT);
                juice(ACCENT, 0.5f, dp(3f));
            } else {
                popup("THE RIVAL IS PAST YOU", 0xFFE8557F);
                juice(0xFFE8557F, 0.35f, 0f);
            }
        }
    }

    private void finishRun() {
        finished = true;
        finishSeconds = Math.max(0.1, activeSeconds);
        finishMedal = CanyonRouteMap.medal(finishSeconds, EXIT_METRES, profile);
        finishMargin = (float) (x - rivalX);
        photo = Math.abs(finishMargin) <= 12f;
        finishAt = sessionSeconds;
        score += 20 * pointMul;
        if (finishMargin > 0) {
            score += 20 * pointMul;
        }
        shake.kick(dp(8f));
        page.event("finish", finishMargin);
        bests.recordLowest("chase.exit", (float) finishSeconds);
        saveRecords();
        // The card's text, built once: it is a still picture, not an animation.
        boolean won = finishMargin > 0;
        bestExitText = bests.has("chase.exit") ? CanyonRouteMap.time(bests.get("chase.exit", 0f)) : "--";
        finishTitle = photo ? "PHOTO FINISH" : won ? "YOU BEAT THE RIVAL OUT" : "THE RIVAL GOT OUT FIRST";
        finishTimeText = CanyonRouteMap.time(finishSeconds);
        finishLine1 = scrapes + " scrapes  ·  " + shortcuts + " shortcuts  ·  " + golds + " gold  ·  score " + score;
        String best = bests.has("chase.exit") ? "  ·  best " + bestExitText : "";
        finishLine2 = (won ? "won by " : "lost by ")
                + String.format(java.util.Locale.US, "%.1f m", Math.abs(finishMargin))
                + best + "  ·  tap to run it again";
    }

    private void saveRecords() {
        bests.recordHighest("chase.distance", (float) x);
        bests.recordHighest("chase.score", score);
        bests.recordHighest("chase.gold", golds);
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
     * One frame of the game itself: where you are across the canyon, the rock, the forks, the gates,
     * the rival and the hunter. It is the first half of what {@code render} was before 3.40, in the same
     * order, and draws nothing, so the run is the same whichever picture is up.
     */
    private void stepRules(float dt) {
        float speed = boat.value();
        boolean live = started && !over && !finished;
        if (live) {
            if (boosting()) {
                boostMetres += boostSpeed() * dt;
            }
            x = sessionMeters - runStart + boostMetres;
            recentSpeed += (speed - recentSpeed) * Math.min(1f, dt / 20f);
        }
        boostGlow += ((boosting() ? 1f : 0f) - boostGlow) * Math.min(1f, dt * 5f);
        smoothSpeed += (speed - smoothSpeed) * Math.min(1f, dt / 1.2f);

        // Lateral: eased toward the target, so it feels like a craft, not a cursor.
        float canyonBend = (centreAt(x + 24) - centreAt(x)) * 0.9f;
        float targetLat = lateralFor(canyonBend);
        float prevLat = lateral;
        lateral += (targetLat - lateral) * Math.min(1f, (hasSteering() ? 6.0f : 2.0f) * dt);
        lateralVel = dt > 0 ? (lateral - prevLat) / dt : 0f;
        // Bank into the turn: your own drift plus the canyon bending under you. Positive is the
        // right wing down (canvas rotation is clockwise). 3.27.0: the bend term had the wrong sign,
        // so the craft leaned OUT of every bend; this is drawing only, nothing reads it.
        float targetBank = Math.max(-28f, Math.min(28f, lateralVel * 2.4f + canyonBend * 1.1f));
        bank += (targetBank - bank) * Math.min(1f, 4f * dt);

        float offLine = lateral;
        float leftLimit = -(leftWall(x) - WALL_MARGIN);
        float rightLimit = CANYON_HALF - WALL_MARGIN;
        boolean wallHit = offLine < leftLimit || offLine > rightLimit;
        bands(x);
        boolean spireHit = false;
        int hitBand = -1;
        for (int i = 0; i < bandCount; i++) {
            if (Math.abs(offLine - bandC[i]) < bandHalf + ROCK_MARGIN) {
                spireHit = true;
                hitBand = i;
                break;
            }
        }
        boolean scraping = (wallHit || spireHit) && !boosting();
        // Clamped to 1: pinned past a wall this ran over 1, and the alpha built from it
        // ((int)(n*8)*16) then overflowed past 255 and wrapped the warning glow back to faint.
        float nearWall = Math.max(0f, Math.min(1f,
                1f - Math.min(offLine - leftLimit, rightLimit - offLine) / 4f));
        nowOff = offLine;
        nowLeft = leftLimit;
        nowRight = rightLimit;
        nowSpire = spireHit;
        nowScraping = scraping;
        nowSide = spireHit ? (offLine > bandC[Math.max(0, hitBand)] ? -1 : 1) : offLine > 0 ? 1 : -1;
        nowNear = nearWall;

        if (live) {
            stepRival(dt);
            if (boostCharges >= boostCapacity && !boosting()) {
                if (boostFullSince == 0) {
                    boostFullSince = sessionSeconds;
                } else if (sessionSeconds - boostFullSince > 5) {
                    fireBoost();
                }
            } else if (boostCharges < boostCapacity) {
                boostFullSince = 0;
            }
            // Fork: the road you are lined up with when the rock begins is the road you take.
            if (forkRoad < 0 && x >= forkStart) {
                int roads = forkSlot ? 3 : 2;
                int best = LEFT_ROAD;
                float bestGapM = Float.MAX_VALUE;
                for (int r = 0; r < roads; r++) {
                    float gap = Math.abs(roadCentre(r) - offLine);
                    if (gap < bestGapM) {
                        bestGapM = gap;
                        best = r;
                    }
                }
                forkRoad = best;
                page.event("fork", forkStart, best);
                if (forksTaken < forkChoices.length) {
                    forkChoices[forksTaken++] = best;
                }
                popup(best == SLOT_ROAD ? "THE SLOT  -  THREAD IT"
                                : best == LEFT_ROAD ? "SHORTCUT  -  MIND THE WALLS" : "WIDE ROAD",
                        best == RIGHT_ROAD ? ACCENT : 0xFFF5C518);
            }
            if (forkRoad >= 0 && x > forkEnd) {
                page.event("through", forkRoad);
                if (forkRoad == SLOT_ROAD) {
                    hunterGap += SLOT_GAIN;
                    shortcuts++;
                    score += 12 * pointMul;
                    popup("THREADED THE SLOT  +" + Math.round(SLOT_GAIN) + " m", 0xFFFF8A3D);
                    fx.burst(shipSX, shipSY, 30, dp(320f), 0.6f, dp(5f), 0xFFFF8A3D, false);
                    juice(0xFFFF8A3D, 0.8f, dp(7f));
                } else if (forkRoad == LEFT_ROAD) {
                    hunterGap += SHORTCUT_GAIN;
                    shortcuts++;
                    score += 5 * pointMul;
                    popup("SHORTCUT  +" + Math.round(SHORTCUT_GAIN) + " m", 0xFFF5C518);
                    fx.burst(shipSX, shipSY, 26, dp(300f), 0.6f, dp(5f), 0xFFF5C518, false);
                    juice(0xFFF5C518, 0.7f, dp(6f));
                } else {
                    popup("THROUGH THE WIDE ROAD", ACCENT);
                }
                forkStart = forkEnd + 300 + rng.nextFloat() * 200;
                forkEnd = forkStart + FORK_LEN;
                forkSlot = tier >= 1;
                forkRoad = -1;
            }
            if (scraping && sessionSeconds > scrapeUntil) {
                scrapeUntil = sessionSeconds + 0.6;
                scrapes++;
                cleanSinceCheck = false;
                hunterGap -= 7;
                shake.kick(dp(12f));
                // Knocked back off the rock, toward the nearest open lane.
                float away = spireHit ? (offLine > bandC[Math.max(0, hitBand)] ? 1f : -1f)
                        : (offLine > 0 ? -1f : 1f);
                lateral += away * 2.5f;
                page.event("scrape", -away, spireHit ? 1 : 0);
                // Sparks off the wingtip that touched: the obstacle is on the side away from "away".
                fx.burst(shipSX - away * dp(spireHit ? 70f : 125f), shipSY + dp(8f), 26, dp(260f), 0.5f,
                        dp(4f), 0xFFFFC04A, false);
                fx.burst(shipSX - away * dp(spireHit ? 70f : 125f), shipSY + dp(8f), 14, dp(160f), 0.7f,
                        dp(7f), 0xFFD89A3A, false);
                flash = Math.max(flash, 0.55f);
                flashColor = BAD;
            }
            // Timing gates: the split medalled against this rower's own speeds, and a clean one
            // (no rock since the last gate) charges the boost.
            while (x >= nextCheckAt && nextCheckAt < EXIT_METRES) {
                double split = Math.max(0.1, activeSeconds - lastCheckSeconds);
                lastCheckSeconds = activeSeconds;
                checkIndex++;
                int medal = CanyonRouteMap.medal(split, CHECK_METRES, profile);
                if (medal == CanyonRouteMap.GOLD) {
                    golds++;
                    score += 6 * pointMul;
                } else if (medal == CanyonRouteMap.SILVER) {
                    silvers++;
                    score += 4 * pointMul;
                } else if (medal == CanyonRouteMap.BRONZE) {
                    bronzes++;
                    score += 2 * pointMul;
                }
                String extra = "";
                if (cleanSinceCheck && boostCharges < boostCapacity) {
                    boostCharges++;
                    extra = "  ·  CLEAN, BOOST " + boostCharges + "/" + boostCapacity;
                }
                cleanSinceCheck = true;
                page.event("gate", checkIndex, medal);
                popup("CP " + checkIndex + "  " + CanyonRouteMap.MEDAL_NAME[medal] + "  "
                        + CanyonRouteMap.time(split) + extra, CanyonRouteMap.MEDAL_COLOR[medal]);
                fx.burst(shipSX, shipSY, 34, dp(340f), 0.7f, dp(5f), CanyonRouteMap.MEDAL_COLOR[medal], false);
                juice(CanyonRouteMap.MEDAL_COLOR[medal], 1f, dp(8f));
                nextCheckAt += CHECK_METRES;
            }
            // The hunter holds a little under the rower's own low pace and creeps faster.
            float hunterSpeed = (float) (profile.lowSpeed() * 0.85) + (float) (sessionSeconds - runStartSeconds) / 240f;
            hunterGap += (speed + (boosting() ? boostSpeed() : 0f) - hunterSpeed) * dt;
            hunterGap = Math.min(90, hunterGap);
            if (hunterGap <= 0) {
                over = true;
                page.event("caught");
                saveRecords();
                juice(BAD, 1f, dp(14f));
            } else if (x >= EXIT_METRES) {
                finishRun();
                juice(0xFFF2F2EE, 1f, 0f);
            }
        }
        nowDay = CanyonFlightGame.Daylight.progress(x + dayOffset);
        int phase = CanyonFlightGame.Daylight.phaseIndex(nowDay);
        if (phase != lastPhase) {
            if (started && phase > lastPhase) {
                popup(CanyonFlightGame.Daylight.phaseName(phase), 0xFFFFC27A);
            }
            lastPhase = phase;
        }
    }

    /** The flat picture of 3.27-3.39: drawn when the page cannot be (an old WebView, a lost context, a page too slow to row to). */
    private void drawFlat(Canvas c, float dt, float w, float h) {
        float speed = boat.value();
        boolean live = started && !over && !finished;
        shake.step(dt);
        fx.step(dt, 0f);
        stepMotion(Math.min(dt, 0.05f), speed, w, h, live);
        float offLine = nowOff;
        float leftLimit = nowLeft;
        float rightLimit = nowRight;
        boolean spireHit = nowSpire;
        boolean scraping = nowScraping;
        float nearWall = nowNear;
        float danger = (float) Math.max(0, 1 - hunterGap / 26.0);
        float horizon = horizonY;
        float dayT = nowDay;
        float dusk = CanyonFlightGame.Daylight.shade(dayT);
        int phase = lastPhase;

        c.save();
        c.translate(shake.dx, shake.dy);
        // The camera rolls with the craft's bank, part of the way, so turns feel banked.
        c.rotate(-bank * 0.35f, w / 2f, h * GROUND_Y);
        // Push in on the drive, pull wide on boost: a zoom anchored on the sand under the craft.
        float ws = 1f + 0.06f * zoom - 0.08f * boostGlow;
        c.scale(ws, ws, shipSX > 0f ? shipSX : w / 2f, h * GROUND_Y);

        // Sky, sun and skyline sit at infinity: they pan with the camera's yaw but never parallax.
        c.save();
        c.translate(vpX - w / 2f, 0f);
        if (skyShader == null || skyT != dayT || skyHorizon != horizon) {
            skyT = dayT;
            skyHorizon = horizon;
            skyShader = new LinearGradient(0, 0, 0, horizon, CanyonFlightGame.Daylight.top(dayT),
                    CanyonFlightGame.Daylight.horizon(dayT), Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(skyShader);
        c.drawRect(-w, -h, w * 2, horizon, paint);
        paint.setShader(null);
        drawSun(c, w, horizon, dayT);
        drawHorizonLife(c, w, horizon, dusk, dayT);
        c.restore();

        // The canyon, far to near, with everything standing in it drawn at its own depth.
        drawCanyon(c, w, h, dayT, dusk);
        drawShimmer(c, w, dusk);
        drawStreaks(c, speed);
        drawHero(c, w, h, speed, scraping, live);
        // A rival that has dropped in between the camera and your craft is nearer than you are.
        float rz = (float) (rivalX - x) + camD;
        if (rivalX < x && rz > NEAR_Z + 0.4f) {
            drawRival(c, w, h, rz);
        }
        fx.draw(c);
        drawGateRing(c);
        c.restore();

        // Close to a wall: its side of the screen warms, before the scrape.
        if (live && nearWall > 0.05f) {
            boolean rightSide = rightLimit - offLine < offLine - leftLimit;
            Fx.glow(c, rightSide ? w : 0f, h * 0.6f, w * 0.3f, ((int) (nearWall * 15) * 16 << 24) | 0xF0655D);
        }
        if (flash > 0.02f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(((int) (flash * flash * 120f) << 24) | (flashColor & 0x00FFFFFF));
            c.drawRect(0, 0, w, h, paint);
        }
        Fx.vignette(c, w, h, 0.3f + danger * 0.6f, danger > 0.15f ? 0x7A0A0A : 0x000000);

        // Rear-view mirror: the hunter, larger as it closes.
        float mw = dp(150f);
        float mh = dp(58f);
        float mx = w / 2f - mw / 2f;
        float my = dp(8f);
        panel(c, 0, mx, my, mx + mw, my + mh);
        float gt = my + dp(15f);
        float gb = my + mh - dp(5f);
        if (mirrorShader == null || mirrorT != dayT || mirrorTop != gt) {
            mirrorT = dayT;
            mirrorTop = gt;
            int sand = CanyonFlightGame.Daylight.blend(0xFF7A5232, 0xFF1C1220, dusk);
            mirrorShader = new LinearGradient(0, gt, 0, gb,
                    new int[] {CanyonFlightGame.Daylight.top(dayT), CanyonFlightGame.Daylight.horizon(dayT),
                            blend(sand, 0xFF000000, 0.2f), sand},
                    new float[] {0f, 0.5f, 0.52f, 1f}, Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(mirrorShader);
        c.drawRoundRect(mx + dp(5f), gt, mx + mw - dp(5f), gb, dp(3f), dp(3f), paint);
        paint.setShader(null);
        // A glass sheen across the top-left corner.
        paint.setColor(0x22FFFFFF);
        path.rewind();
        path.moveTo(mx + dp(5f), gt);
        path.lineTo(mx + mw * 0.42f, gt);
        path.lineTo(mx + mw * 0.26f, gb);
        path.lineTo(mx + dp(5f), gb);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(danger > 0.4f ? BAD : 0xFF2A3648);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        c.drawRoundRect(mx, my, mx + mw, my + mh, dp(8f), dp(8f), paint);
        paint.setStyle(Paint.Style.FILL);
        float hs = dp(6f) + (float) Math.max(0, (90 - hunterGap)) / 90f * dp(26f);
        float hx = mx + mw / 2f - offLine * dp(1.6f);
        float hy = my + mh * 0.62f;
        paint.setColor(blend(0xFF6B3A8A, 0xFFFF3B5C, danger));
        path.rewind();
        path.moveTo(hx, hy - hs);
        path.lineTo(hx - hs * 1.3f, hy + hs * 0.6f);
        path.lineTo(hx, hy + hs * 0.2f);
        path.lineTo(hx + hs * 1.3f, hy + hs * 0.6f);
        path.close();
        c.drawPath(path, paint);
        paint.setColor(0xFFF5C518);
        c.drawCircle(hx - hs * 0.35f, hy - hs * 0.25f, Math.max(dp(1.5f), hs * 0.16f), paint);
        c.drawCircle(hx + hs * 0.35f, hy - hs * 0.25f, Math.max(dp(1.5f), hs * 0.16f), paint);
        // The rival shows in the mirror too once you are past it.
        if (!rivalWasAhead && started) {
            float rs = dp(5f);
            float rx = mx + mw * 0.2f;
            paint.setColor(0xFFE8557F);
            path.rewind();
            path.moveTo(rx, hy - rs);
            path.lineTo(rx - rs * 1.2f, hy + rs * 0.6f);
            path.lineTo(rx + rs * 1.2f, hy + rs * 0.6f);
            path.close();
            c.drawPath(path, paint);
        }
        label(c, "BEHIND YOU", mx + mw / 2f, my + dp(11f), 7.5f, FAINT, Paint.Align.CENTER);

        // HUD. Every changing figure is cached against the value it shows, so the HUD builds a
        // string only when a number actually changes rather than sixty times a second.
        String big;
        int col;
        if (!started) {
            big = "SOMETHING IS FOLLOWING";
            col = DIM;
        } else if (over) {
            big = "CAUGHT";
            col = BAD;
        } else if (finished) {
            big = "";
            col = TEXT;
        } else {
            int g = (int) Math.round(hunterGap);
            if (g != gapKey || gapText == null) {
                gapKey = g;
                gapText = g + " m";
            }
            big = gapText;
            col = hunterGap > 40 ? ACCENT : hunterGap > 18 ? WARN : BAD;
        }
        if (big.length() > 0) {
            bold(c, big, w / 2f, my + mh + dp(26f), started && !over ? 34f : 20f, col, Paint.Align.CENTER);
        }
        boolean sensor = hasSteering();
        double toFork = forkStart - x;
        String cap;
        int capCol;
        if (!started) {
            cap = sensor ? "take a stroke - tilt the handle to steer" : "take a stroke - your pace steers you across the canyon";
            capCol = FAINT;
        } else if (over) {
            int key = (int) Math.round(x) * 31 + scrapes * 7919 + shortcuts;
            if (key != overCapKey || overCap == null) {
                overCapKey = key;
                overCap = "ran " + Math.round(x) + " m  ·  " + scrapes + " scrapes  ·  " + shortcuts
                        + " shortcuts  ·  tap to run again";
            }
            cap = overCap;
            capCol = BAD;
        } else if (finished) {
            cap = "";
            capCol = TEXT;
        } else if (boosting()) {
            cap = "BOOST  -  NOTHING CAN TOUCH YOU";
            capCol = 0xFFFF8A3D;
        } else if (scraping) {
            cap = spireHit ? "ON THE ROCK" : "SCRAPING THE WALL";
            capCol = BAD;
        } else if (forkRoad < 0 && toFork < 90) {
            int key = (int) Math.max(0, Math.round(toFork)) * 4 + (forkSlot ? 2 : 0) + (sensor ? 1 : 0);
            if (key != forkCapKey || forkCap == null) {
                forkCapKey = key;
                forkCap = "FORK IN " + Math.max(0, Math.round(toFork)) + " m  ·  "
                        + (forkSlot
                        ? (sensor ? "LEFT SHORTCUT, CENTRE SLOT, RIGHT WIDE" : "EASE OFF FOR THE SHORTCUT, HOLD YOUR PACE FOR THE SLOT")
                        : (sensor ? "STEER LEFT FOR THE SHORTCUT, RIGHT FOR THE WIDE ROAD"
                        : "EASE OFF FOR THE SHORTCUT, PULL FOR THE WIDE ROAD"));
            }
            cap = forkCap;
            capCol = 0xFFF5C518;
        } else if (forkRoad == SLOT_ROAD) {
            cap = sensor ? "THE SLOT - DEAD STRAIGHT" : "THE SLOT - HOLD EXACTLY THIS PACE";
            capCol = 0xFFFF8A3D;
        } else if (forkRoad == LEFT_ROAD) {
            cap = sensor ? "SHORTCUT - HOLD IT STRAIGHT" : "SHORTCUT - HOLD THIS EASY PACE";
            capCol = 0xFFF5C518;
        } else if (Math.abs(offLine) < 3f || forkRoad == RIGHT_ROAD) {
            cap = forkRoad == RIGHT_ROAD ? "WIDE ROAD - KEEP RIGHT OF THE ROCK" : "ON THE LINE";
            capCol = ACCENT;
        } else if (sensor) {
            cap = offLine > 0 ? "STEER LEFT" : "STEER RIGHT";
            capCol = FAINT;
        } else {
            cap = offLine > 0 ? "EASE OFF TO COME LEFT" : "PULL HARDER TO GO RIGHT";
            capCol = FAINT;
        }
        if (cap.length() > 0) {
            bold(c, cap, w / 2f, my + mh + dp(42f), 11f, capCol, Paint.Align.CENTER);
        }
        // The race against the rival, and how much canyon is left.
        if (started && !finished && !over) {
            float lead = (float) (x - rivalX);
            int la = Math.round(lead);
            int lb = Math.max(0, (int) Math.round(EXIT_METRES - x));
            int lc = golds * 10000 + silvers * 100 + bronzes;
            if (la != leadKeyA || lb != leadKeyB || lc != leadKeyC || leadText == null) {
                leadKeyA = la;
                leadKeyB = lb;
                leadKeyC = lc;
                leadText = (lead >= 0 ? "LEADING BY " + Math.round(lead) + " m" : "RIVAL AHEAD BY " + Math.round(-lead) + " m")
                        + "   ·   " + lb + " m TO THE EXIT   ·   "
                        + golds + "G " + silvers + "S " + bronzes + "B";
            }
            label(c, leadText, w / 2f, my + mh + dp(58f), 9f, lead >= 0 ? ACCENT : 0xFFE8557F, Paint.Align.CENTER);
        }
        if (sessionSeconds < rivalTauntUntil) {
            bold(c, rivalTaunt, w / 2f, h * 0.34f, 16f, 0xFFFF9ABF, Paint.Align.CENTER);
        }
        if (sessionSeconds < popupUntil) {
            float age = (float) (1.6 - (popupUntil - sessionSeconds));
            float rise = age * dp(24f);
            // Pops in big and settles: the scale, never the alpha, so the text never greys out.
            float pop = age < 0.18f ? 1.35f - 0.35f * (age / 0.18f) : 1f;
            c.save();
            c.scale(pop, pop, w / 2f, h * 0.5f - rise);
            bold(c, popupText, w / 2f, h * 0.5f - rise, 24f, popupColor, Paint.Align.CENTER);
            c.restore();
        }

        drawPositionBar(c, w, h, offLine, leftLimit, rightLimit, sensor);
        drawBoostMeter(c, w, h);
        float mapW = Math.min(dp(230f), w * 0.28f);
        map.draw(c, dp(16f), dp(20f), mapW, (float) (x / EXIT_METRES), forkChoices,
                Math.max(5, forksTaken), ROAD_NAMES, unlockScore,
                (int) (EXIT_METRES / CHECK_METRES) - 1, checkIndex, golds);

        float fy = h - dp(12f);
        float col3 = w / 3f;
        int runM = (int) Math.round(x);
        if (runM != runKey || runText == null) {
            runKey = runM;
            runText = runM + " m";
        }
        if (score != scoreKey || scoreText == null) {
            scoreKey = score;
            scoreText = String.valueOf(score);
        }
        stat(c, col3 * 0.5f, fy, runText, "RUN");
        stat(c, col3 * 1.5f, fy, scoreText, "SCORE");
        stat(c, col3 * 2.5f, fy, bestExitText, "BEST EXIT");
        int tk = phase * 1000000 + (int) activeSeconds;
        if (tk != timeKey || timeText == null) {
            timeKey = tk;
            timeText = CanyonFlightGame.Daylight.phaseName(phase) + "  ·  " + clock(activeSeconds);
        }
        label(c, timeText, w - dp(14f), dp(22f), 8.5f, 0xFFFFC27A, Paint.Align.RIGHT);

        if (finished) {
            float age = (float) (sessionSeconds - finishAt);
            map.photoFinish(c, w, h, Math.max(0f, 1f - age / 0.45f), finishTitle, finishMedal,
                    finishTimeText, finishLine1, finishLine2,
                    ACCENT, 0xFFE8557F, finishMargin, finishSeconds);
        }
    }

    /* ---------- motion: the camera, the stroke and the springs (drawing only) ---------- */

    /** A flash, a shockwave ring round the craft, a camera punch and a shake: one event's juice. */
    private void juice(int color, float strength, float shakePx) {
        flash = Math.max(flash, strength);
        flashColor = color;
        gateRingAge = 0f;
        gateRingColor = color;
        zoomVel -= 7f * strength;
        if (shakePx > 0f) {
            shake.kick(shakePx);
        }
    }

    /**
     * Steps everything that moves with the rower but decides nothing: the drive envelope read
     * from {@link #strokePhase()}, the springs that pitch, lunge and push the camera in on it, the
     * chase camera itself, the wind streaks and the wingtip trails. Game logic never reads any of
     * it - the race is decided entirely in world metres above.
     */
    private void stepMotion(float dt, float speed, float w, float h, boolean live) {
        float typical = (float) Math.max(1.0, profile.typicalSpeed());
        effort = Math.max(0.6f, Math.min(1.4f, speed / typical));

        // The drive: strokePhase climbs only while the paddle is being accelerated by the handle.
        float sp = strokePhase();
        boolean rising = sp > lastStrokePhase + 1e-5f || (sp >= 0.999f && phaseRising);
        phaseRising = rising;
        lastStrokePhase = sp;
        drive += ((rising ? 1f : 0f) - drive) * Math.min(1f, dt * (rising ? 14f : 3.2f));
        if (!driveLatched && rising && sp > 0.12f) {
            driveLatched = true;
            onDrive();
        } else if (driveLatched && !rising && sp < 0.3f) {
            driveLatched = false;
        }
        // Under-damped springs, so the nose overshoots level after the drive and settles: the
        // follow-through that makes the recovery read as a glide rather than a stop.
        pitchVel += (110f * (drive - pitch) - 9f * pitchVel) * dt;
        pitch += pitchVel * dt;
        lungeVel += (70f * (drive * effort - lunge) - 8f * lungeVel) * dt;
        lunge += lungeVel * dt;
        zoomVel += (45f * (drive * effort - zoom) - 9f * zoomVel) * dt;
        zoom += zoomVel * dt;
        flash = Math.max(0f, flash - dt * 3.2f);
        gateRingAge += dt;
        dustRingAge += dt;

        // The chase camera: low and close behind. Its push-in on each drive and its widening on
        // boost are a zoom about your craft (see render), so the craft stays planted while the
        // canyon swells round it.
        focal = w * 0.45f;
        horizonY = h * HORIZON;
        camD = focal * CAM_H / (h * (GROUND_Y - HORIZON));
        float craftX = centreAt(x) + lateral;
        double camM = x - camD;
        float lo = centreAt(camM) - leftWall(camM) + 1.5f;
        float hi = centreAt(camM) + CANYON_HALF - 1.5f;
        float camTarget = Math.max(lo, Math.min(hi, craftX));
        // Look into the bend ahead, so the view swings through the canyon with you.
        float yawTarget = (centreAt(x + 36) - centreAt(x)) / 36f * 0.45f;
        if (!camInit) {
            camX = camTarget;
            camYaw = yawTarget;
            camInit = true;
        }
        camX += (camTarget - camX) * Math.min(1f, dt * 2.6f);
        camYaw += (yawTarget - camYaw) * Math.min(1f, dt * 2.2f);
        vpX = w / 2f - focal * camYaw;

        // Wind streaks travel toward you at the boat's real speed.
        float v = speed + boostGlow * boostSpeed();
        if (!streaksInit) {
            for (int i = 0; i < STREAKS; i++) {
                respawnStreak(i, 2f + (float) Math.random() * 36f);
            }
            streaksInit = true;
        }
        for (int i = 0; i < STREAKS; i++) {
            streakZ[i] -= v * dt;
            if (streakZ[i] < 1.0f) {
                respawnStreak(i, 30f + (float) Math.random() * 10f);
            }
        }
        // Dust off the sand behind the craft, flowing toward the camera at the true rate.
        dustClock += dt;
        if (live && speed > 1.2f && dustClock > 0.045) {
            dustClock = 0;
            float flow = (focal * CAM_H * v / (camD * camD));
            for (int j = 0; j < 2; j++) {
                fx.spawn(shipSX + (float) (Math.random() - 0.5) * dp(150f), shipGY - dp(4f),
                        (float) (Math.random() - 0.5) * dp(160f), flow * (0.7f + (float) Math.random() * 0.5f),
                        0.65f, dp(6f) + (float) Math.random() * dp(7f), 0x70C89A6A, false);
            }
        }
    }

    private void respawnStreak(int i, float z) {
        // Anywhere round the view except a wedge straight up, where the HUD lives.
        double a = -0.2 * Math.PI + Math.random() * 1.4 * Math.PI;
        streakCos[i] = (float) Math.cos(a);
        streakSin[i] = (float) Math.sin(a);
        streakR[i] = 2.2f + (float) Math.random() * 3.2f;
        streakZ[i] = z;
    }

    /** The catch: the craft digs in, dust blows out sideways and the engines flare. */
    private void onDrive() {
        if (!started || over || finished) {
            return;
        }
        for (int j = 0; j < 14; j++) {
            float side = (j % 2 == 0) ? -1f : 1f;
            fx.spawn(shipSX + side * dp(40f + (float) Math.random() * 80f), shipGY - dp(6f),
                    side * dp(220f + (float) Math.random() * 300f) * effort,
                    dp(-40f + (float) Math.random() * 120f), 0.6f,
                    dp(7f) + (float) Math.random() * dp(8f), 0x88D2A574, false);
        }
        for (int j = 0; j < 8; j++) {
            float side = (j % 2 == 0) ? -1f : 1f;
            fx.spawn(shipSX + side * dp(14f) * CRAFT_DRAW, shipSY + dp(14f) * CRAFT_DRAW * 0.74f,
                    side * dp(40f) * (float) Math.random(), dp(420f + (float) Math.random() * 260f), 0.35f,
                    dp(4f) + (float) Math.random() * dp(3f), 0xDDFFC06A, false);
        }
        dustRingAge = 0f;
        shake.kick(dp(2f) * effort);
    }

    /* ---------- projection: a pinhole chase camera, CAM_H above the sand, camD behind you ---------- */

    private float px(float worldX, float z) {
        return vpX + focal * (worldX - camX) / z;
    }

    private float py(float worldY, float z) {
        return horizonY + focal * (CAM_H - worldY) / z;
    }

    private void quad(Canvas c, float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
        path.rewind();
        path.moveTo(ax, ay);
        path.lineTo(bx, by);
        path.lineTo(cx, cy);
        path.lineTo(dx, dy);
        path.close();
        c.drawPath(path, paint);
    }

    /** 0..1, fixed per world segment and salt, so scenery stays where it was put as you pass it. */
    private static float hash01(long k, int salt) {
        long v = k * 0x9E3779B97F4A7C15L + salt * 0xC2B2AE3D27D4EB4FL;
        v ^= v >>> 29;
        v *= 0xBF58476D1CE4E5B9L;
        v ^= v >>> 32;
        return (v & 0xFFFFFF) / (float) 0x1000000;
    }

    /**
     * The canyon, walked from far to near so nearer rock paints over farther. Everything is
     * anchored to world segments: panels, gullies and strata on the walls, ripples, stones, scrub
     * and boulders on the sand. Close to the camera they sweep off the edges of the screen at the
     * boat's real speed, which is what makes it read as fast.
     */
    private void drawCanyon(Canvas c, float w, float h, float dayT, float dusk) {
        int nightFloor = 0xFF1C1220;
        int hz = CanyonFlightGame.Daylight.horizon(dayT);
        int sunC = CanyonFlightGame.Daylight.sun(dayT);
        // One light for the canyon: the sun is ahead and to the right, so the left wall's face is
        // sunlit and the right wall's is in violet shadow, and both recede into the horizon haze.
        int litNear = blend(0xFFB65A30, sunC, 0.22f);
        int shadeNear = 0xFF4A2438;
        float sunLeft = 1f - dusk;
        double camM = x - camD;
        long k0 = (long) Math.floor((camM + NEAR_Z) / SEG_LEN);
        float farZ = SEGMENTS * SEG_LEN;
        paint.setStyle(Paint.Style.FILL);
        for (long kk = k0 + SEGMENTS; kk >= k0; kk--) {
            double m0 = kk * (double) SEG_LEN;
            double mN = Math.max(m0, camM + NEAR_Z);
            double mF = m0 + SEG_LEN;
            float zN = (float) (mN - camM);
            float zF = (float) (mF - camM);
            if (zF <= NEAR_Z + 0.05f) {
                continue;
            }
            float depth = Math.min(1f, zF / farZ);
            // Atmospheric perspective: the farther the rock, the more of the horizon's colour it takes.
            float haze = depth * (0.35f + depth * 0.5f);
            int floor = CanyonFlightGame.Daylight.blend(
                    blend(blend(0xFF7A5232, 0xFFC08A5A, depth), hz, depth * depth * 0.45f), nightFloor, dusk);
            int litWall = CanyonFlightGame.Daylight.blend(blend(litNear, hz, haze), nightFloor, dusk);
            int shadeWall = CanyonFlightGame.Daylight.blend(blend(shadeNear, hz, haze * 0.85f), nightFloor, dusk);
            float cN = centreAt(mN);
            float cF = centreAt(mF);
            float lwN = cN - leftWall(mN);
            float lwF = cF - leftWall(mF);
            float rwN = cN + CANYON_HALF;
            float rwF = cF + CANYON_HALF;
            float lN = px(lwN, zN);
            float lF = px(lwF, zF);
            float rN = px(rwN, zN);
            float rF = px(rwF, zF);
            float yN = py(0f, zN);
            float yF = py(0f, zF);

            // Sand, banded by segment so the floor itself visibly runs toward you.
            paint.setColor((kk & 1L) == 0 ? floor : blend(floor, 0xFF000000, 0.11f));
            quad(c, lN, yN, rN, yN, rF, yF, lF, yF);
            if (zN < 170f) {
                // The scrape zone along each wall: rubble, so you can see where the rock begins.
                paint.setColor(blend(floor, 0xFF5A2A1E, 0.26f));
                quad(c, lN, yN, px(lwN + WALL_MARGIN, zN), yN, px(lwF + WALL_MARGIN, zF), yF, lF, yF);
                quad(c, px(rwN - WALL_MARGIN, zN), yN, rN, yN, rF, yF, px(rwF - WALL_MARGIN, zF), yF);
            }
            if (zN < 240f) {
                // The shadow the right wall throws across the sand.
                paint.setColor(0x34140818);
                quad(c, px(rwN - 4.5f, zN), yN, rN, yN, rF, yF, px(rwF - 4.5f, zF), yF);
            }
            if (zN < 46f) {
                // Wind ripples across the sand, four to a segment.
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(blend(floor, 0xFF000000, 0.2f));
                for (int q = 1; q < 4; q++) {
                    double m = m0 + q * SEG_LEN * 0.25;
                    float z = (float) (m - camM);
                    if (z < NEAR_Z + 0.2f) {
                        continue;
                    }
                    float cc = centreAt(m);
                    float yy = py(0f, z);
                    paint.setStrokeWidth(Math.max(1f, focal * 0.035f / z));
                    c.drawLine(px(cc - leftWall(m) + WALL_MARGIN, z), yy, px(cc + CANYON_HALF - WALL_MARGIN, z), yy, paint);
                }
                paint.setStyle(Paint.Style.FILL);
            }
            float rampN = forkRamp(mN);
            float rampF = forkRamp(mF);
            // Racing line down the middle: dashes you can aim at. Not through a spire.
            if ((kk & 1L) == 0 && rampN <= 0f && rampF <= 0f) {
                double mE = Math.min(mF, m0 + 3.2);
                if (mE > mN) {
                    float zE = (float) (mE - camM);
                    float cE = centreAt(mE);
                    float yE = py(0f, zE);
                    paint.setColor(0xC8FFE28A);
                    quad(c, px(cN - 0.2f, zN), yN, px(cN + 0.2f, zN), yN, px(cE + 0.2f, zE), yE, px(cE - 0.2f, zE), yE);
                }
            }
            if (zN < 55f) {
                drawStones(c, kk, m0, camM, floor);
            }

            // Walls: broken rock, slab by slab, with talus at the foot.
            drawWall(c, 0, kk, m0, mN, mF, camM, zN, litWall, sunC, sunLeft, floor);
            drawWall(c, 1, kk, m0, mN, mF, camM, zN, shadeWall, sunC, sunLeft, floor);
            // Boulders and desert scrub along the scrape zone, fixed to the ground.
            if (zN > NEAR_Z + 0.3f && zN < 100f) {
                drawRoadside(c, kk, m0, camM, depth, dusk, sunLeft, nightFloor);
            }
            // The fork's rock: one slab, or two with the slot between them. Its sun-facing side
            // and top are lit like the left wall, its other side shaded like the right.
            if (rampN > 0.02f || rampF > 0.02f) {
                int slabs = forkSlot ? 2 : 1;
                float halfN = (forkSlot ? SLOT_HALF : SPIRE) * rampN;
                float halfF = (forkSlot ? SLOT_HALF : SPIRE) * rampF;
                float hN = WALL_H * 0.8f * Math.min(1f, rampN * 1.5f);
                float hF = WALL_H * 0.8f * Math.min(1f, rampF * 1.5f);
                for (int sb = 0; sb < slabs; sb++) {
                    float off = forkSlot ? (sb == 0 ? -SLOT_OFFSET : SLOT_OFFSET) : 0f;
                    float aLN = px(cN + off - halfN, zN);
                    float aRN = px(cN + off + halfN, zN);
                    float aLF = px(cF + off - halfF, zF);
                    float aRF = px(cF + off + halfF, zF);
                    if (cN + off - halfN > camX) {
                        paint.setColor(blend(shadeWall, 0xFF000000, 0.1f));
                        quad(c, aLN, yN, aLF, yF, aLF, py(hF, zF), aLN, py(hN, zN));
                    }
                    if (cN + off + halfN < camX) {
                        paint.setColor(litWall);
                        quad(c, aRN, yN, aRF, yF, aRF, py(hF, zF), aRN, py(hN, zN));
                    }
                    paint.setColor(blend(litWall, 0xFFFFD9A8, 0.3f * sunLeft));
                    quad(c, aLN, py(hN, zN), aLF, py(hF, zF), aRF, py(hF, zF), aRN, py(hN, zN));
                    // A dark base where the rock meets the sand.
                    paint.setColor(0x40140818);
                    quad(c, px(cN + off - halfN - 0.8f, zN), yN, px(cN + off + halfN + 0.8f, zN), yN,
                            px(cF + off + halfF + 0.8f, zF), yF, px(cF + off - halfF - 0.8f, zF), yF);
                }
            }
            // Things standing in this segment, drawn now so nearer rock can still cover them.
            for (int gi = 1; gi * CHECK_METRES <= EXIT_METRES; gi++) {
                double gm = gi * (double) CHECK_METRES;
                if (gm > mN && gm <= mF) {
                    drawGate(c, gi, gm, camM);
                }
            }
            if (forkRoad < 0 && forkStart > mN && forkStart <= mF) {
                drawForkSigns(c, (float) (forkStart - camM));
            }
            if (rivalX >= x && rivalX > mN && rivalX <= mF) {
                drawRival(c, w, h, (float) (rivalX - camM));
            }
        }
        // Beyond the drawn canyon: a marker where the rival is, so it never simply vanishes.
        if (started && !finished && rivalX - camM > farZ) {
            float z = farZ * 0.95f;
            double m = camM + z;
            drawRivalTag(c, px(centreAt(m), z), horizonY - dp(10f), (int) Math.round(rivalX - x), false);
        }
    }

    /** Where a wall's face stands, in metres across the world: the left wall or the right. */
    private float wallX(int side, double m) {
        return side == 0 ? centreAt(m) - leftWall(m) : centreAt(m) + CANYON_HALF;
    }

    /** The skyline of one wall: long swells and saddles, different on each side. Slabs step off it. */
    private static float rimAt(int side, double m) {
        float s = side * 2.1f;
        return WALL_H + 2.4f * (float) Math.sin(m / 37.0 + s) + 1.3f * (float) Math.sin(m / 13.3 + s * 1.7);
    }

    /**
     * One wall across one segment, as rock rather than tiles (round 2 of the motion pass: the
     * reviewer read the first version as plaid). The segment is broken into one to three slabs
     * of very different widths, each with its own tone and its own top - stepped off a swelling
     * skyline, with the odd tower and saddle, and tilted. Strata are wavy lenses that thicken,
     * taper and stop, and jump a little at each joint. Gullies cut some joints and not others,
     * to different heights. A talus apron and fallen rock pile against the foot.
     */
    private void drawWall(Canvas c, int side, long kk, double m0, double mN, double mF, double camM,
                          float zN, int wall, int sunC, float sunLeft, int floor) {
        boolean lit = side == 0;
        int salt = side * 100;
        float dir = side == 0 ? 1f : -1f;
        int n = zN < 140f ? 1 + (int) (hash01(kk, 60 + salt) * 2.999f) : 1;
        float h1 = hash01(kk, 61 + salt);
        float h2 = hash01(kk, 62 + salt);
        float f1 = 1f;
        float f2 = 1f;
        // Slabs 2 - 7 m wide. Never narrower than 2 m, so two joints leaning toward each other
        // (at most 0.9 m each) can never cross and open a slit of sky between slabs.
        if (n == 2) {
            f1 = (2f + 3f * h1) / SEG_LEN;
        } else if (n == 3) {
            f1 = (2f + 1f * h1) / SEG_LEN;
            f2 = f1 + (2f + (SEG_LEN - f1 * SEG_LEN - 4f) * h2) / SEG_LEN;
        }
        for (int j = 0; j < n; j++) {
            float fa = j == 0 ? 0f : j == 1 ? f1 : f2;
            float fb = j == n - 1 ? 1f : j == 0 ? f1 : f2;
            double mA = m0 + fa * SEG_LEN;
            double mB = m0 + fb * SEG_LEN;
            if (mB <= mN) {
                continue;
            }
            // Joints are shared with the neighbouring slab: the segment's own start, its cuts, and
            // the next segment's start. Each leans, so the cracks run on a slant, and each sets the
            // rim's height there, so the skyline is one jagged line of peaks, notches and saddles.
            long idA = j == 0 ? kk * 4L : kk * 4L + j;
            long idB = j == n - 1 ? (kk + 1) * 4L : kk * 4L + j + 1;
            double mtA = mA + jointLean(side, idA);
            double mtB = mB + jointLean(side, idB);
            boolean clipped = mA < mN;
            if (clipped) {
                mA = mN;
            }
            // Only the camera's near plane clips a leaning joint; clipping it to the segment start
            // straightened every joint that leaned toward you and opened a slit of sky beside it.
            if (mtA < camM + NEAR_Z) {
                mtA = camM + NEAR_Z;
            }
            if (mtB < mtA + 0.05) {
                mtB = mtA + 0.05;
            }
            double mtM = (mtA + mtB) * 0.5;
            float zA = (float) (mA - camM);
            float zB = (float) (mB - camM);
            float ztA = (float) (mtA - camM);
            float ztB = (float) (mtB - camM);
            float ztM = (float) (mtM - camM);
            float sA = px(wallX(side, mA), zA);
            float sB = px(wallX(side, mB), zB);
            float stA = px(wallX(side, mtA), ztA);
            float stB = px(wallX(side, mtB), ztB);
            float stM = px(wallX(side, mtM), ztM);
            float gA = py(0f, zA);
            float gB = py(0f, zB);
            int sj = salt + j * 7;
            float tA = rimAt(side, mtA) + jointJag(side, idA);
            float tB = rimAt(side, mtB) + jointJag(side, idB);
            // A peak or a notch in the middle of the slab's top.
            float hm = hash01(kk, 70 + sj);
            float tM = (tA + tB) * 0.5f + (hm - 0.45f) * 1.6f + (hm > 0.94f ? 2f : 0f);
            float tone = hash01(kk, 72 + sj) - 0.5f;
            int face = lit
                    ? (tone > 0 ? blend(wall, 0xFFFFDDB8, tone * 0.34f) : blend(wall, 0xFF2A0E10, -tone * 0.4f))
                    : (tone > 0 ? blend(wall, 0xFF9A6A88, tone * 0.4f) : blend(wall, 0xFF000000, -tone * 0.4f));
            paint.setColor(face);
            path.rewind();
            path.moveTo(sA, gA);
            path.lineTo(sB, gB);
            path.lineTo(stB, py(tB, ztB));
            path.lineTo(stM, py(tM, ztM));
            path.lineTo(stA, py(tA, ztA));
            path.close();
            c.drawPath(path, paint);
            if (zA < 110f) {
                // Strata: lenses whose height wanders and whose thickness swells, tapers and stops.
                float fault = (hash01(kk, 73 + sj) - 0.5f) * 0.4f;
                float lowTop = Math.min(tA, Math.min(tM, tB)) - 0.3f;
                for (int b = 0; b < 3; b++) {
                    float thA = strataThick(b, side, mA);
                    float thB = strataThick(b, side, mB);
                    if (thA < 0.02f && thB < 0.02f) {
                        continue;
                    }
                    float cA = strataMid(b, side, mA) + fault;
                    float cB = strataMid(b, side, mB) + fault;
                    float topA = Math.min(cA + thA * 0.5f, lowTop);
                    float topB = Math.min(cB + thB * 0.5f, lowTop);
                    float botA = Math.min(cA - thA * 0.5f, topA);
                    float botB = Math.min(cB - thB * 0.5f, topB);
                    if (b == 1) {
                        paint.setColor((((int) ((lit ? 0x40 : 0x22) * sunLeft)) << 24) | 0xFFE0B0);
                    } else {
                        paint.setColor(b == 0 ? 0x40200810 : 0x30200810);
                    }
                    quad(c, sA, py(botA, zA), sB, py(botB, zB), sB, py(topB, zB), sA, py(topA, zA));
                }
            }
            if (!clipped && zA < 130f && hash01(kk, 74 + sj) < 0.6f) {
                // A gully down this joint, on its slant, some to the rim and some stopping part way.
                double gw = 0.25 + hash01(kk, 75 + sj) * 1.3;
                double mG = Math.min(mB, mA + gw);
                double mtG = Math.min(mtB, mtA + gw);
                float zG = (float) (mG - camM);
                float ztG = (float) (mtG - camM);
                float reach = 0.45f + 0.55f * hash01(kk, 76 + sj);
                float gt = Math.min(tA, tM) * reach;
                // Interpolate the slanted joint to the gully's height.
                double mgA = mA + (mtA - mA) * reach;
                double mgG = mG + (mtG - mG) * reach;
                float zgA = (float) (mgA - camM);
                float zgG = (float) (mgG - camM);
                paint.setColor(blend(face, lit ? 0xFF2A0E10 : 0xFF0E0612, 0.42f));
                quad(c, sA, gA, px(wallX(side, mG), zG), py(0f, zG),
                        px(wallX(side, mgG), zgG), py(gt * 0.92f, zgG), px(wallX(side, mgA), zgA), py(gt, zgA));
            }
            // The sun catches the top of every slab: a lip that follows the jagged rim.
            paint.setColor(lit ? blend(face, 0xFFFFD9A8, 0.45f * sunLeft) : blend(face, sunC, 0.38f * sunLeft));
            path.rewind();
            path.moveTo(stA, py(tA, ztA));
            path.lineTo(stM, py(tM, ztM));
            path.lineTo(stB, py(tB, ztB));
            path.lineTo(stB, py(tB - 0.5f, ztB));
            path.lineTo(stM, py(tM - 0.5f, ztM));
            path.lineTo(stA, py(tA - 0.5f, ztA));
            path.close();
            c.drawPath(path, paint);
        }
        if (zN > 150f) {
            return;
        }
        // Talus: a scree apron piled against the foot of the wall, higher in some places.
        float zF = (float) (mF - camM);
        float aN = talusAt(side, mN);
        float aF = talusAt(side, mF);
        float xN = wallX(side, mN);
        float xF = wallX(side, mF);
        int scree = blend(blend(wall, floor, 0.55f), 0xFF000000, lit ? 0.12f : 0.22f);
        paint.setColor(scree);
        quad(c, px(xN, zN), py(aN, zN), px(xF, zF), py(aF, zF),
                px(xF + dir * aF * 1.1f, zF), py(0f, zF), px(xN + dir * aN * 1.1f, zN), py(0f, zN));
        if (zN < 60f) {
            // Rocks tumbled down the scree.
            int rock = blend(scree, 0xFF000000, 0.25f);
            int rockLit = blend(scree, 0xFFFFE0B8, 0.3f * sunLeft);
            for (int q = 0; q < 2; q++) {
                double m = m0 + hash01(kk, 140 + salt + q) * SEG_LEN;
                float z = (float) (m - camM);
                if (z < NEAR_Z + 0.4f) {
                    continue;
                }
                float a = talusAt(side, m);
                float out = (0.3f + hash01(kk, 150 + salt + q)) * a;
                float bx = px(wallX(side, m) + dir * out, z);
                float by = py(0f, z);
                float r = focal * (0.18f + hash01(kk, 160 + salt + q) * 0.35f) / z;
                paint.setColor(rock);
                c.drawOval(bx - r * 1.3f, by - r * 1.3f, bx + r * 1.2f, by + r * 0.15f, paint);
                paint.setColor(rockLit);
                c.drawOval(bx - r * 0.7f, by - r * 1.2f, bx + r * 0.5f, by - r * 0.6f, paint);
            }
        }
        if (zN < 120f && hash01(kk, 170 + salt) < 0.09f) {
            // Now and then a block that has fallen off the wall, lying on the rubble.
            double m = m0 + SEG_LEN * 0.5;
            float z = (float) (m - camM);
            if (z > NEAR_Z + 0.6f) {
                float bx = px(wallX(side, m) + dir * 1.6f, z);
                float by = py(0f, z);
                float s = focal * (1.4f + hash01(kk, 171 + salt) * 0.8f) / z;
                float sk = (hash01(kk, 172 + salt) - 0.5f) * 0.3f;
                paint.setColor(0x40140818);
                c.drawOval(bx - s * 0.8f, by - s * 0.12f, bx + s * 0.9f, by + s * 0.14f, paint);
                paint.setColor(blend(wall, 0xFF000000, lit ? 0.2f : 0.1f));
                path.rewind();
                path.moveTo(bx - s * 0.62f, by);
                path.lineTo(bx + s * 0.58f, by);
                path.lineTo(bx + s * (0.5f + sk), by - s * 0.68f);
                path.lineTo(bx - s * (0.44f - sk), by - s * 0.8f);
                path.close();
                c.drawPath(path, paint);
                paint.setColor(blend(wall, 0xFFFFE0B8, 0.25f * sunLeft + 0.05f));
                path.rewind();
                path.moveTo(bx - s * (0.44f - sk), by - s * 0.8f);
                path.lineTo(bx + s * (0.5f + sk), by - s * 0.68f);
                path.lineTo(bx + s * (0.62f + sk), by - s * 0.86f);
                path.lineTo(bx - s * (0.28f - sk), by - s * 0.98f);
                path.close();
                c.drawPath(path, paint);
                paint.setColor(0x38000000);
                c.drawRect(bx - s * 0.1f, by - s * 0.75f, bx - s * 0.06f, by, paint);
            }
        }
    }

    /** How far a joint's top leans along the wall from its foot, metres: cracks run on a slant. */
    private static float jointLean(int side, long id) {
        return (hash01(id, 210 + side) - 0.5f) * 1.8f;
    }

    /** The rim's offset at a joint: mostly jagged, now and then a pinnacle or a deep saddle. */
    private static float jointJag(int side, long id) {
        float h = hash01(id, 220 + side);
        return (h - 0.5f) * 2.2f + (h > 0.93f ? 2.6f : 0f) - (h < 0.06f ? 2.8f : 0f);
    }

    /** Middle of stratum {@code b} at a distance: it wanders up and down along the wall. */
    private static float strataMid(int b, int side, double m) {
        float base = b == 0 ? 1.8f : b == 1 ? 4.1f : 6.4f;
        return base + 0.45f * (float) Math.sin(m / 9.7 + b * 1.9 + side) + 0.2f * (float) Math.sin(m / 3.1 + b);
    }

    /** Thickness of stratum {@code b}: a lens that swells, tapers to nothing and stops for a while. */
    private static float strataThick(int b, int side, double m) {
        float base = b == 0 ? 0.6f : b == 1 ? 0.45f : 0.38f;
        float lens = 1.7f * (float) Math.sin(m / (6.3 + b * 2.1) + b * 2.7 + side * 1.3) - 0.3f;
        return base * Math.max(0f, Math.min(1f, lens));
    }

    /** Height of the scree at the foot of a wall, 0.3 - 1.4 m. */
    private static float talusAt(int side, double m) {
        return 0.3f + 0.7f * (0.5f + 0.5f * (float) Math.sin(m / 5.1 + side * 3))
                + 0.4f * (0.5f + 0.5f * (float) Math.sin(m / 2.3 + side + 1));
    }

    /** Flat stones scattered over the sand: the nearest stream past the bottom of the frame. */
    private void drawStones(Canvas c, long kk, double m0, double camM, int floor) {
        int dark = blend(floor, 0xFF2A140C, 0.45f);
        int lit = blend(floor, 0xFFFFE6C0, 0.3f);
        for (int j = 0; j < 5; j++) {
            double m = m0 + hash01(kk, 10 + j) * SEG_LEN;
            float z = (float) (m - camM);
            if (z < NEAR_Z + 0.4f || z > 55f) {
                continue;
            }
            float lat = (hash01(kk, 20 + j) * 2f - 1f) * 12f;
            float sx = px(centreAt(m) + lat, z);
            float sy = py(0f, z);
            float rw = focal * (0.10f + hash01(kk, 30 + j) * 0.16f) / z;
            float rh = Math.max(dp(1f), rw * (0.22f + CAM_H / z));
            paint.setColor(dark);
            c.drawOval(sx - rw, sy - rh, sx + rw, sy + rh * 0.6f, paint);
            paint.setColor(lit);
            c.drawOval(sx - rw * 0.55f, sy - rh * 1.05f, sx + rw * 0.45f, sy - rh * 0.2f, paint);
        }
    }

    /** A boulder and a clump of scrub per segment, on the rubble along the walls. */
    private void drawRoadside(Canvas c, long kk, double m0, double camM, float depth, float dusk,
                              float sunLeft, int nightFloor) {
        if (hash01(kk, 40) < 0.62f) {
            double m = m0 + hash01(kk, 41) * SEG_LEN;
            float z = (float) (m - camM);
            if (z > NEAR_Z + 0.3f) {
                boolean leftSide = hash01(kk, 42) < 0.5f;
                float cc = centreAt(m);
                float along = leftSide ? cc - leftWall(m) + 1.2f + hash01(kk, 43) * 1.4f
                        : cc + CANYON_HALF - 1.2f - hash01(kk, 43) * 1.4f;
                float bx = px(along, z);
                float by = py(0f, z);
                float br = focal * (0.35f + hash01(kk, 44) * 0.4f) / z;
                paint.setColor(0x40140818);
                c.drawOval(bx - br * 1.3f, by - br * 0.22f, bx + br * 2.1f, by + br * 0.3f, paint);
                paint.setColor(CanyonFlightGame.Daylight.blend(blend(0xFF4A3322, 0xFF9A7050, depth), nightFloor, dusk));
                c.drawOval(bx - br * 1.4f, by - br * 1.5f, bx + br * 1.4f, by + br * 0.2f, paint);
                paint.setColor((((int) (0x48 * sunLeft)) << 24) | 0xFFE0B8);
                c.drawOval(bx + br * 0.05f, by - br * 1.35f, bx + br * 1.0f, by - br * 0.65f, paint);
            }
        }
        if (hash01(kk, 50) < 0.7f) {
            double m = m0 + hash01(kk, 51) * SEG_LEN;
            float z = (float) (m - camM);
            if (z > NEAR_Z + 0.3f) {
                boolean leftSide = hash01(kk, 52) < 0.5f;
                float cc = centreAt(m);
                float along = leftSide ? cc - leftWall(m) + 2.0f + hash01(kk, 53) * 1.0f
                        : cc + CANYON_HALF - 2.0f - hash01(kk, 53) * 1.0f;
                float sx = px(along, z);
                float sy = py(0f, z);
                float r = focal * (0.28f + hash01(kk, 54) * 0.22f) / z;
                int sage = CanyonFlightGame.Daylight.blend(blend(0xFF8A8650, 0xFFB8A878, depth * 0.6f), nightFloor, dusk);
                int sageDark = blend(sage, 0xFF1E1A0C, 0.4f);
                paint.setColor(0x34140818);
                c.drawOval(sx - r * 1.6f, sy - r * 0.25f, sx + r * 1.8f, sy + r * 0.3f, paint);
                paint.setColor(sageDark);
                c.drawCircle(sx - r * 0.75f, sy - r * 0.55f, r * 0.7f, paint);
                c.drawCircle(sx + r * 0.8f, sy - r * 0.5f, r * 0.65f, paint);
                paint.setColor(sage);
                c.drawCircle(sx, sy - r * 0.9f, r * 0.85f, paint);
                paint.setColor(blend(sage, 0xFFFFF0C8, 0.35f * sunLeft));
                c.drawCircle(sx + r * 0.25f, sy - r * 1.25f, r * 0.38f, paint);
            }
        }
    }

    /** A timing arch across the canyon, or the chequered exit, standing on the sand. */
    private void drawGate(Canvas c, int index, double gm, double camM) {
        float z = (float) (gm - camM);
        if (z < NEAR_Z + 0.1f) {
            return;
        }
        boolean exit = gm >= EXIT_METRES - 0.5f;
        float cc = centreAt(gm);
        float lx = px(cc - leftWall(gm) + 0.9f, z);
        float rx = px(cc + CANYON_HALF - 0.9f, z);
        float y0 = py(0f, z);
        float top = py(6.2f, z);
        float lintel = py(6.9f, z);
        float post = Math.max(dp(2f), focal * 0.3f / z);
        int col = exit ? 0xFFF2F2EE : 0xFFF5C518;
        paint.setStyle(Paint.Style.FILL);
        // A light curtain to drive through, with a scan line sweeping down it.
        paint.setColor((col & 0x00FFFFFF) | 0x24000000);
        c.drawRect(lx, top, rx, y0, paint);
        float scan = (float) ((sessionSeconds * 0.8) % 1.0);
        paint.setColor((col & 0x00FFFFFF) | 0x50000000);
        float sy = top + (y0 - top) * scan;
        c.drawRect(lx, sy - post * 0.4f, rx, sy + post * 0.4f, paint);
        // The timing line on the sand.
        paint.setColor((col & 0x00FFFFFF) | 0xD0000000);
        float zb = z + 0.5f;
        quad(c, lx, y0, rx, y0, px(centreAt(gm + 0.5) + CANYON_HALF - 0.9f, zb), py(0f, zb),
                px(centreAt(gm + 0.5) - leftWall(gm + 0.5) + 0.9f, zb), py(0f, zb));
        // Posts and lintel.
        paint.setColor(col);
        c.drawRect(lx - post, lintel, lx + post, y0, paint);
        c.drawRect(rx - post, lintel, rx + post, y0, paint);
        c.drawRect(lx - post, lintel, rx + post, top, paint);
        paint.setColor(0x40000000);
        c.drawRect(lx - post, top - (top - lintel) * 0.3f, rx + post, top, paint);
        // Chasing lights along the lintel.
        int lights = 9;
        int lit = (int) (sessionSeconds * 8) % 3;
        float lr = Math.max(dp(1.5f), (top - lintel) * 0.22f);
        for (int q = 0; q < lights; q++) {
            float qx = lx + (rx - lx) * (q + 0.5f) / lights;
            paint.setColor(q % 3 == lit ? 0xFFFFFFFF : 0xFF8A6A10);
            c.drawCircle(qx, (top + lintel) / 2f, lr, paint);
        }
        if (exit) {
            float cell = (rx - lx) / 10f;
            float bTop = py(7.9f, z);
            for (int q = 0; q < 10; q++) {
                paint.setColor((q % 2 == 0) ? 0xFFF2F2EE : 0xFF1B1526);
                float qx = lx + q * cell;
                c.drawRect(qx, bTop, qx + cell, lintel, paint);
            }
            float size = focal * 0.9f / z / dp(1f);
            if (size > 7f) {
                bold(c, "CANYON EXIT", (lx + rx) / 2f, bTop - post, Math.min(22f, size), 0xFFF2F2EE,
                        Paint.Align.CENTER);
            }
        } else {
            float size = focal * 0.75f / z / dp(1f);
            if (size > 7f && index < CP_LABELS.length) {
                bold(c, CP_LABELS[index], (lx + rx) / 2f, lintel - post, Math.min(20f, size), col, Paint.Align.CENTER);
            }
        }
    }

    /** Signs at the mouth of the next fork, drawn in perspective as it approaches. */
    private void drawForkSigns(Canvas c, float z) {
        if (z < 3f) {
            return;
        }
        float y = py(3.4f, z);
        float cc = centreAt(forkStart);
        float size = Math.max(7f, Math.min(20f, focal * 0.55f / z / dp(1f)));
        float bwid = dp(size * 7f);
        float bht = dp(size * 1.9f);
        int roads = forkSlot ? 3 : 2;
        for (int r = 0; r < roads; r++) {
            float sx = px(cc + roadCentre(r), z);
            int col = r == LEFT_ROAD ? 0xFFF5C518 : r == SLOT_ROAD ? 0xFFFF8A3D : ACCENT;
            String text = r == LEFT_ROAD ? "< SHORTCUT +12m"
                    : r == SLOT_ROAD ? "SLOT +26m" : "WIDE ROAD >";
            float bwr = r == SLOT_ROAD ? bwid * 0.62f : bwid;
            // A post down to the sand, so the sign stands somewhere.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF3A2A22);
            float pw = Math.max(dp(1.5f), focal * 0.08f / z);
            c.drawRect(sx - pw, y, sx + pw, py(0f, z), paint);
            paint.setColor(0xEE1A1016);
            c.drawRoundRect(sx - bwr / 2f, y - bht / 2f, sx + bwr / 2f, y + bht / 2f, dp(4f), dp(4f), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, dp(size * 0.12f)));
            paint.setColor(col);
            c.drawRoundRect(sx - bwr / 2f, y - bht / 2f, sx + bwr / 2f, y + bht / 2f, dp(4f), dp(4f), paint);
            paint.setStyle(Paint.Style.FILL);
            bold(c, text, sx, y + dp(size * 0.35f), r == SLOT_ROAD ? size * 0.85f : size, col, Paint.Align.CENTER);
        }
    }

    /**
     * The rival, in the same perspective as everything else, drawn half again its true size so it
     * reads from the seat, with its own bank, engines and a tag saying how far ahead it is.
     */
    private void drawRival(Canvas c, float w, float h, float z) {
        float lat = (float) Math.sin(rivalX / 33.0) * 4.5f;
        float wx = centreAt(rivalX) + lat;
        float ahead = Math.max(0f, Math.min(1f, (z - camD) / 10f));
        float enlarge = 1f + 0.5f * ahead;
        float draw = Math.min(CRAFT_DRAW, Math.max(0.42f, CRAFT_DRAW * camD / z * enlarge));
        float rx = px(wx, z);
        float gy = py(0f, z);
        float bob = (float) Math.sin(sessionSeconds * 5.3 + 1.0) * dp(3f) * draw / CRAFT_DRAW;
        float ry = gy - dp(44f) * draw / CRAFT_DRAW + bob;
        float u = dp(1f) * draw;
        boolean surge = sessionSeconds < rivalSurgeUntil;
        // Its line through the bend sets its bank.
        float lat2 = (float) Math.sin((rivalX + 4.0) / 33.0) * 4.5f;
        float slope = (centreAt(rivalX + 4.0) + lat2 - wx) / 4f;
        float rbank = Math.max(-22f, Math.min(22f, slope * 45f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x48100608);
        c.drawOval(rx - 40f * u, gy - 5f * u, rx + 40f * u, gy + 5f * u, paint);
        if (z - camD < 30f) {
            // Near enough to race: a pink halo that pulses so you cannot miss it.
            int pulse = ((int) (sessionSeconds * 4) & 1) == 0 ? 0x55E8557F : 0x33E8557F;
            Fx.glow(c, rx, ry, Math.round(u * 70f / 8f) * 8f, pulse);
        }
        c.save();
        c.translate(rx, ry);
        c.rotate(rbank);
        c.scale(1f, 0.74f, 0f, 14f * u);
        float flame = u * (12f + 6f * (float) Math.sin(sessionSeconds * 2.6 * Math.PI)) + (surge ? u * 22f : 0f);
        drawCraft(c, 0f, 0f, draw, 0xFFE8557F, flame, false);
        c.restore();
        if (rivalWasAhead || z > camD) {
            drawRivalTag(c, rx, ry - 34f * u * 0.74f - dp(14f), (int) Math.round(rivalX - x), z - camD < 30f);
        }
    }

    /** "RIVAL 23 m" on an opaque pill with a pointer, at a size readable from the seat. */
    private void drawRivalTag(Canvas c, float tx, float ty, int metres, boolean near) {
        if (metres != rivalTagKey || rivalTagText == null) {
            rivalTagKey = metres;
            rivalTagText = metres >= 0 ? "RIVAL  " + metres + " m" : "RIVAL";
        }
        float size = near ? 13f : 11f;
        textPaint.setTextSize(dp(textDp(size)));
        float tw = textPaint.measureText(rivalTagText);
        float th = dp(textDp(size));
        ty = Math.max(horizonY - dp(70f), ty);
        float l = tx - tw / 2f - dp(10f);
        float r = tx + tw / 2f + dp(10f);
        float t = ty - th - dp(8f);
        float b = ty + dp(2f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xF21A1016);
        c.drawRoundRect(l, t, r, b, dp(6f), dp(6f), paint);
        path.rewind();
        path.moveTo(tx - dp(7f), b - dp(1f));
        path.lineTo(tx + dp(7f), b - dp(1f));
        path.lineTo(tx, b + dp(8f));
        path.close();
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(near ? 2.5f : 1.5f));
        paint.setColor(0xFFE8557F);
        c.drawRoundRect(l, t, r, b, dp(6f), dp(6f), paint);
        paint.setStyle(Paint.Style.FILL);
        bold(c, rivalTagText, tx, ty - dp(4f), size, 0xFFFF9ABF, Paint.Align.CENTER);
    }

    /** Heat shimmer over the sand at the far end of the canyon. */
    private void drawShimmer(Canvas c, float w, float dusk) {
        if (dusk > 0.7f) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setColor(((int) (0x24 * (1f - dusk)) << 24) | 0xFFF2DC);
        // 3.29.0: the same three wavering lines as one batch of short segments - each a quad the
        // GPU draws itself, where a stroked 25-point path was rasterised on the CPU every frame.
        int n = 0;
        for (int i = 0; i < 3; i++) {
            float yb = horizonY + dp(5f + i * 8f);
            float lx = 0f;
            float ly = 0f;
            for (int j = 0; j <= 24; j++) {
                float sx = vpX - w * 0.32f + j * w * 0.64f / 24f;
                float sy = yb + (float) Math.sin(j * 0.9 + sessionSeconds * (4 + i) + i * 2) * dp(1.8f);
                if (j > 0) {
                    shimmerPts[n++] = lx;
                    shimmerPts[n++] = ly;
                    shimmerPts[n++] = sx;
                    shimmerPts[n++] = sy;
                }
                lx = sx;
                ly = sy;
            }
        }
        c.drawLines(shimmerPts, 0, n, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Wind streaks rushing out of the vanishing point at the boat's real speed. */
    private void drawStreaks(Canvas c, float speed) {
        float v = speed + boostGlow * boostSpeed();
        float typical = (float) Math.max(1.0, profile.typicalSpeed());
        float strength = Math.max(0f, Math.min(1f, (v / typical - 0.45f) / 0.75f));
        strength = Math.min(1f, strength * (0.75f + 0.45f * drive) + boostGlow * 0.5f);
        if (strength <= 0.02f) {
            return;
        }
        float blur = 0.10f + 0.08f * drive + 0.14f * boostGlow;
        int rgb = boostGlow > 0.3f ? 0xFFC890 : 0xFFF1DC;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < STREAKS; i++) {
            float z = streakZ[i];
            if (z < 1.0f) {
                continue;
            }
            float z2 = z + v * blur + 0.15f;
            float fade = Math.max(0f, Math.min(1f, (34f - z) / 14f));
            int a = (int) (strength * fade * 150f);
            if (a < 6) {
                continue;
            }
            float fr = focal * streakR[i];
            paint.setColor((a << 24) | rgb);
            paint.setStrokeWidth(Math.max(dp(1f), focal * 0.016f / z));
            c.drawLine(vpX + fr * streakCos[i] / z, horizonY + fr * streakSin[i] / z,
                    vpX + fr * streakCos[i] / z2, horizonY + fr * streakSin[i] / z2, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * Your craft, low in the frame and big: it digs its tail in and lifts its nose on every drive,
     * its engines flare, it surges up the screen and the camera pushes in after it; on the
     * recovery it glides, settles and bobs on its cushion. It banks into bends and drifts.
     */
    private void drawHero(Canvas c, float w, float h, float speed, boolean scraping, boolean live) {
        float u = dp(1f) * CRAFT_DRAW;
        float craftX = centreAt(x) + lateral;
        float sx = Math.max(w * 0.14f, Math.min(w * 0.86f, px(craftX, camD)));
        float gy = py(0f, camD);
        float glide = 1f - drive;
        float bob = (float) Math.sin(sessionSeconds * 2.0 * Math.PI * 0.9) * dp(4f) * glide;
        float hover = dp(46f) - dp(14f) * pitch + bob;
        float sy = gy - hover - lunge * dp(24f);
        shipSX = sx;
        shipSY = sy;
        shipGY = gy;
        paint.setStyle(Paint.Style.FILL);
        // Contact shadow: darker and tighter as the craft digs in, softer as it lifts.
        float low = Math.max(0f, Math.min(1f, pitch));
        float sw = 46f * u * (0.95f - 0.08f * low);
        paint.setColor(((int) (0x34 + 0x22 * low) << 24) | 0x100608);
        c.drawOval(sx - sw, gy - dp(10f), sx + sw, gy + dp(10f), paint);
        paint.setColor(((int) (0x30 + 0x20 * low) << 24) | 0x100608);
        c.drawOval(sx - sw * 0.6f, gy - dp(5f), sx + sw * 0.6f, gy + dp(5f), paint);
        // The catch's blast ring across the sand.
        if (dustRingAge < 0.5f) {
            float t = dustRingAge / 0.5f;
            float rr = 46f * u * (0.6f + 1.4f * t);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(7f) * (1f - t) + dp(1f));
            paint.setColor(((int) ((1f - t) * 0x99) << 24) | 0xF0D2A8);
            c.drawOval(sx - rr, gy - rr * 0.16f, sx + rr, gy + rr * 0.16f, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        drawTrails(c, sx, sy, u, speed);

        int base = scraping ? BAD : boostGlow > 0.2f ? 0xFFFFD36A : ACCENT;
        float thrust = dp(16f) + speed * dp(9f) + drive * effort * dp(80f) + boostGlow * dp(90f);
        c.save();
        c.translate(sx, sy);
        c.rotate(bank);
        // Seen from low behind, the delta is foreshortened; the nose-up of the drive stretches it.
        c.scale(1f + 0.04f * pitch, 0.74f * (1f + 0.26f * pitch), 0f, 14f * u);
        Fx.glow(c, 0f, 0f, dp(120f), boostGlow > 0.2f ? 0x66FF8A3D : 0x3035D0BA);
        boolean flare = drive > 0.45f || boostGlow > 0.3f;
        int ng = flare ? 0xAAFFB04A : 0x66FFB04A;
        float nr = flare ? dp(64f) : dp(40f);
        Fx.glow(c, -14f * u, 13f * u, nr, ng);
        Fx.glow(c, 14f * u, 13f * u, nr, ng);
        drawCraft(c, 0f, 0f, CRAFT_DRAW, base, thrust, true);
        c.restore();
    }

    /**
     * Vapour off the wingtips: a short tapering wisp streaming straight back toward the camera,
     * its length the distance the air moves past in a tenth of a second, its alpha falling to
     * nothing. (Round 2: the first version laid a long history of points and read as wires.)
     */
    private void drawTrails(Canvas c, float sx, float sy, float u, float speed) {
        float v = speed + boostGlow * boostSpeed();
        if (v < 1.5f) {
            return;
        }
        float rad = (float) Math.toRadians(bank);
        float cs = (float) Math.cos(rad);
        float sn = (float) Math.sin(rad);
        float tx = 41f * u;
        float ty = 13.5f * u * 0.74f;
        // Back toward the camera is straight away from the vanishing point, scaled by how far
        // the air travels in the blur time against the craft's distance from the lens.
        float blur = 0.08f + 0.05f * drive + 0.08f * boostGlow;
        float grow = camD / Math.max(0.8f, camD - v * blur) - 1f;
        int rgb = boostGlow > 0.3f ? 0xFFC070 : 0xE8FFF8;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int sd = -1; sd <= 1; sd += 2) {
            float wx = sx + sd * tx * cs - ty * sn;
            float wy = sy + sd * tx * sn + ty * cs;
            float dx = (wx - vpX) * grow;
            float dy = (wy - horizonY) * grow;
            for (int i = 0; i < 3; i++) {
                float a0 = i / 3f;
                float a1 = (i + 1) / 3f;
                paint.setColor(((int) (0x88 * (1f - a0) * (1f - a0)) << 24) | rgb);
                paint.setStrokeWidth(dp(4f) * (1f - a0 * 0.6f));
                c.drawLine(wx + dx * a0, wy + dy * a0, wx + dx * a1, wy + dy * a1, paint);
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** The shockwave that rings out from the craft on a gate, a fork bonus, a boost or the finish. */
    private void drawGateRing(Canvas c) {
        if (gateRingAge >= 0.6f) {
            return;
        }
        float t = gateRingAge / 0.6f;
        float rr = dp(130f) * (1f + 3f * t);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(12f) * (1f - t) + dp(1f));
        paint.setColor(((int) ((1f - t) * 0xD0) << 24) | (gateRingColor & 0x00FFFFFF));
        c.drawOval(shipSX - rr, shipSY - rr * 0.42f, shipSX + rr, shipSY + rr * 0.42f, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** The boost meter: charges from clean timing gates, tap to spend them. */
    private void drawBoostMeter(Canvas c, float w, float h) {
        float bw = dp(168f);
        float bh = dp(16f);
        float bx = dp(16f);
        float by = h - dp(104f);
        boostHitX = bx;
        boostHitY = by;
        boostHitW = bw;
        boostHitH = bh;
        panel(c, 1, bx - dp(8f), by - dp(16f), bx + bw + dp(8f), by + bh + dp(8f));
        float cell = (bw - dp(4f) * (boostCapacity - 1)) / boostCapacity;
        for (int i = 0; i < boostCapacity; i++) {
            float cx = bx + i * (cell + dp(4f));
            boolean lit = i < boostCharges;
            if (lit) {
                Fx.glow(c, cx + cell / 2f, by + bh / 2f, dp(24f), 0x55FF8A3D);
            }
            paint.setColor(lit ? 0xFFFF8A3D : 0xFF151D29);
            c.drawRoundRect(cx, by, cx + cell, by + bh, dp(4f), dp(4f), paint);
            // Gloss on a lit cell, a recessed edge on an empty one.
            paint.setColor(lit ? 0x55FFFFFF : 0x22000000);
            c.drawRoundRect(cx + dp(1.5f), by + dp(1.5f), cx + cell - dp(1.5f), by + bh * 0.48f, dp(3f), dp(3f), paint);
            if (!lit) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1f));
                paint.setColor(0xFF243042);
                c.drawRoundRect(cx, by, cx + cell, by + bh, dp(4f), dp(4f), paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        if (boosting()) {
            float left = (float) ((boostUntil - sessionSeconds) / (BOOST_PER_CHARGE * boostCapacity));
            float fill = bw * Math.max(0f, Math.min(1f, left));
            paint.setColor(0xFFFFD36A);
            c.drawRoundRect(bx, by, bx + fill, by + bh, dp(4f), dp(4f), paint);
            paint.setColor(0x66FFFFFF);
            c.drawRoundRect(bx + dp(1.5f), by + dp(1.5f), bx + Math.max(dp(3f), fill - dp(1.5f)), by + bh * 0.48f,
                    dp(3f), dp(3f), paint);
        }
        String hint = boosting() ? "BOOSTING" : boostCharges > 0 ? "TAP TO BOOST"
                : cleanSinceCheck ? "CLEAN - THE NEXT GATE CHARGES THE BOOST" : "ROCK TOUCHED - NO CHARGE THIS GATE";
        label(c, hint, bx, by - dp(4f), 8.5f,
                boosting() ? 0xFFFFD36A : boostCharges > 0 ? 0xFFFF8A3D : cleanSinceCheck ? ACCENT : FAINT,
                Paint.Align.LEFT);
    }

    /**
     * A HUD panel in the app's family: rounded, a vertical gradient, a hairline border and a 1px
     * lighter top edge. Each of the three panels keeps its own gradient, cached by its rows.
     */
    private void panel(Canvas c, int slot, float l, float t, float r, float b) {
        if (panelShader[slot] == null || panelTop[slot] != t || panelBottom[slot] != b) {
            panelTop[slot] = t;
            panelBottom[slot] = b;
            panelShader[slot] = new LinearGradient(0, t, 0, b, 0xE8182232, 0xE80A0F17, Shader.TileMode.CLAMP);
        }
        float rad = dp(8f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(panelShader[slot]);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0xFF1C2736);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x30FFFFFF);
        c.drawRect(l + rad, t + dp(1f), r - rad, t + dp(2f), paint);
    }

    /**
     * Where you are across the canyon, as a bar: walls, the rock when a fork is near, your
     * craft, and for pace steering the speed that would put you on the line.
     */
    private void drawPositionBar(Canvas c, float w, float h, float offLine, float leftLimit, float rightLimit,
                                 boolean sensor) {
        float bw = dp(300f);
        float bx = w / 2f - bw / 2f;
        float by = h - dp(58f);
        float span = CANYON_HALF * 2f;
        panel(c, 2, bx - dp(6f), by - dp(9f), bx + bw + dp(6f), by + dp(9f));
        // Safe band between the scrape limits.
        float sl = bx + (leftLimit + CANYON_HALF) / span * bw;
        float sr = bx + (rightLimit + CANYON_HALF) / span * bw;
        paint.setColor(0x4435D0BA);
        c.drawRect(sl, by - dp(4f), sr, by + dp(4f), paint);
        paint.setColor(0xFFD89A3A);
        c.drawRect(bx, by - dp(6f), sl, by + dp(6f), paint);
        c.drawRect(sr, by - dp(6f), bx + bw, by + dp(6f), paint);
        // The rock, from 120 m before a fork to its end.
        if (forkRoad >= 0 || forkStart - x < 120) {
            int slabs = forkSlot ? 2 : 1;
            float half = (forkSlot ? SLOT_HALF : SPIRE) + ROCK_MARGIN;
            paint.setColor(forkRoad < 0 ? 0xAAF5C518 : 0xFFD89A3A);
            for (int i = 0; i < slabs; i++) {
                float off = forkSlot ? (i == 0 ? -SLOT_OFFSET : SLOT_OFFSET) : 0f;
                c.drawRect(bx + (off - half + CANYON_HALF) / span * bw, by - dp(6f),
                        bx + (off + half + CANYON_HALF) / span * bw, by + dp(6f), paint);
            }
        }
        paint.setColor(0x88FFE28A);
        c.drawRect(w / 2f - dp(1f), by - dp(8f), w / 2f + dp(1f), by + dp(8f), paint);
        float px = bx + Math.max(0f, Math.min(1f, (offLine + CANYON_HALF) / span)) * bw;
        Fx.glow(c, px, by, dp(16f), 0x6635D0BA);
        paint.setColor(TEXT);
        c.drawCircle(px, by, dp(6f), paint);
        paint.setColor(ACCENT);
        c.drawCircle(px, by, dp(3.5f), paint);
        paint.setColor(0xAAFFFFFF);
        c.drawCircle(px - dp(1.2f), by - dp(1.2f), dp(1.2f), paint);
        int pk = sensor ? -1 : Math.round(paceCentre() * 100f);
        if (pk != paceHintKey || paceHint == null) {
            paceHintKey = pk;
            paceHint = sensor ? "HANDLE STEERING"
                    : String.format(java.util.Locale.US, "PACE STEERING  ·  %.2f m/s holds the line", paceCentre());
        }
        String hint = paceHint;
        label(c, hint, w / 2f, by - dp(13f), 8f, FAINT, Paint.Align.CENTER);
    }

    /**
     * A hover craft seen from behind, nose up the canyon: a delta whose right half catches the
     * sun and left half is in shade, a raised spine, a glazed canopy with a glint, two engine pods
     * with hot nozzles and tapered flames, a lit leading edge, and (on yours) blinking wingtip
     * lights. Drawn about its centre at {@code scale} x the 3.24 chevron's size; {@code base} is the
     * state colour (accent, scraping red, boost gold), {@code thrust} the flame length in pixels.
     */
    private void drawCraft(Canvas c, float cx, float cy, float scale, int base, float thrust, boolean hero) {
        float u = dp(1f) * scale;
        int lit = blend(base, 0xFFFFFFFF, 0.3f);
        int shade = blend(base, 0xFF000000, 0.4f);
        int mid = blend(base, 0xFF000000, 0.14f);
        paint.setStyle(Paint.Style.FILL);
        // Flames first, so the pods sit over their roots.
        for (int sd = -1; sd <= 1; sd += 2) {
            float ex = cx + sd * 14 * u;
            float ey = cy + 12 * u;
            path.reset();
            path.moveTo(ex - 6 * u, ey);
            path.lineTo(ex + 6 * u, ey);
            path.lineTo(ex, ey + thrust);
            path.close();
            paint.setColor(0xCCFF7A3D);
            c.drawPath(path, paint);
            path.reset();
            path.moveTo(ex - 3 * u, ey);
            path.lineTo(ex + 3 * u, ey);
            path.lineTo(ex, ey + thrust * 0.62f);
            path.close();
            paint.setColor(0xFFFFE6A0);
            c.drawPath(path, paint);
        }
        // Wings.
        path.reset();
        path.moveTo(cx, cy - 30 * u);
        path.lineTo(cx - 42 * u, cy + 14 * u);
        path.lineTo(cx - 13 * u, cy + 9 * u);
        path.lineTo(cx, cy + 16 * u);
        path.close();
        paint.setColor(shade);
        c.drawPath(path, paint);
        path.reset();
        path.moveTo(cx, cy - 30 * u);
        path.lineTo(cx + 42 * u, cy + 14 * u);
        path.lineTo(cx + 13 * u, cy + 9 * u);
        path.lineTo(cx, cy + 16 * u);
        path.close();
        paint.setColor(lit);
        c.drawPath(path, paint);
        // Spine.
        path.reset();
        path.moveTo(cx, cy - 33 * u);
        path.lineTo(cx + 7 * u, cy + 2 * u);
        path.lineTo(cx + 5 * u, cy + 14 * u);
        path.lineTo(cx - 5 * u, cy + 14 * u);
        path.lineTo(cx - 7 * u, cy + 2 * u);
        path.close();
        paint.setColor(mid);
        c.drawPath(path, paint);
        // Engine pods, lit on their sun side, with hot nozzles.
        paint.setColor(0xFF232B38);
        c.drawRoundRect(cx - 19 * u, cy + 3 * u, cx - 9 * u, cy + 14 * u, 3 * u, 3 * u, paint);
        c.drawRoundRect(cx + 9 * u, cy + 3 * u, cx + 19 * u, cy + 14 * u, 3 * u, 3 * u, paint);
        paint.setColor(0x55FFFFFF);
        c.drawRect(cx - 12.5f * u, cy + 4.5f * u, cx - 10.5f * u, cy + 12 * u, paint);
        c.drawRect(cx + 15.5f * u, cy + 4.5f * u, cx + 17.5f * u, cy + 12 * u, paint);
        paint.setColor(0xFFFFD36A);
        c.drawCircle(cx - 14 * u, cy + 12.5f * u, 3 * u, paint);
        c.drawCircle(cx + 14 * u, cy + 12.5f * u, 3 * u, paint);
        // Canopy with a glint.
        paint.setColor(0xFF14202E);
        c.drawOval(cx - 5 * u, cy - 18 * u, cx + 5 * u, cy - 1 * u, paint);
        paint.setColor(0x99FFFFFF);
        c.drawOval(cx + 0.5f * u, cy - 15.5f * u, cx + 3 * u, cy - 9 * u, paint);
        // Leading edges: a bright rim on the sun side, a faint one in the shade.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(1f, 1.8f * u));
        paint.setColor(0xB0FFFFFF);
        c.drawLine(cx, cy - 30 * u, cx + 42 * u, cy + 14 * u, paint);
        paint.setColor(0x40FFFFFF);
        c.drawLine(cx, cy - 30 * u, cx - 42 * u, cy + 14 * u, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        if (hero) {
            boolean on = ((int) (sessionSeconds * 2.5)) % 2 == 0;
            paint.setColor(on ? 0xFFF0655D : 0x66F0655D);
            c.drawCircle(cx - 41 * u, cy + 13.5f * u, 2.4f * u, paint);
            paint.setColor(on ? 0xFF7DF0C8 : 0x667DF0C8);
            c.drawCircle(cx + 41 * u, cy + 13.5f * u, 2.4f * u, paint);
        }
    }

    /** The sun sinks toward the rim with the run; stars come out after it sets. */
    private void drawSun(Canvas c, float w, float horizon, float t) {
        float stars = CanyonFlightGame.Daylight.stars(t);
        if (stars > 0f) {
            for (int i = 0; i < 26; i++) {
                float sx = ((i * 7919) % 1000) / 1000f * w;
                float sy = ((i * 104729) % 1000) / 1000f * horizon * 0.85f;
                float tw = 0.6f + 0.4f * (float) Math.sin(sessionSeconds * 2 + i);
                paint.setColor(((int) (stars * tw * 220) << 24) | 0xFFFFFF);
                c.drawCircle(sx, sy, dp(1.1f + (i % 3) * 0.5f), paint);
            }
        }
        float drop = CanyonFlightGame.Daylight.sunDrop(t);
        float r = dp(26f + 8f * Math.min(1f, t));
        float sunX = w * 0.62f;
        float sunY = horizon * (0.22f + 0.72f * Math.min(1f, drop)) + Math.max(0f, drop - 1f) * r * 4f;
        int sun = CanyonFlightGame.Daylight.sun(t);
        Fx.glow(c, sunX, Math.min(sunY, horizon), w * 0.3f, (sun & 0x00FFFFFF) | 0x66000000);
        Fx.glow(c, sunX, Math.min(sunY, horizon), dp(90f), (sun & 0x00FFFFFF) | 0x88000000);
        c.save();
        c.clipRect(-w, -horizon * 2f, w * 2f, horizon);
        paint.setColor(sun);
        c.drawCircle(sunX, sunY, r, paint);
        paint.setColor(blend(sun, 0xFFFFFFFF, 0.55f));
        c.drawCircle(sunX, sunY, r * 0.72f, paint);
        c.restore();
    }

    /**
     * The skyline ahead: drifting clouds, a low hazy range, flat-topped mesas and a pair of
     * vultures. The sun sits beyond the mesas, so they are backlit - hazed faces, a violet flank
     * turned away from it, a bright rim on the flank and top that face it.
     *
     * <p>3.25.0 also stops the mesas jumping: they used to wrap every 1.2 screen widths of travel
     * and reshuffle their sizes as they did. They are keyed to their own spacing now.
     */
    private void drawHorizonLife(Canvas c, float w, float horizon, float dusk, float t) {
        int hz = CanyonFlightGame.Daylight.horizon(t);
        int sunC = CanyonFlightGame.Daylight.sun(t);
        int top = CanyonFlightGame.Daylight.top(t);
        float stars = CanyonFlightGame.Daylight.stars(t);
        float sunX = w * 0.62f;
        int night = 0xFF241626;
        // Sand all the way to the horizon, in the farthest floor's hazy colour. Without it the
        // app's dark background showed through as a slot between the last segment and the sky.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(CanyonFlightGame.Daylight.blend(blend(0xFFC08A5A, hz, 0.45f), 0xFF1C1220, dusk));
        c.drawRect(-w, horizon, w * 2f, horizon + w, paint);
        // Clouds: opaque so overlapping lobes do not stack into seams.
        int cloud = blend(0xFFFFFFFF, 0xFFFF9A7A, Math.min(1f, t));
        int lit = blend(blend(cloud, top, 0.1f), top, stars * 0.6f);
        int under = blend(blend(cloud, top, 0.42f), top, stars * 0.6f);
        int crown = blend(lit, blend(sunC, 0xFFFFFFFF, 0.6f), 0.6f);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) {
            float span = w * 1.5f;
            float cx = (float) ((i * w * 0.53 + sessionSeconds * dp(5f) * (1 + i * 0.4)) % span) - w * 0.25f;
            float cy = horizon * (0.24f + i * 0.17f);
            float sc = (0.75f + (i % 2) * 0.3f) * dp(1f);
            paint.setColor(under);
            c.drawOval(cx - 72 * sc, cy - 6 * sc, cx + 72 * sc, cy + 14 * sc, paint);
            paint.setColor(lit);
            c.drawOval(cx - 62 * sc, cy - 12 * sc, cx + 62 * sc, cy + 5 * sc, paint);
            c.drawCircle(cx - 34 * sc, cy - 10 * sc, 16 * sc, paint);
            c.drawCircle(cx + 2 * sc, cy - 16 * sc, 22 * sc, paint);
            c.drawCircle(cx + 36 * sc, cy - 8 * sc, 14 * sc, paint);
            paint.setColor(crown);
            c.drawCircle(cx + 9 * sc, cy - 26 * sc, 9 * sc, paint);
        }
        // A low range, mostly haze, barely moving: the baked strip, copies edge to edge.
        if (rangeStrip == null || rangeStripDp != dp(1f)) {
            bakeRangeStrip();
        }
        double rScroll = x * 0.15;
        long q0 = (long) Math.floor((rScroll - w) / rangePeriod);
        long q1 = (long) Math.floor((rScroll + 2.0 * w) / rangePeriod);
        bmp.setColor(CanyonFlightGame.Daylight.blend(blend(0xFF9A6058, hz, 0.62f), night, dusk));
        stripSrc.set(RANGE_PAD, 0, RANGE_PAD + rangePeriodPx, rangeStrip.getHeight());
        for (long q = q0; q <= q1; q++) {
            // Both edges from the same expression, so neighbouring copies share them exactly.
            float x0 = (float) (q * (double) rangePeriod - rScroll);
            float x1 = (float) ((q + 1) * (double) rangePeriod - rScroll);
            stripDst.set(x0, horizon + rangeTopRel, x1, horizon + rangeTopRel + rangeStrip.getHeight());
            c.drawBitmap(rangeStrip, stripSrc, stripDst, bmp);
        }
        // Mesas.
        float spacing = w * 0.3f;
        double scroll = x * 0.12;
        float off = (float) (scroll % spacing);
        int base = (int) Math.floor(scroll / spacing);
        int face = CanyonFlightGame.Daylight.blend(blend(0xFF8A4636, hz, 0.4f), night, dusk);
        int shadow = CanyonFlightGame.Daylight.blend(blend(0xFF4E2A48, hz, 0.3f), night, dusk);
        int rim = CanyonFlightGame.Daylight.blend(blend(0xFFFFC890, sunC, 0.4f), night, dusk);
        for (int k = -2; k < 6; k++) {
            int seed = base + k;
            float mx = k * spacing - off;
            float mh = dp(28f) + (((seed * 7 + 21) % 3 + 3) % 3) * dp(14f);
            float mw = dp(70f) + (((seed * 5 + 15) % 3 + 3) % 3) * dp(30f);
            float foot = horizon + dp(2f);
            float topY = horizon - mh;
            path.reset();
            path.moveTo(mx - mw, foot);
            path.lineTo(mx - mw * 0.7f, topY);
            path.lineTo(mx + mw * 0.7f, topY);
            path.lineTo(mx + mw, foot);
            path.close();
            paint.setColor(face);
            c.drawPath(path, paint);
            // Which flank faces the sun depends on which side of it the mesa stands.
            float sd = mx < sunX ? 1f : -1f;
            path.reset();
            path.moveTo(mx - sd * mw, foot);
            path.lineTo(mx - sd * mw * 0.7f, topY);
            path.lineTo(mx - sd * mw * 0.45f, topY);
            path.lineTo(mx - sd * mw * 0.62f, foot);
            path.close();
            paint.setColor(shadow);
            c.drawPath(path, paint);
            path.reset();
            path.moveTo(mx + sd * (mw * 0.7f - dp(4f)), topY);
            path.lineTo(mx + sd * mw * 0.7f, topY);
            path.lineTo(mx + sd * mw, foot);
            path.lineTo(mx + sd * (mw - dp(7f)), foot);
            path.close();
            paint.setColor(rim);
            c.drawPath(path, paint);
            // One level stratum, cut to the slanted sides, and the sunlit top.
            float ya = topY + mh * 0.38f;
            float yb = ya + mh * 0.13f;
            float inA = mw * 0.3f * (foot - ya) / (foot - topY);
            float inB = mw * 0.3f * (foot - yb) / (foot - topY);
            path.reset();
            path.moveTo(mx - mw + inA, ya);
            path.lineTo(mx + mw - inA, ya);
            path.lineTo(mx + mw - inB, yb);
            path.lineTo(mx - mw + inB, yb);
            path.close();
            paint.setColor(0x2A200814);
            c.drawPath(path, paint);
            paint.setColor(rim);
            c.drawRect(mx - mw * 0.7f, topY - dp(1.5f), mx + mw * 0.7f, topY + dp(1.5f), paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(0xCC1A1010);
        for (int v = 0; v < 2; v++) {
            double a = sessionSeconds * (0.6 + v * 0.25) + v * 2;
            float vx = w * (0.35f + v * 0.3f) + (float) Math.cos(a) * dp(60f);
            float vy = horizon * (0.45f + v * 0.12f) + (float) Math.sin(a) * dp(18f);
            float flap = (float) Math.sin(sessionSeconds * 3 + v) * dp(4f);
            c.drawLine(vx - dp(14f), vy - flap, vx, vy, paint);
            c.drawLine(vx, vy, vx + dp(14f), vy - flap, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private static int blend(int a, int b, float t) {
        return CanyonFlightGame.Daylight.blend(a, b, t);
    }

    /**
     * Bakes the horizon range: as many four-segment periods as fit in 2048 px, with real
     * neighbouring rock in the padding on each side, rows from just above the tallest peak to just
     * below the range's flat foot. Horizon-relative, so it depends only on the screen density.
     */
    private void bakeRangeStrip() {
        rangeStripDp = dp(1f);
        float rStep = dp(140f);
        int periods = Math.max(1, (int) Math.floor((2048f - 2 * RANGE_PAD) / (4f * rStep)));
        rangePeriod = 4f * rStep * periods;
        rangePeriodPx = Math.min(2048 - 2 * RANGE_PAD, Math.round(rangePeriod));
        rangeTopRel = -(float) Math.ceil(dp(28f));
        int bh = (int) Math.ceil(dp(4f) - rangeTopRel) + 3;
        rangeStrip = Bitmap.createBitmap(rangePeriodPx + 2 * RANGE_PAD, bh, Bitmap.Config.ALPHA_8);
        Canvas cv = new Canvas(rangeStrip);
        // Bitmap x RANGE_PAD is the start of a period: a segment whose index is a multiple of four.
        cv.translate(RANGE_PAD, 0f);
        cv.scale(rangePeriodPx / rangePeriod, 1f);
        cv.translate(0f, -rangeTopRel);
        int last = 4 * periods + 2;
        path.reset();
        path.moveTo(-2f * rStep, dp(4f));
        for (int n = -2; n <= last; n++) {
            float px = n * rStep;
            float ht = dp(10f) + ((n * 2971) & 3) * dp(5f);
            path.lineTo(px + dp(28f), -ht);
            path.lineTo(px + dp(92f), -ht);
            path.lineTo(px + dp(122f), -dp(3f));
        }
        path.lineTo((last + 1) * rStep, dp(4f));
        path.close();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFFFFFFFF);
        cv.drawPath(path, p);
    }

    private void stat(Canvas c, float px, float py, String value, String caption) {
        bold(c, value, px, py - dp(12f), 15f, TEXT, Paint.Align.CENTER);
        label(c, caption, px, py + dp(2f), 8.5f, FAINT, Paint.Align.CENTER);
    }

    /* ---------- the page's half (3.40) ---------- */

    /** The least size anything over the page is written in, and the lines you race by. */
    private static final float SMALL = 16f;
    private static final float LEAD = 20f;
    private static final int PLATE = 0xE60D131D;
    private static final int SOFT = 0xFFC6D0DF;
    /** The glass of the mirror, in a view of 1896 x 811: left, top, width, height. drive.js draws into the same place (MIRROR). */
    private static final float[] MIRROR = {738f, 10f, 420f, 112f};

    private int hudLeadKey = Integer.MIN_VALUE;
    private String hudLead = "";
    private int hudTallyKey = Integer.MIN_VALUE;
    private String hudTally = "";
    private int hudCapKey = Integer.MIN_VALUE;
    private String hudCap = "";
    private int hudCapColor = TEXT;
    private double tauntSeenUntil;
    private double tauntShownAt;
    /* The route over the page: the map's ribbon half as big again and no small print; the rest of it a tap away. */
    private boolean routeOpen;
    private float routeX;
    private float routeY;
    private float routeW;
    private float routeH;
    private static final String[] TIER_POINTS = {CanyonRouteMap.TIER_SCORE[0] + " pts",
            CanyonRouteMap.TIER_SCORE[1] + " pts", CanyonRouteMap.TIER_SCORE[2] + " pts"};
    private static final String[] ROUTE_WHAT = {"a third road at every fork", "a fourth, stronger charge",
            "golden start, points x2"};

    /** The panels over the page. The strip above has the clock, the speed and the metres; nothing here says them again. */
    private void drawHud(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        if (finished) {
            drawPrint(c, w, h);
            return;
        }
        drawScore(c);
        drawRoute(c, w - dp(361f), dp(10f), dp(345f));
        drawBoost(c, h);
        if (over) {
            drawCaught(c, w, h);
        } else {
            drawMirror(c, w, h);
            drawSteer(c, w, h);
        }
        drawTaunt(c, w);
        // (A new run starts the clock again: what the last one had to say is then in the future, and not shown.)
        if (sessionSeconds < popupUntil && popupUntil - sessionSeconds <= 1.6) {
            // Pops in big and settles, never fades.
            float age = (float) (1.6 - (popupUntil - sessionSeconds));
            float pop = 1f + 0.35f * Math.max(0f, 1f - age / 0.2f);
            float py = h * 0.275f;
            float half = textWide(popupText, 24f) / 2f + dp(20f);
            c.save();
            c.scale(pop, pop, w / 2f, py - dp(9f));
            plate(c, w / 2f - half, py - dp(32f), w / 2f + half, py + dp(14f));
            bold(c, popupText, w / 2f, py, 24f, popupColor, Paint.Align.CENTER);
            c.restore();
        }
    }

    private long hudPace() {
        if (finished) {
            return sessionSeconds - finishAt < 0.7 ? 40 : 1000;
        }
        if (over || !started) {
            return 250;
        }
        if (sessionSeconds < popupUntil || boosting()) {
            return 50;
        }
        // The marker on the bar is steered by: quick when it is on the move, or a road has to be chosen with it.
        return Math.abs(lateralVel) > 0.4f || (forkRoad < 0 && forkStart - x < 60) ? 70 : 160;
    }

    private void plate(Canvas c, float l, float t, float r, float b) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PLATE);
        c.drawRoundRect(l, t, r, b, dp(8f), dp(8f), paint);
    }

    private float textWide(String text, float size) {
        textPaint.setTextSize(dp(textDp(size)));
        return text == null ? 0f : textPaint.measureText(text);
    }

    private void drawScore(Canvas c) {
        int tk = ((golds * 100 + silvers) * 100 + bronzes) * 2 + (runNo & 1);
        if (tk != hudTallyKey) {
            hudTallyKey = tk;
            hudTally = golds + "G " + silvers + "S " + bronzes + "B  ·  best exit " + bestExitText;
        }
        if (score != scoreKey || scoreText == null) {
            scoreKey = score;
            scoreText = String.valueOf(score);
        }
        plate(c, dp(5f), dp(5f), dp(17f) + Math.max(dp(230f), textWide(hudTally, SMALL) + dp(12f)), dp(80f));
        label(c, "SCORE", dp(17f), dp(37f), SMALL, SOFT, Paint.Align.LEFT);
        bold(c, scoreText, dp(92f), dp(39f), 27f, TEXT, Paint.Align.LEFT);
        label(c, hudTally, dp(17f), dp(66f), SMALL, SOFT, Paint.Align.LEFT);
    }

    /** The frame of the glass, how far behind it is, and one line under it: the race, or the danger. */
    private void drawMirror(Canvas c, float w, float h) {
        float l = w * MIRROR[0] / 1896f;
        float t = h * MIRROR[1] / 811f;
        float r = l + w * MIRROR[2] / 1896f;
        float b = t + h * MIRROR[3] / 811f;
        float danger = started ? Math.max(0f, Math.min(1f, (float) (24 - hunterGap) / 16f)) : 0f;
        int metres = (int) Math.round(hunterGap);
        float lead = (float) (x - rivalX);
        boolean close = started && hunterGap <= 18;
        int la = !started ? -99999 : close ? 99999 : Math.round(lead);
        int lb = Math.max(0, (int) Math.round(EXIT_METRES - x));
        int key = la * 4096 + lb;
        if (key != hudLeadKey) {
            hudLeadKey = key;
            hudLead = !started ? "SOMETHING IS FOLLOWING YOU" : close ? "IT IS RIGHT BEHIND YOU - PULL"
                    : (lead >= 0 ? "LEADING BY " + la + " m" : "RIVAL AHEAD BY " + (-la) + " m") + "   ·   " + lb + " m TO THE EXIT";
        }
        float half = Math.max((r - l) / 2f + dp(8f), textWide(hudLead, LEAD) / 2f + dp(18f));
        plate(c, w / 2f - half, b + dp(3f), w / 2f + half, b + dp(44f));
        bold(c, hudLead, w / 2f, b + dp(31f), LEAD, close ? 0xFFFF8A80 : !started ? TEXT : lead >= 0 ? ACCENT : 0xFFFF7FA3, Paint.Align.CENTER);
        // Its rim: dark, and red as it closes.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(8f));
        paint.setColor(0xFF0D131D);
        c.drawRoundRect(l - dp(2f), t - dp(2f), r + dp(2f), b + dp(2f), dp(9f), dp(9f), paint);
        paint.setStrokeWidth(dp(danger > 0f ? 5f : 2f));
        paint.setColor(danger > 0f ? blend(0xFF7A2A2E, 0xFFFF4B45, danger) : 0xFF3A4A60);
        c.drawRoundRect(l - dp(1f), t - dp(1f), r + dp(1f), b + dp(1f), dp(8f), dp(8f), paint);
        paint.setStyle(Paint.Style.FILL);
        if (started) {
            if (metres != gapKey || gapText == null) {
                gapKey = metres;
                gapText = metres + " m";
            }
            plate(c, l + dp(5f), b - dp(41f), l + dp(23f) + textWide(gapText, 25f), b - dp(4f));
            bold(c, gapText, l + dp(14f), b - dp(13f), 25f, hunterGap > 40 ? TEXT : hunterGap > 18 ? WARN : 0xFFFF8A80, Paint.Align.LEFT);
        }
    }

    /** Where you are across the road, which is what your pace steers; the rock on it to scale, and the roads by name. */
    private void drawSteer(Canvas c, float w, float h) {
        float half = dp(350f);
        float cx = w / 2f;
        plate(c, cx - half, h - dp(91f), cx + half, h - dp(5f));
        steerCaption();
        bold(c, hudCap, cx, h - dp(61f), 19f, hudCapColor, Paint.Align.CENTER);
        float bw = dp(660f);
        float bx = cx - bw / 2f;
        float t = h - dp(47f);
        float b = h - dp(15f);
        float scale = bw / (CANYON_HALF * 2f);
        paint.setColor(0xFF2A3547);
        c.drawRect(bx, t, bx + bw, b, paint);
        boolean fork = forkRoad >= 0 || forkStart - x < 120;
        float left = -(CANYON_HALF - (fork && !forkSlot ? SQUEEZE : 0f) - WALL_MARGIN);
        float right = CANYON_HALF - WALL_MARGIN;
        if (fork) {
            float edge = (forkSlot ? SLOT_OFFSET + SLOT_HALF : SPIRE) + ROCK_MARGIN;
            float inner = SLOT_OFFSET - SLOT_HALF - ROCK_MARGIN;
            lane(c, cx + left * scale, t, cx - edge * scale, b, forkSlot ? "SHORT" : "SHORTCUT", 0xFFF5C518, LEFT_ROAD);
            if (forkSlot) {
                lane(c, cx - inner * scale, t, cx + inner * scale, b, "SLOT", 0xFFFF8A3D, SLOT_ROAD);
            }
            lane(c, cx + edge * scale, t, cx + right * scale, b, forkSlot ? "WIDE" : "WIDE ROAD", ACCENT, RIGHT_ROAD);
            if (forkSlot) {
                rock(c, cx - edge * scale, t, cx - inner * scale, b);
                rock(c, cx + inner * scale, t, cx + edge * scale, b);
            } else {
                rock(c, cx - edge * scale, t, cx + edge * scale, b);
            }
        } else {
            paint.setColor(0xFF1F7F74);
            c.drawRect(cx - 3f * scale, t, cx + 3f * scale, b, paint);
            paint.setColor(ACCENT);
            c.drawRect(cx - dp(1.5f), t, cx + dp(1.5f), b, paint);
        }
        rock(c, bx, t, cx + left * scale, b);
        rock(c, cx + right * scale, t, bx + bw, b);
        // You.
        float px = cx + Math.max(-1f, Math.min(1f, nowOff / CANYON_HALF)) * bw / 2f;
        paint.setColor(0xFF0D131D);
        c.drawRect(px - dp(6f), t - dp(4f), px + dp(6f), b + dp(4f), paint);
        paint.setColor(nowScraping ? 0xFFFF5B4F : 0xFFFFFFFF);
        c.drawRect(px - dp(3.5f), t - dp(4f), px + dp(3.5f), b + dp(4f), paint);
        path.rewind();
        path.moveTo(px, t + dp(9f));
        path.lineTo(px - dp(13f), t - dp(8f));
        path.lineTo(px + dp(13f), t - dp(8f));
        path.close();
        c.drawPath(path, paint);
    }

    private void lane(Canvas c, float l, float t, float r, float b, String name, int color, int road) {
        // Bright when it is the one you would take from here, or have taken.
        boolean mine = forkRoad >= 0 ? forkRoad == road : nearestRoad() == road;
        paint.setColor(mine ? color : blend(color, 0xFF1A2230, 0.72f));
        c.drawRect(l, t, r, b, paint);
        bold(c, name, (l + r) / 2f, b - dp(9f), SMALL, mine ? 0xFF10151D : color, Paint.Align.CENTER);
    }

    private int nearestRoad() {
        int best = LEFT_ROAD;
        float gap = Float.MAX_VALUE;
        for (int i = 0; i < (forkSlot ? 3 : 2); i++) {
            float d = Math.abs(roadCentre(i) - nowOff);
            if (d < gap) {
                gap = d;
                best = i;
            }
        }
        return best;
    }

    private void rock(Canvas c, float l, float t, float r, float b) {
        paint.setColor(0xFFA4482A);
        c.drawRect(l, t, r, b, paint);
        paint.setColor(0xFFDD7A4C);
        c.drawRect(l, t, r, t + dp(5f), paint);
    }

    /** One short instruction, built only when it changes. */
    private void steerCaption() {
        boolean sensor = hasSteering();
        double toFork = forkStart - x;
        int kind;
        int n = 0;
        if (!started) {
            kind = 0;
        } else if (boosting()) {
            kind = 1;
        } else if (nowScraping) {
            kind = nowSpire ? 2 : 3;
        } else if (forkRoad < 0 && toFork < 90) {
            kind = forkSlot ? 4 : 5;
            n = Math.max(0, (int) Math.round(toFork));
        } else if (forkRoad >= 0) {
            kind = 6 + forkRoad;
        } else {
            kind = Math.abs(nowOff) < 3f ? 9 : nowOff > 0 ? 10 : 11;
            n = Math.round(paceCentre() * 100f);
        }
        int key = (kind * 4096 + n) * 2 + (sensor ? 1 : 0);
        if (key == hudCapKey) {
            return;
        }
        hudCapKey = key;
        hudCapColor = kind == 0 ? TEXT : kind == 1 || kind == 8 ? 0xFFFF9A55 : kind < 4 ? 0xFFFF8A80 : kind < 7 ? 0xFFF5C518 : kind == 7 || kind == 9 ? ACCENT : TEXT;
        String line = sensor || n == 0 ? "" : "   ·   LINE IS " + n / 100 + (n % 100 < 10 ? ".0" : ".") + n % 100 + " m/s";
        switch (kind) {
            case 0: hudCap = sensor ? "TAKE A STROKE - TILT THE HANDLE TO STEER" : "TAKE A STROKE - YOUR PACE STEERS YOU"; break;
            case 1: hudCap = "BOOST - NOTHING CAN TOUCH YOU"; break;
            case 2: hudCap = "ON THE ROCK"; break;
            case 3: hudCap = "SCRAPING THE WALL"; break;
            case 4: hudCap = "FORK IN " + n + " m   ·   " + (sensor ? "STEER FOR YOUR ROAD" : "EASE LEFT, HOLD SLOT, PULL RIGHT"); break;
            case 5: hudCap = "FORK IN " + n + " m   ·   " + (sensor ? "STEER FOR YOUR ROAD" : "EASE OFF LEFT, PULL RIGHT"); break;
            case 6: hudCap = sensor ? "SHORTCUT - HOLD IT STRAIGHT" : "SHORTCUT - HOLD THIS EASY PACE"; break;
            case 7: hudCap = "WIDE ROAD - KEEP RIGHT OF THE ROCK"; break;
            case 8: hudCap = sensor ? "THE SLOT - DEAD STRAIGHT" : "THE SLOT - HOLD EXACTLY THIS PACE"; break;
            case 9: hudCap = "ON THE LINE" + line; break;
            case 10: hudCap = (sensor ? "STEER LEFT" : "EASE OFF TO COME LEFT") + line; break;
            default: hudCap = (sensor ? "STEER RIGHT" : "PULL HARDER TO GO RIGHT") + line; break;
        }
    }

    private void placeBoost(float h) {
        // Read, and hit, from a rowing seat: the words over it are part of the button.
        boostHitX = dp(16f);
        boostHitY = h - dp(82f);
        boostHitW = dp(262f);
        boostHitH = dp(66f);
    }

    private void drawBoost(Canvas c, float h) {
        placeBoost(h);
        float bw = boostHitW;
        float bh = dp(28f);
        float bx = boostHitX;
        float by = boostHitY + boostHitH - bh;
        plate(c, bx - dp(8f), by - dp(36f), bx + bw + dp(8f), by + bh + dp(8f));
        float cell = (bw - dp(4f) * (boostCapacity - 1)) / boostCapacity;
        for (int i = 0; i < boostCapacity; i++) {
            float cx = bx + i * (cell + dp(4f));
            boolean lit = i < boostCharges;
            paint.setColor(lit ? 0xFFFF8A3D : 0xFF243042);
            c.drawRoundRect(cx, by, cx + cell, by + bh, dp(4f), dp(4f), paint);
            paint.setColor(lit ? 0x55FFFFFF : 0x33000000);
            c.drawRoundRect(cx + dp(1.5f), by + dp(1.5f), cx + cell - dp(1.5f), by + bh * 0.48f, dp(3f), dp(3f), paint);
        }
        boolean burning = boosting();
        if (burning) {
            float left = (float) ((boostUntil - sessionSeconds) / (BOOST_PER_CHARGE * boostCapacity));
            paint.setColor(0xFFFFD36A);
            c.drawRoundRect(bx, by, bx + bw * Math.max(0f, Math.min(1f, left)), by + bh, dp(4f), dp(4f), paint);
        }
        label(c, burning ? "BOOSTING" : boostCharges > 0 ? "TAP TO BOOST" : cleanSinceCheck ? "CLEAN GATES CHARGE IT" : "NO CHARGE AT THIS GATE",
                bx, by - dp(11f), SMALL, burning ? 0xFFFFD36A : boostCharges > 0 ? 0xFFFF9A55 : SOFT, Paint.Align.LEFT);
    }

    /** True when the tap landed on the route, which opens and closes the list of branches. */
    private boolean tapRoute(float tx, float ty) {
        if (routeW <= 0 || tx < routeX || tx > routeX + routeW || ty < routeY || ty > routeY + routeH) {
            return false;
        }
        routeOpen = !routeOpen;
        return true;
    }

    private void drawRoute(Canvas c, float ax, float ay, float aw) {
        float row = ay + dp(26f);
        routeX = ax - dp(8f);
        routeY = ay - dp(5f);
        routeW = aw + dp(16f);
        routeH = dp(62f) + (routeOpen ? dp(206f) : 0f);
        plate(c, routeX, routeY, routeX + routeW, routeY + routeH);
        float l = ax + dp(12f);
        float r = ax + aw - dp(26f);
        float at = l + (r - l) * Math.max(0f, Math.min(1f, (float) (x / EXIT_METRES)));
        paint.setColor(0xFF2B3A50);
        c.drawRoundRect(l - dp(3f), row - dp(3.5f), r, row + dp(3.5f), dp(3.5f), dp(3.5f), paint);
        paint.setColor(ACCENT);
        c.drawRoundRect(l - dp(3f), row - dp(3.5f), at, row + dp(3.5f), dp(3.5f), dp(3.5f), paint);
        int checks = (int) (EXIT_METRES / CHECK_METRES) - 1;
        for (int i = 1; i <= checks; i++) {
            float tx = l + (r - l) * i / (checks + 1f);
            paint.setColor(i <= checkIndex ? 0xFFF5C518 : 0xFF5A6A82);
            c.drawRect(tx - dp(2f), row + dp(6f), tx + dp(2f), row + dp(20f), paint);
        }
        int n = Math.max(5, forksTaken);
        for (int i = 0; i < n && i < forkChoices.length; i++) {
            int road = forkChoices[i];
            float tx = l + (r - l) * (i + 0.5f) / (n + 1f);
            paint.setColor(road == SLOT_ROAD ? 0xFFFF8A3D : road == LEFT_ROAD ? 0xFFF5C518 : road == RIGHT_ROAD ? ACCENT : 0xFF5A6A82);
            path.rewind();
            path.moveTo(tx, row - dp(11f));
            path.lineTo(tx + dp(10f), row);
            path.lineTo(tx, row + dp(11f));
            path.lineTo(tx - dp(10f), row);
            path.close();
            c.drawPath(path, paint);
        }
        // The exit's flag.
        paint.setColor(0xFFE6EDF7);
        c.drawRect(r, row - dp(18f), r + dp(3f), row + dp(12f), paint);
        for (int i = 0; i < 6; i++) {
            paint.setColor(((i % 3 + i / 3) & 1) == 0 ? 0xFFE6EDF7 : 0xFF121820);
            float qx = r + dp(3f) + (i % 3) * dp(7f);
            float qy = row - dp(18f) + (i / 3) * dp(7f);
            c.drawRect(qx, qy, qx + dp(7f), qy + dp(7f), paint);
        }
        // You.
        paint.setColor(0xFF0D131D);
        c.drawCircle(at, row, dp(11f), paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(at, row, dp(8.5f), paint);
        paint.setColor(ACCENT);
        c.drawCircle(at, row, dp(4.5f), paint);
        if (!routeOpen) {
            return;
        }
        int open = CanyonRouteMap.tiers(unlockScore);
        float y = ay + dp(82f);
        for (int i = 0; i < CanyonRouteMap.TIER_SCORE.length; i++) {
            boolean got = i < open;
            bold(c, CanyonRouteMap.TIER_NAME[i], ax + dp(4f), y, SMALL, got ? 0xFFF5C518 : SOFT, Paint.Align.LEFT);
            // (In from the edge: the camera button of a local build floats there.)
            bold(c, got ? "OPEN" : TIER_POINTS[i], ax + aw - dp(46f), y, SMALL, got ? 0xFFF5C518 : 0xFF93A2B8, Paint.Align.RIGHT);
            label(c, ROUTE_WHAT[i], ax + dp(4f), y + dp(26f), SMALL, 0xFF93A2B8, Paint.Align.LEFT);
            y += dp(66f);
        }
    }

    private void drawTaunt(Canvas c, float w) {
        if (over || sessionSeconds >= rivalTauntUntil || rivalTauntUntil - sessionSeconds > 2.8) {
            return;
        }
        if (rivalTauntUntil != tauntSeenUntil) {
            tauntSeenUntil = rivalTauntUntil;
            tauntShownAt = sessionSeconds;
        }
        float half = textWide(rivalTaunt, 18f) / 2f + dp(18f);
        float pop = 1f + 0.3f * Math.max(0f, 1f - (float) (sessionSeconds - tauntShownAt) / 0.3f);
        float bx = w * 0.73f;
        float by = dp(150f);
        c.save();
        c.scale(pop, pop, bx, by);
        paint.setColor(0xFF1A1016);
        c.drawRoundRect(bx - half, by - dp(24f), bx + half, by + dp(18f), dp(12f), dp(12f), paint);
        bold(c, rivalTaunt, bx, by + dp(5f), 18f, 0xFFFF9ABF, Paint.Align.CENTER);
        c.restore();
    }

    private void drawCaught(Canvas c, float w, float h) {
        int key = (int) Math.round(x) * 31 + scrapes * 7919 + shortcuts;
        if (key != overCapKey || overCap == null) {
            overCapKey = key;
            overCap = "ran " + Math.round(x) + " m  ·  " + scrapes + " scrapes  ·  " + shortcuts
                    + " shortcuts  ·  tap to run again";
        }
        float half = Math.max(dp(200f), textWide(overCap, LEAD) / 2f + dp(22f));
        // Along the top, where the mirror was: the picture is of the two of them.
        plate(c, w / 2f - half, dp(8f), w / 2f + half, dp(112f));
        bold(c, "CAUGHT", w / 2f, dp(56f), 36f, 0xFFFF6B60, Paint.Align.CENTER);
        bold(c, overCap, w / 2f, dp(94f), LEAD, TEXT, Paint.Align.CENTER);
    }

    /**
     * The photo finish over the page: the shutter, then a print whose picture is the page itself - both cars at the
     * line, from the side of the road, where they really were - in a white border with the time, the medal and the margin.
     */
    private void drawPrint(Canvas c, float w, float h) {
        float age = (float) (sessionSeconds - finishAt);
        float cx = w * 0.17f;
        float cr = w * 0.83f;
        float cy = dp(24f);
        float cb = h - dp(52f);
        float edge = dp(14f);
        float foot = dp(98f);
        paint.setColor(0xFFF2F2EE);
        c.drawRect(cx, cy, cr, cy + edge, paint);
        c.drawRect(cx, cy + edge, cx + edge, cb - foot, paint);
        c.drawRect(cr - edge, cy + edge, cr, cb - foot, paint);
        c.drawRect(cx, cb - foot, cr, cb, paint);
        paint.setColor(0x66000000);
        c.drawRect(cx + edge, cy + edge, cr - edge, cy + edge + dp(2f), paint);
        c.drawRect(cx + edge, cy + edge, cx + edge + dp(2f), cb - foot, paint);
        int medal = Math.max(0, Math.min(3, finishMedal));
        bold(c, finishTimeText, cx + dp(26f), cb - dp(47f), 36f, 0xFF12161C, Paint.Align.LEFT);
        label(c, finishLine1, cx + dp(26f), cb - dp(16f), 17f, 0xFF39424F, Paint.Align.LEFT);
        bold(c, finishTitle, w / 2f + dp(60f), cb - dp(51f), 26f, 0xFF12161C, Paint.Align.CENTER);
        paint.setColor(CanyonRouteMap.MEDAL_COLOR[medal]);
        c.drawCircle(cr - dp(48f), cb - dp(44f), dp(24f), paint);
        paint.setColor(0x33000000);
        c.drawCircle(cr - dp(48f), cb - dp(44f), dp(15f), paint);
        paint.setColor(0x77FFFFFF);
        c.drawCircle(cr - dp(56f), cb - dp(52f), dp(6f), paint);
        bold(c, CanyonRouteMap.MEDAL_NAME[medal], cr - dp(84f), cb - dp(38f), 17f, 0xFF12161C, Paint.Align.RIGHT);
        float line = textWide(finishLine2, 19f) / 2f + dp(18f);
        plate(c, w / 2f - line, cb + dp(7f), w / 2f + line, cb + dp(46f));
        bold(c, finishLine2, w / 2f, cb + dp(34f), 19f, 0xFFE6EDF7, Paint.Align.CENTER);
        float flash = Math.max(0f, 1f - age / 0.45f);
        if (flash > 0.01f) {
            paint.setColor(((int) (flash * 235) << 24) | 0xFFFFFF);
            c.drawRect(0, 0, w, h, paint);
        }
    }

    /** {@code v} with {@code decimals} places, straight into the feed: no Formatter, no garbage. */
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
        long rest = n % unit;
        if (rest != 0) {
            feed.append('.');
            for (long u = unit / 10; u > 0 && rest > 0; u /= 10) {
                feed.append((char) ('0' + rest / u));
                rest %= u;
            }
        }
    }

    private void put(String name, double v, int decimals) {
        feed.append(feed.length() > 1 ? ",\"" : "\"").append(name).append("\":");
        put(v, decimals);
    }

    /** What the page needs, about 20 times a second. Metres, to the right of the racing line where they are across it. */
    private CharSequence state() {
        boolean live = started && !over && !finished;
        feed.setLength(0);
        feed.append('{');
        put("n", runNo, 0);
        put("s", finished ? 3 : over ? 2 : started ? 1 : 0, 0);
        put("x", x, 3);
        put("v", live ? boat.value() + (boosting() ? boostSpeed() : 0f) : 0f, 3);
        put("w", boat.value() / Math.max(1.0, profile.typicalSpeed()), 3);
        put("y", lateral, 3);
        put("day", nowDay, 3);
        put("off", dayOffset, 0);
        put("p", strokePhase(), 3);
        put("u", pulling() ? 1 : 0, 0);
        put("b", boosting() ? 1 : 0, 0);
        put("ch", boostCharges, 0);
        put("g", hunterGap, 2);
        put("cp", checkIndex, 0);
        put("sc", nowScraping && live ? nowSide * (nowSpire ? 2 : 1) : 0, 0);
        put("m", finishMargin, 2);
        feed.append(",\"r\":[");
        put(rivalX, 2);
        feed.append(',');
        put(live ? rivalSpeed : 0f, 3);
        feed.append(',').append(rivalWasAhead ? 1 : 0).append(sessionSeconds < rivalSurgeUntil ? ",1" : ",0");
        feed.append("],\"f\":[");
        put(forkStart, 2);
        feed.append(forkSlot ? ",1," : ",0,").append(forkRoad).append("]}");
        return feed;
    }
}
