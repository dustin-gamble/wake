package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import java.util.Arrays;
import java.util.Locale;

/**
 * STROKE COACH: the shape of every stroke, against your best one, with one thing to work on.
 *
 * <p>Built on {@link PulseMeter}: each drive's <em>power</em> curve at 100 ms resolution. Nothing else
 * on this machine can show it - the monitor's own readings refresh once a stroke at best.
 *
 * <p>Power, not paddle speed. The first version drew speed, and on the tablet every stroke scored
 * "peak arrives late" with the peak at 100%: a paddle keeps accelerating for as long as the hand
 * pushes harder than the water drags, so its speed always peaks at the very end of the drive. The
 * coaching question - where in the drive the effort peaks - is answered by power. Before energy is
 * measured, the paddle's acceleration is used instead, which peaks at the same moment force does.
 *
 * <p>Per stroke it scores three things, 0-100: how closely the drive's shape matches your best
 * stroke, how near the drive:recovery ratio is to the coaching target of 1:2, and how consistent the
 * last eight strokes were. The best stroke is the most powerful one with a sensible ratio, kept
 * across sessions. One tip at a time, the most important first.
 *
 * <p>3.20 additions, all drawn and tapped inside this view (no header chips):
 * <ul>
 *   <li><b>Best vs latest</b> - two panels side by side that replay both drives at their real
 *   durations, a playhead sweeping catch to finish, so a slower or later-peaking drive is visible
 *   as it happens.</li>
 *   <li><b>Drills</b> - tap a drill: ten strokes, each judged pass/fail as it lands, eight to pass.
 *   The drill ends early once eight is out of reach, so every stroke matters.</li>
 *   <li><b>Stick rower</b> - legs, back and arms sequence through the drive at the pace of your own
 *   last stroke (drive time, recovery time and how the handle travel accumulated through the drive),
 *   and a short stroke shows as a figure that does not compress fully at the catch.</li>
 *   <li><b>Consistency map</b> - every stroke of the session as one column of its power curve, so a
 *   settled piece reads as smooth horizontal bands, with the stroke score underneath.</li>
 *   <li><b>Drive length</b> - with the handle calibrated ({@code cal.handle}), each stroke's length
 *   against your own reach, learned across sessions.</li>
 * </ul>
 *
 * <p>3.23 additions, all drawn and tapped inside this view:
 * <ul>
 *   <li><b>One live cue</b> - the worst fault in your stroke, held on screen until <em>three</em>
 *   clean strokes retire it, then celebrated and replaced by the next one. The old tip line changed
 *   every stroke and so could never be worked on.</li>
 *   <li><b>The challenge</b> - a sixth chip beside the drills: hold a 90% shape match for twenty
 *   strokes. One stroke under 90% and the chain breaks back to zero, which is the stake.</li>
 *   <li><b>Badges in a skill tree</b> - nine badges across five tiers, unlocked by the drills, the
 *   session's consistency and the challenge. Locked ones show what they need and how far along you
 *   are; earning one stops the screen.</li>
 *   <li><b>Weekly report card</b> - this week graded against last week, per category, with the bars
 *   growing into place and the deltas called out.</li>
 *   <li><b>Best session, not just best stroke</b> - the average shape of your best session is kept
 *   and drawn as a third curve on the latest panel, with a live TODAY vs BEST SESSION strip.</li>
 * </ul>
 * The bottom band pages between the consistency map, the skill tree and the report card.
 *
 * <p>3.26 animation pass: <b>the stroke is the hero</b>. The stick rower grew from a corner panel
 * into a full figure on a WaterRower-style erg - ankle, knee, hip, shoulder, elbow, handle, strap -
 * taking the top left of the screen, with a hollow IDEAL ghost caught at the same instant, driving
 * for the same time with an even handle speed and recovering at 1:2. Early or late swing and a
 * rushed or sat-on slide show as the two figures coming apart. The working segment lights up,
 * brighter the harder the paddle is accelerating; the handle leaves a trail as wide as the effort;
 * the strap goes taut on the drive and sags on the recovery; the paddle turns in the tank at the
 * measured rate. The live cue is pinned to the body part it is about and lights when its moment
 * comes round. Each stroke's score flies from the handle to its card. Every figure, chart, drill,
 * badge and tab is still drawn and tappable around it; no measurement, score or threshold changed.
 */
final class StrokeCoachGame extends GameView {

    private static final int SHAPE = 32;
    private static final int RECENT = 8;
    private static final int SCORES = 30;
    /** Strokes kept on the consistency map; older ones scroll off the left. */
    private static final int MAP = 240;
    /** Map rows: the power curve, one gap row, then four rows of stroke score. */
    private static final int MAP_ROWS = SHAPE + 5;

    // Drills: ten strokes, eight to pass.
    private static final int DRILL_STROKES = 10;
    private static final int DRILL_PASS = 8;
    private static final String[] DRILL_NAME = {"LEGS FIRST", "RATIO 1:2", "SAME STROKE", "PRESSURE", "FULL REACH"};
    private static final String[] DRILL_KEY = {"legs", "ratio", "same", "pressure", "reach"};
    private static final int DRILL_LEGS = 0;
    private static final int DRILL_RATIO = 1;
    private static final int DRILL_SAME = 2;
    private static final int DRILL_PRESSURE = 3;
    private static final int DRILL_REACH = 4;

    /** The challenge sits beside the drills as a sixth chip: hold the shape for twenty strokes. */
    private static final int CHALLENGE = DRILL_NAME.length;
    private static final int CHIPS = DRILL_NAME.length + 1;
    private static final int CHALLENGE_TARGET = 20;
    private static final float CHALLENGE_MATCH = 90f;

    // One live cue at a time, held until three clean strokes retire it.
    private static final int CUE_NONE = -1;
    private static final int CUE_LATE = 0;
    private static final int CUE_EARLY = 1;
    private static final int CUE_RUSH = 2;
    private static final int CUE_SHORT = 3;
    private static final int CUE_PAUSE = 4;
    private static final int CUE_VARY = 5;
    private static final int CUE_FADE = 6;
    private static final int CUES = 7;
    private static final int CUE_CLEAN_NEEDED = 3;
    private static final String[] CUE_TITLE = {
            "LEGS FIRST", "FINISH IT", "SLOW THE SLIDE", "REACH FURTHER",
            "KEEP IT MOVING", "SAME STROKE", "MORE PRESSURE"};
    private static final String[] CUE_BODY = {
            "Your power peaks late. Drive with the legs first, then swing the back, then draw the arms.",
            "Your power peaks too early. Keep pushing all the way through to the finish.",
            "You are rushing back to the catch. Let the slide take about twice as long as the drive.",
            "You are stopping short of your own reach. Come all the way up the slide at the catch.",
            "You are sitting at the catch. Take the next stroke sooner and keep the boat running.",
            "Every stroke is a different shape. Settle down and repeat the last one exactly.",
            "The pressure has dropped. Lengthen the stroke and push harder through the water."};
    private static final String[] CUE_DONE = {
            "LEGS LEADING", "DRIVING THROUGH", "SLIDE UNDER CONTROL", "FULL LENGTH",
            "BOAT MOVING", "REPEATABLE", "PRESSURE BACK"};

    // Badges: a small skill tree, five tiers deep. A badge needs its own feat and its prerequisites.
    private static final int BADGES = 9;
    private static final String[] BADGE_NAME = {
            "LEGS FIRST", "RHYTHM", "FULL REACH", "REPEATER", "PRESSURE",
            "STEADY", "FLAWLESS", "LOCKED IN", "STROKE MASTER"};
    private static final String[] BADGE_NEED = {
            "Pass the LEGS FIRST drill", "Pass the RATIO 1:2 drill", "Pass the FULL REACH drill",
            "Pass the SAME STROKE drill", "Pass the PRESSURE drill",
            "80% session consistency over 30 strokes", "Take any drill to 10 out of 10",
            "Hold a 90% shape match for 20 strokes", "Earn every other badge"};
    /** Which drill earns each badge, or -1 when the feat is something else. */
    private static final int[] BADGE_DRILL = {
            DRILL_LEGS, DRILL_RATIO, DRILL_REACH, DRILL_SAME, DRILL_PRESSURE, -1, -1, -1, -1};
    private static final int[] BADGE_TIER = {0, 0, 0, 1, 1, 2, 2, 3, 4};
    private static final int[] BADGE_PREREQ = {0, 0, 0, 1, 2, 8, 16, 32 | 64, 255};
    private static final int BADGE_TIERS = 5;
    private static final int BADGE_STEADY = 5;
    private static final int BADGE_FLAWLESS = 6;
    private static final int BADGE_LOCKED_IN = 7;
    private static final int BADGE_MASTER = 8;
    /** Session consistency and stroke count the STEADY badge asks for. */
    private static final float STEADY_PERCENT = 80f;
    private static final int STEADY_STROKES = 30;

    // Bottom band pages.
    private static final int PAGE_MAP = 0;
    private static final int PAGE_SKILLS = 1;
    private static final int PAGE_REPORT = 2;
    private static final String[] PAGE_NAME = {"MAP", "SKILLS", "REPORT"};
    /** Report card rows: shape, consistency, ratio and overall score. */
    private static final String[] REPORT_ROW = {"SHAPE MATCH", "CONSISTENCY", "RATIO 1:2", "STROKE SCORE"};

    private final PersonalBests bests;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint();
    private final Path path = new Path();

    // 3.25 graphics pass: the glass-instrument look. Every gradient comes from a small cache keyed
    // by its geometry and colours, so a steady frame allocates nothing.
    private final Paint fxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ovalRect = new RectF();
    private static final int SHADER_SLOTS = 64;
    private final long[] shaderKeys = new long[SHADER_SLOTS];
    private final Shader[] shaderCache = new Shader[SHADER_SLOTS];
    private int shaderCount;
    private int shaderNext;
    private static final int GRAD_TWO = 0;
    private static final int GRAD_THREE = 1;
    private static final int GRAD_BAND = 2;
    private static final int GRAD_RADIAL = 3;
    private static final int PANEL_TOP = 0xFF142030;
    private static final int PANEL_MID = 0xFF0D1522;
    private static final int PANEL_BOT = 0xFF0A101A;
    /** The score bar, eased so a new score slides in rather than jumping. */
    private float scoreBarShown;

    private final float[] best = new float[SHAPE];
    private boolean hasBest;
    private float bestPower;
    private float bestDriveSec;
    private float bestLength = Float.NaN;
    private final float[][] recent = new float[RECENT][SHAPE];
    private int recentCount;
    private final float[] scores = new float[SCORES];
    private int scoreCount;
    private int scoreHead;
    private PulseMeter.Stroke lastSeen;

    private float lastScore;
    private float similarity;
    private float ratioScore;
    private float consistency;
    private float peakPos;
    private int strokes;
    private float scoreSum;

    // Latest stroke, as the replay and the stick rower use it.
    private float lastDriveSec;
    private float lastRecoverySec;
    private float lastPower = Float.NaN;
    private float lastLength = Float.NaN;
    /** Handle travel through the last drive, 0..1, from the paddle rates: the figure's pacing. */
    private final float[] travel = new float[SHAPE];
    private boolean hasTravel;
    private final float[] scratch = new float[SHAPE];

    // Replay of best and latest, side by side.
    private float replayClock;
    private float latestFlash;

    // Drive length against the rower's reach.
    private final float[] lengths = new float[MAP];
    private int lengthCount;
    private final float[] lengthSorted = new float[MAP];
    private float sessionReachP90 = Float.NaN;
    private float storedReach;
    private float lengthShown;

    // Consistency map.
    private final float[][] mapShapes = new float[MAP][SHAPE];
    private final float[] mapScores = new float[MAP];
    private int mapCount;
    private final float[] sessionMean = new float[SHAPE];
    private float sessionConsistency = Float.NaN;
    private final int[] mapPixels = new int[MAP * MAP_ROWS];
    private Bitmap mapBitmap;
    private boolean mapDirty;
    private final Rect mapSrc = new Rect();
    private final RectF mapDst = new RectF();
    /** Reused for every arc drawn in the skill tree - nothing is allocated in the frame loop. */
    private final RectF arcRect = new RectF();
    private final int[] heat = new int[64];

    // Drills.
    private int drill = -1;
    private int drillDone;
    private int drillPassed;
    private final boolean[] drillResults = new boolean[DRILL_STROKES];
    private String drillVerdict = "";
    private float stampTimer;
    private boolean stampPassed;
    private String stampText = "";
    private float lastJudgeTimer;
    private boolean lastJudgePass;
    private final float[] chipL = new float[CHIPS];
    private final float[] chipT = new float[CHIPS];
    private final float[] chipR = new float[CHIPS];
    private final float[] chipB = new float[CHIPS];
    private final float[] stopHit = new float[4];
    /** Drill bests and the session record, read once per session rather than from prefs every frame. */
    private final float[] drillBest = new float[DRILL_NAME.length];
    private float bestSessionScore = Float.NaN;

    // The challenge: hold a 90% shape match for twenty strokes, a miss breaks the chain.
    private boolean challengeOn;
    private int challengeRun;
    private int challengeBestRun;
    private float challengeRecord = -1f;
    private float challengeFlash;
    private float challengeBreak;
    private boolean challengeLastPass;
    private float challengeMatchShown;

    // One live cue at a time.
    private int cue = CUE_NONE;
    private int cueClean;
    private int cueStrokes;
    private float cueSeverity;
    private int cueFixedIndex = CUE_NONE;
    private float cueFixedTimer;
    private int cuesFixed;
    private float cueArrive;
    private final float[] cueSev = new float[CUES];

    // Badges.
    private int badges;
    private int badgeBanner = -1;
    private float badgeBannerTimer;
    /** A badge earned but not yet looked at, so the SKILLS tab keeps asking to be opened. */
    private boolean badgeUnseen;
    private final float[] badgeFlash = new float[BADGES];
    private final float[] badgeX = new float[BADGES];
    private final float[] badgeY = new float[BADGES];
    private final Fx.Particles confetti = new Fx.Particles();

    // Best session, not just best stroke.
    private boolean hasBestSession;
    private final float[] bestSessionShape = new float[SHAPE];
    private float bsScore;
    private float bsPower;
    private float bsDrive;
    private float bsRatio;
    private float bsConsistency;
    private int bsStrokes;
    private long bsDay;
    private float sessionMatch = Float.NaN;
    private float sessionPowerSum;
    private int sessionPowerCount;
    private float sessionRatioSum;
    private float sessionDriveSum;
    /** Eased figures for the TODAY vs BEST SESSION strip, so the bars move rather than jump. */
    private final float[] compareShown = new float[4];

    // Weekly report card.
    private long weekIndex;
    private long prevWeekIndex = Long.MIN_VALUE;
    /** strokes, score sum, shape sum, consistency sum, ratio-score sum, drills passed, minutes. */
    private final float[] week = new float[7];
    private final float[] prevWeek = new float[7];
    private float weekSavedStrokes;
    /** Eased report bars, this week then last week. */
    private final float[] reportShown = new float[REPORT_ROW.length];

    // Bottom band paging.
    private int page = PAGE_MAP;
    private float pageAnim;
    private final float[] tabL = new float[PAGE_NAME.length];
    private final float[] tabT = new float[PAGE_NAME.length];
    private final float[] tabR = new float[PAGE_NAME.length];
    private final float[] tabB = new float[PAGE_NAME.length];

    StrokeCoachGame(Context context, PersonalBests bests) {
        super(context);
        this.bests = bests;
        bitmapPaint.setFilterBitmap(false);
        // render() paints every pixel (the baked backdrop is opaque), so a view background would
        // only be one more full-screen fill for the GPU.
        setBackground(null);
        // Heat ramp for the consistency map: navy, blue, teal, then warm at full power.
        int[] stops = {0xFF0B1220, 0xFF26407A, 0xFF6F8CFF, 0xFF35D0BA, 0xFFF0E27A};
        for (int i = 0; i < heat.length; i++) {
            float f = i / (heat.length - 1f) * (stops.length - 1);
            int a = Math.min(stops.length - 2, (int) f);
            heat[i] = mix(stops[a], stops[a + 1], f - a);
        }
    }

    @Override
    protected void onStart() {
        recentCount = 0;
        scoreCount = 0;
        scoreHead = 0;
        strokes = 0;
        scoreSum = 0;
        mapCount = 0;
        lengthCount = 0;
        sessionReachP90 = Float.NaN;
        sessionConsistency = Float.NaN;
        hasTravel = false;
        drill = -1;
        stampTimer = 0;
        challengeOn = false;
        challengeRun = 0;
        challengeBestRun = 0;
        challengeBreak = 0f;
        challengeFlash = 0f;
        challengeMatchShown = 0f;
        cue = CUE_NONE;
        cueClean = 0;
        cueStrokes = 0;
        cueFixedIndex = CUE_NONE;
        cueFixedTimer = 0f;
        cuesFixed = 0;
        sessionPowerSum = 0f;
        sessionPowerCount = 0;
        sessionRatioSum = 0f;
        sessionDriveSum = 0f;
        sessionMatch = Float.NaN;
        weekSavedStrokes = 0f;
        badgeBanner = -1;
        badgeBannerTimer = 0f;
        badgeUnseen = false;
        Arrays.fill(badgeFlash, 0f);
        Arrays.fill(compareShown, 0f);
        Arrays.fill(reportShown, 0f);
        page = PAGE_MAP;
        pageAnim = 0f;
        flyT = -1f;
        scoreShown = false;
        scorePop = 0f;
        captionsDirty = true;
        metricStroke = null;
        metricStrokes = -1;
        celebratedFixes = 0;
        trailCount = 0;
        Arrays.fill(mapPixels, 0);
        mapDirty = true;
        String saved = bests.getString("coach.best.power");
        hasBest = false;
        if (saved != null) {
            String[] parts = saved.split(",");
            if (parts.length == SHAPE) {
                try {
                    for (int i = 0; i < SHAPE; i++) {
                        best[i] = Float.parseFloat(parts[i]);
                    }
                    hasBest = true;
                    bestPower = bests.get("coach.bestPower", 0f);
                } catch (NumberFormatException ignored) {
                    hasBest = false;
                }
            }
        }
        // Best strokes saved before 3.20 have no duration; 0.9 s is a typical drive on this machine.
        bestDriveSec = bests.get("coach.best.drive", 0.9f);
        // Stored as -1 when the best stroke had no measured length, so a stale length never shows.
        float savedLength = bests.get("coach.best.length", -1f);
        bestLength = savedLength > 0 ? savedLength : Float.NaN;
        for (int i = 0; i < DRILL_KEY.length; i++) {
            String key = "coach.drill." + DRILL_KEY[i];
            drillBest[i] = bests.has(key) ? bests.get(key, 0f) : -1f;
        }
        bestSessionScore = bests.has("coach.score") ? bests.get("coach.score", 0f) : Float.NaN;
        storedReach = bests.get("coach.reach", 0f);
        challengeRecord = bests.has("coach.challenge") ? bests.get("coach.challenge", 0f) : -1f;
        badges = Math.round(bests.get("coach.badges", 0f));
        loadBestSession();
        loadWeek();
        checkBadges(false);
    }

    @Override
    protected void onStop() {
        if (strokes >= 20) {
            bests.recordHighest("coach.score", scoreSum / strokes);
            saveBestSessionIfBetter();
        }
        // Learn the rower's reach slowly across sessions, from this session's 90th percentile.
        if (lengthCount >= 20 && !Float.isNaN(sessionReachP90)) {
            float reach = storedReach > 0 ? 0.7f * storedReach + 0.3f * sessionReachP90 : sessionReachP90;
            bests.putFloat("coach.reach", reach);
            storedReach = reach;
        }
        week[6] += (float) (activeSeconds / 60.0);
        saveWeek();
        // 3.29: let the baked layers go with the screen; they are rebuilt on the next visit.
        backdrop = null;
        backdropCanvas = null;
        glassBakedCount = -1;
        for (int i = 0; i < 2; i++) {
            replayChrome[i].drop();
            replayReveal[i].drop();
        }
        traceLayer.drop();
    }

    @Override
    protected void onStatusChanged(S4Protocol.Status s) {
        PulseMeter.Stroke stroke = s.meter.lastStroke;
        if (stroke == null || stroke == lastSeen) {
            return;
        }
        lastSeen = stroke;
        if (stroke.driveRates.length < 3) {
            return;
        }
        analyse(stroke, s);
    }

    /** The effort through the drive: power when measured, else acceleration of the paddle. */
    private static float[] effortCurve(PulseMeter.Stroke stroke) {
        if (stroke.drivePower != null && stroke.drivePower.length == stroke.driveRates.length) {
            return stroke.drivePower;
        }
        float[] r = stroke.driveRates;
        float[] a = new float[r.length];
        for (int i = 0; i < r.length; i++) {
            float before = i > 0 ? r[i - 1] : r[i];
            float after = i + 1 < r.length ? r[i + 1] : r[i];
            a[i] = Math.max(0f, after - before);
        }
        return a;
    }

    private void analyse(PulseMeter.Stroke stroke, S4Protocol.Status s) {
        float[] shape = resample(effortCurve(stroke));
        int peakIndex = 0;
        for (int i = 1; i < SHAPE; i++) {
            if (shape[i] > shape[peakIndex]) {
                peakIndex = i;
            }
        }
        peakPos = peakIndex / (SHAPE - 1f);
        float ratio = stroke.driveSeconds > 0 ? (float) (stroke.recoverySeconds / stroke.driveSeconds) : 0f;
        float power = !Double.isNaN(stroke.averagePowerW) ? (float) stroke.averagePowerW : s.watts;
        float length = !Double.isNaN(stroke.driveLengthM) ? (float) stroke.driveLengthM : Float.NaN;
        float prevDev = recentCount >= 1 ? meanAbs(shape, recent[0]) : Float.NaN;

        System.arraycopy(recent, 0, recent, 1, RECENT - 1);
        recent[0] = shape;
        recentCount = Math.min(RECENT, recentCount + 1);

        lastDriveSec = (float) stroke.driveSeconds;
        lastRecoverySec = (float) stroke.recoverySeconds;
        lastPower = power;
        lastLength = length;
        computeTravel(stroke.driveRates);
        replayClock = 0f;
        latestFlash = 1f;

        similarity = hasBest ? 100f * (1f - meanAbs(shape, best) * 1.6f) : 70f;
        ratioScore = 100f - Math.min(100f, Math.abs(ratio - 2f) * 60f);
        consistency = 100f;
        if (recentCount >= 3) {
            Arrays.fill(scratch, 0f);
            for (int k = 0; k < recentCount; k++) {
                for (int i = 0; i < SHAPE; i++) {
                    scratch[i] += recent[k][i] / recentCount;
                }
            }
            float dev = 0f;
            for (int k = 0; k < recentCount; k++) {
                dev += meanAbs(recent[k], scratch);
            }
            consistency = 100f * (1f - dev / recentCount * 3f);
        }
        similarity = clamp100(similarity);
        consistency = clamp100(consistency);
        lastScore = 0.4f * similarity + 0.3f * ratioScore + 0.3f * consistency;
        // Display only: the score leaves the handle and lands on its card.
        flyText = String.valueOf(Math.round(lastScore));
        captionsDirty = true;
        if (!Float.isNaN(heroHandleX) && scoreCardX > 0f) {
            flyX0 = heroHandleX;
            flyY0 = heroHandleY;
            flyT = 0f;
        } else {
            landScore();
        }

        scores[scoreHead] = lastScore;
        scoreHead = (scoreHead + 1) % SCORES;
        scoreCount = Math.min(SCORES, scoreCount + 1);
        strokes++;
        scoreSum += lastScore;

        if (!Float.isNaN(length)) {
            addLength(length);
        }
        addToMap(shape, lastScore);

        if (ratio >= 1.3f && ratio <= 3.5f && power > bestPower) {
            bestPower = power;
            System.arraycopy(shape, 0, best, 0, SHAPE);
            hasBest = true;
            bestDriveSec = lastDriveSec;
            bestLength = length;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < SHAPE; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(String.format(Locale.US, "%.3f", best[i]));
            }
            bests.putString("coach.best.power", sb.toString());
            bests.putFloat("coach.bestPower", bestPower);
            bests.putFloat("coach.best.drive", bestDriveSec);
            bests.putFloat("coach.best.length", Float.isNaN(length) ? -1f : length);
        }

        // Session aggregates: what the best-session comparison and the report card are built from.
        if (!Float.isNaN(power) && power > 0) {
            sessionPowerSum += power;
            sessionPowerCount++;
        }
        if (ratio > 0) {
            sessionRatioSum += ratio;
        }
        sessionDriveSum += lastDriveSec;
        if (hasBestSession && mapCount >= 3) {
            sessionMatch = clamp100(100f * (1f - meanAbs(sessionMean, bestSessionShape) * 1.6f));
        }

