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
 * Canyon Flight: your boat speed is your altitude. Ring gates come at you at different heights;
 * fly through them or lose a life. Gates step up and down, so you are changing gear every hundred
 * metres - it is intervals wearing a wingsuit.
 *
 * <p>Made easier in 3.14.0 after "too hard to get inside the ring given our method of capturing
 * row": altitude follows a rolling average of speed with a small dead zone, so one weak stroke no
 * longer drops you; rings are 60% taller and pull you toward their centre in the last 30 m; the
 * altitude scale spans the rower's own range; and each ring is placed around the speed you have
 * actually been holding, rather than on a fixed random walk.
 *
 * <p>3.19.5, from the emulator: the sunset sky was being drawn at the alpha of whatever colour the
 * HUD set last (a lost-life dot is 20% white), so the whole game looked dark grey. Also a proper
 * little plane that pitches with the climb, a sun, drifting clouds, a flock of birds, rings that
 * look like rings (front and back halves around the plane, a lit core), "+1" popups and a streak
 * counter that glows.
 *
 * <p>Canyon upgrades (the rower's list):
 * <ul>
 *   <li><b>Pickups in the rings.</b> Every ring carries a gem at its heart (+2), every sixth a heart
 *   (a life back, or +2 at full health). Take it by going through the middle. Clipping the outer
 *   edge of a ring and still getting through is a <b>close shave</b>, +2.</li>
 *   <li><b>The canyon narrows.</b> A rock roof comes down and the floor comes up over the first
 *   ~2 km of a run, closing to the rower's own low-to-high speed band (from {@link RowerProfile}).
 *   Touching rock throws sparks; staying on it for most of a second costs a life. So both easing
 *   off and overcooking it have a price.</li>
 *   <li><b>Forks.</b> Every ~600 m a rock spire splits the canyon. Be above its middle when you
 *   reach it and you take the HIGH ROAD (harder pace, two star rings worth +5 each); below it and
 *   you take the LOW ROAD (easy pace, a gem and a heart). Once in, the spire is rock like the rest.</li>
 *   <li><b>The light moves toward sunset</b> with distance flown: afternoon, golden hour, sunset,
 *   dusk with stars. {@link Daylight} is shared with DRIVE.</li>
 * </ul>
 *
 * <p>The race upgrades (this build):
 * <ul>
 *   <li><b>A run is a time trial now.</b> The canyon has an end - {@link #EXIT_METRES} - and a
 *   timing gate every {@link #CHECK_METRES}. Each split is medalled against the rower's own speeds
 *   ({@link CanyonRouteMap#medal}): gold at their high speed, silver at typical, bronze at low. The
 *   whole run is medalled the same way and the best time is kept as {@code canyon.exit}.</li>
 *   <li><b>A rival plane</b> flies the same canyon, rubber-bands so it is never out of reach,
 *   surges every ~20 s, and taunts every time the lead changes. It is drawn flying the rings when
 *   it is on screen and as an edge chevron with the gap when it is not.</li>
 *   <li><b>Boost.</b> A ring taken clean through the middle with no rock on your paint charges the
 *   boost. Spend it - tap the meter, or it fires itself when full - for a few seconds of thrust:
 *   real metres down the canyon (so it buys you the race and the clock) and rock immunity while it
 *   burns.</li>
 *   <li><b>A route map</b> along the top right: checkpoints, the forks you took, and the branches
 *   still locked. Higher tiers open with your best score - a third SLOT road through the middle of
 *   every fork, a fourth boost charge, and a night run where prizes count double.</li>
 *   <li><b>A photo finish</b> at the canyon exit: the shutter flash, then a print of the line with
 *   both planes where they actually were, the margin, your split and the medal.</li>
 * </ul>
 */
final class CanyonFlightGame extends GameView {

    private static final int LIVES = 3;
    /** Half-height of a ring as a share of the sky: was 0.10. */
    private static final float RING_BAND = 0.16f;
    /** Within this many metres of a ring, altitude is pulled toward its centre. */
    private static final float MAGNET_METRES = 30f;
    /** Metres of run over which the canyon closes to its narrowest. */
    private static final float NARROW_START = 150f;
    private static final float NARROW_SPAN = 1800f;
    private static final float FORK_LEN = 170f;
    /** Seconds of continuous rock contact that costs a life. */
    private static final float SCRAPE_LIMIT = 0.9f;
    /** Length of the canyon: the run ends at the exit, with a photo finish. */
    private static final float EXIT_METRES = 2000f;
    /** Metres between timing gates. */
    private static final float CHECK_METRES = 400f;
    /** Seconds of thrust per boost charge spent. */
    private static final float BOOST_PER_CHARGE = 1.3f;
    /** Metres the gap must actually swing before the lead is called changed. */
    private static final float LEAD_HYSTERESIS = 5f;

    private static final int NONE = -1;
    private static final int GEM = 0;
    private static final int HEART = 1;
    private static final int STAR = 2;

    /** Roads through a fork, in the order {@link CanyonRouteMap} colours them. */
    private static final int LOW_ROAD = 0;
    private static final int HIGH_ROAD = 1;
    private static final int SLOT_ROAD = 2;
    private static final String[] ROAD_NAMES = {"LOW", "HIGH", "SLOT"};
    /** Checkpoint names, so the frame does not build "CP " + i. */
    private static final String[] CP_LABELS = {"CP", "CP 1", "CP 2", "CP 3", "CP 4", "CP 5", "CP 6", "CP 7"};

    private static final class Fork {
        final float start;
        final float end;
        /** Two spires with a slot between them, once the rower has unlocked it. */
        final boolean slot;
        /** -1 undecided, else LOW_ROAD / HIGH_ROAD / SLOT_ROAD. */
        int chosen = -1;

        Fork(float start, float end, boolean slot) {
            this.start = start;
            this.end = end;
            this.slot = slot;
        }
    }

    private static final class Gate {
        final float at;        // metres
        final float speed;     // centre of the band
        final int pickup;
        final Fork fork;
        final int branch;      // -1 not in a fork, else the road it belongs to
        boolean resolved;
        boolean passed;
        boolean collected;
        boolean skipped;       // on the road not taken
        /** Drawing only: when it was judged, for the pass flash or the miss shudder. */
        double resolvedAt = -10;
        /** Its speed as text, formatted once rather than every frame. */
        final String label;

        Gate(float at, float speed, int pickup, Fork fork, int branch) {
            this.at = at;
            this.speed = speed;
            this.pickup = pickup;
            this.fork = fork;
            this.branch = branch;
            this.label = String.format(java.util.Locale.US, "%.1f m/s", speed);
        }
    }

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final java.util.List<Gate> gates = new java.util.ArrayList<>();
    private final java.util.List<Fork> forks = new java.util.ArrayList<>();
    private final Fx.Particles fx = new Fx.Particles();
    private final Fx.Shake shake = new Fx.Shake();
    private final CanyonRouteMap map;
    /** Road taken at each fork, for the route map. */
    private final int[] forkChoices = new int[12];
    private int forksTaken;

    private boolean started;
    private boolean over;
    private int lives;
    private int passed;
    private int score;
    private int gems;
    private int shaves;
    private int ringCount;
    private double runStart;
    private double x;
    private float altitude;      // 0..1
    private double hurtUntil;
    private float minSpeed = 1.2f;
    private float maxSpeed = 4.6f;
    /** Speed the altitude follows: a rolling average with a dead zone. */
    private float flightSpeed;
    /** What the rower has been holding lately, for placing the next ring. */
    private float recentSpeed;
    private float nextGateAt;
    private float nextForkAt;
    private final java.util.Random rng = new java.util.Random();
    private LinearGradient skyShader;
    private float skyHeight;
    private float skyT = -1f;

    /* ---------- 3.25.0 graphics: cached light, rebuilt with the sky ---------- */

    /** Haze over the far layers, and the lit gradients of each rock layer. */
    private LinearGradient hazeFar;
    private LinearGradient hazeNear;
    private LinearGradient farLitShader;
    private LinearGradient mesaShader;
    private LinearGradient nearLitShader;
    private LinearGradient nearShadowShader;
    private LinearGradient roofShader;
    private LinearGradient floorShader;
    private int rangeCol;
    private int farShadowCol;
    private int mesaShadowCol;
    private int mesaHiCol;
    private int nearRimCol;
    private int floorRimCol;
    private int roofRimCol;
    private int strataDark;
    private int strataLight;
    /** The planes' fuselage shading, one per livery, built once. */
    private LinearGradient planeShaderYou;
    private LinearGradient planeShaderRival;
    /** The boost meter's panel. */
    private LinearGradient panelShader;
    private float panelTop = -1f;
    private float panelBottom = -1f;
    /**
     * How much bigger the hero plane is drawn than the 3.24 one; the rival is a little smaller.
     * 3.27.0: 1.55 -> 2.3, so the plane is ~200 px nose to tail - a hero you can read from the seat,
     * not a 90 px speck. Drawing only: rings are judged on altitude, never on the plane's outline.
     */
    private static final float YOU_SCALE = 2.3f;
    private static final float RIVAL_SCALE = 1.7f;
    private int streak;
    private double popupUntil;
    private float popupY;
    private String popupText = "+1";
    private int popupColor = 0xFFF5C518;
    private double bannerUntil;
    private String bannerText = "";
    private int bannerColor = TEXT;
    private int lastPhase;
    private float lastYouY;
    private float pitch;
    private float scrapeTime;
    /** Which way the rock being touched is: true roof or spire above, false floor or spire below. */
    private boolean scrapeHigh;
    /** Rock on the paint this very frame. Drawing only: the rules count {@link #scrapeTime}. */
    private boolean touching;
    private double graceUntil;
    private double sparkClock;
    /** Screen rows of the sky, set each frame. */
    private float skyTopY;
    private float skyBottomY;
    /** Output of {@link #corridor}: walls in speed units at one distance. */
    private float cFloor;
    private float cCeil;
    /** Spires at this distance, ascending in speed: one normally, two when the fork has a slot. */
    private final float[] rockLo = new float[2];
    private final float[] rockHi = new float[2];
    private int rockCount;
    private Fork cFork;

    /* ---------- the race ---------- */

    /** Route tiers this rower's best score has opened: 1 slot road, 2 turbo, 3 night run. */
    private int tier;
    /**
     * The score {@link #tier} was decided from, read once at the start of the run. The route map
     * is drawn from this and not from the live score: a point earned mid-run does not turn a
     * spire into a slot until the next run, so a padlock that opened on screen would be a lie.
     */
    private float unlockScore;
    private float prizeMul = 1f;
    /** Metres of daylight the run starts with, so a night run finishes under stars. */
    private float dayOffset;

    /** Timing gates. */
    private float nextCheckAt;
    private int checkIndex;
    private double lastCheckSeconds;
    private int golds;
    private int silvers;
    private int bronzes;

    /** Boost, earned by clean ring passes. */
    private int boostCharges;
    private int boostCapacity = 3;
    private double boostUntil;
    private double boostFullSince;
    private double boostMetres;
    private float boostGlow;
    /** Tap target for the boost meter, set when it is drawn. */
    private float boostHitX;
    private float boostHitY;
    private float boostHitW;
    private float boostHitH;

    /** The rival plane. */
    private double rivalX;
    private float rivalAlt;
    private float rivalSpeed;
    private double rivalSurgeUntil;
    private double rivalNextSurge;
    private String rivalTaunt = "";
    private double rivalTauntUntil;
    private boolean rivalWasAhead;
    private int tauntSeq;

    /** The finish. */
    private boolean finished;
    private double finishSeconds;
    private float finishMargin;
    private int finishMedal = CanyonRouteMap.NO_MEDAL;
    private double finishAt;
    private boolean photoFinish;
    /**
     * The finish card's text, built once when the run ends. It is a still picture the rower can
     * sit on for minutes; formatting it every frame would allocate a Formatter 60 times a second
     * for text that cannot change.
     */
    private String finishTitle = "";
    private String finishTimeText = "";
    private String finishLine1 = "";
    private String finishLine2 = "";
    /** The gold split for one checkpoint: fixed for the run, so it is formatted once. */
    private String goldSplitText = "";

    /* ---------- 3.27.0 motion pass: everything in this block is drawing only ---------- */

    /** 0..1, up within ~70 ms of the catch and bleeding away through the recovery. */
    private float thrust;
    private float lastStrokePhase;
    private boolean driveWasOn;
    private double lastCatchAt = -10;
    /** Peak-held power over this rower's typical watts: how hard the last drive was. */
    private float powerEnv;
    /** The plane's visual lift on the drive, px (negative is up), and its spring velocity. */
    private float liftPx;
    private float liftVel;
    /** Visual pitch in radians, nose up positive; bank and wing flex for the near-wing planform. */
    private float visPitch;
    private float bank;
    private float lastPlaneY;
    /** A miss: the plane shudders for a moment. */
    private float wobble;
    private float propAngle;
    /** Look-ahead: the plane slides left as it goes faster, so more of the canyon is ahead. */
    private float youXs;
    /** Camera: eased vertical follow, zoom toward a ring, and a punch on catches and passes. */
    private float camY;
    private float camZoom = 1f;
    private float camPunch;
    private float pivX;
    private float pivY;
    /** Where the catch's shock ring and prop wash were last fired. */
    private double catchFxAt = -10;
    /** Smoke trail: world metres, logical y, width and birth time of each puff behind the tail. */
    private static final int TRAIL = 72;
    private final float[] trailM = new float[TRAIL];
    private final float[] trailY = new float[TRAIL];
    private final float[] trailW = new float[TRAIL];
    private final float[] trailT = new float[TRAIL];
    private final boolean[] trailBoost = new boolean[TRAIL];
    private int trailHead;
    private int trailCount;
    private float trailClock;
    private float dustClock;
    /** Exhaust puffs and ground dust, kept apart from the ring bursts so neither evicts the other. */
    private final Fx.Particles dust = new Fx.Particles();
    /** HUD juice: the score and streak pop, and prizes flying from the plane to the score. */
    private float scorePop;
    private float streakPop;
    private int shownScore;
    private int shownStreak;
    private static final int TOKENS = 6;
    private final float[] tokX = new float[TOKENS];
    private final float[] tokY = new float[TOKENS];
    private final float[] tokAge = new float[TOKENS];
    private final int[] tokCol = new int[TOKENS];
    private int tokNext;
    /** Scenery silhouettes: one EVEN_ODD path so an arch can carry its opening. */
    private final Path ridgeBody = new Path();
    private final Path ridgeRim = new Path();
    private final Path ridgeLit = new Path();
    private final float[] ptX = new float[600];
    private final float[] ptY = new float[600];
    private LinearGradient midLitShader;
    private LinearGradient farRidgeLit;
    private int midShadowCol;
    private int foreCol;
    private int riverCol;
    private int riverGlint;
    /** Cached HUD text, so the frame does not format strings. */
    private String[] laneLabels = new String[0];
    private float laneFirst;
    private int speedKey = Integer.MIN_VALUE;
    private String speedText = "";
    private long capKey = Long.MIN_VALUE;
    private String capText = "";
    private int previewKey = Integer.MIN_VALUE;
    private String previewText = "";
    private long leadKey = Long.MIN_VALUE;
    private String leadText = "";
    private long tallyKey = Long.MIN_VALUE;
    private String tallyText = "";
    private long scoreKey = Long.MIN_VALUE;
    private String scoreText = "";
    private String scoreSub = "";
    private String gatesText = "";
    private int streakKey = -1;
    private String streakText = "";
    private int clockKey = Integer.MIN_VALUE;
    private String clockText = "";
    private int capColor = FAINT;
    private float camBase = 1f;
    /** Scenery lift in px (negative is up), from this rower's typical altitude. Drawing only. */
    private float sceneShift;
    /** The off-screen rival's gap, formatted only when the whole metres change. */
    private long chevronKey = Long.MIN_VALUE;
    private String chevronText = "";
    private double tauntSeenUntil = -1;
    private double tauntShownAt = -10;

    /* ---------- 3.39: the canyon in real 3D, a page under the panels ---------- */

    /**
     * The picture. The page draws the canyon, the planes and the rings from what {@link #state} and
     * the events say; every rule, tap, record and panel stays here, and {@link #drawFlat} takes over
     * whenever the page cannot draw.
     */
    private final ScenePage page = new ScenePage(getContext(), "canyon", "CANYON", "canyon/canyon.html", this,
            this::drawHud);
    private final StringBuilder feed = new StringBuilder(900);
    /** Where the page keeps the plane on the screen, as shares of its width and height (canyon.js, PLANE_AT). */
    private static final float PAGE_X = 0.5f;
    private static final float PAGE_Y = 0.60f;
    /** Metres of run within which the page's rival is in plain sight: behind and ahead. */
    private static final float SIGHT_BACK = 2f;
    private static final float SIGHT_AHEAD = 42f;
    /** The plane's row on the screen as the rules judge it (after the magnet), and the light, this frame. */
    private float judgedY;
    private float dayNow;
    /** Runs flown since the game was made: a new number tells the page to start over. */
    private int runNo;

    CanyonFlightGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        this.map = new CanyonRouteMap(context.getResources().getDisplayMetrics().density);
        ridgeBody.setFillType(Path.FillType.EVEN_ODD);
    }

    /** Resets the drawing-only state for a fresh run. Nothing here is read by the game rules. */
    private void resetMotion() {
        thrust = 0f;
        lastStrokePhase = 0f;
        driveWasOn = false;
        lastCatchAt = -10;
        powerEnv = 0f;
        liftPx = 0f;
        liftVel = 0f;
        visPitch = 0f;
        bank = 0.25f;
        lastPlaneY = 0f;
        wobble = 0f;
        youXs = 0f;
        camY = 0f;
        camZoom = 1f;
        camBase = 1f;
        camPunch = 0f;
        catchFxAt = -10;
        trailHead = 0;
        trailCount = 0;
        trailClock = 0f;
        dustClock = 0f;
        scorePop = 0f;
        streakPop = 0f;
        shownScore = 0;
        shownStreak = 0;
        for (int i = 0; i < TOKENS; i++) {
            tokAge[i] = -1f;
        }
        // The altitude scale's labels never change within a run: format them once.
        laneFirst = (float) Math.ceil(minSpeed * 2f) / 2f;
        int n = Math.max(0, (int) Math.floor((maxSpeed - laneFirst) / 0.5f) + 1);
        laneLabels = new String[n];
        for (int i = 0; i < n; i++) {
            laneLabels[i] = String.format(java.util.Locale.US, "%.1f", laneFirst + i * 0.5f);
        }
    }

    @Override
    protected void onStart() {
        started = false;
        over = false;
        finished = false;
        streak = 0;
        lives = LIVES;
        passed = 0;
        score = 0;
        gems = 0;
        shaves = 0;
        ringCount = 0;
        x = 0;
        altitude = 0f;
        scrapeTime = 0f;
        graceUntil = 0;
        lastPhase = 0;
        bannerUntil = 0;
        gates.clear();
        forks.clear();
        forksTaken = 0;
        for (int i = 0; i < forkChoices.length; i++) {
            forkChoices[i] = -1;
        }
        // Branches open with the rower's best score, so the canyon grows as they get better.
        unlockScore = bests.get("canyon.score", 0f);
        tier = CanyonRouteMap.tiers(unlockScore);
        boostCapacity = tier >= 2 ? 4 : 3;
        prizeMul = tier >= 3 ? 2f : 1f;
        dayOffset = tier >= 3 ? 760f : 0f;
        boostCharges = 0;
        boostUntil = 0;
        boostFullSince = 0;
        boostMetres = 0;
        boostGlow = 0f;
        nextCheckAt = CHECK_METRES;
        checkIndex = 0;
        lastCheckSeconds = 0;
        golds = 0;
        silvers = 0;
        bronzes = 0;
        rivalX = -40;
        rivalAlt = 0.5f;
        rivalSpeed = (float) profile.typicalSpeed();
        rivalSurgeUntil = 0;
        rivalNextSurge = 18;
        rivalTauntUntil = 0;
        rivalWasAhead = false;
        tauntSeq = 0;
        photoFinish = false;
        finishTitle = "";
        finishTimeText = "";
        finishLine1 = "";
        finishLine2 = "";
        goldSplitText = "gold "
                + CanyonRouteMap.time(CanyonRouteMap.target(CanyonRouteMap.GOLD, CHECK_METRES, profile));
        map.collapse();
        routeOpen = false;
        // The altitude scale covers this rower: from well below their low speed to a little above
        // their high, so a change in effort is a visible change in height.
        minSpeed = (float) Math.max(0.8, profile.lowSpeed() - 1.2);
        maxSpeed = (float) profile.highSpeed() + 0.6f;
        flightSpeed = 0f;
        recentSpeed = (float) profile.typicalSpeed();
        nextGateAt = 80f;
        nextForkAt = 380f;
        rng.setSeed(77);
        resetMotion();
        // The corridor and fork tiles are this run's (its profile, its forks): bake them afresh.
        runGen++;
        judgedY = 0f;
        dayNow = Daylight.progress(dayOffset);
        runNo++;
        page.open();
    }

    @Override
    protected void onResume() {
        page.open();
    }

    @Override
    android.view.View pageView() {
        return page;
    }

    /** In the two gaps between the three panels along the top. */
    @Override
    float[] shuffleSpots() {
        return page.covers() ? SHUFFLE_SPOTS : null;
    }

    private static final float[] SHUFFLE_SPOTS = {322f, 10f, 526f, 290f};

    @Override
    protected boolean coveredByPage() {
        return page.covers();
    }

    /* ---------- the canyon's shape ---------- */

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /**
     * The flyable corridor at {@code m} metres, in speed units (so it is tuned to this rower): the
     * roof and floor close from off-screen to the rower's own low/high band, and inside a fork one
     * spire - or two, with a slot between them - sits across the middle. Writes {@link #cFloor},
     * {@link #cCeil}, {@link #rockLo}, {@link #rockHi}, {@link #rockCount} and {@link #cFork} -
     * fields, so the per-column drawing allocates nothing.
     */
    private void corridor(double m) {
        float narrow = clamp01((float) (m - NARROW_START) / NARROW_SPAN);
        float lo = (float) profile.lowSpeed() - 0.3f;
        float hi = (float) profile.highSpeed() + 0.3f;
        cFloor = (minSpeed - 0.6f) + (lo - (minSpeed - 0.6f)) * narrow;
        cCeil = (maxSpeed + 0.6f) + (hi - (maxSpeed + 0.6f)) * narrow;
        cFork = null;
        rockCount = 0;
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (m >= f.start && m <= f.end) {
                cFork = f;
                float ramp = clamp01((float) Math.min(m - f.start, f.end - m) / 25f);
                float vlo = Math.max(cFloor, minSpeed);
                float vhi = Math.min(cCeil, maxSpeed);
                float mid = (vlo + vhi) / 2f;
                float span = vhi - vlo;
                if (f.slot) {
                    // Placed so the outer roads stay where the single spire put them (2.3 and 4.1
                    // m/s for this rower's default profile) and the slot is the new, tight middle:
                    // a 0.2-0.36 m/s window at about 3.2-3.5 m/s, just under their typical pace.
                    float off = span * 0.125f;
                    float half = span * 0.062f * ramp;
                    rockLo[0] = mid - off - half;
                    rockHi[0] = mid - off + half;
                    rockLo[1] = mid + off - half;
                    rockHi[1] = mid + off + half;
                    rockCount = 2;
                } else {
                    float half = span * 0.13f * ramp;
                    rockLo[0] = mid - half;
                    rockHi[0] = mid + half;
                    rockCount = 1;
                }
                break;
            }
        }
    }

    /** Centre speed of a road through the fork {@link #corridor} last sampled. */
    private float roadSpeed(int road) {
        float vlo = Math.max(cFloor, minSpeed);
        float vhi = Math.min(cCeil, maxSpeed);
        if (rockCount == 0) {
            return (vlo + vhi) / 2f;
        }
        if (road == LOW_ROAD) {
            return (vlo + rockLo[0]) / 2f;
        }
        if (road == HIGH_ROAD) {
            return (rockHi[rockCount - 1] + vhi) / 2f;
        }
        return rockCount == 2 ? (rockHi[0] + rockLo[1]) / 2f : (vlo + vhi) / 2f;
    }

    /** Screen y of a speed, NOT clamped to the sky, so rock can sit partly off-screen. */
    private float yOf(float speed) {
        return skyBottomY - (skyBottomY - skyTopY) * (speed - minSpeed) / (maxSpeed - minSpeed);
    }

    /** Rings are made just ahead of the rower, around the speed they have been holding. */
    private void spawnGates() {
        float low = (float) profile.lowSpeed() - 0.4f;
        float high = (float) profile.highSpeed() + 0.2f;
        while (nextGateAt < x + 200f && nextGateAt < EXIT_METRES - 40f) {
            if (nextGateAt + 40f >= nextForkAt) {
                // A fork: rings on each road, placed in the middle of each branch.
                Fork f = new Fork(nextForkAt, nextForkAt + FORK_LEN, tier >= 1);
                forks.add(f);
                for (int k = 0; k < 2; k++) {
                    float at = f.start + (k == 0 ? 55f : 120f);
                    corridor(at);
                    gates.add(new Gate(at, roadSpeed(HIGH_ROAD), STAR, f, HIGH_ROAD));
                    gates.add(new Gate(at, roadSpeed(LOW_ROAD), k == 0 ? GEM : HEART, f, LOW_ROAD));
                    if (f.slot) {
                        gates.add(new Gate(at, roadSpeed(SLOT_ROAD), STAR, f, SLOT_ROAD));
                    }
                }
                nextGateAt = f.end + 60f + rng.nextFloat() * 40f;
                nextForkAt = nextGateAt + 420f + rng.nextFloat() * 200f;
                continue;
            }
            float centre = recentSpeed + ((float) profile.typicalSpeed() - recentSpeed) * 0.1f;
            float target = centre + (rng.nextFloat() - 0.5f) * 0.8f;
            target = Math.max(Math.max(minSpeed + 0.3f, low), Math.min(Math.min(maxSpeed - 0.3f, high), target));
            corridor(nextGateAt);
            float cLo = cFloor + 0.3f;
            float cHi = cCeil - 0.3f;
            if (cLo < cHi) {
                target = Math.max(cLo, Math.min(cHi, target));
            }
            ringCount++;
            gates.add(new Gate(nextGateAt, target, ringCount % 6 == 0 ? HEART : GEM, null, -1));
            nextGateAt += 90f + rng.nextFloat() * 60f;
        }
        // Forget rings well behind, so the list does not grow for a whole session.
        while (gates.size() > 12 && gates.get(0).resolved && gates.get(0).at < x - 80f) {
            gates.remove(0);
        }
        while (!forks.isEmpty() && forks.get(0).end < x - 80f) {
            forks.remove(0);
        }
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        if (!started && driving && boat.value() > 0.3f) {
            started = true;
            runStart = sessionMeters;
            // Rings start from the speed actually being rowed, not the profile's typical: on the tablet
            // the first ring sat at 4.0 m/s against a 2.6 m/s row.
            recentSpeed = Math.max(boat.value(), (float) profile.lowSpeed() - 0.3f);
            gates.clear();
            forks.clear();
            ringCount = 0;
            boostMetres = 0;
            nextGateAt = (float) (sessionMeters - runStart) + 80f;
            nextForkAt = nextGateAt + 300f;
            rivalX = -40;
            rivalSpeed = (float) profile.typicalSpeed();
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
            if (page.covers() ? tapRoute(tx, ty) : map.tap(tx, ty)) {
                if (page.covers()) {
                    page.hudNow();
                } else {
                    invalidate();
                }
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

    private void popup(String text, int color, float y) {
        popupText = text;
        popupColor = color;
        popupY = y;
        popupUntil = sessionSeconds + 1.1;
    }

    private void banner(String text, int color) {
        bannerText = text;
        bannerColor = color;
        bannerUntil = sessionSeconds + 2.4;
    }

    private void loseLife(float youX, float youY) {
        lives--;
        streak = 0;
        boostCharges = Math.max(0, boostCharges - 1);
        hurtUntil = sessionSeconds + 1.2;
        page.event("life", lives);
        shake.kick(dp(10f));
        fx.burst(youX, youY, 24, dp(160f), 0.6f, dp(3.5f), 0xFFF0655D, false);
        if (lives <= 0) {
            over = true;
            saveRecords();
        }
    }

    private void saveRecords() {
        bests.recordHighest("canyon.gates", passed);
        bests.recordHighest("canyon.score", score);
        bests.recordHighest("canyon.gold", golds);
    }

    /* ---------- boost ---------- */

    /** Spend every charge at once: thrust, real metres down the canyon and rock immunity. */
    private void fireBoost() {
        if (boostCharges <= 0 || sessionSeconds < boostUntil || !started || over || finished) {
            return;
        }
        float seconds = BOOST_PER_CHARGE * boostCharges;
        boostUntil = sessionSeconds + seconds;
        graceUntil = Math.max(graceUntil, boostUntil);
        scrapeTime = 0f;
        boostCharges = 0;
        boostFullSince = 0;
        shake.kick(dp(6f));
        page.event("boost", seconds);
        banner("BOOST", 0xFFFF8A3D);
    }

    private float boostSpeed() {
        return (float) profile.typicalSpeed() * (tier >= 2 ? 1.5f : 1.1f);
    }

    private boolean boosting() {
        return sessionSeconds < boostUntil;
    }

    /* ---------- drawing ---------- */

    /** A spinning pickup at the heart of a ring. */
    private void drawPickup(Canvas c, float px, float py, int kind, float phase) {
        // 3.27.0: 1.5x, to sit in the wider ring and read from the seat.
        float s = dp(1.5f);
        float spin = Math.max(0.25f, Math.abs((float) Math.cos(sessionSeconds * 2.6 + phase)));
        float bob = (float) Math.sin(sessionSeconds * 3 + phase) * dp(3f);
        py += bob;
        paint.setStyle(Paint.Style.FILL);
        if (kind == GEM) {
            Fx.glow(c, px, py, dp(40f), 0x6635D0BA);
            path.reset();
            path.moveTo(px, py - 13 * s);
            path.lineTo(px + 10 * s * spin, py - 3 * s);
            path.lineTo(px, py + 13 * s);
            path.lineTo(px - 10 * s * spin, py - 3 * s);
            path.close();
            paint.setColor(0xFF4FE3D0);
            c.drawPath(path, paint);
            paint.setColor(0xAAFFFFFF);
            c.drawRect(px - 2 * s * spin, py - 9 * s, px + 2 * s * spin, py - 2 * s, paint);
        } else if (kind == HEART) {
            Fx.glow(c, px, py, dp(40f), 0x66F0655D);
            float r = 6 * s;
            float sx = spin;
            paint.setColor(0xFFF0655D);
            c.drawCircle(px - r * 0.9f * sx, py - r * 0.4f, r, paint);
            c.drawCircle(px + r * 0.9f * sx, py - r * 0.4f, r, paint);
            path.reset();
            path.moveTo(px - r * 1.85f * sx, py - r * 0.1f);
            path.lineTo(px + r * 1.85f * sx, py - r * 0.1f);
            path.lineTo(px, py + r * 2.1f);
            path.close();
            c.drawPath(path, paint);
            paint.setColor(0x88FFFFFF);
            c.drawCircle(px - r * 1.1f * sx, py - r * 0.7f, r * 0.3f, paint);
        } else if (kind == STAR) {
            Fx.glow(c, px, py, dp(48f), 0x77F5C518);
            path.reset();
            float outer = 15 * s;
            float inner = 6.5f * s;
            for (int k = 0; k < 10; k++) {
                double a = -Math.PI / 2 + k * Math.PI / 5;
                float rr = (k % 2 == 0) ? outer : inner;
                float vx = px + (float) Math.cos(a) * rr * spin;
                float vy = py + (float) Math.sin(a) * rr;
                if (k == 0) {
                    path.moveTo(vx, vy);
                } else {
                    path.lineTo(vx, vy);
                }
            }
            path.close();
            paint.setColor(0xFFF5C518);
            c.drawPath(path, paint);
            paint.setColor(0xAAFFFFFF);
            c.drawCircle(px - 3 * s * spin, py - 3 * s, 2.5f * s, paint);
        }
    }

    /**
     * Half of every ring on screen: back halves before the plane, front halves after it.
     *
     * <p>3.27.0: wider rings (the vertical size is still {@code band}, the rule), a glow that
     * breathes faster as you close on it, a beckoning inner ring in the last 40 m, a white flash
     * and an expanding echo on a pass, and a red shudder on a miss. All read from
     * {@link Gate#resolvedAt}, which the rules set at the moment they judge the ring.
     */
    private void drawGates(Canvas c, float w, float youX, float ppm, float band, boolean front) {
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            float gx = youX + (g.at - (float) x) * ppm;
            if (gx < -dp(140f) || gx > w + dp(140f)) {
                continue;
            }
            float gy = skyBottomY - (skyBottomY - skyTopY) * altFor(g.speed);
            float age = (float) (sessionSeconds - g.resolvedAt);
            boolean missed = g.resolved && !g.passed && !g.skipped;
            if (missed && age < 0.6f) {
                // A shudder that dies away.
                gx += (float) Math.sin(age * 70f) * dp(9f) * (1f - age / 0.6f);
            }
            int col = g.skipped ? 0x44FFFFFF
                    : g.resolved ? (g.passed ? ACCENT : BAD)
                    : g.pickup == STAR ? 0xFFFFB02E : 0xFFF5C518;
            float rx = dp(32f);
            float ahead = g.at - (float) x;
            float close = g.resolved ? 0f : clamp01(1f - (ahead - 6f) / 40f);
            if (!front) {
                if (!g.resolved) {
                    float breathe = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * (3.0 + 6.0 * close) + g.at);
                    int a = (int) (0x40 + 0x50 * breathe * (0.4f + 0.6f * close));
                    Fx.glow(c, gx, gy, band * (1.35f + 0.25f * close), (a << 24) | 0xF5C518);
                }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(9f));
                paint.setColor((col & 0x00FFFFFF) | (g.skipped ? 0x22000000 : 0x99000000));
                c.drawArc(gx - rx, gy - band, gx + rx, gy + band, 90, 180, false, paint);
                paint.setStyle(Paint.Style.FILL);
                // The prize sits inside the ring, between its back and front halves.
                if (!g.collected && !g.skipped && g.pickup != NONE) {
                    drawPickup(c, gx, gy, g.pickup, g.at);
                }
            } else {
                if (g.skipped) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(6f));
                    paint.setColor(col);
                    c.drawArc(gx - rx, gy - band, gx + rx, gy + band, -90, 180, false, paint);
                    paint.setStyle(Paint.Style.FILL);
                    continue;
                }
                paint.setStyle(Paint.Style.STROKE);
                // A dark keyline under the ring, so it separates from sunlit rock behind it.
                paint.setStrokeWidth(dp(15f));
                paint.setColor(0x55140A14);
                c.drawArc(gx - rx, gy - band, gx + rx, gy + band, -90, 180, false, paint);
                paint.setStrokeWidth(dp(10f + 3f * close));
                paint.setColor(col);
                c.drawArc(gx - rx, gy - band, gx + rx, gy + band, -90, 180, false, paint);
                paint.setStrokeWidth(dp(3f));
                paint.setColor(0xCCFFFFFF);
                c.drawArc(gx - rx + dp(4f), gy - band + dp(4f), gx + rx - dp(4f), gy + band - dp(4f), -80, 160, false, paint);
                if (close > 0f) {
                    // The last 40 m: a ring of light contracts onto the gate, once a second.
                    float pulse = (float) ((sessionSeconds * 1.4 + g.at) % 1.0);
                    float k = 1.6f - 0.6f * pulse;
                    paint.setStrokeWidth(dp(4f));
                    paint.setColor(((int) (0xB0 * close * (1f - pulse * 0.6f)) << 24) | 0xFFF2B0);
                    c.drawOval(gx - rx * k, gy - band * k, gx + rx * k, gy + band * k, paint);
                }
                if (g.passed && age < 0.5f) {
                    // The pass: a white flash on the ring, and an echo thrown outward.
                    float e = age / 0.5f;
                    float k = 1f + 0.9f * e;
                    paint.setStrokeWidth(dp(12f) * (1f - e) + dp(2f));
                    paint.setColor(((int) (0xFF * (1f - e)) << 24) | 0xFFFFFF);
                    c.drawOval(gx - rx * k * 1.6f, gy - band * k, gx + rx * k * 1.6f, gy + band * k, paint);
                    if (age < 0.12f) {
                        paint.setStyle(Paint.Style.FILL);
                        Fx.glow(c, gx, gy, band * 1.6f, 0xAAFFFFFF);
                    }
                }
                paint.setStyle(Paint.Style.FILL);
                // Pennants top and bottom.
                paint.setColor(col);
                c.drawRect(gx - dp(2f), gy - band - dp(26f), gx + dp(2f), gy - band, paint);
                float flap = (float) Math.sin(sessionSeconds * 6 + g.at) * dp(4f);
                path.reset();
                path.moveTo(gx + dp(2f), gy - band - dp(26f));
                path.lineTo(gx + dp(26f), gy - band - dp(20f) + flap);
                path.lineTo(gx + dp(2f), gy - band - dp(14f));
                path.close();
                c.drawPath(path, paint);
                if (!g.resolved) {
                    bold(c, g.label, gx, gy - band - dp(32f), 11f, TEXT, Paint.Align.CENTER);
                }
            }
        }
    }

    /**
     * The next ring, before it is on screen: a ghost of it pinned to the right edge at its real
     * height, growing as it closes, with its distance and a dotted line to fly along. The rings
     * are 90-150 m apart and the screen shows ~45 m ahead, so without this the rower often had
     * nothing to aim at.
     */
    private void drawRingPreview(Canvas c, float w, float youX, float ppm, float band) {
        Gate next = null;
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (!g.resolved && !g.skipped) {
                next = g;
                break;
            }
        }
        if (next == null || !started || over || finished) {
            return;
        }
        float rightEdge = pivX + (w - pivX) / camZoom;
        float gx = youX + (next.at - (float) x) * ppm;
        // Inboard of the activity's camera button on the right edge; it hands over to the real
        // ring the moment that one comes on screen.
        float ex = rightEdge - dp(96f);
        if (gx < rightEdge + dp(30f)) {
            return;
        }
        float dist = next.at - (float) x;
        float near = clamp01(1f - (dist - 40f) / 160f);
        float gy = skyBottomY - (skyBottomY - skyTopY) * altFor(next.speed);
        float k = 0.45f + 0.4f * near;
        float rx = dp(32f) * k;
        float rb = band * k;
        float breathe = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * (3 + 4 * near));
        Fx.glow(c, ex, gy, rb * 1.5f, ((int) (0x30 + 0x40 * breathe) << 24) | 0xF5C518);
        // A dotted glide path back toward the plane at the ring's height.
        paint.setStyle(Paint.Style.FILL);
        float dot = dp(14f);
        float drift = (float) ((x * ppm) % dot);
        for (int i = 1; i < 26; i++) {
            float dx = ex - rx - i * dot + drift;
            int a = (int) (0x90 * (1f - i / 26f));
            paint.setColor((a << 24) | 0xFFE7A0);
            c.drawCircle(dx, gy, dp(2.6f), paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(6f));
        paint.setColor(next.pickup == STAR ? 0xDDFFB02E : 0xDDF5C518);
        c.drawOval(ex - rx, gy - rb, ex + rx, gy + rb, paint);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(0xAAFFFFFF);
        c.drawOval(ex - rx + dp(4f), gy - rb + dp(4f), ex + rx - dp(4f), gy + rb - dp(4f), paint);
        paint.setStyle(Paint.Style.FILL);
        int key = Math.round(dist);
        if (key != previewKey) {
            previewKey = key;
            previewText = key + " m";
        }
        bold(c, previewText, ex, gy - rb - dp(10f), 14f, 0xFFFFE7A0, Paint.Align.CENTER);
        bold(c, next.label, ex, gy + rb + dp(22f), 11f, TEXT, Paint.Align.CENTER);
    }

    /**
     * The narrowing canyon: a rock roof and a rock floor, following {@link #corridor}, jagged by
     * a hash of world position so the rock stays put as you fly past it.
     * 3.29.0: drawn from world tiles baked by {@link #bakeCorridor} - the same rock, strata and lit
     * edge the live path drew, without a path or a clip mask to rasterise every frame.
     */
    private void drawCorridor(Canvas c, float w, float h, float youX, float ppm, float dusk) {
        float stepPx = dp(36f);
        float stepM = stepPx / ppm;
        double left = x - youX / ppm - stepM;
        double right = x + (w - youX) / ppm + stepM;
        long k0 = (long) Math.floor(left / stepM);
        // The live drawing's own test: a side is drawn once any of its columns is on screen.
        boolean roof = false;
        boolean floor = false;
        for (long k = k0; k * stepM <= right && !(roof && floor); k++) {
            double m = k * stepM;
            corridor(m);
            float jag = ((int) ((k * 2654435761L) >>> 7) & 7) * dp(2f);
            roof |= yOf(cCeil) + jag > 0;
            floor |= yOf(cFloor) - jag < h;
        }
        double s = x * ppm - youX;
        if (roof) {
            drawCorridorSide(c, T_ROOF, s, w, h);
        }
        if (floor) {
            drawCorridorSide(c, T_FLOOR, s, w, h);
        }
    }

    /**
     * One side of the corridor from its tiles. Beyond the join line the rock is solid all the way
     * across, so it is one gradient rect; the tiles carry the jagged edge. Strata are split at the
     * same line: a plain band on the solid side, the band through the rock's mask on the tile side.
     */
    private void drawCorridorSide(Canvas c, int set, double s, float w, float h) {
        TileSet ts = tileSets[set];
        boolean roof = set == T_ROOF;
        float m = dp(40f);
        long i0 = (long) Math.floor((s - m) / TILE_W);
        int n = visibleTiles(set, i0, (long) Math.floor((s + w + m) / TILE_W), 0f);
        float join = roof ? -Float.MAX_VALUE : Float.MAX_VALUE;
        for (int k = 0; k < n; k++) {
            int slot = visSlot[k];
            if (slot >= 0) {
                join = roof ? Math.max(join, ts.top[slot]) : Math.min(join, ts.top[slot] + ts.rows[slot]);
            }
        }
        if (join == Float.MAX_VALUE || join == -Float.MAX_VALUE) {
            return;
        }
        // One row into the tiles, where every tile is solid rock: no seam can show at the join.
        join += roof ? 1f : -1f;
        LinearGradient body = roof ? roofShader : floorShader;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(body);
        if (roof) {
            c.drawRect(-m, -h * 0.5f, w + m, join, paint);
        } else {
            c.drawRect(-m, join, w + m, h * 1.5f, paint);
        }
        paint.setShader(null);
        bmp.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        bmp.setShader(body);
        drawTiles(c, ts, i0, n, s, 0, -Float.MAX_VALUE, Float.MAX_VALUE);
        bmp.setShader(null);
        float from = roof ? 0f : h * 0.5f;
        for (int j = 0; j < 7; j++) {
            float sy = from + h * 0.07f * j + dp(8f);
            float sb = sy + dp(5f + (j % 3) * 4f);
            int col = (j & 1) == 0 ? strataDark : strataLight;
            float solidA = roof ? sy : Math.max(sy, join);
            float solidB = roof ? Math.min(sb, join) : sb;
            float maskA = roof ? Math.max(sy, join) : sy;
            float maskB = roof ? sb : Math.min(sb, join);
            if (solidB > solidA) {
                paint.setColor(col);
                boolean whole = solidA == sy && solidB == sb;
                if (!whole) {
                    c.save();
                    c.clipRect(-m, solidA, w + m, solidB);
                }
                c.drawRect(-m, sy, w + m, sb, paint);
                if (!whole) {
                    c.restore();
                }
            }
            if (maskB > maskA) {
                c.save();
                c.clipRect(-m, maskA, w + m, maskB);
                bmp.setColor(col);
                drawTiles(c, ts, i0, n, s, 0, maskA, maskB);
                c.restore();
            }
        }
        bmp.setColor(roof ? roofRimCol : floorRimCol);
        drawTiles(c, ts, i0, n, s, 1, -Float.MAX_VALUE, Float.MAX_VALUE);
        prefetch(set, i0 + n, 0);
    }

    /** The spire (or the pair of them) that splits a fork, and the road signs at its mouth. */
    private void drawForks(Canvas c, float w, float youX, float ppm, float dusk) {
        double left = x - youX / ppm;
        double right = x + (w - youX) / ppm;
        boolean any = false;
        for (int i = 0; i < forks.size() && !any; i++) {
            Fork f = forks.get(i);
            any = !(f.end < left || f.start > right + 40);
        }
        if (!any) {
            return;
        }
        drawForkTiles(c, w, youX, ppm);
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.end < left || f.start > right + 40) {
                continue;
            }
            if (f.chosen < 0) {
                // Signs at the fork mouth, one per road.
                float sx = youX + (f.start - 6f - (float) x) * ppm;
                corridor(f.start + 60f);
                float upY = yOf(roadSpeed(HIGH_ROAD));
                float lowY = yOf(roadSpeed(LOW_ROAD));
                paint.setColor(0xFF5A3A28);
                c.drawRect(sx - dp(2f), upY, sx + dp(2f), lowY, paint);
                signBoard(c, sx, upY, "HIGH ROAD", "2 STARS  ·  +5 each", 0xFFF5C518);
                signBoard(c, sx, lowY, "LOW ROAD", "easy  ·  gem + heart", ACCENT);
                if (f.slot) {
                    signBoard(c, sx, yOf(roadSpeed(SLOT_ROAD)), "SLOT", "tight  ·  2 stars  ·  +8 each", 0xFFFF8A3D);
                } else {
                    paint.setColor(0xCCF5C518);
                    c.drawCircle(sx, yOf((rockLo[0] + rockHi[0]) / 2f), dp(4f), paint);
                }
            }
        }
    }

    /** The fork spires from their tiles: the floor's lit rock, its strata and its lit edge. */
    private void drawForkTiles(Canvas c, float w, float youX, float ppm) {
        TileSet ts = tileSets[T_FORK];
        double s = x * ppm - youX;
        float m = dp(40f);
        float h = getHeight();
        long i0 = (long) Math.floor((s - m) / TILE_W);
        int n = visibleTiles(T_FORK, i0, (long) Math.floor((s + w + m) / TILE_W), ppm);
        paint.setStyle(Paint.Style.FILL);
        bmp.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        bmp.setShader(floorShader);
        drawTiles(c, ts, i0, n, s, 0, -Float.MAX_VALUE, Float.MAX_VALUE);
        bmp.setShader(null);
        for (int j = 0; j < 7; j++) {
            float sy = skyTopY + h * 0.07f * j + dp(8f);
            float sb = sy + dp(5f + (j % 3) * 4f);
            c.save();
            c.clipRect(-m, sy, w + m, sb);
            bmp.setColor((j & 1) == 0 ? strataDark : strataLight);
            drawTiles(c, ts, i0, n, s, 0, sy, sb);
            c.restore();
        }
        bmp.setColor(floorRimCol);
        drawTiles(c, ts, i0, n, s, 1, -Float.MAX_VALUE, Float.MAX_VALUE);
        int ahead = forkTag(i0 + n, ppm);
        if (ahead != 0) {
            prefetch(T_FORK, i0 + n, ahead);
        }
    }

    private void signBoard(Canvas c, float sx, float sy, String title, String sub, int col) {
        float bw = dp(128f);
        float bh = dp(36f);
        // A soft drop shadow, so the board stands off the rock behind it.
        paint.setColor(0x44000000);
        c.drawRoundRect(sx - bw / 2f + dp(3f), sy - bh / 2f + dp(4f), sx + bw / 2f + dp(3f), sy + bh / 2f + dp(4f),
                dp(5f), dp(5f), paint);
        paint.setColor(0xEE1A1016);
        c.drawRoundRect(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f, dp(5f), dp(5f), paint);
        paint.setColor(0x22FFFFFF);
        c.drawRect(sx - bw / 2f + dp(5f), sy - bh / 2f + dp(1f), sx + bw / 2f - dp(5f), sy - bh / 2f + dp(2f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(col);
        c.drawRoundRect(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f, dp(5f), dp(5f), paint);
        paint.setStyle(Paint.Style.FILL);
        bold(c, title, sx, sy - dp(2f), 12f, col, Paint.Align.CENTER);
        label(c, sub, sx, sy + dp(12f), 8.5f, TEXT, Paint.Align.CENTER);
    }

    /**
     * The timing gates: a lit arch across the canyon every {@link #CHECK_METRES}, carrying the
     * split you have to beat for gold, and the finish arch at the canyon exit.
     */
    private void drawCheckpoints(Canvas c, float w, float h, float youX, float ppm) {
        for (int i = 1; i * CHECK_METRES <= EXIT_METRES; i++) {
            float at = i * CHECK_METRES;
            boolean exit = at >= EXIT_METRES - 0.5f;
            float gx = youX + (at - (float) x) * ppm;
            if (gx < -dp(80f) || gx > w + dp(120f)) {
                continue;
            }
            corridor(at);
            // The curtain runs past the frame, since the camera moves; the posts and the text are
            // kept inside what the camera actually shows.
            float roof = yOf(cCeil);
            float floor = yOf(cFloor);
            float viewTop = (dp(96f) - pivY) / camZoom + pivY + camY;
            float viewBot = (h - dp(90f) - pivY) / camZoom + pivY + camY;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(((exit ? 0xFFFFFFFF : at <= x ? 0x5535D0BA : 0xFFF5C518) & 0x00FFFFFF)
                    | (at <= x ? 0x11000000 : 0x33000000));
            c.drawRect(gx - dp(4f), Math.max(-h * 0.4f, roof), gx + dp(4f), Math.min(h * 1.4f, floor), paint);
            float top = Math.max(viewTop, roof);
            float bot = Math.min(viewBot, floor);
            boolean done = at <= x;
            int col = exit ? 0xFFFFFFFF : done ? 0x5535D0BA : 0xFFF5C518;
            // Posts.
            paint.setColor(col);
            c.drawRect(gx - dp(7f), top, gx + dp(7f), top + dp(16f), paint);
            c.drawRect(gx - dp(7f), bot - dp(16f), gx + dp(7f), bot, paint);
            if (exit) {
                // Chequered finish banner.
                for (int q = 0; q < 10; q++) {
                    paint.setColor((q % 2 == 0) ? 0xFFF2F2EE : 0xFF1B1526);
                    float qy = top + dp(18f) + q * dp(11f);
                    c.drawRect(gx - dp(11f), qy, gx + dp(11f), qy + dp(11f), paint);
                }
                Fx.glow(c, gx, (top + bot) / 2f, dp(120f), 0x55FFFFFF);
                bold(c, "CANYON EXIT", gx, top + dp(10f), 13f, 0xFFFFFFFF, Paint.Align.CENTER);
            } else if (!done) {
                bold(c, CP_LABELS[Math.min(CP_LABELS.length - 1, i)], gx, top + dp(32f), 12f, col, Paint.Align.CENTER);
                label(c, goldSplitText, gx, top + dp(46f), 8.5f, 0xFFFFD36A, Paint.Align.CENTER);
            }
        }
    }

    /**
     * A high-wing plane pointing right. Drawn in its own coordinates and scaled, so it can be the
     * hero of the frame - a shaded, tapered fuselage, a glazed cabin, fixed gear, a spinner.
     *
     * <p>3.27.0, the stroke drives it: {@code pitch} (radians, nose up) comes from the drive,
     * {@code thrustV} brightens the propeller disc, streams prop wash back over the fuselage and
     * lights the exhaust; {@code bankV} rocks the near wing into view as a planform, and the same
     * thrust bends its tip upward under load. Every part is a transform of a few cached shapes.
     */
    private void drawPlane(Canvas c, float px, float py, float speed, float pitch, float thrustV, float bankV,
                           float propA, int body, int trim, float scale, boolean you) {
        float s = dp(1f);
        LinearGradient shade = you ? planeShaderYou : planeShaderRival;
        if (shade == null) {
            // Built once per livery: the colours never change, and the canvas scale moves it.
            shade = new LinearGradient(0, -8.5f * s, 0, 8f * s,
                    new int[] {Daylight.blend(body, 0xFFFFFFFF, 0.5f), body,
                            Daylight.blend(body, 0xFF000000, 0.25f), Daylight.blend(body, 0xFF1A1020, 0.55f)},
                    new float[] {0f, 0.32f, 0.7f, 1f}, Shader.TileMode.CLAMP);
            if (you) {
                planeShaderYou = shade;
            } else {
                planeShaderRival = shade;
            }
        }
        int dark = Daylight.blend(body, 0xFF1A1020, 0.45f);
        c.save();
        c.translate(px, py);
        c.rotate((float) Math.toDegrees(-pitch));
        c.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL);
        // Far-side tailplane, behind the fuselage, its elevator raised on the pull.
        paint.setColor(dark);
        c.drawRoundRect(-45 * s, -3 * s, -27 * s, 1 * s, 2 * s, 2 * s, paint);
        path.rewind();
        path.moveTo(-44 * s, -2 * s);
        path.lineTo(-51 * s, -2.5f * s - thrustV * 4f * s);
        path.lineTo(-51 * s, 0.5f * s - thrustV * 4f * s);
        path.lineTo(-44 * s, 1 * s);
        path.close();
        c.drawPath(path, paint);
        // Fin, with a trim-coloured tip.
        path.rewind();
        path.moveTo(-26 * s, -6 * s);
        path.lineTo(-38 * s, -24 * s);
        path.lineTo(-45 * s, -24 * s);
        path.lineTo(-42 * s, -3 * s);
        path.close();
        paint.setColor(Daylight.blend(body, 0xFF000000, 0.12f));
        c.drawPath(path, paint);
        path.rewind();
        path.moveTo(-35.3f * s, -20 * s);
        path.lineTo(-38 * s, -24 * s);
        path.lineTo(-45 * s, -24 * s);
        path.lineTo(-44.4f * s, -20 * s);
        path.close();
        paint.setColor(trim);
        c.drawPath(path, paint);
        // Fuselage: round nose, tapering to the tail, shaded top to bottom.
        path.rewind();
        path.moveTo(31 * s, 0);
        path.cubicTo(31 * s, -5 * s, 27 * s, -8 * s, 21 * s, -8 * s);
        path.lineTo(-4 * s, -8.5f * s);
        path.lineTo(-42 * s, -4 * s);
        path.lineTo(-44 * s, -1 * s);
        path.lineTo(-40 * s, 2 * s);
        path.lineTo(-4 * s, 8 * s);
        path.lineTo(21 * s, 8 * s);
        path.cubicTo(27 * s, 8 * s, 31 * s, 5 * s, 31 * s, 0);
        path.close();
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(shade);
        c.drawPath(path, paint);
        paint.setShader(null);
        // Cheat line down the side.
        path.rewind();
        path.moveTo(28 * s, -1 * s);
        path.lineTo(-40 * s, -1.8f * s);
        path.lineTo(-40 * s, 0.2f * s);
        path.lineTo(28 * s, 2.4f * s);
        path.close();
        paint.setColor(trim);
        c.drawPath(path, paint);
        // Engine cowling: the nose, a shade darker.
        path.rewind();
        path.moveTo(31 * s, 0);
        path.cubicTo(31 * s, -5 * s, 27 * s, -8 * s, 21 * s, -8 * s);
        path.lineTo(21 * s, 8 * s);
        path.cubicTo(27 * s, 8 * s, 31 * s, 5 * s, 31 * s, 0);
        path.close();
        paint.setColor(0x40000000);
        c.drawPath(path, paint);
        // Exhaust stack under the cowling: it glows on the drive.
        paint.setColor(0xFF2A2530);
        c.drawRoundRect(17 * s, 6.5f * s, 24 * s, 9 * s, 1.2f * s, 1.2f * s, paint);
        if (thrustV > 0.05f) {
            Fx.glow(c, 17 * s, 8 * s, 9 * s, ((int) (0xC0 * thrustV) << 24) | 0xFF9A3D);
        }
        // Cabin glazing with a glint.
        path.rewind();
        path.moveTo(4 * s, -8.3f * s);
        path.lineTo(15 * s, -8.1f * s);
        path.lineTo(20 * s, -2.5f * s);
        path.lineTo(4 * s, -2.5f * s);
        path.close();
        paint.setColor(0xFF27445E);
        c.drawPath(path, paint);
        if (you) {
            // The pilot, leaning back on the pull.
            paint.setColor(0xFF1A2A3A);
            c.drawCircle((10.5f - thrustV * 1.2f) * s, -5.6f * s, 2.2f * s, paint);
        }
        path.rewind();
        path.moveTo(6 * s, -7.6f * s);
        path.lineTo(9.5f * s, -7.5f * s);
        path.lineTo(7.5f * s, -3.4f * s);
        path.lineTo(5 * s, -3.4f * s);
        path.close();
        paint.setColor(0x99FFFFFF);
        c.drawPath(path, paint);
        paint.setColor(dark);
        c.drawRect(11 * s, -8.2f * s, 12.2f * s, -2.5f * s, paint);
        // High wing, edge-on: lit leading edge on top, shadowed underside.
        paint.setColor(Daylight.blend(body, 0xFF000000, 0.06f));
        c.drawRoundRect(-14 * s, -13.5f * s, 16 * s, -8 * s, 3 * s, 3 * s, paint);
        paint.setColor(0x99FFFFFF);
        c.drawRect(-12 * s, -13.5f * s, 14 * s, -12.3f * s, paint);
        paint.setColor(0x38000000);
        c.drawRect(-13 * s, -9.8f * s, 15 * s, -8 * s, paint);
        // Strut and fixed gear.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(1.4f * s);
        paint.setColor(dark);
        c.drawLine(4 * s, -9 * s, -3 * s, 5 * s, paint);
        paint.setStrokeWidth(2 * s);
        c.drawLine(12 * s, 7 * s, 15 * s, 14 * s, paint);
        // Rim light along the top of the fuselage.
        paint.setStrokeWidth(1.2f * s);
        paint.setColor(0x99FFFFFF);
        c.drawLine(20 * s, -7.4f * s, -4 * s, -7.9f * s, paint);
        c.drawLine(-4 * s, -7.9f * s, -40 * s, -3.6f * s, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1E1A22);
        c.drawCircle(15 * s, 16 * s, 3.6f * s, paint);
        c.drawCircle(-40 * s, 3.8f * s, 1.6f * s, paint);
        paint.setColor(0xFFB8B8C0);
        c.drawCircle(15 * s, 16 * s, 1.3f * s, paint);
        // The near wing, seen as the plane rocks toward you: its tip swings down with the bank and
        // springs up under the load of the drive. Top surface when it drops, underside when it rises.
        float tipY = 30f * bankV - 9f * thrustV;
        if (Math.abs(tipY) > 1.5f) {
            float root = -10.5f;
            float tip = root + tipY;
            float sweep = 3f + 2f * thrustV;
            path.rewind();
            path.moveTo(16 * s, root * s);
            path.lineTo(-14 * s, root * s);
            path.lineTo((-9 + sweep) * s, tip * s);
            path.quadTo((1 + sweep) * s, (tip + (tipY > 0 ? 1.5f : -1.5f)) * s, (11 + sweep) * s, tip * s);
            path.close();
            // Cool grey on top so it separates from the white fuselage it crosses; dark underneath.
            paint.setColor(tipY > 0 ? Daylight.blend(body, 0xFF8C9CB0, 0.32f) : Daylight.blend(body, 0xFF1A1020, 0.42f));
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f * s);
            paint.setColor((dark & 0x00FFFFFF) | 0x99000000);
            c.drawPath(path, paint);
            // Aileron line and a trim stripe at the tip.
            paint.setStrokeWidth(1.6f * s);
            paint.setColor(trim);
            c.drawLine((-9 + sweep) * s, tip * s, (11 + sweep) * s, tip * s, paint);
            paint.setStrokeWidth(0.8f * s);
            paint.setColor(0x55000000);
            float mid = root + tipY * 0.55f;
            c.drawLine((-11.5f + sweep * 0.55f) * s, mid * s, (-2 + sweep * 0.55f) * s, mid * s, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        // Propeller: a disc that brightens with thrust, three ghost positions of the blades, a hot
        // rim on the drive, and the spinner.
        float disc = 21f;
        paint.setColor(((int) (0x22 + 0x55 * thrustV) << 24) | 0xFFFFFF);
        c.drawOval(33f * s, -disc * s, 37f * s, disc * s, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.6f * s);
        for (int k = 0; k < 3; k++) {
            float a = propA - k * 0.35f;
            float b = (float) Math.cos(a) * disc;
            paint.setColor(((int) ((0xB0 - k * 0x38) * (0.55f + 0.45f * thrustV)) << 24) | 0xE8E8F0);
            c.drawLine(35 * s, -b * s, 35 * s, b * s, paint);
        }
        if (thrustV > 0.05f) {
            paint.setStrokeWidth(1.6f * s);
            paint.setColor(((int) (0xCC * thrustV) << 24) | 0xFFFFFF);
            c.drawOval(32.5f * s, -(disc + 1) * s, 37.5f * s, (disc + 1) * s, paint);
            if (you) {
                // Prop wash: dashes streaming back over and under the fuselage while you pull.
                for (int i = 0; i < 5; i++) {
                    float ph = (float) ((sessionSeconds * 2.6 + i * 0.21) % 1.0);
                    float yy = i == 0 ? -17f : i == 1 ? 12f : i == 2 ? -21f : i == 3 ? 17f : -15f;
                    float x0 = 30f - ph * 90f;
                    paint.setStrokeWidth((2.2f - ph) * s);
                    paint.setColor(((int) (0xD0 * thrustV * (1f - ph)) << 24) | 0xFFFFFF);
                    c.drawLine(x0 * s, yy * s, (x0 - 16f - 14f * thrustV) * s, (yy + ph * 2f) * s, paint);
                }
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        path.rewind();
        path.moveTo(31 * s, -3.6f * s);
        path.quadTo(38.5f * s, -1.4f * s, 38.5f * s, 0);
        path.quadTo(38.5f * s, 1.4f * s, 31 * s, 3.6f * s);
        path.close();
        paint.setColor(0xFF3A3F4A);
        c.drawPath(path, paint);
        paint.setColor(0x88FFFFFF);
        c.drawCircle(34 * s, -1.5f * s, 0.9f * s, paint);
        c.restore();
    }

    /** Logical x of a point on the plane, given in its own units (before pitch and scale). */
    private float planePtX(float px, float ux, float uy, float pitch, float scale) {
        float cs = (float) Math.cos(-pitch);
        float sn = (float) Math.sin(-pitch);
        return px + (ux * cs - uy * sn) * scale * dp(1f);
    }

    /** Logical y of a point on the plane, given in its own units (before pitch and scale). */
    private float planePtY(float py, float ux, float uy, float pitch, float scale) {
        float cs = (float) Math.cos(-pitch);
        float sn = (float) Math.sin(-pitch);
        return py + (ux * sn + uy * cs) * scale * dp(1f);
    }

    /** The surface under screen x: the canyon floor, a fork spire, or the near rock, whichever is highest. */
    private float groundAt(float sx, float sy, float h, float ppm) {
        corridor(x);
        float rock = nearWallY(sx, h, ppm);
        if (rock <= sy) {
            // A pillar standing taller than the plane is behind it: the ground under the plane is
            // the canyon floor in front of that pillar.
            rock = h * NEAR_VALLEY + sceneShift;
        }
        float ground = Math.min(yOf(cFloor), rock);
        for (int i = 0; i < rockCount; i++) {
            float top = yOf(rockHi[i]);
            if (top > sy && top < ground) {
                ground = top;
            }
        }
        return Math.min(ground, h * 1.05f);
    }

    /**
     * The plane's shadow on whatever is under it, sharper and darker the lower you fly, and thrown
     * left because the sun is high on the right. When you are low the ground rushes: streaks along
     * the surface under you. Drawing only: nothing here is read by the rock or ring tests.
     */
    private void drawPlaneShadow(Canvas c, float h, float youX, float youY, float ppm) {
        float ground = groundAt(youX, youY, h, ppm);
        float dist = ground - youY;
        if (dist < dp(26f)) {
            return;
        }
        float near = clamp01(1f - dist / (h * 0.75f));
        float sw = dp(52f) * YOU_SCALE * (1.3f - 0.45f * near);
        float sh = sw * 0.1f;
        float sx = youX - dist * 0.18f;
        ground = groundAt(sx, youY, h, ppm);
        int a = (int) (26 + 90 * near);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(((a / 2) << 24) | 0x1A0810);
        c.drawOval(sx - sw * 1.2f, ground - sh * 1.5f, sx + sw * 1.2f, ground + sh * 1.5f, paint);
        paint.setColor((a << 24) | 0x1A0810);
        c.drawOval(sx - sw * 0.8f, ground - sh, sx + sw * 0.8f, ground + sh, paint);
        // Ground rush: within ~a quarter screen of the rock, skimming streaks under the plane.
        float rush = clamp01(1f - dist / (h * 0.35f));
        if (rush > 0.05f && started && !over && !finished) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            float spanR = dp(520f);
            double run = x * ppm * 1.25;
            for (int i = 0; i < 10; i++) {
                int hs = hash(i, 211);
                float gx = youX + dp(220f) - (float) ((run + (hs % 997)) % spanR);
                float gy = groundAt(gx, youY, h, ppm) - dp(3f + (hs >>> 10 & 7));
                if (gy < youY + dp(20f)) {
                    continue;
                }
                float len = dp(24f + (hs >>> 4 & 31)) * (0.6f + rush);
                paint.setStrokeWidth(dp(2f + rush * 2f));
                paint.setColor(((int) (0xA0 * rush) << 24) | 0xFFE2B8);
                c.drawLine(gx, gy, gx + len, gy, paint);
            }
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /**
     * The smoke trail: puffs laid behind the tail as you fly, so it records your path - it swells
     * on every drive, thins through the recovery, and its waves are your strokes, one per crest.
     */
    private void drawTrail(Canvas c, float youX, float ppm, float tailX, float tailY, float tailW, boolean boostNow) {
        if (trailCount == 0) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float px = tailX;
        float py = tailY;
        float pw = tailW;
        boolean pb = boostNow;
        for (int pass = 0; pass < 2; pass++) {
            px = tailX;
            py = tailY;
            pw = tailW;
            pb = boostNow;
            for (int k = 0; k < trailCount; k++) {
                int i = (trailHead - 1 - k + TRAIL) % TRAIL;
                float qx = youX + (trailM[i] - (float) x) * ppm;
                float qy = trailY[i];
                float age = (float) (sessionSeconds - trailT[i]);
                float life = clamp01(1f - age / 2.8f);
                if (life <= 0f) {
                    break;
                }
                // Puffs spread as they age.
                float width = trailW[i] * (1f + age * 0.9f);
                if (pass == 0) {
                    paint.setStrokeWidth((width + pw) * 0.5f);
                    int col = trailBoost[i] || pb ? 0xFFB050 : 0xFFFFFF;
                    paint.setColor(((int) (0x70 * life) << 24) | col);
                } else {
                    paint.setStrokeWidth(Math.max(dp(1.5f), (width + pw) * 0.18f));
                    int col = trailBoost[i] || pb ? 0xFFE8A0 : 0xFFFFFF;
                    paint.setColor(((int) (0xB8 * life * life) << 24) | col);
                }
                c.drawLine(px, py, qx, qy, paint);
                px = qx;
                py = qy;
                pw = width;
                pb = trailBoost[i];
            }
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * The rival: its own plane in the canyon when it is on screen, an edge chevron with the gap
     * when it is not, and a speech bubble whenever it has something to say.
     */
    private void drawRival(Canvas c, float w, float youX, float ppm) {
        if (!started) {
            // It has not left the line yet; an edge chevron reading "40 m" before the rower has
            // taken a stroke is just noise.
            return;
        }
        float rx = youX + (float) (rivalX - x) * ppm;
        float ry = skyBottomY - (skyBottomY - skyTopY) * rivalAlt;
        boolean onScreen = rx > -dp(60f) && rx < w + dp(60f);
        if (onScreen) {
            Fx.glow(c, rx, ry, dp(58f), 0x44FF6FA8);
            // Contrail, from its tail.
            float tail = dp(44f) * RIVAL_SCALE;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(dp(6f));
            paint.setColor(0x66FF9ABF);
            c.drawLine(rx - tail, ry, rx - tail - rivalSpeed * dp(40f), ry + dp(3f), paint);
            paint.setStrokeWidth(dp(2f));
            paint.setColor(0x55FFFFFF);
            c.drawLine(rx - tail, ry - dp(1f), rx - tail - rivalSpeed * dp(28f), ry + dp(1f), paint);
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStyle(Paint.Style.FILL);
            // Its own rhythm: it is not on your stroke, so it gets a steady free-running cycle.
            float rcyc = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 2.6);
            float rclimb = (float) Math.sin(sessionSeconds * 2.6 - 0.8) * 0.08f;
            drawPlane(c, rx, ry - rcyc * dp(8f), rivalSpeed, rclimb + rcyc * 0.1f, rcyc,
                    0.3f + 0.15f * (float) Math.sin(sessionSeconds * 0.7), (float) (sessionSeconds * 70.0),
                    0xFFE8557F, 0xFF2A1220, RIVAL_SCALE, false);
        } else {
            // Off screen: a chevron on the edge it went out of, with the gap.
            boolean ahead = rivalX > x;
            // Pinned to the edges the camera actually shows, which move in when it zooms.
            float leftEdge = pivX - pivX / camZoom;
            float rightEdge = pivX + (w - pivX) / camZoom;
            float ex = ahead ? rightEdge - dp(80f) : leftEdge + dp(30f);
            float ey = Math.max(skyTopY + dp(30f), Math.min(skyBottomY - dp(30f), ry));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFE8557F);
            path.reset();
            float dir = ahead ? 1f : -1f;
            path.moveTo(ex + dir * dp(16f), ey);
            path.lineTo(ex - dir * dp(10f), ey - dp(13f));
            path.lineTo(ex - dir * dp(10f), ey + dp(13f));
            path.close();
            c.drawPath(path, paint);
            long gap = Math.round(Math.abs(rivalX - x));
            if (gap != chevronKey) {
                chevronKey = gap;
                chevronText = gap + " m";
            }
            bold(c, chevronText, ex, ey + dp(30f), 11f, 0xFFE8557F, Paint.Align.CENTER);
        }
        if (sessionSeconds < rivalTauntUntil) {
            float bx = onScreen ? rx : (rivalX > x ? pivX + (w - pivX) / camZoom - dp(200f)
                    : pivX - pivX / camZoom + dp(160f));
            float by = onScreen ? ry - dp(74f) : skyTopY + dp(70f);
            // Measured at the size it is drawn (textDp), and popped in by scale - never faded.
            textPaint.setTextSize(dp(textDp(11f)));
            float tw = textPaint.measureText(rivalTaunt) + dp(26f);
            if (rivalTauntUntil != tauntSeenUntil) {
                tauntSeenUntil = rivalTauntUntil;
                tauntShownAt = sessionSeconds;
            }
            float age = (float) (sessionSeconds - tauntShownAt);
            float pop = 1f + 0.3f * Math.max(0f, 1f - age / 0.3f);
            c.save();
            c.scale(pop, pop, bx, by + dp(19f));
            paint.setColor(0xFF1A1016);
            c.drawRoundRect(bx - tw / 2f, by - dp(18f), bx + tw / 2f, by + dp(10f), dp(12f), dp(12f), paint);
            path.reset();
            path.moveTo(bx - dp(7f), by + dp(9f));
            path.lineTo(bx + dp(5f), by + dp(9f));
            path.lineTo(bx - dp(1f), by + dp(21f));
            path.close();
            c.drawPath(path, paint);
            bold(c, rivalTaunt, bx, by + dp(2f), 11f, 0xFFFF9ABF, Paint.Align.CENTER);
            c.restore();
        }
    }

    /** Where the boost meter is, for its drawing and for the tap that spends it. */
    private void placeBoostMeter(float h) {
        if (page.covers()) {
            // Read, and hit, from a rowing seat: the words over it are part of the button.
            boostHitX = dp(16f);
            boostHitY = h - dp(82f);
            boostHitW = dp(262f);
            boostHitH = dp(66f);
            return;
        }
        boostHitX = dp(16f);
        boostHitY = h - dp(66f);
        boostHitW = dp(168f);
        boostHitH = dp(16f);
    }

    /** The boost meter: charges you earned, and what happens when you spend them. */
    private void drawBoostMeter(Canvas c, float w, float h) {
        placeBoostMeter(h);
        float bw = boostHitW;
        float bh = onPage ? dp(28f) : boostHitH;
        float bx = boostHitX;
        float by = boostHitY + boostHitH - bh;
        panel(c, bx - dp(8f), by - dp(onPage ? 36f : 16f), bx + bw + dp(8f), by + bh + dp(8f));
        float cell = (bw - dp(4f) * (boostCapacity - 1)) / boostCapacity;
        boolean burning = boosting();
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
        if (burning) {
            float left = (float) ((boostUntil - sessionSeconds) / (BOOST_PER_CHARGE * boostCapacity));
            float fill = bw * Math.max(0f, Math.min(1f, left));
            paint.setColor(0xFFFFD36A);
            c.drawRoundRect(bx, by, bx + fill, by + bh, dp(4f), dp(4f), paint);
            paint.setColor(0x66FFFFFF);
            c.drawRoundRect(bx + dp(1.5f), by + dp(1.5f), bx + Math.max(dp(3f), fill - dp(1.5f)), by + bh * 0.48f,
                    dp(3f), dp(3f), paint);
        }
        String hint = burning ? "BOOSTING" : boostCharges > 0 ? "TAP TO BOOST" : "CLEAN RINGS CHARGE IT";
        label(c, hint, bx, by - dp(onPage ? 11f : 4f), onPage ? SMALL : 8.5f, burning ? 0xFFFFD36A : boostCharges > 0 ? 0xFFFF8A3D
                : onPage ? 0xFFA8B5C8 : FAINT, Paint.Align.LEFT);
    }

    /**
     * A HUD panel in the app's family: rounded, a vertical gradient, a hairline border and a 1px
     * lighter top edge. The gradient is cached by the panel's rows, which do not move.
     */
    private void panel(Canvas c, float l, float t, float r, float b) {
        if (panelShader == null || panelTop != t || panelBottom != b) {
            panelTop = t;
            panelBottom = b;
            panelShader = new LinearGradient(0, t, 0, b, 0xE8182232, 0xE80A0F17, Shader.TileMode.CLAMP);
        }
        float rad = dp(8f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(panelShader);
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

    /** Sun (sinking with the route), stars at dusk, drifting clouds and a flock of birds. */
    private void drawSkyLife(Canvas c, float w, float h, float ppm, float t) {
        float stars = Daylight.stars(t);
        if (stars > 0f) {
            for (int i = 0; i < 40; i++) {
                float sx = ((i * 7919) % 1000) / 1000f * w;
                float sy = ((i * 104729) % 1000) / 1000f * h * 0.5f;
                float tw = 0.6f + 0.4f * (float) Math.sin(sessionSeconds * 2 + i);
                paint.setColor(((int) (stars * tw * 220) << 24) | 0xFFFFFF);
                c.drawCircle(sx, sy, dp(1.1f + (i % 3) * 0.5f), paint);
            }
        }
        float sunX = w * 0.78f;
        float sunY = h * (0.2f + 0.52f * Daylight.sunDrop(t));
        float sunR = dp(40f + 10f * Math.min(1f, t));
        int sun = Daylight.sun(t);
        // A wide soft bloom and a tight hot one, then the disc with a paler core.
        Fx.glow(c, sunX, sunY, dp(230f), (sun & 0x00FFFFFF) | 0x50000000);
        Fx.glow(c, sunX, sunY, dp(105f), (sun & 0x00FFFFFF) | 0x90000000);
        paint.setColor(sun);
        c.drawCircle(sunX, sunY, sunR, paint);
        paint.setColor(Daylight.blend(sun, 0xFFFFFFFF, 0.55f));
        c.drawCircle(sunX, sunY, sunR * 0.72f, paint);
        // Clouds: a shaded flat base under lit lobes, and a sun-side highlight on the crown. Opaque,
        // so the overlapping lobes do not stack into seams.
        int top = Daylight.top(t);
        int cloud = Daylight.blend(0xFFFFFFFF, 0xFFFF9A7A, Math.min(1f, t));
        int lit = Daylight.blend(Daylight.blend(cloud, top, 0.1f), top, stars * 0.6f);
        int under = Daylight.blend(Daylight.blend(cloud, top, 0.42f), top, stars * 0.6f);
        int crown = Daylight.blend(lit, Daylight.blend(sun, 0xFFFFFFFF, 0.6f), 0.6f);
        cam(c, 0.1f, 0.06f, 0f);
        for (int i = 0; i < 6; i++) {
            float span = w + dp(400f);
            float cx = (float) (((i * 377 + 90) - x * ppm * (0.05 + i * 0.02)) % span);
            if (cx < -dp(200f)) {
                cx += span;
            }
            float cy = h * (0.12f + (i % 3) * 0.1f);
            float sc = (0.7f + (i % 3) * 0.25f) * dp(1f);
            paint.setColor(under);
            c.drawOval(cx - 72 * sc, cy - 6 * sc, cx + 72 * sc, cy + 14 * sc, paint);
            paint.setColor(lit);
            c.drawOval(cx - 62 * sc, cy - 12 * sc, cx + 62 * sc, cy + 5 * sc, paint);
            c.drawCircle(cx - 34 * sc, cy - 10 * sc, 16 * sc, paint);
            c.drawCircle(cx + 2 * sc, cy - 16 * sc, 22 * sc, paint);
            c.drawCircle(cx + 36 * sc, cy - 8 * sc, 14 * sc, paint);
            paint.setColor(crown);
            c.drawCircle(cx + 9 * sc, cy - 26 * sc, 9 * sc, paint);
            c.drawCircle(cx + 40 * sc, cy - 14 * sc, 6 * sc, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(0xCC2A1A2A);
        float flockX = (float) (w - ((x * ppm * 0.3 + sessionSeconds * dp(30f)) % (w + dp(300f))));
        for (int b = 0; b < 5; b++) {
            float bx = flockX + b * dp(26f);
            float by = h * 0.28f + (b % 2) * dp(12f) + (float) Math.sin(sessionSeconds * 1.3 + b) * dp(4f);
            float flap = (float) Math.sin(sessionSeconds * 9 + b) * dp(5f);
            c.drawLine(bx - dp(9f), by - flap, bx, by, paint);
            c.drawLine(bx, by, bx + dp(9f), by - flap, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        c.restore();
    }

    /**
     * Push a camera for one layer: {@code fy} of the vertical follow and {@code fz} of the zoom, so
     * far layers move less than near ones and the depth holds. Pair with {@code c.restore()}.
     * Purely a transform at draw time: every rule works in the unmoved frame. {@code fs} is the
     * share of {@link #sceneShift} the layer takes: 1 for the near rock, less for far layers so the
     * sky stays open, 0 for the rings, rock and planes.
     */
    private void cam(Canvas c, float fy, float fz, float fs) {
        c.save();
        float z = 1f + (camZoom - 1f) * fz;
        c.translate(pivX, pivY);
        c.scale(z, z);
        c.translate(-pivX, -pivY - camY * fy + sceneShift * fs);
    }

    private static int land(int col, float dusk) {
        return Daylight.blend(col, 0xFF140A18, dusk);
    }

    /**
     * The scenery's light for one step of the day: haze, the lit gradient of every rock layer and
     * their flat colours. Called only when the quantised daylight changes, a few dozen times a run.
     * One light for the whole scene - the sun, high on the right - so every sunlit face is the
     * right-hand, down-sloping one and every shadow is violet.
     */
    private void buildLight(float h, float t) {
        float dusk = Daylight.shade(t);
        int hz = Daylight.horizon(t);
        int sun = Daylight.sun(t);
        Shader.TileMode clamp = Shader.TileMode.CLAMP;
        hazeFar = new LinearGradient(0, h * 0.46f, 0, h * 0.74f, hz & 0x00FFFFFF,
                (hz & 0x00FFFFFF) | 0x88000000, clamp);
        hazeNear = new LinearGradient(0, h * 0.58f, 0, h * 0.95f, hz & 0x00FFFFFF,
                (hz & 0x00FFFFFF) | 0x50000000, clamp);
        rangeCol = land(Daylight.blend(0xFFA0605A, hz, 0.58f), dusk);
        farShadowCol = land(Daylight.blend(0xFF6E3442, hz, 0.42f), dusk);
        int farLit = land(Daylight.blend(Daylight.blend(0xFFCC7448, sun, 0.25f), hz, 0.34f), dusk);
        farLitShader = new LinearGradient(0, h * 0.55f, 0, h * 0.98f, farLit, farShadowCol, clamp);
        int mesaTop = land(Daylight.blend(Daylight.blend(0xFFD8783E, sun, 0.3f), hz, 0.18f), dusk);
        int mesaMid = land(Daylight.blend(0xFFB04A30, hz, 0.2f), dusk);
        int mesaBase = land(Daylight.blend(0xFF6A2E3C, hz, 0.38f), dusk);
        mesaShader = new LinearGradient(0, h * 0.44f, 0, h, new int[] {mesaTop, mesaMid, mesaBase},
                new float[] {0f, 0.45f, 1f}, clamp);
        mesaShadowCol = land(Daylight.blend(0xFF55305A, hz, 0.22f), dusk);
        mesaHiCol = land(Daylight.blend(0xFFFFB878, sun, 0.35f), dusk);
        // Shadow faces still catch light bounced off the sunlit rock, most of all near the top.
        nearShadowShader = new LinearGradient(0, h * 0.45f, 0, h, land(Daylight.blend(0xFF6E3044, hz, 0.12f), dusk),
                land(0xFF2A1220, dusk), clamp);
        int nearLit = land(Daylight.blend(0xFFB8582E, sun, 0.2f), dusk);
        nearLitShader = new LinearGradient(0, h * 0.45f, 0, h, nearLit, land(0xFF4A2026, dusk), clamp);
        nearRimCol = (((int) (0xAA * (1f - dusk))) << 24) | (Daylight.blend(0xFFFFC890, sun, 0.3f) & 0x00FFFFFF);
        roofShader = new LinearGradient(0, 0, 0, h * 0.55f, land(0xFF1E0E18, dusk), land(0xFF5E2E34, dusk), clamp);
        floorShader = new LinearGradient(0, h * 0.35f, 0, h, land(0xFF9A4E34, dusk), land(0xFF26121A, dusk), clamp);
        floorRimCol = land(Daylight.blend(0xFFF0A060, sun, 0.3f), dusk);
        roofRimCol = land(0xFFB0604A, dusk);
        strataDark = 0x2A200814;
        strataLight = (((int) (0x1C * (1f - dusk))) << 24) | 0xFFE0B0;
        // 3.27.0 layers: the far wall's lit faces fade into its shadow, the mid layer sits between
        // the far haze and the near rock, the river reflects the sky, the foreground is near-black.
        farRidgeLit = new LinearGradient(0, h * 0.46f, 0, h * 0.72f, farLit, farLit & 0x00FFFFFF, clamp);
        midShadowCol = land(Daylight.blend(0xFF7A3A48, hz, 0.3f), dusk);
        int midLit = land(Daylight.blend(Daylight.blend(0xFFD27A48, sun, 0.28f), hz, 0.2f), dusk);
        midLitShader = new LinearGradient(0, h * 0.54f, 0, h * 0.8f, midLit, midLit & 0x00FFFFFF, clamp);
        foreCol = land(0xFF2A121C, Math.min(1f, dusk + 0.35f));
        riverCol = Daylight.blend(Daylight.blend(hz, Daylight.top(t), 0.45f), 0xFF140A18, dusk * 0.6f);
        riverGlint = Daylight.blend(sun, 0xFFFFFFFF, 0.55f);
    }

    /** A full-width haze band: everything drawn before it recedes into the horizon colour. */
    private void drawHaze(Canvas c, float w, float h, LinearGradient haze, float from) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(haze);
        c.drawRect(-dp(20f), from, w + dp(20f), h * 1.5f, paint);
        paint.setShader(null);
    }

    /* ---------- scenery (3.27.0): six layers, each its own speed, none of them a repeating saw ---------- */

    /** Scroll factors: the share of the plane's ground speed each layer moves at. */
    private static final float F_RANGE = 0.07f;
    private static final float F_FAR = 0.16f;
    private static final float F_MID = 0.32f;
    private static final float F_MESA = 0.5f;
    private static final float F_NEAR = 0.8f;
    private static final float F_FORE = 1.45f;
    /** The near rock's floor and height, shared by its drawing and the shadow that lands on it. */
    private static final float NEAR_VALLEY = 0.92f;
    private static final float NEAR_AMP = 0.36f;

    private static final int SH_MESA = 0;
    private static final int SH_BUTTE = 1;
    private static final int SH_SPIRES = 2;
    private static final int SH_HOODOO = 3;
    private static final int SH_RIDGE = 4;
    private static final int SH_LOW = 5;
    private static final int SH_ARCH = 6;
    private static final int SH_KNOLL = 7;
    private static final int SH_BOULDER = 8;
    private static final int SH_BOULDERS = 9;
    private static final int SH_GAP = 10;
    private static final int SH_LEDGE = 11;
    /** Silhouettes on a unit segment: x across, y as a share of the segment's height. */
    private static final float[][] SHAPE_X = {
            {0f, 0.10f, 0.16f, 0.62f, 0.70f, 1f},
            {0f, 0.28f, 0.34f, 0.37f, 0.55f, 0.58f, 0.64f, 1f},
            {0f, 0.18f, 0.27f, 0.31f, 0.36f, 0.45f, 0.50f, 0.56f, 1f},
            {0f, 0.12f, 0.17f, 0.22f, 0.30f, 0.36f, 0.41f, 0.50f, 0.56f, 0.62f, 0.72f, 1f},
            {0f, 0.35f, 0.48f, 0.56f, 0.82f, 1f},
            {0f, 0.45f, 1f},
            {0f, 0.08f, 0.12f, 0.88f, 0.92f, 1f},
            {0f, 0.25f, 0.45f, 0.65f, 1f},
            {0f, 0.04f, 0.14f, 0.3f, 0.5f, 0.7f, 0.86f, 0.96f, 1f},
            {0f, 0.03f, 0.1f, 0.22f, 0.34f, 0.42f, 0.5f, 0.6f, 0.72f, 0.82f, 0.92f, 1f},
            {0f, 1f},
            {0f, 0.06f, 0.1f, 0.5f, 0.56f, 0.62f, 0.95f, 1f},
    };
    private static final float[][] SHAPE_Y = {
            {0f, 0.18f, 1f, 1f, 0.22f, 0f},
            {0f, 0.12f, 1.05f, 1.12f, 1.12f, 1.05f, 0.12f, 0f},
            {0f, 0.3f, 1.25f, 0.55f, 0.6f, 0.95f, 0.4f, 0.25f, 0f},
            {0f, 0.45f, 0.58f, 0.42f, 0.78f, 0.84f, 0.52f, 0.66f, 0.70f, 0.38f, 0.22f, 0f},
            {0f, 0.72f, 0.78f, 0.66f, 0.2f, 0f},
            {0f, 0.1f, 0f},
            {0f, 0.2f, 0.95f, 0.95f, 0.2f, 0f},
            {0f, 0.35f, 0.42f, 0.28f, 0f},
            {0f, 0.2f, 0.32f, 0.4f, 0.42f, 0.38f, 0.28f, 0.16f, 0f},
            {0f, 0.14f, 0.24f, 0.3f, 0.26f, 0.14f, 0.2f, 0.34f, 0.38f, 0.32f, 0.18f, 0f},
            {0f, 0f},
            {0f, 0.5f, 0.62f, 0.62f, 0.4f, 0.42f, 0.42f, 0f},
    };
    private static final int[] FAR_KINDS = {SH_MESA, SH_BUTTE, SH_RIDGE, SH_LOW, SH_SPIRES, SH_MESA, SH_KNOLL};
    private static final int[] MID_KINDS = {SH_BUTTE, SH_ARCH, SH_LOW, SH_MESA, SH_HOODOO, SH_KNOLL, SH_LOW, SH_SPIRES};
    private static final int[] NEAR_KINDS = {SH_HOODOO, SH_SPIRES, SH_BOULDER, SH_RIDGE, SH_GAP, SH_LEDGE,
            SH_BOULDERS, SH_KNOLL, SH_BUTTE, SH_LOW, SH_RIDGE, SH_BOULDER};
    private static final int[] FORE_KINDS = {SH_GAP, SH_BOULDER, SH_LOW, SH_SPIRES, SH_BOULDERS, SH_GAP, SH_KNOLL,
            SH_HOODOO, SH_GAP, SH_BOULDER, SH_LEDGE, SH_GAP};

    /** A well-mixed hash of a segment index, so no layer ever repeats a pattern. */
    private static int hash(long n, int salt) {
        long z = n * 0x9E3779B97F4A7C15L + salt * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return (int) (z ^ (z >>> 31)) & 0x7FFFFFFF;
    }

    /**
     * One scenery layer's paths: segments of mixed silhouettes (mesas, buttes, needles, hoodoos,
     * ridges, arches, saddles) chosen by a hash of their world index. The body goes into
     * {@link #ridgeBody}, every face that looks right toward the sun into {@link #ridgeLit} as a
     * strip, and the sun-facing edges into {@link #ridgeRim}. {@code scroll} is the world pixel at
     * x = 0 and {@code span} how far right to build. 3.29.0: only ever drawn into a tile bake
     * ({@link #bakeRidge}); the screen draws the baked tiles.
     */
    private boolean buildRidge(double scroll, float span, float step, float valley, float amp, float bottom,
                               int salt, int[] kinds, boolean lit) {
        double segs = Math.floor(scroll / step);
        float off = (float) (scroll - segs * step);
        long base = (long) segs;
        int n = 0;
        ridgeBody.rewind();
        ridgeRim.rewind();
        ridgeLit.rewind();
        for (int k = -1; k * step - off <= span + step && n < ptX.length - 16; k++) {
            long seg = base + k;
            int hs = hash(seg, salt);
            int kind = kinds[hs % kinds.length];
            float a = amp * shapeHeight(hs);
            float cell = k * step - off;
            float sspan = step * shapeSpan(hs, kind);
            float x0 = cell + (step - sspan) * shapeOffset(hs);
            float[] sx = SHAPE_X[kind];
            float[] sy = SHAPE_Y[kind];
            // Flat valley from the cell's edge to where its shape starts, so spacing varies.
            if (n == 0) {
                ptX[n] = cell;
                ptY[n] = valley;
                n++;
            }
            for (int i = 0; i < sx.length; i++) {
                ptX[n] = x0 + sx[i] * sspan;
                ptY[n] = valley - sy[i] * a;
                n++;
            }
            if (kind == SH_ARCH) {
                // The opening, cut by the even-odd fill: you see the far canyon through it.
                float l = x0 + 0.3f * sspan;
                float r = x0 + 0.72f * sspan;
                float top = valley - a * 0.62f;
                float foot = valley + dp(3f);
                float shoulder = (r - l) * 0.35f;
                ridgeBody.moveTo(l, foot);
                ridgeBody.lineTo(l, top + shoulder);
                ridgeBody.quadTo(l, top, (l + r) / 2f, top);
                ridgeBody.quadTo(r, top, r, top + shoulder);
                ridgeBody.lineTo(r, foot);
                ridgeBody.close();
            }
        }
        if (n < 2) {
            return false;
        }
        ridgeBody.moveTo(ptX[0], bottom);
        for (int i = 0; i < n; i++) {
            ridgeBody.lineTo(ptX[i], ptY[i]);
        }
        ridgeBody.lineTo(ptX[n - 1], bottom);
        ridgeBody.close();
        for (int i = 0; i + 1 < n; i++) {
            float dx = ptX[i + 1] - ptX[i];
            float dy = ptY[i + 1] - ptY[i];
            if (dx <= 0.5f) {
                continue;
            }
            if (lit && dy > dp(3f)) {
                ridgeLit.moveTo(ptX[i], ptY[i]);
                ridgeLit.lineTo(ptX[i + 1], ptY[i + 1]);
                ridgeLit.lineTo(ptX[i + 1], bottom);
                ridgeLit.lineTo(ptX[i], bottom);
                ridgeLit.close();
            }
            // The rim catches the sun on tops and right-facing slopes, not on the shadowed climbs.
            if (dy >= -dx * 0.35f && (ptY[i] < valley - 1f || ptY[i + 1] < valley - 1f)) {
                ridgeRim.moveTo(ptX[i], ptY[i]);
                ridgeRim.lineTo(ptX[i + 1], ptY[i + 1]);
            }
        }
        return true;
    }

    /** A segment's height as a share of its layer's: from a low lump to the full height. */
    private static float shapeHeight(int hs) {
        return 0.38f + 0.62f * ((hs >>> 12) & 0xFF) / 255f;
    }

    /** How much of its cell a shape takes: arches and mesas stay wide, the rest vary a lot. */
    private static float shapeSpan(int hs, int kind) {
        float r = ((hs >>> 20) & 0xFF) / 255f;
        return kind == SH_ARCH || kind == SH_MESA ? 0.85f + 0.15f * r : 0.42f + 0.58f * r;
    }

    /** Where in its cell a shape sits, 0 left to 1 right. */
    private static float shapeOffset(int hs) {
        return ((hs >>> 4) & 0xFF) / 255f;
    }

    /** Height of a {@link #ridge} layer at screen x, from the same hash: where a shadow lands. */
    private float ridgeY(double scroll, float step, float valley, float amp, int salt, int[] kinds, float sx) {
        double u = scroll + sx;
        long seg = (long) Math.floor(u / step);
        int hs = hash(seg, salt);
        int kind = kinds[hs % kinds.length];
        float a = amp * shapeHeight(hs);
        float span = shapeSpan(hs, kind);
        float f = (float) ((u - seg * (double) step) / step);
        f = (f - (1f - span) * shapeOffset(hs)) / span;
        if (f <= 0f || f >= 1f) {
            return valley;
        }
        float[] X = SHAPE_X[kind];
        float[] Y = SHAPE_Y[kind];
        for (int i = 0; i + 1 < X.length; i++) {
            if (f <= X[i + 1]) {
                float t = (f - X[i]) / Math.max(1e-4f, X[i + 1] - X[i]);
                return valley - (Y[i] + (Y[i + 1] - Y[i]) * t) * a;
            }
        }
        return valley;
    }

    /** Screen y of the near rock at {@code sx}: where the plane's shadow and the dust land. */
    private float nearWallY(float sx, float h, float ppm) {
        return ridgeY(x * ppm * F_NEAR, dp(150f), h * NEAR_VALLEY, h * NEAR_AMP, 37, NEAR_KINDS, sx) + sceneShift;
    }

    /* ---------- 3.29.0: the rock baked into world tiles, so the GPU draws textures, not paths ---------- */

    /*
     * On the tablet's GPU every large antialiased path that is not convex is rasterised on the CPU
     * and uploaded as a texture, every frame, and so is every clipPath mask. Each rock layer was
     * four such paths plus a clip, the corridor two more each side, the mesas six: FLY ran at
     * 17 fps with 2 ms of render(). But every rock silhouette is a pure function of where it is in
     * the world (a hash of the segment index), so it is drawn once into alpha-only tiles anchored to
     * the world, 512 px wide, and each frame draws those tiles with the layer's colour or gradient
     * (an alpha bitmap takes the paint's shader). Nothing repeats: a tile holds exactly the rock the
     * live path drew at that place. Light is applied at draw time, so the day moving toward dusk
     * never rebakes anything. Tiles are pooled per layer, least recently used goes first, and at most
     * one tile ahead of the view is baked per frame before it is needed.
     */
    private static final int TILE_W = 512;
    /** Real neighbouring rock on each side of a tile, so filtering at a seam blends true pixels. */
    private static final int TILE_PAD = 2;
    private static final int TILE_BW = TILE_W + 2 * TILE_PAD;
    private static final int T_RANGE = 0;
    private static final int T_FAR = 1;
    private static final int T_MID = 2;
    private static final int T_NEAR = 3;
    private static final int T_FORE = 4;
    private static final int T_ROOF = 5;
    private static final int T_FLOOR = 6;
    private static final int T_FORK = 7;

    /** A pool of baked tiles for one layer: alpha masks plus where each sits. */
    private static final class TileSet {
        final Bitmap[][] masks;
        final long[] index;
        final int[] tag;
        final long[] used;
        /** Layer y of each tile's first row, and how many rows it holds. */
        final float[] top;
        final int[] rows;
        final int bh;

        TileSet(int count, int maskCount, int bh) {
            this.bh = bh;
            masks = new Bitmap[count][maskCount];
            index = new long[count];
            tag = new int[count];
            used = new long[count];
            top = new float[count];
            rows = new int[count];
            for (int i = 0; i < count; i++) {
                index[i] = Long.MIN_VALUE;
                used[i] = -1;
                for (int m = 0; m < maskCount; m++) {
                    masks[i][m] = Bitmap.createBitmap(TILE_BW, bh, Bitmap.Config.ALPHA_8);
                }
            }
        }

        void invalidate() {
            for (int i = 0; i < index.length; i++) {
                index[i] = Long.MIN_VALUE;
                used[i] = -1;
            }
        }
    }

    private final TileSet[] tileSets = new TileSet[8];
    private int sceneryW;
    private int sceneryH;
    /** Bumped by onStart: the corridor and the forks depend on this run's profile and forks. */
    private int runGen;
    private int corridorGen = -1;
    /** How far past its own lowest roof (highest floor) a corridor tile reaches: see ensureCorridor. */
    private float corridorR;
    private long frameNo;
    private int bakeBudget;
    private final int[] visSlot = new int[16];
    private final int[] visTag = new int[16];
    private final Canvas bake = new Canvas();
    private final Paint bakePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Draws the baked tiles: filtered, never antialiased, so tiles meet edge to edge with no seam. */
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect tileSrc = new Rect();
    private final RectF tileDst = new RectF();
    private final double[] forkM = new double[64];
    /* The pillar layer, recorded and then drawn pass by pass as convex pieces. */
    private static final int MAX_COLS = 96;
    private final float[] colL = new float[MAX_COLS];
    private final float[] colR = new float[MAX_COLS];
    private final float[] colTop = new float[MAX_COLS];
    private final float[] colFoot = new float[MAX_COLS];
    private final float[] colSl = new float[MAX_COLS];
    private final float[] colSr = new float[MAX_COLS];
    private final float[] colNotch = new float[MAX_COLS];
    private final int[] colSeed = new int[MAX_COLS];
    private int colCount;
    private static final int MAX_CAPS = 32;
    private final float[] capX = new float[MAX_CAPS];
    private final float[] capBase = new float[MAX_CAPS];
    private final float[] capW = new float[MAX_CAPS];
    private final float[] capH = new float[MAX_CAPS];
    private int capCount;
    private final float[] crackPts = new float[MAX_COLS * 2 * 4 * 4];
    /* One rock layer's shape, as its live drawing had it: set by ridgeSpec. */
    private float specStep;
    private float specValley;
    private float specAmp;
    private float specBottom;
    private float specRimW;
    private int specSalt;
    private int[] specKinds;
    private boolean specLit;

    private void ridgeSpec(int layer, float h) {
        specLit = layer == T_FAR || layer == T_MID || layer == T_NEAR;
        switch (layer) {
            case T_RANGE:
                specStep = dp(170f);
                specValley = h * 0.62f;
                specAmp = 0f;
                specBottom = h * 1.5f;
                specRimW = 0f;
                specSalt = 5;
                specKinds = null;
                break;
            case T_FAR:
                specStep = dp(150f);
                specValley = h * 0.68f;
                specAmp = h * 0.2f;
                specBottom = h * 1.5f;
                specRimW = dp(1.5f);
                specSalt = 11;
                specKinds = FAR_KINDS;
                break;
            case T_MID:
                specStep = dp(190f);
                specValley = h * 0.78f;
                specAmp = h * 0.24f;
                specBottom = h * 1.5f;
                specRimW = dp(2f);
                specSalt = 23;
                specKinds = MID_KINDS;
                break;
            case T_NEAR:
                specStep = dp(150f);
                specValley = h * NEAR_VALLEY;
                specAmp = h * NEAR_AMP;
                specBottom = h * 1.5f;
                specRimW = dp(2.5f);
                specSalt = 37;
                specKinds = NEAR_KINDS;
                break;
            default:
                specStep = dp(230f);
                specValley = h * 0.98f;
                specAmp = h * 0.2f;
                specBottom = h * 1.6f;
                specRimW = dp(2f);
                specSalt = 53;
                specKinds = FORE_KINDS;
                break;
        }
    }

    /**
     * Makes the tile pools for this view size (once; again only if the size changes). Each rock
     * layer's band runs from above its tallest possible peak (and rim) to just past its valley -
     * or to where its lit gradient has faded out - and everything below the band is solid rock,
     * drawn as one rect.
     */
    private void ensureScenery(float w, float h) {
        int iw = (int) w;
        int ih = (int) h;
        if (iw == sceneryW && ih == sceneryH && tileSets[T_RANGE] != null) {
            return;
        }
        sceneryW = iw;
        sceneryH = ih;
        corridorGen = -1;
        // Every tile a view can touch (an interval of w + 80 px crosses at most ceil(...) + 1 of
        // them), plus the one being baked ahead.
        int count = (int) Math.ceil((w + 2f * dp(40f)) / TILE_W) + 2;
        for (int layer = T_RANGE; layer <= T_FORE; layer++) {
            ridgeSpec(layer, h);
            float top;
            float bottom;
            if (layer == T_RANGE) {
                top = h * 0.47f - 3f;
                bottom = specValley + 3f;
            } else {
                // SHAPE_Y peaks at 1.25 (the needles); shapeHeight is at most 1.
                top = specValley - 1.25f * specAmp - specRimW - 3f;
                bottom = specValley + dp(6f);
                if (layer == T_FAR) {
                    bottom = Math.max(bottom, h * 0.72f + 2f);   // farRidgeLit has faded out
                } else if (layer == T_MID) {
                    bottom = Math.max(bottom, h * 0.8f + 2f);    // midLitShader has faded out
                }
            }
            top = (float) Math.floor(top);
            int rows = (int) Math.ceil(bottom - top);
            int masks = layer == T_RANGE ? 1 : specLit ? 3 : 2;
            TileSet ts = new TileSet(count, masks, rows);
            for (int i = 0; i < count; i++) {
                ts.top[i] = top;
                ts.rows[i] = rows;
            }
            tileSets[layer] = ts;
        }
        // The spires: the widest fork (a slot, both spires) spans 0.374 of the sky's speed range,
        // which is 0.76 h tall, plus the jag and the trend across a tile.
        tileSets[T_FORK] = new TileSet(count, 2, (int) Math.ceil(0.4f * (h * 0.76f)) + (int) dp(48f));
        tileSets[T_ROOF] = null;
        tileSets[T_FLOOR] = null;
    }

    /**
     * The corridor tiles for this run. The roof and floor trend runs in a straight line across the
     * narrowing, so its steepest slope is known: a tile reaches {@link #corridorR} past its own
     * extreme, which is more than the trend moves across everything on screen, so every visible
     * tile overlaps one common join line with solid rock on the far side of it.
     */
    private void ensureCorridor(float w, float ppm) {
        if (corridorGen == runGen && tileSets[T_ROOF] != null) {
            return;
        }
        corridorGen = runGen;
        float roofRun = Math.abs(yOf(maxSpeed + 0.6f) - yOf((float) profile.highSpeed() + 0.3f));
        float floorRun = Math.abs(yOf(minSpeed - 0.6f) - yOf((float) profile.lowSpeed() - 0.3f));
        float slope = Math.max(roofRun, floorRun) / (NARROW_SPAN * ppm);
        corridorR = dp(24f) + (float) Math.ceil(slope * (w + 4f * TILE_W));
        float margin = dp(64f) + dp(36f);
        int need = (int) Math.ceil(corridorR + dp(14f) + slope * (TILE_BW + 2f * margin) + 12f);
        int count = tileSets[T_FORE].index.length;
        if (tileSets[T_ROOF] == null || tileSets[T_ROOF].bh < need) {
            tileSets[T_ROOF] = new TileSet(count, 2, need + 16);
            tileSets[T_FLOOR] = new TileSet(count, 2, need + 16);
        } else {
            tileSets[T_ROOF].invalidate();
            tileSets[T_FLOOR].invalidate();
        }
        tileSets[T_FORK].invalidate();
    }

    /** Lets the tiles go when the game leaves the screen; they are made again if it comes back. */
    @Override
    protected void onStop() {
        page.close();
        for (int i = 0; i < tileSets.length; i++) {
            tileSets[i] = null;
        }
        sceneryW = 0;
        sceneryH = 0;
        corridorGen = -1;
    }

    /** The slot holding tile {@code idx} of a set, or -1. Marks it used this frame. */
    private int findTile(TileSet ts, long idx, int tag) {
        for (int i = 0; i < ts.index.length; i++) {
            if (ts.index[i] == idx && ts.tag[i] == tag) {
                ts.used[i] = frameNo;
                return i;
            }
        }
        return -1;
    }

    /** Bakes tile {@code idx} into the least recently used slot not drawn this frame. */
    private int bakeTile(int set, long idx, int tag) {
        TileSet ts = tileSets[set];
        int victim = -1;
        long oldest = Long.MAX_VALUE;
        for (int i = 0; i < ts.index.length; i++) {
            if (ts.used[i] != frameNo && ts.used[i] < oldest) {
                oldest = ts.used[i];
                victim = i;
            }
        }
        if (victim < 0) {
            return -1;
        }
        ts.index[victim] = idx;
        ts.tag[victim] = tag;
        ts.used[victim] = frameNo;
        Bitmap[] masks = ts.masks[victim];
        // eraseColor also marks the pixels changed, so the GPU copy is replaced on the next frame.
        for (int m = 0; m < masks.length; m++) {
            masks[m].eraseColor(0);
        }
        bakePaint.setStyle(Paint.Style.FILL);
        bakePaint.setColor(0xFFFFFFFF);
        if (set <= T_FORE) {
            bakeRidge(set, victim, idx);
        } else if (set == T_FORK) {
            bakeForks(victim, idx);
        } else {
            bakeCorridor(set, victim, idx);
        }
        return victim;
    }

    /** Looks up the visible tiles of a set into {@link #visSlot}, baking any that are missing. */
    private int visibleTiles(int set, long i0, long i1, float forkPpm) {
        TileSet ts = tileSets[set];
        int n = (int) Math.max(0, Math.min(visSlot.length, i1 - i0 + 1));
        // Hits first, so a bake never evicts a tile this frame is about to draw.
        for (int k = 0; k < n; k++) {
            int tag = set == T_FORK ? forkTag(i0 + k, forkPpm) : 0;
            visTag[k] = tag;
            visSlot[k] = set == T_FORK && tag == 0 ? -2 : findTile(ts, i0 + k, tag);
        }
        for (int k = 0; k < n; k++) {
            if (visSlot[k] == -1) {
                visSlot[k] = bakeTile(set, i0 + k, visTag[k]);
            }
        }
        return n;
    }

    /** Bakes the next tile ahead before it is needed, at most one bake a frame across every layer. */
    private void prefetch(int set, long idx, int tag) {
        if (bakeBudget > 0 && findTile(tileSets[set], idx, tag) < 0) {
            bakeBudget--;
            bakeTile(set, idx, tag);
        }
    }

    /**
     * Draws mask {@code mask} of the visible tiles in place: each tile exactly 512 px wide, edge to
     * edge. Tiles whose rows miss [{@code yA}, {@code yB}] are skipped.
     */
    private void drawTiles(Canvas c, TileSet ts, long i0, int n, double scroll, int mask, float yA, float yB) {
        for (int k = 0; k < n; k++) {
            int slot = visSlot[k];
            if (slot < 0 || ts.rows[slot] <= 0) {
                continue;
            }
            float top = ts.top[slot];
            float bottom = top + ts.rows[slot];
            if (bottom <= yA || top >= yB) {
                continue;
            }
            // Both edges from the same expression, so neighbouring tiles share them exactly.
            float x0 = (float) ((i0 + k) * (double) TILE_W - scroll);
            float x1 = (float) ((i0 + k + 1) * (double) TILE_W - scroll);
            tileSrc.set(TILE_PAD, 0, TILE_PAD + TILE_W, ts.rows[slot]);
            tileDst.set(x0, top, x1, bottom);
            c.drawBitmap(ts.masks[slot][mask], tileSrc, tileDst, bmp);
        }
    }

    /** Paints a ridge tile's masks: body, lit faces (if the layer has them) and rim. */
    private void bakeRidge(int layer, int slot, long idx) {
        TileSet ts = tileSets[layer];
        float h = sceneryH;
        ridgeSpec(layer, h);
        float top = ts.top[slot];
        double scroll = idx * (double) TILE_W - TILE_PAD;
        if (layer == T_RANGE) {
            buildRange(scroll, TILE_BW, h);
            bakeInto(ts.masks[slot][0], path, top);
            return;
        }
        if (!buildRidge(scroll, TILE_BW, specStep, specValley, specAmp, top + ts.bh + dp(8f), specSalt,
                specKinds, specLit)) {
            return;
        }
        bakeInto(ts.masks[slot][0], ridgeBody, top);
        int rim = 1;
        if (specLit) {
            bakeInto(ts.masks[slot][1], ridgeLit, top);
            rim = 2;
        }
        bakePaint.setStyle(Paint.Style.STROKE);
        bakePaint.setStrokeCap(Paint.Cap.ROUND);
        bakePaint.setStrokeWidth(specRimW);
        bakeInto(ts.masks[slot][rim], ridgeRim, top);
        bakePaint.setStrokeCap(Paint.Cap.BUTT);
        bakePaint.setStyle(Paint.Style.FILL);
    }

    private void bakeInto(Bitmap b, Path p, float top) {
        bake.setBitmap(b);
        bake.translate(0f, -top);
        bake.drawPath(p, bakePaint);
        bake.setBitmap(null);
    }

    /**
     * Paints a corridor tile: the rock polygon from the same columns and jag the live drawing used,
     * and its lit edge - a wide soft stroke and a narrow bright one, clipped to the rock so only
     * their inner halves show - into one mask that the rim colour paints. Over an opaque rim colour
     * that is exactly the two strokes the live drawing made.
     */
    private void bakeCorridor(int set, int slot, long idx) {
        TileSet ts = tileSets[set];
        boolean roof = set == T_ROOF;
        float ppm = sceneryW / 60f;
        float stepPx = dp(36f);
        float stepM = stepPx / ppm;
        float margin = dp(64f) + stepPx;
        double u0 = idx * (double) TILE_W - TILE_PAD;
        long kA = (long) Math.floor((u0 - margin) / stepPx);
        long kB = (long) Math.ceil((u0 + TILE_BW + margin) / stepPx);
        float lo = Float.MAX_VALUE;
        float hi = -Float.MAX_VALUE;
        float elo = Float.MAX_VALUE;
        float ehi = -Float.MAX_VALUE;
        for (long k = kA; k <= kB; k++) {
            double m = k * stepM;
            corridor(m);
            float trend = yOf(roof ? cCeil : cFloor);
            float jag = ((int) ((k * 2654435761L) >>> 7) & 7) * dp(2f);
            float py = roof ? trend + jag : trend - jag;
            lo = Math.min(lo, trend);
            hi = Math.max(hi, trend);
            elo = Math.min(elo, py);
            ehi = Math.max(ehi, py);
        }
        float top;
        float bottom;
        if (roof) {
            top = (float) Math.floor(lo - corridorR);
            bottom = (float) Math.ceil(ehi) + 3f;
        } else {
            top = (float) Math.floor(elo) - 3f;
            bottom = (float) Math.ceil(hi + corridorR);
        }
        int rows = (int) Math.min(ts.bh, bottom - top);
        ts.top[slot] = top;
        ts.rows[slot] = rows;
        // Closed well outside the bitmap, so neither the closing edges nor their strokes reach it.
        float edge = roof ? -dp(400f) : ts.bh + dp(400f);
        path.rewind();
        float lastX = 0f;
        for (long k = kA; k <= kB; k++) {
            double m = k * stepM;
            corridor(m);
            float jag = ((int) ((k * 2654435761L) >>> 7) & 7) * dp(2f);
            float py = roof ? yOf(cCeil) + jag : yOf(cFloor) - jag;
            float px = (float) (m * ppm - u0);
            if (k == kA) {
                path.moveTo(px, edge);
            }
            path.lineTo(px, py - top);
            lastX = px;
        }
        path.lineTo(lastX, edge);
        path.close();
        bakeRock(ts.masks[slot]);
    }

    /** Body and lit edge of a rock polygon in {@link #path}, in tile coordinates. */
    private void bakeRock(Bitmap[] masks) {
        bakeInto(masks[0], path, 0f);
        bake.setBitmap(masks[1]);
        bake.clipPath(path);
        bakePaint.setStyle(Paint.Style.STROKE);
        bakePaint.setStrokeJoin(Paint.Join.ROUND);
        bakePaint.setStrokeWidth(dp(16f));
        bakePaint.setColor(0x66FFFFFF);
        bake.drawPath(path, bakePaint);
        bakePaint.setStrokeWidth(dp(5f));
        bakePaint.setColor(0xFFFFFFFF);
        bake.drawPath(path, bakePaint);
        bakePaint.setStrokeJoin(Paint.Join.MITER);
        bakePaint.setStyle(Paint.Style.FILL);
        bake.setBitmap(null);
    }

    /** Which forks a fork tile holds, as a tag (0: none), so a tile is rebaked if that changes. */
    private int forkTag(long idx, float ppm) {
        double u0 = idx * (double) TILE_W - TILE_PAD;
        double mA = (u0 - dp(64f)) / ppm - 3.0;
        double mB = (u0 + TILE_BW + dp(64f)) / ppm + 3.0;
        int tag = 0;
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.end >= mA && f.start <= mB) {
                tag = tag * 31 + 1 + (int) (f.start * 4f) + (f.slot ? 7 : 0);
            }
        }
        return tag;
    }

    /**
     * A fork's sample points across a tile: the 3 m world grid the live drawing snapped to, plus the
     * fork's exact start so its tip is where the fork begins. Into {@link #forkM}; returns how many.
     */
    private int forkSamples(Fork f, double mA, double mB) {
        double gA = Math.floor(mA / 3.0) * 3.0;
        double gB = Math.ceil(mB / 3.0) * 3.0;
        int n = 0;
        if (f.start >= gA && f.start <= gB) {
            forkM[n++] = f.start;
        }
        double end = Math.min(gB, f.end) + 0.001;
        for (double m = Math.max(gA, Math.floor(f.start / 3.0) * 3.0 + 3.0); m <= end && n < forkM.length; m += 3.0) {
            forkM[n++] = m;
        }
        return n;
    }

    /** Paints a fork tile: every spire crossing it, body and lit edge, as the live drawing shaped them. */
    private void bakeForks(int slot, long idx) {
        TileSet ts = tileSets[T_FORK];
        float ppm = sceneryW / 60f;
        double u0 = idx * (double) TILE_W - TILE_PAD;
        double mA = (u0 - dp(64f)) / ppm;
        double mB = (u0 + TILE_BW + dp(64f)) / ppm;
        float lo = Float.MAX_VALUE;
        float hi = -Float.MAX_VALUE;
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.end < mA - 3.0 || f.start > mB + 3.0) {
                continue;
            }
            int n = forkSamples(f, mA, mB);
            for (int q = 0; q < n; q++) {
                double m = forkM[q];
                corridor(m);
                long g = Math.round(m / 3.0);
                for (int band = 0; band < rockCount; band++) {
                    lo = Math.min(lo, yOf(rockHi[band]) - (((int) ((g * 40503L) >>> 3) & 3) * dp(2f)));
                    hi = Math.max(hi, yOf(rockLo[band]) + (((int) ((g * 7919L) >>> 3) & 3) * dp(2f)));
                }
            }
        }
        if (lo > hi) {
            ts.rows[slot] = 0;
            return;
        }
        float top = (float) Math.floor(lo) - 3f;
        int rows = (int) Math.min(ts.bh, Math.ceil(hi) + 3f - top);
        ts.top[slot] = top;
        ts.rows[slot] = rows;
        path.rewind();
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.end < mA - 3.0 || f.start > mB + 3.0) {
                continue;
            }
            int n = forkSamples(f, mA, mB);
            if (n < 2) {
                continue;
            }
            for (int band = 0; band < (f.slot ? 2 : 1); band++) {
                // Top edge forward, bottom edge back - the live drawing's outline.
                for (int q = 0; q < n; q++) {
                    double m = forkM[q];
                    corridor(m);
                    long g = Math.round(m / 3.0);
                    float px = (float) (m * ppm - u0);
                    float py = yOf(rockHi[band]) - (((int) ((g * 40503L) >>> 3) & 3) * dp(2f)) - top;
                    if (q == 0) {
                        path.moveTo(px, py);
                    } else {
                        path.lineTo(px, py);
                    }
                }
                for (int q = n - 1; q >= 0; q--) {
                    double m = forkM[q];
                    corridor(m);
                    long g = Math.round(m / 3.0);
                    path.lineTo((float) (m * ppm - u0),
                            yOf(rockLo[band]) + (((int) ((g * 7919L) >>> 3) & 3) * dp(2f)) - top);
                }
                path.close();
            }
        }
        bakeRock(ts.masks[slot]);
    }

    /**
     * Draws one rock layer from its tiles, in the live drawing's order: body (the solid rock under
     * the band as one rect), lit faces, strata (near only), rim.
     */
    private void drawRidgeLayer(Canvas c, int layer, double scroll, float w, float h, LinearGradient body,
                                int bodyCol, LinearGradient lit, int rimCol) {
        TileSet ts = tileSets[layer];
        ridgeSpec(layer, h);
        float m = dp(40f);
        long i0 = (long) Math.floor((scroll - m) / TILE_W);
        int n = visibleTiles(layer, i0, (long) Math.floor((scroll + w + m) / TILE_W), 0f);
        float bandBottom = ts.top[0] + ts.bh;
        paint.setStyle(Paint.Style.FILL);
        tint(paint, body, bodyCol);
        // One row into the band, where the rock is solid everywhere.
        c.drawRect(-m, bandBottom - 1f, w + m, specBottom, paint);
        paint.setShader(null);
        tint(bmp, body, bodyCol);
        drawTiles(c, ts, i0, n, scroll, 0, -Float.MAX_VALUE, Float.MAX_VALUE);
        int rimMask = 1;
        if (specLit) {
            rimMask = 2;
            tint(bmp, lit, 0);
            drawTiles(c, ts, i0, n, scroll, 1, -Float.MAX_VALUE, Float.MAX_VALUE);
            if (layer == T_NEAR) {
                // The near rock's lit gradient never fades, so its lit faces run on down as vertical
                // stripes: the band's last row, stretched to the bottom of the layer.
                for (int k = 0; k < n; k++) {
                    int slot = visSlot[k];
                    if (slot < 0) {
                        continue;
                    }
                    float x0 = (float) ((i0 + k) * (double) TILE_W - scroll);
                    float x1 = (float) ((i0 + k + 1) * (double) TILE_W - scroll);
                    tileSrc.set(TILE_PAD, ts.bh - 1, TILE_PAD + TILE_W, ts.bh);
                    tileDst.set(x0, bandBottom, x1, specBottom);
                    c.drawBitmap(ts.masks[slot][1], tileSrc, tileDst, bmp);
                }
            }
        }
        bmp.setShader(null);
        if (layer == T_NEAR) {
            // Strata, clipped to the rock: through the body mask inside the band, plain below it.
            for (int j = 0; j < 6; j++) {
                float sy = specValley - specAmp * 1.1f + j * specAmp * 0.32f;
                float sb = sy + dp(5f + (j % 3) * 4f);
                int col = (j & 1) == 0 ? strataDark : strataLight;
                if (sy < bandBottom) {
                    c.save();
                    c.clipRect(-dp(20f), sy, w + dp(20f), Math.min(sb, bandBottom));
                    bmp.setColor(col);
                    drawTiles(c, ts, i0, n, scroll, 0, -Float.MAX_VALUE, Float.MAX_VALUE);
                    c.restore();
                }
                if (sb > bandBottom) {
                    paint.setColor(col);
                    boolean split = sy < bandBottom;
                    if (split) {
                        c.save();
                        c.clipRect(-dp(20f), bandBottom, w + dp(20f), sb);
                    }
                    c.drawRect(-dp(20f), sy, w + dp(20f), sb, paint);
                    if (split) {
                        c.restore();
                    }
                }
            }
        }
        if (specRimW > 0f) {
            bmp.setColor(rimCol);
            drawTiles(c, ts, i0, n, scroll, rimMask, -Float.MAX_VALUE, Float.MAX_VALUE);
        }
        prefetch(layer, i0 + n, 0);
    }

    private static void tint(Paint p, LinearGradient shader, int col) {
        if (shader != null) {
            p.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
            p.setShader(shader);
        } else {
            p.setShader(null);
            p.setColor(col);
        }
    }

    /** The farthest layer's outline: a low range of buttes. World-anchored, from {@code scroll}. */
    private void buildRange(double scroll, float span, float h) {
        float step = dp(170f);
        double segs = Math.floor(scroll / step);
        float off = (float) (scroll - segs * step);
        long base = (long) segs;
        float valley = h * 0.62f;
        float bottom = h * 1.5f;
        path.rewind();
        path.moveTo(-off - step, bottom);
        path.lineTo(-off - step, valley);
        float end = -off;
        for (int n = -1; n * step - off <= span + step; n++) {
            float px = n * step - off;
            int seed = hash(base + n, 5);
            float top = h * (0.47f + (seed & 3) * 0.022f);
            path.lineTo(px + step * 0.16f, top + dp(7f));
            path.lineTo(px + step * 0.22f, top);
            path.lineTo(px + step * 0.58f, top);
            path.lineTo(px + step * 0.66f, top + dp(9f));
            path.lineTo(px + step * 0.84f, valley);
            path.lineTo(px + step, valley);
            end = px + step;
        }
        path.lineTo(end, bottom);
        path.close();
    }

    /** The farthest layer: a low range of buttes, mostly haze. */
    private void drawRange(Canvas c, float w, float h, float ppm) {
        drawRidgeLayer(c, T_RANGE, x * ppm * F_RANGE, w, h, null, rangeCol, null, 0);
    }

    /** The far wall: buttes and needles, hazy, at a sixth of your speed. */
    private void drawFar(Canvas c, float w, float h, float ppm) {
        drawRidgeLayer(c, T_FAR, x * ppm * F_FAR, w, h, null, farShadowCol, farRidgeLit,
                (nearRimCol & 0x00FFFFFF) | ((nearRimCol >>> 25) << 24));
    }

    /**
     * The middle distance, the layer that was missing: buttes, an arch you can see through,
     * hoodoos, and the river on the canyon floor at their feet, glinting as it flows.
     */
    private void drawMid(Canvas c, float w, float h, float ppm) {
        float valley = h * 0.78f;
        double scroll = x * ppm * F_MID;
        drawRidgeLayer(c, T_MID, scroll, w, h, null, midShadowCol, midLitShader, nearRimCol);
        // The river: sky reflected in a ribbon of water, with sun glints drifting downstream.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55200814);
        c.drawRect(-dp(20f), valley - dp(4f), w + dp(20f), valley - dp(1f), paint);
        paint.setColor(riverCol);
        c.drawRect(-dp(20f), valley - dp(1f), w + dp(20f), valley + dp(9f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        double flow = scroll + sessionSeconds * dp(22f);
        float span = w + dp(60f);
        for (int i = 0; i < 26; i++) {
            int hs = hash(i, 71);
            float len = dp(8f + (hs & 15) * 1.3f);
            float gx = (float) (((hs >>> 4) % 1000) / 1000.0 * span - flow % span);
            if (gx < -dp(40f)) {
                gx += span;
            }
            float tw = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * (3.0 + (hs & 7) * 0.4) + i);
            paint.setStrokeWidth(dp(2f));
            paint.setColor(((int) (0x30 + 0xB0 * tw) << 24) | (riverGlint & 0x00FFFFFF));
            float gy = valley + dp(1.5f + ((hs >>> 9) & 3) * 1.8f);
            c.drawLine(gx, gy, gx + len, gy, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** The near rock you fly over: hoodoos, needles, ledges, with strata - the shadow lands here. */
    private void drawNear(Canvas c, float w, float h, float ppm) {
        float valley = h * NEAR_VALLEY;
        drawRidgeLayer(c, T_NEAR, x * ppm * F_NEAR, w, h, nearShadowShader, 0, nearLitShader, nearRimCol);
        // The canyon floor in front of the near rock: rows of sun-flecked scrub and stones that
        // move faster the nearer they are, from the rock's pace toward the foreground's - the
        // floor rushes past in perspective rather than sitting as a flat dark band.
        paint.setStyle(Paint.Style.FILL);
        float floorTop = valley + dp(10f);
        float floorBot = h * 1.3f;
        for (int row = 0; row < 7; row++) {
            float t = row / 6f;
            float ry = floorTop + (floorBot - floorTop) * t * t;
            float f = F_NEAR + (F_FORE - F_NEAR) * t;
            double rs = x * ppm * f;
            float rspan = w + dp(200f);
            float size = 0.7f + 1.1f * t;
            for (int i = 0; i < 9; i++) {
                int hs = hash(row * 31 + i, 151);
                float bx = (float) (((hs % 1000) / 1000.0) * rspan - rs % rspan);
                if (bx < -dp(100f)) {
                    bx += rspan;
                }
                float bw = dp(10f + ((hs >>> 10) & 15)) * size;
                float bh = dp(3f + ((hs >>> 14) & 3)) * size;
                paint.setColor(((int) (0x40 + 0x40 * t) << 24) | 0x12040A);
                c.drawOval(bx - bw, ry - bh, bx + bw, ry + bh * 1.2f, paint);
                // The sun catches its top.
                paint.setColor(((int) (0x50 * (1f - t * 0.5f)) << 24) | (nearRimCol & 0x00FFFFFF));
                c.drawOval(bx - bw * 0.7f, ry - bh * 1.1f, bx + bw * 0.5f, ry - bh * 0.3f, paint);
            }
        }
    }

    /** Dark rock that whips past in front of everything, faster than the plane: the ground rush. */
    private void drawFore(Canvas c, float w, float h, float ppm) {
        drawRidgeLayer(c, T_FORE, x * ppm * F_FORE, w, h, null, foreCol, null,
                (nearRimCol & 0x00FFFFFF) | 0x55000000);
    }

    /**
     * The pillar layer between the mid distance and the near rock. 3.27.0 round 2: these were
     * flat-topped boxes with the same stripes; each is now one of seven kinds from a hash of its
     * world index - a stepped mesa, a notched butte, a hoodoo with a rounded cap on a neck, a
     * balanced rock, a pair of needles, a plain tapered column, or nothing (a gap) - with its own
     * width, taper, shadow flank, strata spacing and cracks.
     * 3.29.0: the same pieces, drawn pass by pass as separate convex shapes (quads, ovals, rects,
     * lines) instead of six full-screen multi-contour paths. Every piece is one the GPU draws
     * itself; only a notched butte's body is concave, and at eight verbs that is tessellated on the
     * GPU too.
     */
    private void drawMesas(Canvas c, float w, float h, float ppm) {
        // Cells of 300 dp grouped in fours: each group of four holds a run of 1-3 pillars and then
        // open space, so they stand in clusters with the mid layer and sky showing between.
        float step = dp(300f);
        double scroll = x * ppm * F_MESA;
        double segs = Math.floor(scroll / step);
        float off = (float) (scroll - segs * step);
        long base = (long) segs;
        float hb = h * 1.5f;
        colCount = 0;
        capCount = 0;
        for (int k = -1; k * step - off <= w + step; k++) {
            long idx = base + k;
            // Floor division without Math.floorDiv, which is API 24 (minSdk is 23).
            long group = idx >= 0 ? idx / 4L : (idx - 3L) / 4L;
            int inGroup = (int) (idx - group * 4L);
            int gseed = hash(group, 89);
            int run = 1 + gseed % 3;
            int start = (gseed >>> 8) % (4 - run + 1);
            if (inGroup < start || inGroup >= start + run) {
                continue;
            }
            float cell = k * step - off;
            int seed = hash(idx, 97);
            float r1 = ((seed >>> 3) & 0xFF) / 255f;
            float r2 = ((seed >>> 11) & 0xFF) / 255f;
            float r3 = ((seed >>> 19) & 0xFF) / 255f;
            // Kinds by weight: the odd-shaped ones (hoodoo, balanced rock, needles) about 1 in 6.
            int pick = (seed >>> 24) & 63;
            int kind = pick < 4 ? 2 : pick < 8 ? 3 : pick < 11 ? 4 : pick < 32 ? 0 : pick < 48 ? 1 : 6;
            // Heights vary a lot, and each group leans taller or lower as a whole.
            float groupLean = (((gseed >>> 16) & 0xFF) / 255f - 0.5f) * 0.12f;
            float top = h * (0.36f + 0.3f * r1 + groupLean);
            float wide = step * (kind == 2 || kind == 3 ? 0.3f + 0.15f * r2 : 0.5f + 0.42f * r2);
            // Pillars in a run lean toward each other so a group reads as one cluster.
            float l = cell + (step - wide) * (inGroup == start ? 0.65f + 0.35f * r3 : 0.35f * r3);
            float r = l + wide;
            float sl = 0.04f + 0.14f * r2;
            float sr = 0.03f + 0.12f * r1;
            switch (kind) {
                case 0: { // stepped mesa: one or two narrower upper tiers
                    column(l, r, top, hb, sl, sr, seed, h, 0f);
                    float tl = l + wide * (0.08f + 0.3f * r3);
                    float tr = tl + wide * (0.35f + 0.25f * r1);
                    float tierTop = top - h * (0.035f + 0.04f * r2);
                    column(tl, Math.min(r - dp(6f), tr), tierTop, top + dp(2f), 0.08f, 0.08f, seed >>> 1, h, 0f);
                    if (((seed >>> 2) & 3) == 0) {
                        float ttl = tl + (tr - tl) * 0.25f;
                        column(ttl, ttl + (tr - tl) * 0.4f, tierTop - h * 0.03f, tierTop + dp(2f), 0.1f, 0.1f,
                                seed >>> 4, h, 0f);
                    }
                    break;
                }
                case 1: // notched butte
                    column(l, r, top, hb, sl, sr, seed, h, wide * (0.08f + 0.1f * r3));
                    break;
                case 2: { // hoodoo: a stout neck under a rounded cap stone
                    float cx = (l + r) / 2f;
                    float neck = wide * 0.7f;
                    column(cx - neck / 2f, cx + neck / 2f, top, hb, 0.06f + 0.06f * r2, 0.05f + 0.06f * r1, seed, h, 0f);
                    capStone(cx + wide * 0.04f, top, wide * (0.85f + 0.2f * r3), h * (0.03f + 0.015f * r1));
                    break;
                }
                case 3: { // balanced rock: a column, a pinched neck, a boulder perched off-centre
                    column(l, r, top, hb, 0.05f, 0.05f, seed, h, 0f);
                    float cx = (l + r) / 2f;
                    column(cx - wide * 0.18f, cx + wide * 0.18f, top - h * 0.018f, top + dp(2f), 0.1f, 0.1f, seed >>> 2, h, 0f);
                    capStone(cx + wide * (0.12f * (r3 - 0.5f)), top - h * 0.018f, wide * (1.1f + 0.3f * r1),
                            h * (0.04f + 0.02f * r2));
                    break;
                }
                case 4: { // two needles of different heights
                    float nw = wide * 0.38f;
                    column(l, l + nw, top, hb, 0.1f, 0.1f, seed, h, 0f);
                    column(r - nw * 0.8f, r, top + h * (0.04f + 0.08f * r3), hb, 0.1f, 0.12f, seed >>> 3, h, 0f);
                    break;
                }
                default: // plain tapered column, with a lower shoulder beside it half the time
                    column(l, r, top, hb, sl * 1.4f, sr * 1.4f, seed, h, 0f);
                    if ((seed & 1) == 0) {
                        float sw = wide * 0.45f;
                        column(r - dp(4f), r + sw, top + h * (0.06f + 0.08f * r3), hb, 0.05f, sr * 1.6f, seed >>> 6, h, 0f);
                    }
                    break;
            }
        }
        paint.setStyle(Paint.Style.FILL);
        // Bodies, and the cap stones.
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(mesaShader);
        for (int i = 0; i < colCount; i++) {
            float l = colL[i];
            float r = colR[i];
            float top = colTop[i];
            float foot = colFoot[i];
            float notch = colNotch[i];
            float tall = foot - top;
            float mx = l + (r - l) * (0.4f + 0.2f * ((colSeed[i] >>> 5) & 7) / 7f);
            path.rewind();
            path.moveTo(l - colSl[i] * tall, foot);
            path.lineTo(l, top);
            if (notch > 0f) {
                path.lineTo(mx - notch, top);
                path.lineTo(mx, top + notch * 1.1f);
                path.lineTo(mx + notch * 0.8f, top);
            }
            path.lineTo(r, top);
            path.lineTo(r + colSr[i] * tall, foot);
            path.close();
            c.drawPath(path, paint);
        }
        for (int i = 0; i < capCount; i++) {
            float hw = capW[i] / 2f;
            c.drawOval(capX[i] - hw, capBase[i] - capH[i], capX[i] + hw, capBase[i] + capH[i] * 0.35f, paint);
        }
        paint.setShader(null);
        // Shadow flanks (each its own share of the width, widening toward the foot), the notch's
        // left wall, which faces away from the sun, and the shade under each cap.
        paint.setColor(mesaShadowCol);
        for (int i = 0; i < colCount; i++) {
            float l = colL[i];
            float r = colR[i];
            float top = colTop[i];
            float foot = colFoot[i];
            int seed = colSeed[i];
            float fl = l - colSl[i] * (foot - top);
            float sw = (r - l) * (0.12f + 0.26f * ((seed >>> 8) & 15) / 15f);
            quad(c, l, top, l + sw, top, fl + sw * 1.4f, foot, fl, foot);
            float notch = colNotch[i];
            if (notch > 0f) {
                float mx = l + (r - l) * (0.4f + 0.2f * ((seed >>> 5) & 7) / 7f);
                path.rewind();
                path.moveTo(mx - notch, top);
                path.lineTo(mx, top + notch * 1.1f);
                path.lineTo(mx - notch * 0.4f, top + notch * 1.6f);
                path.close();
                c.drawPath(path, paint);
            }
        }
        for (int i = 0; i < capCount; i++) {
            float hw = capW[i] / 2f;
            c.drawOval(capX[i] - hw * 0.92f, capBase[i] - capH[i] * 0.05f, capX[i] + hw * 0.92f,
                    capBase[i] + capH[i] * 0.38f, paint);
        }
        // Strata: dark bands, then light.
        paint.setColor(0x38200814);
        mesaStrata(c, h, 0);
        paint.setColor(strataLight);
        mesaStrata(c, h, 1);
        // Sunlit right edges, the lit tops (split around a notch) and the light on each cap.
        paint.setColor(mesaHiCol);
        for (int i = 0; i < colCount; i++) {
            float l = colL[i];
            float r = colR[i];
            float top = colTop[i];
            float foot = colFoot[i];
            int seed = colSeed[i];
            float fr = r + colSr[i] * (foot - top);
            float hw = dp(3f + 7f * ((seed >>> 12) & 7) / 7f);
            quad(c, r - hw, top, r, top, fr, foot, fr - hw * 1.6f, foot);
            float notch = colNotch[i];
            if (notch > 0f) {
                float mx = l + (r - l) * (0.4f + 0.2f * ((seed >>> 5) & 7) / 7f);
                c.drawRect(l - dp(1f), top - dp(1.5f), mx - notch, top + dp(2f), paint);
                c.drawRect(mx + notch * 0.8f, top - dp(1.5f), r + dp(1f), top + dp(2f), paint);
            } else {
                c.drawRect(l - dp(1f), top - dp(1.5f), r + dp(1f), top + dp(2f), paint);
            }
        }
        for (int i = 0; i < capCount; i++) {
            float hw = capW[i] / 2f;
            c.drawOval(capX[i] + hw * 0.1f, capBase[i] - capH[i] * 0.95f, capX[i] + hw * 0.78f,
                    capBase[i] - capH[i] * 0.45f, paint);
        }
        // A crack or two in each wide, tall column, jagged, running down from the cap: one batch
        // of short lines.
        int nc = 0;
        for (int i = 0; i < colCount; i++) {
            float l = colL[i];
            float wide = colR[i] - l;
            float top = colTop[i];
            int seed = colSeed[i];
            if (colFoot[i] - top < h * 0.08f || wide <= dp(40f)) {
                continue;
            }
            int cracks = 1 + ((seed >>> 23) & 1);
            for (int q = 0; q < cracks; q++) {
                float cx = l + wide * (0.3f + 0.45f * (((seed >>> (24 + q * 2)) & 3) / 3f));
                float cy = top + dp(6f);
                for (int z = 0; z < 4 && nc + 4 <= crackPts.length; z++) {
                    crackPts[nc++] = cx;
                    crackPts[nc++] = cy;
                    cx += ((z & 1) == 0 ? 1 : -1) * dp(3f + ((seed >>> (z + q)) & 3) * 2f);
                    cy += h * (0.035f + 0.015f * ((seed >>> (z * 2 + q)) & 3));
                    crackPts[nc++] = cx;
                    crackPts[nc++] = cy;
                }
            }
        }
        if (nc > 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setStrokeWidth(dp(1.6f));
            paint.setColor(0x66200814);
            c.drawLines(crackPts, 0, nc, paint);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    /** One convex quad, filled with the paint as it stands. */
    private void quad(Canvas c, float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy) {
        path.rewind();
        path.moveTo(ax, ay);
        path.lineTo(bx, by);
        path.lineTo(cx, cy);
        path.lineTo(dx, dy);
        path.close();
        c.drawPath(path, paint);
    }

    /** A pillar's strata bands of one shade ({@code which} 0 dark, 1 light), at its own spacing. */
    private void mesaStrata(Canvas c, float h, int which) {
        for (int i = 0; i < colCount; i++) {
            float l = colL[i];
            float r = colR[i];
            float top = colTop[i];
            if (colFoot[i] - top < h * 0.08f) {
                continue;
            }
            int seed = colSeed[i];
            float sl = colSl[i];
            float sr = colSr[i];
            // Strata: 2-5 bands at this column's own spacing and thickness, light and dark.
            int bands = 2 + (seed >>> 15) % 4;
            float y = top + h * (0.02f + 0.03f * ((seed >>> 17) & 3));
            for (int j = 0; j < bands && y < top + h * 0.5f; j++) {
                int bj = (seed >>> (j * 3)) & 7;
                float th = dp(3f + bj * 1.2f);
                float ya = y;
                float yb = y + th;
                if (((seed >>> (20 + j)) & 1) == which) {
                    quad(c, l - sl * (ya - top), ya, r + sr * (ya - top), ya, r + sr * (yb - top), yb,
                            l - sl * (yb - top), yb);
                }
                y = yb + h * (0.025f + 0.012f * bj);
            }
        }
    }

    /**
     * Records one tapered column for {@link #drawMesas}: body, a shadow flank of its own width, a
     * sunlit right edge, a lit top (split around a notch if {@code notch} > 0), strata at its own
     * spacing, and a crack or two. {@code sl}/{@code sr}: how far each side leans out per pixel of
     * height.
     */
    private void column(float l, float r, float top, float foot, float sl, float sr, int seed, float h, float notch) {
        if (colCount >= MAX_COLS) {
            return;
        }
        int i = colCount++;
        colL[i] = l;
        colR[i] = r;
        colTop[i] = top;
        colFoot[i] = foot;
        colSl[i] = sl;
        colSr[i] = sr;
        colSeed[i] = seed;
        colNotch[i] = notch;
    }

    /** Records a rounded cap stone (hoodoo cap or balanced boulder), shaded beneath. */
    private void capStone(float cx, float baseY, float capW, float capH) {
        if (capCount >= MAX_CAPS) {
            return;
        }
        int i = capCount++;
        capX[i] = cx;
        capBase[i] = baseY;
        this.capW[i] = capW;
        this.capH[i] = capH;
    }

    /**
     * Wind: streaks across the whole frame that lengthen and thicken with your speed against your
     * own range, and run hot orange under boost. Screen space, over the scenery.
     */
    private void drawWind(Canvas c, float w, float h, float speedNorm, float ppm) {
        float strength = Math.max(speedNorm * 0.9f + 0.1f, boostGlow);
        if (strength <= 0.05f) {
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        double run = x * ppm * 2.4 + sessionSeconds * dp(260f);
        for (int i = 0; i < 18; i++) {
            int hs = hash(i, 131);
            float y = h * (0.14f + ((hs & 1023) / 1023f) * 0.8f);
            float len = dp(60f + (hs >>> 10 & 63) * 2.2f) * (0.5f + strength) * (1f + boostGlow);
            float span = w + len + dp(200f);
            float sx = (float) (span - ((run * (0.8 + ((hs >>> 16) & 7) * 0.08) + (hs >>> 3) % 997) % span)) - len;
            paint.setStrokeWidth(dp(1.6f + (hs & 3) * 0.6f) * (0.7f + 0.6f * strength));
            int a = (int) (0x18 + 0x58 * strength);
            paint.setColor(boostGlow > 0.2f ? (a << 24) | 0xFFC07A : (a << 24) | 0xFFFFFF);
            c.drawLine(sx, y, sx + len, y, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    private float altFor(float speed) {
        return Math.max(0f, Math.min(1f, (speed - minSpeed) / (maxSpeed - minSpeed)));
    }

    /** The rival flies the rings too, and never quite lets you go. */
    private void stepRival(float dt) {
        if (sessionSeconds > rivalNextSurge) {
            rivalSurgeUntil = sessionSeconds + 7;
            rivalNextSurge = sessionSeconds + 20 + rng.nextFloat() * 12f;
            rivalTaunt = CanyonRouteMap.taunt(CanyonRouteMap.TAUNT_SURGE_KIND, tauntSeq++);
            rivalTauntUntil = sessionSeconds + 2.6;
        }
        float base = (float) profile.typicalSpeed() * 0.97f;
        float target = base * (sessionSeconds < rivalSurgeUntil ? 1.2f : 1f);
        // Rubber band, bounded: it closes when it is behind and eases when far ahead, so the race
        // is still live at the exit whoever is having the better run.
        target += (float) Math.max(-0.7, Math.min(0.7, (x - rivalX) * 0.012));
        rivalSpeed += (target - rivalSpeed) * Math.min(1f, dt * 1.2f);
        rivalX += rivalSpeed * dt;
        // It flies the next ring's height.
        float wanted = altFor((float) profile.typicalSpeed());
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (g.at >= rivalX && !g.skipped) {
                wanted = altFor(g.speed);
                break;
            }
        }
        rivalAlt += (wanted - rivalAlt) * Math.min(1f, dt * 1.8f);
        // A Schmitt trigger, not a bare comparison: the rubber band holds the two of you within a
        // metre or two of each other, and your own distance comes from a coasted speed that dips
        // hard between strokes, so a plain `rivalX > x` flips several times a stroke near parity -
        // banner, taunt and +3 each time.
        boolean ahead = rivalWasAhead ? rivalX > x - LEAD_HYSTERESIS : rivalX > x + LEAD_HYSTERESIS;
        if (ahead != rivalWasAhead && started) {
            rivalWasAhead = ahead;
            rivalTaunt = CanyonRouteMap.taunt(ahead ? CanyonRouteMap.TAUNT_AHEAD_KIND
                    : CanyonRouteMap.TAUNT_BEHIND_KIND, tauntSeq++);
            rivalTauntUntil = sessionSeconds + 2.8;
            if (ahead) {
                banner("THE RIVAL HAS THE LEAD", 0xFFE8557F);
            } else {
                banner("YOU HAVE THE LEAD", ACCENT);
                score += 3;
            }
        }
    }

    /** Crossing the exit ends the run and takes the photo. */
    private void finishRun() {
        finished = true;
        finishSeconds = Math.max(0.1, activeSeconds);
        finishMedal = CanyonRouteMap.medal(finishSeconds, EXIT_METRES, profile);
        finishMargin = (float) (x - rivalX);
        photoFinish = Math.abs(finishMargin) <= 12f;
        finishAt = sessionSeconds;
        page.event("finish", finishMargin);
        if (finishMargin > 0) {
            score += 20;
        }
        shake.kick(dp(8f));
        bests.recordLowest("canyon.exit", (float) finishSeconds);
        saveRecords();
        // The card's text, built once: it is a still picture, not an animation.
        boolean won = finishMargin > 0;
        finishTitle = photoFinish ? "PHOTO FINISH" : won ? "YOU TOOK THE CANYON" : "THE RIVAL TOOK IT";
        finishTimeText = CanyonRouteMap.time(finishSeconds);
        finishLine1 = passed + " gates  ·  " + gems + " prizes  ·  " + golds + " gold  ·  score " + score;
        String best = bests.has("canyon.exit")
                ? "  ·  best " + CanyonRouteMap.time(bests.get("canyon.exit", 0f)) : "";
        finishLine2 = (won ? "won by " : "lost by ")
                + String.format(java.util.Locale.US, "%.1f m", Math.abs(finishMargin))
                + best + "  ·  tap to fly it again";
    }

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        stepRules(dt, w, h);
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
     * One frame of the game itself: the run, the rings, the rock, the forks, the gates, the rival.
     * It is the first half of what {@code render} was before 3.39, in the same order, and draws
     * nothing, so the run is the same whichever picture is up.
     */
    private void stepRules(float dt, float w, float h) {
        float speed = boat.value();
        boolean live = started && !over && !finished;
        if (live) {
            if (boosting()) {
                boostMetres += boostSpeed() * dt;
            }
            x = sessionMeters - runStart + boostMetres;
        }
        boostGlow += ((boosting() ? 1f : 0f) - boostGlow) * Math.min(1f, dt * 5f);
        skyTopY = h * 0.10f;
        skyBottomY = h * 0.86f;
        // Drawing only: lift the scenery so the tallest near pillars stand level with where this
        // rower usually flies. The plane then flies down among the rock tops instead of over a
        // backdrop. Rings, rock and every rule stay in the unmoved frame.
        float typicalY = skyBottomY - (skyBottomY - skyTopY) * altFor((float) profile.typicalSpeed());
        sceneShift = Math.max(-h * 0.32f, Math.min(0f, typicalY - h * (NEAR_VALLEY - NEAR_AMP * 1.15f)));
        spawnGates();
        // Altitude follows a rolling average of speed (about 1.5 s) and ignores changes under
        // 0.1 m/s, so the dip between two strokes no longer sends the wing through the floor.
        float averaged = flightSpeed + (speed - flightSpeed) * Math.min(1f, dt / 1.5f);
        if (Math.abs(averaged - flightSpeed) > 0.1f * dt || flightSpeed == 0f) {
            flightSpeed = averaged;
        }
        if (live) {
            recentSpeed += (speed - recentSpeed) * Math.min(1f, dt / 8f);
        }
        altitude += (altFor(flightSpeed) - altitude) * Math.min(1f, 2.2f * dt);
        shake.step(dt);
        fx.step(dt, 0f);
        if (live) {
            stepRival(dt);
            // Full charges fire themselves after a few seconds, so the rower never has to reach
            // for the screen mid-piece to get the thing they earned.
            if (boostCharges >= boostCapacity && !boosting()) {
                if (boostFullSince == 0) {
                    boostFullSince = sessionSeconds;
                } else if (sessionSeconds - boostFullSince > 5) {
                    fireBoost();
                }
            } else if (boostCharges < boostCapacity) {
                boostFullSince = 0;
            }
        }

        float skyTop = skyTopY;
        float skyBottom = skyBottomY;
        // Drawing only: where the plane sits across the screen. It slides left as you go faster, so
        // more canyon opens up ahead. Rings are judged in metres and on altitude, never on this.
        float speedNorm = speedShare(speed);
        float youXTarget = w * (0.27f - 0.04f * speedNorm);
        youXs = youXs == 0f ? youXTarget : youXs + (youXTarget - youXs) * Math.min(1f, dt * 1.5f);
        float youX = youXs;
        float ppm = w / 60f;
        float youY = skyBottom - (skyBottom - skyTop) * altitude;
        float band = (skyBottom - skyTop) * RING_BAND;
        // Magnet: close to the next ring and roughly lined up, drift toward its centre.
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (g.resolved) {
                continue;
            }
            float ahead = g.at - (float) x;
            // Down to a little behind the ring: it is judged on the first frame past it, and a
            // magnet that let go on exactly that frame never helped the pass it was built for.
            if (ahead > -5f && ahead < MAGNET_METRES) {
                float gy = skyBottom - (skyBottom - skyTop) * altFor(g.speed);
                if (Math.abs(youY - gy) < band * 2.2f) {
                    float pull = 0.45f * (1f - Math.max(0f, ahead) / MAGNET_METRES);
                    youY += (gy - youY) * pull;
                }
            }
            break;
        }

        if (live) {
            // Forks: which road you are lined up with when you reach the spire is the one you take.
            for (int i = 0; i < forks.size(); i++) {
                Fork f = forks.get(i);
                if (f.chosen >= 0 || x < f.start) {
                    continue;
                }
                corridor(f.start);
                int roads = f.slot ? 3 : 2;
                int bestRoad = LOW_ROAD;
                float bestGap = Float.MAX_VALUE;
                for (int r = 0; r < roads; r++) {
                    float gap = Math.abs(yOf(roadSpeed(r)) - youY);
                    if (gap < bestGap) {
                        bestGap = gap;
                        bestRoad = r;
                    }
                }
                f.chosen = bestRoad;
                page.event("fork", f.start, bestRoad);
                if (forksTaken < forkChoices.length) {
                    forkChoices[forksTaken++] = bestRoad;
                }
                for (int gi = 0; gi < gates.size(); gi++) {
                    Gate g = gates.get(gi);
                    if (g.fork == f && g.branch != f.chosen) {
                        g.resolved = true;
                        g.skipped = true;
                    }
                }
                if (f.chosen == SLOT_ROAD) {
                    banner("THE SLOT  -  THREAD IT AND THE STARS ARE YOURS", 0xFFFF8A3D);
                } else if (f.chosen == HIGH_ROAD) {
                    banner("HIGH ROAD  -  HOLD THE PACE FOR THE STARS", 0xFFF5C518);
                } else {
                    banner("LOW ROAD  -  EASY PACE, STAY UNDER THE SPIRE", ACCENT);
                }
            }
            for (int gi = 0; gi < gates.size(); gi++) {
                Gate g = gates.get(gi);
                if (g.resolved || g.at > x) {
                    continue;
                }
                g.resolved = true;
                g.resolvedAt = sessionSeconds;
                float gy = skyBottom - (skyBottom - skyTop) * altFor(g.speed);
                float dy = Math.abs(youY - gy);
                if (dy <= band) {
                    g.passed = true;
                    passed++;
                    streak++;
                    score++;
                    fx.burst(youX, youY, 18, dp(120f), 0.5f, dp(3f), 0xFF35D0BA, false);
                    String text = streak >= 3 ? "+1  STREAK x" + streak : "+1";
                    int col = 0xFFF5C518;
                    boolean clean = dy <= band * 0.45f && scrapeTime <= 0.05f;
                    if (g.pickup != NONE && dy <= band * 0.4f) {
                        g.collected = true;
                        if (g.pickup == STAR) {
                            int worth = (int) ((g.branch == SLOT_ROAD ? 8 : 5) * prizeMul);
                            score += worth;
                            gems++;
                            text = "STAR  +" + worth;
                            fx.burst(youX, youY, 30, dp(200f), 0.7f, dp(3.5f), 0xFFF5C518, false);
                        } else if (g.pickup == HEART && lives < LIVES) {
                            lives++;
                            text = "LIFE BACK";
                            col = 0xFFF0655D;
                            fx.burst(youX, youY, 24, dp(150f), 0.6f, dp(3.5f), 0xFFF0655D, false);
                        } else {
                            int worth = (int) (2 * prizeMul);
                            score += worth;
                            gems++;
                            text = (g.pickup == HEART ? "HEART  +" : "GEM  +") + worth;
                            col = 0xFF4FE3D0;
                            fx.burst(youX, youY, 22, dp(160f), 0.6f, dp(3f), 0xFF4FE3D0, false);
                        }
                    } else if (dy > band * 0.7f) {
                        // Through, but only just: the rower asked for near misses to pay.
                        score += 2;
                        shaves++;
                        text = "CLOSE SHAVE  +2";
                        col = 0xFFFF8A3D;
                        shake.kick(dp(4f));
                        fx.burst(youX, gy + Math.signum(youY - gy) * band, 16, dp(140f), 0.4f, dp(2.5f), 0xFFFFD36A, false);
                    }
                    if (clean && boostCharges < boostCapacity) {
                        boostCharges++;
                        text = text + "  ·  BOOST " + boostCharges + "/" + boostCapacity;
                        fx.burst(youX - dp(30f), youY, 10, dp(90f), 0.4f, dp(2.5f), 0xFFFF8A3D, false);
                    }
                    popup(text, col, youY);
                    ringPassFx(youX, youY, col);
                    // How it was flown, so the page can say so: clean centre, close shave, or plain.
                    page.event("ring", g.at, Math.max(0, g.branch), clean ? 1 : dy > band * 0.7f ? 2 : 0,
                            g.collected ? g.pickup : NONE, (gy - youY) / band);
                } else {
                    ringMissFx(youX, youY, gy);
                    page.event("miss", g.at, Math.max(0, g.branch), (gy - youY) / band);
                    loseLife(youX, youY);
                    if (over) {
                        break;
                    }
                }
            }
            // Timing gates: each split medalled against this rower's own speeds.
            while (!over && x >= nextCheckAt && nextCheckAt < EXIT_METRES) {
                double split = Math.max(0.1, activeSeconds - lastCheckSeconds);
                lastCheckSeconds = activeSeconds;
                checkIndex++;
                int medal = CanyonRouteMap.medal(split, CHECK_METRES, profile);
                if (medal == CanyonRouteMap.GOLD) {
                    golds++;
                    score += 6;
                } else if (medal == CanyonRouteMap.SILVER) {
                    silvers++;
                    score += 4;
                } else if (medal == CanyonRouteMap.BRONZE) {
                    bronzes++;
                    score += 2;
                }
                banner("CP " + checkIndex + "  " + CanyonRouteMap.MEDAL_NAME[medal] + "  "
                        + CanyonRouteMap.time(split), CanyonRouteMap.MEDAL_COLOR[medal]);
                fx.burst(youX, youY, 20, dp(150f), 0.6f, dp(3f), CanyonRouteMap.MEDAL_COLOR[medal], false);
                page.event("gate", checkIndex, medal);
                nextCheckAt += CHECK_METRES;
            }
            // Rock: the roof, the floor, and inside a fork whichever spire you are on.
            if (!over) {
                corridor(x);
                float slack = dp(7f);
                boolean high = youY < yOf(cCeil) + slack;
                boolean low = youY > yOf(cFloor) - slack;
                boolean inSpire = false;
                if (cFork != null && cFork.chosen >= 0) {
                    for (int i = 0; i < rockCount; i++) {
                        if (youY > yOf(rockHi[i]) - slack && youY < yOf(rockLo[i]) + slack) {
                            inSpire = true;
                            break;
                        }
                    }
                    if (inSpire) {
                        // Point the rower at the road they chose rather than at "up" or "down".
                        high = yOf(roadSpeed(cFork.chosen)) > youY;
                        low = !high;
                    }
                }
                scrapeHigh = high;
                touching = (high || low || inSpire) && sessionSeconds > graceUntil;
                if (touching) {
                    scrapeTime += dt;
                    shake.kick(dp(3f));
                    sparkClock += dt;
                    if (sparkClock > 0.04) {
                        sparkClock = 0;
                        fx.spawn(youX + dp(10f), youY + (high ? -dp(13f) : dp(13f)),
                                -dp(80f) - (float) Math.random() * dp(120f),
                                (high ? -1 : 1) * (float) Math.random() * dp(60f),
                                0.4f, dp(2.5f), 0xFFFFD36A, false);
                    }
                    if (scrapeTime > SCRAPE_LIMIT) {
                        scrapeTime = 0f;
                        graceUntil = sessionSeconds + 2.5;
                        popup(high ? "HIT THE ROOF" : "HIT THE ROCK", BAD, youY);
                        page.event("rock", high ? 1 : 0);
                        loseLife(youX, youY);
                    }
                } else {
                    scrapeTime = Math.max(0f, scrapeTime - dt * 1.5f);
                }
            }
            if (!over && x >= EXIT_METRES) {
                finishRun();
            }
        }

        // The light: afternoon to dusk along the run.
        float dayT = Daylight.progress(x + dayOffset);
        int phase = Daylight.phaseIndex(dayT);
        if (phase != lastPhase) {
            if (started && phase > lastPhase) {
                banner(Daylight.phaseName(phase), 0xFFFFC27A);
            }
            lastPhase = phase;
        }

        stepMotion(dt, w, h, speed, speedNorm, youX, youY, ppm);
        judgedY = youY;
        dayNow = dayT;
        touching &= live && !over && !finished;
        placeBoostMeter(h);
    }

    /** 0 slow for this rower, 1 fast: how much the picture leans on speed. Drawing only. */
    private float speedShare(float speed) {
        return clamp01((speed - (float) profile.lowSpeed())
                / Math.max(0.3f, (float) (profile.highSpeed() - profile.lowSpeed())));
    }

    /**
     * The flat picture of 3.27-3.38: drawn when the page cannot be (an old WebView, a lost context,
     * a tablet too slow for it).
     */
    private void drawFlat(Canvas c, float dt, float w, float h) {
        frameNo++;
        bakeBudget = 1;
        float speed = boat.value();
        float speedNorm = speedShare(speed);
        float skyTop = skyTopY;
        float skyBottom = skyBottomY;
        float youX = youXs;
        float youY = judgedY;
        float ppm = w / 60f;
        float band = (skyBottom - skyTop) * RING_BAND;
        float dayT = dayNow;
        float dusk = Daylight.shade(dayT);
        float planeY = youY + liftPx;

        c.save();
        c.translate(shake.dx, shake.dy);
        if (skyShader == null || skyHeight != h || skyT != dayT) {
            skyHeight = h;
            skyT = dayT;
            skyShader = new LinearGradient(0, 0, 0, h, Daylight.top(dayT), Daylight.horizon(dayT),
                    Shader.TileMode.CLAMP);
            buildLight(h, dayT);
        }
        ensureScenery(w, h);
        ensureCorridor(w, ppm);
        // Opaque first: a shader is drawn at the paint's alpha, and the HUD leaves it at 20%.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF);
        paint.setShader(skyShader);
        c.drawRect(-dp(20f), -dp(20f), w + dp(20f), h + dp(20f), paint);
        paint.setShader(null);
        drawSkyLife(c, w, h, ppm, dayT);
        // The canyon in six layers, far to near, each at its own speed and each following the
        // camera less the farther away it is: range, far wall, the mid layer with its river,
        // mesas, the near rock, and (after the plane) foreground rock that whips past.
        cam(c, 0.12f, 0.2f, 0.6f);
        drawRange(c, w, h, ppm);
        drawHaze(c, w, h, hazeFar, h * 0.46f);
        c.restore();
        cam(c, 0.25f, 0.35f, 0.75f);
        drawFar(c, w, h, ppm);
        c.restore();
        cam(c, 0.45f, 0.55f, 0.85f);
        drawMid(c, w, h, ppm);
        drawHaze(c, w, h, hazeNear, h * 0.58f);
        c.restore();
        cam(c, 0.65f, 0.75f, 0.95f);
        drawMesas(c, w, h, ppm);
        c.restore();
        cam(c, 1f, 1f, 1f);
        drawNear(c, w, h, ppm);
        c.restore();
        cam(c, 1f, 1f, 0f);
        // Speed lanes as a subtle altitude scale; their figures are drawn on the HUD, unzoomed.
        paint.setColor(0x22FFFFFF);
        paint.setStrokeWidth(dp(1.5f));
        for (int i = 0; i < laneLabels.length; i++) {
            float ly = skyBottom - (skyBottom - skyTop) * altFor(laneFirst + i * 0.5f);
            c.drawLine(-dp(20f), ly, w + dp(20f), ly, paint);
        }
        // The closing rock and any fork spires, in front of the far scenery, behind the plane.
        drawCorridor(c, w, h, youX, ppm, dusk);
        drawForks(c, w, youX, ppm, dusk);
        drawPlaneShadow(c, h, youX, planeY, ppm);
        drawCheckpoints(c, w, h, youX, ppm);
        // Gates: the back half of each ring now, the front half after the plane, so you fly through.
        drawGates(c, w, youX, ppm, band, false);
        drawRival(c, w, youX, ppm);
        // You: the smoke trail first, laid from the tail, then the plane over it.
        float tailX = planePtX(youX, -44f, -1f, visPitch, YOU_SCALE);
        float tailY = planePtY(planeY, -44f, -1f, visPitch, YOU_SCALE);
        drawTrail(c, youX, ppm, tailX, tailY, trailWidthNow(), boostGlow > 0.3f);
        int glowA = (int) (0x40 + 0x40 * thrust);
        Fx.glow(c, youX, planeY, dp(120f), boostGlow > 0.2f ? 0x88FF8A3D
                : streak >= 3 ? (glowA << 24) | 0xF5C518 : (glowA << 24) | 0x35D0BA);
        boolean hurt = sessionSeconds < hurtUntil;
        boolean grace = sessionSeconds < graceUntil && !boosting();
        if ((!hurt && !grace) || ((int) (sessionSeconds * 10) % 2 == 0)) {
            drawPlane(c, youX, planeY, speed, visPitch, thrust, bank, propAngle, 0xFFF4F4F4, ACCENT, YOU_SCALE, true);
        }
        drawCatchRing(c, youX, planeY);
        drawGates(c, w, youX, ppm, band, true);
        dust.draw(c);
        fx.draw(c);
        drawRingPreview(c, w, youX, ppm, band);
        if (sessionSeconds < popupUntil) {
            // Clear of the bigger plane's nose and propeller; pops in big and settles, never fades.
            float age = (float) (1.1 - (popupUntil - sessionSeconds));
            float rise = age * dp(50f);
            float pop = 1f + 0.45f * Math.max(0f, 1f - age / 0.22f);
            float px = youX + dp(96f);
            float py = popupY + liftPx - dp(52f) - rise;
            c.save();
            c.scale(pop, pop, px, py);
            bold(c, popupText, px, py, 20f, popupColor, Paint.Align.LEFT);
            c.restore();
        }
        c.restore();
        cam(c, 1.25f, 1.15f, 0.45f);
        drawFore(c, w, h, ppm);
        c.restore();
        c.restore();
        drawWind(c, w, h, speedNorm, ppm);
        if (hurt) {
            Fx.vignette(c, w, h, 0.7f, 0x8A1010);
        } else if (boostGlow > 0.05f) {
            Fx.vignette(c, w, h, 0.25f + boostGlow * 0.35f, 0x8A4A10);
        } else if (scrapeTime > 0.05f) {
            Fx.vignette(c, w, h, 0.25f + scrapeTime / SCRAPE_LIMIT * 0.5f, 0x8A4A10);
        }

        // The altitude scale's figures, placed where the camera put each lane.
        for (int i = 0; i < laneLabels.length; i++) {
            float ly = screenY(skyBottom - (skyBottom - skyTop) * altFor(laneFirst + i * 0.5f));
            if (ly > dp(70f) && ly < h - dp(80f)) {
                label(c, laneLabels[i], dp(6f), ly - dp(3f), 8f, 0x66FFFFFF, Paint.Align.LEFT);
            }
        }
        drawPanels(c, dt, w, h);
        if (finished) {
            drawPhotoFinish(c, w, h);
        }
    }

    /** The panels both pictures share: lives, score, the race, the route, the boost, what to do next. */
    private void drawPanels(Canvas c, float dt, float w, float h) {
        float speed = boat.value();
        float youY = judgedY;
        int phase = lastPhase;
        float mapW = Math.min(dp(230f), w * 0.3f);
        if (onPage) {
            // Sunlit rock is no ground for small print: every line that stands on the picture gets a plate.
            mapW = Math.min(dp(345f), w * 0.3f);
            plate(c, dp(5f), dp(5f), dp(30f) + textWide(tallyText, SMALL), dp(80f));
            float half = Math.max(dp(250f), textWide(leadText, LEAD) / 2f + dp(18f));
            plate(c, w / 2f - half, dp(5f), w / 2f + half, dp(80f));
            plate(c, w - dp(24f) - mapW, dp(5f), w - dp(8f), dp(80f));
        }
        for (int i = 0; i < LIVES; i++) {
            paint.setColor(i < lives ? ACCENT : 0x33FFFFFF);
            if (onPage) {
                c.drawCircle(dp(27f) + i * dp(29f), dp(27f), dp(10f), paint);
            } else {
                c.drawCircle(dp(18f) + i * dp(18f), dp(20f), dp(6f), paint);
            }
        }
        long tk = ((((long) gems * 1000L + shaves) * 1000L + golds) * 1000L + silvers) * 1000L + bronzes;
        if (tk != tallyKey) {
            tallyKey = tk;
            tallyText = gems + " prizes  ·  " + shaves + " shaves  ·  " + golds + "G " + silvers + "S " + bronzes + "B";
        }
        label(c, tallyText, dp(onPage ? 17f : 14f), dp(onPage ? 66f : 43f), onPage ? SMALL : 10f,
                onPage ? 0xFFC6D0DF : FAINT, Paint.Align.LEFT);
        drawScore(c, w, dt);
        // The race: who is ahead, and how far is left.
        float lead = (float) (x - rivalX);
        long lk = started ? ((long) (Math.round(lead) + 100000) * 100000L + Math.max(0, Math.round(EXIT_METRES - x))) : -1L;
        if (lk != leadKey) {
            leadKey = lk;
            leadText = started ? (lead >= 0 ? "LEADING BY " + Math.round(lead) + " m"
                    : "RIVAL AHEAD BY " + Math.round(-lead) + " m") + "   ·   "
                    + Math.max(0, Math.round(EXIT_METRES - x)) + " m TO THE EXIT"
                    : "THE RIVAL IS WARMING UP";
        }
        if (onPage) {
            bold(c, leadText, w / 2f, dp(70f), LEAD, lead >= 0 ? ACCENT : 0xFFFF7FA3, Paint.Align.CENTER);
        } else {
            label(c, leadText, w / 2f, dp(61f), 11f, lead >= 0 ? ACCENT : 0xFFE8557F, Paint.Align.CENTER);
        }
        int sk = Math.round(speed * 10f);
        if (sk != speedKey) {
            speedKey = sk;
            speedText = String.format(java.util.Locale.US, "%.1f m/s", sk / 10f);
        }
        bold(c, speedText, w - dp(onPage ? 20f : 16f), dp(onPage ? 38f : 30f), onPage ? 27f : 18f, ACCENT,
                Paint.Align.RIGHT);
        int ck = phase * 1000000 + (int) activeSeconds;
        if (ck != clockKey) {
            clockKey = ck;
            clockText = Daylight.phaseName(phase) + "  ·  " + clock(activeSeconds);
        }
        label(c, clockText, w - dp(onPage ? 20f : 16f), dp(onPage ? 68f : 47f), onPage ? 17f : 10.5f, 0xFFFFC27A,
                Paint.Align.RIGHT);
        if (onPage) {
            if (!finished) {
                drawRoute(c, w - dp(16f) - mapW, dp(90f), mapW);
            }
        } else {
            map.draw(c, w - dp(16f) - mapW, dp(64f), mapW, (float) (x / EXIT_METRES), forkChoices,
                    Math.max(5, forksTaken), ROAD_NAMES, unlockScore,
                    (int) (EXIT_METRES / CHECK_METRES) - 1, checkIndex, golds);
        }
        if (!onPage || !finished) {
            drawBoostMeter(c, w, h);
        }
        if (sessionSeconds < bannerUntil) {
            // Pops in big and settles; never fades.
            float age = (float) (2.4 - (bannerUntil - sessionSeconds));
            float pop = 1f + 0.3f * Math.max(0f, 1f - age / 0.25f);
            c.save();
            c.scale(pop, pop, w / 2f, h * 0.2f);
            if (onPage) {
                float half = textWide(bannerText, 22f) / 2f + dp(20f);
                plate(c, w / 2f - half, h * 0.2f - dp(30f), w / 2f + half, h * 0.2f + dp(14f));
            }
            bold(c, bannerText, w / 2f, h * 0.2f, onPage ? 22f : 18f, bannerColor, Paint.Align.CENTER);
            c.restore();
        }
        drawTokens(c, w, dt);
        Gate next = null;
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (!g.resolved) {
                next = g;
                break;
            }
        }
        Fork nextFork = null;
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.chosen < 0 && f.start - x < 70f) {
                nextFork = f;
                break;
            }
        }
        corridor(x);
        float roofGap = youY - yOf(cCeil);
        float floorGap = yOf(cFloor) - youY;
        String cap = caption(speed, next, nextFork, roofGap, floorGap);
        int col = capColor;
        if (cap.length() > 0) {
            if (onPage) {
                float half = textWide(cap, 21f) / 2f + dp(20f);
                plate(c, w / 2f - half, h - dp(52f), w / 2f + half, h - dp(6f));
                col = col == FAINT ? 0xFFC6D0DF : col;
            }
            bold(c, cap, w / 2f, h - dp(onPage ? 20f : 15f), onPage ? 21f : 12f, col, Paint.Align.CENTER);
        }
    }

    /** Set while the panels are drawn over the page, where what is behind them is a picture and not a flat sky. */
    private boolean onPage;
    /** The least size anything on the page's panels is written in, and the line that says who is ahead (3.39). */
    private static final float SMALL = 16f;
    private static final float LEAD = 20f;

    /* The route over the page: the map's ribbon half as big again and no small print; the rest of it a tap away. */
    private boolean routeOpen;
    private float routeX;
    private float routeY;
    private float routeW;
    private float routeH;
    private static final String[] TIER_POINTS = {CanyonRouteMap.TIER_SCORE[0] + " pts",
            CanyonRouteMap.TIER_SCORE[1] + " pts", CanyonRouteMap.TIER_SCORE[2] + " pts"};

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
            paint.setColor(road == SLOT_ROAD ? 0xFFFF8A3D : road == HIGH_ROAD ? 0xFFF5C518 : road == LOW_ROAD ? ACCENT : 0xFF5A6A82);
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
            bold(c, CanyonRouteMap.TIER_NAME[i], ax + dp(4f), y, SMALL, got ? 0xFFF5C518 : 0xFFC6D0DF, Paint.Align.LEFT);
            // (In from the edge: the camera button of a local build floats there.)
            bold(c, got ? "OPEN" : TIER_POINTS[i], ax + aw - dp(46f), y, SMALL, got ? 0xFFF5C518 : 0xFF93A2B8, Paint.Align.RIGHT);
            label(c, ROUTE_WHAT[i], ax + dp(4f), y + dp(26f), SMALL, 0xFF93A2B8, Paint.Align.LEFT);
            y += dp(66f);
        }
    }
    private static final String[] ROUTE_WHAT = {"a third road at every fork", "a fourth, stronger charge",
            "golden start, prizes x2"};

    private void plate(Canvas c, float l, float t, float r, float b) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE60D131D);
        c.drawRoundRect(l, t, r, b, dp(8f), dp(8f), paint);
    }

    private float textWide(String text, float size) {
        textPaint.setTextSize(dp(textDp(size)));
        return text == null ? 0f : textPaint.measureText(text);
    }

    /* ---------- the page's half (3.39) ---------- */

    /**
     * The panels over the page: the shared ones, and the few that have to know where the page keeps
     * things - what a ring paid beside the plane, the height scale, the rival's chevron, the print.
     */
    private void drawHud(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0 || skyBottomY <= skyTopY) {
            return;
        }
        if (!over && !finished) {
            drawHeightScale(c, h);
        }
        drawRivalMark(c, w, h);
        // (A new flight starts the clock again: what the last one had to say is then in the future, and not shown.)
        if (sessionSeconds < popupUntil && popupUntil - sessionSeconds <= 1.1 && !finished) {
            // Under the plane, on a plate of its own: above it is the next ring, beside it the wings, and a ring that is
            // being flown through or missed opens round it. Pops in big and settles, never fades.
            float age = (float) (1.1 - (popupUntil - sessionSeconds));
            float pop = 1f + 0.45f * Math.max(0f, 1f - age / 0.22f);
            float px = w * PAGE_X;
            float py = h * PAGE_Y + dp(158f);
            float half = textWide(popupText, 24f) / 2f + dp(18f);
            c.save();
            c.scale(pop, pop, px, py - dp(9f));
            plate(c, px - half, py - dp(31f), px + half, py + dp(13f));
            bold(c, popupText, px, py, 24f, popupColor, Paint.Align.CENTER);
            c.restore();
        }
        onPage = true;
        drawPanels(c, dt, w, h);
        onPage = false;
        if (finished) {
            drawPrint(c, w, h);
        }
    }

    /** Bold text with a dark edge under it: the page behind can be sunlit rock or bright sky. */
    private void shadowed(Canvas c, String text, float x, float y, float size, int color, Paint.Align align) {
        bold(c, text, x + dp(1.5f), y + dp(2f), size, 0xB0100810, align);
        bold(c, text, x, y, size, color, align);
    }

    /**
     * How often the panels need drawing. Every time is one more composite of the page beneath, so the
     * quick rate is only for the moments something on them is really moving.
     */
    private long hudPace() {
        if (finished) {
            return sessionSeconds - finishAt < 0.7 ? 40 : 1000;
        }
        if (over || !started) {
            return 250;
        }
        boolean flying = false;
        for (int i = 0; i < TOKENS && !flying; i++) {
            flying = tokAge[i] >= 0f;
        }
        if (flying || scorePop > 0f || streakPop > 0f || sessionSeconds < popupUntil || boosting()
                || bannerUntil - sessionSeconds > 2.1) {
            return 50;
        }
        // The height scale creeps with the plane; it has to be right where it is read, at a ring or a fork.
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (!g.resolved) {
                return g.at - x < 45f ? 100 : 200;
            }
        }
        return 200;
    }

    private float altOfRow(float y) {
        return (skyBottomY - y) / (skyBottomY - skyTopY);
    }

    /* The height scale: a slim column down the left edge. */
    private static final int ROCK_NEAR = 0xFF8A4632;
    private static final int ROCK_EDGE = 0xFFF0A060;
    private LinearGradient scaleShader;
    private float scaleTop = -1f;

    /**
     * Your height, on the scale the rules use: the column runs from the slowest speed the canyon
     * takes to the fastest, with the rock below and above where it is right now, the next ring as a
     * bracket exactly as tall as the ring, and - near a fork - the rock across the middle with the
     * roads named beside it. It replaces the lines across the flat picture, which had nothing to
     * line up with once the canyon had depth.
     */
    private void drawHeightScale(Canvas c, float h) {
        float l = dp(20f);
        float r = l + dp(30f);
        float t = h * 0.215f;
        float b = h * 0.80f;
        float pad = dp(8f);
        if (scaleShader == null || scaleTop != t) {
            scaleTop = t;
            scaleShader = new LinearGradient(0, t - pad, 0, b + pad, 0xE8182232, 0xE80A0F17, Shader.TileMode.CLAMP);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFFFFFF); // a shader draws at the paint's alpha
        paint.setShader(scaleShader);
        c.drawRoundRect(l - pad, t - pad, r + dp(48f), b + pad, dp(8f), dp(8f), paint);
        paint.setShader(null);
        paint.setColor(0xFF0A1420);
        c.drawRect(l, t, r, b, paint);
        // Which rock to show: here, or a fork's while one is close and not yet flown into.
        Fork ahead = null;
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.chosen < 0 && f.start - x < 90f) {
                ahead = f;
                break;
            }
        }
        corridor(ahead != null ? ahead.start + 40f : x);
        rockBand(c, l, r, t, b, 1.5f, altOfRow(yOf(cCeil)));
        rockBand(c, l, r, t, b, altOfRow(yOf(cFloor)), -0.5f);
        for (int i = 0; i < rockCount; i++) {
            rockBand(c, l, r, t, b, altOfRow(yOf(rockHi[i])), altOfRow(yOf(rockLo[i])));
        }
        if (ahead != null) {
            roadTag(c, r + dp(60f), rowOn(t, b, altFor(roadSpeed(HIGH_ROAD))), "HIGH", "2 stars, +5 each", 0xFFF5C518);
            if (ahead.slot) {
                roadTag(c, r + dp(60f), rowOn(t, b, altFor(roadSpeed(SLOT_ROAD))), "SLOT", "2 stars, +8 each", 0xFFFF8A3D);
            }
            roadTag(c, r + dp(60f), rowOn(t, b, altFor(roadSpeed(LOW_ROAD))), "LOW", "gem and heart", ACCENT);
        }
        // The speeds that hold each height.
        for (int i = 0; i < laneLabels.length; i++) {
            float ly = rowOn(t, b, (laneFirst + i * 0.5f - minSpeed) / (maxSpeed - minSpeed));
            paint.setColor(0x44FFFFFF);
            c.drawRect(r - dp(7f), ly - dp(0.75f), r, ly + dp(0.75f), paint);
            label(c, laneLabels[i], r + dp(8f), ly + dp(7f), SMALL, 0xFFB4C0D2, Paint.Align.LEFT);
        }
        // The next ring, as tall as it is.
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (g.resolved) {
                continue;
            }
            if (started) {
                int col = g.pickup == STAR ? 0xFFFFB02E : 0xFFF5C518;
                float half = (b - t) * RING_BAND;
                float gy = rowOn(t, b, altFor(g.speed));
                float top = Math.max(t, gy - half);
                float bot = Math.min(b, gy + half);
                paint.setColor((col & 0x00FFFFFF) | 0x2E000000);
                c.drawRect(l, top, r, bot, paint);
                paint.setColor(col);
                c.drawRect(l - dp(2f), top, l + dp(2f), bot, paint);
                c.drawRect(r - dp(2f), top, r + dp(2f), bot, paint);
                c.drawRect(l, top, l + dp(8f), top + dp(3f), paint);
                c.drawRect(r - dp(8f), top, r, top + dp(3f), paint);
                c.drawRect(l, bot - dp(3f), l + dp(8f), bot, paint);
                c.drawRect(r - dp(8f), bot - dp(3f), r, bot, paint);
            }
            break;
        }
        // You.
        float py = Math.max(t, Math.min(b, rowOn(t, b, altOfRow(judgedY))));
        int you = scrapeTime > 0.05f ? BAD : boosting() ? 0xFFFF8A3D : ACCENT;
        paint.setColor(0xFF0A1420);
        c.drawRect(l - dp(3f), py - dp(4.5f), r + dp(3f), py + dp(4.5f), paint);
        paint.setColor(you);
        c.drawRect(l - dp(3f), py - dp(2.5f), r + dp(3f), py + dp(2.5f), paint);
        path.rewind();
        path.moveTo(l + dp(9f), py - dp(9f));
        path.lineTo(l + dp(24f), py);
        path.lineTo(l + dp(9f), py + dp(9f));
        path.close();
        paint.setColor(0xFFF4F4F4);
        c.drawPath(path, paint);
        corridor(x);
    }

    private static float rowOn(float t, float b, float alt) {
        return b - (b - t) * alt;
    }

    /** Rock between two heights of the scale, its open faces lit. */
    private void rockBand(Canvas c, float l, float r, float t, float b, float hi, float lo) {
        float top = Math.max(t, rowOn(t, b, hi));
        float bot = Math.min(b, rowOn(t, b, lo));
        if (bot <= top) {
            return;
        }
        paint.setColor(ROCK_NEAR);
        c.drawRect(l, top, r, bot, paint);
        paint.setColor(ROCK_EDGE);
        if (top > t) {
            c.drawRect(l, top, r, Math.min(bot, top + dp(3f)), paint);
        }
        if (bot < b) {
            c.drawRect(l, Math.max(top, bot - dp(3f)), r, bot, paint);
        }
    }

    private void roadTag(Canvas c, float x0, float y, String road, String prize, int col) {
        float bw = dp(206f);
        float bh = dp(31f);
        paint.setColor(0xF2101722);
        c.drawRoundRect(x0, y - bh, x0 + bw, y + bh, dp(6f), dp(6f), paint);
        path.rewind();
        path.moveTo(x0 + dp(1f), y - dp(8f));
        path.lineTo(x0 - dp(9f), y);
        path.lineTo(x0 + dp(1f), y + dp(8f));
        path.close();
        c.drawPath(path, paint);
        paint.setColor(col);
        c.drawRoundRect(x0, y - bh, x0 + dp(5f), y + bh, dp(2f), dp(2f), paint);
        bold(c, road, x0 + dp(17f), y - dp(4f), 20f, col, Paint.Align.LEFT);
        label(c, prize, x0 + dp(17f), y + dp(20f), SMALL, TEXT, Paint.Align.LEFT);
    }

    /**
     * The rival when it is out of sight: a chevron with the gap, at the top when it is away down the
     * canyon and at the foot when it is behind you. And what it has to say, wherever it is.
     */
    private void drawRivalMark(Canvas c, float w, float h) {
        if (!started || finished) {
            return;
        }
        float gapM = (float) (rivalX - x);
        boolean ahead = gapM > 0f;
        boolean inSight = gapM > -SIGHT_BACK && gapM < SIGHT_AHEAD;
        float ex = w * (ahead ? 0.69f : 0.36f);
        float ey = ahead ? dp(34f) : h - dp(86f);
        if (!inSight && !over) {
            float dir = ahead ? -1f : 1f;
            long gap = Math.round(Math.abs(rivalX - x));
            if (gap != chevronKey) {
                chevronKey = gap;
                chevronText = gap + " m";
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xF2101722);
            c.drawRoundRect(ex - dp(26f), ey - dp(23f), ex + dp(104f), ey + dp(23f), dp(8f), dp(8f), paint);
            paint.setColor(0xFFE8557F);
            path.rewind();
            path.moveTo(ex, ey + dir * dp(13f));
            path.lineTo(ex - dp(13f), ey - dir * dp(9f));
            path.lineTo(ex, ey - dir * dp(3f));
            path.lineTo(ex + dp(13f), ey - dir * dp(9f));
            path.close();
            c.drawPath(path, paint);
            bold(c, chevronText, ex + dp(23f), ey + dp(8f), 19f, 0xFFFF9ABF, Paint.Align.LEFT);
        }
        if (sessionSeconds < rivalTauntUntil && !over) {
            float tw = textWide(rivalTaunt, 18f) + dp(34f);
            if (rivalTauntUntil != tauntSeenUntil) {
                tauntSeenUntil = rivalTauntUntil;
                tauntShownAt = sessionSeconds;
            }
            float age = (float) (sessionSeconds - tauntShownAt);
            float pop = 1f + 0.3f * Math.max(0f, 1f - age / 0.3f);
            float bx = inSight || ahead ? w * 0.66f : ex + dp(24f);
            float by = inSight ? h * 0.30f : ahead ? h * 0.24f : ey - dp(52f);
            c.save();
            c.scale(pop, pop, bx, by);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF1A1016);
            c.drawRoundRect(bx - tw / 2f, by - dp(22f), bx + tw / 2f, by + dp(18f), dp(12f), dp(12f), paint);
            bold(c, rivalTaunt, bx, by + dp(6f), 18f, 0xFFFF9ABF, Paint.Align.CENTER);
            c.restore();
        }
    }

    /**
     * The photo finish over the page: the shutter, then a print whose picture is the page itself -
     * both planes at the line, from the side, where they really were - in a white border with the
     * time, the medal and the margin along its foot.
     */
    private void drawPrint(Canvas c, float w, float h) {
        float age = (float) (sessionSeconds - finishAt);
        float cx = w * 0.17f;
        float cr = w * 0.83f;
        float cy = dp(88f);
        float cb = h - dp(46f);
        float edge = dp(14f);
        float foot = dp(98f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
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
        plate(c, w / 2f - line, cb + dp(5f), w / 2f + line, cb + dp(42f));
        bold(c, finishLine2, w / 2f, cb + dp(32f), 19f, 0xFFE6EDF7, Paint.Align.CENTER);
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

    /**
     * What the page needs, about 20 times a second. Heights are shares of the scale the rules judge
     * on (0 the slowest speed it takes, 1 the fastest); distances are metres of run.
     */
    private CharSequence state() {
        boolean live = started && !over && !finished;
        feed.setLength(0);
        feed.append('{');
        put("n", runNo, 0);
        put("s", finished ? 3 : over ? 2 : started ? 1 : 0, 0);
        put("x", x, 3);
        put("v", live ? boat.value() + (boosting() ? boostSpeed() : 0f) : 0f, 3);
        put("y", altOfRow(judgedY), 4);
        put("day", dayNow, 3);
        put("off", dayOffset, 0);
        put("p", strokePhase(), 3);
        put("u", pulling() ? 1 : 0, 0);
        put("w", speedShare(boat.value()), 3);
        put("b", boosting() ? 1 : 0, 0);
        put("st", streak, 0);
        put("l", lives, 0);
        put("h", sessionSeconds < hurtUntil ? 1 : 0, 0);
        put("im", sessionSeconds < graceUntil && !boosting() ? 1 : 0, 0);
        put("sc", touching ? (scrapeHigh ? 1 : -1) : 0, 0);
        put("m", finishMargin, 2);
        // The corridor, as heights: the floor and the roof before it narrows, and at its narrowest.
        float range = maxSpeed - minSpeed;
        feed.append(",\"c\":[");
        put(-0.6f / range, 4);
        feed.append(',');
        put(((float) profile.lowSpeed() - 0.3f - minSpeed) / range, 4);
        feed.append(',');
        put(1f + 0.6f / range, 4);
        feed.append(',');
        put(((float) profile.highSpeed() + 0.3f - minSpeed) / range, 4);
        feed.append("],\"r\":[");
        put(rivalX, 2);
        feed.append(',');
        put(live ? rivalSpeed : 0f, 3);
        feed.append(',');
        put(rivalAlt, 4);
        feed.append("],\"f\":[");
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (i > 0) {
                feed.append(',');
            }
            put(f.start, 2);
            feed.append(f.slot ? ",1," : ",0,").append(f.chosen);
        }
        feed.append("],\"q\":[");
        boolean first = true;
        for (int i = 0; i < gates.size(); i++) {
            Gate g = gates.get(i);
            if (g.at < x - 12) {
                continue;
            }
            if (!first) {
                feed.append(',');
            }
            first = false;
            put(g.at, 2);
            feed.append(',');
            put(altFor(g.speed), 4);
            feed.append(',').append(g.pickup).append(',').append(g.branch).append(',')
                    .append(!g.resolved ? 0 : g.skipped ? 3 : g.passed ? g.collected ? 4 : 1 : 2);
        }
        feed.append("]}");
        return feed;
    }

    /**
     * The bottom caption: what to do next. Same messages and the same order as before; the text
     * is rebuilt only when what it says changes, not formatted every frame.
     */
    private String caption(float speed, Gate next, Fork nextFork, float roofGap, float floorGap) {
        long key;
        if (!started) {
            key = 1L << 56;
            if (key != capKey) {
                capText = "TAKE A STROKE TO TAKE OFF  ·  " + Math.round(EXIT_METRES) + " m TO THE CANYON EXIT";
            }
            capColor = FAINT;
        } else if (over) {
            key = (2L << 56) + ((long) score << 32) + ((long) passed << 16) + Math.round(x);
            if (key != capKey) {
                capText = "DOWN  ·  score " + score + "  ·  " + passed + " gates, " + Math.round(x) + " m  ·  tap to fly again";
            }
            capColor = BAD;
        } else if (finished) {
            key = 3L << 56;
            capText = "";
            capColor = FAINT;
        } else if (boosting()) {
            key = 4L << 56;
            capText = "BOOST  -  THE ROCK CANNOT TOUCH YOU";
            capColor = 0xFFFF8A3D;
        } else if (scrapeTime > 0.05f) {
            // Covers the fork spire too, which is neither the roof nor the floor.
            key = (5L << 56) + (scrapeHigh ? 1 : 0);
            capText = scrapeHigh ? "SCRAPING THE ROOF - EASE OFF" : "SCRAPING ROCK - PULL UP";
            capColor = BAD;
        } else if (nextFork != null) {
            int d = Math.max(0, Math.round(nextFork.start - (float) x));
            key = (6L << 56) + ((long) (nextFork.slot ? 1 : 0) << 32) + d;
            if (key != capKey) {
                capText = String.format(java.util.Locale.US, "FORK IN %d m  ·  %s", d,
                        nextFork.slot ? "CLIMB FOR THE STARS, HOLD STEADY FOR THE SLOT, SETTLE FOR THE LOW"
                                : "CLIMB FOR THE HIGH ROAD, SETTLE FOR THE LOW");
            }
            capColor = 0xFFF5C518;
        } else if (roofGap < dp(28f)) {
            key = 7L << 56;
            capText = "ROOF CLOSING - EASE OFF";
            capColor = WARN;
        } else if (floorGap < dp(28f)) {
            key = 8L << 56;
            capText = "ROCK BELOW - PULL UP";
            capColor = WARN;
        } else if (next != null) {
            float diff = next.speed - speed;
            int d = Math.round(next.at - (float) x);
            if (Math.abs(diff) < 0.5f) {
                key = 9L << 56;
                capText = "LINED UP - HOLD IT";
                capColor = ACCENT;
            } else {
                // Keyed on the figure as printed, so it is formatted only when it changes.
                int tenths = Math.round(diff * 10f);
                key = ((diff > 0 ? 10L : 11L) << 56) + ((long) (tenths + 1000) << 24) + (d + 100000);
                if (key != capKey) {
                    capText = diff > 0
                            ? String.format(java.util.Locale.US, "CLIMB  +%.1f m/s  ·  %d m", diff, d)
                            : String.format(java.util.Locale.US, "DIVE  %.1f m/s  ·  %d m", diff, d);
                }
                capColor = WARN;
            }
        } else {
            key = 12L << 56;
            capText = "CLEAR SKIES";
            capColor = FAINT;
        }
        capKey = key;
        return capText;
    }

    /** Logical y to screen y through the main camera (the shake is left out: the HUD does not shake). */
    private float screenY(float ly) {
        return pivY + camZoom * (ly - pivY - camY);
    }

    /** Logical x to screen x through the main camera. */
    private float screenX(float lx) {
        return pivX + camZoom * (lx - pivX);
    }

    /**
     * Everything that moves with the stroke, stepped once a frame. Drawing only: the rules above
     * have already run on the unmoved altitude, so nothing here can change a pass, a fork or a
     * scrape.
     *
     * <p>The drive is read from {@link #strokePhase()} - rising means the handle is being pulled -
     * and turned into {@link #thrust}, which climbs within ~70 ms of the catch and bleeds away
     * through the recovery. From it: the plane lifts and pitches up, the prop surges, the smoke
     * swells, and the camera punches in; through the recovery it noses over and glides back down.
     */
    private void stepMotion(float dt, float w, float h, float speed, float speedNorm, float youX, float youY,
                            float ppm) {
        boolean live = started && !over && !finished;
        float p = strokePhase();
        boolean driveOn = live && dt > 0f && (p > lastStrokePhase + 1e-4f || p >= 0.999f);
        if (dt > 0f) {
            lastStrokePhase = p;
        }
        if (driveOn && !driveWasOn && sessionSeconds - lastCatchAt > 0.7) {
            lastCatchAt = sessionSeconds;
            catchFx(youX, youY + liftPx, speed, ppm);
        }
        driveWasOn = driveOn;
        thrust += ((driveOn ? 1f : 0f) - thrust) * Math.min(1f, dt * (driveOn ? 14f : 2.4f));
        float watts = status != null ? status.watts : 0f;
        float norm = watts / (float) Math.max(40.0, profile.typicalWatts());
        powerEnv = Math.max(Math.min(2f, norm), powerEnv - dt * 0.45f);

        // Honest near anything that is judged: within ~35 m of a ring or a fork, or close to rock,
        // the lift fades to nothing, so the plane is drawn exactly where the rules see it.
        float honest = 0f;
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (g.resolved) {
                continue;
            }
            honest = Math.max(honest, clamp01(1f - (g.at - (float) x - 8f) / 30f));
            break;
        }
        for (int i = 0; i < forks.size(); i++) {
            Fork f = forks.get(i);
            if (f.chosen < 0) {
                honest = Math.max(honest, clamp01(1f - (f.start - (float) x - 10f) / 35f));
            }
        }
        corridor(x);
        if (cFork != null) {
            honest = 1f;
        }
        float rockGap = Math.min(youY - yOf(cCeil), yOf(cFloor) - youY);
        honest = Math.max(honest, clamp01(1f - (rockGap - dp(30f)) / dp(60f)));
        float liftTarget = live ? -thrust * dp(26f) * (1f - honest) : 0f;
        // A damped spring, sub-stepped so a long frame cannot make it ring.
        float rem = dt;
        while (rem > 0f) {
            float st = Math.min(rem, 1f / 60f);
            liftVel += ((liftTarget - liftPx) * 70f - liftVel * 13f) * st;
            liftPx += liftVel * st;
            rem -= st;
        }
        float planeY = youY + liftPx;

        // Pitch: from the climb itself, plus the pull and the glide; a shudder after a miss.
        float climbVel = dt > 0f && lastPlaneY != 0f ? (lastPlaneY - planeY) / dt : 0f;
        lastPlaneY = planeY;
        float climbP = Math.max(-0.3f, Math.min(0.3f, climbVel / dp(300f)));
        float pitchT = climbP * 0.6f + (live ? thrust * 0.16f - (1f - thrust) * 0.07f : 0f);
        wobble = Math.max(0f, wobble - dt * 1.6f);
        pitchT += wobble * (float) Math.sin(sessionSeconds * 24.0) * 0.3f;
        visPitch += (pitchT - visPitch) * Math.min(1f, dt * 9f);
        float bankT = 0.28f + 0.18f * (float) Math.sin(sessionSeconds * 0.55) + (live ? (1f - thrust) * 0.12f : 0f);
        bank += (bankT - bank) * Math.min(1f, dt * 4f);
        propAngle += dt * 6.2832f * (9f + 8f * speedNorm + 16f * thrust);
        if (propAngle > 628.32f) {
            propAngle -= 628.32f;
        }

        // Camera: pivot on the plane, follow a third of its height so it stays clear of the HUD,
        // lean in toward a ring, and punch on catches and passes.
        pivX = youX;
        pivY = planeY;
        // Follow 40% of the plane's height, so at a typical altitude it sits ~0.39 h down the
        // screen, among the rock tops, and at its highest still clears the top HUD (~0.28 h).
        float camT = (planeY - h * 0.5f) * 0.4f;
        camY += (camT - camY) * Math.min(1f, dt * 2.2f);
        float ringNear = 0f;
        for (int gi = 0; gi < gates.size(); gi++) {
            Gate g = gates.get(gi);
            if (g.resolved) {
                continue;
            }
            float ahead = g.at - (float) x;
            ringNear = ahead > -3f ? clamp01(1f - (ahead - 4f) / 26f) : 0f;
            break;
        }
        camBase += (1f + 0.06f * ringNear - camBase) * Math.min(1f, dt * 2.5f);
        camPunch = Math.max(0f, camPunch - dt * (camPunch * 6f + 0.01f));
        camZoom = camBase + camPunch;

        // Smoke: a puff from the tail every 40 ms while flying.
        if (live) {
            trailClock += dt;
            if (trailClock >= 0.04f) {
                trailClock = 0f;
                float tx = planePtX(youX, -44f, -1f, visPitch, YOU_SCALE);
                float ty = planePtY(planeY, -44f, -1f, visPitch, YOU_SCALE);
                int i = trailHead;
                trailM[i] = (float) x + (tx - youX) / ppm;
                trailY[i] = ty;
                trailW[i] = trailWidthNow();
                trailT[i] = (float) sessionSeconds;
                trailBoost[i] = boostGlow > 0.3f;
                trailHead = (trailHead + 1) % TRAIL;
                trailCount = Math.min(TRAIL, trailCount + 1);
            }
        }
        // Ground rush: when you are low, the rock under you throws up dust.
        float ground = groundAt(youX, planeY, h, ppm);
        float prox = ground > planeY + dp(20f) ? clamp01(1f - (ground - planeY) / (h * 0.35f)) : 0f;
        if (live && prox > 0.15f) {
            dustClock += dt;
            float every = 0.06f / prox;
            int guard = 0;
            while (dustClock > every && guard++ < 4) {
                dustClock -= every;
                float r = (float) Math.random();
                float dx = youX - dp(80f) + r * dp(200f);
                float gy = groundAt(dx, planeY, h, ppm);
                if (gy < planeY + dp(20f)) {
                    continue;
                }
                dust.spawn(dx, gy - dp(2f), -speed * ppm * (0.5f + 0.5f * r), -dp(40f + 90f * r) * prox,
                        0.8f, dp(3f + 4f * r), 0xAAE0B58A, true);
            }
        } else {
            dustClock = 0f;
        }
        dust.step(dt, dp(260f));
    }

    /** How thick the smoke is right now: thin on the recovery, swelling with the drive and its power. */
    private float trailWidthNow() {
        float pw = Math.max(0.4f, Math.min(1.6f, 0.4f + 0.6f * powerEnv));
        return dp(3f) + dp(12f) * thrust * pw + boostGlow * dp(8f);
    }

    /** The catch: exhaust puffs, a shock ring off the propeller, and a small camera punch. */
    private void catchFx(float youX, float planeY, float speed, float ppm) {
        catchFxAt = sessionSeconds;
        camPunch = Math.max(camPunch, 0.016f);
        float ex = planePtX(youX, 18f, 9f, visPitch, YOU_SCALE);
        float ey = planePtY(planeY, 18f, 9f, visPitch, YOU_SCALE);
        for (int k = 0; k < 5; k++) {
            float r = (float) Math.random();
            dust.spawn(ex, ey, -speed * ppm * 0.6f - dp(40f + 70f * r), dp(-10f + 30f * r),
                    0.9f, dp(5f + 4f * r), 0x99ECE4DC, false);
        }
    }

    /** A ring of air thrown off the propeller at the catch, the visual beat of each stroke. */
    private void drawCatchRing(Canvas c, float youX, float planeY) {
        float age = (float) (sessionSeconds - catchFxAt);
        if (age > 0.4f || age < 0f) {
            return;
        }
        float e = age / 0.4f;
        float nx = planePtX(youX, 36f, 0f, visPitch, YOU_SCALE);
        float ny = planePtY(planeY, 36f, 0f, visPitch, YOU_SCALE);
        float ry = dp(50f) + e * dp(70f);
        float rx = ry * 0.32f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(5f) * (1f - e) + dp(1f));
        paint.setColor(((int) (0xC0 * (1f - e)) << 24) | 0xFFFFFF);
        c.drawOval(nx - rx - e * dp(30f), ny - ry, nx + rx - e * dp(30f), ny + ry, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A clean pass: a punch in, and the prize flies from the plane to the score. */
    private void ringPassFx(float youX, float youY, int col) {
        camPunch = Math.max(camPunch, 0.045f);
        int i = tokNext;
        tokNext = (tokNext + 1) % TOKENS;
        tokX[i] = page.covers() ? getWidth() * PAGE_X : screenX(youX) + shake.dx;
        tokY[i] = page.covers() ? getHeight() * PAGE_Y : screenY(youY + liftPx) + shake.dy;
        tokAge[i] = 0f;
        tokCol[i] = col;
    }

    /** A miss: red shards off the ring, a shudder through the plane, and the word. */
    private void ringMissFx(float youX, float youY, float gy) {
        wobble = 1f;
        fx.burst(youX + dp(10f), gy, 26, dp(220f), 0.7f, dp(4f), 0xFFF0655D, false);
        popup("MISSED", BAD, youY);
    }

    /** Prizes in flight to the score, on an arc; the score pops as each lands. */
    private void drawTokens(Canvas c, float w, float dt) {
        float tx = w / 2f;
        float ty = dp(22f);
        for (int i = 0; i < TOKENS; i++) {
            if (tokAge[i] < 0f) {
                continue;
            }
            tokAge[i] += dt;
            float t = tokAge[i] / 0.6f;
            if (t >= 1f) {
                tokAge[i] = -1f;
                scorePop = 1f;
                continue;
            }
            float e = t * t;
            float px = tokX[i] + (tx - tokX[i]) * e;
            float py = tokY[i] + (ty - tokY[i]) * e - (float) Math.sin(Math.PI * t) * dp(90f);
            Fx.glow(c, px, py, dp(34f), (tokCol[i] & 0x00FFFFFF) | 0xAA000000);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(tokCol[i]);
            c.drawCircle(px, py, dp(9f), paint);
            paint.setColor(0xCCFFFFFF);
            c.drawCircle(px - dp(2.5f), py - dp(2.5f), dp(3f), paint);
        }
    }

    /** The score, popping when a prize lands or it changes; a streak badge that pops on each gain. */
    private void drawScore(Canvas c, float w, float dt) {
        boolean inFlight = false;
        for (int i = 0; i < TOKENS; i++) {
            if (tokAge[i] >= 0f) {
                inFlight = true;
                break;
            }
        }
        if (score != shownScore) {
            shownScore = score;
            if (!inFlight) {
                scorePop = 1f;
            }
        }
        if (streak != shownStreak) {
            if (streak > shownStreak && streak >= 2) {
                streakPop = 1f;
            }
            shownStreak = streak;
        }
        scorePop = Math.max(0f, scorePop - dt * 4f);
        streakPop = Math.max(0f, streakPop - dt * 3f);
        long sk = ((long) score << 32) + ((long) passed << 12) + Math.min(4095, streak);
        if (sk != scoreKey) {
            scoreKey = sk;
            scoreText = String.valueOf(score);
            gatesText = passed + (passed == 1 ? " GATE" : " GATES");
            scoreSub = streak >= 2 ? "SCORE  ·  " + passed + " GATES  ·  STREAK x" + streak
                    : "SCORE  ·  " + passed + " GATES";
        }
        float pop = 1f + 0.4f * scorePop * scorePop;
        c.save();
        c.scale(pop, pop, w / 2f, dp(onPage ? 26f : 22f));
        if (scorePop > 0.05f) {
            Fx.glow(c, w / 2f, dp(onPage ? 26f : 20f), dp(46f), ((int) (0x90 * scorePop) << 24) | 0xF5C518);
        }
        bold(c, scoreText, w / 2f, dp(onPage ? 37f : 30f), onPage ? 30f : 24f, scorePop > 0.3f ? 0xFFFFE7A0 : TEXT, Paint.Align.CENTER);
        c.restore();
        if (onPage) {
            // One line of it: a taller plate would stand in front of a high ring.
            label(c, "SCORE", w / 2f - dp(52f), dp(35f), SMALL, 0xFFC6D0DF, Paint.Align.RIGHT);
            label(c, gatesText, w / 2f + dp(52f), dp(35f), SMALL, 0xFFC6D0DF, Paint.Align.LEFT);
        } else {
            label(c, scoreSub, w / 2f, dp(44f), 8.5f, streak >= 3 ? 0xFFF5C518 : FAINT, Paint.Align.CENTER);
        }
        if (streak >= 2) {
            if (streak != streakKey) {
                streakKey = streak;
                streakText = "x" + streak;
            }
            float bx = w / 2f + dp(onPage ? 204f : 92f);
            float by = dp(onPage ? 33f : 26f);
            float sp = 1f + 0.6f * streakPop * streakPop;
            c.save();
            c.scale(sp, sp, bx, by);
            Fx.glow(c, bx, by - dp(6f), dp(40f), ((int) (0x50 + 0x80 * streakPop) << 24) | 0xF5C518);
            bold(c, streakText, bx, by + dp(4f), onPage ? 25f : 20f, 0xFFF5C518, Paint.Align.CENTER);
            c.restore();
        }
    }

    /** The shutter, then the print. */
    private void drawPhotoFinish(Canvas c, float w, float h) {
        float age = (float) (sessionSeconds - finishAt);
        float flash = Math.max(0f, 1f - age / 0.45f);
        map.photoFinish(c, w, h, flash, finishTitle, finishMedal, finishTimeText, finishLine1, finishLine2,
                ACCENT, 0xFFE8557F, finishMargin, finishSeconds);
    }

    /**
     * The light along the canyon route, shared by FLY and DRIVE: afternoon to golden hour to
     * sunset to dusk as the run gets longer. Progress is quantised so the sky gradient is rebuilt a
     * few dozen times a run, not every frame.
     */
    static final class Daylight {
        /** Metres of run at which the sun reaches the rim. */
        private static final double SUNSET_METRES = 1800.0;
        private static final float MAX_T = 1.3f;
        private static final float[] KEY_T = {0f, 0.45f, 0.8f, 1.0f, 1.3f};
        private static final int[] TOP = {0xFF3A6EA5, 0xFF2D5486, 0xFF1B3358, 0xFF2A2352, 0xFF0E0C24};
        private static final int[] HORIZON = {0xFFF2D09A, 0xFFF0A860, 0xFFE07A3F, 0xFFD9553A, 0xFF6A2E4C};
        private static final int[] SUN = {0xFFFFF4D6, 0xFFFFE2A8, 0xFFFFC27A, 0xFFFF8A4A, 0xFFC0452E};
        private static final String[] PHASES = {"AFTERNOON", "GOLDEN HOUR", "SUNSET", "DUSK"};

        private Daylight() {
        }

        /** 0 at the start of a run, 1 at sunset, up to 1.3 at dusk; quantised to 1/40. */
        static float progress(double metres) {
            float t = (float) Math.min(MAX_T, Math.max(0.0, metres / SUNSET_METRES));
            return Math.round(t * 40f) / 40f;
        }

        static int top(float t) {
            return keyed(TOP, t);
        }

        static int horizon(float t) {
            return keyed(HORIZON, t);
        }

        static int sun(float t) {
            return keyed(SUN, t);
        }

        /** How far the sun has sunk: 0 high, 1 at the rim, past 1 behind it. */
        static float sunDrop(float t) {
            return Math.min(1.25f, t);
        }

        /** 0..1: how much the land is darkened toward dusk. */
        static float shade(float t) {
            return Math.min(1f, Math.max(0f, (t - 0.3f) / 1.0f)) * 0.75f;
        }

        /** Star brightness, 0 until just after sunset. */
        static float stars(float t) {
            return Math.min(1f, Math.max(0f, (t - 1.0f) / 0.25f));
        }

        static int phaseIndex(float t) {
            return t < 0.4f ? 0 : t < 0.8f ? 1 : t < 1.08f ? 2 : 3;
        }

        static String phaseName(int i) {
            return PHASES[Math.max(0, Math.min(PHASES.length - 1, i))];
        }

        private static int keyed(int[] cols, float t) {
            for (int i = 1; i < KEY_T.length; i++) {
                if (t <= KEY_T[i]) {
                    return blend(cols[i - 1], cols[i], (t - KEY_T[i - 1]) / (KEY_T[i] - KEY_T[i - 1]));
                }
            }
            return cols[cols.length - 1];
        }

        static int blend(int a, int b, float t) {
            t = Math.max(0f, Math.min(1f, t));
            int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
            int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
            int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
            return 0xFF000000 | (r << 16) | (g << 8) | bl;
        }
    }
}