        week[0] += 1f;
        week[1] += lastScore;
        week[2] += similarity;
        week[3] += consistency;
        week[4] += ratioScore;
        // A prefs write every stroke would be wasteful; every 25 keeps a killed session honest.
        if (week[0] - weekSavedStrokes >= 25f) {
            weekSavedStrokes = week[0];
            saveWeek();
        }

        if (drill >= 0) {
            judgeDrill(ratio, power, length, prevDev);
        } else if (challengeOn) {
            judgeChallenge();
        }

        updateCue(ratio, power, length);
        checkBadges(true);
    }

    /* ---------- one live cue at a time ---------- */

    /**
     * Scores every fault this stroke has, keeps working on the worst one, and only retires it after
     * {@link #CUE_CLEAN_NEEDED} clean strokes in a row - so a cue can actually be worked on, where
     * the old tip line changed every stroke and none of them stuck.
     */
    private void updateCue(float ratio, float power, float length) {
        Arrays.fill(cueSev, 0f);
        float reach = reachTarget();
        if (peakPos > 0.62f) {
            cueSev[CUE_LATE] = (peakPos - 0.62f) * 260f;
        }
        if (peakPos < 0.22f) {
            cueSev[CUE_EARLY] = (0.22f - peakPos) * 260f;
        }
        if (ratio > 0 && ratio < 1.5f) {
            cueSev[CUE_RUSH] = (1.5f - ratio) * 70f;
        }
        if (ratio > 3.2f) {
            cueSev[CUE_PAUSE] = (ratio - 3.2f) * 30f;
        }
        if (!Float.isNaN(length) && !Float.isNaN(reach) && reach > 0 && length < reach * 0.93f) {
            cueSev[CUE_SHORT] = (reach * 0.93f - length) / reach * 400f;
        }
        if (consistency < 70f) {
            cueSev[CUE_VARY] = (70f - consistency) * 1.1f;
        }
        // Light strokes are judged against this rower's own easy end, never a constant.
        float light = (float) profile.wattsAt(0.3);
        if (!Float.isNaN(power) && power > 0 && light > 0 && power < light) {
            cueSev[CUE_FADE] = (light - power) / light * 90f;
        }

        int worst = CUE_NONE;
        for (int i = 0; i < CUES; i++) {
            // NaN never compares greater, so a bad reading simply drops out rather than winning.
            if (cueSev[i] > 0 && (worst < 0 || cueSev[i] > cueSev[worst])) {
                worst = i;
            }
        }

        // A NaN severity would fail "<= 0" and then leave worst at CUE_NONE below, so treat
        // anything that is not a positive number as "no fault" here.
        if (cue != CUE_NONE && !(cueSev[cue] > 0f)) {
            cueClean++;
            if (cueClean >= CUE_CLEAN_NEEDED) {
                cueFixedIndex = cue;
                cueFixedTimer = 3.2f;
                cuesFixed++;
                cue = CUE_NONE;
                cueClean = 0;
                cueStrokes = 0;
                confettiBurst();
            }
        } else if (cue != CUE_NONE) {
            cueClean = 0;
            cueStrokes++;
            cueSeverity = cueSev[cue];
            // Only a clearly worse fault interrupts the one being worked on.
            if (worst != CUE_NONE && worst != cue && cueSev[worst] > cueSev[cue] + 30f) {
                cue = worst;
                cueStrokes = 0;
                cueSeverity = cueSev[worst];
                cueArrive = 1f;
            }
        }
        if (cue == CUE_NONE && worst != CUE_NONE && cueFixedTimer <= 0f) {
            cue = worst;
            cueClean = 0;
            cueStrokes = 0;
            cueSeverity = cueSev[worst];
            cueArrive = 1f;
        }

    }

    /* ---------- the challenge ---------- */

    private void startChallenge() {
        challengeOn = true;
        challengeRun = 0;
        challengeBreak = 0f;
        challengeLastPass = true;
        stampTimer = 0f;
    }

    private void judgeChallenge() {
        boolean pass = hasBest && similarity >= CHALLENGE_MATCH;
        challengeLastPass = pass;
        if (pass) {
            challengeRun++;
            challengeFlash = 1f;
            challengeBestRun = Math.max(challengeBestRun, challengeRun);
            if (challengeRun >= CHALLENGE_TARGET) {
                stampPassed = true;
                stampText = "CHALLENGE  " + CHALLENGE_TARGET + "/" + CHALLENGE_TARGET;
                stampTimer = 4f;
                challengeOn = false;
                confettiBurst();
            }
        } else {
            challengeBreak = 1f;
            if (challengeRun > 0) {
                stampPassed = false;
                stampText = "CHAIN BROKE  " + challengeRun + "/" + CHALLENGE_TARGET;
                stampTimer = 2.2f;
            }
            challengeRun = 0;
        }
        if (challengeBestRun > challengeRecord) {
            challengeRecord = challengeBestRun;
            bests.recordHighest("coach.challenge", challengeBestRun);
        }
    }

    private void confettiBurst() {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        for (int i = 0; i < 40; i++) {
            confetti.spawn(w * 0.5f + (float) (Math.random() - 0.5) * w * 0.4f, h * 0.42f,
                    (float) (Math.random() - 0.5) * 420f, -180f - (float) Math.random() * 320f,
                    1.8f, dp(4f), i % 3 == 0 ? ACCENT : i % 3 == 1 ? WARN : BLUE, true);
        }
    }

    /* ---------- badges ---------- */

    private boolean hasBadge(int i) {
        return (badges & (1 << i)) != 0;
    }

    /** How far along a locked badge is, 0..1, so the tree shows progress rather than a blank. */
    private float badgeProgress(int i) {
        int d = BADGE_DRILL[i];
        if (d >= 0) {
            return drillBest[d] < 0 ? 0f : clamp01(drillBest[d] / DRILL_PASS);
        }
        switch (i) {
            case BADGE_STEADY:
                if (Float.isNaN(sessionConsistency)) {
                    return 0f;
                }
                return Math.min(clamp01(mapCount / (float) STEADY_STROKES),
                        clamp01(sessionConsistency / STEADY_PERCENT));
            case BADGE_FLAWLESS: {
                float top = 0f;
                for (float v : drillBest) {
                    top = Math.max(top, v);
                }
                return clamp01(top / DRILL_STROKES);
            }
            case BADGE_LOCKED_IN:
                return clamp01(Math.max(challengeRun, Math.max(challengeBestRun, challengeRecord))
                        / (float) CHALLENGE_TARGET);
            default: {
                int have = 0;
                for (int k = 0; k < BADGES - 1; k++) {
                    if (hasBadge(k)) {
                        have++;
                    }
                }
                return have / (float) (BADGES - 1);
            }
        }
    }

    /** True when the feat itself is done, prerequisites aside. */
    private boolean badgeFeatDone(int i) {
        int d = BADGE_DRILL[i];
        if (d >= 0) {
            return drillBest[d] >= DRILL_PASS;
        }
        switch (i) {
            case BADGE_STEADY:
                return mapCount >= STEADY_STROKES && !Float.isNaN(sessionConsistency)
                        && sessionConsistency >= STEADY_PERCENT;
            case BADGE_FLAWLESS:
                for (float v : drillBest) {
                    if (v >= DRILL_STROKES) {
                        return true;
                    }
                }
                return false;
            case BADGE_LOCKED_IN:
                return Math.max(challengeBestRun, challengeRecord) >= CHALLENGE_TARGET;
            default:
                for (int k = 0; k < BADGES - 1; k++) {
                    if (!hasBadge(k)) {
                        return false;
                    }
                }
                return true;
        }
    }

    /**
     * Awards anything now earned. Conditions are re-checked every time, so a badge whose feat was
     * done before its prerequisite lands is granted the moment the prerequisite does.
     */
    private void checkBadges(boolean celebrate) {
        boolean changed = false;
        // Two passes, so a tier unlocked in this call can award the tier above it.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < BADGES; i++) {
                if (hasBadge(i) || (badges & BADGE_PREREQ[i]) != BADGE_PREREQ[i]) {
                    continue;
                }
                if (!badgeFeatDone(i)) {
                    continue;
                }
                badges |= 1 << i;
                changed = true;
                if (celebrate) {
                    badgeFlash[i] = 2.5f;
                    badgeBanner = i;
                    badgeBannerTimer = 3.4f;
                    badgeUnseen = true;
                    confettiBurst();
                }
            }
        }
        if (changed) {
            bests.putFloat("coach.badges", badges);
        }
    }

    /* ---------- best session, not just best stroke ---------- */

    private void loadBestSession() {
        hasBestSession = false;
        String s = bests.getString("coach.session.best");
        if (s == null) {
            return;
        }
        String[] parts = s.split("\\|");
        if (parts.length != 8) {
            return;
        }
        try {
            bsScore = Float.parseFloat(parts[0]);
            bsPower = Float.parseFloat(parts[1]);
            bsDrive = Float.parseFloat(parts[2]);
            bsRatio = Float.parseFloat(parts[3]);
            bsConsistency = Float.parseFloat(parts[4]);
            bsStrokes = Integer.parseInt(parts[5]);
            bsDay = Long.parseLong(parts[6]);
            String[] curve = parts[7].split(",");
            if (curve.length != SHAPE) {
                return;
            }
            for (int i = 0; i < SHAPE; i++) {
                bestSessionShape[i] = Float.parseFloat(curve[i]);
            }
            hasBestSession = true;
        } catch (NumberFormatException ignored) {
            hasBestSession = false;
        }
    }

    private void saveBestSessionIfBetter() {
        float avg = scoreSum / strokes;
        if (hasBestSession && avg <= bsScore) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "%.2f|%.1f|%.3f|%.3f|%.2f|%d|%d|",
                avg, sessionAvgPower(), sessionAvgDrive(), sessionAvgRatio(),
                Float.isNaN(sessionConsistency) ? 0f : sessionConsistency, strokes, todayLocal()));
        for (int i = 0; i < SHAPE; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.US, "%.3f", sessionMean[i]));
        }
        bests.putString("coach.session.best", sb.toString());
    }

    private float sessionAvgPower() {
        return sessionPowerCount > 0 ? sessionPowerSum / sessionPowerCount : 0f;
    }

    private float sessionAvgDrive() {
        return strokes > 0 ? sessionDriveSum / strokes : 0f;
    }

    private float sessionAvgRatio() {
        return strokes > 0 ? sessionRatioSum / strokes : 0f;
    }

    /* ---------- the week ---------- */

    /** Days since the epoch in the tablet's own timezone. */
    private static long todayLocal() {
        long now = System.currentTimeMillis();
        return (now + java.util.TimeZone.getDefault().getOffset(now)) / 86400000L;
    }

    /** Monday-start week number. Day 0 of the epoch was a Thursday. */
    private static long weekOf(long day) {
        long d = day + 3;
        return d >= 0 ? d / 7 : (d - 6) / 7;
    }

    private void loadWeek() {
        weekIndex = weekOf(todayLocal());
        Arrays.fill(week, 0f);
        Arrays.fill(prevWeek, 0f);
        String cur = bests.getString("coach.week");
        String prev = bests.getString("coach.week.prev");
        long curWeek = decodeWeek(cur, week);
        if (curWeek != Long.MIN_VALUE && curWeek != weekIndex) {
            // The stored week has rolled over: it becomes last week and this one starts clean.
            prev = cur;
            bests.putString("coach.week.prev", cur);
            Arrays.fill(week, 0f);
            bests.putString("coach.week", encodeWeek(weekIndex, week));
        } else if (curWeek == Long.MIN_VALUE) {
            Arrays.fill(week, 0f);
        }
        prevWeekIndex = decodeWeek(prev, prevWeek);
        if (prevWeekIndex == Long.MIN_VALUE) {
            Arrays.fill(prevWeek, 0f);
        }
    }

    /** Fills {@code into} and returns the stored week index, or {@link Long#MIN_VALUE}. */
    private static long decodeWeek(String s, float[] into) {
        if (s == null) {
            return Long.MIN_VALUE;
        }
        String[] p = s.split("\\|");
        if (p.length != into.length + 1) {
            return Long.MIN_VALUE;
        }
        try {
            long wk = Long.parseLong(p[0]);
            for (int i = 0; i < into.length; i++) {
                into[i] = Float.parseFloat(p[i + 1]);
            }
            return wk;
        } catch (NumberFormatException e) {
            return Long.MIN_VALUE;
        }
    }

    private static String encodeWeek(long wk, float[] v) {
        StringBuilder sb = new StringBuilder();
        sb.append(wk);
        for (float f : v) {
            sb.append('|').append(String.format(Locale.US, "%.2f", f));
        }
        return sb.toString();
    }

    private void saveWeek() {
        // Nothing to keep only when neither strokes nor minutes were added; a visit with no
        // strokes still spent minutes on the machine and the report card counts them.
        if (week[0] <= 0f && week[6] <= 0f) {
            return;
        }
        bests.putString("coach.week", encodeWeek(weekIndex, week));
    }

    /** Average of a weekly sum, 0 when that week has no strokes. */
    private static float weekAvg(float[] w, int field) {
        return w[0] > 0 ? w[field] / w[0] : 0f;
    }

    /** Cumulative paddle rotation through the drive: the handle travels in proportion to it. */
    private void computeTravel(float[] rates) {
        int n = rates.length;
        float total = 0f;
        for (float v : rates) {
            total += Math.max(0f, v);
        }
        if (total <= 0f) {
            hasTravel = false;
            return;
        }
        for (int i = 0; i < SHAPE; i++) {
            float f = i / (SHAPE - 1f) * n;   // bins completed at this point of the drive
            int whole = (int) Math.floor(f);
            float sum = 0f;
            for (int k = 0; k < whole && k < n; k++) {
                sum += Math.max(0f, rates[k]);
            }
            if (whole < n) {
                sum += Math.max(0f, rates[whole]) * (f - whole);
            }
            travel[i] = Math.min(1f, sum / total);
        }
        hasTravel = true;
    }

    private void addLength(float length) {
        if (lengthCount == MAP) {
            System.arraycopy(lengths, 1, lengths, 0, MAP - 1);
            lengthCount--;
        }
        lengths[lengthCount++] = length;
        if (lengthCount >= 5) {
            System.arraycopy(lengths, 0, lengthSorted, 0, lengthCount);
            Arrays.sort(lengthSorted, 0, lengthCount);
            sessionReachP90 = lengthSorted[Math.min(lengthCount - 1, (int) Math.floor(0.9f * (lengthCount - 1)))];
        }
    }

    /** Your full reach: learned across sessions, raised at once if you reach further today. */
    private float reachTarget() {
        float stored = storedReach > 0 ? storedReach : Float.NaN;
        if (Float.isNaN(sessionReachP90)) {
            return stored;
        }
        return Float.isNaN(stored) ? sessionReachP90 : Math.max(stored, sessionReachP90);
    }

    private boolean calibrated() {
        return status != null && status.meter.handleMetresPerPulse > 0;
    }

    /* ---------- drills ---------- */

    private String drillRule(int d) {
        switch (d) {
            case DRILL_LEGS:
                return "Power must peak in the first half of the drive - legs before back and arms.";
            case DRILL_RATIO:
                return "Recover 1.7 to 2.6 times as long as you drive.";
            case DRILL_SAME:
                return "Each drive within 12% of the shape of the one before.";
            case DRILL_PRESSURE:
                return "Every stroke at " + Math.round(pressureTarget()) + " W or more.";
            default:
                float reach = reachTarget();
                return Float.isNaN(reach) ? "Every stroke at full reach."
                        : "Every stroke " + Math.round(reach * 95) + " cm or longer (95% of your reach).";
        }
    }

    /** Between typical and high for this rower: a push, but a sustainable one. */
    private float pressureTarget() {
        return (float) profile.wattsAt(0.7);
    }

    private boolean drillAvailable(int d) {
        if (d == DRILL_REACH) {
            return calibrated() && !Float.isNaN(reachTarget());
        }
        if (d == CHALLENGE) {
            // Matching a shape needs a best stroke to match against.
            return hasBest;
        }
        return true;
    }

    private String chipName(int i) {
        return i == CHALLENGE ? "CHALLENGE" : DRILL_NAME[i];
    }

    private void startDrill(int d) {
        drill = d;
        drillDone = 0;
        drillPassed = 0;
        Arrays.fill(drillResults, false);
        drillVerdict = "";
        stampTimer = 0f;
        lastJudgeTimer = 0f;
    }

    private void judgeDrill(float ratio, float power, float length, float prevDev) {
        boolean pass;
        switch (drill) {
            case DRILL_LEGS:
                pass = peakPos >= 0.12f && peakPos <= 0.5f;
                drillVerdict = String.format(Locale.US, "peak at %d%%", Math.round(peakPos * 100));
                break;
            case DRILL_RATIO:
                pass = ratio >= 1.7f && ratio <= 2.6f;
                drillVerdict = String.format(Locale.US, "1:%.1f", ratio);
                break;
            case DRILL_SAME:
                pass = Float.isNaN(prevDev) || prevDev <= 0.12f;
                drillVerdict = Float.isNaN(prevDev) ? "first stroke sets the shape"
                        : String.format(Locale.US, "%d%% off the last", Math.round(prevDev * 100));
                break;
            case DRILL_PRESSURE:
                pass = !Float.isNaN(power) && power >= pressureTarget();
                drillVerdict = Float.isNaN(power) ? "no power" : Math.round(power) + " W";
                break;
            default:
                float reach = reachTarget();
                pass = !Float.isNaN(length) && !Float.isNaN(reach) && length >= reach * 0.95f;
                drillVerdict = Float.isNaN(length) ? "no length" : Math.round(length * 100) + " cm";
                break;
        }
        drillResults[drillDone] = pass;
        drillDone++;
        if (pass) {
            drillPassed++;
        }
        lastJudgePass = pass;
        lastJudgeTimer = 1.2f;
        int failed = drillDone - drillPassed;
        boolean lost = failed > DRILL_STROKES - DRILL_PASS;
        if (drillDone >= DRILL_STROKES || lost) {
            stampPassed = !lost && drillPassed >= DRILL_PASS;
            stampText = (stampPassed ? "PASSED  " : "FAILED  ") + drillPassed + "/" + drillDone;
            stampTimer = 4f;
            if (drillDone >= DRILL_STROKES) {
                bests.recordHighest("coach.drill." + DRILL_KEY[drill], drillPassed);
                drillBest[drill] = Math.max(drillBest[drill], drillPassed);
            }
            if (stampPassed) {
                week[5] += 1f;
                saveWeek();
                confettiBurst();
            }
            drill = -1;
            checkBadges(true);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        // A long press is the screenshot gesture on local builds; only a short tap picks a drill.
        if (e.getActionMasked() == MotionEvent.ACTION_UP
                && e.getEventTime() - e.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
            float x = e.getX();
            float y = e.getY();
            boolean onTab = false;
            for (int i = 0; i < PAGE_NAME.length; i++) {
                // The rects are zero until the first frame has laid them out; an empty rect must
                // not swallow a tap at the top-left corner.
                if (tabR[i] > tabL[i] && x >= tabL[i] && x <= tabR[i] && y >= tabT[i] && y <= tabB[i]) {
                    if (page != i) {
                        page = i;
                        pageAnim = 0f;
                    }
                    onTab = true;
                    break;
                }
            }
            if (onTab) {
                // handled
            } else if (drill >= 0 || challengeOn) {
                if (x >= stopHit[0] && x <= stopHit[2] && y >= stopHit[1] && y <= stopHit[3]) {
                    drill = -1;
                    challengeOn = false;
                }
            } else {
                for (int i = 0; i < CHIPS; i++) {
                    if (chipR[i] > chipL[i] && x >= chipL[i] && x <= chipR[i]
                            && y >= chipT[i] && y <= chipB[i] && drillAvailable(i)) {
                        if (i == CHALLENGE) {
                            startChallenge();
                        } else {
                            startDrill(i);
                        }
                        break;
                    }
                }
            }
            postInvalidateOnAnimation();
        }
        // Hand the event on too, so a long-press can still take a screenshot on local builds.
        super.onTouchEvent(e);
        return true;
    }

    /* ---------- consistency map ---------- */

    private void addToMap(float[] shape, float score) {
        if (mapCount == MAP) {
            float[] recycled = mapShapes[0];
            System.arraycopy(mapShapes, 1, mapShapes, 0, MAP - 1);
            mapShapes[MAP - 1] = recycled;
            System.arraycopy(mapScores, 1, mapScores, 0, MAP - 1);
            for (int row = 0; row < MAP_ROWS; row++) {
                System.arraycopy(mapPixels, row * MAP + 1, mapPixels, row * MAP, MAP - 1);
            }
            mapCount--;
        }
        int col = mapCount;
        System.arraycopy(shape, 0, mapShapes[col], 0, SHAPE);
        mapScores[col] = score;
        mapCount++;
        // Catch at the top, finish at the bottom.
        for (int i = 0; i < SHAPE; i++) {
            int h = Math.max(0, Math.min(heat.length - 1, Math.round(shape[i] * (heat.length - 1))));
            mapPixels[i * MAP + col] = heat[h];
        }
        mapPixels[SHAPE * MAP + col] = 0;
        int sc = score >= 80 ? ACCENT : score >= 60 ? WARN : BAD;
        for (int row = SHAPE + 1; row < MAP_ROWS; row++) {
            mapPixels[row * MAP + col] = sc;
        }
        mapDirty = true;

        // Session consistency: how far each stroke sits from the session's average shape.
        Arrays.fill(sessionMean, 0f);
        for (int k = 0; k < mapCount; k++) {
            for (int i = 0; i < SHAPE; i++) {
                sessionMean[i] += mapShapes[k][i] / mapCount;
            }
        }
        if (mapCount >= 3) {
            float dev = 0f;
            for (int k = 0; k < mapCount; k++) {
                dev += meanAbs(mapShapes[k], sessionMean);
            }
            sessionConsistency = clamp100(100f * (1f - dev / mapCount * 3f));
        }
    }

    /* ---------- maths ---------- */

    private static float[] resample(float[] rates) {
        float[] out = new float[SHAPE];
        float max = 1f;
        for (float v : rates) {
            max = Math.max(max, v);
        }
        for (int i = 0; i < SHAPE; i++) {
            float f = i / (SHAPE - 1f) * (rates.length - 1);
            int a = (int) Math.floor(f);
            int b = Math.min(rates.length - 1, a + 1);
            float t = f - a;
            out[i] = (rates[a] + (rates[b] - rates[a]) * t) / max;
        }
        return out;
    }

    private static float meanAbs(float[] a, float[] b) {
        float sum = 0f;
        for (int i = 0; i < SHAPE; i++) {
            sum += Math.abs(a[i] - b[i]);
        }
        return sum / SHAPE;
    }

    private static float clamp100(float v) {
        return Math.max(0f, Math.min(100f, v));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float smooth(float v) {
        float x = clamp01(v);
        return x * x * (3 - 2 * x);
    }

    /** Linear lookup in a SHAPE-long curve at 0..1. */
    private static float sample(float[] curve, float f) {
        float x = clamp01(f) * (SHAPE - 1);
        int a = (int) Math.floor(x);
        int b = Math.min(SHAPE - 1, a + 1);
        return curve[a] + (curve[b] - curve[a]) * (x - a);
    }

    private static int mix(int c1, int c2, float t) {
        int a = (int) (((c1 >>> 24) & 0xFF) + ((((c2 >>> 24) & 0xFF) - ((c1 >>> 24) & 0xFF)) * t));
        int r = (int) (((c1 >> 16) & 0xFF) + ((((c2 >> 16) & 0xFF) - ((c1 >> 16) & 0xFF)) * t));
        int g = (int) (((c1 >> 8) & 0xFF) + ((((c2 >> 8) & 0xFF) - ((c1 >> 8) & 0xFF)) * t));
        int b = (int) ((c1 & 0xFF) + (((c2 & 0xFF) - (c1 & 0xFF)) * t));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /* ---------- the hero: your stroke on an erg, against an ideal ghost (3.26 animation pass) ---------- */

    private final float[] trace = new float[300];
    private int traceHead;
    private int traceCount;
    private float traceMax = 1f;
    private float traceClock;
    private double coachSlowRate;
    private float coachDrive;
    private boolean inDrive;
    private float phaseClock;
    private float legs;
    private float back;
    private float arms;
    private int workingPart = 3;   // 0 legs, 1 back, 2 arms, 3 recovery
    // Joint solver output.
    private float jx;
    private float jy;

    // The IDEAL ghost: caught at the same instant as you, driven for as long as your own last drive
    // took, with a textbook even handle speed (peak in the middle of the drive, inside the 30-55%
    // band), legs-back-arms, and the 1:2 recovery the coach aims at. Nothing about it is measured;
    // everything about the figure in front of it is.
    private boolean ghostInDrive;
    private float ghostClock;
    private float gLegs;
    private float gBack;
    private float gArms;
    private float ghostLift;

    /** Live drive effort 0..1: how far the paddle is accelerating above its own recent pace. */
    private float effort;
    private float catchFlash;
    private float finishFlash;
    private float phasePop;
    private int shownPart = 3;
    /** Eased highlight per segment (legs, back, arms), so the light travels along the body. */
    private final float[] segHi = new float[3];
    private float slack = 1f;
    private float lift;
    private float idle = 1f;
    private double paddleAngle;
    private float rateShown;
    private float wavePhase;

    // Machine and body, in units of about a centimetre: floor at y = 0, y up, ankle at x = 0.
    // The rower faces the tank (to the left); the seat runs away from it along the rail.
    private static final float VIEW_L = -120f;
    private static final float VIEW_R = 140f;
    /**
     * Top of the framed view. The head tops out near 130 and the ghost's IDEAL tag sits above its
     * head, so 142 leaves headroom under the title row (round 2: at 131 the head and the tag
     * reached the header at the catch and finish). The figure draws at about 92% of before.
     */
    private static final float VIEW_T = 142f;
    private static final float VIEW_B = -4f;
    private static final float ANKLE_X = 0f;
    private static final float ANKLE_Y = 44f;
    private static final float HIP_Y = 52f;
    private static final float THIGH = 43f;
    private static final float TORSO = 52f;
    private static final float ARM = 31f;
    private static final float REACH = 61.7f;
    private static final float CATCH_HIP_X = 30f;
    private static final float FINISH_HIP_X = 84f;
    private static final float HANDLE_CATCH_Y = 50f;
    private static final float HANDLE_FINISH_Y = 66f;
    private static final float RAIL_TOP = 40f;
    private static final float PULLEY_X = -50f;
    private static final float PULLEY_Y = 53f;
    private static final float TANK_L = -112f;
    private static final float TANK_R = -56f;
    private static final float TANK_AXIS = -84f;

    // Pose slots.
    private static final int HIP_X = 0;
    private static final int HIP_Yi = 1;
    private static final int KNEE_X = 2;
    private static final int KNEE_Y = 3;
    private static final int SH_X = 4;
    private static final int SH_Y = 5;
    private static final int EL_X = 6;
    private static final int EL_Y = 7;
    private static final int HD_X = 8;
    private static final int HD_Y = 9;
    private static final int HEAD_X = 10;
    private static final int HEAD_Y = 11;
    private final float[] you = new float[12];
    private final float[] ideal = new float[12];

    // The handle's path through the last two and a half seconds, its width the effort at the time.
    private static final int TRAIL = 80;
    private final float[] trailX = new float[TRAIL];
    private final float[] trailY = new float[TRAIL];
    private final float[] trailE = new float[TRAIL];
    private final boolean[] trailDrive = new boolean[TRAIL];
    private int trailHead;
    private int trailCount;
    private float trailClock;

    // Bubbles churned round the tank by the paddle.
    private static final int BUBBLES = 14;
    private final float[] bubX = new float[BUBBLES];
    private final float[] bubY = new float[BUBBLES];
    private final float[] bubR = new float[BUBBLES];

    // Screen mapping of the hero, set every frame.
    private float hOx;
    private float hOy;
    private float hU = 1f;
    private float heroHandleX = Float.NaN;
    private float heroHandleY;
    /** The strap's curve as STRAP_SEG straight lines, x0 y0 x1 y1 each. */
    private static final int STRAP_SEG = 10;
    private final float[] strapPts = new float[STRAP_SEG * 4];
    private int celebratedFixes;

    // The score flies from the handle to its card when a stroke is scored.
    private float flyT = -1f;
    private float flyX0;
    private float flyY0;
    private float scoreCardX;
    private float scoreCardY;
    private float shownScore;
    private boolean scoreShown;
    private String shownScoreText = "--";
    private String flyText = "";
    private float scorePop;

    // Cached text, rebuilt only when what it shows changes.
    private float pacedDrive = -1f;
    private float pacedRec = -1f;
    private String pacedText = "";
    private String youRatioText = "";
    private int reachShownPct = -1;
    private String reachText = "";

    private float sx(float x) {
        return hOx + x * hU;
    }

    private float sy(float y) {
        return hOy - y * hU;
    }

    /**
     * Places a joint between two points with two equal segments of {@code len}, in y-up machine
     * units, bending to the upper side of the line when {@code upward}. Writes {@link #jx}/{@link #jy}.
     */
    private void bend(float ax, float ay, float bx, float by, float len, boolean upward) {
        float dx = bx - ax;
        float dy = by - ay;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        float mx = (ax + bx) / 2f;
        float my = (ay + by) / 2f;
        if (d < 1e-3f || d >= 2 * len) {
            jx = mx;
            jy = my;
            return;
        }
        float h = (float) Math.sqrt(len * len - d * d / 4f);
        float nx = -dy / d;
        float ny = dx / d;
        if ((ny > 0) != upward) {
            nx = -nx;
            ny = -ny;
        }
        jx = mx + nx * h;
        jy = my + ny * h;
    }

    /**
     * One pose from the three phase values. Legs slide the seat, the back swings the torso from
     * 28 degrees forward to 22 back, the arms draw the handle from straight to the lower ribs.
     * {@code reachFrac} below 1 keeps the seat from coming all the way up the slide at the catch.
     */
    private void pose(float lg, float bk, float am, float reachFrac, float handleLift, float breathe, float[] o) {
        float legE = (1f - reachFrac) * 0.6f + reachFrac * lg;
        float hipX = CATCH_HIP_X + (FINISH_HIP_X - CATCH_HIP_X) * legE;
        o[HIP_X] = hipX;
        o[HIP_Yi] = HIP_Y;
        bend(hipX, HIP_Y, ANKLE_X, ANKLE_Y, THIGH, true);
        o[KNEE_X] = jx;
        o[KNEE_Y] = jy;
        double lean = Math.toRadians(-28 + 50 * bk + breathe);
        float sl = (float) Math.sin(lean);
        float cl = (float) Math.cos(lean);
        float shX = hipX + sl * TORSO;
        float shY = HIP_Y + cl * TORSO;
        o[SH_X] = shX;
        o[SH_Y] = shY;
        float hy = HANDLE_CATCH_Y + (HANDLE_FINISH_Y - HANDLE_CATCH_Y) * smooth(0.3f * bk + 0.7f * am) + handleLift;
        float dy = hy - shY;
        float straightX = shX - (float) Math.sqrt(Math.max(0f, REACH * REACH - dy * dy));
        float frontX = hipX + (hy - HIP_Y) / Math.max(1f, shY - HIP_Y) * (shX - hipX) - 10f;
        float hx = straightX + (frontX - straightX) * am;
        o[HD_X] = hx;
        o[HD_Y] = hy;
        bend(shX, shY, hx, hy, ARM, false);
        o[EL_X] = jx;
        o[EL_Y] = jy;
        // Head on the neck, carried a little forward of the torso line.
        o[HEAD_X] = shX + sl * 16f - cl * 2.5f;
        o[HEAD_Y] = shY + cl * 16f + sl * 2.5f;
    }

    /**
     * Steps both figures. Yours: legs/back/arms from the live paddle, paced by your own last stroke -
     * the drive lasts as long as your last drive did, and the handle travels as your paddle actually
     * turned; the recovery unwinds arms, body, slide over your real recovery time. The ghost is
     * caught at the same moment and runs the same drive time with an even handle speed and a 1:2
     * recovery, so any difference between the two is your timing.
     */
    private void stepFigure(float dt) {
        double rate = status != null ? status.meter.paddleRate : 0;
        coachSlowRate += (rate - coachSlowRate) * Math.min(1.0, dt / 0.6);
        float target = rate > 40 && rate > coachSlowRate * 1.03 ? 1f : 0f;
        coachDrive += (target - coachDrive) * Math.min(1f, dt * (target > coachDrive ? 14f : 5f));
        boolean driveNow = coachDrive > 0.5f;
        if (driveNow != inDrive) {
            inDrive = driveNow;
            phaseClock = 0f;
            if (inDrive) {
                catchFlash = 1f;
                ghostInDrive = true;
                ghostClock = 0f;
            } else {
                finishFlash = 1f;
            }
        }
        phaseClock += dt;
        float driveDur = lastDriveSec > 0 ? Math.max(0.4f, Math.min(1.6f, lastDriveSec)) : 0.8f;
        if (inDrive) {
            float p = clamp01(phaseClock / driveDur);
            float t = hasTravel ? sample(travel, p) : smooth(p);
            legs = Math.max(legs, smooth(t / 0.55f));
            back = Math.max(back, smooth((t - 0.3f) / 0.4f));
            arms = Math.max(arms, smooth((t - 0.62f) / 0.38f));
            workingPart = t < 0.45f ? 0 : t < 0.7f ? 1 : 2;
        } else {
            float dur = lastRecoverySec > 0 ? Math.max(0.8f, Math.min(4f, lastRecoverySec)) : 1.6f;
            float q = clamp01(phaseClock / dur);
            arms = Math.min(arms, 1f - smooth(q / 0.25f));
            back = Math.min(back, 1f - smooth((q - 0.15f) / 0.3f));
            legs = Math.min(legs, 1f - smooth((q - 0.4f) / 0.6f));
            workingPart = 3;
        }

        // The ghost, on the ideal clock.
        ghostClock += dt;
        if (ghostInDrive && ghostClock >= driveDur) {
            ghostInDrive = false;
            ghostClock -= driveDur;
        }
        if (ghostInDrive) {
            float t = smooth(clamp01(ghostClock / driveDur));
            gLegs = Math.max(gLegs, smooth(t / 0.55f));
            gBack = Math.max(gBack, smooth((t - 0.3f) / 0.4f));
            gArms = Math.max(gArms, smooth((t - 0.62f) / 0.38f));
        } else {
            float q = clamp01(ghostClock / (2f * driveDur));
            gArms = Math.min(gArms, 1f - smooth(q / 0.25f));
            gBack = Math.min(gBack, 1f - smooth((q - 0.15f) / 0.3f));
            gLegs = Math.min(gLegs, 1f - smooth((q - 0.4f) / 0.6f));
        }

        // Effort: the paddle accelerating above its own 0.6 s average is the hand pulling. Fast
        // attack so a hard drive lights the body inside ~100 ms; slower release.
        float eTarget = inDrive && coachSlowRate > 1 ? clamp01((float) ((rate / coachSlowRate - 1.0) / 0.2)) : 0f;
        effort += (eTarget - effort) * Math.min(1f, dt * (eTarget > effort ? 22f : 6f));
        // The strap is taut while you pull and sags as the recovery feeds it back in.
        float slackTarget = inDrive ? 0f : 1f;
        slack += (slackTarget - slack) * Math.min(1f, dt * (inDrive ? 16f : 3f));
        // The hands rise to clear the knees on the way back up the slide.
        float liftTarget = inDrive ? 0f : 4f * (float) Math.sin(Math.PI * clamp01(legs));
        lift += (liftTarget - lift) * Math.min(1f, dt * 10f);
        float gLiftTarget = ghostInDrive ? 0f : 4f * (float) Math.sin(Math.PI * clamp01(gLegs));
        ghostLift += (gLiftTarget - ghostLift) * Math.min(1f, dt * 10f);
        // At rest the figure breathes rather than freezing.
        float idleTarget = rate < 40 && coachDrive < 0.1f ? 1f : 0f;
        idle += (idleTarget - idle) * Math.min(1f, dt * 1.5f);

        for (int k = 0; k < 3; k++) {
            float on = workingPart == k ? 1f : 0f;
            segHi[k] += (on - segHi[k]) * Math.min(1f, dt * (on > segHi[k] ? 16f : 5f));
        }
        if (workingPart != shownPart) {
            shownPart = workingPart;
            phasePop = 1f;
        }
        phasePop = Math.max(0f, phasePop - dt * 3.5f);
        catchFlash = Math.max(0f, catchFlash - dt * 2.4f);
        finishFlash = Math.max(0f, finishFlash - dt * 2.4f);

        // The paddle turns at the measured rate; integrated, so a change of pace never jumps it.
        rateShown += ((float) rate - rateShown) * Math.min(1f, dt * 8f);
        paddleAngle = (paddleAngle + dt * rateShown * 0.04) % (Math.PI * 2);
        float rn = clamp01(rateShown / Math.max(1f, traceMax));
        wavePhase = (wavePhase + dt * (1.5f + 9f * rn)) % 6283.2f;
        for (int i = 0; i < BUBBLES; i++) {
            if (bubR[i] <= 0f) {
                bubX[i] = TANK_L + 4f + (TANK_R - TANK_L - 8f) * ((i * 37) % 100) / 100f;
                bubY[i] = 6f + (i * 53) % 17;
                bubR[i] = 0.7f + (i % 3) * 0.35f;
            }
            // Front of the tank sweeps right, so the bubbles stream with it and rise.
            bubX[i] += dt * rn * (18f + i % 4 * 6f);
            bubY[i] += dt * (1.5f + rn * 9f);
            if (bubX[i] > TANK_R - 3f) {
                bubX[i] = TANK_L + 3f;
            }
            if (bubY[i] > 24f) {
                bubY[i] = 6f;
            }
        }
    }

    private void drawHero(Canvas c, float l, float t, float r, float b, float dt) {
        stepFigure(dt);
        glass(c, l, t, r, b, dp(16f));

        float reach = reachTarget();
        float reachFrac = !Float.isNaN(lastLength) && !Float.isNaN(reach) && reach > 0
                ? Math.max(0.55f, Math.min(1f, lastLength / reach)) : 1f;
        float breathe = idle * 1.3f * (float) Math.sin(sessionSeconds * 1.7);
        pose(legs, back, arms, reachFrac, lift, breathe, you);
        pose(gLegs, gBack, gArms, 1f, ghostLift, breathe, ideal);

        // Header: what this is, the ghost's legend, and the phase you are in right now.
        bold(c, "YOUR STROKE", l + dp(18f), t + dp(30f), 15f, TEXT, Paint.Align.LEFT);
        float lx = l + dp(18f) + boldWidth("YOUR STROKE", 15f) + dp(22f);
        ghostSwatch(c, lx + dp(8f), t + dp(24f), dp(7f));
        label(c, "IDEAL  ·  legs, back, arms  ·  1:2", lx + dp(22f), t + dp(29f), 10f, DIM, Paint.Align.LEFT);
        String phase = workingPart == 0 ? "LEGS" : workingPart == 1 ? "BACK" : workingPart == 2 ? "ARMS" : "RECOVERY";
        int phaseColor = workingPart == 3 ? BLUE : ACCENT;
        float pop = 1f + 0.28f * phasePop * phasePop;
        c.save();
        c.scale(pop, pop, r - dp(18f), t + dp(22f));
        bold(c, phase, r - dp(18f), t + dp(34f), 26f, phaseColor, Paint.Align.RIGHT);
        c.restore();

        // Figure area and the machine-unit mapping.
        float figT = t + dp(46f);
        float figB = b - dp(90f);
        float figL = l + dp(12f);
        float figR = r - dp(12f);
        float u = Math.min((figR - figL) / (VIEW_R - VIEW_L), (figB - figT) / (VIEW_T - VIEW_B));
        hU = u;
        hOx = (figL + figR) / 2f - (VIEW_L + VIEW_R) / 2f * u;
        hOy = figB + VIEW_B * u;

        // Trail samples, in machine units so they survive any re-layout.
        trailClock += dt;
        if (trailClock >= 1f / 32f) {
            trailClock = 0f;
            trailX[trailHead] = you[HD_X];
            trailY[trailHead] = you[HD_Y];
            trailE[trailHead] = effort;
            trailDrive[trailHead] = inDrive;
            trailHead = (trailHead + 1) % TRAIL;
            trailCount = Math.min(TRAIL, trailCount + 1);
        }

        drawStage(c, l, r, figT, b);
        drawMachine(c, u);
        // Your catch against the ideal one, on the rail: a short slide shows as a gap.
        drawCatchMarks(c, u, reachFrac);
        drawGhost(c, u);
        drawYou(c, u);
        drawTrail(c, u);
        drawFlashes(c, u);
        heroHandleX = sx(you[HD_X]);
        heroHandleY = sy(you[HD_Y]);
        drawHeroCue(c, l, figT, u);
        drawHeroStrip(c, l, b - dp(84f), r, b - dp(10f), reachFrac);
    }

    /** The ghost's legend mark: a hollow ring in its rim colour. */
    private void ghostSwatch(Canvas c, float x, float y, float rad) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(GHOST_RIM);
        c.drawCircle(x, y, rad, paint);
        paint.setColor(GHOST_FILL);
        c.drawCircle(x, y, rad - dp(2f), paint);
    }

    private static final int GHOST_RIM = 0xFF4F6DB8;
    private static final int GHOST_FILL = 0xFF111B2E;

    /** Floor, spotlight and the contact shadows that move with the seat. */
    private void drawStage(Canvas c, float l, float r, float figT, float b) {
        // 3.29: the spotlight, the lit floor and the machine's shadow never move: baked into the
        // backdrop straight after the hero panel, which is where they were drawn before.
        if (!inBackdrop(BAKE_STAGE, l, r, hOx, hOy, hU)) {
            drawStageStatic(c, l, r);
        }
        float floorY = sy(0f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        // The seat's shadow slides with it.
        paint.setColor(0x40000000);
        float hx = you[HIP_X];
        ovalRect.set(sx(hx - 22f), floorY - hU * 1.2f, sx(hx + 22f), floorY + hU * 3f);
        c.drawOval(ovalRect, paint);
    }

    /** The stage's fixed part: spotlight, floor strip and the machine's contact shadow. */
    private void drawStageStatic(Canvas c, float l, float r) {
        float floorY = sy(0f);
        Fx.glow(c, sx(30f), sy(70f), hU * 120f, 0x1435D0BA);
        // Floor: a lit strip fading away from the machine.
        c.drawRect(l + dp(8f), floorY, r - dp(8f), floorY + hU * 7f,
                shaded(gradient(GRAD_TWO, 0, floorY, 0, floorY + hU * 7f, 0x22FFFFFF, 0x00FFFFFF, 0)));
        unshade();
        c.drawRect(l + dp(8f), floorY - dp(1f), r - dp(8f), floorY,
                shaded(gradient(GRAD_BAND, l + dp(8f), 0, r - dp(8f), 0, 0x00FFFFFF, 0x30FFFFFF, 0)));
        unshade();
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x30000000);
        ovalRect.set(sx(-120f), floorY - hU * 1.5f, sx(138f), floorY + hU * 4f);
        c.drawOval(ovalRect, paint);
    }

    /** The rower: wooden tank frame with the paddle turning in the water, the post, the rail. */
    private void drawMachine(Canvas c, float u) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        // Base board and rail legs, in the machine's wood.
        c.drawRoundRect(sx(-118f), sy(5f), sx(-44f), sy(0f), u * 1.5f, u * 1.5f,
                shaded(gradient(GRAD_TWO, 0, sy(5f), 0, sy(0f), 0xFF8A6240, 0xFF4A321F, 0)));
        unshade();
        paint.setColor(0xFF3E2A1B);
        c.drawRect(sx(124f), sy(36f), sx(131f), sy(0f), paint);
        c.drawRect(sx(120f), sy(3f), sx(135f), sy(0f), paint);

        // Tank: a clear drum, water churned by the paddle.
        float tl = sx(TANK_L);
        float tr = sx(TANK_R);
        float tt = sy(30f);
        float tb = sy(5f);
        c.drawRoundRect(tl, tt, tr, tb, u * 4f, u * 4f,
                shaded(gradient(GRAD_TWO, 0, tt, 0, tb, 0xFF12303A, 0xFF0A1D24, 0)));
        unshade();
        float rn = clamp01(rateShown / Math.max(1f, traceMax));
        Fx.glow(c, sx(TANK_AXIS), sy(15f), u * 34f,
                (ACCENT & 0x00FFFFFF) | ((int) (0x10 + 0x60 * effort) << 24));
        // Water, its surface sloshing harder as the paddle speeds up.
        float amp = 0.4f + 2.2f * rn;
        path.rewind();
        path.moveTo(sx(TANK_L + 1f), sy(6f));
        for (int i = 0; i <= 14; i++) {
            float x = TANK_L + 1f + (TANK_R - TANK_L - 2f) * i / 14f;
            float y = 24f + amp * (float) Math.sin(x * 0.22f + wavePhase)
                    + amp * 0.45f * (float) Math.sin(x * 0.53f - wavePhase * 1.3f);
            path.lineTo(sx(x), sy(y));
        }
        path.lineTo(sx(TANK_R - 1f), sy(6f));
        path.close();
        c.drawPath(path, shaded(gradient(GRAD_TWO, 0, sy(26f), 0, tb, 0xFF2A9A9C, 0xFF0D4048, 0)));
        unshade();
        // Paddle: radial blades round a vertical shaft. Seen from the side a blade sweeps from the
        // shaft out to its tip, edge-on as it points at you and full-face as it crosses.
        paint.setStyle(Paint.Style.FILL);
        for (int k = 0; k < 4; k++) {
            double a = paddleAngle + k * Math.PI / 2;
            float ca = (float) Math.cos(a);
            float front = (float) Math.sin(a);
            float x0 = sx(TANK_AXIS + 6f * ca);
            float x1 = sx(TANK_AXIS + 25f * ca);
            paint.setColor(front > 0 ? 0xC0D8F4F0 : 0x50A8C8C8);
            c.drawRect(Math.min(x0, x1), sy(25f), Math.max(x0, x1) + dp(1f), sy(8f), paint);
        }
        paint.setColor(0xFF8FA3B5);
        c.drawRect(sx(TANK_AXIS) - u * 1.2f, sy(31f), sx(TANK_AXIS) + u * 1.2f, sy(5f), paint);
        // Bubbles.
        paint.setColor(0x70E6FFFA);
        for (int i = 0; i < BUBBLES; i++) {
            c.drawCircle(sx(bubX[i]), sy(bubY[i]), bubR[i] * u, paint);
        }
        // Glass: a rim and a long highlight.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1.5f), u * 0.8f));
        paint.setColor(0x55BFE3FF);
        c.drawRoundRect(tl, tt, tr, tb, u * 4f, u * 4f, paint);
        paint.setColor(0x30FFFFFF);
        c.drawLine(tl + u * 4f, tt + u * 2f, tr - u * 8f, tt + u * 2f, paint);
        paint.setStyle(Paint.Style.FILL);

        // Post up to the pulley, and the rail running back from it.
        c.drawRect(sx(-56f), sy(58f), sx(-45f), sy(4f),
                shaded(gradient(GRAD_TWO, sx(-56f), 0, sx(-45f), 0, 0xFF9A6E48, 0xFF5A3D26, 0)));
        unshade();
        c.drawRoundRect(sx(-46f), sy(RAIL_TOP), sx(134f), sy(34f), u * 1.5f, u * 1.5f,
                shaded(gradient(GRAD_TWO, 0, sy(RAIL_TOP), 0, sy(34f), 0xFF9A6E48, 0xFF4E3521, 0)));
        unshade();
        paint.setColor(0x40FFFFFF);
        c.drawRect(sx(-44f), sy(RAIL_TOP) + dp(1f), sx(132f), sy(RAIL_TOP) + dp(2f), paint);
        // Slide ruler: a tick every 10 cm along the rail top.
        paint.setColor(0x26000000);
        for (int k = 0; k <= 12; k++) {
            float x = sx(k * 10f);
            c.drawRect(x, sy(RAIL_TOP) + dp(2f), x + dp(1.5f), sy(RAIL_TOP - (k % 5 == 0 ? 4f : 2f)), paint);
        }
        // Pulley: it turns as the strap pays out, so its spoke follows the handle exactly.
        float px = sx(PULLEY_X);
        float py = sy(PULLEY_Y);
        paint.setColor(0xFF1A222E);
        c.drawCircle(px, py, u * 4.5f, paint);
        paint.setColor(0xFF6A7A92);
        c.drawCircle(px, py, u * 3.2f, paint);
        float strap = you[HD_X] - PULLEY_X;
        double spoke = strap / 3.2;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(u * 1.1f);
        paint.setColor(0xFFE6EDF7);
        c.drawLine(px, py, px + (float) Math.cos(spoke) * u * 3f, py + (float) Math.sin(spoke) * u * 3f, paint);
        paint.setStyle(Paint.Style.FILL);
        // Foot stretcher on the rail.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(u * 3f);
        paint.setColor(0xFF2A3444);
        c.drawLine(sx(9f), sy(RAIL_TOP), sx(-7f), sy(64f), paint);
        paint.setStrokeWidth(u * 1f);
        paint.setColor(0x50FFFFFF);
        c.drawLine(sx(8f), sy(RAIL_TOP + 1f), sx(-7.5f), sy(63f), paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Ideal and actual catch on the rail: where the ghost's seat arrives and where yours did. */
    private void drawCatchMarks(Canvas c, float u, float reachFrac) {
        float rail = sy(RAIL_TOP);
        float gx = sx(CATCH_HIP_X);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(GHOST_RIM);
        c.drawRect(gx - dp(1.5f), rail - u * 5f, gx + dp(1.5f), rail + u * 2f, paint);
        if (reachFrac < 0.97f) {
            float yourCatch = CATCH_HIP_X + (FINISH_HIP_X - CATCH_HIP_X) * (1f - reachFrac) * 0.6f;
            float yx = sx(yourCatch);
            paint.setColor((WARN & 0x00FFFFFF) | 0x40000000);
            c.drawRect(gx, rail - u * 1.5f, yx, rail + u * 0.5f, paint);
            paint.setColor(WARN);
            c.drawRect(yx - dp(1.5f), rail - u * 5f, yx + dp(1.5f), rail + u * 2f, paint);
        }
    }

    /**
     * The ideal figure as a hollow blue outline: every rim first, then every fill, so its joints
     * read as one body. Opaque on purpose - translucent strokes would bloom at every joint.
     */
    private void drawGhost(Canvas c, float u) {
        float[] g = ideal;
        paint.setShader(null);
        // Its seat, as an outline.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(dp(1.5f), u * 0.7f));
        paint.setColor(GHOST_RIM);
        c.drawRoundRect(sx(g[HIP_X] - 12f), sy(48f), sx(g[HIP_X] + 12f), sy(RAIL_TOP + 1f), u * 2f, u * 2f, paint);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            float extra = pass == 0 ? u * 3f : 0f;
            paint.setColor(pass == 0 ? GHOST_RIM : GHOST_FILL);
            paint.setStyle(Paint.Style.STROKE);
            // 3.29: each limb as two round-capped lines rather than one round-joined polyline.
            // Opaque, so the result is the same shape - but each line is a convex shape the GPU
            // draws directly, where the polyline went through a software mask every frame.
            paint.setStrokeWidth(u * 9f + extra);
            c.drawLine(sx(g[HIP_X]), sy(g[HIP_Yi]), sx(g[KNEE_X]), sy(g[KNEE_Y]), paint);
            c.drawLine(sx(g[KNEE_X]), sy(g[KNEE_Y]), sx(ANKLE_X), sy(ANKLE_Y), paint);
            paint.setStrokeWidth(u * 14f + extra);
            c.drawLine(sx(g[HIP_X]), sy(g[HIP_Yi]), sx(g[SH_X]), sy(g[SH_Y]), paint);
            paint.setStrokeWidth(u * 6f + extra);
            c.drawLine(sx(g[SH_X]), sy(g[SH_Y]), sx(g[EL_X]), sy(g[EL_Y]), paint);
            c.drawLine(sx(g[EL_X]), sy(g[EL_Y]), sx(g[HD_X]), sy(g[HD_Y]), paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(sx(g[HEAD_X]), sy(g[HEAD_Y]), u * 10f + extra / 2f, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
        paint.setStyle(Paint.Style.FILL);
        // When you and the ideal come apart, the ghost names itself.
        float sep = Math.abs(g[HIP_X] - you[HIP_X]) + Math.abs(g[SH_X] - you[SH_X]) + Math.abs(g[HD_X] - you[HD_X]);
        float a = clamp01((sep - 6f) / 14f);
        if (a > 0.05f) {
            int col = (GHOST_RIM & 0x00FFFFFF) | ((int) (255 * a) << 24);
            bold(c, "IDEAL", sx(g[HEAD_X]), sy(g[HEAD_Y] + 14f), 11f, col, Paint.Align.CENTER);
        }
    }

    /** Your figure: the working segment lit, its glow growing with how hard you are pulling. */
    private void drawYou(Canvas c, float u) {
        float[] p = you;
        float hipX = sx(p[HIP_X]);
        float hipY = sy(p[HIP_Yi]);
        float kneeX = sx(p[KNEE_X]);
        float kneeY = sy(p[KNEE_Y]);
        float ankX = sx(ANKLE_X);
        float ankY = sy(ANKLE_Y);
        float shX = sx(p[SH_X]);
        float shY = sy(p[SH_Y]);
        float elX = sx(p[EL_X]);
        float elY = sy(p[EL_Y]);
        float hdX = sx(p[HD_X]);
        float hdY = sy(p[HD_Y]);
        float headX = sx(p[HEAD_X]);
        float headY = sy(p[HEAD_Y]);

        // Seat and carriage.
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1E2633);
        c.drawRoundRect(sx(p[HIP_X] - 8f), sy(43f), sx(p[HIP_X] + 8f), sy(RAIL_TOP), u, u, paint);
        c.drawRoundRect(sx(p[HIP_X] - 13f), sy(48.5f), sx(p[HIP_X] + 13f), sy(43f), u * 2f, u * 2f,
                shaded(gradient(GRAD_TWO, 0, sy(48.5f), 0, sy(43f), 0xFFC4CDD8, 0xFF5C6776, 0)));
        unshade();

        float lit = 0.35f + 0.65f * effort;
        int legColor = mix(0xFF3A4760, ACCENT, segHi[0]);
        int torsoColor = mix(workingPart == 3 ? 0xFF46598A : 0xFF46597A, ACCENT, segHi[1]);
        int armColor = mix(0xFFE7B886, ACCENT, segHi[2] * 0.85f);

        // The working segment's halo, wide and bright in proportion to the live effort.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(ACCENT);
        if (segHi[0] > 0.02f) {
            paint.setAlpha((int) (120 * segHi[0] * lit));
            paint.setStrokeWidth(u * (13f + 8f * effort));
            c.drawLine(hipX, hipY, kneeX, kneeY, paint);
            c.drawLine(kneeX, kneeY, ankX, ankY, paint);
        }
        if (segHi[1] > 0.02f) {
            paint.setAlpha((int) (120 * segHi[1] * lit));
            paint.setStrokeWidth(u * (19f + 8f * effort));
            c.drawLine(hipX, hipY, shX, shY, paint);
        }
        if (segHi[2] > 0.02f) {
            paint.setAlpha((int) (120 * segHi[2] * lit));
            paint.setStrokeWidth(u * (10f + 6f * effort));
            c.drawLine(shX, shY, elX, elY, paint);
            c.drawLine(elX, elY, hdX, hdY, paint);
        }
        paint.setAlpha(255);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        // A hot spot on the joint doing the work.
        int glowA = (int) (0x30 + 0xA0 * effort);
        if (workingPart == 0) {
            Fx.glow(c, kneeX, kneeY, u * 18f, (ACCENT & 0x00FFFFFF) | (glowA << 24));
        } else if (workingPart == 1) {
            Fx.glow(c, hipX, hipY, u * 18f, (ACCENT & 0x00FFFFFF) | (glowA << 24));
        } else if (workingPart == 2) {
            Fx.glow(c, elX, elY, u * 18f, (ACCENT & 0x00FFFFFF) | (glowA << 24));
        }

        // Legs, shoe.
        limb(c, hipX, hipY, kneeX, kneeY, u * 10f, legColor, u);
        limb(c, kneeX, kneeY, ankX, ankY, u * 8f, legColor, u);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(u * 5.5f);
        paint.setColor(0xFF0A0F18);
        c.drawLine(sx(5f), sy(42f), sx(-6f), sy(56f), paint);
        paint.setStrokeWidth(u * 4f);
        paint.setColor(0xFFE6EDF7);
        c.drawLine(sx(5f), sy(42f), sx(-6f), sy(56f), paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        // Torso and head.
        limb(c, hipX, hipY, shX, shY, u * 15f, torsoColor, u);
        paint.setColor(0xFF0A0F18);
        c.drawCircle(headX, headY, u * 11.2f, paint);
        paint.setColor(0xFF4A2F22);
        c.drawCircle(headX + u * 1.5f, headY - u * 1.2f, u * 10f, paint);
        paint.setColor(0xFFF1C27D);
        c.drawCircle(headX - u * 1.2f, headY + u * 0.8f, u * 8.8f, paint);
        paint.setColor(0x55FFFFFF);
        c.drawCircle(headX - u * 3.4f, headY - u * 2.4f, u * 2.4f, paint);

        // Strap: taut and lit while you pull, sagging as the recovery feeds it back.
        float pxS = sx(PULLEY_X);
        float pyS = sy(PULLEY_Y);
        float midX = (pxS + hdX) / 2f;
        float midY = (pyS + hdY) / 2f + slack * u * Math.min(7f, Math.abs(hdX - pxS) / u * 0.06f);
        // 3.29: the same quadratic curve as ten short straight lines. Each line is a convex shape
        // the GPU draws directly, where the stroked curve went through a software mask, three
        // times a frame. The opaque passes keep round caps (overlaps are invisible when opaque);
        // the translucent glow uses butt caps so the joints do not double up into beads.
        float qx = pxS;
        float qy = pyS;
        for (int i = 1, n = 0; i <= STRAP_SEG; i++) {
            float q = i / (float) STRAP_SEG;
            float iq = 1f - q;
            float x = iq * iq * pxS + 2f * iq * q * midX + q * q * hdX;
            float y = iq * iq * pyS + 2f * iq * q * midY + q * q * hdY;
            strapPts[n++] = qx;
            strapPts[n++] = qy;
            strapPts[n++] = x;
            strapPts[n++] = y;
            qx = x;
            qy = y;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(u * 2.6f);
        paint.setColor(0xFF0A0F18);
        c.drawLines(strapPts, paint);
        paint.setStrokeWidth(u * 1.5f);
        paint.setColor(mix(0xFF7F8FA6, ACCENT, effort));
        c.drawLines(strapPts, paint);
        if (effort > 0.05f) {
            paint.setStrokeCap(Paint.Cap.BUTT);
            paint.setColor(ACCENT);
            paint.setAlpha((int) (70 * effort));
            paint.setStrokeWidth(u * 5f);
            c.drawLines(strapPts, paint);
            paint.setAlpha(255);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);

        // Arm, then the handle in the hand.
        limb(c, shX, shY, elX, elY, u * 7f, armColor, u);
        limb(c, elX, elY, hdX, hdY, u * 6f, armColor, u);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(u * 3.4f);
        paint.setColor(0xFFE6EDF7);
        c.drawLine(hdX, hdY - u * 4.5f, hdX, hdY + u * 4.5f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(armColor);
        c.drawCircle(hdX + u * 1.2f, hdY, u * 3f, paint);
    }

    /** The handle's path: the drive in teal, wider where you pulled harder; the recovery in blue. */
    private void drawTrail(Canvas c, float u) {
        if (trailCount < 2) {
            return;
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        int start = (trailHead - trailCount + TRAIL) % TRAIL;
        for (int i = 1; i < trailCount; i++) {
            int a = (start + i - 1) % TRAIL;
            int bIdx = (start + i) % TRAIL;
            if (Math.abs(trailX[bIdx] - trailX[a]) > 40f) {
                continue;
            }
            float age = i / (float) trailCount;
            float e = trailE[bIdx];
            paint.setColor(trailDrive[bIdx] ? mix(ACCENT, WARN, e * 0.6f) : BLUE);
            paint.setAlpha((int) (20 + 200 * age * age));
            paint.setStrokeWidth(dp(2f) + u * (trailDrive[bIdx] ? 0.6f + 2.6f * e : 0.5f));
            c.drawLine(sx(trailX[a]), sy(trailY[a]), sx(trailX[bIdx]), sy(trailY[bIdx]), paint);
        }
        paint.setAlpha(255);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A ring off the foot stretcher at the catch, another off the handle at the finish. */
    private void drawFlashes(Canvas c, float u) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        if (catchFlash > 0f) {
            float k = 1f - catchFlash;
            paint.setColor(ACCENT);
            paint.setAlpha((int) (220 * catchFlash));
            paint.setStrokeWidth(u * (0.5f + 2.5f * catchFlash));
            c.drawCircle(sx(1f), sy(52f), u * (6f + 26f * k), paint);
        }
        if (finishFlash > 0f) {
            float k = 1f - finishFlash;
            paint.setColor(TEXT);
            paint.setAlpha((int) (180 * finishFlash));
            paint.setStrokeWidth(u * (0.5f + 2f * finishFlash));
            c.drawCircle(sx(you[HD_X]), sy(you[HD_Y]), u * (4f + 18f * k), paint);
        }
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * The live cue, pinned to the part of the body it is about: a callout above the tank with a
     * leader to that part, lit when the cue's moment in the stroke comes round, and a motion hint
     * drawn on the body showing which way to put it right.
     */
    private void drawHeroCue(Canvas c, float heroL, float figT, float u) {
        boolean fixed = cueFixedTimer > 0f && cueFixedIndex >= 0;
        int k = fixed ? cueFixedIndex : cue;
        float boxL = heroL + dp(16f);
        float boxT = figT + dp(6f);
        if (k == CUE_NONE) {
            if (strokes == 0) {
                calloutBox(c, boxL, boxT, "COACH", "ROW A FEW STROKES", ACCENT, 0f, 0.4f);
            }
            return;
        }
        // Where on the body, when in the stroke, and which way to move.
        float ax;
        float ay;
        float dx = 0f;
        float dy = 0f;
        boolean active;
        switch (k) {
            case CUE_LATE:
                ax = you[KNEE_X];
                ay = you[KNEE_Y];
                dy = -1f;
                active = workingPart == 0;
                break;
            case CUE_EARLY:
                ax = you[HD_X];
                ay = you[HD_Y];
                dx = 1f;
                active = workingPart == 2 || (inDrive && workingPart == 1);
                break;
            case CUE_RUSH:
                ax = you[HIP_X];
                ay = 46f;
                active = workingPart == 3;
                break;
            case CUE_SHORT:
                ax = you[HIP_X];
                ay = 46f;
                dx = -1f;
                active = workingPart == 3 && legs < 0.4f;
                break;
            case CUE_PAUSE:
                ax = you[HIP_X];
                ay = 46f;
                active = !inDrive && legs < 0.06f;
                break;
            case CUE_FADE:
                ax = (PULLEY_X + you[HD_X]) / 2f;
                ay = (PULLEY_Y + you[HD_Y]) / 2f;
                dx = 1f;
                active = inDrive;
                break;
            default:   // CUE_VARY
                ax = you[HD_X];
                ay = you[HD_Y];
                active = true;
                break;
        }
        int color = fixed ? ACCENT : WARN;
        float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 7);
        float heat = fixed ? 1f : active ? 0.65f + 0.35f * pulse : 0.3f;
        float axS = sx(ax);
        float ayS = sy(ay);

        // A fixed cue bursts off the body part it was about.
        if (cuesFixed != celebratedFixes) {
            celebratedFixes = cuesFixed;
            if (fixed) {
                confetti.burst(axS, ayS, 26, dp(260f), 1.1f, dp(3.5f), ACCENT, true);
                confetti.burst(axS, ayS, 10, dp(180f), 0.9f, dp(3f), WARN, true);
            }
        }

        // The slide fault shows itself: a bracket between your seat and the ideal one.
        if (k == CUE_RUSH && !fixed) {
            float gx = sx(ideal[HIP_X]);
            float yx = sx(you[HIP_X]);
            if (Math.abs(gx - yx) > u * 2f) {
                float by = sy(RAIL_TOP) + u * 5f;
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(u * 1.2f);
                paint.setColor(WARN);
                paint.setAlpha((int) (255 * heat));
                c.drawLine(gx, by, yx, by, paint);
                c.drawLine(gx, by - u * 2.5f, gx, by + u * 2.5f, paint);
                c.drawLine(yx, by - u * 2.5f, yx, by + u * 2.5f, paint);
                paint.setAlpha(255);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        if (k == CUE_PAUSE && !fixed && active) {
            // Sitting at the catch: a pause mark over the seat, blinking until you go.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(WARN);
            paint.setAlpha((int) (255 * heat));
            float px = sx(you[HIP_X]);
            float py = sy(66f);
            c.drawRoundRect(px - u * 4f, py - u * 5f, px - u * 1.5f, py + u * 5f, u, u, paint);
            c.drawRoundRect(px + u * 1.5f, py - u * 5f, px + u * 4f, py + u * 5f, u, u, paint);
            paint.setAlpha(255);
        }
        if (k == CUE_VARY && !fixed) {
            // Same stroke: a target ring round the handle, breathing.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(u * 1f);
            paint.setColor(WARN);
            paint.setAlpha((int) (200 * heat));
            c.drawCircle(axS, ayS, u * (9f + 3f * pulse), paint);
            paint.setAlpha(255);
            paint.setStyle(Paint.Style.FILL);
        }
        if ((dx != 0f || dy != 0f) && !fixed && active) {
            chevrons(c, axS, ayS, dx, dy, color, heat, u);
        }

        // Leader from the callout to the body, with a ring that pulses on the part.
        String head = fixed ? "FIXED" : "WORK ON THIS";
        String title = fixed ? CUE_DONE[k] : CUE_TITLE[k];
        float boxR = calloutBox(c, boxL, boxT, head, title, color, fixed ? 1f : cueArrive, heat);
        float lx0 = Math.min(boxR - dp(24f), Math.max(boxL + dp(24f), axS));
        float ly0 = boxT + dp(66f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(color);
        paint.setAlpha((int) (90 + 150 * heat));
        path.rewind();
        path.moveTo(lx0, ly0);
        path.quadTo(lx0, (ly0 + ayS) / 2f, axS, ayS);
        c.drawPath(path, paint);
        paint.setStrokeWidth(u * 1.1f);
        c.drawCircle(axS, ayS, u * (4f + 3f * (active ? pulse : 0f)), paint);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawCircle(axS, ayS, u * 1.6f, paint);
    }

    /**
     * The callout card: small heading, big title. Slides and pops in as a new cue arrives.
     * Returns its right edge.
     */
    private float calloutBox(Canvas c, float l, float t, String head, String title, int color, float arrive, float heat) {
        float w = Math.max(boldWidth(title, 20f), labelWidth(head, 10f)) + dp(36f);
        float h = dp(66f);
        float in = smooth(clamp01(arrive));
        c.save();
        c.translate(-in * dp(30f), 0f);
        c.scale(1f + 0.2f * in, 1f + 0.2f * in, l, t + h / 2f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE0081019);
        c.drawRoundRect(l, t, l + w, t + h, dp(12f), dp(12f), paint);
        c.drawRoundRect(l, t, l + w, t + h, dp(12f), dp(12f), shaded(gradient(GRAD_TWO, l, 0, l + w, 0,
                (color & 0x00FFFFFF) | 0x30000000, color & 0x00FFFFFF, 0)));
        unshade();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(color);
        paint.setAlpha((int) (80 + 175 * heat));
        c.drawRoundRect(l, t, l + w, t + h, dp(12f), dp(12f), paint);
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(l + dp(4f), t + dp(10f), l + dp(9f), t + h - dp(10f), dp(2.5f), dp(2.5f), paint);
        label(c, head, l + dp(20f), t + dp(22f), 10f, FAINT, Paint.Align.LEFT);
        bold(c, title, l + dp(20f), t + dp(53f), 20f, color, Paint.Align.LEFT);
        c.restore();
        return l + w;
    }

    /** Three chevrons streaming in the direction to move, so a cue shows motion, not just words. */
    private void chevrons(Canvas c, float x, float y, float dx, float dy, int color, float heat, float u) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(u * 1.6f);
        float spacing = u * 6f;
        float drift = (float) ((sessionSeconds * 2.2) % 1.0);
        float px = -dy;
        float py = dx;
        for (int i = 0; i < 3; i++) {
            float d = u * 9f + (i + drift) * spacing;
            float cx = x + dx * d;
            float cy = y - dy * d;   // dy is in machine units, y up
            float fade = 1f - (i + drift) / 3f;
            paint.setColor(color);
            paint.setAlpha((int) (255 * heat * clamp01(fade)));
            float s = u * 3.2f;
            c.drawLine(cx - dx * s + px * s, cy + dy * s - py * s, cx, cy, paint);
            c.drawLine(cx - dx * s - px * s, cy + dy * s + py * s, cx, cy, paint);
        }
        paint.setAlpha(255);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** The hero's bottom strip: legs/back/arms meters on the left, your rhythm against 1:2 on the right. */
    private void drawHeroStrip(Canvas c, float l, float t, float r, float b, float reachFrac) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x0CFFFFFF);
        c.drawRect(l + dp(16f), t - dp(4f), r - dp(16f), t - dp(3f), paint);
        float x = l + dp(18f);
        float split = l + (r - l) * 0.47f;
        float mw = (split - x - dp(24f)) / 3f;
        phaseMeter(c, x, t, mw, "LEGS", legs, workingPart == 0);
        phaseMeter(c, x + mw + dp(12f), t, mw, "BACK", back, workingPart == 1);
        phaseMeter(c, x + 2 * (mw + dp(12f)), t, mw, "ARMS", arms, workingPart == 2);
        if (reachFrac < 0.97f) {
            int pct = Math.round(reachFrac * 100);
            if (pct != reachShownPct) {
                reachShownPct = pct;
                reachText = pct + "% of your reach";
            }
            label(c, "short at the catch", x, t + dp(58f), 10f, WARN, Paint.Align.LEFT);
            label(c, reachText, x, t + dp(74f), 10f, WARN, Paint.Align.LEFT);
        } else if (lastDriveSec > 0) {
            refreshPaced();
            label(c, "paced by your last stroke", x, t + dp(58f), 10f, FAINT, Paint.Align.LEFT);
            label(c, pacedText, x, t + dp(74f), 10f, FAINT, Paint.Align.LEFT);
        }

        // Rhythm: your drive and recovery against the same drive at 1:2, with both playheads.
        float rx0 = split + dp(70f);
        float rx1 = r - dp(70f);
        label(c, "RHYTHM", split + dp(8f), t + dp(14f), 9f, FAINT, Paint.Align.LEFT);
        if (lastDriveSec <= 0) {
            label(c, "row a stroke to see your drive against your recovery", split + dp(8f), t + dp(42f), 10f,
                    FAINT, Paint.Align.LEFT);
            return;
        }
        refreshPaced();
        float d = lastDriveSec;
        float rec = Math.max(0f, lastRecoverySec);
        float total = Math.max(d + rec, 3f * d) * 1.04f;
        float yYou = t + dp(26f);
        float yIdeal = t + dp(54f);
        float bh = dp(13f);
        label(c, "YOU", split + dp(8f), yYou + dp(11f), 10f, TEXT, Paint.Align.LEFT);
        label(c, "IDEAL", split + dp(8f), yIdeal + dp(11f), 10f, GHOST_RIM, Paint.Align.LEFT);
        rhythmBar(c, rx0, rx1, yYou, bh, d / total, rec / total, ACCENT, BLUE);
        rhythmBar(c, rx0, rx1, yIdeal, bh, d / total, 2f * d / total, mix(ACCENT, PANEL_MID, 0.55f),
                mix(BLUE, PANEL_MID, 0.55f));
        float youT = inDrive ? Math.min(phaseClock, d) : d + Math.min(phaseClock, rec);
        float ghostT = ghostInDrive ? Math.min(ghostClock, d) : d + Math.min(ghostClock, 2f * d);
        playhead(c, rx0 + (rx1 - rx0) * clamp01(youT / total), yYou, bh, TEXT);
        playhead(c, rx0 + (rx1 - rx0) * clamp01(ghostT / total), yIdeal, bh, GHOST_RIM);
        float ratio = d > 0 ? rec / d : 0f;
        int rc = ratio >= 1.5f && ratio <= 3.2f ? ACCENT : WARN;
        bold(c, youRatioText, r - dp(18f), yYou + dp(12f), 14f, rc, Paint.Align.RIGHT);
        bold(c, "1:2.0", r - dp(18f), yIdeal + dp(12f), 14f, GHOST_RIM, Paint.Align.RIGHT);
    }

    private void refreshPaced() {
        if (lastDriveSec != pacedDrive || lastRecoverySec != pacedRec) {
            pacedDrive = lastDriveSec;
            pacedRec = lastRecoverySec;
            pacedText = String.format(Locale.US, "%.1f s drive  %.1f s rec", lastDriveSec, lastRecoverySec);
            youRatioText = String.format(Locale.US, "1:%.1f", lastDriveSec > 0 ? lastRecoverySec / lastDriveSec : 0f);
        }
    }

    private void rhythmBar(Canvas c, float x0, float x1, float y, float h, float driveFrac, float recFrac,
                           int driveColor, int recColor) {
        track(c, x0, y, x1, y + h);
        float xd = x0 + (x1 - x0) * clamp01(driveFrac);
        float xr = x0 + (x1 - x0) * clamp01(driveFrac + recFrac);
        gloss(c, x0, y, xd, y + h, driveColor);
        gloss(c, xd + dp(2f), y, xr, y + h, recColor);
    }

    private void playhead(Canvas c, float x, float y, float h, int color) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xC0000000);
        c.drawRoundRect(x - dp(3f), y - dp(5f), x + dp(3f), y + h + dp(5f), dp(2f), dp(2f), paint);
        paint.setColor(color);
        c.drawRoundRect(x - dp(1.5f), y - dp(4f), x + dp(1.5f), y + h + dp(4f), dp(1.5f), dp(1.5f), paint);
    }

    private void phaseMeter(Canvas c, float x, float t, float w, String name, float value, boolean active) {
        label(c, name, x, t + dp(16f), 10f, active ? ACCENT : FAINT, Paint.Align.LEFT);
        float by = t + dp(24f);
        track(c, x, by, x + w, by + dp(12f));
        float end = x + w * clamp01(value);
        gloss(c, x, by, end, by + dp(12f), active ? ACCENT : 0xFF4A5670);
        if (active && end - x > dp(6f)) {
            Fx.glow(c, end - dp(3f), by + dp(6f), dp(18f), (ACCENT & 0x00FFFFFF) | ((int) (0x50 + 0x8F * effort) << 24));
        }
    }

    /** The score, flying from the handle to its card as the stroke is scored. */
    private void drawScoreFlight(Canvas c, float dt) {
        scorePop = Math.max(0f, scorePop - dt * 1.5f);
        if (flyT < 0f) {
            return;
        }
        flyT += dt / 0.6f;
        if (flyT >= 1f) {
            flyT = -1f;
            landScore();
            return;
        }
        // Routed, not lobbed: a quadratic whose control point sits level with the handle under the
        // card, so the score runs out to the right low across the figure and only climbs once it
        // is past the hero's edge - clear of the phase word (top right of the hero) and the cue
        // callout (top left). The old upward arc landed on top of the phase word.
        float e = flyT * flyT * (3f - 2f * flyT);
        float ie = 1f - e;
        float x = ie * ie * flyX0 + 2f * e * ie * scoreCardX + e * e * scoreCardX;
        float y = ie * ie * flyY0 + 2f * e * ie * flyY0 + e * e * scoreCardY;
        int color = lastScore >= 80 ? ACCENT : lastScore >= 60 ? WARN : BAD;
        float s = 1f + 0.4f * (float) Math.sin(Math.PI * flyT);
        Fx.glow(c, x, y, dp(46f), (color & 0x00FFFFFF) | 0x70000000);
        c.save();
        c.scale(s, s, x, y);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE0081019);
        c.drawRoundRect(x - dp(34f), y - dp(20f), x + dp(34f), y + dp(20f), dp(20f), dp(20f), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2.5f));
        paint.setColor(color);
        c.drawRoundRect(x - dp(34f), y - dp(20f), x + dp(34f), y + dp(20f), dp(20f), dp(20f), paint);
        paint.setStyle(Paint.Style.FILL);
        bold(c, flyText, x, y + dp(9f), 22f, color, Paint.Align.CENTER);
        c.restore();
    }

    /** Puts the latest score on the card, with the card's landing flourish. */
    private void landScore() {
        shownScore = lastScore;
        shownScoreText = String.valueOf(Math.round(lastScore));
        scoreShown = true;
        scorePop = 1f;
    }

    /**
     * One limb of the figure, given form: a dark outline a little wider than the limb, the limb's
     * colour, and a highlight shifted toward the light (up and to the left).
     */
    private void limb(Canvas c, float x0, float y0, float x1, float y1, float width, int color, float u) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width + 2.4f * u);
        paint.setColor(0xFF0A0F18);
        c.drawLine(x0, y0, x1, y1, paint);
        paint.setStrokeWidth(width);
        paint.setColor(color);
        c.drawLine(x0, y0, x1, y1, paint);
        paint.setStrokeWidth(width * 0.32f);
        paint.setColor(mix(color, 0xFFFFFFFF, 0.45f));
        paint.setAlpha(150);
        float ox = -width * 0.18f;
        float oy = -width * 0.2f;
        c.drawLine(x0 + ox, y0 + oy, x1 + ox, y1 + oy, paint);
        paint.setAlpha(255);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /* ---------- the glass-instrument look (3.25 graphics pass) ---------- */

    /**
     * A cached gradient. Coordinates are rounded to whole pixels for the key, so a panel that sits
     * still reuses one shader for its whole life; the cache only refills when the layout changes.
     */
    private Shader gradient(int kind, float x0, float y0, float x1, float y1, int c0, int c1, int c2) {
        int ix0 = Math.round(x0);
        int iy0 = Math.round(y0);
        int ix1 = Math.round(x1);
        int iy1 = Math.round(y1);
        long k = kind + 1;
        k = k * 1000003L ^ ix0;
        k = k * 1000003L ^ iy0;
        k = k * 1000003L ^ ix1;
        k = k * 1000003L ^ iy1;
        k = k * 1000003L ^ c0;
        k = k * 1000003L ^ c1;
        k = k * 1000003L ^ c2;
        for (int i = 0; i < shaderCount; i++) {
            if (shaderKeys[i] == k) {
                return shaderCache[i];
            }
        }
        Shader s;
        if (kind == GRAD_THREE) {
            s = new LinearGradient(ix0, iy0, ix1, iy1, new int[] {c0, c1, c2}, null, Shader.TileMode.CLAMP);
        } else if (kind == GRAD_BAND) {
            // Soft-edged band: transparent edge, full centre, transparent edge.
            s = new LinearGradient(ix0, iy0, ix1, iy1, new int[] {c0, c1, c1, c0},
                    new float[] {0f, 0.34f, 0.66f, 1f}, Shader.TileMode.CLAMP);
        } else if (kind == GRAD_RADIAL) {
            s = new RadialGradient(ix0, iy0, Math.max(1, ix1), c0, c1, Shader.TileMode.CLAMP);
        } else {
            s = new LinearGradient(ix0, iy0, ix1, iy1, c0, c1, Shader.TileMode.CLAMP);
        }
        int slot;
        if (shaderCount < SHADER_SLOTS) {
            slot = shaderCount++;
        } else {
            slot = shaderNext;
            shaderNext = (shaderNext + 1) % SHADER_SLOTS;
        }
        shaderKeys[slot] = k;
        shaderCache[slot] = s;
        return s;
    }

    /** fxPaint ready to fill with {@code s}: opaque white first, or the shader draws at a stale alpha. */
    private Paint shaded(Shader s) {
        fxPaint.setStyle(Paint.Style.FILL);
        fxPaint.setColor(0xFFFFFFFF);
        fxPaint.setShader(s);
        return fxPaint;
    }

    private void unshade() {
        fxPaint.setShader(null);
    }

    /**
     * A dark glass panel: a soft drop shadow, a top-lit vertical gradient, a hairline rim and a
     * brighter 1px top edge where the light catches it. Every card on this screen uses it.
     */
    private void glass(Canvas c, float l, float t, float r, float b, float rad) {
        // 3.29: the panels never move, so they live in the baked backdrop. A panel is drawn live
        // only when it is not in the bake (first frame, or after a layout change), and then the
        // backdrop is rebaked at the end of the frame.
        if (!inBackdrop(BAKE_GLASS, l, t, r, b, rad)) {
            glassLive(c, l, t, r, b, rad);
        }
    }

    private static final int BAKE_GLASS = 0;
    private static final int BAKE_STAGE = 1;

    /**
     * Records one static backdrop item, in draw order, and says whether the baked backdrop already
     * holds it in the same place. When it does not, the caller draws it live this frame and the
     * backdrop is rebaked from this frame's list.
     */
    private boolean inBackdrop(int kind, float a, float b, float cc, float d, float e) {
        int i = glassNowCount;
        if (i >= GLASS_MAX) {
            return false;
        }
        int o = i * 6;
        glassNow[o] = kind;
        glassNow[o + 1] = a;
        glassNow[o + 2] = b;
        glassNow[o + 3] = cc;
        glassNow[o + 4] = d;
        glassNow[o + 5] = e;
        glassNowCount = i + 1;
        if (backdropValid && i < glassBakedCount) {
            boolean same = true;
            for (int k = 0; k < 6; k++) {
                if (glassBaked[o + k] != glassNow[o + k]) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return true;
            }
        }
        glassStale = true;
        return false;
    }

    /** {@link #glass}, drawn now: used by the bake, and by the cue card, which slides. */
    private void glassLive(Canvas c, float l, float t, float r, float b, float rad) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x50000000);
        c.drawRoundRect(l + dp(1f), t + dp(4f), r + dp(1f), b + dp(4f), rad, rad, paint);
        c.drawRoundRect(l, t, r, b, rad, rad,
                shaded(gradient(GRAD_THREE, 0, t, 0, b, PANEL_TOP, PANEL_MID, PANEL_BOT)));
        unshade();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0xFF1C2736);
        float hw = dp(0.5f);
        c.drawRoundRect(l + hw, t + hw, r - hw, b - hw, rad, rad, paint);
        paint.setColor(0x30FFFFFF);
        c.drawLine(l + rad, t + dp(1f), r - rad, t + dp(1f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A recessed bar track: darker than the panel, with a faint lit lower lip. */
    private void track(Canvas c, float l, float t, float r, float b) {
        float rad = (b - t) / 2f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF070C14);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x16FFFFFF);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A glossy bar fill: the colour, a bright upper sheen and a darker lower half. */
    private void gloss(Canvas c, float l, float t, float r, float b, int color) {
        if (r - l < dp(1f)) {
            return;
        }
        float h = b - t;
        float rad = Math.min(h / 2f, (r - l) / 2f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setColor(0x30000000);
        c.drawRoundRect(l, t + h * 0.55f, r, b, rad, rad, paint);
        if (r - l > h) {
            paint.setColor(0x55FFFFFF);
            c.drawRoundRect(l + rad * 0.6f, t + h * 0.14f, r - rad * 0.6f, t + h * 0.42f,
                    h * 0.14f, h * 0.14f, paint);
        }
    }

    /** A glossy chip: a vertical gradient from a lit top to a deep bottom, with a rim. */
    private void chip(Canvas c, float l, float t, float r, float b, float rad, int base) {
        c.drawRoundRect(l, t, r, b, rad, rad, shaded(gradient(GRAD_TWO, 0, t, 0, b,
                mix(base, 0xFFFFFFFF, 0.10f), mix(base, 0xFF000000, 0.30f), 0)));
        unshade();
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x1EFFFFFF);
        c.drawRoundRect(l, t, r, b, rad, rad, paint);
        paint.setColor(0x38FFFFFF);
        c.drawLine(l + rad, t + dp(1f), r - rad, t + dp(1f), paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /**
     * A line that glows: a wide faint halo, a tighter bloom, the coloured core and a hot near-white
     * centre. Four strokes of one reused path - no blur filter, which would drop to software.
     */
    private void glowStroke(Canvas c, Path p, int color, float core) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        paint.setAlpha(26);
        paint.setStrokeWidth(core * 4.4f);
        c.drawPath(p, paint);
        paint.setAlpha(60);
        paint.setStrokeWidth(core * 2.3f);
        c.drawPath(p, paint);
        paint.setAlpha(255);
        paint.setStrokeWidth(core);
        c.drawPath(p, paint);
        paint.setColor(mix(color, 0xFFFFFFFF, 0.65f));
        paint.setAlpha(190);
        paint.setStrokeWidth(Math.max(dp(1f), core * 0.32f));
        c.drawPath(p, paint);
        paint.setAlpha(255);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    /** A lit dot: halo, body, and a small specular highlight up and to the left. */
    private void litDot(Canvas c, float x, float y, float rad, int color) {
        Fx.glow(c, x, y, rad * 2.4f, (color & 0x00FFFFFF) | 0x60000000);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawCircle(x, y, rad, paint);
        paint.setColor(0x40000000);
        c.drawCircle(x + rad * 0.18f, y + rad * 0.22f, rad * 0.78f, paint);
        paint.setColor(color);
        c.drawCircle(x - rad * 0.06f, y - rad * 0.06f, rad * 0.8f, paint);
        paint.setColor(0xB0FFFFFF);
        c.drawCircle(x - rad * 0.32f, y - rad * 0.34f, rad * 0.26f, paint);
    }

    /** The size {@link #label} and {@link #bold} actually draw at - GameView's curve, mirrored. */
    private static float shownDp(float sizeDp) {
        float scale;
        if (sizeDp <= 10f) {
            scale = 1.35f;
        } else if (sizeDp >= 30f) {
            scale = 1.08f;
        } else {
            scale = 1.35f + (1.08f - 1.35f) * ((sizeDp - 10f) / 20f);
        }
        return sizeDp * scale;
    }

    /** Width of {@code s} as {@link #label} draws it. */
    private float labelWidth(String s, float sizeDp) {
        dimPaint.setTextSize(dp(shownDp(sizeDp)));
        dimPaint.setFakeBoldText(false);
        return dimPaint.measureText(s);
    }

    /** Width of {@code s} as {@link #bold} draws it. */
    private float boldWidth(String s, float sizeDp) {
        textPaint.setTextSize(dp(shownDp(sizeDp)));
        return textPaint.measureText(s);
    }

    /* ---------- render ---------- */

    @Override
    protected void render(Canvas c, float dt) {
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        // 3.29: the backdrop, every glass panel and the metric dividers are one baked, opaque
        // bitmap - one textured quad instead of three full-screen fills and ~35 panel draws.
        glassNowCount = 0;
        glassStale = false;
        backdropValid = backdrop != null && backdropW == (int) w && backdropH == (int) h;
        if (backdropValid) {
            c.drawBitmap(backdrop, 0f, 0f, null);
        } else {
            drawBackdrop(c, w, h);
            glassStale = true;
        }

        float pad = dp(20f);
        float gapX = dp(14f);
        // 3.26 layout: the stroke is the hero. Your figure on the erg against the ideal ghost takes
        // the top left; the best and latest drive curves replay under it; the scoring, cue, drills,
        // drive length, paddle trace and the map / skills / report band fill the right column.
        float split = w * 0.47f;
        float heroB = h * 0.66f;
        drawHero(c, pad, pad * 0.5f, split, heroB, dt);

        // Under the hero: best and latest, replayed side by side.
        replayClock += dt;
        float longest = Math.max(0.5f, Math.max(bestDriveSec, lastDriveSec));
        if (replayClock > longest + 1.4f) {
            replayClock = 0f;
        }
        latestFlash = Math.max(0f, latestFlash - dt * 1.5f);
        float mid = (pad + split) / 2f;
        drawReplay(c, pad, heroB + dp(12f), mid - gapX / 2f, h - dp(10f), true);
        drawReplay(c, mid + gapX / 2f, heroB + dp(12f), split, h - dp(10f), false);

        // Right column: score, cue, metrics.
        float rx = split + dp(24f);
        float right = w - pad;
        drawScore(c, rx, dt);
        drawCue(c, rx + dp(140f), dp(10f), right, dp(124f), dt);
        PulseMeter.Stroke s = status == null ? null : status.meter.lastStroke;
        refreshMetrics(s);
        float col = (right - rx) / 4f;
        float gy = dp(150f);
        if (!backdropValid) {
            drawDividers(c, rx, gy, col);
        }
        metric(c, rx, gy, metricText[0], "SHAPE MATCH");
        metric(c, rx + col, gy, metricText[1], "CONSISTENCY");
        metric(c, rx + 2 * col, gy, metricText[2], "RATIO (AIM 1:2)");
        metric(c, rx + 3 * col, gy, metricText[3], "PEAK AT (AIM 30-55%)");
        metric(c, rx, gy + dp(60f), metricText[4], "DRIVE");
        metric(c, rx + col, gy + dp(60f), metricText[5], "POWER");
        metric(c, rx + 2 * col, gy + dp(60f), metricText[6], "PEAK FORCE");
        if (hasSteering()) {
            float roll = steering() * 35f;
            int deg = Math.round(roll);
            if (deg != steerShown) {
                steerShown = deg;
                steerText = String.format(Locale.US, "%+d°", deg);
            }
            metric(c, rx + 3 * col, gy + dp(60f), steerText,
                    Math.abs(roll) > 6 ? "HANDLE NOT LEVEL" : "HANDLE LEVEL");
        } else {
            metric(c, rx + 3 * col, gy + dp(60f), metricText[7], "STROKES COACHED");
        }
        drawCompare(c, rx - dp(8f), gy + dp(80f), right, gy + dp(142f), dt);
        float trainB = gy + dp(150f) + dp(104f);
        drawTraining(c, rx - dp(8f), gy + dp(150f), right, trainB, dt);

        // Drive length and the live paddle trace.
        float midT = trainB + dp(12f);
        float midB = Math.min(midT + dp(150f), h * 0.70f);
        float lenR = rx - dp(8f) + (right - rx + dp(8f)) * 0.40f;
        drawLength(c, rx - dp(8f), midT, lenR - gapX / 2f, midB, dt);
        drawLiveTrace(c, lenR + gapX / 2f, midT, right, midB, dt);

        // The consistency map, the skill tree or the report card.
        drawBottom(c, rx - dp(8f), midB + dp(12f), right, h - dp(10f), dt);

        // Drill verdict stamp, over everything.
        if (stampTimer > 0f) {
            stampTimer -= dt;
            float a = Math.min(1f, stampTimer / 0.5f);
            float pop = 1f + Math.max(0f, stampTimer - 3.6f) * 1.5f;
            c.save();
            c.translate(w * 0.5f, h * 0.45f);
            c.rotate(-6f);
            c.scale(pop, pop);
            int colr = stampPassed ? ACCENT : BAD;
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(colr);
            paint.setAlpha((int) (45 * a));
            paint.setStrokeWidth(dp(20f));
            c.drawRoundRect(-dp(250f), -dp(60f), dp(250f), dp(50f), dp(16f), dp(16f), paint);
            paint.setStrokeWidth(dp(6f));
            paint.setAlpha((int) (230 * a));
            c.drawRoundRect(-dp(250f), -dp(60f), dp(250f), dp(50f), dp(16f), dp(16f), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE0070D16);
            paint.setAlpha((int) (200 * a));
            c.drawRoundRect(-dp(246f), -dp(56f), dp(246f), dp(46f), dp(14f), dp(14f), paint);
            paint.setAlpha(255);
            bold(c, stampText, 0, dp(14f), 48f, colr, Paint.Align.CENTER);
            c.restore();
        }

        // Celebration confetti, then the badge banner above everything.
        confetti.step(dt, dp(520f));
        confetti.draw(c);
        drawScoreFlight(c, dt);
        drawBadgeBanner(c, w, h, dt);

        if (glassStale || glassNowCount != glassBakedCount) {
            bakeBackdrop(w, h, rx, gy, col);
        }
    }

    /* ---------- 3.29 perf: static layers baked once, blitted every frame ---------- */

    /** Bitmaps wider or taller than this are not baked: old mobile GPUs cap textures at 2048. */
    private static final int BAKE_MAX = 2048;
    private static final int GLASS_MAX = 16;
    private final float[] glassNow = new float[GLASS_MAX * 6];
    private final float[] glassBaked = new float[GLASS_MAX * 6];
    private int glassNowCount;
    private int glassBakedCount = -1;
    private boolean glassStale;
    private boolean backdropValid;
    private Bitmap backdrop;
    private Canvas backdropCanvas;
    private int backdropW;
    private int backdropH;

    /** Deep backdrop: a top-lit gradient and two faint pools of light behind the glass panels. */
    private void drawBackdrop(Canvas c, float w, float h) {
        c.drawRect(0, 0, w, h, shaded(gradient(GRAD_THREE, 0, 0, 0, h, 0xFF0B1422, 0xFF070D16, 0xFF04080E)));
        unshade();
        Fx.glow(c, w * 0.28f, h * 0.10f, w * 0.42f, 0x1035D0BA);
        Fx.glow(c, w * 0.82f, h * 0.88f, w * 0.36f, 0x106F8CFF);
    }

    /** Hairline dividers between the metric columns, fading out top and bottom. */
    private void drawDividers(Canvas c, float rx, float gy, float col) {
        Shader divider = gradient(GRAD_THREE, 0, gy - dp(22f), 0, gy + dp(74f), 0x00FFFFFF, 0x1CFFFFFF, 0x00FFFFFF);
        for (int i = 1; i < 4; i++) {
            float dx = rx + i * col - dp(14f);
            c.drawRect(dx, gy - dp(22f), dx + dp(1f), gy + dp(74f), shaded(divider));
        }
        unshade();
    }

    /** Bakes the backdrop, this frame's panels and the dividers. Runs on a layout change only. */
    private void bakeBackdrop(float w, float h, float rx, float gy, float col) {
        int bw = (int) w;
        int bh = (int) h;
        if (bw <= 0 || bh <= 0 || bw > BAKE_MAX || bh > BAKE_MAX) {
            backdrop = null;
            backdropCanvas = null;
            return;
        }
        if (backdrop == null || backdrop.getWidth() != bw || backdrop.getHeight() != bh) {
            backdrop = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            backdropCanvas = new Canvas(backdrop);
        }
        Canvas bc = backdropCanvas;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        drawBackdrop(bc, w, h);
        for (int i = 0; i < glassNowCount; i++) {
            int o = i * 6;
            if (glassNow[o] == BAKE_GLASS) {
                glassLive(bc, glassNow[o + 1], glassNow[o + 2], glassNow[o + 3], glassNow[o + 4], glassNow[o + 5]);
            } else if (glassNow[o] == BAKE_STAGE) {
                float ox = hOx;
                float oy = hOy;
                float ou = hU;
                hOx = glassNow[o + 3];
                hOy = glassNow[o + 4];
                hU = glassNow[o + 5];
                drawStageStatic(bc, glassNow[o + 1], glassNow[o + 2]);
                hOx = ox;
                hOy = oy;
                hU = ou;
            }
        }
        drawDividers(bc, rx, gy, col);
        backdrop.setHasAlpha(false);
        backdrop.prepareToDraw();
        System.arraycopy(glassNow, 0, glassBaked, 0, glassNowCount * 6);
        glassBakedCount = glassNowCount;
        backdropW = bw;
        backdropH = bh;
    }

    /** One bitmap-backed layer: its own canvas, and where it sits on screen in whole pixels. */
    private static final class Layer {
        Bitmap bmp;
        Canvas canvas;
        int x;
        int y;
        long key = Long.MIN_VALUE;
        Object ref;

        /**
         * Sizes the layer to cover l..r, t..b, cleared, with its canvas translated into screen
         * coordinates. Returns null when it cannot be baked (empty, or too big for a texture).
         */
        Canvas begin(float l, float t, float r, float b) {
            int x0 = (int) Math.floor(l);
            int y0 = (int) Math.floor(t);
            int bw = (int) Math.ceil(r) - x0;
            int bh = (int) Math.ceil(b) - y0;
            if (bw <= 0 || bh <= 0 || bw > BAKE_MAX || bh > BAKE_MAX) {
                bmp = null;
                canvas = null;
                return null;
            }
            if (bmp == null || bmp.getWidth() != bw || bmp.getHeight() != bh) {
                bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                canvas = new Canvas(bmp);
            } else {
                bmp.eraseColor(0);
            }
            x = x0;
            y = y0;
            canvas.save();
            canvas.translate(-x0, -y0);
            return canvas;
        }

        void end() {
            canvas.restore();
            bmp.prepareToDraw();
        }

        void drop() {
            bmp = null;
            canvas = null;
            key = Long.MIN_VALUE;
            ref = null;
        }
    }

    private static long mixKey(long k, int v) {
        return k * 1000003L ^ v;
    }

    private static long mixKey(long k, float v) {
        return k * 1000003L ^ Float.floatToIntBits(v);
    }

    private static long mixCurve(long k, float[] curve) {
        for (float v : curve) {
            k = k * 31L + Float.floatToIntBits(v);
        }
        return k;
    }

    /**
     * The stroke score on its own glass card. A new score lands with a flourish - it pops, a halo
     * of its colour flares behind it and the bar underneath slides to the new value - then settles.
     */
    private void drawScore(Canvas c, float rx, float dt) {
        float l = rx - dp(8f);
        float t = dp(10f);
        float r = rx + dp(130f);
        float b = dp(124f);
        glass(c, l, t, r, b, dp(14f));
        // The card shows the score once it has flown here from the handle (drawScoreFlight).
        scoreCardX = (l + r) / 2f;
        scoreCardY = dp(50f);
        boolean shown = strokes > 0 && scoreShown;
        int color = !shown ? FAINT : shownScore >= 80 ? ACCENT : shownScore >= 60 ? WARN : BAD;
        float cx = (l + r) / 2f;
        float f = shown ? scorePop : 0f;
        if (shown) {
            // A steady low halo always, flaring as the score lands.
            Fx.glow(c, cx, dp(46f), dp(62f), (color & 0x00FFFFFF) | ((int) (0x28 + 0x70 * f) << 24));
        }
        float pop = 1f + 0.22f * f * f;
        c.save();
        c.scale(pop, pop, cx, dp(44f));
        bold(c, shown ? shownScoreText : "--", cx, dp(66f), 60f, color, Paint.Align.CENTER);
        c.restore();
        label(c, "STROKE SCORE", cx, dp(88f), 10f, FAINT, Paint.Align.CENTER);
        float target = shown ? clamp01(shownScore / 100f) : 0f;
        scoreBarShown += (target - scoreBarShown) * Math.min(1f, dt * 5f);
        float bx0 = l + dp(12f);
        float bx1 = r - dp(12f);
        track(c, bx0, dp(100f), bx1, dp(110f));
        if (shown) {
            float end = bx0 + (bx1 - bx0) * scoreBarShown;
            gloss(c, bx0, dp(100f), end, dp(110f), color);
            if (f > 0f) {
                Fx.glow(c, end, dp(105f), dp(16f), (color & 0x00FFFFFF) | ((int) (0xA0 * f) << 24));
            }
        }
    }

    /** A badge landing stops the screen for a moment - it is the reward the drills are for. */
    private void drawBadgeBanner(Canvas c, float w, float h, float dt) {
        if (badgeBannerTimer <= 0f || badgeBanner < 0) {
            return;
        }
        badgeBannerTimer -= dt;
        if (badgeBannerTimer <= 0f) {
            badgeBanner = -1;
            return;
        }
        float a = Math.min(1f, badgeBannerTimer / 0.6f);
        float in = 1f - clamp01((badgeBannerTimer - 3.0f) / 0.4f);
        float rise = (1f - smooth(in)) * dp(40f);
        c.save();
        c.translate(w * 0.5f, h * 0.20f + rise);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        // Bloom around the card: two wide faint rims of the accent under the sharp one.
        paint.setColor(ACCENT);
        paint.setAlpha((int) (40 * a));
        paint.setStrokeWidth(dp(14f));
        c.drawRoundRect(-dp(260f), -dp(52f), dp(260f), dp(52f), dp(16f), dp(16f), paint);
        paint.setAlpha((int) (80 * a));
        paint.setStrokeWidth(dp(7f));
        c.drawRoundRect(-dp(260f), -dp(52f), dp(260f), dp(52f), dp(16f), dp(16f), paint);
        paint.setStyle(Paint.Style.FILL);
        fxPaint.setColor(0xFFFFFFFF);
        fxPaint.setShader(gradient(GRAD_THREE, 0, -dp(52f), 0, dp(52f), 0xFF17283A, 0xFF0C1524, 0xFF08101A));
        fxPaint.setAlpha((int) (245 * a));
        c.drawRoundRect(-dp(260f), -dp(52f), dp(260f), dp(52f), dp(16f), dp(16f), fxPaint);
        unshade();
        fxPaint.setAlpha(255);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3f));
        paint.setColor(ACCENT);
        paint.setAlpha((int) (255 * a));
        c.drawRoundRect(-dp(260f), -dp(52f), dp(260f), dp(52f), dp(16f), dp(16f), paint);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0x50FFFFFF);
        paint.setAlpha((int) (0x50 * a));
        c.drawLine(-dp(244f), -dp(49f), dp(244f), -dp(49f), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        float spin = (float) Math.sin(sessionSeconds * 3) * 0.12f;
        c.save();
        c.translate(-dp(200f), 0);
        c.rotate((float) Math.toDegrees(spin));
        drawBadgeMedal(c, 0, 0, dp(28f), ACCENT, 1f);
        c.restore();
        bold(c, "BADGE EARNED", -dp(150f), -dp(14f), 12f, FAINT, Paint.Align.LEFT);
        bold(c, BADGE_NAME[badgeBanner], -dp(150f), dp(16f), 30f, ACCENT, Paint.Align.LEFT);
        c.restore();
    }

    /**
     * A medal: a domed disc lit from the upper left, a bright ring, a tick, and rays that turn with
     * {@code shine}. Drawn at the origin so its gradient is cached by radius - callers that animate
     * a medal's size scale the canvas instead of passing a changing radius.
     */
    private void drawBadgeMedal(Canvas c, float cx, float cy, float rad, int color, float shine) {
        Fx.glow(c, cx, cy, rad * 2f, (color & 0x00FFFFFF) | 0x60000000);
        c.save();
        c.translate(cx, cy);
        c.drawCircle(0, 0, rad, shaded(gradient(GRAD_RADIAL, -rad * 0.35f, -rad * 0.4f, rad * 1.5f, 0,
                mix(color, 0xFF0E1C28, 0.62f), 0xFF070E16, 0)));
        unshade();
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        // Ring with a darker outer lip and a bright inner edge, so it reads as raised metal.
        paint.setStrokeWidth(rad * 0.2f);
        paint.setColor(mix(color, 0xFF000000, 0.35f));
        c.drawCircle(0, 0, rad * 0.86f, paint);
        paint.setStrokeWidth(rad * 0.12f);
        paint.setColor(color);
        c.drawCircle(0, 0, rad * 0.84f, paint);
        paint.setStrokeWidth(Math.max(dp(1f), rad * 0.05f));
        paint.setColor(mix(color, 0xFFFFFFFF, 0.6f));
        arcRect.set(-rad * 0.84f, -rad * 0.84f, rad * 0.84f, rad * 0.84f);
        c.drawArc(arcRect, 190f, 80f, false, paint);
        // Tick, with a soft shadow under it.
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(rad * 0.2f);
        paint.setColor(0x60000000);
        c.drawLine(-rad * 0.36f, rad * 0.06f, -rad * 0.06f, rad * 0.38f, paint);
        c.drawLine(-rad * 0.06f, rad * 0.38f, rad * 0.46f, -rad * 0.32f, paint);
        paint.setStrokeWidth(rad * 0.18f);
        paint.setColor(color);
        c.drawLine(-rad * 0.38f, rad * 0.02f, -rad * 0.08f, rad * 0.34f, paint);
        c.drawLine(-rad * 0.08f, rad * 0.34f, rad * 0.44f, -rad * 0.36f, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        c.restore();
        if (shine > 0f) {
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(rad * 0.1f);
            paint.setColor(color);
            paint.setAlpha((int) (150 * shine));
            for (int i = 0; i < 4; i++) {
                double ang = sessionSeconds * 1.2 + i * Math.PI / 2;
                float x0 = cx + (float) Math.cos(ang) * rad * 1.15f;
                float y0 = cy + (float) Math.sin(ang) * rad * 1.15f;
                float x1 = cx + (float) Math.cos(ang) * rad * 1.45f;
                float y1 = cy + (float) Math.sin(ang) * rad * 1.45f;
                c.drawLine(x0, y0, x1, y1, paint);
            }
            paint.setAlpha(255);
            paint.setStrokeCap(Paint.Cap.BUTT);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /* ---------- the live cue ---------- */

    /**
     * One cue, held until it is fixed. The three pips are the clean strokes it needs; filling them
     * retires the cue with a flash and the next fault takes its place.
     */
    private void drawCue(Canvas c, float l, float t, float r, float b, float dt) {
        cueArrive = Math.max(0f, cueArrive - dt * 2.2f);
        if (cueFixedTimer > 0f) {
            cueFixedTimer = Math.max(0f, cueFixedTimer - dt);
        }
        boolean fixed = cueFixedTimer > 0f && cueFixedIndex >= 0;
        int color = fixed ? ACCENT : cue == CUE_NONE ? ACCENT : WARN;
        float slide = smooth(cueArrive) * dp(26f);
        c.save();
        c.translate(slide, 0);
        glassLive(c, l, t, r, b, dp(14f));
        // The cue's colour washes in from the left edge, stronger once a fault is fixed.
        c.drawRoundRect(l, t, r, b, dp(14f), dp(14f), shaded(gradient(GRAD_TWO, l, 0, l + (r - l) * 0.6f, 0,
                (color & 0x00FFFFFF) | (fixed ? 0x34000000 : 0x1C000000), color & 0x00FFFFFF, 0)));
        unshade();
        // A pulsing edge on the side: the cue is the thing to look at. A wide faint bar under the
        // sharp one gives it a glow without a blur.
        float pulse = 0.55f + 0.45f * (float) Math.sin(sessionSeconds * (fixed ? 8 : 2.4));
        paint.setColor(color);
        paint.setAlpha((int) (30 + 50 * pulse));
        c.drawRoundRect(l + dp(1f), t + dp(4f), l + dp(14f), b - dp(4f), dp(6f), dp(6f), paint);
        paint.setAlpha((int) (90 + 140 * pulse));
        c.drawRoundRect(l + dp(2f), t + dp(8f), l + dp(7f), b - dp(8f), dp(3f), dp(3f), paint);
        paint.setAlpha(255);
        float x = l + dp(20f);
        if (fixed) {
            label(c, "FIXED", x, t + dp(20f), 10f, FAINT, Paint.Align.LEFT);
            bold(c, CUE_DONE[cueFixedIndex], x, t + dp(46f), 24f, ACCENT, Paint.Align.LEFT);
            label(c, "Three clean strokes in a row. Next cue as soon as one shows up.",
                    x, t + dp(68f), 11f, DIM, Paint.Align.LEFT);
            float mx = r - dp(44f);
            float my = (t + b) / 2f;
            float grow = 1f + 0.12f * pulse;
            c.save();
            c.scale(grow, grow, mx, my);
            drawBadgeMedal(c, mx, my, dp(24f), ACCENT, pulse);
            c.restore();
            label(c, cuesFixed + " fixed this session", x, t + dp(88f), 10f, FAINT, Paint.Align.LEFT);
            c.restore();
            return;
        }
        if (cue == CUE_NONE) {
            label(c, strokes == 0 ? "COACH" : "NOTHING TO FIX", x, t + dp(20f), 10f, FAINT, Paint.Align.LEFT);
            bold(c, strokes == 0 ? "ROW A FEW STROKES" : "HOLD THIS STROKE", x, t + dp(48f), 24f, ACCENT, Paint.Align.LEFT);
            label(c, strokes == 0 ? "Each stroke is drawn and scored here as you finish it."
                            : "Your stroke is clean. The next fault will appear here the moment it shows.",
                    x, t + dp(72f), 11f, DIM, Paint.Align.LEFT);
            if (strokes > 0) {
                label(c, cuesFixed + " fixed this session", x, t + dp(92f), 10f, FAINT, Paint.Align.LEFT);
            }
            c.restore();
            return;
        }
        label(c, "WORK ON THIS", x, t + dp(20f), 10f, FAINT, Paint.Align.LEFT);
        bold(c, CUE_TITLE[cue], x, t + dp(48f), 24f, WARN, Paint.Align.LEFT);
        wrap(c, CUE_BODY[cue], x, t + dp(70f), r - x - dp(160f), 11f, DIM);
        // The three clean strokes it takes to retire this cue.
        float px = r - dp(120f);
        float py = t + dp(34f);
        label(c, "CLEAN STROKES", r - dp(16f), t + dp(18f), 9f, FAINT, Paint.Align.RIGHT);
        for (int i = 0; i < CUE_CLEAN_NEEDED; i++) {
            float cx = px + i * dp(32f);
            if (i < cueClean) {
                litDot(c, cx, py, dp(11f), ACCENT);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF070C14);
                c.drawCircle(cx, py, dp(11f), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2f));
                paint.setColor(i == cueClean ? WARN : 0xFF3A475C);
                if (i == cueClean) {
                    paint.setAlpha((int) (140 + 115 * pulse));
                }
                c.drawCircle(cx, py, dp(11f), paint);
                paint.setAlpha(255);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        label(c, cueStrokes == 0 ? "new cue" : cueStrokes + " strokes on this cue",
                r - dp(16f), t + dp(64f), 10f, FAINT, Paint.Align.RIGHT);
        // How bad it is right now: the bar shrinks as the fault comes right.
        float bx0 = r - dp(130f);
        float bx1 = r - dp(16f);
        float by = t + dp(80f);
        track(c, bx0, by, bx1, by + dp(8f));
        gloss(c, bx0, by, bx0 + (bx1 - bx0) * clamp01(cueSeverity / 60f), by + dp(8f),
                clamp01(cueSeverity / 60f) > 0.6f ? BAD : WARN);
        label(c, "HOW FAR OFF", bx1, by + dp(22f), 9f, FAINT, Paint.Align.RIGHT);
        c.restore();
    }

    /**
     * One replay panel: the curve drawn up to a playhead that sweeps at the drive's real speed.
     * Drawn as a training display: a recessed chart well with a faint grid, the ideal-peak band
     * with soft edges, earlier strokes as dim afterglow, and the stroke itself as a glowing line
     * over a gradient fill, brighter than anything else on the chart.
     */
    private void drawReplay(Canvas c, float l, float t, float r, float b, boolean isBest) {
        glass(c, l, t, r, b, dp(14f));
        if (!isBest && latestFlash > 0f) {
            // A new stroke: the panel's rim flares and fades.
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(ACCENT);
            paint.setAlpha((int) (60 * latestFlash));
            paint.setStrokeWidth(dp(9f));
            c.drawRoundRect(l, t, r, b, dp(14f), dp(14f), paint);
            paint.setAlpha((int) (210 * latestFlash));
            paint.setStrokeWidth(dp(2.5f));
            c.drawRoundRect(l, t, r, b, dp(14f), dp(14f), paint);
            paint.setAlpha(255);
            paint.setStyle(Paint.Style.FILL);
        }
        int color = isBest ? BLUE : ACCENT;
        boolean have = isBest ? hasBest : recentCount > 0;
        float[] curve = isBest ? best : recent[0];
        float drive = isBest ? bestDriveSec : lastDriveSec;
        if (have) {
            if (captionsDirty) {
                captionsDirty = false;
                captionBest = String.format(Locale.US, "%d W  ·  %.2f s", Math.round(bestPower), bestDriveSec)
                        + (!Float.isNaN(bestLength) ? "  ·  " + Math.round(bestLength * 100) + " cm" : "");
                captionLatest = (Float.isNaN(lastPower) ? "" : Math.round(lastPower) + " W  ·  ")
                        + String.format(Locale.US, "%.2f s", lastDriveSec)
                        + (!Float.isNaN(lastLength) ? "  ·  " + Math.round(lastLength * 100) + " cm" : "");
            }
        }
        float cl = l + dp(16f);
        float cr = r - dp(16f);
        float ct = t + dp(40f);
        float cb = b - dp(30f);
        // 3.29: everything that only changes when a stroke lands is baked - the chart and its
        // afterglow (chrome), and the whole stroke's fill and glow (reveal), which the playhead
        // uncovers with a clipRect. Only the playhead, its bead and the clock are drawn live.
        Layer chrome = replayChrome[isBest ? 0 : 1];
        Layer reveal = replayReveal[isBest ? 0 : 1];
        String caption = have ? (isBest ? captionBest : captionLatest) : null;
        long key = mixKey(mixKey(mixKey(mixKey(isBest ? 1L : 2L, l), t), r), b);
        key = mixKey(key, have ? 1 : 0);
        long revealKey = key;
        if (have) {
            key = mixCurve(key, curve);
            revealKey = mixCurve(revealKey, curve);
            if (!isBest) {
                int ghosts = Math.min(recentCount, 4);
                key = mixKey(key, ghosts);
                for (int k = 1; k < ghosts; k++) {
                    key = mixCurve(key, recent[k]);
                }
                key = mixKey(key, hasBest ? 1 : 0);
                if (hasBest) {
                    key = mixCurve(key, best);
                }
                key = mixKey(key, hasBestSession ? 1 : 0);
                if (hasBestSession) {
                    key = mixCurve(key, bestSessionShape);
                }
            }
        }
        if (chrome.bmp == null || chrome.key != key || chrome.ref != caption) {
            Canvas bc = chrome.begin(l, t, r, b);
            if (bc != null) {
                replayChrome(bc, l, t, r, b, isBest);
                chrome.end();
                chrome.key = key;
                chrome.ref = caption;
                restorePaint();
            }
        }
        if (chrome.bmp != null) {
            c.drawBitmap(chrome.bmp, chrome.x, chrome.y, null);
        } else {
            replayChrome(c, l, t, r, b, isBest);
        }
        if (!have) {
            return;
        }
        float f = drive > 0 ? clamp01(replayClock / drive) : 1f;
        float px = cl + (cr - cl) * f;
        float py = cb - (cb - ct) * sample(curve, f);
        if (reveal.bmp == null || reveal.key != revealKey) {
            Canvas bc = reveal.begin(l, t, r, b);
            if (bc != null) {
                replayFill(bc, curve, cl, ct, cr, cb, 1f, color);
                reveal.end();
                reveal.key = revealKey;
                restorePaint();
            }
        }
        if (reveal.bmp != null) {
            c.save();
            c.clipRect(l, t, px, b);
            c.drawBitmap(reveal.bmp, reveal.x, reveal.y, null);
            c.restore();
        } else {
            replayFill(c, curve, cl, ct, cr, cb, f, color);
        }
        // Playhead: a column of light that fades out at both ends, and a lit bead on the curve.
        c.drawRect(px - dp(1f), ct, px + dp(1f), cb,
                shaded(gradient(GRAD_THREE, 0, ct, 0, cb, 0x00E6EDF7, 0x80E6EDF7, 0x10E6EDF7)));
        unshade();
        Fx.glow(c, px, py, dp(26f), (color & 0x00FFFFFF) | 0x70000000);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawCircle(px, py, dp(8f), paint);
        paint.setColor(0xFFE6EDF7);
        c.drawCircle(px, py, dp(4f), paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(px - dp(1.2f), py - dp(1.2f), dp(1.6f), paint);
        bold(c, centis(Math.min(replayClock, drive)), cr, ct + dp(20f), 16f,
                f >= 1f ? color : TEXT, Paint.Align.RIGHT);
    }

    private final Layer[] replayChrome = {new Layer(), new Layer()};
    private final Layer[] replayReveal = {new Layer(), new Layer()};

    /** Paint back to the state the live draws expect after a bake. */
    private void restorePaint() {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(255);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.ROUND);
        unshade();
    }

    /** A replay panel's static part: titles, chart well, grid, earlier strokes and outlines. */
    private void replayChrome(Canvas c, float l, float t, float r, float b, boolean isBest) {
        int color = isBest ? BLUE : ACCENT;
        boolean have = isBest ? hasBest : recentCount > 0;
        float[] curve = isBest ? best : recent[0];
        label(c, isBest ? "YOUR BEST STROKE" : "LATEST STROKE", l + dp(14f), t + dp(22f), 11f, color, Paint.Align.LEFT);
        if (have) {
            label(c, isBest ? captionBest : captionLatest, r - dp(14f), t + dp(22f), 10f, DIM, Paint.Align.RIGHT);
        }
        float cl = l + dp(16f);
        float cr = r - dp(16f);
        float ct = t + dp(40f);
        float cb = b - dp(30f);
        // The chart well: darker glass, recessed below the panel.
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        c.drawRoundRect(cl - dp(6f), ct - dp(6f), cr + dp(6f), cb + dp(2f), dp(8f), dp(8f),
                shaded(gradient(GRAD_TWO, 0, ct - dp(6f), 0, cb + dp(2f), 0xFF060B13, 0xFF0A121D, 0)));
        unshade();
        paint.setColor(0x0FFFFFFF);
        for (int i = 1; i < 4; i++) {
            float gy = cb - (cb - ct) * i / 4f;
            c.drawRect(cl, gy, cr, gy + dp(1f), paint);
        }
        for (int i = 1; i < 4; i++) {
            float gx = cl + (cr - cl) * i / 4f;
            c.drawRect(gx, ct, gx + dp(1f), cb, paint);
        }
        // Ideal peak: a soft-edged column of light rather than a hard box.
        float bandL = cl + (cr - cl) * 0.30f;
        float bandR = cl + (cr - cl) * 0.55f;
        float bandPad = (bandR - bandL) * 0.22f;
        c.drawRect(bandL - bandPad, ct, bandR + bandPad, cb,
                shaded(gradient(GRAD_BAND, bandL - bandPad, 0, bandR + bandPad, 0, 0x0035D0BA, 0x2E35D0BA, 0)));
        unshade();
        // Baseline.
        paint.setColor(0x38FFFFFF);
        c.drawRect(cl, cb - dp(1f), cr, cb, paint);
        label(c, "CATCH", cl, cb + dp(18f), 9f, FAINT, Paint.Align.LEFT);
        label(c, "IDEAL PEAK", cl + (cr - cl) * 0.425f, cb + dp(18f), 9f, ACCENT, Paint.Align.CENTER);
        label(c, "FINISH", cr, cb + dp(18f), 9f, FAINT, Paint.Align.RIGHT);
        if (!have) {
            label(c, isBest ? "Your most powerful well-timed stroke lands here." : "Row a stroke - it replays here.",
                    (cl + cr) / 2f, (ct + cb) / 2f, 12f, FAINT, Paint.Align.CENTER);
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (!isBest) {
            // The strokes before this one as fading afterglow, so the latest reads against its
            // own recent history.
            int ghosts = Math.min(recentCount, 4);
            for (int k = ghosts - 1; k >= 1; k--) {
                curvePath(recent[k], cl, ct, cr, cb, 1f);
                paint.setStrokeWidth(dp(1.5f));
                paint.setColor(ACCENT);
                paint.setAlpha(46 - k * 10);
                c.drawPath(path, paint);
            }
            paint.setAlpha(255);
        }
        // On the latest panel, the best stroke and the best session's average shape as outlines:
        // one lucky stroke and the shape you actually held for a whole piece.
        float legendY = ct + dp(14f);
        if (!isBest && hasBest) {
            curvePath(best, cl, ct, cr, cb, 1f);
            paint.setStrokeWidth(dp(4f));
            paint.setColor(0x1A6F8CFF);
            c.drawPath(path, paint);
            paint.setStrokeWidth(dp(1.75f));
            paint.setColor(0x996F8CFF);
            c.drawPath(path, paint);
        }
        if (!isBest && hasBestSession) {
            curvePath(bestSessionShape, cl, ct, cr, cb, 1f);
            paint.setStrokeWidth(dp(4f));
            paint.setColor(0x1AF0B132);
            c.drawPath(path, paint);
            paint.setStrokeWidth(dp(1.75f));
            paint.setColor(0xA6F0B132);
            c.drawPath(path, paint);
        }
        // Legend in the empty top-left of the chart, each with a swatch of its line.
        if (!isBest && hasBest) {
            paint.setStrokeWidth(dp(2.5f));
            paint.setColor(BLUE);
            c.drawLine(cl + dp(2f), legendY - dp(4f), cl + dp(16f), legendY - dp(4f), paint);
            label(c, "best stroke", cl + dp(22f), legendY, 8f, BLUE, Paint.Align.LEFT);
            legendY += dp(15f);
        }
        if (!isBest && hasBestSession) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2.5f));
            paint.setColor(WARN);
            c.drawLine(cl + dp(2f), legendY - dp(4f), cl + dp(16f), legendY - dp(4f), paint);
            label(c, "best session", cl + dp(22f), legendY, 8f, WARN, Paint.Align.LEFT);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        // Whole curve faint, then the replayed part glowing.
        curvePath(curve, cl, ct, cr, cb, 1f);
        paint.setStrokeWidth(dp(2f));
        paint.setColor(color);
        paint.setAlpha(64);
        c.drawPath(path, paint);
        paint.setAlpha(255);
    }

    /** The stroke up to fraction {@code f}: colour pooled under the line, then the glowing line. */
    private void replayFill(Canvas c, float[] curve, float cl, float ct, float cr, float cb, float f, int color) {
        curvePath(curve, cl, ct, cr, cb, f);
        float px = cl + (cr - cl) * f;
        path.lineTo(px, cb);
        path.lineTo(cl, cb);
        path.close();
        // Fill: the stroke's colour pooling under the line and fading toward the baseline.
        c.drawPath(path, shaded(gradient(GRAD_TWO, 0, ct, 0, cb,
                (color & 0x00FFFFFF) | 0x70000000, (color & 0x00FFFFFF) | 0x08000000, 0)));
        unshade();
        curvePath(curve, cl, ct, cr, cb, f);
        glowStroke(c, path, color, dp(3.5f));
    }

    private boolean captionsDirty = true;
    private String captionBest = "";
    private String captionLatest = "";
    /** "0.00 s" to "4.00 s", built once each as the playhead first reaches them. */
    private final String[] centiText = new String[401];

    private String centis(float seconds) {
        int i = Math.max(0, Math.min(400, Math.round(seconds * 100f)));
        if (centiText[i] == null) {
            centiText[i] = String.format(Locale.US, "%.2f s", i / 100f);
        }
        return centiText[i];
    }

    /** Builds {@link #path} along a curve from the catch to fraction {@code upTo} of the drive. */
    private void curvePath(float[] curve, float cl, float ct, float cr, float cb, float upTo) {
        path.rewind();
        int last = (int) Math.floor(upTo * (SHAPE - 1));
        for (int i = 0; i <= last && i < SHAPE; i++) {
            float x = cl + (cr - cl) * i / (SHAPE - 1f);
            float y = cb - (cb - ct) * curve[i];
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        if (upTo < 1f) {
            path.lineTo(cl + (cr - cl) * upTo, cb - (cb - ct) * sample(curve, upTo));
        }
    }

    /**
     * TODAY vs BEST SESSION: the one comparison the coach was missing. A single best stroke is a
     * lucky stroke; the best session is the shape you held for a whole piece.
     */
    private void drawCompare(Canvas c, float l, float t, float r, float b, float dt) {
        glass(c, l, t, r, b, dp(14f));
        float x = l + dp(14f);
        if (!hasBestSession) {
            label(c, "TODAY vs BEST SESSION", x, t + dp(18f), 10f, FAINT, Paint.Align.LEFT);
            label(c, strokes >= 20
                            ? "No benchmark yet - this session becomes it when you leave."
                            : "Row 20 strokes and this session becomes the one to beat.",
                    x, t + dp(38f), 12f, DIM, Paint.Align.LEFT);
            label(c, strokes + " strokes", r - dp(14f), t + dp(38f), 12f, FAINT, Paint.Align.RIGHT);
            return;
        }
        long ago = todayLocal() - bsDay;
        label(c, "TODAY vs BEST SESSION  ·  " + bsStrokes + " strokes, "
                        + (ago <= 0 ? "today" : ago == 1 ? "yesterday" : ago + " days ago"),
                x, t + dp(15f), 10f, FAINT, Paint.Align.LEFT);
        float todayScore = strokes > 0 ? scoreSum / strokes : 0f;
        float todayPower = sessionAvgPower();
        float todayCons = Float.isNaN(sessionConsistency) ? 0f : sessionConsistency;
        float shapeVs = Float.isNaN(sessionMatch) ? 0f : sessionMatch;
        float[] now = compareShown;
        float ease = Math.min(1f, dt * 4f);
        now[0] += (todayScore - now[0]) * ease;
        now[1] += (shapeVs - now[1]) * ease;
        now[2] += (todayPower - now[2]) * ease;
        now[3] += (todayCons - now[3]) * ease;
        float col = (r - l - dp(28f)) / 4f;
        // A figure that does not exist yet reads as "--", never as a red zero: for the first
        // couple of strokes the session mean and the shape match are simply not computed.
        compareCell(c, x, t, col, "SCORE", now[0], bsScore, 100f, false, strokes > 0);
        compareCell(c, x + col, t, col, "SHAPE vs BEST", now[1], 100f, 100f, true,
                !Float.isNaN(sessionMatch));
        compareCell(c, x + 2 * col, t, col, "POWER", now[2], bsPower, Math.max(1f, bsPower * 1.4f),
                false, sessionPowerCount > 0);
        compareCell(c, x + 3 * col, t, col, "CONSISTENCY", now[3], bsConsistency, 100f, false,
                !Float.isNaN(sessionConsistency));
    }

    /** One comparison: today's figure, a bar, and the best session marked on it. */
    private void compareCell(Canvas c, float x, float t, float w, String name, float now, float best,
                             float scale, boolean target, boolean known) {
        boolean up = now >= best - 0.5f;
        int color = !known ? FAINT : target ? (now >= 90 ? ACCENT : now >= 75 ? WARN : BAD)
                : up ? ACCENT : WARN;
        float bx0 = x;
        float bx1 = x + w - dp(16f);
        // Name and figure share a baseline clear of the strip's header line above them.
        label(c, name, x, t + dp(34f), 9f, FAINT, Paint.Align.LEFT);
        bold(c, known ? Math.round(now) + (target ? "%" : "") : "--", bx1, t + dp(35f), 17f, color,
                Paint.Align.RIGHT);
        float by = t + dp(40f);
        track(c, bx0, by, bx1, by + dp(7f));
        if (known) {
            float end = bx0 + (bx1 - bx0) * clamp01(now / scale);
            gloss(c, bx0, by, end, by + dp(7f), color);
            if (end - bx0 > dp(6f)) {
                Fx.glow(c, end - dp(2f), by + dp(3.5f), dp(12f), (color & 0x00FFFFFF) | 0x50000000);
            }
        }
        if (!known) {
            // The benchmark is still drawn, so the rower can see what they are chasing.
            if (!target && best > 0) {
                bestMark(c, bx0 + (bx1 - bx0) * clamp01(best / scale), by - dp(3f), by + dp(10f));
                label(c, "best " + Math.round(best), bx1, by + dp(18f), 9f, FAINT, Paint.Align.RIGHT);
            }
            label(c, "a few more strokes", bx0, by + dp(18f), 9f, FAINT, Paint.Align.LEFT);
        } else if (!target && best > 0) {
            // The best session marked on the bar: today either clears it or does not.
            bestMark(c, bx0 + (bx1 - bx0) * clamp01(best / scale), by - dp(3f), by + dp(10f));
            label(c, (up ? "+" : "") + Math.round(now - best) + " on your best",
                    bx0, by + dp(18f), 9f, up ? ACCENT : DIM, Paint.Align.LEFT);
            label(c, "best " + Math.round(best), bx1, by + dp(18f), 9f, FAINT, Paint.Align.RIGHT);
        } else {
            // Shortened from "average shape against your best session", which ran into the next cell.
            label(c, "avg shape vs best session", bx0, by + dp(18f), 9f, DIM, Paint.Align.LEFT);
        }
    }

    /** A benchmark tick on a bar: a bright needle with a dark outline so it reads over any fill. */
    private void bestMark(Canvas c, float mx, float top, float bottom) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xC0000000);
        c.drawRoundRect(mx - dp(2.5f), top - dp(1f), mx + dp(2.5f), bottom + dp(1f), dp(2f), dp(2f), paint);
        paint.setColor(0xFFE6EDF7);
        c.drawRoundRect(mx - dp(1.2f), top, mx + dp(1.2f), bottom, dp(1f), dp(1f), paint);
    }

    private void drawTraining(Canvas c, float l, float t, float r, float b, float dt) {
        glass(c, l, t, r, b, dp(14f));
        float x = l + dp(14f);
        if (b - t < dp(48f)) {
            // Nothing is drawn, so nothing may be tapped: clear the hit rects rather than leave
            // last frame's, which would start a drill from a chip that is not on screen.
            Arrays.fill(chipR, 0f);
            Arrays.fill(chipL, 0f);
            return;
        }
        if (challengeOn) {
            drawChallenge(c, l, t, r, b, dt);
            return;
        }
        if (drill < 0) {
            label(c, "DRILLS  ·  tap one: 10 strokes, pass 8        CHALLENGE  ·  hold 90% shape for 20 strokes",
                    x, t + dp(20f), 10f, FAINT, Paint.Align.LEFT);
            float cw = (r - l - dp(28f) - dp(8f) * (CHIPS - 1)) / CHIPS;
            float ct = t + dp(30f);
            float cb = Math.min(b - dp(12f), ct + dp(64f));
            for (int i = 0; i < CHIPS; i++) {
                float cl = x + i * (cw + dp(8f));
                chipL[i] = cl;
                chipT[i] = ct;
                chipR[i] = cl + cw;
                chipB[i] = cb;
                boolean ok = drillAvailable(i);
                boolean isChallenge = i == CHALLENGE;
                if (isChallenge && ok) {
                    // The challenge chip breathes, so it reads as the thing to go for.
                    float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 2.2);
                    chip(c, cl, ct, cl + cw, cb, dp(10f), 0xFF2E2642);
                    paint.setStyle(Paint.Style.STROKE);
                    // A breathing gold rim with a soft bloom under it.
                    paint.setColor(WARN);
                    paint.setAlpha((int) (20 + 40 * pulse));
                    paint.setStrokeWidth(dp(7f));
                    c.drawRoundRect(cl, ct, cl + cw, cb, dp(10f), dp(10f), paint);
                    paint.setStrokeWidth(dp(2f));
                    paint.setAlpha((int) (110 + 130 * pulse));
                    c.drawRoundRect(cl, ct, cl + cw, cb, dp(10f), dp(10f), paint);
                    paint.setAlpha(255);
                    paint.setStyle(Paint.Style.FILL);
                } else {
                    chip(c, cl, ct, cl + cw, cb, dp(10f), ok ? 0xFF183A56 : 0xFF121A26);
                }
                bold(c, chipName(i), cl + cw / 2f, ct + dp(26f), 13f,
                        ok ? (isChallenge ? WARN : TEXT) : FAINT, Paint.Align.CENTER);
                String sub;
                if (!ok) {
                    sub = isChallenge ? "row a best stroke" : calibrated() ? "row 5 strokes first" : "calibrate handle";
                } else if (isChallenge) {
                    sub = challengeRecord >= 0 ? "best " + Math.round(challengeRecord) + "/" + CHALLENGE_TARGET
                            : "20 in a row";
                } else {
                    sub = drillBest[i] >= 0 ? "best " + Math.round(drillBest[i]) + "/10" : "not tried";
                }
                label(c, sub, cl + cw / 2f, ct + dp(46f), 9f, ok ? DIM : FAINT, Paint.Align.CENTER);
            }
            return;
        }
        // Active drill: the rule, ten pips, and what is at stake on the next stroke.
        bold(c, DRILL_NAME[drill], x, t + dp(26f), 18f, WARN, Paint.Align.LEFT);
        wrap(c, drillRule(drill), x + dp(170f), t + dp(22f), r - x - dp(290f), 11f, DIM);
        stopHit[0] = r - dp(96f);
        stopHit[1] = t + dp(8f);
        stopHit[2] = r - dp(12f);
        stopHit[3] = t + dp(40f);
        chip(c, stopHit[0], stopHit[1], stopHit[2], stopHit[3], dp(8f), 0xFF44242F);
        bold(c, "STOP", (stopHit[0] + stopHit[2]) / 2f, stopHit[3] - dp(10f), 12f, BAD, Paint.Align.CENTER);
        float pipY = t + dp(62f);
        float pipR = dp(11f);
        float step = dp(30f);
        lastJudgeTimer = Math.max(0f, lastJudgeTimer - dt);
        for (int i = 0; i < DRILL_STROKES; i++) {
            float px = x + pipR + i * step;
            if (i < drillDone) {
                float grow = i == drillDone - 1 ? 1f + lastJudgeTimer * 0.4f : 1f;
                c.save();
                c.scale(grow, grow, px, pipY);
                litDot(c, px, pipY, pipR, drillResults[i] ? ACCENT : BAD);
                c.restore();
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF070C14);
                c.drawCircle(px, pipY, pipR, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2f));
                // The next stroke pulses: it is the one that counts now.
                float pulse = i == drillDone ? 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6) : 0f;
                paint.setColor(i == drillDone ? WARN : 0xFF3A475C);
                if (i == drillDone) {
                    paint.setAlpha((int) (140 + 115 * pulse));
                }
                c.drawCircle(px, pipY, pipR, paint);
                paint.setAlpha(255);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        float tx = x + DRILL_STROKES * step + dp(10f);
        int failsLeft = DRILL_STROKES - DRILL_PASS - (drillDone - drillPassed);
        bold(c, drillPassed + " passed", tx, pipY - dp(2f), 14f, ACCENT, Paint.Align.LEFT);
        label(c, failsLeft == 0 ? "no misses left - this one must pass" : failsLeft + " misses left",
                tx, pipY + dp(14f), 10f, failsLeft == 0 ? BAD : DIM, Paint.Align.LEFT);
        if (drillDone > 0) {
            label(c, "last: " + drillVerdict + (lastJudgePass ? "  - PASS" : "  - MISS"), x, pipY + dp(32f), 11f,
                    lastJudgePass ? ACCENT : BAD, Paint.Align.LEFT);
        }
    }

    /**
     * THE CHALLENGE: twenty strokes in a row at a 90% shape match. The chain of twenty is drawn
     * link by link and a single miss breaks it back to zero, so every stroke is the one that counts.
     */
    private void drawChallenge(Canvas c, float l, float t, float r, float b, float dt) {
        challengeFlash = Math.max(0f, challengeFlash - dt * 1.6f);
        challengeBreak = Math.max(0f, challengeBreak - dt * 1.2f);
        float live = hasBest && strokes > 0 ? similarity : 0f;
        challengeMatchShown += (live - challengeMatchShown) * Math.min(1f, dt * 5f);
        float x = l + dp(14f);
        // The panel flashes red on a break and teal as the chain grows.
        if (challengeBreak > 0f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(BAD);
            paint.setAlpha((int) (70 * challengeBreak));
            c.drawRoundRect(l, t, r, b, dp(14f), dp(14f), paint);
            paint.setAlpha(255);
        }
        bold(c, "CHALLENGE", x, t + dp(26f), 18f, WARN, Paint.Align.LEFT);
        label(c, "hold a " + Math.round(CHALLENGE_MATCH) + "% shape match for " + CHALLENGE_TARGET
                        + " strokes - one miss and the chain breaks",
                x + dp(120f), t + dp(24f), 11f, DIM, Paint.Align.LEFT);
        stopHit[0] = r - dp(96f);
        stopHit[1] = t + dp(8f);
        stopHit[2] = r - dp(12f);
        stopHit[3] = t + dp(40f);
        paint.setStyle(Paint.Style.FILL);
        chip(c, stopHit[0], stopHit[1], stopHit[2], stopHit[3], dp(8f), 0xFF44242F);
        bold(c, "STOP", (stopHit[0] + stopHit[2]) / 2f, stopHit[3] - dp(10f), 12f, BAD, Paint.Align.CENTER);

        // The chain: twenty links, the next one pulsing.
        float linkY = t + dp(58f);
        float step = (r - x - dp(150f)) / CHALLENGE_TARGET;
        float rad = Math.min(dp(10f), step * 0.42f);
        for (int i = 0; i < CHALLENGE_TARGET; i++) {
            float cx = x + rad + i * step;
            if (i < challengeRun) {
                if (i > 0) {
                    // The link to the previous one: a lit bar with a bright core.
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setColor(ACCENT);
                    paint.setAlpha(70);
                    paint.setStrokeWidth(dp(7f));
                    c.drawLine(cx - step + rad, linkY, cx - rad, linkY, paint);
                    paint.setAlpha(255);
                    paint.setStrokeWidth(dp(3f));
                    c.drawLine(cx - step + rad, linkY, cx - rad, linkY, paint);
                }
                float grow = i == challengeRun - 1 ? 1f + challengeFlash * 0.5f : 1f;
                c.save();
                c.scale(grow, grow, cx, linkY);
                litDot(c, cx, linkY, rad, ACCENT);
                c.restore();
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2f));
                float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 6);
                paint.setColor(i == challengeRun ? WARN : 0xFF3A475C);
                if (i == challengeRun) {
                    paint.setAlpha((int) (140 + 115 * pulse));
                }
                c.drawCircle(cx, linkY, rad, paint);
                paint.setAlpha(255);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        float tx = r - dp(130f);
        bold(c, challengeRun + "/" + CHALLENGE_TARGET, tx, linkY + dp(2f), 22f,
                challengeRun >= CHALLENGE_TARGET - 5 ? ACCENT : TEXT, Paint.Align.LEFT);
        label(c, challengeRun == 0 ? "start the chain"
                        : (CHALLENGE_TARGET - challengeRun) + " to go", tx, linkY + dp(18f), 10f,
                challengeRun == 0 ? DIM : ACCENT, Paint.Align.LEFT);

        // Live shape match against the 90% line: you can see the next stroke coming.
        float bx0 = x;
        float bx1 = r - dp(150f);
        float by = t + dp(84f);
        track(c, bx0, by, bx1, by + dp(12f));
        int mc = challengeMatchShown >= CHALLENGE_MATCH ? ACCENT : challengeMatchShown >= 80 ? WARN : BAD;
        gloss(c, bx0, by, bx0 + (bx1 - bx0) * clamp01(challengeMatchShown / 100f), by + dp(12f), mc);
        float gate = bx0 + (bx1 - bx0) * (CHALLENGE_MATCH / 100f);
        bestMark(c, gate, by - dp(5f), by + dp(17f));
        label(c, "LAST STROKE'S SHAPE MATCH  " + Math.round(challengeMatchShown) + "%",
                bx0, by + dp(28f), 10f, mc, Paint.Align.LEFT);
        label(c, Math.round(CHALLENGE_MATCH) + "%", gate, by + dp(28f), 9f, FAINT, Paint.Align.CENTER);
        String best = challengeBestRun > 0 ? "session best " + challengeBestRun
                : challengeRecord >= 0 ? "record " + Math.round(challengeRecord) + "/" + CHALLENGE_TARGET
                : "no record yet";
        label(c, best, bx1, by + dp(28f), 10f, FAINT, Paint.Align.RIGHT);
        if (!challengeLastPass && challengeBreak > 0f) {
            bold(c, "CHAIN BROKE", tx, by + dp(12f), 14f, BAD, Paint.Align.LEFT);
        }
    }

    /* ---------- the bottom band: map, skill tree, report card ---------- */

    private void drawBottom(Canvas c, float l, float t, float r, float b, float dt) {
        pageAnim = Math.min(1f, pageAnim + dt * 2f);
        glass(c, l, t, r, b, dp(14f));
        // The page first, then the tabs over it: the map's well now runs the full width and its
        // top edge passes under the tabs.
        float ct = t + dp(26f);
        if (page == PAGE_SKILLS) {
            badgeUnseen = false;
            drawSkills(c, l, t, r, b, ct, dt);
        } else if (page == PAGE_REPORT) {
            drawReport(c, l, t, r, b, ct, dt);
        } else {
            drawMap(c, l, t, r, b, ct);
        }
        // Tabs, top right.
        float tw = dp(92f);
        float th = dp(24f);
        float tabTop = t + dp(4f);
        for (int i = 0; i < PAGE_NAME.length; i++) {
            float tl = r - dp(10f) - (PAGE_NAME.length - i) * (tw + dp(6f)) + dp(6f);
            tabL[i] = tl;
            tabT[i] = tabTop;
            tabR[i] = tl + tw;
            tabB[i] = tabTop + th;
            boolean on = page == i;
            chip(c, tl, tabTop, tl + tw, tabTop + th, dp(8f), on ? 0xFF183A56 : 0xFF121A26);
            if (on) {
                paint.setColor(0x4035D0BA);
                c.drawRoundRect(tl + dp(6f), tabTop + th - dp(6f), tl + tw - dp(6f), tabTop + th,
                        dp(3f), dp(3f), paint);
                paint.setColor(ACCENT);
                c.drawRoundRect(tl + dp(10f), tabTop + th - dp(4f), tl + tw - dp(10f), tabTop + th - dp(2f),
                        dp(1f), dp(1f), paint);
            }
            String name = PAGE_NAME[i];
            // A dot on SKILLS while a badge is newly earned, so the tab asks to be opened.
            bold(c, name, tl + tw / 2f, tabTop + dp(16f), 11f, on ? TEXT : DIM, Paint.Align.CENTER);
            if (i == PAGE_SKILLS && badgeUnseen) {
                litDot(c, tl + tw - dp(10f), tabTop + dp(8f), dp(3.5f), ACCENT);
            }
        }
    }

    /**
     * The skill tree: nine badges over five tiers, the connectors lit once a tier is earned.
     * A locked badge shows what it needs and how far along the rower is, so nothing is a mystery.
     */
    private void drawSkills(Canvas c, float l, float t, float r, float b, float ct, float dt) {
        int have = 0;
        for (int i = 0; i < BADGES; i++) {
            if (hasBadge(i)) {
                have++;
            }
            badgeFlash[i] = Math.max(0f, badgeFlash[i] - dt);
        }
        label(c, "SKILL TREE  ·  " + have + " of " + BADGES + " earned", l + dp(14f), t + dp(18f), 9f,
                FAINT, Paint.Align.LEFT);

        float colW = (r - l - dp(28f)) / BADGE_TIERS;
        float bandTop = ct + dp(6f);
        float bandH = b - dp(8f) - bandTop;
        if (bandH < dp(40f)) {
            return;
        }
        float rowH = bandH / 3f;
        float rad = Math.min(dp(18f), rowH * 0.26f);
        // The name and requirement sit under each node, so the nodes themselves use a shorter band.
        float usable = Math.max(dp(30f), bandH - dp(28f));
        // Positions first: the connectors are drawn underneath everything.
        for (int tier = 0; tier < BADGE_TIERS; tier++) {
            int n = 0;
            for (int i = 0; i < BADGES; i++) {
                if (BADGE_TIER[i] == tier) {
                    n++;
                }
            }
            int k = 0;
            for (int i = 0; i < BADGES; i++) {
                if (BADGE_TIER[i] != tier) {
                    continue;
                }
                badgeX[i] = l + dp(14f) + tier * colW + colW / 2f;
                badgeY[i] = bandTop + usable * (k + 0.5f) / n;
                k++;
            }
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2f));
        for (int i = 0; i < BADGES; i++) {
            for (int p = 0; p < BADGES; p++) {
                if ((BADGE_PREREQ[i] & (1 << p)) == 0) {
                    continue;
                }
                boolean lit = hasBadge(p);
                if (lit) {
                    // A lit connector glows: a wide faint pass under the line.
                    paint.setColor(ACCENT);
                    paint.setAlpha(40);
                    paint.setStrokeWidth(dp(7f));
                    c.drawLine(badgeX[p] + rad, badgeY[p], badgeX[i] - rad, badgeY[i], paint);
                    paint.setStrokeWidth(dp(2f));
                }
                paint.setColor(lit ? ACCENT : 0xFF27324A);
                paint.setAlpha(lit ? 150 : 90);
                c.drawLine(badgeX[p] + rad, badgeY[p], badgeX[i] - rad, badgeY[i], paint);
                paint.setAlpha(255);
                if (lit && !hasBadge(i)) {
                    // A spark runs the connector into the badge that is now available.
                    float f = (float) ((sessionSeconds * 0.55 + i * 0.13 + p * 0.07) % 1.0);
                    float sx = badgeX[p] + rad + (badgeX[i] - rad - badgeX[p] - rad) * f;
                    float sy = badgeY[p] + (badgeY[i] - badgeY[p]) * f;
                    litDot(c, sx, sy, dp(3f), WARN);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(dp(2f));
                }
            }
        }
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < BADGES; i++) {
            boolean earned = hasBadge(i);
            boolean open = (badges & BADGE_PREREQ[i]) == BADGE_PREREQ[i];
            float cx = badgeX[i];
            float cy = badgeY[i];
            float pop = 1f + badgeFlash[i] * 0.25f;
            if (earned) {
                c.save();
                c.scale(pop, pop, cx, cy);
                drawBadgeMedal(c, cx, cy, rad, ACCENT, badgeFlash[i] > 0f ? 1f : 0f);
                c.restore();
            } else {
                if (open) {
                    Fx.glow(c, cx, cy, rad * 1.8f, 0x30F0B132);
                }
                c.drawCircle(cx, cy, rad, shaded(gradient(GRAD_TWO, 0, cy - rad, 0, cy + rad,
                        0xFF1A2536, 0xFF0A1019, 0)));
                unshade();
                paint.setStyle(Paint.Style.FILL);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2f));
                paint.setColor(open ? WARN : 0xFF33405A);
                c.drawCircle(cx, cy, rad, paint);
                // Progress arc around the rim.
                float prog = badgeProgress(i);
                if (open && prog > 0.01f) {
                    arcRect.set(cx - rad, cy - rad, cx + rad, cy + rad);
                    paint.setStrokeWidth(dp(3.5f));
                    paint.setColor(WARN);
                    c.drawArc(arcRect, -90f, 360f * clamp01(prog), false, paint);
                }
                paint.setStyle(Paint.Style.FILL);
                if (!open) {
                    // A little padlock for a badge whose prerequisites are not in yet.
                    paint.setColor(0xFF4A5670);
                    c.drawRoundRect(cx - rad * 0.32f, cy - rad * 0.05f, cx + rad * 0.32f, cy + rad * 0.42f,
                            rad * 0.1f, rad * 0.1f, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(rad * 0.14f);
                    arcRect.set(cx - rad * 0.2f, cy - rad * 0.42f, cx + rad * 0.2f, cy + rad * 0.1f);
                    c.drawArc(arcRect, 180f, 180f, false, paint);
                    paint.setStyle(Paint.Style.FILL);
                } else {
                    bold(c, Math.round(badgeProgress(i) * 100) + "%", cx, cy + dp(5f), 11f, WARN, Paint.Align.CENTER);
                }
            }
            bold(c, BADGE_NAME[i], cx, cy + rad + dp(12f), 10f, earned ? ACCENT : open ? TEXT : FAINT,
                    Paint.Align.CENTER);
            if (!earned) {
                needLines(i, colW - dp(10f));
                int nc = open ? DIM : FAINT;
                label(c, needA[i], cx, cy + rad + dp(23f), 8f, nc, Paint.Align.CENTER);
                if (needB[i] != null) {
                    label(c, needB[i], cx, cy + rad + dp(34f), 8f, nc, Paint.Align.CENTER);
                }
            }
        }
    }

    // A badge's requirement, split onto two lines when it is wider than its column.
    private final String[] needA = new String[BADGES];
    private final String[] needB = new String[BADGES];
    private final int[] needW = new int[BADGES];

    private void needLines(int i, float maxW) {
        int w = Math.round(maxW);
        if (needA[i] != null && needW[i] == w) {
            return;
        }
        needW[i] = w;
        String s = BADGE_NEED[i];
        needA[i] = s;
        needB[i] = null;
        if (labelWidth(s, 8f) <= maxW) {
            return;
        }
        // Break at the space nearest the middle.
        int best = -1;
        for (int k = 0; k < s.length(); k++) {
            if (s.charAt(k) == ' ' && (best < 0 || Math.abs(k - s.length() / 2) < Math.abs(best - s.length() / 2))) {
                best = k;
            }
        }
        if (best > 0) {
            needA[i] = s.substring(0, best);
            needB[i] = s.substring(best + 1);
        }
    }

    /**
     * The weekly report card: this week graded against last week, category by category. The bars
     * grow into place when the page opens so the week reads as a result rather than a table.
     */
    private void drawReport(Canvas c, float l, float t, float r, float b, float ct, float dt) {
        boolean haveLast = prevWeekIndex != Long.MIN_VALUE && prevWeek[0] > 0f;
        long back = haveLast ? weekIndex - prevWeekIndex : 0;
        label(c, "WEEKLY REPORT CARD  ·  " + Math.round(week[0]) + " strokes this week"
                        + (haveLast ? "   vs " + Math.round(prevWeek[0]) + " "
                        + (back == 1 ? "last week" : back + " weeks ago") : "   (no earlier week yet)"),
                l + dp(14f), t + dp(18f), 9f, FAINT, Paint.Align.LEFT);
        float bandTop = ct + dp(4f);
        float bandH = b - dp(10f) - bandTop;
        if (bandH < dp(40f)) {
            return;
        }
        if (week[0] <= 0f) {
            label(c, "Row this week and it is graded here against last week.", (l + r) / 2f,
                    bandTop + bandH / 2f, 12f, FAINT, Paint.Align.CENTER);
            return;
        }
        // Overall grade, left.
        float gradeW = dp(190f);
        float overall = weekAvg(week, 1);
        float overallLast = haveLast ? weekAvg(prevWeek, 1) : Float.NaN;
        chip(c, l + dp(14f), bandTop, l + dp(14f) + gradeW, b - dp(10f), dp(12f), 0xFF141E2E);
        float pop = 1f + (1f - smooth(pageAnim)) * 0.5f;
        if (overall > 0f) {
            // The grade sits in a pool of its own colour.
            Fx.glow(c, l + dp(14f) + gradeW * 0.32f, bandTop + bandH * 0.56f, dp(56f),
                    (gradeColor(overall) & 0x00FFFFFF) | 0x40000000);
        }
        c.save();
        c.translate(l + dp(14f) + gradeW * 0.32f, bandTop + bandH * 0.56f);
        c.scale(pop, pop);
        bold(c, grade(overall), 0, dp(20f), 58f, gradeColor(overall), Paint.Align.CENTER);
        c.restore();
        label(c, "THIS WEEK", l + dp(14f) + gradeW * 0.32f, bandTop + dp(16f), 9f, FAINT, Paint.Align.CENTER);
        bold(c, String.valueOf(Math.round(overall)), l + dp(14f) + gradeW * 0.72f, bandTop + bandH * 0.45f,
                20f, TEXT, Paint.Align.CENTER);
        label(c, "AVG SCORE", l + dp(14f) + gradeW * 0.72f, bandTop + bandH * 0.45f + dp(14f), 8f, FAINT,
                Paint.Align.CENTER);
        if (haveLast) {
            float d = overall - overallLast;
            label(c, (d >= 0 ? "+" : "") + String.format(Locale.US, "%.1f", d) + " on last week",
                    l + dp(14f) + gradeW * 0.72f, bandTop + bandH * 0.75f, 9f, d >= 0 ? ACCENT : BAD,
                    Paint.Align.CENTER);
        }
        label(c, Math.round(week[5]) + " drills passed  ·  "
                        + Math.round(week[6] + activeSeconds / 60.0) + " min",
                l + dp(14f) + gradeW / 2f, b - dp(18f), 9f, DIM, Paint.Align.CENTER);

        // Four graded rows.
        float rl = l + dp(24f) + gradeW;
        float rr = r - dp(16f);
        float rowH = bandH / REPORT_ROW.length;
        for (int i = 0; i < REPORT_ROW.length; i++) {
            // shape, consistency, ratio, score -> week fields 2, 3, 4, 1.
            int field = i == 0 ? 2 : i == 1 ? 3 : i == 2 ? 4 : 1;
            float now = weekAvg(week, field);
            float was = haveLast ? weekAvg(prevWeek, field) : Float.NaN;
            reportShown[i] += (now * smooth(pageAnim) - reportShown[i]) * Math.min(1f, dt * 6f);
            float y = bandTop + rowH * i + rowH * 0.5f;
            label(c, REPORT_ROW[i], rl, y - dp(6f), 10f, DIM, Paint.Align.LEFT);
            bold(c, grade(now), rl + dp(120f), y + dp(2f), 16f, gradeColor(now), Paint.Align.CENTER);
            float bx0 = rl + dp(140f);
            float bx1 = rr - dp(150f);
            float by = y - dp(6f);
            track(c, bx0, by, bx1, by + dp(12f));
            gloss(c, bx0, by, bx0 + (bx1 - bx0) * clamp01(reportShown[i] / 100f), by + dp(12f),
                    gradeColor(now));
            if (!Float.isNaN(was) && was > 0) {
                bestMark(c, bx0 + (bx1 - bx0) * clamp01(was / 100f), by - dp(4f), by + dp(16f));
            }
            bold(c, String.valueOf(Math.round(now)), bx1 + dp(34f), y + dp(2f), 15f, TEXT, Paint.Align.RIGHT);
            if (!Float.isNaN(was) && was > 0) {
                float d = now - was;
                label(c, (d >= 0 ? "UP  +" : "DOWN  ") + String.format(Locale.US, "%.1f", d) + " vs last week",
                        bx1 + dp(44f), y + dp(2f), 9f, d >= 0 ? ACCENT : BAD, Paint.Align.LEFT);
            } else {
                label(c, "no earlier week", bx1 + dp(44f), y + dp(2f), 9f, FAINT, Paint.Align.LEFT);
            }
        }
    }

    private static String grade(float v) {
        return v >= 90 ? "A" : v >= 80 ? "B" : v >= 70 ? "C" : v >= 60 ? "D" : v >= 45 ? "E" : "F";
    }

    private static int gradeColor(float v) {
        return v >= 80 ? ACCENT : v >= 60 ? WARN : BAD;
    }

    private void drawLength(Canvas c, float l, float t, float r, float b, float dt) {
        glass(c, l, t, r, b, dp(14f));
        label(c, "DRIVE LENGTH", l + dp(14f), t + dp(20f), 10f, FAINT, Paint.Align.LEFT);
        if (!calibrated()) {
            wrap(c, "Calibrate the handle (CALIBRATE on the home screen) and every drive's length shows here against your reach.",
                    l + dp(14f), t + dp(54f), r - l - dp(28f), 13f, DIM);
            // A ghosted ruler along the bottom: what this card becomes once the handle is measured.
            float gx0 = l + dp(14f);
            float gx1 = r - dp(14f);
            float gy = b - dp(30f);
            if (gy > t + dp(120f)) {
                track(c, gx0, gy, gx1, gy + dp(14f));
                paint.setColor(0x14FFFFFF);
                for (int i = 1; i < 20; i++) {
                    float tx = gx0 + (gx1 - gx0) * i / 20f;
                    float th = i % 5 == 0 ? dp(14f) : dp(6f);
                    c.drawRect(tx, gy, tx + dp(1f), gy + th, paint);
                }
            }
            return;
        }
        float reach = reachTarget();
        if (Float.isNaN(lastLength)) {
            label(c, "Row a stroke.", l + dp(14f), t + dp(54f), 13f, DIM, Paint.Align.LEFT);
            return;
        }
        lengthShown += (lastLength - lengthShown) * Math.min(1f, dt * 6f);
        boolean haveReach = !Float.isNaN(reach) && reach > 0;
        boolean shortStroke = haveReach && lastLength < reach * 0.95f;
        int color = !haveReach ? TEXT : shortStroke ? (lastLength < reach * 0.9f ? BAD : WARN) : ACCENT;
        bold(c, Math.round(lastLength * 100) + " cm", l + dp(14f), t + dp(62f), 34f, color, Paint.Align.LEFT);
        String verdict;
        if (!haveReach) {
            verdict = "learning your reach - " + (5 - Math.min(5, lengthCount)) + " more strokes";
        } else if (shortStroke) {
            verdict = Math.round((reach - lastLength) * 100) + " cm short of your reach";
        } else {
            verdict = "full length";
        }
        label(c, verdict, r - dp(14f), t + dp(56f), 12f, color, Paint.Align.RIGHT);

        // Ruler: 0 to a little past the reach; band at 95-110% of reach, ticks for recent strokes.
        float scale = haveReach ? reach * 1.25f : Math.max(lastLength * 1.3f, 1.0f);
        float x0 = l + dp(14f);
        float x1 = r - dp(14f);
        float ry = t + dp(84f);
        float rh = Math.max(dp(16f), Math.min(dp(28f), b - ry - dp(34f)));
        track(c, x0, ry, x1, ry + rh);
        // Ruler ticks every 10 cm, every 50 cm taller.
        paint.setColor(0x1CFFFFFF);
        int tick = 1;
        for (float m = 0.1f; m < scale && tick < 40; m += 0.1f, tick++) {
            float tx = x0 + (x1 - x0) * m / scale;
            float th = tick % 5 == 0 ? rh * 0.5f : rh * 0.25f;
            c.drawRect(tx, ry + rh - th, tx + dp(1f), ry + rh, paint);
        }
        if (haveReach) {
            // The 95-110% band of light, soft at both ends.
            float zl = x0 + (x1 - x0) * reach * 0.95f / scale;
            float zr = x0 + (x1 - x0) * Math.min(1f, reach * 1.1f / scale);
            float zp = (zr - zl) * 0.3f;
            c.drawRect(zl - zp, ry, zr + zp, ry + rh,
                    shaded(gradient(GRAD_BAND, zl - zp, 0, zr + zp, 0, 0x0035D0BA, 0x4435D0BA, 0)));
            unshade();
            float rxp = x0 + (x1 - x0) * reach / scale;
            paint.setColor(0x4035D0BA);
            c.drawRect(rxp - dp(4f), ry - dp(6f), rxp + dp(4f), ry + rh + dp(6f), paint);
            paint.setColor(ACCENT);
            c.drawRect(rxp - dp(1.5f), ry - dp(6f), rxp + dp(1.5f), ry + rh + dp(6f), paint);
            label(c, "REACH " + Math.round(reach * 100), rxp, ry + rh + dp(18f), 9f, ACCENT, Paint.Align.CENTER);
        }
        float lenEnd = x0 + (x1 - x0) * clamp01(lengthShown / scale);
        gloss(c, x0, ry + rh * 0.25f, lenEnd, ry + rh * 0.75f, color);
        Fx.glow(c, lenEnd, ry + rh * 0.5f, dp(20f), (color & 0x00FFFFFF) | 0x60000000);
        // The last ten strokes as ticks, older ones fainter.
        int n = Math.min(10, lengthCount);
        for (int k = 0; k < n; k++) {
            float v = lengths[lengthCount - 1 - k];
            float tx = x0 + (x1 - x0) * clamp01(v / scale);
            paint.setColor(0xFFE6EDF7);
            paint.setAlpha(k == 0 ? 255 : 150 - k * 12);
            c.drawRect(tx - dp(1f), ry - dp(3f), tx + dp(1f), ry + rh + dp(3f), paint);
        }
        paint.setAlpha(255);
        label(c, "0", x0, ry + rh + dp(18f), 9f, FAINT, Paint.Align.LEFT);
    }

    private int mapSummaryCount = -1;
    private String mapSummary = "";
    private float mapBestShown = Float.NaN;
    private String mapBestText = "";

    private void drawMap(Canvas c, float l, float t, float r, float b, float ct) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        // 3.26: the band now sits in the right column, too narrow for the header, the summary and
        // the tabs on one line. Title and summary on the first line, the key and the session record
        // on the second; the map starts below both.
        String head = "SESSION CONSISTENCY MAP";
        label(c, head, l + dp(14f), t + dp(18f), 9f, FAINT, Paint.Align.LEFT);
        if (Float.isNaN(sessionConsistency) || mapCount != mapSummaryCount) {
            mapSummaryCount = mapCount;
            mapSummary = Float.isNaN(sessionConsistency) ? "row 3 strokes"
                    : Math.round(sessionConsistency) + "% consistent over " + mapCount + " strokes";
        }
        String summary = mapSummary;
        float sx = l + dp(14f) + labelWidth(head, 9f) + dp(16f);
        bold(c, summary, sx, t + dp(19f), 12f,
                Float.isNaN(sessionConsistency) ? FAINT : sessionConsistency >= 75 ? ACCENT : sessionConsistency >= 60 ? WARN : BAD,
                Paint.Align.LEFT);
        label(c, "one column per stroke, catch at top, bright = power", l + dp(14f), t + dp(38f), 9f,
                FAINT, Paint.Align.LEFT);
        if (!Float.isNaN(bestSessionScore)) {
            if (bestSessionScore != mapBestShown) {
                mapBestShown = bestSessionScore;
                mapBestText = "best session score " + Math.round(bestSessionScore);
            }
            label(c, mapBestText, r - dp(14f), t + dp(38f), 9f, FAINT, Paint.Align.RIGHT);
        }
        ct = t + dp(48f);
        float ml = l + dp(14f);
        float mr = r - dp(14f);
        float mt = ct;
        float mb = b - dp(8f);
        if (mb - mt < dp(10f)) {
            return;
        }
        // The well the map sits in, full width, with a faint slot every ten strokes so the empty
        // part of the band reads as the rest of the session still to fill.
        int shown = Math.max(mapCount, 60);
        float colW = (mr - ml) / shown;
        c.drawRoundRect(ml - dp(4f), mt - dp(3f), mr + dp(4f), mb + dp(3f), dp(6f), dp(6f),
                shaded(gradient(GRAD_TWO, 0, mt, 0, mb, 0xFF060B13, 0xFF0A121D, 0)));
        unshade();
        paint.setColor(0x0CFFFFFF);
        for (int k = 10; k < shown; k += 10) {
            float gx = ml + colW * k;
            c.drawRect(gx, mt, gx + dp(1f), mb, paint);
        }
        if (mapCount == 0) {
            label(c, "Each stroke adds a column. Steady strokes make smooth bands.", (ml + mr) / 2f, (mt + mb) / 2f + dp(4f), 11f, FAINT, Paint.Align.CENTER);
            return;
        }
        if (mapBitmap == null) {
            mapBitmap = Bitmap.createBitmap(MAP, MAP_ROWS, Bitmap.Config.ARGB_8888);
            mapDirty = true;
        }
        if (mapDirty) {
            mapBitmap.setPixels(mapPixels, 0, MAP, 0, 0, MAP, MAP_ROWS);
            mapDirty = false;
        }
        // Columns fill from the left; each is at least a few pixels wide until the map is full.
        mapSrc.set(0, 0, mapCount, MAP_ROWS);
        mapDst.set(ml, mt, ml + colW * mapCount, mb);
        c.drawBitmap(mapBitmap, mapSrc, mapDst, bitmapPaint);
        // Glass over the map: a sheen on the upper part, so it sits under the panel's surface.
        c.drawRect(ml, mt, ml + colW * mapCount, mt + (mb - mt) * 0.45f,
                shaded(gradient(GRAD_TWO, 0, mt, 0, mt + (mb - mt) * 0.45f, 0x22FFFFFF, 0x00FFFFFF, 0)));
        unshade();
        // Newest column marker: a lit edge with a bloom.
        float nx = ml + colW * mapCount;
        paint.setColor(0x30E6EDF7);
        c.drawRect(nx - dp(3f), mt, nx + dp(5f), mb, paint);
        paint.setColor(0xE6E6EDF7);
        c.drawRect(nx, mt, nx + dp(2f), mb, paint);
    }

    /**
     * A live trace of the paddle through the last few seconds: the line climbs on every drive and
     * falls away on the recovery, so the rhythm of the piece is visible at a glance.
     */
    private void drawLiveTrace(Canvas c, float l, float t, float r, float b, float dt) {
        traceClock += dt;
        if (traceClock >= 0.05f) {
            traceClock = 0f;
            float v = status == null ? 0f : (float) status.meter.paddleRate;
            traceMax = Math.max(traceMax * 0.995f, v);
            trace[traceHead] = v;
            traceHead = (traceHead + 1) % trace.length;
            traceCount = Math.min(trace.length, traceCount + 1);
        }
        glass(c, l, t, r, b, dp(14f));
        // 3.29: the trace only moves when a sample lands (20 times a second), so it is baked then
        // and blitted in between; the frame no longer strokes a 300-point path five times.
        long key = mixKey(mixKey(mixKey(mixKey(mixKey(mixKey(7L, l), t), r), b), traceHead), traceCount);
        key = mixKey(key, traceMax);
        if (traceLayer.bmp == null || traceLayer.key != key) {
            Canvas bc = traceLayer.begin(l, t, r, b);
            if (bc != null) {
                traceBody(bc, l, t, r, b);
                traceLayer.end();
                traceLayer.key = key;
                restorePaint();
            }
        }
        if (traceLayer.bmp != null) {
            c.drawBitmap(traceLayer.bmp, traceLayer.x, traceLayer.y, null);
        } else {
            traceBody(c, l, t, r, b);
        }
        if (traceCount < 2 || traceMax <= 1f) {
            return;
        }
        // The pen: where the paddle is right now.
        float top = t + dp(30f);
        float bottom = b - dp(14f);
        float gl = l + dp(14f);
        float step = (r - l - dp(28f)) / (trace.length - 1f);
        int last = (traceHead - 1 + trace.length) % trace.length;
        float headX = gl + (traceCount - 1) * step;
        float headY = bottom - (bottom - top) * Math.min(1f, trace[last] / traceMax);
        litDot(c, headX, headY, dp(5f), ACCENT);
    }

    private final Layer traceLayer = new Layer();

    /** The trace panel without its pen: title, graticule, the filled and glowing paddle line. */
    private void traceBody(Canvas c, float l, float t, float r, float b) {
        label(c, "PADDLE  ·  LAST 15 SECONDS", l + dp(14f), t + dp(20f), 10f, FAINT, Paint.Align.LEFT);
        float top = t + dp(30f);
        float bottom = b - dp(14f);
        float gl = l + dp(14f);
        float gr = r - dp(14f);
        // Scope graticule: faint lines every quarter of height and every 2.5 s of time.
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x0EFFFFFF);
        for (int i = 1; i < 4; i++) {
            float gy = bottom - (bottom - top) * i / 4f;
            c.drawRect(gl, gy, gr, gy + dp(1f), paint);
        }
        for (int i = 1; i < 6; i++) {
            float gx = gl + (gr - gl) * i / 6f;
            c.drawRect(gx, top, gx + dp(1f), bottom, paint);
        }
        paint.setColor(0x30FFFFFF);
        c.drawRect(gl, bottom - dp(1f), gr, bottom, paint);
        if (traceCount < 2 || traceMax <= 1f) {
            return;
        }
        float step = (r - l - dp(28f)) / (trace.length - 1f);
        path.rewind();
        path.moveTo(gl, bottom);
        for (int i = 0; i < traceCount; i++) {
            int idx = (traceHead - traceCount + i + trace.length) % trace.length;
            float x = gl + i * step;
            float y = bottom - (bottom - top) * Math.min(1f, trace[idx] / traceMax);
            path.lineTo(x, y);
        }
        path.lineTo(gl + (traceCount - 1) * step, bottom);
        path.close();
        c.drawPath(path, shaded(gradient(GRAD_TWO, 0, top, 0, bottom, 0x6035D0BA, 0x0635D0BA, 0)));
        unshade();
        path.rewind();
        for (int i = 0; i < traceCount; i++) {
            int idx = (traceHead - traceCount + i + trace.length) % trace.length;
            float x = gl + i * step;
            float y = bottom - (bottom - top) * Math.min(1f, trace[idx] / traceMax);
            if (i == 0) {
                path.moveTo(x, y);
            } else {
                path.lineTo(x, y);
            }
        }
        glowStroke(c, path, ACCENT, dp(2.5f));
        // The oldest seconds fade into the glass, so the trace reads as flowing in from the left.
        float fade = Math.min(dp(90f), (gr - gl) * 0.12f);
        c.drawRect(gl - dp(4f), top - dp(4f), gl + fade, bottom + dp(1f),
                shaded(gradient(GRAD_TWO, gl - dp(4f), 0, gl + fade, 0, 0xF00D1522, 0x000D1522, 0)));
        unshade();
    }

    // Metric text, rebuilt when a stroke lands rather than formatted every frame.
    private PulseMeter.Stroke metricStroke;
    private int metricStrokes = -1;
    private final String[] metricText = {"--", "--", "--", "--", "--", "--", "--", "--"};
    private int steerShown = Integer.MIN_VALUE;
    private String steerText = "";

    private void refreshMetrics(PulseMeter.Stroke s) {
        if (s == metricStroke && strokes == metricStrokes) {
            return;
        }
        metricStroke = s;
        metricStrokes = strokes;
        metricText[0] = strokes > 0 ? Math.round(similarity) + "%" : "--";
        metricText[1] = strokes > 0 ? Math.round(consistency) + "%" : "--";
        metricText[2] = s != null ? String.format(Locale.US, "1:%.1f", s.driveSeconds > 0 ? s.recoverySeconds / s.driveSeconds : 0) : "--";
        metricText[3] = strokes > 0 ? Math.round(peakPos * 100) + "%" : "--";
        metricText[4] = s != null ? String.format(Locale.US, "%.2f s", s.driveSeconds) : "--";
        metricText[5] = s != null && !Double.isNaN(s.averagePowerW) ? Math.round(s.averagePowerW) + " W" : "--";
        metricText[6] = s != null && !Double.isNaN(s.peakForceN) ? Math.round(s.peakForceN / 9.80665) + " kg" : "--";
        metricText[7] = strokes > 0 ? String.valueOf(strokes) : "--";
    }

    private void metric(Canvas c, float x, float y, String value, String caption) {
        bold(c, value, x, y, 22f, TEXT, Paint.Align.LEFT);
        label(c, caption, x, y + dp(16f), 9f, FAINT, Paint.Align.LEFT);
    }

    // Wrapped lines, cached: the cue body, the drill rule and the drive-length note are wrapped
    // every frame, and splitting and re-measuring them allocated a dozen strings a frame.
    private static final int WRAP_SLOTS = 6;
    private final String[] wrapText = new String[WRAP_SLOTS];
    private final int[] wrapWidth = new int[WRAP_SLOTS];
    private final float[] wrapSize = new float[WRAP_SLOTS];
    private final String[][] wrapLines = new String[WRAP_SLOTS][];
    private int wrapNext;

    private void wrap(Canvas c, String text, float x, float y, float width, float sizeDp, int color) {
        int w = Math.round(width);
        String[] lines = null;
        for (int i = 0; i < WRAP_SLOTS; i++) {
            if (wrapLines[i] != null && wrapWidth[i] == w && wrapSize[i] == sizeDp && text.equals(wrapText[i])) {
                lines = wrapLines[i];
                break;
            }
        }
        if (lines == null) {
            lines = wrapLinesFor(text, width, sizeDp);
            int slot = wrapNext;
            wrapNext = (wrapNext + 1) % WRAP_SLOTS;
            wrapText[slot] = text;
            wrapWidth[slot] = w;
            wrapSize[slot] = sizeDp;
            wrapLines[slot] = lines;
        }
        float step = dp(shownDp(sizeDp)) * 1.3f;
        for (int i = 0; i < lines.length; i++) {
            bold(c, lines[i], x, y + i * step, sizeDp, color, Paint.Align.LEFT);
        }
    }

    /**
     * Splits {@code text} into lines no wider than {@code width}, measured at the size bold()
     * actually draws (the 3.24 text curve) - measured at the nominal size, lines ran long and
     * spilled out of their panels, as the cue body and the drive-length note both did.
     */
    private String[] wrapLinesFor(String text, float width, float sizeDp) {
        textPaint.setTextSize(dp(shownDp(sizeDp)));
        String[] words = text.split(" ");
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            String trial = line.length() == 0 ? word : line + " " + word;
            if (textPaint.measureText(trial) > width && line.length() > 0) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(trial);
            }
        }
        out.add(line.toString());
        return out.toArray(new String[0]);
    }
}
